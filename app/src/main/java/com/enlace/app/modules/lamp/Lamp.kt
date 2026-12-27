package com.enlace.app.modules.lamp

import android.content.Context
import com.enlace.app.core.Prefs
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.roundToInt

/** The bulb as the app shows it. */
data class LampState(val on: Boolean, val brightness: Int, val temp: Int)

/** What to change; null stays as it is. A scene is one of these. */
data class LampAsk(val on: Boolean? = null, val brightness: Int? = null, val temp: Int? = null)

/**
 * The bulb, straight from this device. The PC hands over its address and key while it is on
 * (they stay in the app's private storage), and from then on the light works with the PC off.
 */
object Lamp {
    private const val DIRECT = "lamp_direct"
    private const val LAST = "lamp_last"
    private var open: Bulb? = null
    private var dps: JSONObject? = null
    private var readAt = 0L

    fun known(context: Context) = Prefs.json(context, DIRECT) != null

    /** From the PC's answer; [direct] is null when the PC has not found the bulb either. */
    fun learn(context: Context, direct: JSONObject?) {
        if (direct != null && direct.optDouble("version") == 3.5) Prefs.putJson(context, DIRECT, direct)
    }

    fun last(context: Context): LampState? = Prefs.json(context, LAST)?.let {
        LampState(it.optBoolean("on"), it.optInt("brightness"), it.optInt("temp"))
    }

    fun remember(context: Context, state: LampState) = Prefs.putJson(context, LAST, JSONObject()
        .put("on", state.on).put("brightness", state.brightness).put("temp", state.temp))

    /** The state now, or null if the bulb cannot be reached from here. Blocks. */
    fun read(context: Context): LampState? = talk(context) { bulb ->
        look(bulb)
    }

    /** Makes the change and returns the state after it, or null. Blocks. */
    fun change(context: Context, ask: LampAsk): LampState? = talk(context) { bulb ->
        // Something else may have moved the light since: only what was read a moment ago is trusted.
        val before = dps?.takeIf { System.currentTimeMillis() - readAt < 5000 } ?: look(bulb)
        val write = changes(before, ask)
        if (write.length() > 0) bulb.write(write)
        JSONObject(before.toString()).also { after ->
            for (key in write.keys()) after.put(key, write.get(key))
            dps = after
        }
    }

    private fun look(bulb: Bulb): JSONObject = bulb.read().also {
        dps = it
        readAt = System.currentTimeMillis()
    }

    /** Hang up: the bulb only takes a few connections, and the PC's bar uses one too. */
    @Synchronized fun release() {
        open?.close()
        open = null
        dps = null
    }

    /** Over the connection that is open, or a new one if there is none or it died. */
    @Synchronized private fun talk(context: Context, action: (Bulb) -> JSONObject): LampState? {
        val way = Prefs.json(context, DIRECT) ?: return null
        repeat(2) {
            val reused = open != null
            try {
                val bulb = open ?: Bulb.connect(way.getString("ip"), way.getString("key")).also { open = it }
                return describe(action(bulb)).also { remember(context, it) }
            } catch (e: Exception) {
                release()
                if (!reused) return null
            }
        }
        return null
    }

    // --- the meaning of the data points; the same as pc/src/enlace/lamps.py (contract/fixtures.json) ---

    fun describe(dps: JSONObject): LampState {
        val colour = colour(dps)
        val bright = if (colour != null) colour.substring(8).toInt(16) else dps.optInt("22")
        return LampState(dps.optBoolean("20"), (bright / 10f).roundToInt(), (dps.optInt("23") / 10f).roundToInt())
    }

    /** The data points to write so that the bulb ends up as asked. Setting a level also turns it on. */
    fun changes(dps: JSONObject, ask: LampAsk): JSONObject {
        val out = JSONObject()
        val bright = ask.brightness?.let { max(10, it.coerceIn(0, 100) * 10) }
        val colour = colour(dps)
        if (ask.temp != null) {
            out.put("21", "white").put("23", ask.temp.coerceIn(0, 100) * 10)
            if (bright != null) out.put("22", bright)
        } else if (bright != null) {
            if (colour != null) out.put("24", colour.take(8) + "%04x".format(bright)) else out.put("22", bright)
        }
        val on = ask.on ?: if (out.length() > 0) true else null
        if (on != null && on != dps.optBoolean("20")) out.put("20", on)
        return out
    }

    private fun colour(dps: JSONObject): String? =
        dps.optString("24").takeIf { dps.optString("21") == "colour" && it.length == 12 }
}
