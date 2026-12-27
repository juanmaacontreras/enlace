package com.enlace.app.modules.sound

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.enlace.app.Latest
import com.enlace.app.LevelBar
import com.enlace.app.MainActivity
import com.enlace.app.R
import com.enlace.app.Strings
import com.enlace.app.Ui
import com.enlace.app.core.Messages
import com.enlace.app.core.Module
import com.enlace.app.core.Prefs
import com.enlace.app.modules.actions.ActionsWidget
import org.json.JSONObject

/**
 * sound: the PC's volume, and what is playing there. Every answer brings the whole state, so what is
 * seen is what the PC has, also when it is changed from its own keyboard.
 */
object SoundModule : Module {
    override val name = "sound"
    override val second = true
    private const val LAST = "sound_last"

    private var bar: LevelBar? = null
    private var value: TextView? = null
    private var player: LinearLayout? = null
    private var activity: MainActivity? = null
    private var drawn = ""
    private val asks = Latest<JSONObject> { header, next ->
        activity?.ask(header) { reply ->
            next()
            reply?.header?.let(::arrived)
        } ?: next()
    }

    override fun card(activity: MainActivity): View? {
        this.activity = activity
        bar = null
        value = null
        player = null
        drawn = ""
        if (!activity.online) return null
        val card = Ui.card(activity)
        value = Ui.head(card, Strings.SOUND)
        bar = LevelBar(activity, Strings.SOUND, 0, { level ->
            Ui.say(value, Strings.percent(level), true)
            asks.ask(Messages.soundVolume(level))
        }, { asks.ask(Messages.soundMute(last(activity)?.optBoolean("muted") != true)) })
        card.addView(bar, Ui.place(activity, -1, -2, top = 14f))
        player = Ui.row(activity).also { card.addView(it, Ui.place(activity, -1, -2)) }
        show(last(activity))
        return card
    }

    override fun refresh(activity: MainActivity) {
        this.activity = activity
        if (asks.idle) asks.ask(Messages.soundGet())
    }

    override fun tick(activity: MainActivity) = refresh(activity)

    override fun leave(activity: MainActivity) = asks.reset()

    fun last(context: Context): JSONObject? = Prefs.json(context, LAST)

    fun remember(context: Context, state: JSONObject) = Prefs.putJson(context, LAST, state)

    private fun arrived(state: JSONObject) {
        val screen = activity ?: return
        if (state.optString("type") != "state" || !asks.idle) return
        remember(screen, state)
        show(state)
        ActionsWidget.redraw(screen)
    }

    private fun show(state: JSONObject?) {
        val muted = state?.optBoolean("muted") == true
        val volume = state?.optInt("volume") ?: 0
        if (bar?.dragging != true) {
            if (state?.has("volume") == true && !muted) Ui.say(value, Strings.percent(volume), true)
            else Ui.say(value, if (muted) Strings.SOUND_MUTED else "", false)
            bar?.show(volume, !muted, if (muted) "mute" else "volume-up")
        }
        playing(state?.optJSONObject("player"))
    }

    private fun playing(now: JSONObject?) {
        val row = player ?: return
        if (now?.toString().orEmpty() == drawn) return
        drawn = now?.toString().orEmpty()
        row.removeAllViews()
        if (now == null) return
        val context = row.context
        val artist = now.optString("artist")
        row.setPadding(0, Ui.dp(context, 14f), 0, 0)
        row.addView(Ui.column(context).apply {
            for ((text, size, color) in listOf(
                Triple(now.optString("title"), 15f, R.color.ink),
                Triple(if (artist.isEmpty()) now.optString("app") else artist + " · " + now.optString("app"), 13f, R.color.muted),
            )) addView(Ui.text(context, text, size, color, bold = size == 15f).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }, Ui.place(context, 0, -2, 1f))
        val side = Ui.dp(context, 44f)
        val playing = now.optBoolean("playing")
        row.addView(Ui.round(context, if (playing) "pause" else "play", if (playing) Strings.SOUND_PAUSE else Strings.SOUND_PLAY) {
            flip { press("play-pause") }
        }, Ui.place(context, side, side, start = 12f))
        if (now.optBoolean("next", true)) row.addView(Ui.round(context, "next", Strings.SOUND_NEXT) {}
            .apply { setOnClickListener { press("next") } }, Ui.place(context, side, side, start = 10f))
    }

    private val flip = Ui.Once()  // the button is drawn again with each answer, and would forget

    /** Not through [asks], which keeps only the last: three presses are three songs. */
    private fun press(what: String) = activity?.ask(Messages.soundPlayer(what)) { it?.header?.let(::arrived) }
}
