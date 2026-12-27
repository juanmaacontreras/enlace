package com.enlace.app.modules.share

import android.view.View
import android.widget.Toast
import com.enlace.app.MainActivity
import com.enlace.app.R
import com.enlace.app.Strings
import com.enlace.app.Ui
import com.enlace.app.core.Module
import kotlin.concurrent.thread

/**
 * share: something on this device lands in the PC's clipboard. It is used from the other apps
 * ([ShareActivity]); the screen only says when something is waiting for the PC, and delivers it.
 */
object ShareModule : Module {
    override val name = "share"

    override fun card(activity: MainActivity): View? {
        val count = Outbox.count(activity)
        if (count == 0) return null
        return Ui.card(activity).apply {
            addView(Ui.row(activity).apply {
                addView(Ui.icon(activity, "share", R.color.paused), Ui.place(activity, Ui.dp(activity, 22f), Ui.dp(activity, 22f)))
                addView(Ui.text(activity, plural(count, Strings.SHARE_WAITING_ONE, Strings.SHARE_WAITING_MANY), 15f, R.color.ink),
                    Ui.place(activity, 0, -2, 1f, start = 12f))
            })
        }
    }

    /** The PC is reachable: deliver what was shared while it was not. */
    override fun refresh(activity: MainActivity) {
        val app = activity.applicationContext
        if (Outbox.count(app) == 0) return
        thread(name = "enlace-outbox") {
            val sent = Sender.flush(app)
            if (sent > 0) activity.runOnUiThread {
                Toast.makeText(app, plural(sent, Strings.SHARE_FLUSHED_ONE, Strings.SHARE_FLUSHED_MANY), Toast.LENGTH_LONG).show()
                activity.render()
            }
        }
    }

    private fun plural(n: Int, one: String, many: String) = if (n == 1) one else many.format(n)
}
