package com.enlace.app.modules.lamp

import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.enlace.app.modules.actions.ActionsWidget
import kotlin.concurrent.thread

/** The light, off and on from the quick settings, with or without the PC. */
class LampTile : TileService() {
    private val main = Handler(Looper.getMainLooper())

    override fun onStartListening() {
        show(Lamp.last(this))
        thread(name = "enlace-lamp-tile") {
            val state = Lamp.read(this)
            Lamp.release()
            if (state != null) main.post { show(state) }
        }
    }

    override fun onClick() {
        val on = Lamp.last(this)?.on != true
        qsTile?.apply { state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE; updateTile() }
        thread(name = "enlace-lamp-tile") {
            LampModule.changeNow(this, LampAsk(on = on))
            main.post {
                show(Lamp.last(this))
                ActionsWidget.redraw(this)
            }
        }
    }

    private fun show(state: LampState?) {
        val tile = qsTile ?: return
        tile.state = if (state?.on == true) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
