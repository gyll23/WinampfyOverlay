package com.winampify.overlay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class LockScreenActivity : AppCompatActivity() {

    private lateinit var audioManager: AudioManager
    private lateinit var tvPlayState: TextView
    private lateinit var tvTimer: TextView
    private lateinit var tvTitle: TextView
    private lateinit var tvArtist: TextView
    private lateinit var tvLyricsPrev: TextView
    private lateinit var tvLyricsCurrent: TextView
    private lateinit var tvLyricsNext: TextView
    private lateinit var btnKeepAwake: TextView

    private var keepAwakeEnabled = true
    private var lastPlayingState = false

    private val closeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_USER_PRESENT ||
                intent?.action == Intent.ACTION_SCREEN_OFF
            ) {
                finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContentView(R.layout.activity_lock_screen)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        tvPlayState = findViewById(R.id.tvLockPlayState)
        tvTimer = findViewById(R.id.tvLockTimer)
        tvTitle = findViewById(R.id.tvLockTitle)
        tvArtist = findViewById(R.id.tvLockArtist)
        tvLyricsPrev = findViewById(R.id.tvLockLyricsPrev)
        tvLyricsCurrent = findViewById(R.id.tvLockLyricsCurrent)
        tvLyricsNext = findViewById(R.id.tvLockLyricsNext)
        btnKeepAwake = findViewById(R.id.btnKeepAwake)

        btnKeepAwake.setOnClickListener {
            keepAwakeEnabled = !keepAwakeEnabled
            btnKeepAwake.setTextColor(if (keepAwakeEnabled) 0xFF00FF00.toInt() else 0xFF888899.toInt())
            applyKeepScreenOn(lastPlayingState)
        }

        findViewById<TextView>(R.id.btnUnlock).setOnClickListener { finish() }
        findViewById<TextView>(R.id.btnLockPrev).setOnClickListener { sendKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
        findViewById<TextView>(R.id.btnLockPlay).setOnClickListener { sendKey(KeyEvent.KEYCODE_MEDIA_PLAY) }
        findViewById<TextView>(R.id.btnLockPause).setOnClickListener { sendKey(KeyEvent.KEYCODE_MEDIA_PAUSE) }
        findViewById<TextView>(R.id.btnLockNext).setOnClickListener { sendKey(KeyEvent.KEYCODE_MEDIA_NEXT) }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(this, closeReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun applyKeepScreenOn(isPlaying: Boolean) {
        if (keepAwakeEnabled && isPlaying) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    override fun onStart() {
        super.onStart()
        WinampStateBus.setListener { state ->
            runOnUiThread {
                lastPlayingState = state.isPlaying
                applyKeepScreenOn(state.isPlaying)
                tvPlayState.text = if (state.isPlaying) "▶" else "||"
                tvTimer.text = state.timerText
                tvTitle.text = state.title
                tvArtist.text = state.artist
                tvLyricsPrev.text = state.lyricPrev
                tvLyricsCurrent.text = state.lyricCurrent
                tvLyricsNext.text = state.lyricNext
            }
        }
    }

    override fun onStop() {
        super.onStop()
        WinampStateBus.setListener(null)
    }

    override fun onDestroy() {
        super.onDestroy()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        try {
            unregisterReceiver(closeReceiver)
        } catch (_: Exception) {}
    }

    private fun sendKey(code: Int) {
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
}
