package com.enlace.app.modules.mic

import android.app.Activity
import android.os.Bundle

/**
 * Invisible: turns the microphone on, or off if it was on, and leaves. Android only lets a microphone start
 * from something on the screen, so the tile, the widget and the icon's shortcut come through here.
 */
class MicStartActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MicModule.toggle(this)
        if (MicService.state != MicService.State.OFF || MicModule.missingPermissions(this).isEmpty()) finish()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        MicModule.onPermissions(this)
        finish()
    }
}
