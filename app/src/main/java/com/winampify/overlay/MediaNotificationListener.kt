package com.winampify.overlay

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class MediaNotificationListener : NotificationListenerService() {

    private var sessionManager: MediaSessionManager? = null
    private var activeController: MediaController? = null
    private var lastPackageName: String? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private val knownMusicPackages = setOf(
        "com.spotify.music",
        "com.google.android.apps.youtube.music",
        "com.apple.android.music",
        "com.soundcloud.android",
        "deezer.android.app",
        "com.aspiro.tidal"
    )

    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            pushActiveSessionState()
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            pushActiveSessionState()
        }

        override fun onSessionDestroyed() {
            refreshActiveSessions()
        }
    }

    private val sessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            bindBestController(controllers)
        }

    override fun onListenerConnected() {
        super.onListenerConnected()
        WinampStateBus.isNotificationListenerConnected = true
        WinampStateBus.updateDebugStatus("Listener terhubung ✓ Mencari sesi media...")
        sessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        WinampStateBus.setRefreshSessionsCallback {
            mainHandler.post { refreshActiveSessions() }
        }
        val component = ComponentName(this, MediaNotificationListener::class.java)
        try {
            sessionManager?.addOnActiveSessionsChangedListener(sessionsChangedListener, component, mainHandler)
        } catch (e: Exception) {
            WinampStateBus.updateDebugStatus("Gagal daftar listener: ${e.message}")
        }
        refreshActiveSessions()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        WinampStateBus.isNotificationListenerConnected = false
        WinampStateBus.updateDebugStatus("Listener terputus ✗")
        WinampStateBus.setRefreshSessionsCallback(null)
        detachController()
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(sessionsChangedListener)
        } catch (_: Exception) {}
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.packageName == "com.spotify.music") {
            val extras = sbn.notification?.extras
            if (extras != null) {
                val title = extras.getCharSequence("android.title")?.toString() ?: ""
                val text = extras.getCharSequence("android.text")?.toString() ?: ""
                val subText = extras.getCharSequence("android.subText")?.toString() ?: ""
                val bigText = extras.getCharSequence("android.bigText")?.toString() ?: ""
                WinampStateBus.notifySpotifyNotification(title, "$text $bigText".trim(), subText)
            }
        }
        refreshActiveSessions()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        refreshActiveSessions()
    }

    private fun refreshActiveSessions() {
        val sm = sessionManager ?: return
        val component = ComponentName(this, MediaNotificationListener::class.java)
        try {
            val list = sm.getActiveSessions(component)
            bindBestController(list)
        } catch (e: Exception) {
            WinampStateBus.updateDebugStatus("Error getActiveSessions: ${e.message}")
        }
    }

    private fun bindBestController(controllers: List<MediaController>?) {
        if (controllers.isNullOrEmpty()) {
            detachController()
            WinampStateBus.updateDebugStatus("Listener aktif ✓ | Pemutar musik ditutup")
            WinampStateBus.notifySessionStopped()
            return
        }
        val preferred = controllers.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: controllers.firstOrNull {
            it.packageName == lastPackageName
        } ?: controllers.firstOrNull {
            it.packageName in knownMusicPackages
        } ?: controllers.firstOrNull()

        if (preferred != null) {
            lastPackageName = preferred.packageName
        }

        if (preferred?.sessionToken != activeController?.sessionToken) {
            detachController()
            activeController = preferred
            WinampStateBus.activeMediaController = preferred
            preferred?.registerCallback(controllerCallback, mainHandler)
        }
        val summary = controllers.joinToString(", ") { c ->
            val st = if (c.playbackState?.state == PlaybackState.STATE_PLAYING) "PLAY" else "PAUSE"
            "${c.packageName.substringAfterLast('.')}($st)"
        }
        WinampStateBus.updateDebugStatus("Aktif ✓ | Terikat: ${preferred?.packageName?.substringAfterLast('.')} | Sesi: [$summary]")
        pushActiveSessionState()
    }

    private fun detachController() {
        try {
            activeController?.unregisterCallback(controllerCallback)
        } catch (_: Exception) {}
        activeController = null
        WinampStateBus.activeMediaController = null
    }

    private fun pushActiveSessionState() {
        val controller = activeController ?: return
        val meta = controller.metadata
        val pb = controller.playbackState

        if (pb?.state == PlaybackState.STATE_STOPPED || pb?.state == PlaybackState.STATE_NONE) {
            WinampStateBus.notifySessionStopped()
            return
        }

        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: ""
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: ""
        val album = meta?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: ""
        val durationMs = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L

        val isPlaying = pb?.state == PlaybackState.STATE_PLAYING
        val positionMs = pb?.position ?: 0L

        if (title.isNotBlank() || artist.isNotBlank()) {
            WinampStateBus.publishExternalMedia(
                ExternalMediaUpdate(
                    packageName = controller.packageName ?: "",
                    artist = artist,
                    title = title,
                    album = album,
                    durationMs = durationMs,
                    positionMs = positionMs,
                    isPlaying = isPlaying
                )
            )
        }
    }
}
