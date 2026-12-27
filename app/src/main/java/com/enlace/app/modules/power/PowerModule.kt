package com.enlace.app.modules.power

import android.view.View
import android.widget.Toast
import com.enlace.app.MainActivity
import com.enlace.app.R
import com.enlace.app.Strings
import com.enlace.app.Ui
import com.enlace.app.core.Messages
import com.enlace.app.core.Module
import com.enlace.app.core.Prefs
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.concurrent.thread

/**
 * power: turns the PC off (or locks it, or restarts it) from the corner of the screen and, when it is
 * off, turns it on: its network card listens for a packet with its own address (wake-on-LAN). What that
 * takes is learned from the PC while it is on.
 */
object PowerModule : Module {
    override val name = "power"
    private const val WAKE = "wake"
    private const val PATIENCE = 90_000L  // from the packet to a session with the service running
    private var askedAt = 0L

    override fun corner(activity: MainActivity): View =
        Ui.round(activity, "power", Strings.POWER, R.color.card) { menu(activity) }

    override fun card(activity: MainActivity): View? {
        if (activity.online) return null
        val way = Prefs.json(activity, WAKE)?.takeIf { it.optBoolean("wakes") } ?: return null
        if (activity.away) return null
        val hero = Ui.Hero(activity, "power")
        fun show() {
            val waited = System.currentTimeMillis() - askedAt
            when {
                askedAt == 0L -> hero.show(Strings.POWER_WAKE, "", true)
                waited < PATIENCE -> hero.show(Strings.POWER_WAKING, Strings.POWER_WAKING_ABOUT, false)
                else -> hero.show(Strings.POWER_WAKE, Strings.POWER_NO_ANSWER, true)
            }
        }
        show()
        hero.setOnClickListener {
            askedAt = System.currentTimeMillis()
            show()
            activity.hurry(PATIENCE)
            hero.postDelayed(::show, PATIENCE)
            thread(name = "enlace-wake") { wake(way.optString("mac"), way.optString("broadcast")) }
        }
        return hero
    }

    override fun refresh(activity: MainActivity) {
        askedAt = 0  // it is on
        activity.ask(Messages.powerGet()) { reply ->
            reply?.header?.takeIf { it.has("mac") }?.let { Prefs.putJson(activity, WAKE, it) }
        }
    }

    private fun menu(activity: MainActivity) {
        Ui.Sheet(activity, Prefs.pc(activity)?.name ?: Strings.POWER)
            .line("lock", Strings.POWER_LOCK) { ask(activity, "lock") }
            .line("restart", Strings.POWER_RESTART) { confirm(activity, "restart", Strings.POWER_RESTART) }
            .line("power", Strings.POWER_OFF) { confirm(activity, "off", Strings.POWER_OFF) }
            .show()
    }

    /** Both close whatever is open on the PC. */
    private fun confirm(activity: MainActivity, what: String, label: String) =
        Ui.Sheet(activity, Strings.powerConfirm(label)).choice(label) { ask(activity, what) }.show()

    private fun ask(activity: MainActivity, what: String) = activity.ask(Messages.powerDo(what)) { reply ->
        // A PC that goes off may hang up before it answers: only its "no" is a failure.
        if (reply != null && !reply.header.optBoolean("ok")) {
            Toast.makeText(activity, Strings.ACTION_FAILED, Toast.LENGTH_SHORT).show()
        }
    }

    private fun wake(mac: String, broadcast: String) {
        val packet = magic(mac) ?: return
        runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                repeat(3) {
                    for (host in listOf(broadcast, "255.255.255.255").filter { it.isNotEmpty() }) {
                        runCatching { socket.send(DatagramPacket(packet, packet.size, InetAddress.getByName(host), 9)) }
                    }
                    Thread.sleep(200)
                }
            }
        }
    }

    /** Six bytes of ones and the hardware address sixteen times. */
    fun magic(mac: String): ByteArray? {
        val address = mac.split(":").map { it.toIntOrNull(16)?.toByte() ?: return null }
        if (address.size != 6) return null
        return ByteArray(6) { -1 } + ByteArray(96) { address[it % 6] }
    }
}
