package com.winampify.overlay

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var tvOverlayStatus: TextView
    private lateinit var tvNotifStatus: TextView
    private lateinit var tvDebugStatus: TextView
    private lateinit var seekOpacity: SeekBar
    private lateinit var tvOpacityValue: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvOverlayStatus = findViewById(R.id.tvOverlayStatus)
        tvNotifStatus = findViewById(R.id.tvNotifStatus)
        tvDebugStatus = findViewById(R.id.tvDebugStatus)
        seekOpacity = findViewById(R.id.seekOpacity)
        tvOpacityValue = findViewById(R.id.tvOpacityValue)

        val prefs = getSharedPreferences("winampify_prefs", Context.MODE_PRIVATE)
        val savedOpacity = prefs.getInt("overlay_opacity", 100).coerceIn(50, 100)
        seekOpacity.max = 50
        seekOpacity.progress = savedOpacity - 50
        tvOpacityValue.text = "${savedOpacity}%"

        seekOpacity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val opacity = (50 + progress).coerceIn(50, 100)
                tvOpacityValue.text = "${opacity}%"
                prefs.edit().putInt("overlay_opacity", opacity).apply()
                WinampStateBus.updateOpacity(opacity)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        findViewById<Button>(R.id.btnGrantOverlay).setOnClickListener {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        }

        findViewById<Button>(R.id.btnGrantNotif).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        findViewById<Button>(R.id.btnAppInfo).setOnClickListener {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
            )
        }

        findViewById<Button>(R.id.btnToggleOverlay).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Aktifkan izin Display Over Other Apps dulu", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
                return@setOnClickListener
            }

            startForegroundService(Intent(this, WinampOverlayService::class.java))
        }

        findViewById<Button>(R.id.btnStopOverlay).setOnClickListener {
            stopService(Intent(this, WinampOverlayService::class.java))
        }

        WinampStateBus.setDebugListener { msg ->
            runOnUiThread {
                tvDebugStatus.text = msg
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val hasOverlay = Settings.canDrawOverlays(this)
        tvOverlayStatus.text = if (hasOverlay) "Status: Aktif ✓" else "Status: Belum aktif"
        tvOverlayStatus.setTextColor(if (hasOverlay) 0xFF00FF00.toInt() else 0xFFFF6666.toInt())

        val hasNotif = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        tvNotifStatus.text = if (hasNotif) {
            "Status: Aktif ✓ (Kontrol penuh & Semua Pemutar Musik)"
        } else {
            "Status: Belum aktif ✗ (Wajib untuk Play/Pause/Next & Ad-Mute)"
        }
        tvNotifStatus.setTextColor(if (hasNotif) 0xFF00FF00.toInt() else 0xFFFF6666.toInt())

        if (hasNotif && !WinampStateBus.isNotificationListenerConnected) {
            try {
                NotificationListenerService.requestRebind(
                    ComponentName(this, MediaNotificationListener::class.java)
                )
            } catch (_: Exception) {}
        }
        WinampStateBus.requestRefreshSessions()
    }

    override fun onDestroy() {
        super.onDestroy()
        WinampStateBus.setDebugListener(null)
    }
}
