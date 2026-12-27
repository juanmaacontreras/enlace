package com.enlace.app

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import com.enlace.app.core.Home
import com.enlace.app.core.Pc
import com.enlace.app.core.Prefs
import com.enlace.app.modules.actions.ActionsWidget
import com.enlace.app.modules.lamp.Bulb
import com.enlace.app.modules.lamp.Lamp
import com.enlace.app.modules.lamp.LampModule
import com.enlace.app.modules.lamp.LampState
import com.enlace.app.modules.mic.MicService
import com.enlace.app.modules.power.PowerModule
import com.enlace.app.modules.sound.SoundModule
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

/** The small pieces that decide what is seen and what is sent. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PiecesTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test fun aDragSendsOnlyWhatFits() {
        val sent = ArrayList<Int>()
        val answers = ArrayList<() -> Unit>()
        val latest = Latest<Int> { value, next -> sent.add(value); answers.add(next) }
        for (i in 1..10) latest.ask(i)
        assertEquals(listOf(1), sent)
        answers.removeAt(0)()
        assertEquals("the ones in between are old news", listOf(1, 10), sent)
        assertFalse(latest.idle)
        answers.removeAt(0)()
        assertTrue(latest.idle)

        latest.ask(11)
        latest.reset()  // the screen left with one on its way
        assertTrue(latest.idle)
        latest.ask(12)
        latest.ask(13)
        answers.removeAt(0)()
        assertEquals("the late answer does not let the next one through", listOf(1, 10, 11, 12), sent)
        answers.removeAt(0)()
        assertEquals(13, sent.last())
    }

    @Test fun theBarTakesDragsTouchesAndItsIcon() {
        val levels = ArrayList<Int>()
        var icon = 0
        val bar = LevelBar(context, "Luz", 1, { levels.add(it) }, { icon++ })
        FrameLayout(context).addView(bar)
        bar.layout(0, 0, 1000, 46)
        bar.show(60, true, "bulb")
        fun touch(action: Int, x: Float) = bar.dispatchTouchEvent(MotionEvent.obtain(0, 0, action, x, 20f, 0))
        touch(MotionEvent.ACTION_DOWN, 600f); touch(MotionEvent.ACTION_MOVE, 400f)
        assertTrue(bar.dragging)
        bar.show(60, true, "bulb")  // an answer to something older does not move it from under the finger
        touch(MotionEvent.ACTION_MOVE, -50f); touch(MotionEvent.ACTION_UP, -50f)
        assertEquals("never down to nothing", listOf(40, 1), levels)
        touch(MotionEvent.ACTION_DOWN, 800f); touch(MotionEvent.ACTION_UP, 800f)
        assertEquals(80, levels.last())
        touch(MotionEvent.ACTION_DOWN, 10f); touch(MotionEvent.ACTION_UP, 10f)
        assertEquals(1, icon)
        assertEquals(3, levels.size)
    }

    @Test fun aDoubleTouchOnTheIconOfABarIsOne() {
        var icon = 0
        val bar = LevelBar(context, "Luz", 1, {}, { icon++ })
        FrameLayout(context).addView(bar)
        bar.layout(0, 0, 1000, 46)
        fun touch() = listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { bar.dispatchTouchEvent(MotionEvent.obtain(0, 0, it, 10f, 20f, 0)) }
        touch(); pass(100); touch()
        assertEquals(1, icon)
        pass(500); touch()
        assertEquals(2, icon)
    }

    @Test fun aSheetClosesByTouchingAnywhereElse() {
        val sheet = sheet { it.tiles(Triple("lock", "Bloquear") {}) }
        sheet.touch(200f, -400f)
        assertTrue("not by the second touch of the one that opened it", sheet.isShowing)
        pass(500)
        sheet.touch(200f, 45f)  // its title
        assertTrue("nor by touching the sheet itself", sheet.isShowing)
        pass(500)
        sheet.touch(200f, -400f)
        assertFalse("above it", sheet.isShowing)
        assertTrue(Ui.late())
        pass(500)
        assertFalse(Ui.late())

        val other = sheet { it.choice("Apagar") {} }
        pass(500)
        other.touch(3f, other.height / 2f)
        assertFalse("beside it", other.isShowing)
    }

    @Test fun aSheetIsPutAwayByPullingItDown() {
        var pressed = 0
        val sheet = sheet { it.tiles(Triple("lock", "Bloquear") { pressed++ }) }
        pass(500)
        val x = sheet.window!!.decorView.width / 2f
        val y = sheet.height * 0.6f  // on the tile
        sheet.drag(x, y, y + sheet.height * 0.2f, 600)
        pass(500)
        assertTrue("a little is not enough", sheet.isShowing)
        assertEquals(0, pressed)
        sheet.drag(x, y, y + sheet.height * 0.6f, 600)
        assertFalse(sheet.isShowing)
        assertEquals("what is under the finger is not pressed", 0, pressed)

        val flicked = sheet { it.tiles(Triple("lock", "Bloquear") {}) }
        pass(500)
        flicked.drag(x, y, y + flicked.height * 0.25f, 60)
        assertFalse("a quick one is", flicked.isShowing)
    }

    @Test fun aDoubleTouchDoesNotAlsoConfirm() {
        var off = 0
        val activity = activity()
        Ui.Sheet(activity, Strings.POWER_MENU).tiles(Triple("power", "Apagar") { Ui.Sheet(activity, "¿Apagar?").choice("Apagar") { off++ }.show() }).show()
        pass(500)
        fun press() = ShadowDialog.getLatestDialog().press("Apagar")
        repeat(9) { press(); pass(100) }  // nearly a second of them, each on the "Apagar" there is by then
        assertEquals("he was in a hurry and it turned off without being asked", 0, off)
        repeat(9) { ShadowDialog.getLatestDialog().touch(200f, -400f); pass(100) }
        assertTrue("the question is still there", ShadowDialog.getLatestDialog().isShowing)
        pass(500); press(); press()
        assertEquals("and answered once", 1, off)
        assertFalse(ShadowDialog.getLatestDialog().isShowing)
    }

    @Test fun oneSheetAtATime() {
        val activity = activity()
        Ui.Sheet(activity, "Una").show()
        val first = ShadowDialog.getLatestDialog()
        Ui.Sheet(activity, "Dos").show()
        assertTrue(first === ShadowDialog.getLatestDialog())
        Ui.closeSheet()
        assertFalse(first.isShowing)
        Ui.Sheet(activity, "Tres").show()
        assertTrue(ShadowDialog.getLatestDialog().isShowing)
    }

    @Test fun aPcOnItsWayOut() {
        fun leaving(returns: Boolean, heard: Boolean = true) = MainActivity.Leaving("", returns, heard)
        val later = System.currentTimeMillis() + 200_000
        with(leaving(returns = false)) {
            assertTrue("it takes a while to go", still(online = true)); assertFalse(still(online = false)); assertTrue(gone)
        }
        with(leaving(returns = true)) {
            assertTrue(still(online = true)); assertTrue(still(online = false)); assertFalse("back", still(online = true)); assertTrue(gone)
        }
        with(leaving(returns = false)) { assertFalse("it never went", still(online = true, now = later)); assertFalse(gone) }
        with(leaving(returns = true)) { still(online = false); assertFalse("it does not come back", still(online = false, now = later)) }
        with(leaving(returns = false, heard = false)) { assertFalse("it was never told", still(online = true)); assertFalse(gone) }
        with(leaving(returns = true, heard = false)) { assertTrue("it was", still(online = false)); assertFalse(still(online = true)) }
    }

    @Test fun whichLightIsOn() {
        fun scene(brightness: Int, temp: Int, on: Boolean = true) = LampModule.scene(LampState(on, brightness, temp))
        assertEquals(listOf(0, 1, 2, 2, -1, -1), listOf(scene(15, 0), scene(60, 0), scene(100, 80), scene(99, 81), scene(60, 80), scene(15, 0, on = false)))
        assertEquals(-1, LampModule.scene(null))
    }

    /** The whole screen with the PC off and a bulb on this machine. */
    private fun withBulb(test: (ActivityController<MainActivity>, FakeBulb) -> Unit) {
        FakeBulb(BULB.toByteArray(), Bulb.PORT).use { bulb ->
            Home.pretend = true
            Prefs.save(context, Pc("a", "127.0.0.1", 1, "ff", "token"))
            Prefs.putModules(context, setOf("lamp", "power"))
            Lamp.learn(context, JSONObject("""{"id":"b","key":"$BULB","ip":"127.0.0.1","version":3.5}"""))
            test(Robolectric.buildActivity(MainActivity::class.java).setup(), bulb)
        }
    }

    private fun ActivityController<MainActivity>.has(text: String) =
        ArrayList<View>().also { get().window.decorView.findViewsWithText(it, text, View.FIND_VIEWS_WITH_TEXT) }.isNotEmpty()

    private fun ActivityController<MainActivity>.shows(text: String): Boolean {
        repeat(60) {
            if (has(text)) return true
            Thread.sleep(50); pass(50)
        }
        return false
    }

    @Test fun turningItOnAsksFirst() = withBulb { screen, _ ->
        Prefs.putJson(context, "wake", JSONObject("""{"mac":"aa:bb:cc:dd:ee:ff","broadcast":"","wakes":true}"""))
        fun touch() = screen.get().window.decorView.named(Strings.POWER_WAKE).performClick()
        fun answer(label: String) = ShadowDialog.getLatestDialog().press(label)
        assertTrue(screen.shows(Strings.POWER_ON))
        assertTrue(screen.has(Strings.PC_OFF))
        touch(); touch(); answer(Strings.POWER_ON)  // three touches in a row: the last is on the question that has just come up
        assertFalse("it turned on without being asked", screen.has(Strings.POWER_WAKING))
        pass(500); answer(Strings.CANCEL)
        assertFalse(ShadowDialog.getLatestDialog().isShowing)
        assertFalse(screen.has(Strings.POWER_WAKING))
        pass(500); touch(); pass(500); answer(Strings.POWER_ON); answer(Strings.POWER_ON)
        assertTrue(screen.has(Strings.POWER_WAKING))
        screen.pause().resume()  // he looks at something else and comes back
        assertTrue("it forgot that it was turning on", screen.shows(Strings.POWER_WAKING))
        assertFalse(screen.has(Strings.POWER_ON))
        screen.pause().stop().destroy()
    }

    @Test fun theRingIsNeverFullBeforeItIsDone() {
        assertEquals(0f, Ui.filled(-5_000, 30_000), 0f)  // the clock of the device was put back
        assertEquals(0f, Ui.filled(0, 30_000), 0f)
        assertEquals(0.86f, Ui.filled(30_000, 30_000), 0.01f)
        assertTrue(Ui.filled(90_000, 30_000) < 1f)
    }

    @Test fun aSceneIsShownOnceItIsDone() = withBulb { screen, bulb ->
        assertTrue(screen.shows(Strings.PC_OFF) && screen.shows(Strings.percent(60)))  // that settled, nothing else draws it again
        screen.get().window.decorView.named(Strings.LAMP_NIGHT).performClick()
        assertTrue("the light changed and the screen did not say so", screen.shows(Strings.percent(15)))
        assertEquals(1, bulb.written.size)
        screen.pause().stop().destroy()
    }

    @Test fun anAnswerThatComesAfterTheScreenIsClosed() = withBulb { screen, _ ->
        val activity = screen.get()
        screen.pause().stop().destroy()
        activity.ask(JSONObject()) { error("there is no one to answer to") }  // it crashed the app
        pass(500)
    }

    // --- a finger on a sheet ---

    private fun activity(): Activity = Robolectric.buildActivity(Activity::class.java).apply { get().setTheme(R.style.Theme_Enlace) }.setup().get()

    private fun sheet(fill: (Ui.Sheet) -> Ui.Sheet): Dialog {
        fill(Ui.Sheet(activity(), Strings.POWER_MENU)).show()
        shadowOf(Looper.getMainLooper()).idle()
        return ShadowDialog.getLatestDialog()
    }

    private val Dialog.height get() = window!!.decorView.height

    private fun Dialog.touch(x: Float, y: Float) = drag(x, y, y, 50)

    /** A finger in the middle of what is called [label]. */
    private fun Dialog.press(label: String) {
        shadowOf(Looper.getMainLooper()).idle()
        val place = IntArray(2).also { window!!.decorView.named(label).getLocationInWindow(it) }
        val view = window!!.decorView.named(label)
        touch(place[0] + view.width / 2f, place[1] + view.height / 2f)
    }

    private fun Dialog.drag(x: Float, from: Float, to: Float, millis: Long) {
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, y: Float) = dispatchTouchEvent(MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0))
        send(MotionEvent.ACTION_DOWN, from)
        if (from != to) for (i in 1..6) { pass(millis / 6); send(MotionEvent.ACTION_MOVE, from + (to - from) * i / 6) }
        send(MotionEvent.ACTION_UP, to)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun pass(millis: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    private fun View.named(label: String): View = ArrayList<View>().also { findViewsWithText(it, label, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION or View.FIND_VIEWS_WITH_TEXT) }
        .firstNotNullOfOrNull { found -> generateSequence(found) { it.parent as? View }.firstOrNull { it.hasOnClickListeners() } } ?: error("no $label")

    private companion object { const val BULB = "0123456789abcdef" }  // its key

    @Test fun homeIsTheNetworkOfThePc() {
        val here = byteArrayOf(192.toByte(), 168.toByte(), 0, 50)
        assertTrue(Home.near(here, 24, "192.168.0.38"))
        assertFalse(Home.near(here, 24, "192.168.1.38"))
        assertTrue(Home.near(here, 16, "192.168.1.38"))
        assertFalse(Home.near(here, 24, "arch.local"))
    }

    @Test fun theWakePacket() {
        val packet = PowerModule.magic("aa:bb:cc:dd:ee:0f")!!
        assertEquals(102, packet.size)
        assertArrayEquals(ByteArray(6) { -1 }, packet.copyOf(6))
        assertArrayEquals(byteArrayOf(0xaa.toByte(), 0xbb.toByte(), 0xcc.toByte(), 0xdd.toByte(), 0xee.toByte(), 0x0f), packet.copyOfRange(96, 102))
        assertNull(PowerModule.magic("")); assertNull(PowerModule.magic("aa:bb"))
    }

    @Test fun loudnessGoesFromSilenceToAll() {
        assertEquals(0f, MicService.loudness(ByteArray(1920), 1920), 0f)
        val loud = ByteArray(1920) { if (it % 2 == 0) 0xFF.toByte() else 0x7F }
        assertEquals(1f, MicService.loudness(loud, loud.size), 0f)
        val soft = ByteArray(1920) { if (it % 4 == 1) 1 else 0 }  // about -45 dB: a voice far away
        assertTrue(MicService.loudness(soft, soft.size) in 0.15f..0.5f)
    }

    @Test fun theClock() {
        assertEquals("12:04", Strings.clock(724))
        assertEquals("1:02:04", Strings.clock(3724))
    }

    @Test fun theWidgetLightsItsSteps() {
        assertEquals(listOf(0, 1, 1, 3, 4, 5), listOf(0, 1, 15, 60, 70, 100).map(ActionsWidget::lit))
        Lamp.remember(context, LampState(false, 60, 80))
        SoundModule.remember(context, JSONObject("""{"volume":70,"muted":false}"""))
        val holder = FrameLayout(context)
        val view = ActionsWidget.views(context).apply(context, holder)
        fun text(id: Int) = view.findViewById<android.widget.TextView>(id).text.toString()
        assertEquals(Strings.percent(0), text(R.id.light_value))
        assertEquals(Strings.percent(70), text(R.id.sound_value))
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.mic_off).visibility)
        assertEquals(View.GONE, view.findViewById<View>(R.id.mic_on).visibility)
        assertTrue(view.findViewById<View>(R.id.sound_5).hasOnClickListeners())
    }

    @Test fun unlinkingForgetsTheBulbAndThePcButNotWhoThisIs() {
        val id = Prefs.deviceId(context)
        Prefs.save(context, Pc("a", "192.168.0.38", 47800, "ff", "token"))
        Lamp.learn(context, JSONObject("""{"id":"b","key":"k","ip":"192.168.0.50","version":3.5}"""))
        assertTrue(Lamp.known(context))
        Prefs.unlink(context)
        assertFalse(Lamp.known(context))
        assertNull(Prefs.pc(context))
        assertEquals(id, Prefs.deviceId(context))
    }
}
