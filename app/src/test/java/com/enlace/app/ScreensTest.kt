package com.enlace.app

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.FrameLayout
import com.enlace.app.core.Device
import com.enlace.app.core.Home
import com.enlace.app.core.Link
import com.enlace.app.core.Modules
import com.enlace.app.core.PairUri
import com.enlace.app.core.Prefs
import com.enlace.app.core.UpdateStage
import com.enlace.app.modules.actions.ActionsWidget
import com.enlace.app.modules.lamp.Lamp
import com.enlace.app.modules.lamp.LampState
import com.enlace.app.modules.mic.MicService
import com.enlace.app.modules.share.Outbox
import com.enlace.app.modules.sound.SoundModule
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Draws the real screens to PNG without a device, for design proposals and to
 * see a change before installing it. Run by tools/screens.sh, which starts
 * the real PC service so the linked screen shows real data; skipped otherwise.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h851dp-night-xxhdpi")
class ScreensTest {
    private val out = System.getProperty("enlace.screens") ?: ""
    private val uri = System.getProperty("enlace.interop") ?: ""

    private var showing: ActivityController<MainActivity>? = null
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test fun phoneDark() = draw("celu-oscuro")

    @Config(qualifiers = "w393dp-h851dp-notnight-xxhdpi")
    @Test fun phoneLight() = draw("celu-claro")

    @Config(qualifiers = "w1152dp-h720dp-land-night-xhdpi")
    @Test fun tabletDark() = draw("tablet-oscuro")

    private fun draw(name: String) {
        assumeTrue(out.isNotEmpty() && uri.isNotEmpty())
        Home.pretend = true
        val width = context.resources.displayMetrics.widthPixels
        val height = context.resources.displayMetrics.heightPixels
        fun save(what: String, view: View) = saveView(view, width, height, "$name-$what.png")
        save("1-sin-vincular", open(2).window.decorView)

        // The pairing code works once: the other tests of the run come in with the token it bought.
        val link = paired ?: Link.connect(PairUri.parse(uri)!!.pc, Device("screens", "Redmi Note 11"),
            Modules.names, pair = PairUri.parse(uri)!!.code).also { it.close(); paired = it }
        context.getSharedPreferences("enlace", Context.MODE_PRIVATE).edit().putString("device_id", "screens").commit()
        Prefs.save(context, link.pc.copy(name = "arch"))
        Lamp.learn(context, JSONObject("""{"id":"b","key":"0123456789abcdef","ip":"127.0.0.1","version":3.5}"""))
        Lamp.remember(context, LampState(true, 60, 80))
        save("2-vinculado", open(30).window.decorView)

        set("state", MicService.State.ON); set("since", SystemClock.elapsedRealtime() - 724_000); set("level", 0.6f)
        val on = open(30)
        save("3-microfono", on.window.decorView)
        UpdateStage.show(on, 24, null)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
        save("4-version-nueva", on.window.decorView)
        UpdateStage.show(on, 24, 43)
        save("5-bajando", on.window.decorView)
        UpdateStage.clear()

        SoundModule.remember(context, JSONObject("""{"volume":80,"muted":false}"""))
        val holder = FrameLayout(context)
        holder.addView(ActionsWidget.views(context).apply(context, holder))
        saveView(holder, Ui.dp(context, 360f), Ui.dp(context, 170f), "$name-6-widget.png")
        set("state", MicService.State.OFF)

        // The PC is off, and two things shared since wait for it.
        Prefs.save(context, link.pc.copy(name = "arch", host = "192.0.2.77", id = "not-here"))
        Prefs.putJson(context, "wake", JSONObject("""{"mac":"aa:bb:cc:dd:ee:ff","broadcast":"","wakes":true}"""))
        for (text in listOf("https://campus.example/tp3", "apunte")) {
            val file = File.createTempFile("item", null, context.cacheDir).apply { writeText(text) }
            Outbox.add(context, file, "text/plain", null)
        }
        save("7-compu-apagada", open(25).window.decorView)
        close()
    }

    private fun set(field: String, value: Any) = MicService::class.java.getDeclaredField(field)
        .apply { isAccessible = true }.set(null, value)

    /** Opens the main screen and waits for its network work to reach the views. */
    private fun open(ticks: Int): Activity {
        close()
        val activity = Robolectric.buildActivity(MainActivity::class.java).also { showing = it }.setup().get()
        repeat(ticks) {
            Thread.sleep(100)
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
        }
        return activity
    }

    /** One left open would go on into the next drawing, and hold its clock. */
    private fun close() {
        showing?.pause()?.stop()?.destroy()
        showing = null
    }

    private fun layout(view: View, width: Int, height: Int) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
    }

    private fun saveView(view: View, width: Int, height: Int, name: String) {
        layout(view, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File(out).mkdirs()
        File(out, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object { var paired: Link? = null }
}
