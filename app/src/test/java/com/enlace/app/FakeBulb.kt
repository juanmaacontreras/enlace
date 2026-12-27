package com.enlace.app

import com.enlace.app.modules.lamp.Bulb
import org.json.JSONObject
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.util.Collections
import kotlin.concurrent.thread

/** A bulb on this machine that knows [secret]: it starts as [dps], does what it is told, keeps a list of it, and also says things nobody asked. */
class FakeBulb(private val secret: ByteArray, port: Int = 0,
               dps: String = """{"20":true,"21":"white","22":600,"23":800}""") : AutoCloseable {
    private val server = ServerSocket(port, 5, InetAddress.getLoopbackAddress())
    private val nonce = ByteArray(16) { 7 }
    private val state = JSONObject(dps)
    val port get() = server.localPort
    val written: MutableList<String> = Collections.synchronizedList(ArrayList())

    init {
        thread(isDaemon = true) {
            while (true) {
                val socket = try { server.accept() } catch (e: IOException) { return@thread }
                runCatching {
                    val input = DataInputStream(socket.inputStream)
                    var now = secret
                    var theirs = ByteArray(0)
                    fun say(command: Int, payload: ByteArray) =
                        socket.outputStream.write(Bulb.frame(now, 1, command, payload, ByteArray(12) { 9 }))
                    while (true) {
                        val head = ByteArray(18).also(input::readFully)
                        val rest = ByteArray(ByteBuffer.wrap(head).getInt(14) + 4).also(input::readFully)
                        val payload = Bulb.open(now, head, rest)
                        when (ByteBuffer.wrap(head).getInt(10)) {
                            Bulb.HELLO -> { theirs = payload; say(Bulb.HELLO_ANSWER, ByteArray(4) + nonce + Bulb.hmac(secret, theirs)) }
                            Bulb.HELLO_DONE -> now = Bulb.sessionKey(secret, theirs, nonce)
                            Bulb.QUERY -> {
                                say(8, Bulb.VERSION + """{"data":{"dps":{"22":5}}}""".toByteArray())  // a report nobody asked for
                                say(Bulb.QUERY, ByteArray(4) + """{"dps":$state}""".toByteArray())
                            }
                            Bulb.CONTROL -> {
                                val told = String(payload, 15, payload.size - 15)
                                written.add(told)
                                JSONObject(told).getJSONObject("data").getJSONObject("dps").let { for (key in it.keys()) state.put(key, it.get(key)) }
                                say(8, Bulb.VERSION + "{}".toByteArray())
                                say(Bulb.CONTROL, ByteArray(4))
                            }
                        }
                    }
                }
                socket.close()
            }
        }
    }

    override fun close() = server.close()
}
