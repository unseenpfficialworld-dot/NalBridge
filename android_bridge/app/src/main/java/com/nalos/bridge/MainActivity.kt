package com.nalos.bridge

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    private lateinit var badgeView: TextView
    private lateinit var statusText: TextView
    private lateinit var appsListText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 44, 44, 44)
            setBackgroundColor(Color.parseColor("#F4F7FB"))
        }

        val header = TextView(this).apply {
            text = "NalBridge v2.0"
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#0F4C81"))
        }

        val sub = TextView(this).apply {
            text = "Local Mobile AI OS Bridge (Termux <-> AI Apps)"
            textSize = 13f
            setTextColor(Color.parseColor("#556677"))
            setPadding(0, 4, 0, 24)
        }

        badgeView = TextView(this).apply {
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(28, 16, 28, 16)
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 28, 32, 28)
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 24f
                setStroke(2, Color.parseColor("#DCE6F2"))
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.setMargins(0, 20, 0, 24)
            layoutParams = lp
        }

        statusText = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#223344"))
        }
        card.addView(statusText)

        val btnSettings = makeButton("1. Accessibility Settings खोलें (NalBridge ON करें)", "#0F4C81") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        val btnRefresh = makeButton("2. Status और AI Apps रिफ्रेश करें", "#00897B") {
            updateStatus()
        }

        appsListText = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#334455"))
            setPadding(8, 24, 8, 16)
        }

        root.addView(header)
        root.addView(sub)
        root.addView(badgeView)
        root.addView(card)
        root.addView(btnSettings)
        root.addView(btnRefresh)
        root.addView(appsListText)

        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)
    }

    private fun makeButton(label: String, hexColor: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            isAllCaps = false
            textSize = 15f
            background = GradientDrawable().apply {
                setColor(Color.parseColor(hexColor))
                cornerRadius = 20f
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.setMargins(0, 0, 0, 16)
            layoutParams = lp
            setPadding(24, 24, 24, 24)
            setOnClickListener { onClick() }
        }
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    private fun updateStatus() {
        val svc = NalAccessibilityService.instance
        val active = svc != null
        badgeView.text = if (active) "STATUS: CONNECTED & READY (127.0.0.1:8765)" else "STATUS: OFF (Enable Accessibility)"
        badgeView.background = GradientDrawable().apply {
            setColor(Color.parseColor(if (active) "#1B8A5A" else "#C62828"))
            cornerRadius = 18f
        }

        val apps = svc?.discoverAiApps() ?: emptyList()
        statusText.text = if (active) {
            "Local Server: RUNNING on http://127.0.0.1:8765\n" +
                "Detected AI & Google Apps: ${apps.size}\n\n" +
                "Termux Test:\ncurl http://127.0.0.1:8765/health"
        } else {
            "NalBridge अभी चालू नहीं है।\n" +
                "नीचे बटन 1 दबाएँ -> Downloaded Apps -> NalBridge AI Automation -> ON करें।"
        }

        appsListText.text = if (apps.isNotEmpty()) {
            "Detected Apps:\n" + apps.joinToString("\n") {
                "• ${it.optString("label")} (${it.optString("package")})"
            }
        } else ""
    }
}
