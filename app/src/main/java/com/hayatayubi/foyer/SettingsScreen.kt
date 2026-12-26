package com.hayatayubi.foyer

import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Date

/** Press OK on a row to change it. What it does is explained at the left. */
fun MainActivity.settingsScreen(signOut: () -> Unit): View {
    val help = about()

    fun <T> LinearLayout.row(name: String, about: String, choices: List<T>, get: Options.() -> T, set: Options.(T) -> Options, show: (T) -> String) {
        val title = label(name, 24, weight = 500)
        val value = label("", 24)
        val arrow = ImageView(context).apply { setImageResource(R.drawable.chevron) }
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(26), 0, px(26), 0)
            addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(value)
            addView(arrow, LinearLayout.LayoutParams(px(11), px(18)).apply { marginStart = px(14) })
        }
        fun refresh() {
            value.text = show(store.options.get())
            row.contentDescription = "$name, ${value.text}. $about"
        }
        row.pressable {
            val options = store.options
            store.options = options.set(choices[(choices.indexOf(options.get()) + 1) % choices.size])
            refresh()
        }
        row.lifts(Look.ROW) { picked ->
            title.setTextColor(if (picked) Look.BLACK else Look.WHITE)
            value.setTextColor(if (picked) Look.PICKED_SOFT else Look.FAINT)
            arrow.setColorFilter(if (picked) Look.PICKED_SOFT else Look.FAINT)
            if (picked) help.text = about
        }
        refresh()
        addView(row, LinearLayout.LayoutParams(MATCH_PARENT, px(66)))
    }

    fun half(name: String, about: String, press: TextView.() -> Unit) = button(name, press).apply {
        layoutParams = LinearLayout.LayoutParams(0, px(66), 1f)
        size(22)
        lifts(Look.ROW) { picked ->
            setTextColor(if (picked) Look.BLACK else Look.WHITE)
            if (picked) help.text = about else text = name
        }
    }

    val rows = stack().apply {
        addView(group("Pop-up"))
        row("Position", "Choose which corner the pop-up appears in.", Corner.entries, { corner }, { copy(corner = it) }) {
            when (it) { Corner.TopRight -> "Top Right"; Corner.TopLeft -> "Top Left"; Corner.BottomRight -> "Bottom Right"; Corner.BottomLeft -> "Bottom Left" }
        }
        row("Stay on Screen", "Choose how long the pop-up stays before closing itself.", listOf(15, 30, 45, 60), { seconds }, { copy(seconds = it) }) { "$it Seconds" }
        gap(4)
        addView(group("Alerts"))
        row("Chime", "Play a sound when someone rings.", ON_OFF, { sound }, { copy(sound = it) }, ::onOff)
        row("Motion", "Also pop up when someone walks past.", ON_OFF, { motion }, { copy(motion = it) }, ::onOff)
        row("Quiet Hours", "No pop-ups between these times.", QUIET, { quiet }, { copy(quiet = it) }) { q ->
            q?.let { "%02d:%02d to %02d:%02d".format(it.from / 60, it.from % 60, it.until / 60, it.until % 60) } ?: "Off"
        }
        gap(4)
        addView(LinearLayout(context).apply {
            clipChildren = false
            addView(half("Send a Test Ring", "See the pop-up with your own camera.") { FoyerService.test(this@settingsScreen) })
            addView(View(context), LinearLayout.LayoutParams(px(14), 1))
            addView(half("Sign Out", "Forget this Ring account on this TV.") { if (text == "Press Again") signOut() else text = "Press Again" })
        })
        addView(group("").live { text = lastRing() })
    }
    rows.getChildAt(1).requestFocus()
    return screen("Foyer", about().live { text = connection() }, rows, note = help)
}

private fun MainActivity.group(name: String) = label(name, 18, 0x99FFFFFF.toInt(), 600).apply { setPadding(px(26), 0, 0, 0) }

private fun MainActivity.lastRing(): String {
    val at = Status.lastRing
    if (at == 0L) return "No rings since the TV started"
    val time = DateFormat.getTimeFormat(this).format(Date(at))
    return if (DateUtils.isToday(at)) "Last ring today at $time" else "Last ring ${DateFormat.format("d MMM", at)} at $time"
}

private fun onOff(on: Boolean) = if (on) "On" else "Off"
private val ON_OFF = listOf(true, false)
private val QUIET = listOf(QuietHours(23 * 60, 7 * 60), QuietHours(22 * 60, 7 * 60), QuietHours(0, 8 * 60), null)
