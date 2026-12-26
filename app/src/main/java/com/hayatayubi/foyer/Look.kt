package com.hayatayubi.foyer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat

/** Colours shared by the pop-up and the app's own screens. */
object Look {
    const val WHITE = 0xFFFFFFFF.toInt()
    const val BLACK = 0xFF000000.toInt()
    const val CARD = 0xFF1C1C1E.toInt()
    const val SOFT = 0xC7FFFFFF.toInt()
    const val FAINT = 0xA8FFFFFF.toInt()
    const val ROW = 0x1AFFFFFF
    const val BUTTON = 0x2EFFFFFF
    const val PICKED_SOFT = 0x9E000000.toInt()
    const val LIVE = 0xFFFF453A.toInt()
    const val PROBLEM = 0xFFFF8A80.toInt()
}

/** Sizes are given as they are in the design, which is 1280 wide. A TV is 960dp wide. */
fun Context.px(design: Number): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, design.toFloat() * 0.75f, resources.displayMetrics).toInt()

fun Context.inter(weight: Int): Typeface? = ResourcesCompat.getFont(
    this,
    when (weight) { 600 -> R.font.inter_semibold; 500 -> R.font.inter_medium; else -> R.font.inter_regular },
)

fun TextView.size(design: Number) {
    setTextSize(TypedValue.COMPLEX_UNIT_SP, design.toFloat() * 0.75f)
    // Bigger type needs its letters closer together.
    letterSpacing = when { design.toFloat() >= 40 -> -0.03f; design.toFloat() >= 26 -> -0.022f; else -> -0.012f }
}

fun Context.label(text: String, size: Number, color: Int = Look.WHITE, weight: Int = 400) = TextView(this).apply {
    this.text = text
    size(size)
    setTextColor(color)
    typeface = inter(weight)
    includeFontPadding = false
}

fun Context.round(color: Int, radius: Number) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = px(radius).toFloat()
}

fun fade(from: Int, to: Int) = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(from, to))

fun View.clipRound(radius: Int) {
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius.toFloat())
    }
    clipToOutline = radius > 0
}

/** Turns once a second, and only does any work while it can be seen. */
class Spinner(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = context.px(4.5).toFloat()
    }

    override fun onDraw(canvas: Canvas) {
        val edge = paint.strokeWidth / 2
        paint.color = 0x2EFFFFFF
        canvas.drawArc(edge, edge, width - edge, height - edge, 0f, 360f, false, paint)
        paint.color = Look.WHITE
        canvas.drawArc(edge, edge, width - edge, height - edge, SystemClock.uptimeMillis() % 1000 * 0.36f - 90, 90f, false, paint)
        postInvalidateOnAnimation()
    }
}
