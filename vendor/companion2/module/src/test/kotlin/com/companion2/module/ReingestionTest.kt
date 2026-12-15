package com.companion2.module

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReingestionTest {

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
            variantId = variant.variantId,
            approver = { true } // P8: default is fail-closed; these tests inject an explicit approver
        )

        init {
            gate.confirmAdult(at = 0)
            gate.unlock(at = nowMs)
        }
    }

    @Test
    fun acceptedDigestNeverReentersSnapshots() {
        val h = Harness()
        val id1 = h.manager.enter()
        val preApplySnapshot = h.store.session(h.variant.variantId, id1)!!.snapshotJson
        h.manager.exit(id1, closenessStep = 1)
        // Second session opens at the same instant so the snapshot bytes are comparable
        // (takenAt is the open time; the point is that accept changed no snapshot content).
        val id2 = h.manager.enter()
        val postApplySnapshot = h.store.session(h.variant.variantId, id2)!!.snapshotJson
        assertEquals(preApplySnapshot, postApplySnapshot)
        assertFalse(postApplySnapshot.contains("schema_version"))
        assertFalse(postApplySnapshot.contains("closeness_band"))
        assertFalse(postApplySnapshot.contains("stop_requested"))
        assertFalse(postApplySnapshot.contains("COLDER"))
        assertFalse(postApplySnapshot.contains("UNCHANGED"))
        assertFalse(postApplySnapshot.contains("WARMER"))
        assertFalse(postApplySnapshot.contains("YES"))
    }

    @Test
    fun snapshotConstructorTakesNoDigestOrHint() {
        val constructors = SessionSnapshot::class.java.declaredConstructors
        // No constructor (including compiler-synthesized ones) may accept a digest or hint.
        constructors.forEach { ctor ->
            assertFalse(ctor.parameterTypes.contains(DigestV3::class.java))
        }
        // The canonical constructor takes exactly persona, relationship, memories,
        // transcript tail and the taken-at instant — nothing digest- or hint-shaped.
        val canonical = constructors.firstOrNull { ctor ->
            val p = ctor.parameterTypes
            p.size == 5 &&
                p[0] == PersonaSnapshot::class.java &&
                p[1] == RelationshipState::class.java &&
                p[2] == List::class.java &&
                p[3] == List::class.java &&
                p[4] == Long::class.java
        }
        assertTrue(canonical != null, "no canonical 5-param constructor on SessionSnapshot")
        SessionSnapshot::class.java.declaredFields.forEach { field ->
            assertFalse(field.type == DigestV3::class.java)
        }
    }

    @Test
    fun backlogNotReachableFromSnapshotTypes() {
        val snapshotClasses = listOf(
            SessionSnapshot::class.java,
            PersonaSnapshot::class.java,
            RelationshipState::class.java,
            MemoryLine::class.java,
            TranscriptLine::class.java
        )
        snapshotClasses.forEach { clazz ->
            clazz.declaredFields.forEach { field ->
                val typeName = field.type.name
                assertFalse(typeName.contains("Outcome"))
                assertFalse(typeName.contains("Digest"))
                assertFalse(typeName.contains("Backlog"))
            }
        }
    }

    @Test
    fun acceptLeavesNoStateChange() {
        val h = Harness()
        val id1 = h.manager.enter()
        val preApplyTurns = h.store.turns(h.variant.variantId, id1).toList()
        val preApplySnapshot = h.store.session(h.variant.variantId, id1)!!.snapshotJson
        h.manager.exit(id1, closenessStep = 1)
        // Second session opens at the same instant so the snapshot bytes are comparable
        // (takenAt is the open time; the point is that accept changed no snapshot content).
        val id2 = h.manager.enter()
        val postApplyTurns = h.store.turns(h.variant.variantId, id2).toList()
        val postApplySnapshot = h.store.session(h.variant.variantId, id2)!!.snapshotJson
        assertEquals(preApplyTurns, postApplyTurns)
        assertEquals(preApplySnapshot, postApplySnapshot)
        // The accept records exactly its cooldown anchor — no log, no counter, no extra keys.
        assertTrue(h.store.get(h.variant.variantId, SessionManager.KEY_LAST_ACCEPTED) != null)
        assertEquals(1, h.port.digests.size)
    }

    @Test
    fun turnPromptAfterAcceptCarriesNoDigestBytes() = kotlinx.coroutines.test.runTest {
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