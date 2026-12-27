package com.enlace.app.modules.lamp

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import com.enlace.app.LevelBar
import com.enlace.app.Latest
import com.enlace.app.MainActivity
import com.enlace.app.Strings
import com.enlace.app.Ui
import com.enlace.app.core.Link
import com.enlace.app.core.Messages
import com.enlace.app.core.Module
import com.enlace.app.core.Modules
import com.enlace.app.modules.actions.ActionsWidget
import org.json.JSONObject
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * lamp: how much light there is, and a bar to change it. It talks to the bulb by itself ([Lamp]), so it
 * works with the PC off; the PC is the second way, and the one that teaches it the first.
 */
object LampModule : Module {
    override val name = "lamp"
    override val second = true

    /** Named mixes of light; the same numbers as the PC's `enlace lamp`. */
    private val scenes = listOf(
        Triple("moon", Strings.LAMP_NIGHT, LampAsk(brightness = 15, temp = 0)),
        Triple("warm", Strings.LAMP_WARM, LampAsk(temp = 0)),
        Triple("screen", Strings.LAMP_STUDY, LampAsk(brightness = 100, temp = 80)),
    )

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var bar: LevelBar? = null
    private var value: TextView? = null
    private var chips = emptyList<Ui.Chip>()
    private var activity: MainActivity? = null
    @Volatile private var reached = false
    private var lost = false  // the last time it was spoken to, nothing came back
    private val changes = Latest<LampAsk> { ask, next ->
        activity?.let {
            change(it, ask) { state ->
                next()  // first: while one is on its way, [show] keeps what the finger asked for
                if (state != null) show(state)
            }
        } ?: next()
    }

    override fun card(activity: MainActivity): View? {
        this.activity = activity
        bar = null
        value = null
        chips = emptyList()
        if (activity.away || !(activity.online || Lamp.known(activity))) return null
        val card = Ui.card(activity)
        value = Ui.head(card, Strings.LAMP)
        bar = LevelBar(activity, Strings.LAMP, 1, { level ->
            Ui.say(value, Strings.percent(level), true)
            changes.ask(LampAsk(brightness = level))
        }, { changes.ask(LampAsk(on = Lamp.last(activity)?.on != true)) })
        card.addView(bar, Ui.place(activity, -1, -2, top = 14f))
        card.addView(Ui.row(activity).apply {
            chips = scenes.map { (glyph, label, ask) -> Ui.Chip(activity, glyph, label) { changes.ask(ask) } }
            chips.forEachIndexed { i, chip -> addView(chip, Ui.place(activity, 0, -2, 1f, start = if (i == 0) 0f else 8f)) }
        }, Ui.place(activity, -1, -2, top = 14f))
        if (lost) silent() else show(Lamp.last(activity))
        return card
    }

    override fun open(activity: MainActivity) {
        this.activity = activity
        worker.execute {
            val state = Lamp.read(activity)
            reached = state != null
            main.post { if (state != null) show(state) else if (Lamp.known(activity)) silent() }
        }
    }

    /** The bulb did not answer, or this device does not know it yet: the PC may. */
    override fun refresh(activity: MainActivity) = worker.execute {
        if (!reached) main.post { ask(activity, Messages.lampGet()) {} }
    }

    override fun leave(activity: MainActivity) {
        changes.reset()
        worker.execute { Lamp.release() }
    }

    private fun silent() {
        lost = true
        Ui.say(value, Strings.LAMP_SILENT, false)
        bar?.show(activity?.let(Lamp::last)?.brightness ?: 0, false, "bulb-off")
        choose(null)
    }

    private fun choose(state: LampState?) {
        val now = scene(state)
        chips.forEachIndexed { i, chip -> chip.chosen = i == now }
    }

    /** Which of the mixes [state] is, or -1. The first that fits: the night's light is also a warm one. */
    fun scene(state: LampState?): Int = if (state?.on != true) -1 else scenes.indexOfFirst { (_, _, ask) ->
        near(ask.brightness, state.brightness) && near(ask.temp, state.temp)
    }

    private fun near(asked: Int?, there: Int) = asked == null || abs(asked - there) <= 1  // the bulb rounds

    private fun show(state: LampState?) {
        if (bar?.dragging == true || !changes.idle && state != null) return
        lost = false
        if (state?.on == true) Ui.say(value, Strings.percent(state.brightness), true)
        else Ui.say(value, if (state == null) "" else Strings.LAMP_IS_OFF, false)
        bar?.show(state?.brightness ?: 0, state?.on == true, if (state?.on == true) "bulb" else "bulb-off")
        choose(state)
        activity?.let { ActionsWidget.redraw(it) }
    }

    /** Straight to the bulb and, if it does not answer, through the PC. */
    private fun change(activity: MainActivity, ask: LampAsk, done: (LampState?) -> Unit) = worker.execute {
        val state = Lamp.change(activity, ask)
        main.post {
            if (state != null) done(state)
            else ask(activity, Messages.lampSet(ask.on, ask.brightness, ask.temp), done)
        }
    }

    private fun ask(activity: MainActivity, header: JSONObject, done: (LampState?) -> Unit) {
        if (!activity.online) {
            silent()
            return done(null)
        }
        activity.ask(header) { reply ->
            val state = reply?.header?.let { learn(activity, it) }
            if (state != null) show(state) else silent()
            done(state)
        }
    }

    /** What the PC says of the bulb: its state, and the way to it. */
    fun learn(context: Context, answer: JSONObject): LampState? {
        Lamp.learn(context, answer.optJSONObject("direct"))
        if (!answer.has("on")) return null
        return LampState(answer.optBoolean("on"), answer.optInt("brightness"), answer.optInt("temp"))
            .also { Lamp.remember(context, it) }
    }

    /** From outside the screen (the widget, the quick-settings tile). Blocks. Null if nothing reaches the bulb. */
    fun changeNow(context: Context, ask: LampAsk): LampState? = try {
        Lamp.change(context, ask) ?: runCatching {
            Link.open(context, Modules.names).use {
                learn(context, it.request(Messages.lampSet(ask.on, ask.brightness, ask.temp)).header)
            }
        }.getOrNull()
    } finally {
        Lamp.release()
    }
}
