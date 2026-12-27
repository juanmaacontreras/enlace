package com.enlace.app

import com.enlace.app.core.Device
import com.enlace.app.core.Discovery
import com.enlace.app.core.Link
import com.enlace.app.core.LinkException
import com.enlace.app.core.Messages
import com.enlace.app.core.PairUri
import com.enlace.app.core.Protocol
import com.enlace.app.modules.lamp.Bulb
import com.enlace.app.modules.lamp.Lamp
import com.enlace.app.modules.power.PowerModule
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * The app's real connection code against the real PC service, over real TLS.
 * Run by tools/interop.sh, which starts the service and passes its pairing
 * link; on a plain `gradle test` it skips itself.
 */
class LinkInteropTest {
    private val uri = System.getProperty("enlace.interop") ?: ""
    private val modules = listOf("actions", "inbox", "lamp", "mic", "power", "share", "sound")
    private val device = Device("interop-device", "Interop")

    private fun contract(name: String) =
        JSONObject(File("../contract/fixtures.json").readText()).getJSONObject("pc_sends").getJSONObject(name)

    /** The real bulb, without the PC: reads it, and writes what it already had. tools/interop.sh --lamp */
    @Test fun theBulbItself() {
        val way = System.getProperty("enlace.interop.lamp").orEmpty().split("|")
        assumeTrue(way.size == 2)
        Bulb.connect(way[0], way[1]).use { bulb ->
            val before = bulb.read()
            assertTrue("no switch in $before", before.has("20"))
            bulb.write(JSONObject().put("20", before.getBoolean("20")))
            assertEquals(Lamp.describe(before), Lamp.describe(bulb.read()))
        }
        try {
            Bulb.connect(way[0], "0123456789abcdef").close()
            fail("the bulb took another key")
        } catch (expected: java.io.IOException) {
        }
    }

    @Test fun pairThenUseEveryModule() {
        assumeTrue(uri.isNotEmpty())
        val target = PairUri.parse(uri)!!

        // Pairing: the QR's code buys a token, once.
        val paired = Link.connect(target.pc, device, modules, pair = target.code)
        val pc = paired.pc
        assertTrue(pc.token.isNotEmpty())
        assertEquals(modules.toSet(), paired.modules)
        paired.close()
        try {
            Link.connect(target.pc, device, modules, pair = target.code)
            fail("the pairing code worked twice")
        } catch (e: LinkException) {
            assertEquals(LinkException.BAD_PAIR_CODE, e.code)
        }

        // A stranger, and a PC that is not the one in the QR.
        try {
            Link.connect(pc.copy(token = "made-up"), device, modules, pair = null)
            fail("a made-up token was accepted")
        } catch (e: LinkException) {
            assertEquals(LinkException.UNAUTHORIZED, e.code)
        }
        try {
            Link.connect(pc.copy(fingerprint = "00".repeat(32), id = "nobody"), device, modules, pair = null)
            fail("a PC with another certificate was trusted")
        } catch (e: LinkException) {
            assertEquals(LinkException.UNREACHABLE, e.code)
        }

        // Finding the PC again after its address changed.
        assertNotNull(Discovery.find(pc.id, pc.port))
        val moved = Link.connect(pc.copy(host = "192.0.2.77"), device, modules, pair = null)
        assertTrue(moved.pc.host != "192.0.2.77")
        moved.close()

        Link.connect(pc, device, modules, pair = null).use { link ->
            // actions: the list comes from the PC, and a button runs there.
            val list = link.request(Messages.actionsList())
            val actions = list.header.getJSONArray("actions")
            assertEquals("touch", actions.getJSONObject(0).getString("id"))
            assertTrue(link.request(Messages.actionsRun("touch")).header.getBoolean("ok"))
            assertTrue(!link.request(Messages.actionsRun("not-listed")).header.getBoolean("ok"))

            // share: a file lands in the PC's Downloads under a safe name.
            val body = ByteArray(300_000) { (it % 251).toByte() }
            val done = link.request(Messages.shareItem("application/pdf", "../apunte ñ.pdf", false), body)
            assertEquals("saved", done.header.getString("result"))
            assertEquals("apunte ñ.pdf", done.header.getString("name"))

            // The same from a file on disk, streamed: how the app really sends (and its queue delivers).
            val onDisk = java.io.File.createTempFile("enlace", ".bin").apply { writeBytes(body); deleteOnExit() }
            val streamed = link.request(Messages.shareItem("application/pdf", "apunte ñ.pdf", false), onDisk)
            assertEquals("saved", streamed.header.getString("result"))
            assertEquals("apunte ñ-1.pdf", streamed.header.getString("name"))

            // inbox: what `enlace send` queued comes down once and is gone after the confirmation.
            val waiting = link.request(Messages.inboxList()).header.getJSONArray("items")
            assertEquals(2, waiting.length())
            val note = link.request(Messages.inboxGet(waiting.getJSONObject(0).getString("id")))
            assertTrue(note.header.getBoolean("text"))
            assertEquals("hola ñ", String(note.body, Charsets.UTF_8))
            val file = waiting.getJSONObject(1)
            assertEquals("para el celu.bin", file.getString("name"))
            val got = link.request(Messages.inboxGet(file.getString("id")))
            assertEquals("item", got.type)
            assertTrue(got.body.contentEquals(ByteArray(200_000) { (it % 249).toByte() }))
            assertEquals("not_found", link.request(Messages.inboxGet("../state")).header.getString("code"))
            for (i in 0 until 2) {
                assertEquals("removed", link.request(Messages.inboxDone(waiting.getJSONObject(i).getString("id"))).type)
            }
            assertEquals(0, link.request(Messages.inboxList()).header.getJSONArray("items").length())

            // lamp, sound, power: only asking, so that nothing changes on the PC. Its test settings have no bulb.
            assertTrue(contract("lamp_none").similar(link.request(Messages.lampGet()).header))
            assertEquals("state", link.request(Messages.soundGet()).type)
            assertEquals("bad_request", link.request(Messages.soundVolume(101)).header.getString("code"))
            val power = link.request(Messages.powerGet())
            assertEquals("state", power.type)
            assertNotNull(PowerModule.magic(power.header.getString("mac")))
            assertEquals("bad_request", link.request(Messages.powerDo("explode")).header.getString("code"))

            // mic: the PC accepts the stream the service sends (needs PipeWire).
            if (System.getProperty("enlace.interop.mic") == "1") {
                assertEquals("started", link.request(Messages.micStart(48000, 1)).type)
                val frame = ByteArray(1920)
                val head = Protocol.head(Messages.micAudio(), frame.size)
                repeat(50) {
                    for (i in 0 until 960) {
                        val v = (8000 * Math.sin(2 * Math.PI * 440 * (it * 960 + i) / 48000.0)).toInt()
                        frame[2 * i] = v.toByte(); frame[2 * i + 1] = (v shr 8).toByte()
                    }
                    link.sendRaw(head, frame, frame.size)
                    Thread.sleep(20)
                }
                // Nobody records here: it tells the device to rest, and to go on when a program does.
                assertEquals("pause", link.read().type)
                val recorder = ProcessBuilder("pw-record", "--target", "enlace-mic", "/dev/null").start()
                val asked = System.nanoTime()
                assertEquals("resume", link.read().type)
                println("resumed after " + (System.nanoTime() - asked) / 1_000_000 + " ms")
                recorder.destroy()
                assertEquals("stopped", link.request(Messages.micStop()).type)
            }
        }
    }
}
