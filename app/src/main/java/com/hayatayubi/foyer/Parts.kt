package com.hayatayubi.foyer

import android.app.Activity
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Every screen has the icon and a heading at the left, and things to press at the right. */
fun Activity.screen(heading: String, about: View, right: View, note: View? = null): View = FrameLayout(this).apply {
    val left = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        addView(ImageView(context).apply {
            setImageResource(R.drawable.app_icon)
            clipRound(px(33))
            elevation = px(12).toFloat()
        }, LinearLayout.LayoutParams(px(144), px(144)))
        addView(centred(label(heading, 42, weight = 600)), under(28))
        addView(about, under(14))
        note?.let { addView(it, under(40)) }
    }
    // The icon's shadow would otherwise be cut off.
    left.clipChildren = false
    clipChildren = false
    addView(left, FrameLayout.LayoutParams(px(420), MATCH_PARENT).apply { leftMargin = px(72) })
    addView(right, FrameLayout.LayoutParams(px(632), WRAP_CONTENT, Gravity.CENTER_VERTICAL).apply { leftMargin = px(586) })
}

fun Context.centred(text: TextView) = text.apply { gravity = Gravity.CENTER_HORIZONTAL }

fun Context.about(text: String = "") = centred(paragraph(text, 20, Look.SOFT)).apply { setPadding(px(30), 0, px(30), 0) }

fun Context.paragraph(text: String, size: Number, color: Int) = label(text, size, color).apply { setLineSpacing(0f, 1.18f) }

/** A stack of rows. The one that's picked grows, so there's room for that at the sides. */
fun Context.stack(gap: Int = 10) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
    dividerDrawable = android.graphics.drawable.GradientDrawable().apply { setSize(0, px(gap)) }
    setPadding(px(10), px(10), px(10), px(10))
    clipToPadding = false
    clipChildren = false
}

fun Context.under(gap: Int) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(gap) }

fun ViewGroup.gap(size: Int) = addView(View(context), LinearLayout.LayoutParams(1, context.px(size)))

/** White and lifted when the remote is on it. [ink] recolours whatever is written on it. */
fun View.lifts(plain: Int, focusOn: View = this, ink: (picked: Boolean) -> Unit) {
    val off = context.round(plain, 18)
    val on = context.round(Look.WHITE, 18)
    fun paint(picked: Boolean) {
        background = if (picked) on else off
        elevation = if (picked) context.px(14).toFloat() else 0f
        val grow = if (picked) 1.025f else 1f
        animate().scaleX(grow).scaleY(grow).setDuration(140).start()
        ink(picked)
    }
    focusOn.setOnFocusChangeListener { _, picked -> paint(picked) }
    paint(false)
}

fun View.pressable(press: () -> Unit) {
    isFocusable = true
    isClickable = true
    defaultFocusHighlightEnabled = false
    accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = android.widget.Button::class.java.name
        }
    }
    setOnClickListener { press() }
}

fun Context.button(text: String, press: TextView.() -> Unit): TextView = label(text, 24, weight = 600).apply {
    gravity = Gravity.CENTER
    layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, px(66))
    pressable { press() }
    lifts(Look.BUTTON) { setTextColor(if (it) Look.BLACK else Look.WHITE) }
}
