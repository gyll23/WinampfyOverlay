package com.winampify.overlay

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.media.AudioManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import kotlin.math.abs

class WinampOverlayService : Service() {

    private data class WinampSkin(
        val name: String,
        val primary: Int,
        val accent: Int,
        val dim: Int,
        val mid: Int,
        val titleBg: Int,
        val rootBg: Int
    )

    private val skins = listOf(
        WinampSkin(
            name = "Classic",
            primary = 0xFF00FF00.toInt(),
            accent = 0xFFD4AF37.toInt(),
            dim = 0xFF006600.toInt(),
            mid = 0xFF008800.toInt(),
            titleBg = 0xFF1D2033.toInt(),
            rootBg = 0xFF23263A.toInt()
        ),
        WinampSkin(
            name = "Amber",
            primary = 0xFFFFB000.toInt(),
            accent = 0xFFFFD56B.toInt(),
            dim = 0xFF7A5200.toInt(),
            mid = 0xFFB37B00.toInt(),
            titleBg = 0xFF2A1F14.toInt(),
            rootBg = 0xFF1E1812.toInt()
        ),
        WinampSkin(
            name = "Matrix",
            primary = 0xFF39FF14.toInt(),
            accent = 0xFF00CC44.toInt(),
            dim = 0xFF0F5218.toInt(),
            mid = 0xFF1E8C2E.toInt(),
            titleBg = 0xFF0D1B10.toInt(),
            rootBg = 0xFF0A140C.toInt()
        ),
        WinampSkin(
            name = "Cyber",
            primary = 0xFF00E5FF.toInt(),
            accent = 0xFFFF4081.toInt(),
            dim = 0xFF005B66.toInt(),
            mid = 0xFF0099AA.toInt(),
            titleBg = 0xFF141D2E.toInt(),
            rootBg = 0xFF101726.toInt()
        )
    )

    private lateinit var windowManager: WindowManager
    private lateinit var overlayView: View
    private lateinit var layoutParams: WindowManager.LayoutParams
    private lateinit var audioManager: AudioManager
    private lateinit var keyguardManager: KeyguardManager
    private lateinit var powerManager: PowerManager

    private lateinit var winampRoot: LinearLayout
    private lateinit var titleBar: LinearLayout
    private lateinit var titleDot: View
    private lateinit var bubbleView: TextView
    private lateinit var tvTitleBar: TextView
    private lateinit var tvPlayState: TextView
    private lateinit var tvTimer: TextView
    private lateinit var tvTrackMarquee: TextView
    private lateinit var tvArtistName: TextView
    private lateinit var tvKbpsVal: TextView
    private lateinit var tvKhzVal: TextView
    private lateinit var tvStereo: TextView
    private lateinit var spectrumView: SpectrumView
    private lateinit var seekBar: SeekBar
    private lateinit var volumeSeekBar: SeekBar
    private lateinit var tvVolLabel: TextView
    private lateinit var tvVolPercent: TextView
    private lateinit var playerBody: LinearLayout
    private lateinit var lyricsPanel: LinearLayout
    private lateinit var btnSkin: TextView
    private lateinit var btnBubble: TextView
    private lateinit var btnPlay: TextView
    private lateinit var btnLyrics: TextView
    private lateinit var btnAdMute: TextView
    private lateinit var btnLockMode: TextView
    private lateinit var btnShadePlayPause: TextView
    private lateinit var btnRetryLyrics: TextView
    private lateinit var tvLyricsPrev: TextView
    private lateinit var tvLyricsCurrent: TextView
    private lateinit var tvLyricsNext: TextView
    private lateinit var tvLyricsOffset: TextView

    private var skinIndex = 0
    private var isShaded = false
    private var isBubble = false
    private var showLyrics = true
    private var autoMuteAds = true
    private var showOnLockScreen = true
    private var isAdMuted = false
    private var savedMusicVolume = -1

    private var isPlaying = false
    private var isScreenInteractive = true
    private var isUserSeeking = false
    private var lastKnownPositionMs = 0L
    private var lastStateUpdateElapsed = 0L
    private var trackDurationMs = 0L
    private var lyricsOffsetMs = 0L

    private var currentSourceApp = "MEDIA"
    private var currentTitle = "Putar lagu di pemutar musik..."
    private var currentArtist = "Universal Media v2.3"
    private var currentTrackKey = ""
    private var currentLyrics: LyricsResult? = null
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    private val tickerRunnable = object : Runnable {
        override fun run() {
            if (WinampStateBus.isNotificationListenerConnected &&
                WinampStateBus.activeMediaController == null &&
                !audioManager.isMusicActive
            ) {
                handlePlayerClosed()
                return
            }
            if (!isScreenInteractive || !isPlaying) {
                spectrumView.setPlaying(false)
                return
            }
            if (isAdMuted && autoMuteAds) {
                enforceMuteIfNeeded()
            }
            val inLockScreen = keyguardManager.isKeyguardLocked
            if (!isShaded && !isBubble && !inLockScreen && !isAdMuted) {
                spectrumView.setPlaying(true)
                spectrumView.stepAnimation()
            } else {
                spectrumView.setPlaying(false)
            }
            updateTimerAndLyrics()
            val delayMs = if (isShaded || isBubble || inLockScreen) 1000L else 450L
            handler.postDelayed(this, delayMs)
        }
    }

    private fun scheduleTickerIfNeeded() {
        handler.removeCallbacks(tickerRunnable)
        if (isScreenInteractive && isPlaying) {
            handler.post(tickerRunnable)
        }
    }

    private fun handlePlayerClosed() {
        isPlaying = false
        lastKnownPositionMs = 0L
        lastStateUpdateElapsed = 0L
        trackDurationMs = 0L
        currentTrackKey = ""
        currentLyrics = null
        currentSourceApp = "MEDIA"
        restoreVolumeIfMuted()
        handler.removeCallbacks(tickerRunnable)
        spectrumView.setPlaying(false)
        tvPlayState.text = "■"
        tvTimer.text = "00:00"
        seekBar.progress = 0
        currentTitle = "Putar lagu di pemutar musik..."
        currentArtist = "Pemutar musik ditutup"
        tvTrackMarquee.text = "Putar lagu di pemutar musik..."
        tvTrackMarquee.isSelected = true
        tvArtistName.text = "Menunggu pemutar musik..."
        tvLyricsPrev.text = ""
        tvLyricsCurrent.text = "♪ Menunggu lagu..."
        tvLyricsNext.text = ""
        updateTitleBarDisplay()
        publishState()
    }

    private val spotifyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            when (action) {
                "com.spotify.music.metadatachanged" -> {
                    val id = intent.getStringExtra("id") ?: ""
                    val artist = intent.getStringExtra("artist") ?: ""
                    val album = intent.getStringExtra("album") ?: ""
                    val track = intent.getStringExtra("track") ?: ""
                    @Suppress("DEPRECATION")
                    val lengthSec = (intent.extras?.get("length") as? Number)?.toInt() ?: 0

                    currentSourceApp = "SPOTIFY"
                    trackDurationMs = if (lengthSec > 0) lengthSec * 1000L else 0L
                    lastKnownPositionMs = 0L
                    lastStateUpdateElapsed = SystemClock.elapsedRealtime()

                    if (isSpotifyAd(id, artist, album, track, lengthSec)) {
                        handleAdStarted()
                    } else {
                        applyTrackUpdate("SPOTIFY", artist, track, lengthSec)
                    }
                    updateTimerAndLyrics()
                }
                "com.spotify.music.playbackstatechanged" -> {
                    isPlaying = intent.getBooleanExtra("playing", false)
                    @Suppress("DEPRECATION")
                    lastKnownPositionMs = (intent.extras?.get("playbackPosition") as? Number)?.toLong() ?: 0L
                    lastStateUpdateElapsed = SystemClock.elapsedRealtime()
                    tvPlayState.text = if (isPlaying) "▶" else "||"
                    updateTimerAndLyrics()
                    scheduleTickerIfNeeded()
                }
                "android.media.VOLUME_CHANGED_ACTION" -> {
                    syncVolumeSeekBar()
                }
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    handler.removeCallbacks(tickerRunnable)
                    spectrumView.setPlaying(false)
                }
                Intent.ACTION_SCREEN_ON -> {
                    isScreenInteractive = true
                    updateTimerAndLyrics()
                    scheduleTickerIfNeeded()
                    if (showOnLockScreen && keyguardManager.isKeyguardLocked && (isPlaying || audioManager.isMusicActive)) {
                        val lockIntent = Intent(this@WinampOverlayService, LockScreenActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                        }
                        startActivity(lockIntent)
                    }
                }
            }
        }
    }

    private fun friendlySourceName(pkg: String): String {
        val low = pkg.lowercase()
        return when {
            low.contains("spotify") -> "SPOTIFY"
            low.contains("youtube.music") -> "YT MUSIC"
            low.contains("youtube") -> "YOUTUBE"
            low.contains("apple") -> "APPLE MUSIC"
            low.contains("soundcloud") -> "SOUNDCLOUD"
            low.contains("deezer") -> "DEEZER"
            low.contains("tidal") -> "TIDAL"
            low.contains("chrome") || low.contains("browser") -> "BROWSER"
            pkg.isBlank() -> "MEDIA"
            else -> pkg.substringAfterLast('.').uppercase().take(10)
        }
    }

    private fun applyTrackUpdate(sourceApp: String, rawArtist: String, rawTrack: String, lengthSec: Int) {
        restoreVolumeIfMuted()
        currentSourceApp = sourceApp
        val displayArtist = rawArtist.ifBlank { sourceApp }
        val displayTrack = rawTrack.ifBlank { "Unknown Track" }
        currentTitle = displayTrack
        currentArtist = displayArtist
        tvTrackMarquee.text = "$displayArtist - $displayTrack   ***   $displayArtist - $displayTrack"
        tvTrackMarquee.isSelected = true
        tvArtistName.text = "$displayArtist [$sourceApp]"

        val key = "$displayArtist|$displayTrack"
        if (key != currentTrackKey) {
            currentTrackKey = key
            fetchLyricsForTrack(key, displayArtist, displayTrack, lengthSec)
        }
    }

    private fun isSpotifyAd(
        id: String,
        artist: String,
        album: String,
        track: String,
        lengthSec: Int
    ): Boolean {
        val idLow = id.trim().lowercase()
        val artistLow = artist.trim().lowercase()
        val albumLow = album.trim().lowercase()
        val trackLow = track.trim().lowercase()

        if (idLow.isNotEmpty() &&
            !idLow.startsWith("spotify:track:") &&
            !idLow.startsWith("spotify:episode:") &&
            !idLow.startsWith("spotify:local:")
        ) {
            return true
        }

        val adKeywords = listOf("advertisement", "iklan", "sponsored", "bersponsor", "spotify")
        if (trackLow in adKeywords || artistLow in adKeywords) return true
        if (trackLow.contains("advertisement") || artistLow.contains("advertisement") ||
            trackLow.contains("iklan") || artistLow.contains("iklan") ||
            trackLow.contains("sponsored") || trackLow.contains("bersponsor")
        ) {
            return true
        }
        if (artistLow.isEmpty() || albumLow.isEmpty()) return true
        if (lengthSec in 1..35 && (artistLow == trackLow || artistLow == albumLow || albumLow == trackLow)) return true
        if (lengthSec in 1..32 && idLow.isEmpty()) return true

        return false
    }

    private fun enforceMuteIfNeeded() {
        if (audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) > 0) {
            try {
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
            } catch (_: Exception) {}
            try {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
            } catch (_: Exception) {}
        }
    }

    private fun handleAdStarted() {
        currentTrackKey = "__AD__"
        currentLyrics = null
        currentTitle = "IKLAN SPOTIFY"
        currentArtist = if (autoMuteAds) "Auto-Mute Aktif" else "Spotify Ad"
        tvTrackMarquee.text = "IKLAN SPOTIFY TERDETEKSI"
        tvTrackMarquee.isSelected = true
        tvArtistName.text = currentArtist
        tvLyricsPrev.text = ""
        tvLyricsCurrent.text = if (autoMuteAds) "🔇 Iklan dibisukan otomatis..." else "Iklan sedang diputar"
        tvLyricsNext.text = ""

        if (autoMuteAds && !isAdMuted) {
            val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (currentVol > 0) savedMusicVolume = currentVol
            enforceMuteIfNeeded()
            isAdMuted = true
            syncVolumeSeekBar()
        }
        updateTitleBarDisplay()
        publishState()
    }

    private fun restoreVolumeIfMuted() {
        if (isAdMuted) {
            try {
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
            } catch (_: Exception) {}
            if (savedMusicVolume > 0) {
                try {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, savedMusicVolume, 0)
                } catch (_: Exception) {}
            }
            savedMusicVolume = -1
            isAdMuted = false
            syncVolumeSeekBar()
        }
    }

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        isScreenInteractive = powerManager.isInteractive

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        overlayView = LayoutInflater.from(this).inflate(R.layout.overlay_winamp, null)

        layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 180
        }

        val prefs = getSharedPreferences("winampify_prefs", Context.MODE_PRIVATE)
        skinIndex = prefs.getInt("skin_index", 0).coerceIn(0, skins.lastIndex)
        val opacity = prefs.getInt("overlay_opacity", 100).coerceIn(50, 100)

        bindViews()
        setupDragAndButtons()
        setupVolumeControl()
        applySkin(skins[skinIndex])
        overlayView.alpha = opacity / 100f

        windowManager.addView(overlayView, layoutParams)

        WinampStateBus.setOpacityListener { percent ->
            handler.post {
                overlayView.alpha = percent.coerceIn(50, 100) / 100f
            }
        }

        WinampStateBus.setCustomLyricsListener { customArtist, customTitle ->
            handler.post {
                val searchKey = if (currentTrackKey.isNotEmpty() && currentTrackKey != "__AD__") {
                    currentTrackKey
                } else {
                    "$customArtist|$customTitle"
                }
                if (currentTrackKey.isEmpty()) currentTrackKey = searchKey
                fetchLyricsForTrack(searchKey, customArtist, customTitle, 0)
            }
        }

        WinampStateBus.setNotificationListener { notifTitle, notifText, notifSubText ->
            handler.post {
                val combined = "$notifTitle $notifText $notifSubText".lowercase()
                if (combined.contains("advertisement") ||
                    combined.contains("iklan") ||
                    combined.contains("sponsored") ||
                    combined.contains("bersponsor") ||
                    (notifTitle.trim().equals("Spotify", ignoreCase = true) && notifText.isNotBlank() && !notifText.contains("-"))
                ) {
                    handleAdStarted()
                }
            }
        }

        WinampStateBus.setSessionStoppedListener {
            handler.post {
                handlePlayerClosed()
            }
        }

        WinampStateBus.setExternalMediaListener { update ->
            handler.post {
                val src = friendlySourceName(update.packageName)
                val lengthSec = if (update.durationMs > 0L) (update.durationMs / 1000L).toInt() else 0
                if (src == "SPOTIFY" && isSpotifyAd("", update.artist, update.album, update.title, lengthSec)) {
                    handleAdStarted()
                    return@post
                }

                if (update.durationMs > 0L) trackDurationMs = update.durationMs
                lastKnownPositionMs = update.positionMs
                lastStateUpdateElapsed = SystemClock.elapsedRealtime()
                isPlaying = update.isPlaying
                tvPlayState.text = if (isPlaying) "▶" else "||"

                applyTrackUpdate(src, update.artist, update.title, lengthSec)
                updateTimerAndLyrics()
                scheduleTickerIfNeeded()
            }
        }

        val filter = IntentFilter().apply {
            addAction("com.spotify.music.metadatachanged")
            addAction("com.spotify.music.playbackstatechanged")
            addAction("android.media.VOLUME_CHANGED_ACTION")
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(this, spotifyReceiver, filter, ContextCompat.RECEIVER_EXPORTED)

        if (NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName) &&
            !WinampStateBus.isNotificationListenerConnected
        ) {
            try {
                NotificationListenerService.requestRebind(
                    ComponentName(this, MediaNotificationListener::class.java)
                )
            } catch (_: Exception) {}
        }
        WinampStateBus.requestRefreshSessions()
        scheduleTickerIfNeeded()
    }

    private fun bindViews() {
        winampRoot = overlayView.findViewById(R.id.winampRoot)
        titleBar = overlayView.findViewById(R.id.titleBar)
        titleDot = overlayView.findViewById(R.id.titleDot)
        bubbleView = overlayView.findViewById(R.id.bubbleView)
        tvTitleBar = overlayView.findViewById(R.id.tvTitleBar)
        tvPlayState = overlayView.findViewById(R.id.tvPlayState)
        tvTimer = overlayView.findViewById(R.id.tvTimer)
        tvTrackMarquee = overlayView.findViewById(R.id.tvTrackMarquee)
        tvArtistName = overlayView.findViewById(R.id.tvArtistName)
        tvKbpsVal = overlayView.findViewById(R.id.tvKbpsVal)
        tvKhzVal = overlayView.findViewById(R.id.tvKhzVal)
        tvStereo = overlayView.findViewById(R.id.tvStereo)
        spectrumView = overlayView.findViewById(R.id.spectrumView)
        seekBar = overlayView.findViewById(R.id.seekBar)
        volumeSeekBar = overlayView.findViewById(R.id.volumeSeekBar)
        tvVolLabel = overlayView.findViewById(R.id.tvVolLabel)
        tvVolPercent = overlayView.findViewById(R.id.tvVolPercent)
        playerBody = overlayView.findViewById(R.id.playerBody)
        lyricsPanel = overlayView.findViewById(R.id.lyricsPanel)
        btnSkin = overlayView.findViewById(R.id.btnSkin)
        btnBubble = overlayView.findViewById(R.id.btnBubble)
        btnPlay = overlayView.findViewById(R.id.btnPlay)
        btnLyrics = overlayView.findViewById(R.id.btnLyrics)
        btnAdMute = overlayView.findViewById(R.id.btnAdMute)
        btnLockMode = overlayView.findViewById(R.id.btnLockMode)
        btnShadePlayPause = overlayView.findViewById(R.id.btnShadePlayPause)
        btnRetryLyrics = overlayView.findViewById(R.id.btnRetryLyrics)
        tvLyricsPrev = overlayView.findViewById(R.id.tvLyricsPrev)
        tvLyricsCurrent = overlayView.findViewById(R.id.tvLyricsCurrent)
        tvLyricsNext = overlayView.findViewById(R.id.tvLyricsNext)
        tvLyricsOffset = overlayView.findViewById(R.id.tvLyricsOffset)

        tvTrackMarquee.text = "Winampify v2.3 siap (Semua Pemutar Musik)"
        tvTrackMarquee.isSelected = true
        seekBar.max = 1000
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {}
            override fun onStartTrackingTouch(sb: SeekBar?) {
                isUserSeeking = true
            }
            override fun onStopTrackingTouch(sb: SeekBar?) {
                isUserSeeking = false
                val ctrl = WinampStateBus.activeMediaController
                if (ctrl != null && trackDurationMs > 0L) {
                    val targetMs = ((sb?.progress ?: 0) / 1000.0 * trackDurationMs).toLong()
                    ctrl.transportControls.seekTo(targetMs)
                    lastKnownPositionMs = targetMs
                    lastStateUpdateElapsed = SystemClock.elapsedRealtime()
                    updateTimerAndLyrics()
                }
            }
        })
    }

    private fun setupVolumeControl() {
        syncVolumeSeekBar()
        volumeSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    try {
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0)
                    } catch (_: Exception) {}
                }
                val maxVol = volumeSeekBar.max.coerceAtLeast(1)
                val pct = (progress * 100) / maxVol
                tvVolPercent.text = "${pct}%"
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }

    private fun syncVolumeSeekBar() {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVol)
        volumeSeekBar.max = maxVol
        volumeSeekBar.progress = curVol
        val pct = (curVol * 100) / maxVol
        tvVolPercent.text = "${pct}%"
    }

    private fun applySkin(skin: WinampSkin) {
        winampRoot.setBackgroundColor(skin.rootBg)
        titleBar.setBackgroundColor(skin.titleBg)
        titleDot.setBackgroundColor(skin.accent)
        bubbleView.setTextColor(skin.primary)
        tvPlayState.setTextColor(skin.primary)
        tvTimer.setTextColor(skin.primary)
        tvTrackMarquee.setTextColor(skin.primary)
        tvKbpsVal.setTextColor(skin.primary)
        tvKhzVal.setTextColor(skin.primary)
        tvStereo.setTextColor(skin.primary)
        btnPlay.setTextColor(skin.primary)
        btnShadePlayPause.setTextColor(skin.primary)
        btnBubble.setTextColor(skin.primary)
        btnSkin.setTextColor(skin.accent)
        btnRetryLyrics.setTextColor(skin.primary)
        tvVolLabel.setTextColor(skin.accent)
        tvVolPercent.setTextColor(skin.primary)
        tvLyricsPrev.setTextColor(skin.dim)
        tvLyricsCurrent.setTextColor(skin.primary)
        tvLyricsNext.setTextColor(skin.mid)
        tvLyricsOffset.setTextColor(skin.accent)

        seekBar.progressTintList = ColorStateList.valueOf(skin.accent)
        seekBar.thumbTintList = ColorStateList.valueOf(skin.accent)
        volumeSeekBar.progressTintList = ColorStateList.valueOf(skin.primary)
        volumeSeekBar.thumbTintList = ColorStateList.valueOf(skin.primary)

        if (showLyrics) btnLyrics.setTextColor(skin.primary)
        if (autoMuteAds) btnAdMute.setTextColor(skin.primary)
        if (showOnLockScreen) btnLockMode.setTextColor(skin.primary)

        updateTitleBarDisplay()
    }

    private fun snapToEdgesIfClose(forceSnap: Boolean) {
        val metrics = resources.displayMetrics
        val screenWidth = metrics.widthPixels
        val screenHeight = metrics.heightPixels
        val viewWidth = overlayView.width.takeIf { it > 0 } ?: (if (isBubble) (44 * metrics.density).toInt() else (310 * metrics.density).toInt())
        val viewHeight = overlayView.height.takeIf { it > 0 } ?: (100 * metrics.density).toInt()
        val snapThreshold = (36 * metrics.density).toInt()

        val maxX = (screenWidth - viewWidth).coerceAtLeast(0)
        val maxY = (screenHeight - viewHeight).coerceAtLeast(0)

        layoutParams.y = layoutParams.y.coerceIn(0, maxY)
        if (forceSnap) {
            val center = layoutParams.x + viewWidth / 2
            layoutParams.x = if (center < screenWidth / 2) 0 else maxX
        } else {
            if (layoutParams.x <= snapThreshold) {
                layoutParams.x = 0
            } else if (layoutParams.x >= maxX - snapThreshold) {
                layoutParams.x = maxX
            } else {
                layoutParams.x = layoutParams.x.coerceIn(0, maxX)
            }
        }
        windowManager.updateViewLayout(overlayView, layoutParams)
    }

    private fun setupDragAndButtons() {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        titleBar.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = layoutParams.x
                    initialY = layoutParams.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    layoutParams.x = initialX + (event.rawX - initialTouchX).toInt()
                    layoutParams.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager.updateViewLayout(overlayView, layoutParams)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    snapToEdgesIfClose(forceSnap = false)
                    true
                }
                else -> false
            }
        }

        var bubbleDownX = 0f
        var bubbleDownY = 0f
        var bubbleMoved = false
        bubbleView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = layoutParams.x
                    initialY = layoutParams.y
                    bubbleDownX = event.rawX
                    bubbleDownY = event.rawY
                    bubbleMoved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - bubbleDownX
                    val dy = event.rawY - bubbleDownY
                    if (abs(dx) > 10 || abs(dy) > 10) bubbleMoved = true
                    layoutParams.x = initialX + dx.toInt()
                    layoutParams.y = initialY + dy.toInt()
                    windowManager.updateViewLayout(overlayView, layoutParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!bubbleMoved) {
                        toggleBubbleMode(false)
                    } else {
                        snapToEdgesIfClose(forceSnap = true)
                    }
                    true
                }
                else -> false
            }
        }

        btnSkin.setOnClickListener {
            skinIndex = (skinIndex + 1) % skins.size
            getSharedPreferences("winampify_prefs", Context.MODE_PRIVATE)
                .edit()
                .putInt("skin_index", skinIndex)
                .apply()
            applySkin(skins[skinIndex])
        }

        btnBubble.setOnClickListener {
            toggleBubbleMode(true)
        }

        overlayView.findViewById<View>(R.id.btnShade).setOnClickListener {
            isShaded = !isShaded
            playerBody.visibility = if (isShaded) View.GONE else View.VISIBLE
            btnShadePlayPause.visibility = if (isShaded) View.VISIBLE else View.GONE
            updateTitleBarDisplay()
        }

        btnShadePlayPause.setOnClickListener {
            val active = isPlaying || audioManager.isMusicActive
            sendTransportAction(if (active) KeyEvent.KEYCODE_MEDIA_PAUSE else KeyEvent.KEYCODE_MEDIA_PLAY)
        }

        overlayView.findViewById<View>(R.id.btnClose).setOnClickListener { stopSelf() }

        overlayView.findViewById<View>(R.id.btnOffsetMinus).setOnClickListener {
            adjustLyricsOffset(-500L)
        }
        overlayView.findViewById<View>(R.id.btnOffsetPlus).setOnClickListener {
            adjustLyricsOffset(500L)
        }
        tvLyricsOffset.setOnClickListener {
            lyricsOffsetMs = 0L
            saveTrackOffset()
            updateOffsetLabel()
            updateTimerAndLyrics()
        }

        btnRetryLyrics.setOnClickListener {
            val searchIntent = Intent(this, LyricsSearchActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra("artist", currentArtist)
                putExtra("title", currentTitle)
            }
            startActivity(searchIntent)
        }

        btnLockMode.setOnClickListener {
            showOnLockScreen = !showOnLockScreen
            btnLockMode.setTextColor(if (showOnLockScreen) skins[skinIndex].primary else 0xFF888899.toInt())
        }

        btnAdMute.setOnClickListener {
            autoMuteAds = !autoMuteAds
            btnAdMute.setTextColor(if (autoMuteAds) skins[skinIndex].primary else 0xFF888899.toInt())
            if (!autoMuteAds) restoreVolumeIfMuted()
        }

        btnLyrics.setOnClickListener {
            showLyrics = !showLyrics
            lyricsPanel.visibility = if (showLyrics) View.VISIBLE else View.GONE
            btnLyrics.setTextColor(if (showLyrics) skins[skinIndex].primary else 0xFF888899.toInt())
        }

        overlayView.findViewById<View>(R.id.btnPrev).setOnClickListener { sendTransportAction(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
        btnPlay.setOnClickListener { sendTransportAction(KeyEvent.KEYCODE_MEDIA_PLAY) }
        overlayView.findViewById<View>(R.id.btnPause).setOnClickListener { sendTransportAction(KeyEvent.KEYCODE_MEDIA_PAUSE) }
        overlayView.findViewById<View>(R.id.btnStop).setOnClickListener { sendTransportAction(KeyEvent.KEYCODE_MEDIA_STOP) }
        overlayView.findViewById<View>(R.id.btnNext).setOnClickListener { sendTransportAction(KeyEvent.KEYCODE_MEDIA_NEXT) }

        overlayView.findViewById<View>(R.id.btnOpenSpotify).setOnClickListener {
            val pkg = WinampStateBus.activeMediaController?.packageName ?: "com.spotify.music"
            val launch = packageManager.getLaunchIntentForPackage(pkg)
                ?: packageManager.getLaunchIntentForPackage("com.spotify.music")
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launch)
            }
        }
    }

    private fun toggleBubbleMode(enable: Boolean) {
        isBubble = enable
        winampRoot.visibility = if (isBubble) View.GONE else View.VISIBLE
        bubbleView.visibility = if (isBubble) View.VISIBLE else View.GONE
        overlayView.post { snapToEdgesIfClose(forceSnap = isBubble) }
    }

    private fun adjustLyricsOffset(deltaMs: Long) {
        lyricsOffsetMs = (lyricsOffsetMs + deltaMs).coerceIn(-30_000L, 30_000L)
        saveTrackOffset()
        updateOffsetLabel()
        updateTimerAndLyrics()
    }

    private fun saveTrackOffset() {
        if (currentTrackKey.isNotEmpty() && currentTrackKey != "__AD__") {
            getSharedPreferences("winampify_prefs", Context.MODE_PRIVATE)
                .edit()
                .putLong("offset_$currentTrackKey", lyricsOffsetMs)
                .apply()
        }
    }

    private fun loadTrackOffset(key: String) {
        lyricsOffsetMs = getSharedPreferences("winampify_prefs", Context.MODE_PRIVATE)
            .getLong("offset_$key", 0L)
        updateOffsetLabel()
    }

    private fun updateOffsetLabel() {
        val sec = lyricsOffsetMs / 1000.0
        val sign = if (lyricsOffsetMs > 0) "+" else ""
        tvLyricsOffset.text = String.format("SYNC: %s%.1fs", sign, sec)
    }

    private fun fetchLyricsForTrack(key: String, artist: String, track: String, durationSec: Int) {
        loadTrackOffset(key)
        currentLyrics = null
        tvLyricsPrev.text = ""
        tvLyricsCurrent.text = "Mencari lirik..."
        tvLyricsNext.text = ""
        publishState()

        executor.execute {
            val result = LyricsFetcher.fetch(artist, track, durationSec)
            handler.post {
                if (currentTrackKey != key) return@post
                currentLyrics = result
                if (result == null) {
                    tvLyricsPrev.text = ""
                    tvLyricsCurrent.text = "(Lirik tidak ditemukan)"
                    tvLyricsNext.text = ""
                } else if (result.synced.isEmpty()) {
                    tvLyricsPrev.text = "Lirik (tanpa sinkronisasi):"
                    tvLyricsCurrent.text = result.plain.lines().firstOrNull { it.isNotBlank() } ?: ""
                    tvLyricsNext.text = result.plain.lines().drop(1).firstOrNull { it.isNotBlank() } ?: ""
                } else {
                    updateTimerAndLyrics()
                }
                publishState()
            }
        }
    }

    private fun sendTransportAction(keyCode: Int) {
        if (WinampStateBus.activeMediaController == null) {
            WinampStateBus.requestRefreshSessions()
        }
        val ctrl = WinampStateBus.activeMediaController
        if (ctrl != null) {
            val actions = ctrl.playbackState?.actions ?: 0L
            val supportsTransport = when (keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY -> (actions and PlaybackState.ACTION_PLAY) != 0L
                KeyEvent.KEYCODE_MEDIA_PAUSE -> (actions and PlaybackState.ACTION_PAUSE) != 0L
                KeyEvent.KEYCODE_MEDIA_STOP -> (actions and PlaybackState.ACTION_STOP) != 0L
                KeyEvent.KEYCODE_MEDIA_NEXT -> (actions and PlaybackState.ACTION_SKIP_TO_NEXT) != 0L
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> (actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0L
                else -> false
            }
            if (supportsTransport || actions == 0L) {
                when (keyCode) {
                    KeyEvent.KEYCODE_MEDIA_PLAY -> ctrl.transportControls.play()
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> ctrl.transportControls.pause()
                    KeyEvent.KEYCODE_MEDIA_STOP -> ctrl.transportControls.stop()
                    KeyEvent.KEYCODE_MEDIA_NEXT -> ctrl.transportControls.skipToNext()
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> ctrl.transportControls.skipToPrevious()
                }
            } else {
                ctrl.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
                ctrl.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            }
        } else {
            Toast.makeText(
                this,
                if (WinampStateBus.isNotificationListenerConnected)
                    "Sesi media belum terbaca. Putar lagu sebentar di Spotify."
                else
                    "Listener belum terhubung. Matikan lalu nyalakan lagi Notification Access.",
                Toast.LENGTH_SHORT
            ).show()
            dispatchMediaKey(keyCode)
        }
    }

    private fun dispatchMediaKey(keyCode: Int) {
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    private fun updateTimerAndLyrics() {
        var pos = lastKnownPositionMs
        if (isPlaying && lastStateUpdateElapsed > 0L) {
            pos += (SystemClock.elapsedRealtime() - lastStateUpdateElapsed)
        }
        if (trackDurationMs > 0L) {
            pos = pos.coerceIn(0L, trackDurationMs)
        }
        tvTimer.text = formatTime(pos)
        if (!isUserSeeking) {
            seekBar.progress = if (trackDurationMs > 0L) {
                ((pos.toDouble() / trackDurationMs) * 1000).toInt().coerceIn(0, 1000)
            } else 0
        }

        val synced = currentLyrics?.synced
        if (synced != null && synced.isNotEmpty()) {
            var idx = -1
            for (i in synced.indices) {
                if (synced[i].timeMs <= pos + lyricsOffsetMs + 250L) idx = i else break
            }
            if (idx >= 0) {
                tvLyricsPrev.text = if (idx > 0) synced[idx - 1].text else ""
                tvLyricsCurrent.text = synced[idx].text
                tvLyricsNext.text = if (idx + 1 < synced.size) synced[idx + 1].text else ""
            } else {
                tvLyricsPrev.text = ""
                tvLyricsCurrent.text = "♪ ..."
                tvLyricsNext.text = synced.firstOrNull()?.text ?: ""
            }
        }
        updateTitleBarDisplay()
        publishState()
    }

    private fun updateTitleBarDisplay() {
        val skin = skins[skinIndex]
        val active = isPlaying || audioManager.isMusicActive
        btnShadePlayPause.text = if (active) "||" else "▶"
        if (isShaded) {
            val timerStr = tvTimer.text.toString()
            val label = if (isAdMuted) {
                "🔇 IKLAN DIBISUKAN ($timerStr)"
            } else if (currentArtist.isNotBlank() && !currentTitle.startsWith("Putar lagu")) {
                "$timerStr  $currentArtist - $currentTitle   ***   $currentArtist - $currentTitle"
            } else {
                "Putar lagu di pemutar musik..."
            }
            if (tvTitleBar.text.toString() != label) {
                tvTitleBar.text = label
                tvTitleBar.isSelected = true
            }
            tvTitleBar.setTextColor(skin.primary)
        } else {
            val normal = "WINAMP v2.3 :: $currentSourceApp"
            if (tvTitleBar.text.toString() != normal) {
                tvTitleBar.text = normal
                tvTitleBar.isSelected = false
            }
            tvTitleBar.setTextColor(skin.accent)
        }
    }

    private fun publishState() {
        WinampStateBus.publish(
            WinampUiState(
                isPlaying = isPlaying || audioManager.isMusicActive,
                isAdMuted = isAdMuted,
                title = currentTitle,
                artist = currentArtist,
                timerText = tvTimer.text.toString(),
                lyricPrev = tvLyricsPrev.text.toString(),
                lyricCurrent = tvLyricsCurrent.text.toString(),
                lyricNext = tvLyricsNext.text.toString()
            )
        )
    }

    private fun formatTime(ms: Long): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        val min = totalSec / 60
        val sec = totalSec % 60
        return String.format("%02d:%02d", min, sec)
    }

    private fun startForegroundNotification() {
        val channelId = "winamp_overlay_channel"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            channelId,
            getString(R.string.channel_name),
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(channel)

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Winampify Overlay v2.3")
            .setContentText("Universal Media + Auto-Stop + Lirik")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()

        startForeground(1, notification)
    }

    override fun onDestroy() {
        super.onDestroy()
        restoreVolumeIfMuted()
        WinampStateBus.setOpacityListener(null)
        WinampStateBus.setCustomLyricsListener(null)
        WinampStateBus.setNotificationListener(null)
        WinampStateBus.setExternalMediaListener(null)
        WinampStateBus.setSessionStoppedListener(null)
        handler.removeCallbacks(tickerRunnable)
        executor.shutdownNow()
        try {
            unregisterReceiver(spotifyReceiver)
        } catch (_: Exception) {}
        if (::overlayView.isInitialized) {
            windowManager.removeView(overlayView)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
