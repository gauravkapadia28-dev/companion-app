package com.companion2.module

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProjectionTest {

    private class Harness {
        val store = InMemoryModuleStore()
        val port = FakePort()
        val model = FakeModel()
        var nowMs: Long = 0
        val gate = AdultGate(store.gateStorage) { nowMs }
        val variant = store.createVariant(label = null, policy = OutboundBoundary.Policy.DIGEST, at = 0)
        val manager = SessionManager(
            port = port,
            store = store,
            gate = gate,
            prompts = PromptPack {
                if (it == "session_system.txt") "persona {{persona}} | relationship {{relationship}} | memories {{memories}} | transcript {{transcript}} | history {{history}}" else null
            },
            model = model,
            clock = { nowMs },
            variantId = variant.variantId
        )

        init {
            gate.confirmAdult(at = 0)
            gate.unlock(at = nowMs)
        }
    }

    private class LocalDigestSlot(
        private val clock: () -> Long,
        private val cooldownMs: Long = 360 * 60_000L
    ) {
        private var acceptedAt: Long? = null
        private var expiresAt: Long? = null
        private var currentDigest: DigestV3? = null

        fun accept(digest: DigestV3): Boolean {
            val now = clock()
            if (acceptedAt != null && now - acceptedAt!! < cooldownMs) return false
            acceptedAt = now
            expiresAt = now + cooldownMs
            currentDigest = digest
            return true
        }

        fun current(): DigestV3? {
            val now = clock()
            if (expiresAt != null && now >= expiresAt!!) {
                acceptedAt = null
                expiresAt = null
                currentDigest = null
            }
            return currentDigest
        }
    }

    @Test
    fun hintExposesOnlyTheBand() {
        var now = 0L
        val slot = LocalDigestSlot({ now })
        val digest = DigestV3(3, ClosenessBand.WARMER, AdultEmulation.NONE)
        slot.accept(digest)
        val hint = slot.current()!!
        val realFields = hint::class.java.declaredFields.filterNot {
            it.isSynthetic || java.lang.reflect.Modifier.isStatic(it.modifiers)
        }
        assertEquals(3, realFields.size)
        assertTrue(realFields.any { it.name == "schemaVersion" })
        assertTrue(realFields.any { it.name == "closenessBand" })
        assertTrue(realFields.any { it.name == "adultEmulation" })
        // P18/P19: no stop field exists anywhere in the digest projection.
        assertTrue(realFields.none { it.name == "stopRequested" })
    }

    @Test
    fun hintExistsOnlyWhileSlotUnexpired() {
        var now = 0L
        val slot = LocalDigestSlot({ now }, 60 * 60_000L)
        val digest = DigestV3(3, ClosenessBand.UNCHANGED, AdultEmulation.NONE)
        slot.accept(digest)
        assertEquals(digest, slot.current())
        now = 59 * 60_000L
        assertEquals(digest, slot.current())
        now = 60 * 60_000L
        assertNull(slot.current())
        // The sim's public surface is only accept/current — no timestamp getter exists to read.
        val publicMethods = slot::class.java.declaredMethods.filter { !java.lang.reflect.Modifier.isPrivate(it.modifiers) }
        assertTrue(publicMethods.isNotEmpty() && publicMethods.all { it.name == "accept" || it.name == "current" })
    }

    @Test
    fun serializedDigestsCarryNoStopField() {
        // P18/P19: the wire form has three coarse fields only; the retired stop
        // key cannot appear.
        for (band in ClosenessBand.entries) {
            val json = contractJson.encodeToString(DigestV3.serializer(), DigestV3(3, band, AdultEmulation.NONE))
            assertTrue("stop" !in json, "stop must not appear in $json")
            assertEquals(DigestV3(3, band, AdultEmulation.NONE), LeakFilter.parse(json))
        }
    }

    @Test
    fun memorySummarizerInputHasNoHintBytes() = kotlinx.coroutines.test.runTest {
        val h = Harness()
        val id1 = h.manager.enter()
        h.manager.exit(id1, closenessStep = 1)
        h.nowMs += 60 * 60_000L
        val id2 = h.manager.enter()
        h.manager.turn(id2, "test")
        val prompt = h.model.lastSystem!!
        assertFalse(prompt.contains("closeness_band"))
        assertFalse(prompt.contains("stop_requested"))
        assertFalse(prompt.contains("COLDER"))
        assertFalse(prompt.contains("UNCHANGED"))
        assertFalse(prompt.contains("WARMER"))
        assertFalse(prompt.contains("YES"))
    }
}