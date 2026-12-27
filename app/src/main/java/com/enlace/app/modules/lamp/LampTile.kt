package com.enlace.app.modules.lamp

import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.enlace.app.Ui
import com.enlace.app.modules.actions.ActionsWidget
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** The light, off and on from the quick settings, with or without the PC. */
class LampTile : TileService() {
    private val main = Handler(Looper.getMainLooper())

    override fun onStartListening() {
        show(Lamp.last(this))
        inTurn { Lamp.read(this).also { Lamp.release() } }
    }

    override fun onClick() {
        flip {
            val on = qsTile?.state != Tile.STATE_ACTIVE  // the opposite of what is seen, also with a change on its way
            qsTile?.apply { state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE; updateTile() }
            inTurn {
                LampModule.changeNow(this, LampAsk(on = on))
                Lamp.last(this)
            }
        }
    }

    /** One at a time. What it comes back with is shown, unless something else was asked meanwhile. */
    private fun inTurn(work: () -> LampState?) {
        val mine = ++asked
        queue.execute {
            val state = work()
            main.post {
                if (mine == asked && state != null) show(state)
                ActionsWidget.redraw(this)
            }
        }
    }

    private fun show(state: LampState?) {
        val tile = qsTile ?: return
        tile.state = if (state?.on == true) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    private companion object {
        val flip = Ui.Once()
        var asked = 0
        val queue: ExecutorService = Executors.newSingleThreadExecutor()
    }
}
