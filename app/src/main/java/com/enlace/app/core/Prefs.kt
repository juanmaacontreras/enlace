package com.enlace.app.core

import android.content.Context
import android.os.Build
import android.provider.Settings
import org.json.JSONObject
import java.util.UUID

/** What the device remembers: who it is and which PC it is linked to. */
object Prefs {
    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("enlace", Context.MODE_PRIVATE)

    fun deviceId(context: Context): String {
        val p = prefs(context)
        p.getString("device_id", null)?.let { return it }
        val id = UUID.randomUUID().toString()
        p.edit().putString("device_id", id).apply()
        return id
    }

    fun deviceName(context: Context): String =
        Settings.Global.getString(context.contentResolver, "device_name")
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL ?: "Android"

    fun pc(context: Context): Pc? {
        val p = prefs(context)
        val id = p.getString("pc_id", null) ?: return null
        return Pc(
            id, p.getString("pc_name", "") ?: "", p.getString("pc_host", "") ?: "",
            p.getInt("pc_port", Protocol.PORT), p.getString("pc_fp", "") ?: "",
            p.getString("pc_token", "") ?: "",
        )
    }

    fun save(context: Context, pc: Pc) {
        prefs(context).edit()
            .putString("pc_id", pc.id).putString("pc_name", pc.name)
            .putString("pc_host", pc.host).putInt("pc_port", pc.port)
            .putString("pc_fp", pc.fingerprint).putString("pc_token", pc.token)
            .apply()
    }

    /** What a module remembers between openings: the bulb's way, how to wake the PC, the last levels. */
    fun json(context: Context, key: String): JSONObject? =
        prefs(context).getString(key, null)?.let { runCatching { JSONObject(it) }.getOrNull() }

    fun putJson(context: Context, key: String, value: JSONObject) =
        prefs(context).edit().putString(key, value.toString()).apply()

    /** What the PC could do the last time it answered: the screen draws itself before asking. */
    fun modules(context: Context): Set<String> =
        prefs(context).getStringSet("pc_modules", null) ?: Modules.names.toSet()

    fun putModules(context: Context, names: Set<String>) =
        prefs(context).edit().putStringSet("pc_modules", names).apply()

    /** Forgets the PC and everything learned from it, except who this device is. */
    fun unlink(context: Context) {
        val id = deviceId(context)
        prefs(context).edit().clear().putString("device_id", id).apply()
    }
}
