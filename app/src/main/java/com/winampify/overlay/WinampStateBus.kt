package com.winampify.overlay

import android.media.session.MediaController

data class WinampUiState(
    val isPlaying: Boolean = false,
    val isAdMuted: Boolean = false,
    val title: String = "Putar lagu di pemutar musik...",
    val artist: String = "Universal Media v2.3",
    val timerText: String = "00:00",
    val lyricPrev: String = "",
    val lyricCurrent: String = "♪ Lirik siap",
    val lyricNext: String = ""
)

data class ExternalMediaUpdate(
    val packageName: String,
    val artist: String,
    val title: String,
    val album: String,
    val durationMs: Long,
    val positionMs: Long,
    val isPlaying: Boolean
)

object WinampStateBus {
    @Volatile
    var currentState: WinampUiState = WinampUiState()

    @Volatile
    var isNotificationListenerConnected: Boolean = false

    @Volatile
    var activeMediaController: MediaController? = null

    @Volatile
    var debugStatus: String = "Menunggu koneksi MediaSession..."

    private var listener: ((WinampUiState) -> Unit)? = null
    private var notifListener: ((String, String, String) -> Unit)? = null
    private var externalMediaListener: ((ExternalMediaUpdate) -> Unit)? = null
    private var sessionStoppedListener: (() -> Unit)? = null
    private var customLyricsListener: ((String, String) -> Unit)? = null
    private var opacityListener: ((Int) -> Unit)? = null
    private var refreshSessionsCallback: (() -> Unit)? = null
    private var debugListener: ((String) -> Unit)? = null

    fun setListener(l: ((WinampUiState) -> Unit)?) {
        listener = l
        l?.invoke(currentState)
    }

    fun publish(state: WinampUiState) {
        currentState = state
        listener?.invoke(state)
    }

    fun setNotificationListener(l: ((String, String, String) -> Unit)?) {
        notifListener = l
    }

    fun notifySpotifyNotification(title: String, text: String, subText: String) {
        notifListener?.invoke(title, text, subText)
    }

    fun setExternalMediaListener(l: ((ExternalMediaUpdate) -> Unit)?) {
        externalMediaListener = l
    }

    fun publishExternalMedia(update: ExternalMediaUpdate) {
        externalMediaListener?.invoke(update)
    }

    fun setSessionStoppedListener(l: (() -> Unit)?) {
        sessionStoppedListener = l
    }

    fun notifySessionStopped() {
        sessionStoppedListener?.invoke()
    }

    fun setRefreshSessionsCallback(cb: (() -> Unit)?) {
        refreshSessionsCallback = cb
    }

    fun requestRefreshSessions() {
        refreshSessionsCallback?.invoke()
    }

    fun setDebugListener(l: ((String) -> Unit)?) {
        debugListener = l
        l?.invoke(debugStatus)
    }

    fun updateDebugStatus(msg: String) {
        debugStatus = msg
        debugListener?.invoke(msg)
    }

    fun setCustomLyricsListener(l: ((String, String) -> Unit)?) {
        customLyricsListener = l
    }

    fun requestCustomLyricsSearch(artist: String, title: String) {
        customLyricsListener?.invoke(artist, title)
    }

    fun setOpacityListener(l: ((Int) -> Unit)?) {
        opacityListener = l
    }

    fun updateOpacity(percent: Int) {
        opacityListener?.invoke(percent)
    }
}
