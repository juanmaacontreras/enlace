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
import com.enlace.app.modules.mic.MicService
import org.json.JSONObject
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
    private const val WAKES = 30_000L  // what it usually takes, and what going off and coming back do
    private const val GOES = 8_000L
    private const val RETURNS = 45_000L
    private const val AGAIN = 4_000L
    @Volatile private var askedAt = 0L

    override fun corner(activity: MainActivity): View =
        Ui.round(activity, "power", Strings.POWER, R.color.card) { menu(activity) }

    /** With the PC off this is what the screen is about: turning it on. While it goes off it says so, in the same place. */
    override fun card(activity: MainActivity): View? {
        val dial = Ui.Dial(activity, "power")
        activity.leaving?.let {
            if (it.returns) dial.busy(Strings.POWER_RESTARTING, "", it.since, RETURNS)
            else dial.busy(Strings.POWER_TURNING_OFF, "", it.since, GOES)
            return dial
        }
        if (!activity.off) return null
        val way = Prefs.json(activity, WAKE)
        if (way == null) {  // linked before it could, and never seen on since
            dial.idle(Strings.POWER_UNKNOWN, Strings.POWER_UNKNOWN_ABOUT)
            return dial
        }
        if (!way.optBoolean("wakes")) return null
        fun show() {
            if (waking) dial.busy(Strings.POWER_WAKING, Strings.POWER_WAKING_ABOUT, askedAt, WAKES)
            else dial.ready(Strings.POWER_ON, if (askedAt == 0L) "" else Strings.POWER_NO_ANSWER, Strings.POWER_WAKE) {
                Ui.Sheet(activity, Strings.powerConfirm(Strings.POWER_ON)).choice(Strings.POWER_ON) { turnOn(activity, way) }.show()
            }
        }
        show()
        if (waking) dial.postDelayed(::show, askedAt + PATIENCE - System.currentTimeMillis())
        return dial
    }

    private val waking get() = System.currentTimeMillis() - askedAt < PATIENCE

    private fun turnOn(activity: MainActivity, way: JSONObject) {
        if (waking || activity.there) return  // it came on by itself while this was being asked
        val mine = System.currentTimeMillis()
        askedAt = mine
        activity.render()  // not only this card: another may have taken its place meanwhile
        activity.hurry(PATIENCE)
        thread(name = "enlace-wake") { wake(way.optString("mac"), way.optString("broadcast"), mine) }
    }

    override fun open(activity: MainActivity) {
        val left = askedAt + PATIENCE - System.currentTimeMillis()
        if (left > 0) activity.hurry(left)  // he left and came back while it starts
        else askedAt = 0  // that it did not answer is old news
    }

    override fun refresh(activity: MainActivity) {
        askedAt = 0  // it is on
        activity.ask(Messages.powerGet()) { reply ->
            reply?.header?.takeIf { it.has("mac") }?.let { Prefs.putJson(activity, WAKE, it) }
        }
    }

    private fun menu(activity: MainActivity) {
        Ui.Sheet(activity, Prefs.pc(activity)?.name ?: Strings.POWER).tiles(
            Triple("lock", Strings.POWER_LOCK) { lock(activity) },
            Triple("restart", Strings.POWER_RESTART) { confirm(activity, "restart", Strings.POWER_RESTART) },
            Triple("power", Strings.POWER_OFF) { confirm(activity, "off", Strings.POWER_OFF) },
        ).show()
    }

    private fun lock(activity: MainActivity) = activity.ask(Messages.powerDo("lock")) { reply ->
        say(activity, if (reply?.header?.optBoolean("ok") == true) Strings.POWER_LOCKED else Strings.ACTION_FAILED)
    }

    private fun say(activity: MainActivity, text: String) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()

    /** Both close whatever is open on the PC. */
    private fun confirm(activity: MainActivity, what: String, label: String) {
        val returns = what == "restart"
        val back = !returns && Prefs.json(activity, WAKE)?.optBoolean("wakes") == true
        Ui.Sheet(activity, Strings.powerConfirm(label), Strings.POWER_CLOSES + if (back) " " + Strings.POWER_COMES_BACK else "")
            .choice(label) { goodbye(activity, what, returns) }.show()
    }

    private fun goodbye(activity: MainActivity, what: String, returns: Boolean) {
        if (!activity.online) return say(activity, Strings.WIDGET_UNREACHABLE)  // it left while this was being asked
        activity.ask(Messages.powerDo(what)) { reply ->
            // One that goes off may hang up before it answers: only its "no" is a failure for sure.
            if (reply != null && !reply.header.optBoolean("ok")) return@ask say(activity, Strings.ACTION_FAILED)
            askedAt = 0
            if (!returns && MicService.state != MicService.State.OFF) MicService.stop(activity)  // or it would try to come back
            activity.leaves(MainActivity.Leaving(if (returns) Strings.PC_RESTARTING else Strings.PC_TURNING_OFF, returns, heard = reply != null))
        }
    }

    /**
     * Again and again until it answers: the packet is lost on a PC that is still turning off, which is when the
     * button appears. One that is already on takes no notice.
     */
    private fun wake(mac: String, broadcast: String, mine: Long) {
        val packet = magic(mac) ?: return
        while (askedAt == mine && System.currentTimeMillis() - mine < PATIENCE) {
            runCatching {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    for (host in listOf(broadcast, "255.255.255.255").filter { it.isNotEmpty() }.distinct()) {
                        runCatching { socket.send(DatagramPacket(packet, packet.size, InetAddress.getByName(host), 9)) }
                    }
                }
            }
            Thread.sleep(AGAIN)
        }
    }

    /** Six bytes of ones and the hardware address sixteen times. */
    fun magic(mac: String): ByteArray? {
        val address = mac.split(":").map { it.toIntOrNull(16)?.toByte() ?: return null }
        if (address.size != 6) return null
        return ByteArray(6) { -1 } + ByteArray(96) { address[it % 6] }
    }
}
