package com.companion2.module

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FakePort : CompanionPort {
    var hasCharacter: Boolean = true
    var accept = true
    var snapshotCount = 0
    val digests = mutableListOf<DigestV3>()

    override fun snapshot(now: Long): SessionSnapshot? {
        if (!hasCharacter) return null
        snapshotCount++
        return SessionSnapshot(
            persona = PersonaSnapshot(name = "Sam", userName = "G", relationship = "partner", stage = "close"),
            relationship = RelationshipState(warmth = 70, trust = 80),
            memories = listOf(MemoryLine("they moved in together in March", kind = "event", importance = 5)),
            recentTranscript = listOf(TranscriptLine("user", "hey", 10), TranscriptLine("companion", "hey you", 11)),
            takenAt = now,
        )
    }

    override fun applyDigest(digest: DigestV3): Boolean {
        digests += digest
        return accept
    }
}

class FakeModel : ModelClient {
    var calls = 0
    var lastSystem: String? = null
    var reply: String = "there you are"

    override suspend fun complete(model: String, system: String, messages: List<String>, maxTokens: Int, temperature: Double): ModelReply {
        calls++
        lastSystem = system
        return ModelReply(text = reply, promptTokens = 10, completionTokens = 5, costUsd = 0.001, latencyMs = 4)
    }
}

class SessionTest {

    private class Harness(
        policy: OutboundBoundary.Policy,
        hasCharacter: Boolean = true,
        unlock: Boolean = true,
        startMs: Long = 0,
        approve: Boolean = true
    ) {
        val store = InMemoryModuleStore()
        val port = FakePort().apply { this.hasCharacter = hasCharacter }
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
            approver = { approve }
        )

        init {
            // P11: a single confirmation opens the gate; unlock=false means NO
            // confirmation at all, so the gate stays locked.
            if (unlock) gate.confirmAdult(at = startMs)
        }
    }

    @Test
    fun lockedGateBlocksEnter() {
        val h = Harness(OutboundBoundary.Policy.SEALED, unlock = false)
        assertFailsWith<IllegalStateException> { h.manager.enter() }
        assertEquals(0, h.port.snapshotCount)
    }

    @Test
    fun enterWithoutCharacterFails() {
        val h = Harness(OutboundBoundary.Policy.SEALED, hasCharacter = false)
        assertFailsWith<IllegalStateException> { h.manager.enter() }
    }

    @Test
    fun turnStoresBothTurnsAndReturnsReply() = runTest {
        val h = Harness(OutboundBoundary.Policy.SEALED)
        val id = h.manager.enter()
        val reply = h.manager.turn(id, "hi")
        assertEquals("there you are", reply)
        val turns = h.store.turns(h.variant.variantId, id)
        assertEquals(2, turns.size)
        assertEquals(SessionManager.ROLE_USER, turns[0].role)
        assertEquals(SessionManager.ROLE_COMPANION, turns[1].role)
    }

    @Test
    fun turnBuildsSystemPromptFromSnapshotAndHistory() = runTest {
        val h = Harness(OutboundBoundary.Policy.SEALED)
        val id = h.manager.enter()
        h.manager.turn(id, "hi")
        h.manager.turn(id, "hello again")
        val system = h.model.lastSystem ?: ""
        assertTrue("Sam" in system, "persona name missing")
        assertTrue("they moved in together in March" in system, "memory missing")
        assertTrue("G: hi" in system, "history missing")
    }

    @Test
    fun spendAccumulatesModelCost() = runTest {
        val h = Harness(OutboundBoundary.Policy.SEALED)
        val id = h.manager.enter()
        h.manager.turn(id, "one")
        h.manager.turn(id, "two")
        assertEquals(0.002, h.manager.spendUsd(), 1e-9)
    }

    @Test
    fun exitRecordsOutcomeWithParams() {
        val h = Harness(OutboundBoundary.Policy.DIGEST)
        val id = h.manager.enter()
        h.manager.exit(id, closenessStep = 2, stop = true)
        val outcome = h.store.getOutcomes(h.variant.variantId).first()
        assertEquals(2, outcome.closenessStep)
        assertTrue(outcome.stop)
    }

    @Test
    fun cadenceGateHonorsCooldown() {
        val h = Harness(OutboundBoundary.Policy.DIGEST)
        h.manager.setDigestCooldownMinutes(60) // 60 min cooldown

        val id1 = h.manager.enter()
        h.manager.exit(id1, closenessStep = 1)
        assertEquals(1, h.port.digests.size) // First emit

        h.nowMs += 59 * 60_000L // 59 minutes later
        val id2 = h.manager.enter()
        h.manager.exit(id2, closenessStep = 1)
        assertEquals(1, h.port.digests.size) // Still in cooldown

        h.nowMs += 60_000L // Now 60 minutes since first accept
        val id3 = h.manager.enter()
        h.manager.exit(id3, closenessStep = 1)
        assertEquals(2, h.port.digests.size) // Cooldown elapsed
    }

    @Test
    fun defaultApproverFailsClosed() {
        val h = Harness(OutboundBoundary.Policy.DIGEST, approve = false)
        // A manager with the DEFAULT approver (no injection) must not emit anything.
        val defaultManager = SessionManager(
            port = h.port,
            store = h.store,
            gate = h.gate,
            prompts = PromptPack {
                if (it == "session_system.txt") "persona {{persona}} | relationship {{relationship}} | memories {{memories}} | transcript {{transcript}} | history {{history}}" else null
            },
            model = h.model,
            clock = { h.nowMs },
            variantId = h.variant.variantId,
        )

        val id1 = defaultManager.enter()
        defaultManager.exit(id1, closenessStep = 1)
        assertEquals(0, h.port.digests.size) // Fail-closed: nothing crosses
        assertTrue(h.store.getOutcomes(h.variant.variantId).all { it.sentAt == null }) // Backlog kept silently

        defaultManager.approver = { true } // The UI must inject the real approval
        h.nowMs += 360 * 60_000L
        val id2 = defaultManager.enter()
        defaultManager.exit(id2, closenessStep = 0)
        assertEquals(1, h.port.digests.size) // Approved at a later close
    }

    @Test
    fun firstExitRequiresApproval() {
        val h = Harness(OutboundBoundary.Policy.DIGEST, approve = false)
        val id = h.manager.enter()
        // First-ever exit skips the cooldown but is still a crossing: approval required.
        h.manager.exit(id, closenessStep = 1)
        assertEquals(0, h.port.digests.size)
        assertNull(h.store.get(h.variant.variantId, SessionManager.KEY_LAST_ACCEPTED))
    }

    @Test
    fun gateLockedMidSessionBlocksTurnsWithoutAnyWrite() = runTest {
        val h = Harness(OutboundBoundary.Policy.DIGEST, approve = true)
        val id = h.manager.enter()
        val callsBefore = h.model.calls
        val turnsBefore = h.store.turns(h.variant.variantId, id).size

        h.gate.lock() // e.g. the 30-day lapse observed, or an explicit lock
        assertFailsWith<IllegalStateException> { h.manager.turn(id, "hello") }

        assertEquals(callsBefore, h.model.calls) // no model call while locked
        assertEquals(turnsBefore, h.store.turns(h.variant.variantId, id).size) // nothing written
        assertEquals(0, h.port.digests.size) // a lapse never produces a digest by itself
    }

    @Test
    fun turnOnEndedSessionIsRejected() = runTest {
        val h = Harness(OutboundBoundary.Policy.DIGEST, approve = true)
        val id = h.manager.enter()
        h.manager.exit(id)
        assertFailsWith<IllegalStateException> { h.manager.turn(id, "hello") }
    }

    @Test
    fun exitAfterLapseRunsNormalOutboundRulesAndStopEmitsNothingSpecial() = runTest {
        // P18: a stop is module-internal. A stop-driven close follows the same
        // rules as any close; with approval refused, NOTHING crosses.
        val h = Harness(OutboundBoundary.Policy.DIGEST, approve = false)
        val id = h.manager.enter()
        h.gate.lock() // session closes after the gate lapsed/locked
        h.manager.exit(id, stop = true) // explicit user stop
        assertEquals(0, h.port.digests.size)
        // The stop outcome is recorded internally for the module's own state.
        assertTrue(h.store.getOutcomes(h.variant.variantId).single().stop)
    }

    @Test
    fun companionTurnRecordedAtPassedNow() = runTest {
        val h = Harness(OutboundBoundary.Policy.DIGEST, approve = true)
        val id = h.manager.enter()
        val turnNow = h.nowMs + 999 // differs from clock() to prove `now` is used
        h.manager.turn(id, "hi", now = turnNow)
        assertEquals(turnNow, h.store.turns(h.variant.variantId, id).last().at)
    }

    @Test
    fun approvalGateHonorsApprover() {
        val h = Harness(OutboundBoundary.Policy.DIGEST, approve = false)

        val id1 = h.manager.enter()
        h.manager.exit(id1, closenessStep = 1)
        assertEquals(0, h.port.digests.size) // Approval refused

        h.nowMs += 360 * 60_000L // Cooldown elapsed
        val id2 = h.manager.enter()
        h.manager.exit(id2, closenessStep = 1)
        assertEquals(0, h.port.digests.size) // Still refused

        h.manager.approver = { true } // Now approved
        val id3 = h.manager.enter()
        h.manager.exit(id3, closenessStep = 1)
        assertEquals(1, h.port.digests.size) // Approved
    }

    @Test
    fun approvalRefusalRetriesSameCanonicalStruct() {
        val seen = mutableListOf<DigestV3>()
        val h = Harness(OutboundBoundary.Policy.DIGEST, approve = true)
        h.manager.approver = { d -> seen += d; false }

        val id1 = h.manager.enter()
        h.manager.exit(id1, closenessStep = 2)
        assertEquals(0, h.port.digests.size)
        assertNull(h.store.get(h.variant.variantId, SessionManager.KEY_LAST_ACCEPTED))
        assertTrue(h.store.getOutcomes(h.variant.variantId).all { it.sentAt == null })

        h.nowMs += 360 * 60_000L
        h.manager.approver = { d -> seen += d; true }
        val id2 = h.manager.enter()
        h.manager.exit(id2, closenessStep = 2)
        assertEquals(1, h.port.digests.size)
        // The retry is the same canonical struct the refusal saw, never a rewritten vector.
        assertEquals(seen[0], seen[1])
        assertEquals(h.port.digests.single(), seen[1])
        assertTrue(h.store.get(h.variant.variantId, SessionManager.KEY_LAST_ACCEPTED) != null)
    }

    @Test
    fun stopCloseFollowsTheOrdinaryPath() {
        // P18: no stop bypass exists. With approval refused nothing emits; the
        // stop session sits in the backlog and later folds to a plain band
        // that carries no stop fact, gated by the same cooldown and approval.
        val h = Harness(OutboundBoundary.Policy.DIGEST, approve = false)
        h.manager.setDigestCooldownMinutes(360) // Max cooldown

        val id1 = h.manager.enter()
        h.manager.exit(id1, closenessStep = 1)
        assertEquals(0, h.port.digests.size) // Approval refused

        val id2 = h.manager.enter()
        h.manager.exit(id2, stop = true)
        assertEquals(0, h.port.digests.size) // Stop emits nothing special

        h.manager.approver = { true }
        h.nowMs += 360 * 60_000L
        val id3 = h.manager.enter()
        h.manager.exit(id3, closenessStep = 0)
        assertEquals(1, h.port.digests.size) // ONE digest for the whole backlog
        val d = h.port.digests.first()
        assertEquals(ClosenessBand.WARMER, d.closenessBand)
    }

    @Test
    fun cooldownSettingClamped() {
        val h = Harness(OutboundBoundary.Policy.DIGEST)

        h.manager.setDigestCooldownMinutes(5) // Below min
        assertEquals(60, h.manager.getCooldownMs() / 60_000L)

        h.manager.setDigestCooldownMinutes(9999) // Above max
        assertEquals(360, h.manager.getCooldownMs() / 60_000L)

        h.manager.setDigestCooldownMinutes(120) // Valid
        assertEquals(120, h.manager.getCooldownMs() / 60_000L)

        // A fresh variant starts at the default (the setting lives on the record now).
        val fresh = h.store.createVariant(label = null, policy = OutboundBoundary.Policy.DIGEST, at = 0)
        assertEquals(SessionManager.DEFAULT_COOLDOWN_MIN, fresh.cooldownMinutes)
    }

    @Test
    fun cooldownSetterIsBoundToTheManagersVariant() {
        val h = Harness(OutboundBoundary.Policy.DIGEST)
        val other = h.store.createVariant(label = null, policy = OutboundBoundary.Policy.DIGEST, at = 0)
        h.manager.setDigestCooldownMinutes(60)
        assertEquals(60, h.store.variant(h.variant.variantId)?.cooldownMinutes)
        // The setter has no variantId parameter (compile-level binding); this
        // pins the behavior: another variant's setting is untouched.
        assertEquals(SessionManager.DEFAULT_COOLDOWN_MIN, h.store.variant(other.variantId)?.cooldownMinutes)
    }

    @Test
    fun createVariantDefaultUsesTheSharedConstant() {
        val h = Harness(OutboundBoundary.Policy.DIGEST)
        val fresh = h.store.createVariant(label = null, policy = OutboundBoundary.Policy.DIGEST, at = 0)
        assertEquals(SessionManager.DEFAULT_COOLDOWN_MIN, fresh.cooldownMinutes)
    }

    @Test
    fun doubleExitThrowsAndLeavesStoreStateUntouched() {
        val h = Harness(OutboundBoundary.Policy.DIGEST)
        val id = h.manager.enter()
        h.manager.exit(id, closenessStep = 2, stop = true)
        val endedAt = h.store.session(h.variant.variantId, id)?.endedAt
        val outcomeCount = h.store.getOutcomes(h.variant.variantId).size
        val digestCount = h.port.digests.size
        assertTrue(endedAt != null)
        assertFailsWith<IllegalStateException> { h.manager.exit(id, closenessStep = 5) }
        assertEquals(endedAt, h.store.session(h.variant.variantId, id)?.endedAt)
        assertEquals(outcomeCount, h.store.getOutcomes(h.variant.variantId).size)
        assertEquals(digestCount, h.port.digests.size)
    }

    @Test
    fun multiWindowBacklogFoldsIntoOneDigest() {
        val h = Harness(OutboundBoundary.Policy.DIGEST, approve = false)
        h.manager.setDigestCooldownMinutes(60)
        // Three windows pass with every crossing refused; the backlog only grows.
        val s1 = h.manager.enter()
        h.manager.exit(s1, closenessStep = 2)
        h.nowMs += 2 * 60 * 60_000L
        val s2 = h.manager.enter()
        h.manager.exit(s2, closenessStep = -1)
        h.nowMs += 2 * 60 * 60_000L
        val s3 = h.manager.enter()
        h.manager.exit(s3, closenessStep = 2)
        assertEquals(0, h.port.digests.size)

        h.manager.approver = { true }
        h.nowMs += 2 * 60 * 60_000L
        val s4 = h.manager.enter()
        h.manager.exit(s4)
        assertEquals(1, h.port.digests.size) // ONE digest for the whole backlog
        assertEquals(ClosenessBand.WARMER, h.port.digests.single().closenessBand)
    }

    @Test
    fun rejectedDigestKeepsBacklogAndRetriesSameStruct() {
        val h = Harness(OutboundBoundary.Policy.DIGEST)
        h.port.accept = false
        val s1 = h.manager.enter()
        h.manager.exit(s1, closenessStep = 2)
        // The port saw the attempt but refused it: no accept recorded, backlog kept unsent.
        assertEquals(1, h.port.digests.size)
        assertNull(h.store.get(h.variant.variantId, SessionManager.KEY_LAST_ACCEPTED))
        assertTrue(h.store.getOutcomes(h.variant.variantId).all { it.sentAt == null })

        h.nowMs += 360 * 60_000L
        h.port.accept = true
        val s2 = h.manager.enter()
        h.manager.exit(s2, closenessStep = 2)
        assertEquals(2, h.port.digests.size)
        // The retry carries the same canonical struct, never a rewritten legal vector.
        assertEquals(h.port.digests[0], h.port.digests[1])
        assertTrue(h.store.get(h.variant.variantId, SessionManager.KEY_LAST_ACCEPTED) != null)
    }

    @Test
    fun sealedPolicyNeverEmits() {
        val h = Harness(OutboundBoundary.Policy.SEALED)
        val s1 = h.manager.enter()
        h.manager.exit(s1, closenessStep = 2)
        h.nowMs += 360 * 60_000L
        val s2 = h.manager.enter()
        h.manager.exit(s2, closenessStep = 2)
        assertEquals(0, h.port.digests.size)
    }

    @Test
    fun secondVariantIdIsIsolated() {
        val h = Harness(OutboundBoundary.Policy.DIGEST)
        val other = h.store.createVariant(label = "seven", policy = OutboundBoundary.Policy.DIGEST, at = 1)
        h.store.addOutcome(other.variantId, SessionOutcome(variantId = other.variantId, closenessStep = -2, stop = true, policy = OutboundBoundary.Policy.DIGEST, createdAt = 1))
        val id = h.manager.enter()
        h.manager.exit(id, closenessStep = 2)
        h.nowMs += 360 * 60_000L
        val id2 = h.manager.enter()
        h.manager.exit(id2, closenessStep = 2)
        // Variant 7's stop must not leak into variant 0's digests, on either crossing.
        assertEquals(2, h.port.digests.size)
        for (d in h.port.digests) {
            assertEquals(ClosenessBand.WARMER, d.closenessBand)
        }
    }

    @Test
    fun backwardClockJumpNeverEmits() {
        val h = Harness(OutboundBoundary.Policy.DIGEST)
        h.manager.setDigestCooldownMinutes(60)
        val s1 = h.manager.enter()
        h.manager.exit(s1, closenessStep = 2)
        assertEquals(1, h.port.digests.size)
        val before = h.port.digests.size
        h.nowMs -= 10 * 60_000L // jump back inside the cooldown window
        val s2 = h.manager.enter()
        h.manager.exit(s2, closenessStep = 2)
        assertEquals(before, h.port.digests.size)
    }

    // P19: the adultEmulated marker travels exit -> outcome -> fold -> wire,
    // changing nothing but the adult_emulation enum on the emitted vector.

    @Test
    fun exitWithAdultEmulatedEmitsTheEmulatedVector() {
        val h = Harness(OutboundBoundary.Policy.DIGEST, approve = true)
        val id = h.manager.enter()
        h.manager.exit(id, closenessStep = 1, adultEmulated = true)
        assertEquals(1, h.port.digests.size)
        val d = h.port.digests.single()
        assertEquals(ClosenessBand.WARMER, d.closenessBand)
        assertEquals(AdultEmulation.EMULATED, d.adultEmulation)
        // The emitted vector is byte-identical to the canonical EMULATED shape.
        assertEquals(
            """{"schema_version":3,"closeness_band":"WARMER","adult_emulation":"EMULATED"}""",
            contractJson.encodeToString(DigestV3.serializer(), d),
        )
    }

    @Test
    fun adultEmulatedAfterCooldownElapsedEmitsTheEmulatedVector() {
        val h = Harness(OutboundBoundary.Policy.DIGEST, approve = true)
        h.manager.setDigestCooldownMinutes(60)
        val id1 = h.manager.enter()
        h.manager.exit(id1, closenessStep = 1)
        assertEquals(1, h.port.digests.size) // First emit: (WARMER, NONE)
        assertEquals(AdultEmulation.NONE, h.port.digests.single().adultEmulation)

        h.nowMs += 60 * 60_000L // Cooldown elapsed
        val id2 = h.manager.enter()
        h.manager.exit(id2, closenessStep = 0, adultEmulated = true)
        assertEquals(2, h.port.digests.size)
        val d = h.port.digests.last()
        assertEquals(ClosenessBand.UNCHANGED, d.closenessBand)
        assertEquals(AdultEmulation.EMULATED, d.adultEmulation)
    }

    @Test
    fun allSessionsAdultEmulatedFalseEmitsTheNoneVector() {
        val h = Harness(OutboundBoundary.Policy.DIGEST, approve = true)
        val id1 = h.manager.enter()
        h.manager.exit(id1, closenessStep = 1, adultEmulated = false)
        h.nowMs += 360 * 60_000L
        val id2 = h.manager.enter()
        h.manager.exit(id2, closenessStep = -1, adultEmulated = false)
        assertEquals(2, h.port.digests.size)
        val last = h.port.digests.last()
        assertEquals(ClosenessBand.COLDER, last.closenessBand)
        assertEquals(AdultEmulation.NONE, last.adultEmulation)
    }

    @Test
    fun sealedPolicyNeverEmitsEvenWithAdultEmulated() {
        val h = Harness(OutboundBoundary.Policy.SEALED, approve = true)
        val id = h.manager.enter()
        h.manager.exit(id, closenessStep = 2, adultEmulated = true)
        assertEquals(0, h.port.digests.size)
    }

    companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
