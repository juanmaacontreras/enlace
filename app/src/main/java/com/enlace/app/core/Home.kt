package com.enlace.app.core

import android.content.Context
import android.net.ConnectivityManager
import java.net.Inet4Address
import java.net.InetAddress

/** Is this device on the network where the PC lives? Tells "the PC is off" from "I am not at home". */
object Home {
    /** For the screens drawn without a device, which has no network at all. */
    internal var pretend: Boolean? = null

    fun at(context: Context, host: String): Boolean {
        pretend?.let { return it }
        val manager = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")  // all of them: with mobile data on, the Wi-Fi may not be the active one
        return manager.allNetworks.any { network ->
            manager.getLinkProperties(network)?.linkAddresses.orEmpty().any {
                it.address is Inet4Address && it.prefixLength >= 16 && near(it.address.address, it.prefixLength, host)
            }
        }
    }

    /** Is [host], written as an IPv4 address, in the network of [address]? Never looks a name up. */
    fun near(address: ByteArray, prefix: Int, host: String): Boolean {
        if (!host.matches(Regex("""\d{1,3}(\.\d{1,3}){3}"""))) return false
        val other = runCatching { InetAddress.getByName(host).address }.getOrNull() ?: return false
        fun bits(bytes: ByteArray) = bytes.fold(0) { all, byte -> all shl 8 or (byte.toInt() and 0xFF) }
        return prefix in 1..32 && (bits(address) xor bits(other)) ushr (32 - prefix) == 0
    }
}
