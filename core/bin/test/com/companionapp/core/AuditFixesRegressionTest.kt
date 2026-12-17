package com.companionapp.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AuditFixesRegressionTest {
    private fun at(date: LocalDate, time: LocalTime): Long =
        date.atTime(time).toInstant(ZoneOffset.UTC).toEpochMilli()

    @Test
    fun weekdayModifiersUseCalendarWeeks() {
        val wednesday = LocalDate.of(2025, 1, 8)
        assertEquals(at(wednesday.minusDays(2), LocalTime.NOON) to "fixed",
            DueParser.parse("this Monday", wednesday, ::at))
        assertEquals(at(wednesday.plusDays(9), LocalTime.NOON) to "fixed",
            DueParser.parse("next Friday", wednesday, ::at))
    }

    @Test
    fun thisWeekendOnSundayIsToday() {
        val sunday = LocalDate.of(2025, 1, 12)
        assertEquals(at(sunday, LocalTime.NOON) to "fixed", DueParser.parse("this weekend", sunday, ::at))
    }

    @Test
    fun explicitNoonIsNotTreatedAsMissingTime() {
        val today = LocalDate.of(2025, 1, 8)
        for (noon in listOf("12:00", "12pm")) {
            assertEquals(at(today, LocalTime.NOON) to "likely", DueParser.parse(noon, today, ::at))
            assertEquals(at(today, LocalTime.NOON) to "fixed", DueParser.parse("tonight $noon", today, ::at))
            assertEquals(at(today.withDayOfMonth(31), LocalTime.NOON) to "likely",
                DueParser.parse("end of month $noon", today, ::at))
        }
    }

    @Test
    fun identicalLegacyFollowUpsGetDistinctIdsThatSurviveSaving() {
        val legacy = """
            {"id":"loop1","owner":"user","what":"pottery","followUps":[
                {"at":42,"kind":"check"},{"at":42,"kind":"check"}
            ]}
        """.trimIndent()
        fun readLoop(json: String) =
            lenientJson.decodeFromString(OpenLoop.serializer(), json).withLegacyFollowUpIds()

        val loop = readLoop(legacy)
        val ids = loop.followUps.map { it.id }
        assertTrue(ids.all { it.isNotBlank() })
        assertEquals(2, ids.toSet().size)
        assertEquals(ids, readLoop(legacy).followUps.map { it.id })

        val remaining = loop.copy(followUps = loop.followUps.drop(1))
        val saved = lenientJson.encodeToString(OpenLoop.serializer(), remaining)
        assertEquals(ids.last(), readLoop(saved).followUps.single().id)
    }

    @Test
    fun memoryDuplicatesRequireMultipleSharedTokensAndTheSameKind() {
        val fact = Memory(kind = Memory.KIND_FACT, about = "", text = "pottery studio",
            importance = 3, strength = 1.0, createdAt = 1L)

        assertFalse(fact.isDuplicate(Memory.KIND_FACT, "pottery pottery", 0.0))
        assertFalse(fact.isDuplicate(Memory.KIND_PLAN, "pottery studio", 0.5))
        assertTrue(fact.isDuplicate(Memory.KIND_FACT, "pottery studio", 0.5))
    }
}
