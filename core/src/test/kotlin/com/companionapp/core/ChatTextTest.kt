package com.companionapp.core

import java.time.LocalDate
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

class ChatTextTest {
    @Test fun dayDividersSayTodayYesterdayThenTheDate() {
        val today = LocalDate.of(2026, 12, 17)
        assertEquals("Today", ChatText.dayDivider(today, today, Locale.ENGLISH))
        assertEquals("Yesterday", ChatText.dayDivider(today.minusDays(1), today, Locale.ENGLISH))
        assertEquals("12 Dec", ChatText.dayDivider(LocalDate.of(2026, 12, 12), today, Locale.ENGLISH))
        assertEquals("25 Dec 2025", ChatText.dayDivider(LocalDate.of(2025, 12, 25), today, Locale.ENGLISH), "another year shows its year")
        assertEquals("Unread messages", ChatText.UNREAD)
    }
}
