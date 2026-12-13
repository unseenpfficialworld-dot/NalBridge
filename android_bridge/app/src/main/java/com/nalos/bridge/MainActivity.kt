package com.nalos.bridge

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }

        val title = TextView(this).apply {
            text = "NalBridge Mobile AI OS (Android 8-15)"
            textSize = 20f
            setPadding(0, 0, 0, 24)
        }

        statusText = TextView(this).apply {
            textSize = 15f
            setPadding(0, 0, 0, 32)
        }

        val btnSettings = Button(this).apply {
            text = "1. Open Accessibility Settings (Turn NalBridge ON)"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val btnRefresh = Button(this).apply {
            text = "2. Refresh Status & Local Server Check"
            setOnClickListener { updateStatus() }
        }

        layout.addView(title)
        layout.addView(statusText)
        layout.addView(btnSettings)
        layout.addView(btnRefresh)

        val scroll = ScrollView(this)
        scroll.addView(layout)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    private fun updateStatus() {
        val active = NalAccessibilityService.instance != null
        val server = if (active) "RUNNING on http://127.0.0.1:8765" else "STOPPED (Enable Accessibility first)"
        val appsCount = NalAccessibilityService.instance?.discoverAiApps()?.size ?: 0
        statusText.text = buildString {
            appendLine("Accessibility Service: ${if (active) "CONNECTED (ACTIVE)" else "OFF"}")
            appendLine("Local Bridge Server: $server")
            if (active) {
                appendLine("Detected AI & Google Apps: $appsCount")
                appendLine()
                appendLine("Termux Ready! Run:")
                appendLine("curl http://127.0.0.1:8765/health")
            } else {
                appendLine()
                appendLine("Tap button 1 below -> Installed Apps -> NalBridge -> Allow.")
            }
        }
    }
}
