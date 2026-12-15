package com.companionapp.core

import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LifeAuditTest {
    @Test
    fun awakeHoursStopAtBedtimeAcrossMidnight() {
        val hour = 3_600_000L
        val wake = 7 * hour
        val bedtime = 23 * hour
        val sleep = PlanBlock(bedtime, 31 * hour, "asleep", phone = "asleep", kind = "sleep")

        assertEquals(15.0, awakeHours(22 * hour, wake, listOf(sleep)))
        assertEquals(16.0, awakeHours(bedtime, wake, listOf(sleep)))
        assertEquals(16.0, awakeHours(26 * hour, wake, listOf(sleep)))
        assertEquals(1.0, awakeHours(32 * hour, sleep.end, listOf(sleep)))
    }

    @Test
    fun rainCannotLowerHighBelowLow() {
        val month = MonthClimate(10.0, 10.5, 20.0, listOf("clear"))
        val weather = drawWeather(LocalDate.of(2026, 2, 1), "Home", month, zeroRandom(), null)

        assertTrue(weather.rain)
        assertEquals(weather.lowC, weather.highC)
    }

    @Test
    fun priorDayRainUsesItsOwnMonthsClimate() {
        val day = LocalDate.of(2026, 2, 1)
        val dryMonth = MonthClimate(10.0, 15.0, 0.0, listOf("clear"))
        val wetMonth = MonthClimate(10.0, 15.0, 20.0, listOf("clear"))

        assertFalse(drawWeather(day, "Home", dryMonth, zeroRandom(), dryMonth to zeroRandom()).rain)
        assertTrue(drawWeather(day, "Home", dryMonth, zeroRandom(), wetMonth to zeroRandom()).rain)
    }

    private fun zeroRandom(): Random = object : Random() {
        override fun nextBits(bitCount: Int): Int = 0
    }
}
