package com.enlace.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.PathParser
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * The look, in one place. Screens are built in code from these pieces; use them instead of styling a view
 * by hand. Colours are `R.color.…` (values/ light, values-night/ dark), written by `estilo`: each piece takes
 * the name, so it follows the device's theme.
 */
object Ui {
    fun dp(context: Context, value: Float): Int = (value * context.resources.displayMetrics.density + 0.5f).toInt()

    fun rounded(context: Context, color: Int, radius: Float) = GradientDrawable().apply {
        setColor(context.getColor(color))
        cornerRadius = dp(context, radius).toFloat()
    }

    /** A surface that answers to the finger. */
    fun touchable(context: Context, color: Int, radius: Float): Drawable = RippleDrawable(
        ColorStateList.valueOf(context.getColor(R.color.muted) and 0x00FFFFFF or 0x33000000), rounded(context, color, radius), null)

    fun text(context: Context, value: String, size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(context.getColor(color))
        fontFeatureSettings = "tnum"  // numbers that change do not dance
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    fun column(context: Context) = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun row(context: Context) = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }

    fun icon(context: Context, name: String, color: Int) = View(context).apply {
        background = Icons.drawable(name, context.getColor(color))
    }

    /** Where a child goes inside a row or a column, with room before it. */
    fun place(context: Context, width: Int, height: Int, weight: Float = 0f, start: Float = 0f, top: Float = 0f) =
        LinearLayout.LayoutParams(width, height, weight).apply {
            marginStart = dp(context, start)
            topMargin = dp(context, top)
        }

    fun card(context: Context): LinearLayout = column(context).apply {
        background = rounded(context, R.color.card, 22f)
        val side = dp(context, 18f)
        setPadding(side, dp(context, 17f), side, dp(context, 17f))
    }

    /** The first line of a card: what it is, and how much of it there is. */
    fun head(card: LinearLayout, title: String): TextView {
        val context = card.context
        val value = text(context, "", 22f, R.color.ink, bold = true)
        card.addView(row(context).apply {
            addView(text(context, title, 15f, R.color.ink, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(value)
        })
        return value
    }

    /** The number of a card, or a word in its place, which does not shout. */
    fun say(value: TextView?, text: String, number: Boolean) {
        value ?: return
        value.text = text
        value.textSize = if (number) 22f else 15f
        value.setTextColor(value.context.getColor(if (number) R.color.ink else R.color.muted))
    }

    /** The big one, for what the screen is about: an icon, a title and a line, and it is all a button. */
    class Hero(context: Context, private val glyph: String) : FrameLayout(context) {
        private val icon = View(context)
        private val title = text(context, "", 28f, R.color.ink, bold = true)
        private val about = text(context, "", 13f, R.color.muted)

        init {
            val side = dp(context, 22f)
            setPadding(side, dp(context, 20f), side, dp(context, 20f))
            minimumHeight = dp(context, 168f)
            addView(icon, LayoutParams(dp(context, 34f), dp(context, 34f)))
            addView(column(context).apply { addView(title); addView(about) }, LayoutParams(-1, -2, Gravity.BOTTOM))
        }

        fun show(what: String, more: String, on: Boolean) {
            title.text = what
            about.text = more
            about.visibility = if (more.isEmpty()) GONE else VISIBLE
            contentDescription = "$what. $more"
            val ink = if (on) R.color.on_accent else R.color.ink
            title.setTextColor(context.getColor(ink))
            about.setTextColor(context.getColor(if (on) R.color.on_accent else R.color.muted))
            about.alpha = if (on) 0.75f else 1f
            icon.background = Icons.drawable(glyph, context.getColor(ink))
            background = touchable(context, if (on) R.color.accent else R.color.card, 28f)
        }
    }

    /**
     * What the screen is about when there is only one thing to do: a big round button with a word under it. It is
     * not a card on purpose: in the place of [Hero], which is the microphone, nobody takes one for the other.
     */
    @SuppressLint("ViewConstructor")
    class Dial(context: Context, private val glyph: String) : LinearLayout(context) {
        private val ring = Ring(context)
        private val icon = View(context)
        private val button = FrameLayout(context).apply {
            addView(ring, FrameLayout.LayoutParams(-1, -1))
            addView(icon, FrameLayout.LayoutParams(dp(context, 40f), dp(context, 40f), Gravity.CENTER))
        }
        private val title = text(context, "", 17f, R.color.ink, bold = true)
        private val about = text(context, "", 13f, R.color.muted).apply { gravity = Gravity.CENTER }

        init {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            setPadding(0, dp(context, 14f), 0, dp(context, 18f))
            addView(button, place(context, dp(context, 104f), dp(context, 104f)))
            addView(title, place(context, -2, -2, top = 14f))
            addView(about, place(context, -2, -2, top = 2f))
        }

        /** It can be touched, the button and not what is around it; [label] is what that does, in full. */
        fun ready(what: String, more: String, label: String, onClick: () -> Unit) {
            say(what, more, R.color.on_accent, touchable(context, R.color.accent, 52f))
            once(button, onClick)
            button.contentDescription = label
        }

        /** It is at it since [from], and it usually [takes] that long. */
        fun busy(what: String, more: String, from: Long, takes: Long) {
            say(what, more, R.color.ink, null)
            ring.show(from, takes)
        }

        /** It can not. */
        fun idle(what: String, more: String) = say(what, more, R.color.muted, rounded(context, R.color.card, 52f))

        private fun say(what: String, more: String, ink: Int, under: Drawable?) {
            title.text = what
            about.text = more
            about.visibility = if (more.isEmpty()) GONE else VISIBLE
            icon.background = Icons.drawable(glyph, context.getColor(ink))
            button.background = under
            button.setOnClickListener(null)
            button.isClickable = false
            button.contentDescription = null
            ring.visibility = GONE
        }
    }

    /** Fills with the time, ever slower: at [takes] it is nearly there, and never full before it is done. */
    @SuppressLint("ViewConstructor")
    private class Ring(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = dp(context, 5f).toFloat()
        }
        private val box = RectF()
        private var from = 0L
        private var takes = 1L

        fun show(from: Long, takes: Long) {
            this.from = from
            this.takes = takes
            visibility = VISIBLE
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val half = paint.strokeWidth / 2
            box.set(half, half, width - half, height - half)
            paint.color = context.getColor(R.color.field)
            canvas.drawOval(box, paint)
            paint.color = context.getColor(R.color.accent)
            canvas.drawArc(box, -90f, 360 * filled(System.currentTimeMillis() - from, takes), false, paint)
            postInvalidateDelayed(40)  // it stops by itself with the screen closed: nobody draws it
        }
    }

    fun filled(past: Long, takes: Long): Float = 1 - exp(-2f * maxOf(0, past) / takes)

    /** Two touches closer than this are one, given twice. */
    const val TWICE = 450L

    /** Lets the first one through: the second touch of a double one would undo what it did, or repeat it. */
    class Once {
        private var last = -TWICE

        /** False if it was the second of a double one, and nothing was done. */
        operator fun invoke(action: () -> Unit): Boolean {
            val now = SystemClock.uptimeMillis()
            if (now - last < TWICE) return false
            last = now
            action()
            return true
        }
    }

    fun once(view: View, action: () -> Unit) {
        val once = Once()
        view.setOnClickListener { once(action) }
    }

    fun button(context: Context, label: String, filled: Boolean, onClick: () -> Unit): TextView =
        text(context, label, 15f, if (filled) R.color.on_accent else R.color.ink, bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(context, 46f)
            setPadding(dp(context, 18f), 0, dp(context, 18f), 0)
            background = touchable(context, if (filled) R.color.accent else R.color.field, 23f)
            once(this, onClick)
        }

    /** A small button with an icon and a word, to put a few in a row. [chosen], it is filled: it is what there is now. */
    @SuppressLint("ViewConstructor")
    class Chip(context: Context, private val glyph: String, label: String, onClick: () -> Unit) : LinearLayout(context) {
        private val icon = View(context)
        private val word = text(context, label, 14f, R.color.soft, bold = true).apply { maxLines = 1 }
        var chosen = false
            set(value) { if (value != field) { field = value; draw() } }

        init {
            gravity = Gravity.CENTER
            minimumHeight = dp(context, 44f)
            addView(icon, place(context, dp(context, 17f), dp(context, 17f)))
            addView(word, place(context, -2, -2, start = 7f))
            once(this, onClick)
            draw()
        }

        private fun draw() {
            val ink = if (chosen) R.color.on_accent else R.color.soft
            icon.background = Icons.drawable(glyph, context.getColor(ink))
            word.setTextColor(context.getColor(ink))
            background = touchable(context, if (chosen) R.color.accent else R.color.field, 22f)
            isSelected = chosen
        }
    }

    fun round(context: Context, glyph: String, label: String, color: Int = R.color.field, onClick: () -> Unit) =
        FrameLayout(context).apply {
            background = touchable(context, color, 22f)
            contentDescription = label
            addView(icon(context, glyph, R.color.ink), FrameLayout.LayoutParams(dp(context, 20f), dp(context, 20f), Gravity.CENTER))
            once(this, onClick)
        }

    /**
     * Something to choose or to confirm. On a phone it comes up from the bottom, and is also put away by pulling it
     * down; on a tablet it is in the middle. A touch anywhere else closes it, the same as going back.
     *
     * Of touches in a row it takes none until they stop: they began on what was there before, and one on "Apagar"
     * would land on the "Apagar" that confirms it. Nor does the screen under one that has just gone ([late]).
     */
    class Sheet(private val activity: Activity, title: String, about: String = "") {
        private val wide = activity.resources.configuration.screenWidthDp >= 600
        private var touched = 0L  // the last time or, before any, when it appeared
        private var deaf = false
        private val dialog = object : Dialog(activity, R.style.Theme_Enlace_Sheet) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    val now = SystemClock.uptimeMillis()
                    deaf = now - touched < TWICE
                    touched = now
                }
                return deaf || super.dispatchTouchEvent(event)
            }
        }
        private val rows = column(activity).apply {
            background = rounded(activity, R.color.card, 28f)
            val side = dp(activity, 20f)
            setPadding(side, dp(activity, if (wide) 20f else 10f), side, side)
            if (!wide) addView(View(activity).apply { background = rounded(activity, R.color.muted, 2f); alpha = 0.4f },
                place(activity, dp(activity, 36f), dp(activity, 4f)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            addView(text(activity, title, 19f, R.color.ink, bold = true), place(activity, -1, -2, top = if (wide) 0f else 12f))
            if (about.isNotEmpty()) addView(text(activity, about, 14f, R.color.muted), place(activity, -1, -2, top = 6f))
            isClickable = true  // a touch on its own surface is not a touch beside it
        }

        /** A few things to do, side by side: an icon over a word. */
        fun tiles(vararg all: Triple<String, String, () -> Unit>) = apply {
            rows.addView(row(activity).apply {
                all.forEachIndexed { i, (glyph, label, onClick) ->
                    addView(column(activity).apply {
                        gravity = Gravity.CENTER
                        minimumHeight = dp(activity, 88f)
                        background = touchable(activity, R.color.field, 20f)
                        addView(icon(activity, glyph, R.color.ink), place(activity, dp(activity, 24f), dp(activity, 24f)))
                        addView(text(activity, label, 14f, R.color.ink, bold = true).apply { maxLines = 1 }, place(activity, -2, -2, top = 9f))
                        contentDescription = label
                        setOnClickListener { leave(onClick) }
                    }, place(activity, 0, -2, 1f, start = if (i == 0) 0f else 10f))
                }
            }, place(activity, -1, -2, top = 16f))
        }

        fun choice(label: String, onClick: () -> Unit) = apply {
            rows.addView(row(activity).apply {
                addView(button(activity, Strings.CANCEL, false) { leave {} }, place(activity, 0, -2, 1f))
                addView(button(activity, label, true) { leave(onClick) }, place(activity, 0, -2, 1f, start = 10f))
            }, place(activity, -1, -2, top = 20f))
        }

        private fun leave(then: () -> Unit) {
            if (!dialog.isShowing) return
            dialog.dismiss()
            then()
        }

        fun show() {
            if (sheet?.isShowing == true || activity.isFinishing || activity.isDestroyed) return
            sheet = dialog
            dialog.setOnDismissListener {
                if (sheet === dialog) sheet = null
                closedAt = SystemClock.uptimeMillis()
            }
            val edge = dp(activity, 12f)
            dialog.setContentView(Pull(activity, rows, !wide) { leave {} }.apply { setPadding(edge, edge, edge, edge); addView(rows) })
            dialog.setCanceledOnTouchOutside(true)
            dialog.window?.apply {
                setGravity(if (wide) Gravity.CENTER else Gravity.BOTTOM)
                setLayout(minOf(activity.resources.displayMetrics.widthPixels, dp(activity, 460f)), ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            dialog.show()
            touched = SystemClock.uptimeMillis()
        }
    }

    private var sheet: Dialog? = null
    private var closedAt = -TWICE

    /** Is a touch on the screen one of those that closed a sheet, still going on? */
    fun late(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now - closedAt >= TWICE) return false
        closedAt = now
        return true
    }

    /** The screen goes for good (it was turned, say) and takes it along. */
    fun closeSheet() {
        sheet?.dismiss()
        sheet = null
    }

    /** Around a sheet: a touch beside it closes it, and [down] it follows the finger, to leave past a third of its height or with a flick. */
    @SuppressLint("ViewConstructor", "ClickableViewAccessibility")
    private class Pull(context: Context, private val sheet: View, private val down: Boolean, private val close: () -> Unit) : FrameLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private val flick = dp(context, 600f)
        private val speed = VelocityTracker.obtain()
        private var from = 0f
        private var pulling = false  // or else the finger is beside the sheet: what is on it answers by itself

        override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) { from = event.y; pulling = false; speed.clear() }
            speed.addMovement(event)
            pulling = down && event.actionMasked == MotionEvent.ACTION_MOVE && event.y - from > slop
            return pulling
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            speed.addMovement(event)
            val pulled = if (pulling) maxOf(0f, event.y - from) else 0f
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> sheet.translationY = pulled
                MotionEvent.ACTION_CANCEL -> back()
                MotionEvent.ACTION_UP -> {
                    speed.computeCurrentVelocity(1000)
                    if (!pulling || pulled > sheet.height / 3 || pulled > slop && speed.yVelocity > flick) close()
                    else back()
                }
            }
            return true
        }

        private fun back() { sheet.animate().translationY(0f).setDuration(160).start() }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            speed.recycle()
        }
    }
}

/**
 * A level that is seen and moved in the same place: drag it, or touch where it should be. The icon at its
 * left turns the thing off and on. [onLevel] is called all along the drag.
 */
@SuppressLint("ViewConstructor")
class LevelBar(context: Context, private val name: String, private val lowest: Int,
               private val onLevel: (Int) -> Unit, private val onIcon: () -> Unit) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val clip = Path()
    private val radius = Ui.dp(context, 14f).toFloat()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var level = 0
    private var active = true
    private var glyph = "dot"
    private var downX = 0f
    private var downY = 0f
    private val once = Ui.Once()
    var dragging = false
        private set

    /** [on] false draws the level it would come back to, without the accent. */
    fun show(level: Int, on: Boolean, glyph: String) {
        if (dragging) return  // the finger knows better than an answer that was on its way
        this.level = level
        this.active = on
        this.glyph = glyph
        contentDescription = "$name, " + if (on) "$level %" else Strings.OFF
        invalidate()
    }

    override fun onMeasure(width: Int, height: Int) =
        setMeasuredDimension(MeasureSpec.getSize(width), Ui.dp(context, 46f))

    override fun onDraw(canvas: Canvas) {
        box.set(0f, 0f, width.toFloat(), height.toFloat())
        clip.rewind()
        clip.addRoundRect(box, radius, radius, Path.Direction.CW)
        canvas.clipPath(clip)
        canvas.drawColor(context.getColor(R.color.field))
        val end = width * level / 100f
        paint.color = if (active) context.getColor(R.color.accent) else context.getColor(R.color.muted) and 0x00FFFFFF or 0x4D000000
        box.set(end - maxOf(end, 2 * radius), 0f, end, height.toFloat())
        canvas.drawRoundRect(box, radius, radius, paint)
        val size = Ui.dp(context, 22f)
        val left = Ui.dp(context, 14f)
        val top = (height - size) / 2
        val covered = active && end > left + size * 0.75f
        Icons.drawable(glyph, context.getColor(if (covered) R.color.on_accent else R.color.ink)).apply {
            setBounds(left, top, left + size, top + size)
            draw(canvas)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y }
            MotionEvent.ACTION_MOVE -> {
                val across = abs(event.x - downX)
                if (!dragging && across > slop && across > abs(event.y - downY)) {
                    dragging = true
                    parent.requestDisallowInterceptTouchEvent(true)  // the screen does not scroll meanwhile
                }
                if (dragging) move(event.x)
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) move(event.x) else performClick(event.x)
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return true
    }

    private fun performClick(x: Float) {
        performClick()
        if (x < Ui.dp(context, 50f)) once(onIcon) else move(x)
    }

    private fun move(x: Float) {
        val next = (x * 100 / width).roundToInt().coerceIn(lowest, 100)
        if (next == level && active) return
        level = next
        active = true
        invalidate()
        onLevel(next)
    }
}

/**
 * Sends the last level asked for, one at a time: a drag asks for far more of them than a bulb or a
 * PC can follow. [send] calls back when that one arrived.
 */
class Latest<T : Any>(private val send: (T, () -> Unit) -> Unit) {
    private var next: T? = null
    private var busy = false
    private var turn = 0
    val idle get() = !busy

    /** The screen left: answers still on their way no longer count. */
    fun reset() {
        turn++
        next = null
        busy = false
    }

    fun ask(value: T) {
        next = value
        if (!busy) advance()
    }

    private fun advance() {
        val value = next ?: run { busy = false; return }
        next = null
        busy = true
        val mine = turn
        send(value) { if (mine == turn) advance() }
    }
}

/**
 * The icons: Lucide's line drawings (ISC), a 24x24 grid and round lines 2 units thick, the same in all
 * of Juanma's apps. The drawings are in [GLYPHS], which `estilo` generates:
 * the PC names one in actions.toml and it is drawn without an app asset.
 */
object Icons {
    fun drawable(name: String, color: Int): Drawable = GlyphDrawable(GLYPHS[name] ?: GLYPHS.getValue("dot"), color)

    private class GlyphDrawable(glyph: Glyph, color: Int) : Drawable() {
        private val line = PathParser.createPathFromPathData(glyph.line)
        private val solid = PathParser.createPathFromPathData(glyph.solid)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val scaled = Path()
        private val matrix = Matrix()

        override fun draw(canvas: Canvas) {
            val box = bounds
            matrix.setScale(box.width() / GRID, box.height() / GRID)
            matrix.postTranslate(box.left.toFloat(), box.top.toFloat())
            paint.strokeWidth = LINE * box.width() / GRID
            draw(canvas, line, Paint.Style.STROKE)
            draw(canvas, solid, Paint.Style.FILL_AND_STROKE)
        }

        private fun draw(canvas: Canvas, path: Path, style: Paint.Style) {
            path.transform(matrix, scaled)
            paint.style = style
            canvas.drawPath(scaled, paint)
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private const val GRID = 24f
    private const val LINE = 2f
}
