package com.example.reminder

import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager

class ScreenFlashActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var root: View
    private var white = true
    private var ticks = 0

    private val blink = object : Runnable {
        override fun run() {
            root.setBackgroundColor(if (white) Color.WHITE else Color.BLACK)
            white = !white
            ticks++
            if (ticks >= 16) {   // 16 changements x 250 ms = 4 secondes
                finish()
            } else {
                handler.postDelayed(this, 250)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val lp = window.attributes
        lp.screenBrightness = 1.0f   // luminosité maximale
        window.attributes = lp

        root = View(this)
        root.setBackgroundColor(Color.WHITE)
        setContentView(root)

        handler.post(blink)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(blink)
    }
}
