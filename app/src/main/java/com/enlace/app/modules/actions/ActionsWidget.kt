package com.enlace.app.modules.actions

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import com.enlace.app.R
import com.enlace.app.Strings
import com.enlace.app.Ui
import com.enlace.app.core.Link
import com.enlace.app.core.Messages
import com.enlace.app.core.Modules
import com.enlace.app.modules.lamp.Lamp
import com.enlace.app.modules.lamp.LampAsk
import com.enlace.app.modules.lamp.LampModule
import com.enlace.app.modules.mic.MicService
import com.enlace.app.modules.mic.MicStartActivity
import com.enlace.app.modules.sound.SoundModule
import org.json.JSONObject
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The home-screen widget: the microphone, and the levels of the light and of the PC's volume in five
 * steps each. It draws the last thing known and never asks by itself; a touch opens a connection, makes
 * that one change and closes it. Nothing stays running: no service, no polling, no battery.
 *
 * It keeps the name and the place of the widget of buttons it replaced: with another, Android would take
 * the ones already on his home screens for gone.
 */
class ActionsWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = views(context)
        for (id in ids) manager.updateAppWidget(id, views)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SET) return super.onReceive(context, intent)
        val step = intent.getIntExtra(EXTRA_STEP, 0)
        val light = intent.getStringExtra(EXTRA_WHAT) == LIGHT
        val line = if (light) lightLine else soundLine
        if (step == 0) line.flip { set(context.applicationContext, light, step, line) }
        else set(context.applicationContext, light, step, line)
    }

    /** One at a time and in order. Of the touches that piled up behind one, only the last is worth doing. */
    private fun set(app: Context, light: Boolean, step: Int, line: Line) {
        val mine = ++line.last
        val pending = goAsync()
        line.worker.execute {
            val done = mine != line.last || if (light) light(app, step) else sound(app, step)
            Handler(Looper.getMainLooper()).post {
                redraw(app)
                if (!done) Toast.makeText(app, if (light) Strings.LAMP_UNREACHABLE else Strings.WIDGET_UNREACHABLE, Toast.LENGTH_SHORT).show()
                pending.finish()
            }
        }
    }

    private fun light(context: Context, step: Int): Boolean = LampModule.changeNow(context,
        if (step == 0) LampAsk(on = Lamp.last(context)?.on != true) else LampAsk(brightness = step * 100 / STEPS)) != null

    private fun sound(context: Context, step: Int): Boolean = runCatching {
        val ask = if (step == 0) Messages.soundMute(SoundModule.last(context)?.optBoolean("muted") != true)
                  else Messages.soundVolume(step * 100 / STEPS)
        val state = Link.open(context, Modules.names).use { it.request(ask).header }
        if (state.optString("type") == "state") SoundModule.remember(context, state)
        state.optString("type") == "state"
    }.getOrDefault(false)

    private class Line {
        val worker: ExecutorService = Executors.newSingleThreadExecutor()
        val flip = Ui.Once()
        @Volatile var last = 0
    }

    companion object {
        const val STEPS = 5
        private val lightLine = Line()
        private val soundLine = Line()
        private const val ACTION_SET = "com.enlace.app.widget.SET"
        private const val EXTRA_WHAT = "what"
        private const val EXTRA_STEP = "step"
        private const val LIGHT = "light"
        private const val SOUND = "sound"
        private val LIGHT_STEPS = intArrayOf(R.id.light_1, R.id.light_2, R.id.light_3, R.id.light_4, R.id.light_5)
        private val SOUND_STEPS = intArrayOf(R.id.sound_1, R.id.sound_2, R.id.sound_3, R.id.sound_4, R.id.sound_5)

        private var drawn = ""

        /** Something it shows may have changed. Drawing it wakes the launcher: only if it did. */
        fun redraw(context: Context) {
            val now = listOf(MicService.state != MicService.State.OFF, Lamp.last(context),
                SoundModule.last(context)?.run { optInt("volume") to optBoolean("muted") }).toString()
            if (now == drawn) return
            drawn = now
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, ActionsWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(context))
        }

        /** How many of the steps are lit: any light at all lights one. */
        fun lit(level: Int): Int = if (level <= 0) 0 else ((level * STEPS + 50) / 100).coerceIn(1, STEPS)

        fun views(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget)
            val on = MicService.state != MicService.State.OFF
            views.setViewVisibility(R.id.mic_on, if (on) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.mic_off, if (on) View.GONE else View.VISIBLE)
            views.setOnClickPendingIntent(R.id.mic, PendingIntent.getActivity(context, 0,
                Intent(context, MicStartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE))

            val light = Lamp.last(context)
            level(context, views, LIGHT, LIGHT_STEPS, R.id.light_icon, R.id.light_value, light?.brightness, light?.on == true,
                if (light?.on == false) R.drawable.ic_bulb_off else R.drawable.ic_bulb)
            val sound: JSONObject? = SoundModule.last(context)
            val muted = sound?.optBoolean("muted") == true
            level(context, views, SOUND, SOUND_STEPS, R.id.sound_icon, R.id.sound_value, sound?.optInt("volume"), !muted,
                if (muted) R.drawable.ic_mute else R.drawable.ic_volume)
            return views
        }

        private fun level(context: Context, views: RemoteViews, what: String, steps: IntArray, icon: Int, value: Int,
                          level: Int?, on: Boolean, glyph: Int) {
            val lit = if (on) lit(level ?: 0) else 0
            steps.forEachIndexed { i, step ->
                views.setImageViewResource(step, if (i < lit) R.drawable.step_on else R.drawable.step_off)
                views.setOnClickPendingIntent(step, set(context, what, i + 1))
            }
            views.setImageViewResource(icon, glyph)
            views.setOnClickPendingIntent(icon, set(context, what, 0))
            views.setTextViewText(value, if (level == null) "" else if (on) Strings.percent(level) else Strings.OFF_SHORT)
        }

        /** [step] 1 to 5 is a level; 0, off and on. */
        private fun set(context: Context, what: String, step: Int): PendingIntent = PendingIntent.getBroadcast(
            context, (if (what == LIGHT) 100 else 200) + step,
            Intent(context, ActionsWidget::class.java).setAction(ACTION_SET).putExtra(EXTRA_WHAT, what).putExtra(EXTRA_STEP, step),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
