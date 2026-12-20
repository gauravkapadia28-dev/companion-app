package com.companionapp.core

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Round 4, A2: the source-consistency probes (P5 stale staged bytes, P6 refreshed tokens on TOO_LARGE)
 * and the retry boundaries: equal-length middle edits, visibility changes, deletion, page boundaries,
 * concurrent edits after the final page, failed disk writes, lost results, intervening edits and restart.
 */
class LinkConsistencyTest {
    private val gen = 7L
    private val start = 1_800_000_000_000L

    private class Env(
        val store: Store = InMemoryStore(),
        val staging: LinkStaging = LinkStaging(Files.createTempDirectory("link-consistency-").toFile()),
    )

    /** A store whose shared-message reads can inject a concurrent write, for the churn boundaries. */
    private class ChurnStore(private val backing: InMemoryStore) : Store by backing {
        var writeOnCall: Int = -1
        var writeEveryCall: Boolean = false
        private var calls = 0

        override fun sharedMessagesDescending(cutoff: Long, beforeDeliverAt: Long, beforeId: Long, limit: Int): List<Message> {
            val page = backing.sharedMessagesDescending(cutoff, beforeDeliverAt, beforeId, limit)
            val n = calls++
            if (writeEveryCall || n == writeOnCall) {
                backing.addMemory(Memory(text = "churn-$n", kind = Memory.KIND_FACT, importance = 1, createdAt = 1))
            }
            return page
        }
    }

    private fun card() = CharacterCard(
        name = "Mira", age = "21", pronouns = "she/her", userName = "Sam", city = "Pune",
        relationship = "close friend", relationshipKind = "close friend", stage = "middle",
        personality = "Warm and teasing", values = "Kindness", interests = "Ceramics",
        voice = VoiceProfile(notes = "short texts", petPhrases = "ok ok"),
    )

    private fun env(store: Store = InMemoryStore()): Env {
        val e = Env(store = store)
        store.put(CompanionEngine.KEY_CHARACTER, lenientJson.encodeToString(CharacterCard.serializer(), card()))
        assertTrue(LinkSender.setAllowed(e.store, e.staging, gen, true, start))
        return e
    }

    private fun plan(e: Env, now: Long = start + 10, maxBytes: Int = LinkV2.MAX_FORWARD_BYTES): LinkSyncPlan =
        LinkSender.planSync(e.store, e.staging, gen, LinkPeerState.READY, now, emptyMap(), WeekContent.EMPTY, emptyList(), maxBytes)

    private fun launch(e: Env, now: Long = start + 10, maxBytes: Int = LinkV2.MAX_FORWARD_BYTES): LinkSyncPlan.Launch =
        assertIs<LinkSyncPlan.Launch>(plan(e, now, maxBytes))

    private fun accept(e: Env, l: LinkSyncPlan.Launch, status: String = "APPLIED", now: Long = start + 20) =
        LinkSender.recordResult(e.store, e.staging, gen, l.transfer, LinkV2.CODE_OK, status, null, now)

    private fun text(l: LinkSyncPlan.Launch) = String(l.bytes, Charsets.UTF_8)

    // ---- P5: a retry must still describe what the owner chose to share ----

    @Test fun p5EditingAnOlderMessageForcesAFreshSnapshotWithNoReplayOfRemovedText() {
        val e = env()
        val m1 = e.store.addMessage(Message(role = Role.USER, text = "How was studio?", createdAt = 10, deliverAt = 10))
        e.store.addMessage(Message(role = Role.USER, text = "SECOND-MESSAGE", createdAt = 20, deliverAt = 20))
        val first = launch(e, now = start + 10)
        // The result is lost: unknown delivery keeps the barrier and the exact bytes for retry.
        assertIs<LinkSyncOutcome.Unknown>(
            LinkSender.recordResult(e.store, e.staging, gen, first.transfer, LinkV2.CODE_CANCELED, null, null, start + 20),
        )
        // The owner edits the OLDER message (the audit's probe P5 input).
        assertNotNull(e.store.editMessage(m1, "EDITED-OLDER-MESSAGE", start + 25))
        val retry = launch(e, now = start + 30)
        assertFalse(retry.retry, "P5: a changed source never reuses the old staged bytes")
        assertEquals(2L, retry.seq, "a fresh snapshot gets a higher sequence")
        assertNotEquals(first.transfer, retry.transfer)
        assertFalse(text(retry).contains("How was studio?"), "the edited-away text must not survive")
        assertTrue(text(retry).contains("EDITED-OLDER-MESSAGE"))
    }

    @Test fun p5bEqualLengthMiddleEditIsNotAnApproximateMatch() {
        val e = env()
        e.store.addMessage(Message(role = Role.USER, text = "AAAA-first-message", createdAt = 10, deliverAt = 10))
        val m2 = e.store.addMessage(Message(role = Role.USER, text = "BBBB-middle-message", createdAt = 20, deliverAt = 20))
        e.store.addMessage(Message(role = Role.USER, text = "CCCC-last-message", createdAt = 30, deliverAt = 30))
        val first = launch(e, now = start + 10)
        LinkSender.recordResult(e.store, e.staging, gen, first.transfer, LinkV2.CODE_CANCELED, null, null, start + 20)
        // Same byte length, different content: never approximate equality.
        assertNotNull(e.store.editMessage(m2, "XXXX-middle-messagf", start + 25))
        val retry = launch(e, now = start + 30)
        assertFalse(retry.retry, "an equal-length edit still changes the digest")
        assertEquals(2L, retry.seq)
        assertTrue(text(retry).contains("XXXX-middle-messagf"))
        assertFalse(text(retry).contains("BBBB-middle-message"))
    }

    @Test fun anUnchangedSourceStillAllowsAnExactRetryWithinRetention() {
        val e = env()
        e.store.addMessage(Message(role = Role.USER, text = "How was studio?", createdAt = 10, deliverAt = 10))
        val first = launch(e, now = start + 10)
        LinkSender.recordResult(e.store, e.staging, gen, first.transfer, LinkV2.CODE_CANCELED, null, null, start + 20)
        val retry = launch(e, now = start + 30)
        assertTrue(retry.retry, "no edits means the manual retry reuses the exact bytes")
        assertTrue(first.bytes.contentEquals(retry.bytes))
        assertEquals(first.transfer, retry.transfer)
    }

    // ---- P6: a TOO_LARGE build must not refresh the acknowledged tokens ----

    @Test fun p6ATooLargeBuildKeepsTheAcknowledgedTokensUsable() {
        val e = env()
        val first = launch(e, now = start + 10)
        accept(e, first, now = start + 20)
        val person = LinkState.person(e.store)!!
        val grant = LinkState.activeGrant(e.store, gen)!!
        val tokenBefore = LinkState.editState(e.store).fields.getValue("voiceNotes").token
        assertTrue(LinkCapabilities.tokenMatches(e.store, card(), person, grant, "voiceNotes", tokenBefore))
        val blocked = assertIs<LinkSyncPlan.Blocked>(plan(e, now = start + 30, maxBytes = 500))
        assertEquals(LinkV2.Status.TOO_LARGE, blocked.status)
        val tokenAfter = LinkState.editState(e.store).fields.getValue("voiceNotes").token
        assertEquals(tokenBefore, tokenAfter, "P6: a profile refusal never refreshes the acknowledged tokens")
        assertTrue(
            LinkCapabilities.tokenMatches(e.store, card(), person, grant, "voiceNotes", tokenBefore),
            "the previous linked copy and its approvals stay usable after TOO_LARGE",
        )
    }

    // ---- membership: visibility changes, deletion and page boundaries ----

    @Test fun visibilityChangeAndDeletionChangeMembership() {
        val e = env()
        e.store.addMessage(Message(role = Role.USER, text = "VISIBLE-NOW", createdAt = 10, deliverAt = 10))
        val later = e.store.addMessage(Message(role = Role.USER, text = "NOT-YET-VISIBLE", createdAt = 10, deliverAt = start + 10_000))
        val first = launch(e, now = start + 10)
        LinkSender.recordResult(e.store, e.staging, gen, first.transfer, LinkV2.CODE_CANCELED, null, null, start + 20)
        // Time-dependent membership: the row becomes visible at the later cutoff.
        val afterVisible = launch(e, now = start + 10_001)
        assertFalse(afterVisible.retry, "a newly visible row changes the membership the retry would describe")
        assertTrue(text(afterVisible).contains("NOT-YET-VISIBLE"))
        LinkSender.recordResult(e.store, e.staging, gen, afterVisible.transfer, LinkV2.CODE_CANCELED, null, null, start + 10_002)
        // Deletion also changes membership.
        assertNotNull(e.store.deleteMessage(later, start + 10_003))
        val afterDelete = launch(e, now = start + 10_004)
        assertFalse(afterDelete.retry)
        assertFalse(text(afterDelete).contains("NOT-YET-VISIBLE"), "a deleted row never survives into new bytes")
    }

    @Test fun anEditOnTheOldestPageChangesTheDigest() {
        val e = env()
        val ids = (1..250).map { e.store.addMessage(Message(role = Role.USER, text = "msg-$it", createdAt = it.toLong(), deliverAt = it.toLong())) }
        val first = launch(e, now = start + 10)
        LinkSender.recordResult(e.store, e.staging, gen, first.transfer, LinkV2.CODE_CANCELED, null, null, start + 20)
        // Edit the OLDEST message (the last page of the paged read).
        assertNotNull(e.store.editMessage(ids.first(), "EDITED-OLDEST", start + 25))
        val retry = launch(e, now = start + 30)
        assertFalse(retry.retry, "a page-boundary edit still changes the digest")
        assertEquals(2L, retry.seq)
    }

    // ---- churn: bounded busy state, never approximate equality ----

    @Test fun concurrentEditAfterTheFinalPageYieldsBusyNotStaleBytes() {
        val backing = InMemoryStore()
        val churn = ChurnStore(backing)
        val e = env(store = churn)
        (1..250).forEach { backing.addMessage(Message(role = Role.USER, text = "msg-$it", createdAt = it.toLong(), deliverAt = it.toLong())) }
        // A write lands after the final page read of every build attempt.
        churn.writeEveryCall = true
        val plan = plan(e, now = start + 10)
        val blocked = assertIs<LinkSyncPlan.Blocked>(plan)
        assertEquals(LinkV2.Status.BUSY, blocked.status, "bounded churn yields a recoverable busy state")
        assertEquals(LinkSender.RETRY_BUSY, blocked.message)
        assertNull(LinkState.attempt(backing), "stale bytes are never committed as a fresh attempt")
    }

    @Test fun aOneOffConcurrentEditRetriesIntoOneConsistentSnapshot() {
        val backing = InMemoryStore()
        val churn = ChurnStore(backing)
        val e = env(store = churn)
        (1..250).forEach { backing.addMessage(Message(role = Role.USER, text = "msg-$it", createdAt = it.toLong(), deliverAt = it.toLong())) }
        // One write after the first build's final page: that attempt is discarded and rebuilt consistently.
        churn.writeOnCall = 3
        val l = launch(e, now = start + 10)
        assertEquals(1L, l.seq)
        assertTrue(text(l).contains("churn-"), "the rebuilt snapshot sees the concurrent write")
    }

    // ---- prelaunch failure and restart ----

    @Test fun aFailedDiskWriteIsAPrelaunchFailureWithNoUncertainty() {
        val blocker = Files.createTempDirectory("stage-blocked-").toFile().resolve("blocker")
        blocker.writeText("x")
        val e = Env(store = InMemoryStore(), staging = LinkStaging(blocker.resolve("sub")))
        e.store.put(CompanionEngine.KEY_CHARACTER, lenientJson.encodeToString(CharacterCard.serializer(), card()))
        assertTrue(LinkSender.setAllowed(e.store, e.staging, gen, true, start))
        e.store.addMessage(Message(role = Role.USER, text = "How was studio?", createdAt = 10, deliverAt = 10))
        val blocked = assertIs<LinkSyncPlan.Blocked>(plan(e, now = start + 10))
        assertEquals(LinkV2.Status.STORAGE, blocked.status)
        assertNull(LinkState.attempt(e.store), "nothing was launched, so nothing is unconfirmed")
        assertFalse(LinkSender.unresolved(e.store), "a proven prelaunch failure creates no uncertainty")
    }

    @Test fun lostResultInterveningEditAndRestartKeepTheBarrierAndForceFreshBytes() {
        val e = env()
        e.store.addMessage(Message(role = Role.USER, text = "How was studio?", createdAt = 10, deliverAt = 10))
        val first = launch(e, now = start + 10)
        LinkSender.recordResult(e.store, e.staging, gen, first.transfer, LinkV2.CODE_CANCELED, null, null, start + 20)
        // Restart: the unknown-delivery marker survives and the exact bytes stay usable within retention.
        LinkSender.cleanupOnStartup(e.store, e.staging, start + 20)
        assertTrue(LinkSender.unresolved(e.store), "process death keeps the unresolved barrier")
        val exact = launch(e, now = start + 30)
        assertTrue(exact.retry, "an unchanged source retries exactly after restart")
        LinkSender.recordResult(e.store, e.staging, gen, exact.transfer, LinkV2.CODE_CANCELED, null, null, start + 40)
        // An intervening local edit before the next tap forces fresh bytes.
        e.store.addMemory(Memory(text = "Sam is learning pottery", kind = Memory.KIND_FACT, importance = 5, createdAt = start + 45))
        val fresh = launch(e, now = start + 50)
        assertFalse(fresh.retry)
        assertEquals(2L, fresh.seq)
        // Expired material is removed but the distinction from a known rejection survives cleanup.
        LinkSender.cleanupOnStartup(e.store, e.staging, start + 50 + LinkV2.ATTEMPT_TTL_MS + 1)
        assertFalse(e.staging.exists(fresh.transfer))
        assertTrue(LinkSender.unresolved(e.store), "expired material is not a known rejection")
    }

    // ---- the digest itself ----

    @Test fun theDigestIsDeterministicAndExcludesClockTransferAndFreshTokens() {
        val e = env()
        e.store.addMessage(Message(role = Role.USER, text = "How was studio?", createdAt = 10, deliverAt = 10))
        val grant = LinkState.activeGrant(e.store, gen)!!
        val card = card()
        val sig1 = LinkSnapshot.sourceSignature(e.store, card, start + 10)
        assertTrue(sig1.isNotEmpty())
        // Deterministic across repeated reads.
        assertEquals(sig1, LinkSnapshot.sourceSignature(e.store, card, start + 10))
        // The incidental clock value is excluded (membership at the cutoff is not).
        assertEquals(sig1, LinkSnapshot.sourceSignature(e.store, card, start + 5_000))
        // The transfer ID and freshly minted tokens are excluded: the digest is over the source only.
        val b1 = assertIs<LinkSnapshot.BuildResult.Ok>(
            LinkSnapshot.build(e.store, { card }, emptyMap(), WeekContent.EMPTY, emptyList(), "p1", grant, "t-aaa", 1, start + 10),
        ).built
        // A matching accepted result promotes the candidate exactly as recordResult would.
        LinkState.promoteEditState(e.store, b1.candidateEdit)
        val b2 = assertIs<LinkSnapshot.BuildResult.Ok>(
            LinkSnapshot.build(e.store, { card }, emptyMap(), WeekContent.EMPTY, emptyList(), "p1", grant, "t-bbb", 2, start + 10),
        ).built
        assertEquals(b1.sourceSignature, b2.sourceSignature, "different transfer, sequence and tokens, same source")
        assertNotEquals(
            b1.candidateEdit.fields.getValue("voiceNotes").token, b2.candidateEdit.fields.getValue("voiceNotes").token,
            "issued tokens rotate for each new acknowledged snapshot",
        )
        // Issued IDs are never reused for a later attempt, even while the earlier one is unacknowledged.
        val firstLaunch = launch(e, now = start + 10)
        val firstTokens = LinkState.attempt(e.store)!!.candidate!!.fields
        // A source change forces a fresh snapshot (an exact retry would legitimately keep its tokens).
        e.store.addMessage(Message(role = Role.USER, text = "one more thing", createdAt = 12, deliverAt = 12))
        val secondLaunch = launch(e, now = start + 20)
        val secondTokens = LinkState.attempt(e.store)!!.candidate!!.fields
        assertNotEquals(
            firstTokens.getValue("voiceNotes").token, secondTokens.getValue("voiceNotes").token,
            "an unacknowledged attempt's issued tokens are not minted again",
        )
        assertNull(LinkState.receipt(e.store, grant.id, firstLaunch.transfer))
        assertNull(LinkState.receipt(e.store, grant.id, secondLaunch.transfer))
        // A real source change moves the digest.
        e.store.addMemory(Memory(text = "Sam is learning pottery", kind = Memory.KIND_FACT, importance = 5, createdAt = 30))
        assertNotEquals(sig1, LinkSnapshot.sourceSignature(e.store, card, start + 10))
    }
}