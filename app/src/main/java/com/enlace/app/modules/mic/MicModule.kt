package com.enlace.app.modules.mic

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.Toast
import com.enlace.app.MainActivity
import com.enlace.app.R
import com.enlace.app.Strings
import com.enlace.app.Ui
import com.enlace.app.core.Module
import com.enlace.app.modules.actions.ActionsWidget

/**
 * mic: this device's microphone becomes a capture device on the PC.
 * The work is in [MicService]; this is its card on the main screen.
 */
object MicModule : Module {
    override val name = "mic"
    const val PERMISSION_REQUEST = 41

    private var hero: Ui.Hero? = null
    private var wave: Wave? = null
    private var activity: MainActivity? = null

    /** Off, it needs the PC. On, it stays in sight even if the PC left: it may be trying to come back. */
    override fun card(activity: MainActivity): View? {
        this.activity = activity
        hero = null
        wave = null
        if (!activity.online && MicService.state == MicService.State.OFF) return null
        val card = Ui.Hero(activity, "mic")
        wave = Wave(activity).also {
            card.addView(it, FrameLayout.LayoutParams(Ui.dp(activity, 118f), Ui.dp(activity, 34f), Gravity.END))
        }
        card.setOnClickListener { toggle(activity) }
        hero = card
        draw()
        return card
    }

    /** Called on the main thread whenever [MicService.state] changes. */
    fun show(context: Context) {
        ActionsWidget.redraw(context)
        MicProvider.changed(context)
        val screen = activity
        // It went off with the PC away: its card leaves.
        if (screen != null && hero != null && !screen.online && MicService.state == MicService.State.OFF) screen.render() else draw()
    }

    override fun leave(activity: MainActivity) {
        this.activity = null
        hero = null
        wave = null
    }

    private fun draw() {
        val card = hero ?: return
        wave?.visibility = if (MicService.state == MicService.State.ON) View.VISIBLE else View.GONE
        when (MicService.state) {
            MicService.State.OFF -> card.show(Strings.MIC, Strings.MIC_TURN_ON, false)
            MicService.State.CONNECTING -> card.show(Strings.MIC, Strings.MIC_CONNECTING, false)
            MicService.State.ON -> {
                card.show(Strings.clock((SystemClock.elapsedRealtime() - MicService.since) / 1000), if (MicService.resting) Strings.MIC_RESTING else Strings.MIC_ON_ABOUT, true)
                clock.removeCallbacksAndMessages(null)
                clock.postDelayed(::draw, 1000)
            }
        }
    }

    private val clock = Handler(Looper.getMainLooper())

    /** The last second and a half of sound: says that it hears, which a dead microphone does not. */
    private class Wave(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = context.getColor(R.color.on_accent)
            strokeCap = Paint.Cap.ROUND
            alpha = 215
        }
        private val levels = FloatArray(15)

        override fun onDraw(canvas: Canvas) {
            levels.copyInto(levels, 0, 1)
            levels[levels.lastIndex] = MicService.level
            val step = width / levels.size.toFloat()
            paint.strokeWidth = step / 2
            levels.forEachIndexed { i, level ->
                val half = level * (height - paint.strokeWidth) / 2
                val x = step * (i + 0.5f)
                canvas.drawLine(x, height / 2f - half, x, height / 2f + half + 0.1f, paint)
            }
            postInvalidateDelayed(100)
        }
    }

    private val flip = Ui.Once()

    /** The second touch of a double one does not undo the first, wherever each was: here, the widget, the tile. */
    fun toggle(activity: Activity): Boolean = flip {
        val needed = missingPermissions(activity)
        when {
            MicService.state != MicService.State.OFF -> MicService.stop(activity)
            needed.isEmpty() -> MicService.start(activity)
            else -> activity.requestPermissions(needed, PERMISSION_REQUEST)
        }
    }

    fun turnOff(context: Context) { flip { MicService.stop(context) } }

    fun missingPermissions(context: Context): Array<String> {
        val wanted = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        return wanted.filter {
            context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }.toTypedArray()
    }

    /** The answer to the permission dialog. Notifications are optional; the microphone is not. */
    fun onPermissions(activity: Activity) {
        val granted = activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) MicService.start(activity)
        else Toast.makeText(activity, Strings.MIC_NO_PERMISSION, Toast.LENGTH_LONG).show()
    }
}
