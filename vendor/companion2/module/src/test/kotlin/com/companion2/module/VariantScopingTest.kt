package com.companion2.module

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VariantScopingTest {

    private class Harness {
        val store = InMemoryModuleStore()
        var nowMs: Long = 0
        val clock = { nowMs }
    }

    @Test
    fun idMixup_variantASeesNoRowsOfVariantB() {
        val h = Harness()
        val variantA = h.store.createVariant("A", OutboundBoundary.Policy.SEALED, h.clock())
        val variantB = h.store.createVariant("B", OutboundBoundary.Policy.SEALED, h.clock())

        val sessionA = h.store.openSession(variantA.variantId, SessionRecord(variantId = variantA.variantId, startedAt = h.clock(), snapshotJson = "{}"))
        val sessionB = h.store.openSession(variantB.variantId, SessionRecord(variantId = variantB.variantId, startedAt = h.clock(), snapshotJson = "{}"))

        h.store.addTurn(variantA.variantId, Turn(variantId = variantA.variantId, sessionId = sessionA, role = "user", text = "hi", at = h.clock()))
        h.store.addTurn(variantB.variantId, Turn(variantId = variantB.variantId, sessionId = sessionB, role = "user", text = "hello", at = h.clock()))

        h.store.addOutcome(variantA.variantId, SessionOutcome(variantId = variantA.variantId, closenessStep = 1, stop = false, policy = OutboundBoundary.Policy.SEALED, createdAt = h.clock()))
        h.store.addOutcome(variantB.variantId, SessionOutcome(variantId = variantB.variantId, closenessStep = -1, stop = true, policy = OutboundBoundary.Policy.SEALED, createdAt = h.clock()))

        h.store.put(variantA.variantId, "key", "valueA")
        h.store.put(variantB.variantId, "key", "valueB")

        assertEquals(1, h.store.sessions(variantA.variantId).size)
        assertEquals(1, h.store.turns(variantA.variantId, sessionA).size)
        assertEquals(1, h.store.getOutcomes(variantA.variantId).size)
        assertEquals("valueA", h.store.get(variantA.variantId, "key"))

        assertNull(h.store.session(variantA.variantId, sessionB))
        assertTrue(h.store.turns(variantA.variantId, sessionB).isEmpty())
        assertTrue(h.store.getOutcomes(variantA.variantId).none { it.stop })
        assertNull(h.store.get(variantA.variantId, "other"))
    }

    @Test
    fun concurrentVariantsDoNotShareBuffers() = kotlinx.coroutines.test.runTest {
        val h = Harness()
        val variantA = h.store.createVariant("A", OutboundBoundary.Policy.SEALED, h.clock())
        val variantB = h.store.createVariant("B", OutboundBoundary.Policy.SEALED, h.clock())

        val modelA = RecordingModel()
        val modelB = RecordingModel()
        // The gate is module-level: one unlock covers both managers.
        val gate = AdultGate(h.store.gateStorage) { h.clock() }
        gate.confirmAdult(at = 0)
        assertTrue(gate.unlock(at = 0))
        val managerA = SessionManager(
            port = FakePort(),
            store = h.store,
            gate = AdultGate(h.store.gateStorage) { h.clock() },
            prompts = PromptPack {
                if (it == "session_system.txt") "persona {{persona}} | history {{history}}" else null
            },
            model = modelA,
            clock = h.clock,
            variantId = variantA.variantId
        )
        val managerB = SessionManager(
            port = FakePort(),
            store = h.store,
            gate = AdultGate(h.store.gateStorage) { h.clock() },
            prompts = PromptPack {
                if (it == "session_system.txt") "persona {{persona}} | history {{history}}" else null
            },
            model = modelB,
            clock = h.clock,
            variantId = variantB.variantId
        )

        val sessionA = managerA.enter()
        val sessionB = managerB.enter()

        managerA.turn(sessionA, "alpha-message")
        managerB.turn(sessionB, "beta-message")

        assertEquals(2, h.store.turns(variantA.variantId, sessionA).size)
        assertEquals(2, h.store.turns(variantB.variantId, sessionB).size)
        assertEquals("alpha-message", h.store.turns(variantA.variantId, sessionA).first().text)
        assertEquals("beta-message", h.store.turns(variantB.variantId, sessionB).first().text)
        // Each model only ever saw its own variant's prompt content.
        assertEquals(listOf("alpha-message"), modelA.lastMessages)
        assertEquals(listOf("beta-message"), modelB.lastMessages)
        assertFalse(modelA.lastSystem!!.contains("beta-message"))
        assertFalse(modelB.lastSystem!!.contains("alpha-message"))
    }

    @Test
    fun deleteVariantLeavesNoReadableRow() {
        val h = Harness()
        var hookInvoked = false
        h.store.onVariantContentKeyDestroyed = { hookInvoked = true }

        val variant = h.store.createVariant("test", OutboundBoundary.Policy.SEALED, h.clock())
        val session = h.store.openSession(variant.variantId, SessionRecord(variantId = variant.variantId, startedAt = h.clock(), snapshotJson = "{}"))
        h.store.addTurn(variant.variantId, Turn(variantId = variant.variantId, sessionId = session, role = "user", text = "hi", at = h.clock()))
        h.store.addOutcome(variant.variantId, SessionOutcome(variantId = variant.variantId, closenessStep = 1, stop = false, policy = OutboundBoundary.Policy.SEALED, createdAt = h.clock()))
        h.store.put(variant.variantId, "key", "value")
        h.store.setVariantCooldownMinutes(variant.variantId, 120)

        assertTrue(h.store.deleteVariant(variant.variantId))
        assertNull(h.store.variant(variant.variantId))
        assertTrue(h.store.sessions(variant.variantId).isEmpty())
        assertTrue(h.store.turns(variant.variantId, session).isEmpty())
        assertTrue(h.store.getOutcomes(variant.variantId).isEmpty())
        assertNull(h.store.get(variant.variantId, "key"))
        assertTrue(hookInvoked)
        assertFalse(h.store.deleteVariant(variant.variantId))
    }

    @Test
    fun everyRepositoryCallRequiresVariantId() {
        val methods = ModuleStore::class.java.declaredMethods
        val variantCrudMethods = setOf(
            "createVariant", "variants", "variant", "setVariantPolicy", 
            "setVariantCooldownMinutes", "deleteVariant", "markVariantUsed"
        )
        methods.forEach { method ->
            if (!variantCrudMethods.contains(method.name)) {
                assertTrue(method.parameterTypes.any { it == Long::class.javaPrimitiveType }, 
                    "Method ${method.name} lacks variantId parameter")
            }
        }
    }

    @Test
    fun sessionCannotOpenWithoutVariant() {
        val h = Harness()
        val gate = AdultGate(h.store.gateStorage) { h.clock() }
        gate.confirmAdult(at = 0)
        assertTrue(gate.unlock(at = 0))
        val manager = SessionManager(
            port = FakePort(),
            store = h.store,
            gate = gate,
            prompts = PromptPack {
                if (it == "session_system.txt") "persona {{persona}} | history {{history}}" else null
            },
            model = RecordingModel(),
            clock = h.clock,
            variantId = 999
        )
        assertFailsWith<IllegalArgumentException> { manager.enter() }
    }

    private class FakePort : CompanionPort {
        override fun snapshot(now: Long): SessionSnapshot? = SessionSnapshot(takenAt = now)
        override fun applyDigest(digest: DigestV3): Boolean = true
    }

    private class RecordingModel : ModelClient {
        var lastSystem: String? = null
        var lastMessages: List<String>? = null
        override suspend fun complete(model: String, system: String, messages: List<String>, maxTokens: Int, temperature: Double): ModelReply {
            lastSystem = system
            lastMessages = messages
            return ModelReply(text = "reply", promptTokens = 10, completionTokens = 5, costUsd = 0.001, latencyMs = 4)
        }
    }
}