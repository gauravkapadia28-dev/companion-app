package com.companion2.module

import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SpendCapTest {

    private class Harness(
        policy: OutboundBoundary.Policy,
        startMs: Long = 0,
    ) {
        val store = InMemoryModuleStore()
        val port = FakePort()
        val model = FakeModel()
        var nowMs: Long = startMs
        val gate = AdultGate(store.gateStorage) { nowMs }
        val variant = store.createVariant(label = null, policy = policy, at = startMs)
        val manager = SessionManager(
            port = port,
            store = store,
            gate = gate,
            prompts = PromptPack {
                if (it == "session_system.txt") "persona {{persona}} | relationship {{relationship}} | memories {{memories}} | transcript {{transcript}} | history {{history}}" else null
            },
            model = model,
            clock = { nowMs },
            variantId = variant.variantId,
            approver = { true }
        )

        init {
            gate.confirmAdult(at = startMs)
        }
    }

    private fun monthKey(now: Long): String =
        Instant.ofEpochMilli(now)
            .atZone(ZoneId.of("UTC"))
            .format(DateTimeFormatter.ofPattern("yyyy-MM"))

    @Test
    fun unparseableMonthlySpendFailsClosed() = runTest {
        val h = Harness(OutboundBoundary.Policy.SEALED)
        val id = h.manager.enter()
        h.store.put(h.variant.variantId, monthKey(h.nowMs), "not-a-number")

        assertFailsWith<IllegalStateException> { h.manager.turn(id, "hi") }
        assertEquals(0, h.model.calls)
        assertEquals(0, h.store.turns(h.variant.variantId, id).size)
    }

    @Test
    fun monthlySpendExactlyAtCapRefusesTurn() = runTest {
        val h = Harness(OutboundBoundary.Policy.SEALED)
        val id = h.manager.enter()
        val cap = ModelPolicy.DEFAULT.monthlyBudgetCapUsd
        h.store.put(h.variant.variantId, monthKey(h.nowMs), cap.toString())

        assertFailsWith<IllegalStateException> { h.manager.turn(id, "hi") }
        assertEquals(0, h.model.calls)
        assertEquals(0, h.store.turns(h.variant.variantId, id).size)
    }
}