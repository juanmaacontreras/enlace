package com.enlace.app.core

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.nio.file.Files
import kotlin.concurrent.thread

/** The update card of all the apps (it comes from estilo and is tested here), against a server on this machine. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdateCardTest {
    private val folder = Files.createTempDirectory("update").toFile()
    private val apk = ByteArray(300_000) { (it * 31).toByte() }
    private var server: ServerSocket? = null

    @After fun close() {
        server?.close()
        folder.deleteRecursively()
        UpdateCard.site = "https://github.com"
        UpdateCard.offered = 0; UpdateCard.closedAt = 0; UpdateCard.askedAt = 0; UpdateCard.step = UpdateCard.Step.NEW
    }

    /** Answers everything with [head] and [body]; returns its address. */
    private fun site(head: String, body: ByteArray = ByteArray(0)): String {
        val open = ServerSocket(0, 50, InetAddress.getLoopbackAddress()).also { server = it }
        thread(isDaemon = true) {
            while (true) {
                val socket = try { open.accept() } catch (e: IOException) { return@thread }
                runCatching {
                    val input = socket.inputStream.bufferedReader()
                    while (input.readLine()?.isNotEmpty() == true) Unit
                    socket.outputStream.write("HTTP/1.1 $head\r\nConnection: close\r\n\r\n".toByteArray() + body)
                }
                socket.close()
            }
        }
        return "http://127.0.0.1:${open.localPort}"
    }

    private fun open(address: String) = URL(address).openConnection() as HttpURLConnection

    @Test fun theNewestVersionIsWhereLatestSends() {
        UpdateCard.site = site("302 Found\r\nLocation: https://github.com/o/r/releases/tag/v60\r\nContent-Length: 0")
        assertEquals(60, UpdateCard.GITHUB.latest())
        assertEquals(UpdateCard.site + "/" + UpdateCard.REPO + "/releases/download/v60/" + UpdateCard.ASSET, UpdateCard.GITHUB.open(60).url.toString())
    }

    @Test fun anythingElseIsNoVersion() {
        UpdateCard.site = site("403 Forbidden\r\nContent-Length: 0")
        assertEquals(0, UpdateCard.GITHUB.latest())
        assertEquals("no release yet: the page itself", 0, UpdateCard.version("https://github.com/o/r/releases"))
        assertEquals(0, UpdateCard.version("https://github.com/o/r/releases/tag/nightly"))
        assertEquals(0, UpdateCard.version(null))
    }

    @Test fun aDownloadIsWholeOrIsNot() {
        val to = File(folder, "update-v9.apk")
        File(folder, "update-v8.apk").writeText("old")
        val seen = ArrayList<Int>()
        UpdateCard.download(open(site("200 OK\r\nContent-Length: ${apk.size}", apk)), to) { seen.add(it) }
        assertArrayEquals(apk, to.readBytes())
        assertEquals(100, seen.last())
        assertEquals(seen.sorted().distinct(), seen)
        assertEquals("the old one and the part are gone", listOf("update-v9.apk"), folder.list()!!.toList())
        server?.close()
        assertThrows(IOException::class.java) {
            UpdateCard.download(open(site("200 OK\r\nContent-Length: ${apk.size}", apk.copyOf(1000))), to) {}
        }
        assertEquals(0, folder.list()!!.size)
    }

    @Test fun itShowsItsStepsAndStaysClosedWhenClosed() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        fun words(view: View): List<String> = when (view) {
            is TextView -> if (view.visibility == View.VISIBLE) listOf(view.text.toString()) else emptyList()
            is ViewGroup -> (0 until view.childCount).flatMap { words(view.getChildAt(it)) }
            else -> emptyList()
        }
        val screen = activity.findViewById<ViewGroup>(android.R.id.content)
        UpdateCard.show(activity, UpdateCard.Look.DARK)
        assertEquals(0, screen.childCount)

        UpdateCard.offered = UpdateCard.installed(activity) + 7
        UpdateCard.show(activity, UpdateCard.Look.DARK)
        UpdateCard.show(activity, UpdateCard.Look.DARK)
        assertEquals("one card, however many times it is asked", 1, screen.childCount)
        assertEquals(listOf("Versión nueva", "v" + UpdateCard.offered, "Actualizar"), words(screen))
        UpdateCard.step = UpdateCard.Step.DOWNLOADING
        UpdateCard.percent = 43
        UpdateCard.show(activity, UpdateCard.Look.DARK)
        assertEquals(listOf("Bajando", "43 %"), words(screen))
        UpdateCard.step = UpdateCard.Step.NEW
        UpdateCard.show(activity, UpdateCard.Look.DARK)

        val close = ArrayList<View>()
        screen.getChildAt(0).findViewsWithText(close, "Cerrar", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        close.single().performClick()
        UpdateCard.show(activity, UpdateCard.Look.DARK)
        assertEquals(0, screen.childCount)
    }
}
