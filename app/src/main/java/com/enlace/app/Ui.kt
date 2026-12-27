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
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.PathParser
import kotlin.math.abs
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

    fun button(context: Context, label: String, filled: Boolean, onClick: () -> Unit): TextView =
        text(context, label, 15f, if (filled) R.color.on_accent else R.color.ink, bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(context, 46f)
            setPadding(dp(context, 18f), 0, dp(context, 18f), 0)
            background = touchable(context, if (filled) R.color.accent else R.color.field, 23f)
            setOnClickListener { onClick() }
        }

    /** A small button with an icon and a word, to put a few in a row. */
    fun chip(context: Context, glyph: String, label: String, onClick: () -> Unit) = row(context).apply {
        gravity = Gravity.CENTER
        minimumHeight = dp(context, 40f)
        background = touchable(context, R.color.field, 20f)
        addView(icon(context, glyph, R.color.soft), place(context, dp(context, 17f), dp(context, 17f)))
        addView(text(context, label, 14f, R.color.soft, bold = true).apply { maxLines = 1 }, place(context, -2, -2, start = 7f))
        setOnClickListener { onClick() }
    }

    fun round(context: Context, glyph: String, label: String, color: Int = R.color.field, onClick: () -> Unit) =
        FrameLayout(context).apply {
            background = touchable(context, color, 22f)
            contentDescription = label
            addView(icon(context, glyph, R.color.ink), FrameLayout.LayoutParams(dp(context, 20f), dp(context, 20f), Gravity.CENTER))
            setOnClickListener { onClick() }
        }

    /** Something to choose or to confirm, from the bottom of the screen. */
    class Sheet(private val activity: Activity, title: String) {
        private val dialog = Dialog(activity, R.style.Theme_Enlace_Sheet)
        private val rows = column(activity).apply {
            background = rounded(activity, R.color.card, 28f)
            val side = dp(activity, 20f)
            setPadding(side, side, side, side)
            addView(text(activity, title, 19f, R.color.ink, bold = true))
        }

        fun line(glyph: String, label: String, onClick: () -> Unit) = apply {
            rows.addView(row(activity).apply {
                minimumHeight = dp(activity, 54f)
                addView(icon(activity, glyph, R.color.ink), place(activity, dp(activity, 22f), dp(activity, 22f)))
                addView(text(activity, label, 16f, R.color.ink), place(activity, 0, -2, 1f, start = 16f))
                setOnClickListener { dialog.dismiss(); onClick() }
            }, place(activity, -1, -2, top = if (rows.childCount == 1) 8f else 0f))
        }

        fun choice(label: String, onClick: () -> Unit) = apply {
            rows.addView(row(activity).apply {
                addView(button(activity, Strings.CANCEL, false) { dialog.dismiss() }, place(activity, 0, -2, 1f))
                addView(button(activity, label, true) { dialog.dismiss(); onClick() }, place(activity, 0, -2, 1f, start = 10f))
            }, place(activity, -1, -2, top = 20f))
        }

        fun show() {
            val edge = dp(activity, 12f)
            dialog.setContentView(FrameLayout(activity).apply { setPadding(edge, 0, edge, edge); addView(rows) })
            dialog.window?.apply {
                setGravity(Gravity.BOTTOM)
                setLayout(minOf(activity.resources.displayMetrics.widthPixels, dp(activity, 460f)), ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            dialog.show()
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
        if (x < Ui.dp(context, 50f)) onIcon() else move(x)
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
