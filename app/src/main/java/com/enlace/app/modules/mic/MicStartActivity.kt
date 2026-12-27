package com.enlace.app.modules.mic

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import com.enlace.app.MainActivity

/**
 * Invisible: turns the microphone on, or off if it was on, and leaves. Android only lets a microphone start
 * from something on the screen, so the tile, the widget and the icon's shortcut come through here.
 *
 * It waits to see it on. If the PC is not there it opens the app, which says so and can turn the PC on.
 */
class MicStartActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private var until = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        toggle()
    }

    /** Touched again while it waited. */
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        toggle()
    }

    private fun toggle() {
        val done = MicModule.toggle(this)
        if (MicService.state != MicService.State.OFF) await()
        else if (!done || MicModule.missingPermissions(this).isEmpty()) finish()  // or else the question is on the screen
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        MicModule.onPermissions(this)
        if (MicService.state == MicService.State.OFF) finish() else await()
    }

    private fun await() {
        // What is behind keeps working meanwhile.
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        until = SystemClock.uptimeMillis() + PATIENCE
        main.removeCallbacksAndMessages(null)
        look()
    }

    private fun look() {
        val state = MicService.state
        if (state == MicService.State.OFF && MicService.failed) startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        if (state != MicService.State.CONNECTING || SystemClock.uptimeMillis() > until) finish()
        else main.postDelayed(::look, 100)
    }

    override fun onDestroy() {
        super.onDestroy()
        main.removeCallbacksAndMessages(null)
    }

    private companion object { const val PATIENCE = 8000L }
}
