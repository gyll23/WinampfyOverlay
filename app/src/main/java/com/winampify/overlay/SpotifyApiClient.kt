package com.winampify.overlay

import android.content.Context
import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

data class TrackInfo(
    val isPlaying: Boolean,
    val title: String,
    val artist: String,
    val progressMs: Long,
    val durationMs: Long
)

class SpotifyApiClient(context: Context) {

    private val prefs = context.getSharedPreferences("winampify_prefs", Context.MODE_PRIVATE)
    private val redirectUri = "winampify://callback"

    var clientId: String
        get() = prefs.getString("client_id", "") ?: ""
        set(value) = prefs.edit().putString("client_id", value.trim()).apply()

    fun isLoggedIn(): Boolean = !prefs.getString("access_token", null).isNullOrEmpty()

    fun buildAuthUri(cId: String): Uri {
        clientId = cId
        val verifierBytes = ByteArray(48)
        SecureRandom().nextBytes(verifierBytes)
        val verifier = Base64.encodeToString(verifierBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        prefs.edit().putString("pkce_verifier", verifier).apply()

        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        val challenge = Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

        return Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
            .appendQueryParameter("client_id", cId.trim())
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", redirectUri)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("scope", "user-read-playback-state user-modify-playback-state user-read-currently-playing")
            .build()
    }

    fun exchangeCode(code: String): Boolean {
        val verifier = prefs.getString("pkce_verifier", null) ?: return false
        val cId = clientId
        if (cId.isEmpty()) return false

        val body = "grant_type=authorization_code" +
            "&code=${enc(code)}" +
            "&redirect_uri=${enc(redirectUri)}" +
            "&client_id=${enc(cId)}" +
            "&code_verifier=${enc(verifier)}"

        return postTokenRequest(body)
    }

    private fun refreshToken(): Boolean {
        val refresh = prefs.getString("refresh_token", null) ?: return false
        val cId = clientId
        if (cId.isEmpty()) return false

        val body = "grant_type=refresh_token" +
            "&refresh_token=${enc(refresh)}" +
            "&client_id=${enc(cId)}"

        return postTokenRequest(body)
    }

    private fun postTokenRequest(formBody: String): Boolean {
        return try {
            val conn = (URL("https://accounts.spotify.com/api/token").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            OutputStreamWriter(conn.outputStream).use { it.write(formBody) }
            if (conn.responseCode in 200..299) {
                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                val access = json.getString("access_token")
                val expiresIn = json.optLong("expires_in", 3600L)
                val newRefresh = json.optString("refresh_token", prefs.getString("refresh_token", "") ?: "")
                prefs.edit()
                    .putString("access_token", access)
                    .putString("refresh_token", newRefresh)
                    .putLong("expires_at", System.currentTimeMillis() + (expiresIn - 60) * 1000L)
                    .apply()
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun getValidToken(): String? {
        val token = prefs.getString("access_token", null) ?: return null
        val expiresAt = prefs.getLong("expires_at", 0L)
        if (System.currentTimeMillis() >= expiresAt) {
            if (!refreshToken()) return null
            return prefs.getString("access_token", null)
        }
        return token
    }

    fun getCurrentlyPlaying(): TrackInfo? {
        val token = getValidToken() ?: return null
        return try {
            val conn = (URL("https://api.spotify.com/v1/me/player").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $token")
                connectTimeout = 4000
                readTimeout = 4000
            }
            if (conn.responseCode == 200) {
                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                val isPlaying = json.optBoolean("is_playing", false)
                val progressMs = json.optLong("progress_ms", 0L)
                val item = json.optJSONObject("item") ?: return null
                val title = item.optString("name", "Unknown Track")
                val durationMs = item.optLong("duration_ms", 0L)
                val artistsArr = item.optJSONArray("artists")
                val artist = if (artistsArr != null && artistsArr.length() > 0) {
                    (0 until artistsArr.length()).joinToString(", ") {
                        artistsArr.getJSONObject(it).optString("name", "")
                    }
                } else "Spotify"
                TrackInfo(isPlaying, title, artist, progressMs, durationMs)
            } else if (conn.responseCode == 401 && refreshToken()) {
                getCurrentlyPlaying()
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun sendPlayerCommand(method: String, path: String): Boolean {
        val token = getValidToken() ?: return false
        return try {
            val conn = (URL("https://api.spotify.com/v1/me/player/$path").openConnection() as HttpURLConnection).apply {
                requestMethod = method
                setRequestProperty("Authorization", "Bearer $token")
                doOutput = method != "GET"
                connectTimeout = 4000
                readTimeout = 4000
            }
            if (method != "GET") {
                conn.outputStream.close()
            }
            conn.responseCode in 200..299
        } catch (_: Exception) {
            false
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
