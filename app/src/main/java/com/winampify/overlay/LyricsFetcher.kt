package com.winampify.overlay

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class LrcLine(val timeMs: Long, val text: String)

data class LyricsResult(
    val synced: List<LrcLine>,
    val plain: String
)

object LyricsFetcher {

    private val lrcRegex = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?](.*)""")

    fun cleanTitle(rawTitle: String): String {
        return rawTitle
            .replace(Regex("""\s*[\(\[](feat\.?|ft\.?|with)[^\)\]]*[\)\]]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*[\(\[](remaster(ed)?|live|radio edit|deluxe|bonus track|explicit|acoustic|version|mono|stereo)[^\)\]]*[\)\]]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*-\s*(remaster(ed)?|live|radio edit|deluxe|acoustic|mono|stereo).*""", RegexOption.IGNORE_CASE), "")
            .trim()
    }

    fun cleanArtist(rawArtist: String): String {
        return rawArtist
            .split(",", "&", " feat.", " ft.", ignoreCase = true)
            .firstOrNull()
            ?.trim()
            ?: rawArtist.trim()
    }

    fun fetch(artist: String, title: String, durationSec: Int): LyricsResult? {
        val rawArtist = artist.trim()
        val cleanedTitle = cleanTitle(title)
        val primaryArtist = cleanArtist(rawArtist)

        // 1. Try exact match via /api/get
        if (rawArtist.isNotEmpty() && cleanedTitle.isNotEmpty()) {
            val getUrl = buildString {
                append("https://lrclib.net/api/get?artist_name=")
                append(enc(rawArtist))
                append("&track_name=")
                append(enc(cleanedTitle))
                if (durationSec > 0) {
                    append("&duration=")
                    append(durationSec)
                }
            }
            requestJsonObject(getUrl)?.let { json ->
                parseFromJson(json)?.let { return it }
            }
        }

        // 2. Fallback to /api/search with primary artist + cleaned title
        val query1 = listOf(primaryArtist, cleanedTitle).filter { it.isNotBlank() }.joinToString(" ")
        if (query1.isNotBlank()) {
            searchBestMatch(query1)?.let { return it }
        }

        // 3. Fallback to /api/search with cleaned title only if artist was multi-part or different
        if (cleanedTitle.isNotBlank() && primaryArtist.isNotBlank()) {
            searchBestMatch(cleanedTitle)?.let { return it }
        }

        return null
    }

    private fun searchBestMatch(query: String): LyricsResult? {
        val searchUrl = "https://lrclib.net/api/search?q=${enc(query)}"
        requestJsonArray(searchUrl)?.let { arr ->
            var plainFallback: LyricsResult? = null
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val res = parseFromJson(item) ?: continue
                if (res.synced.isNotEmpty()) return res
                if (plainFallback == null) plainFallback = res
            }
            if (plainFallback != null) return plainFallback
        }
        return null
    }

    private fun parseFromJson(json: JSONObject): LyricsResult? {
        val syncedRaw = json.optString("syncedLyrics", "").takeIf { it != "null" && it.isNotBlank() }
        val plainRaw = json.optString("plainLyrics", "").takeIf { it != "null" && it.isNotBlank() } ?: ""
        val syncedLines = if (syncedRaw != null) parseLrc(syncedRaw) else emptyList()
        if (syncedLines.isEmpty() && plainRaw.isBlank()) return null
        return LyricsResult(syncedLines, plainRaw)
    }

    private fun parseLrc(raw: String): List<LrcLine> {
        val list = mutableListOf<LrcLine>()
        for (line in raw.lines()) {
            val match = lrcRegex.find(line.trim()) ?: continue
            val min = match.groupValues[1].toLongOrNull() ?: continue
            val sec = match.groupValues[2].toLongOrNull() ?: continue
            val fracStr = match.groupValues[3]
            val msPart = when (fracStr.length) {
                0 -> 0L
                1 -> fracStr.toLong() * 100L
                2 -> fracStr.toLong() * 10L
                else -> fracStr.take(3).toLong()
            }
            val text = match.groupValues[4].trim()
            if (text.isNotEmpty()) {
                list.add(LrcLine(min * 60_000L + sec * 1_000L + msPart, text))
            }
        }
        return list.sortedBy { it.timeMs }
    }

    private fun requestJsonObject(urlStr: String): JSONObject? {
        return try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", "WinampifyOverlay/1.12 (Android)")
                connectTimeout = 5000
                readTimeout = 5000
            }
            if (conn.responseCode == 200) {
                JSONObject(conn.inputStream.bufferedReader().readText())
            } else null
        } catch (_: Exception) {
            null
        }
    }

    private fun requestJsonArray(urlStr: String): JSONArray? {
        return try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", "WinampifyOverlay/1.12 (Android)")
                connectTimeout = 5000
                readTimeout = 5000
            }
            if (conn.responseCode == 200) {
                JSONArray(conn.inputStream.bufferedReader().readText())
            } else null
        } catch (_: Exception) {
            null
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
