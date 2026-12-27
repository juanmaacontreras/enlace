package com.enlace.app.modules.actions

import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import com.enlace.app.MainActivity
import com.enlace.app.Strings
import com.enlace.app.Ui
import com.enlace.app.core.Messages
import com.enlace.app.core.Module
import com.enlace.app.core.Prefs
import org.json.JSONArray
import org.json.JSONObject

/**
 * actions: buttons that run a command on the PC. The list comes from the PC
 * (~/.config/enlace/actions.toml) every time the screen opens, so a new
 * button never needs a new version of this app. With an empty list there is no card.
 */
object ActionsModule : Module {
    override val name = "actions"
    override val second = true
    private const val LAST = "actions_last"
    private const val COLUMNS = 3

    override fun card(activity: MainActivity): View? {
        val list = last(activity)
        if (!activity.online || list.length() == 0) return null
        val card = Ui.card(activity)
        Ui.head(card, Strings.ACTIONS)
        var row: LinearLayout? = null
        for (i in 0 until list.length()) {
            val action = list.getJSONObject(i)
            if (i % COLUMNS == 0) row = Ui.row(activity).also {
                it.weightSum = COLUMNS.toFloat()
                card.addView(it, Ui.place(activity, -1, -2, top = if (i == 0) 14f else 8f))
            }
            row!!.addView(Ui.chip(activity, action.optString("icon"), action.optString("label")) { run(activity, action.optString("id")) },
                Ui.place(activity, 0, -2, 1f, start = if (i % COLUMNS == 0) 0f else 8f))
        }
        return card
    }

    override fun refresh(activity: MainActivity) = activity.ask(Messages.actionsList()) { reply ->
        val list = reply?.header?.optJSONArray("actions") ?: return@ask
        if (list.toString() == last(activity).toString()) return@ask
        Prefs.putJson(activity, LAST, JSONObject().put("actions", list))
        activity.render()
    }

    private fun last(activity: MainActivity) = Prefs.json(activity, LAST)?.optJSONArray("actions") ?: JSONArray()

    private fun run(activity: MainActivity, id: String) = activity.ask(Messages.actionsRun(id)) { reply ->
        if (reply?.header?.optBoolean("ok") != true) {
            Toast.makeText(activity, Strings.ACTION_FAILED, Toast.LENGTH_SHORT).show()
        }
    }
}
