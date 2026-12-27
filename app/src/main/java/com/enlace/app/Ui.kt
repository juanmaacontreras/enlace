package com.enlace.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.PathParser

/**
 * The look, in one place: the colours of the desktop and the other apps
 * use. Screens are built in code from these pieces; use them instead of
 * styling a view by hand.
 */
object Ui {
    const val BG = 0xFF19191B.toInt()
    const val SURFACE = 0xFF27272A.toInt()
    const val RAISED = 0xFF2F3133.toInt()
    const val MUTED = 0xFF3E3E40.toInt()
    const val DIM = 0xFF9D9EA0.toInt()
    const val TEXT = 0xFFC4C5C7.toInt()
    const val BRIGHT = 0xFFCDCED0.toInt()
    const val ACCENT = 0xFFBDBEC0.toInt()
    const val RED = 0xFFBF616A.toInt()
    const val GREEN = 0xFFA3BE8C.toInt()
    const val YELLOW = 0xFFEBCB8B.toInt()
    const val BLUE = 0xFF81A1C1.toInt()  // a pen of the whiteboard, whatever the accent is: estilo:keep

    fun dp(context: Context, value: Float): Int =
        (value * context.resources.displayMetrics.density + 0.5f).toInt()

    fun rounded(color: Int, radiusDp: Float, context: Context): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(context, radiusDp).toFloat()
        }

    fun text(context: Context, value: String, sizeSp: Float, color: Int, bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = sizeSp
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setLineSpacing(0f, 1.15f)
        }

    fun column(context: Context) = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun row(context: Context) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    /** A module's card: icon and title on top, whatever the module adds below. */
    fun card(context: Context, icon: String, title: String, about: String? = null): LinearLayout {
        val card = column(context)
        card.background = rounded(SURFACE, 22f, context)
        val pad = dp(context, 18f)
        card.setPadding(pad, pad, pad, pad)
        val head = row(context)
        head.addView(View(context).apply { background = Icons.drawable(icon, ACCENT) },
            LinearLayout.LayoutParams(dp(context, 22f), dp(context, 22f)))
        head.addView(text(context, title, 17f, BRIGHT, bold = true),
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(context, 10f) })
        card.addView(head)
        if (about != null) {
            card.addView(text(context, about, 14f, DIM),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 8f) })
        }
        return card
    }

    /** A wide pill. [filled] is the "this is on / do this" look; otherwise quiet. */
    fun button(context: Context, label: String, filled: Boolean, onClick: () -> Unit): TextView =
        text(context, label, 15f, if (filled) BG else BRIGHT, bold = true).apply {
            gravity = Gravity.CENTER
            val v = dp(context, 13f)
            setPadding(dp(context, 18f), v, dp(context, 18f), v)
            style(this, filled)
            setOnClickListener { onClick() }
        }

    fun style(button: TextView, filled: Boolean) {
        val context = button.context
        button.setTextColor(if (filled) BG else BRIGHT)
        button.background = RippleDrawable(
            ColorStateList.valueOf(0x33FFFFFF),
            rounded(if (filled) ACCENT else RAISED, 23f, context), null,
        )
    }

    /**
     * A round swatch to pick a colour or a pen width: a [sizeDp] dot of [color]
     * centred in a 40dp touch target, with a ring around it when [selected].
     */
    fun swatch(context: Context, color: Int, sizeDp: Float, selected: Boolean, onClick: () -> Unit): View =
        View(context).apply {
            val box = dp(context, 40f)
            val inset = (box - dp(context, sizeDp)) / 2
            val dot = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
            val ring = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (selected) RAISED else 0)
                if (selected) setStroke(dp(context, 2f), ACCENT)
            }
            background = android.graphics.drawable.LayerDrawable(arrayOf(ring, dot)).apply {
                val edge = dp(context, 2f)
                setLayerInset(0, edge, edge, edge, edge)
                setLayerInset(1, inset, inset, inset, inset)
            }
            layoutParams = LinearLayout.LayoutParams(box, box)
            setOnClickListener { onClick() }
        }

    fun gap(context: Context, heightDp: Float) = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(context, heightDp))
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
