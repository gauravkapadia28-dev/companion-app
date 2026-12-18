package com.companionapp.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Words for the chat's date dividers and the unread divider. */
object ChatText {
    const val UNREAD = "Unread messages"

    /** Today, Yesterday, then the date; the year appears only when it isn't this year. */
    fun dayDivider(date: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): String = when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "d MMM" else "d MMM yyyy", locale))
    }
}
