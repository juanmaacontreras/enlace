package com.enlace.app

import com.enlace.app.modules.lamp.Bulb
import com.enlace.app.modules.lamp.Lamp
import com.enlace.app.modules.lamp.LampAsk
import com.enlace.app.modules.lamp.LampState
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import kotlin.concurrent.thread

/** The bulb's own language, against frames made by the library the PC uses (contract/fixtures.json). */
class BulbTest {
    private val fixtures = JSONObject(File("../contract/fixtures.json").readText())
    private val bulb = fixtures.getJSONObject("bulb")
    private val key = bulb.getString("key").toByteArray()
    private val iv = hex("iv")
    private val mine = hex("local_nonce")
    private val theirs = hex("remote_nonce")
    private val session = hex("session_key")

    private fun hex(name: String) = bulb.getString(name).let { text ->
        ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    private fun open(key: ByteArray, frame: ByteArray) = Bulb.open(key, frame.copyOf(18), frame.copyOfRange(18, frame.size))

    @Test fun theAgreementIsTheOneOfTheLibrary() {
        assertArrayEquals(hex("hello"), Bulb.frame(key, 1, Bulb.HELLO, mine, iv))
        assertArrayEquals(theirs, Bulb.theirNonce(key, mine, open(key, hex("answer"))))
        assertArrayEquals(hex("finish"), Bulb.frame(key, 2, Bulb.HELLO_DONE, Bulb.hmac(key, theirs), iv))
        assertArrayEquals(session, Bulb.sessionKey(key, mine, theirs))
    }

    @Test fun framesAreTheOnesOfTheLibrary() {
        assertArrayEquals(hex("query"), Bulb.frame(session, 3, Bulb.QUERY, "{}".toByteArray(), iv))
        val body = """{"protocol":5,"t":1798400000,"data":{"dps":{"22":600}}}"""
        assertArrayEquals(hex("set"), Bulb.frame(session, 4, Bulb.CONTROL, Bulb.VERSION + body.toByteArray(), iv))
        assertTrue(String(open(session, hex("state"))).endsWith(""""22":600,"23":800}}"""))
        assertThrows(IOException::class.java) { open(key, hex("state")) }
    }

    @Test fun aChangeWritesTheSameAsThePc() {
        val cases = fixtures.getJSONArray("lamp_changes")
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val ask = case.getJSONObject("ask").run {
                LampAsk(if (has("on")) getBoolean("on") else null, if (has("brightness")) getInt("brightness") else null,
                    if (has("temp")) getInt("temp") else null)
            }
            val write = Lamp.changes(case.getJSONObject("dps"), ask)
            assertTrue(case.getString("name") + ": " + write, case.getJSONObject("write").similar(write))
        }
    }

    @Test fun theStateIsReadInBothModes() {
        assertEquals(LampState(true, 60, 80), Lamp.describe(JSONObject("""{"20":true,"21":"white","22":600,"23":800}""")))
        assertEquals(LampState(false, 40, 0), Lamp.describe(JSONObject("""{"20":false,"21":"colour","22":10,"23":0,"24":"007803e80190"}""")))
    }

    /** A bulb on this machine that knows [secret], and says its state among other things. */
    private fun fake(secret: ByteArray, talk: (ServerSocket, MutableList<String>) -> Unit) {
        val written = java.util.Collections.synchronizedList(ArrayList<String>())
        ServerSocket(0, 5, InetAddress.getLoopbackAddress()).use { server ->
            thread(isDaemon = true) {
                while (true) {
                    val socket = try { server.accept() } catch (e: IOException) { return@thread }
                    runCatching {
                        val input = DataInputStream(socket.inputStream)
                        var now = secret
                        var nonce = ByteArray(0)
                        fun say(command: Int, payload: ByteArray) =
                            socket.outputStream.write(Bulb.frame(now, 1, command, payload, ByteArray(12) { 9 }))
                        while (true) {
                            val head = ByteArray(18).also(input::readFully)
                            val rest = ByteArray(ByteBuffer.wrap(head).getInt(14) + 4).also(input::readFully)
                            val payload = Bulb.open(now, head, rest)
                            when (ByteBuffer.wrap(head).getInt(10)) {
                                Bulb.HELLO -> { nonce = payload; say(Bulb.HELLO_ANSWER, ByteArray(4) + theirs + Bulb.hmac(secret, nonce)) }
                                Bulb.HELLO_DONE -> now = Bulb.sessionKey(secret, nonce, theirs)
                                Bulb.QUERY -> {
                                    say(8, Bulb.VERSION + """{"data":{"dps":{"22":5}}}""".toByteArray())  // a report nobody asked for
                                    say(Bulb.QUERY, ByteArray(4) + """{"dps":{"20":true,"21":"white","22":600,"23":800}}""".toByteArray())
                                }
                                Bulb.CONTROL -> {
                                    written.add(String(payload, 15, payload.size - 15))
                                    say(8, Bulb.VERSION + "{}".toByteArray())
                                    say(Bulb.CONTROL, ByteArray(4))
                                }
                            }
                        }
                    }
                    socket.close()
                }
            }
            talk(server, written)
        }
    }

    @Test fun aWholeConversation() = fake(key) { server, written ->
        Bulb.connect("127.0.0.1", String(key), server.localPort).use {
            assertEquals(LampState(true, 60, 80), Lamp.describe(it.read()))
            it.write(JSONObject().put("22", 150), seconds = 7)
            assertEquals(LampState(true, 60, 80), Lamp.describe(it.read()))
        }
        assertTrue(JSONObject("""{"protocol":5,"t":7,"data":{"dps":{"22":150}}}""").similar(JSONObject(written.single())))
    }

    @Test fun aBulbWithAnotherKeyIsRefused() = fake("another-key-1234".toByteArray()) { server, _ ->
        assertThrows(IOException::class.java) { Bulb.connect("127.0.0.1", String(key), server.localPort) }
    }
}
