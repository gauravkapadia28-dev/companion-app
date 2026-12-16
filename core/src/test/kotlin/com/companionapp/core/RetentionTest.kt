package com.companionapp.core

import java.lang.reflect.Proxy
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RetentionTest {
    @Test
    fun openingsKeepRecentHistoryAndAnUnansweredStreakOverAYear() {
        checkOpeningRetention(OutreachConfig(), retentionDays = 60)
        checkOpeningRetention(OutreachConfig(freshnessDays = 75), retentionDays = 75)
    }

    private fun checkOpeningRetention(config: OutreachConfig, retentionDays: Int) {
        val start = LocalDate.of(2025, 1, 1)
        val dayMs = 86_400_000L
        val firstAt = start.toEpochDay() * dayMs
        val openings = linkedMapOf<String, Opening>()
        val sentHistory = mutableListOf<Opening>()
        var lastReply = firstAt - 1

        fun opening(i: Int, status: String): Opening {
            val at = firstAt + i * dayMs
            return Opening("$status-$i", start.plusDays(i.toLong()).toString(), at, at + dayMs,
                "share", "topic $i", "", emptyList(), 0.5, at, status = status,
                sentAt = at.takeIf { status == "sent" })
        }

        fun paused(history: Collection<Opening>): Boolean =
            history.mapNotNull { it.sentAt }.sortedDescending()
                .getOrNull(config.pauseAfterUnanswered - 1)?.let { it > lastReply } ?: false

        val pending = opening(0, "pending")
        openings[pending.id] = pending
        repeat(365) { i ->
            val now = firstAt + i * dayMs
            val dropped = opening(i, "dropped")
            openings[dropped.id] = dropped
            if (i < 180) {
                // Stop replying before the last two sends so the final streak is unanswered.
                if (i in 1 until 178) lastReply = now - 1
                val sent = opening(i, "sent")
                openings[sent.id] = sent
                sentHistory += sent
            }
            expiredOpenings(openings.values.toList(), now, config).forEach { openings.remove(it.id) }

            assertTrue(openings.size <= 2 * (retentionDays + 1) + 1)
            if (retentionDays == 60) {
                val firstRetained = (i - retentionDays).coerceAtLeast(0)
                assertEquals((firstRetained..i).map { "dropped-$it" },
                    openings.values.filter { it.status == "dropped" }.map { it.id })
                val cutoff = now - retentionDays * dayMs
                assertEquals(sentHistory.filter { it.sentAt!! >= cutoff },
                    openings.values.filter { it.sentAt != null && it.sentAt >= cutoff })
            }
            assertEquals(pending, openings[pending.id])
            assertEquals(paused(sentHistory), paused(openings.values))
            assertEquals(sentHistory.filter { it.sentAt == now }, openings.values.filter { it.sentAt == now })
            val since = now - config.freshnessDays * dayMs
            assertEquals(sentHistory.filter { it.sentAt!! > since },
                openings.values.filter { it.sentAt != null && it.sentAt > since })
        }
        assertTrue(paused(openings.values))
        assertEquals(sentHistory.takeLast(2), openings.values.filter { it.status == "sent" })
        lastReply = firstAt + 364 * dayMs
        assertFalse(paused(openings.values))
    }

    @Test
    fun storyMarkersPersistSameSizeReplacementsAndDoNotReopenExistingStoriesOverAYear() {
        val store = retentionStore()
        repeat(365) { day ->
            val current = setOf("long-running", "story-$day")
            val sync = StoryLoopIds(store, current)
            assertEquals(if (day == 0) emptySet() else setOf("long-running"), sync.remembered)
            sync.remembered.addAll(current)
            sync.save()

            // A fresh sync must remember both stories without creating another loop.
            assertEquals(current, StoryLoopIds(store, current).remembered)
            // Read without a filter to check that stale IDs were removed from storage itself.
            val allIds = (0..day).map { "story-$it" }.toSet() + "long-running"
            assertEquals(current, StoryLoopIds(store, allIds).remembered)
        }
    }

    @Test
    fun illnessMarkersAgeOutOverAYearWithoutRedrawingRecentOrReplannedDays() {
        val store = retentionStore()
        val markers = IllnessDrawMarkers(store)
        val start = LocalDate.of(2025, 1, 1)
        val old = start.minusDays(90)
        store.putRecord(LifeRecords.K_PLAN, old.toString(), "{}")
        store.put("life.illness_drawn.$old", "1")
        val daysWithEvents = mutableSetOf<LocalDate>()
        fun draw(d: LocalDate, today: LocalDate) = markers.markIfNew(d, today) { d in daysWithEvents }

        repeat(365) { i ->
            val today = start.plusDays(i.toLong())
            markers.prune(today)
            assertTrue(draw(today, today))
            daysWithEvents += today
            assertFalse(draw(today, today))
            if (i >= 2) assertFalse(draw(today.minusDays(2), today))
            if (i >= 3) assertFalse(draw(start, today))
            assertTrue(store.records("life.illness_drawn").size <= 3)
        }
        assertNull(store.get("life.illness_drawn.$old"))
        val today = start.plusDays(364)
        val ahead = today.plusDays(1)
        assertTrue(draw(ahead, today))
        markers.prune(today)
        assertFalse(draw(ahead, today))
        assertFalse(draw(today.minusDays(2), today))
    }

    // Only the KV and record operations used by these retention stores are needed here.
    private fun retentionStore(): Store {
        val kv = mutableMapOf<String, String>()
        val records = mutableMapOf<String, MutableMap<String, String>>()
        return Proxy.newProxyInstance(Store::class.java.classLoader, arrayOf(Store::class.java)) { _, method, args ->
            val key = args[0] as String
            when (method.name) {
                "get" -> kv[key]
                "put" -> {
                    val value = args[1] as String?
                    if (value == null) kv.remove(key) else kv[key] = value
                    null
                }
                "record" -> records[key]?.get(args[1] as String)
                "records" -> records[key].orEmpty().toList()
                "putRecord" -> {
                    val group = records.getOrPut(key) { mutableMapOf() }
                    val id = args[1] as String
                    val value = args[2] as String?
                    if (value == null) group.remove(id) else group[id] = value
                    null
                }
                else -> error("Unexpected Store method: ${method.name}")
            }
        } as Store
    }
}
