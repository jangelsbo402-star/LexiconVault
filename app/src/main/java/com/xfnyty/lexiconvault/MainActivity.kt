package com.xfnyty.lexiconvault

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

class MainActivity : Activity() {

    private lateinit var logView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#121212"))
            setPadding(48, 80, 48, 48)
        }

        val title = TextView(this).apply {
            text = "LEXICON VAULT v1.4"
            textSize = 22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 24)
        }

        val startBtn = Button(this).apply {
            text = "▶ LAUNCH FLOATING BUBBLE"
            setBackgroundColor(Color.parseColor("#1A73E8"))
            setTextColor(Color.WHITE)
            setPadding(24, 32, 24, 32)
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                    return@setOnClickListener
                }
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 101)
                    return@setOnClickListener
                }
                val svc = Intent(this@MainActivity, FloatingBubbleService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(svc)
                } else {
                    startService(svc)
                }
                moveTaskToBack(true)
            }
        }

        val stopBtn = Button(this).apply {
            text = "■ STOP BUBBLE"
            setBackgroundColor(Color.parseColor("#333333"))
            setTextColor(Color.WHITE)
            setPadding(24, 24, 24, 24)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 24, 0, 32) }
            setOnClickListener {
                stopService(Intent(this@MainActivity, FloatingBubbleService::class.java))
            }
        }

        logView = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#CCCCCC"))
            setPadding(16, 16, 16, 16)
        }

        val scroll = ScrollView(this).apply { addView(logView) }

        root.addView(title)
        root.addView(startBtn)
        root.addView(stopBtn)
        root.addView(scroll)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        val vaultFile = File(getExternalFilesDir(null), "vault.md")
        logView.text = if (vaultFile.exists()) {
            "Saved entries (${vaultFile.path}):\n\n" + vaultFile.readText()
        } else {
            "No entries captured yet.\n\n1. Tap LAUNCH FLOATING BUBBLE\n2. Allow Display Over Other Apps & Mic\n3. Tap the floating mic anywhere to dictate a word, pair, or lore idea."
        }
    }
}
