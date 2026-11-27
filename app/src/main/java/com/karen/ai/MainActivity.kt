package com.karen.ai

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

class MainActivity : ComponentActivity() {
    private lateinit var status: TextView
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        status.text = "Permission status updated. Enable Accessibility separately for phone controls."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 64, 40, 40)
        }
        val heading = TextView(this).apply { text = "KAREN AI"; textSize = 32f }
        val subtitle = TextView(this).apply { text = "Your personal assistant"; textSize = 18f }
        status = TextView(this).apply { text = "Control Mode is OFF. Camera and microphone are not active."; textSize = 16f }
        val permissions = Button(this).apply {
            text = "Grant permissions"
            setOnClickListener {
                val requested = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= 33) requested.add(Manifest.permission.POST_NOTIFICATIONS)
                permissionLauncher.launch(requested.toTypedArray())
            }
        }
        val accessibility = Button(this).apply {
            text = "Set up phone controls"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        val start = Button(this).apply {
            text = "Start Control Mode"
            setOnClickListener {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(Intent(this@MainActivity, KarenForegroundService::class.java))
                else startService(Intent(this@MainActivity, KarenForegroundService::class.java))
                status.text = "Control Mode service requested. Camera/voice features are not implemented yet."
            }
        }
        val stop = Button(this).apply {
            text = "Stop Control Mode"
            setOnClickListener {
                stopService(Intent(this@MainActivity, KarenForegroundService::class.java))
                status.text = "Control Mode is OFF."
            }
        }
        layout.addView(heading); layout.addView(subtitle); layout.addView(status)
        layout.addView(permissions); layout.addView(accessibility); layout.addView(start); layout.addView(stop)
        setContentView(layout)
    }
}
