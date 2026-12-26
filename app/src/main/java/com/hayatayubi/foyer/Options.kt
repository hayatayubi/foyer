package com.hayatayubi.foyer

enum class Corner { TopRight, TopLeft, BottomRight, BottomLeft }

/** Minutes after midnight. May run past midnight. */
data class QuietHours(val from: Int, val until: Int) {
    fun contains(minute: Int) = if (from <= until) minute in from until until else minute >= from || minute < until
}

/** Everything on the settings screen. */
data class Options(
    val corner: Corner = Corner.TopRight,
    val seconds: Int = 30,
    val sound: Boolean = true,
    val motion: Boolean = false,
    val quiet: QuietHours? = null,
) {
    fun wants(alert: Alert, minuteNow: Int): Boolean = when {
        alert.test -> true
        alert.kind == Kind.Motion && !motion -> false
        else -> quiet?.contains(minuteNow) != true
    }
}
