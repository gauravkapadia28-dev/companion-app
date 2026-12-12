package com.companionapp.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Wall-clock time and the companion's time zone, injectable so a debug build can run a fast clock. */
open class Clock(private val zoneProvider: () -> ZoneId = { ZoneId.systemDefault() }) {
    open fun now(): Long = System.currentTimeMillis()
    fun zone(): ZoneId = zoneProvider()
    fun zoned(at: Long = now()): ZonedDateTime = Instant.ofEpochMilli(at).atZone(zone())
    fun startOfToday(at: Long = now()): Long = LocalDate.from(zoned(at)).atStartOfDay(zone()).toInstant().toEpochMilli()
    fun at(date: LocalDate, time: LocalTime): Long = date.atTime(time).atZone(zone()).toInstant().toEpochMilli()
}

class FixedClock(var time: Long, zone: ZoneId = ZoneId.of("Asia/Kolkata")) : Clock({ zone }) {
    override fun now(): Long = time
    fun advance(ms: Long) { time += ms }
}
