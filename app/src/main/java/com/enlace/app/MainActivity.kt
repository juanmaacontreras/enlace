package com.enlace.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.enlace.app.core.Home
import com.enlace.app.core.Link
import com.enlace.app.core.LinkException
import com.enlace.app.core.Modules
import com.enlace.app.core.PairUri
import com.enlace.app.core.Prefs
import com.enlace.app.core.Protocol
import com.enlace.app.core.UpdateCard
import com.enlace.app.modules.mic.MicModule
import com.google.zxing.integration.android.IntentIntegrator
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * The one screen. Unlinked: how to pair and a scan button. Linked: the PC's
 * name and state, then the card of each module that has something to show. It knows
 * nothing about what a module does; it only asks each one for its card.
 *
 * While it is open it keeps looking for the PC by itself: there is nothing to retry by hand.
 */
class MainActivity : Activity() {
    enum class Pc { SEARCHING, ONLINE, OFF, AWAY, UNAUTHORIZED }

    private val network = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val clock = Handler(Looper.getMainLooper())  // what is to be done later, and may be called off
    @Volatile private var link: Link? = null
    private var pc = Pc.SEARCHING
    private var resumed = false
    private var tries = 0
    private var hurryUntil = 0L
    private lateinit var root: LinearLayout

    /** The PC answers. While it is being looked for it counts as there: it nearly always is, and the screen does not jump. */
    val online get() = pc == Pc.ONLINE || pc == Pc.SEARCHING
    val away get() = pc == Pc.AWAY

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = Ui.column(this)
        val side = Ui.dp(this, if (wide) 32f else 20f)
        root.setPadding(side, Ui.dp(this, 28f), side, Ui.dp(this, 12f))
        setContentView(ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        })
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        pc = Pc.SEARCHING
        tries = 0
        render()
        if (Prefs.pc(this) != null) {
            Modules.all.forEach { it.open(this) }
            connect()
            // On, it answers in a blink. Off, that takes seconds to be certain: say so before.
            clock.postDelayed({ if (pc == Pc.SEARCHING) { pc = absent(); render() } }, HOPE)
        }
        UpdateCard.check(this, UpdateCard.Look.SYSTEM)
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        clock.removeCallbacksAndMessages(null)
        Modules.all.forEach { it.leave(this) }
        network.execute { hangUp() }
    }

    override fun onDestroy() {
        super.onDestroy()
        network.shutdown()  // what was queued, like hanging up, still runs
    }

    // --- the link while the screen is open ----------------------------------

    private fun connect() {
        network.execute {
            hangUp()
            val found = try {
                link = Link.open(this, Modules.names)
                Pc.ONLINE
            } catch (e: LinkException) {
                if (e.code == LinkException.UNAUTHORIZED) Pc.UNAUTHORIZED else absent()
            }
            main.post { if (resumed) settle(found) }
        }
    }

    private fun absent() = if (Home.at(this, Prefs.pc(this)?.host.orEmpty())) Pc.OFF else Pc.AWAY

    private fun settle(found: Pc) {
        if (Prefs.pc(this) == null) return  // unlinked meanwhile
        val shared = link?.modules
        if (shared != null) Prefs.putModules(this, shared)
        if (found == Pc.ONLINE) tries = 0
        if (found != pc) {
            pc = found
            render()
            if (found == Pc.ONLINE) Modules.all.filter { it.name in Prefs.modules(this) }.forEach { it.refresh(this) }
        }
        clock.removeCallbacksAndMessages(null)
        when (found) {
            Pc.ONLINE -> clock.postDelayed(::tick, TICK)
            Pc.UNAUTHORIZED -> Unit  // only pairing again helps
            else -> clock.postDelayed(::connect, wait())
        }
    }

    /** Each look for a PC that is off keeps the radio busy: more and more apart, unless it is about to appear. */
    private fun wait(): Long =
        if (System.currentTimeMillis() < hurryUntil) RETRY else minOf(RETRY shl minOf(tries++, 4), RETRY_MOST)

    /** The PC was just told to turn on. */
    fun hurry(millis: Long) {
        hurryUntil = System.currentTimeMillis() + millis
        tries = 0
        clock.removeCallbacksAndMessages(null)
        clock.postDelayed(::connect, RETRY)
    }

    private fun tick() {
        Modules.all.filter { it.name in Prefs.modules(this) }.forEach { it.tick(this) }
        clock.postDelayed(::tick, TICK)
    }

    private fun hangUp() {
        link?.close()
        link = null
    }

    /**
     * One request over the screen's link; [onReply] runs on the main thread
     * with the answer, or null if the PC could not be reached.
     */
    fun ask(header: JSONObject, onReply: (Protocol.Frame?) -> Unit) {
        val there = pc == Pc.ONLINE  // if not, connect() is already at it
        network.execute {
            val reply = if (!there && link == null) null else try {
                val open = link ?: Link.open(this, Modules.names).also { link = it }
                open.request(header)
            } catch (e: Exception) {
                hangUp()
                null
            }
            main.post {
                if (!resumed) return@post
                onReply(reply)
                if (reply == null && pc == Pc.ONLINE) connect()  // it went off with the screen open
            }
        }
    }

    // --- the screen ---------------------------------------------------------

    private val wide get() = resources.configuration.screenWidthDp >= 600

    /** What the modules show changed: some card appears or leaves. */
    fun render() {
        root.removeAllViews()
        val linked = Prefs.pc(this)
        if (linked == null) {
            renderUnlinked()
            return
        }
        val modules = Modules.all.filter { it.name in Prefs.modules(this) }
        root.addView(header(linked.name, if (pc == Pc.ONLINE) modules.firstNotNullOfOrNull { it.corner(this) } else null))

        val columns = List(if (wide) 2 else 1) { Ui.column(this) }
        for (module in modules) {
            val card = module.card(this) ?: continue
            val column = if (module.second) columns.last() else columns.first()
            // The big one fills its column when it lies beside another.
            val fills = wide && card is Ui.Hero
            column.addView(card, Ui.place(this, -1, if (fills) 0 else -2, if (fills) 1f else 0f, top = if (column.childCount == 0) 0f else GAP))
        }
        root.addView(Ui.row(this).apply {
            gravity = Gravity.TOP
            columns.filter { it.childCount > 0 }.forEachIndexed { i, column ->
                addView(column, Ui.place(context, 0, if (wide) -1 else -2, 1f, start = if (i == 0) 0f else 18f))
            }
        }, Ui.place(this, -1, -2, top = 22f))

        root.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(Ui.row(this).apply {
            gravity = Gravity.CENTER
            addView(quiet(Strings.UNLINK) { confirmUnlink() })
            addView(quiet(Strings.VERSION + UpdateCard.installed(context)) { UpdateCard.checkNow(this@MainActivity, UpdateCard.Look.SYSTEM) })
        }, Ui.place(this, -1, -2, top = 14f))
    }

    private fun header(name: String, corner: View?) = Ui.row(this).apply {
        val (line, dot) = when (pc) {
            Pc.SEARCHING -> Strings.SEARCHING to R.color.muted
            Pc.ONLINE -> Strings.CONNECTED to R.color.up
            Pc.OFF -> Strings.PC_OFF to R.color.muted
            Pc.AWAY -> Strings.AWAY to R.color.muted
            Pc.UNAUTHORIZED -> Strings.UNAUTHORIZED to R.color.paused
        }
        minimumHeight = Ui.dp(context, 48f)
        addView(Ui.column(context).apply {
            addView(Ui.text(context, name, 26f, R.color.ink, bold = true))
            addView(Ui.row(context).apply {
                addView(View(context).apply { background = Ui.rounded(context, dot, 4f) },
                    Ui.place(context, Ui.dp(context, 8f), Ui.dp(context, 8f)))
                addView(Ui.text(context, line, 13f, R.color.muted), Ui.place(context, -1, -2, start = 7f))
            }, Ui.place(context, -1, -2, top = 2f))
        }, Ui.place(context, 0, -2, 1f))
        if (corner != null) addView(corner, Ui.place(context, Ui.dp(context, 44f), Ui.dp(context, 44f), start = 12f))
    }

    private fun quiet(label: String, onClick: () -> Unit) = Ui.text(this, label, 13f, R.color.muted).apply {
        val pad = Ui.dp(context, 14f)
        setPadding(pad, pad, pad, pad)
        setOnClickListener { onClick() }
    }

    private fun renderUnlinked() {
        val steps = Ui.column(this)
        steps.addView(Ui.text(this, Strings.APP, 26f, R.color.ink, bold = true))
        steps.addView(Ui.text(this, Strings.UNLINKED_TITLE, 19f, R.color.ink, bold = true), Ui.place(this, -1, -2, top = 26f))
        steps.addView(Ui.text(this, Strings.UNLINKED_STEPS, 15f, R.color.soft).apply { setLineSpacing(0f, 1.3f) }, Ui.place(this, -1, -2, top = 12f))
        steps.addView(Ui.button(this, Strings.SCAN, true) { scan() }, Ui.place(this, -1, -2, top = 26f))
        root.addView(steps, LinearLayout.LayoutParams(if (wide) Ui.dp(this, 420f) else -1, -2))
    }

    private fun confirmUnlink() {
        Ui.Sheet(this, Strings.UNLINK_CONFIRM).choice(Strings.UNLINK) {
            Prefs.unlink(this)
            clock.removeCallbacksAndMessages(null)
            network.execute { hangUp() }
            render()
        }.show()
    }

    // --- pairing ------------------------------------------------------------

    private fun scan() {
        IntentIntegrator(this)
            .setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
            .setPrompt(Strings.SCAN_PROMPT)
            .setBeepEnabled(false)
            .setOrientationLocked(false)
            .initiateScan()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val scanned = IntentIntegrator.parseActivityResult(requestCode, resultCode, data)
        if (scanned == null) {
            @Suppress("DEPRECATION")
            super.onActivityResult(requestCode, resultCode, data)
            return
        }
        val text = scanned.contents ?: return
        val target = PairUri.parse(text)
        if (target == null) {
            toast(Strings.PAIR_BAD_QR)
            return
        }
        toast(Strings.PAIRING)
        network.execute {
            val message = try {
                val paired = Link.pair(this, target, Modules.names)
                Prefs.putModules(this, paired.modules)
                paired.close()
                Strings.PAIRED + " " + (Prefs.pc(this)?.name ?: "")
            } catch (e: LinkException) {
                if (e.code == LinkException.BAD_PAIR_CODE) Strings.PAIR_EXPIRED else Strings.PAIR_UNREACHABLE
            }
            runOnUiThread {
                toast(message)
                if (resumed && Prefs.pc(this) != null) connect()
            }
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == MicModule.PERMISSION_REQUEST) MicModule.onPermissions(this)
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private companion object {
        const val GAP = 14f
        const val HOPE = 1500L
        const val TICK = 4000L
        const val RETRY = 3000L
        const val RETRY_MOST = 40_000L
    }
}
