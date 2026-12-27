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
import java.io.File
import java.io.IOException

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

    @Test fun aWholeConversation() = FakeBulb(key).use { fake ->
        Bulb.connect("127.0.0.1", String(key), fake.port).use {
            assertEquals(LampState(true, 60, 80), Lamp.describe(it.read()))
            it.write(JSONObject().put("22", 150), seconds = 7)
            assertEquals(LampState(true, 15, 80), Lamp.describe(it.read()))
        }
        assertTrue(JSONObject("""{"protocol":5,"t":7,"data":{"dps":{"22":150}}}""").similar(JSONObject(fake.written.single())))
    }

    @Test fun aBulbWithAnotherKeyIsRefused() {
        FakeBulb("another-key-1234".toByteArray()).use { fake ->
            assertThrows(IOException::class.java) { Bulb.connect("127.0.0.1", String(key), fake.port) }
        }
    }
}
