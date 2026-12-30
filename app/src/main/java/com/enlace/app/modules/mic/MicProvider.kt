package com.enlace.app.modules.mic

import android.app.PendingIntent
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import org.json.JSONObject

/**
 * The microphone for Inicio, his home screen, and for nobody else: whether it is on, and what to send to change it. What
 * goes through is in contract/inicio.json, the same file in both repos. It is a PendingIntent and not an order because
 * Android only lets a microphone start from something on the screen, and there the one on the screen is Inicio.
 */
class MicProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val context = context ?: return null
        if (!fromInicio(context)) throw SecurityException("only for Inicio")
        return when (method) {
            "state" -> Bundle().apply { putString("state", state(MicService.state).toString()) }
            "toggle" -> Bundle().apply {
                putParcelable("touch", PendingIntent.getActivity(context, 0,
                    Intent(context, MicStartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE))
            }
            else -> null
        }
    }

    private fun fromInicio(context: Context): Boolean = Build.VERSION.SDK_INT >= 28 && callingPackage == INICIO &&
        context.packageManager.hasSigningCertificate(INICIO, KEY.chunked(2).map { it.toInt(16).toByte() }.toByteArray(),
            PackageManager.CERT_INPUT_SHA256)

    override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?) = null
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0

    companion object {
        const val AUTHORITY = "com.enlace.app.inicio"
        const val INICIO = "com.inicio.app"
        const val KEY = "7027921c60efc169eac7673c8196bf547a54456377b95f84784c34bd39c8f782"
        const val CHANGED = "com.inicio.app.CHANGED"
        private var told = MicService.State.OFF

        fun state(state: MicService.State): JSONObject = JSONObject().put("mic", state.name.lowercase())

        /** That it changed, not how: whoever hears it has to come and ask, and only Inicio is answered. Main thread. */
        fun changed(context: Context) {
            if (MicService.state == told) return
            told = MicService.state
            context.sendBroadcast(Intent(CHANGED).setPackage(INICIO).addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra("from", AUTHORITY))
        }
    }
}
