package com.companionapp.core

import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Round 4, A7: forward snapshot, capacity, grant lifetime, edit tokens and result handling. */
class LinkForwardTest {
    private val gen = 7L
    private val start = 1_800_000_000_000L

    private class Env(
        val store: InMemoryStore = InMemoryStore(),
        val staging: LinkStaging = LinkStaging(Files.createTempDirectory("link-forward-").toFile()),
        val tags: List<Tag> = emptyList(),
    )

    private fun card() = CharacterCard(
        name = "Mira", age = "21", pronouns = "she/her", userName = "Sam", city = "Pune",
        relationship = "close friend", relationshipKind = "close friend", stage = "middle",
        personality = "Warm and teasing", values = "Kindness", interests = "Ceramics",
        voice = VoiceProfile(notes = "short texts", petPhrases = "ok ok"),
    )

    private fun env(card: CharacterCard = card(), tags: List<Tag> = emptyList()): Env {
        val e = Env(tags = tags)
        e.store.put(CompanionEngine.KEY_CHARACTER, lenientJson.encodeToString(CharacterCard.serializer(), card))
        assertTrue(LinkSender.setAllowed(e.store, e.staging, gen, true, start))
        return e
    }

    private fun plan(e: Env, now: Long = start + 10, maxBytes: Int = LinkV2.MAX_FORWARD_BYTES, options: Map<String, OptionFile> = emptyMap(), week: WeekContent = WeekContent.EMPTY): LinkSyncPlan =
        LinkSender.planSync(e.store, e.staging, gen, LinkPeerState.READY, now, options, week, e.tags, maxBytes)

    private fun launch(e: Env, now: Long = start + 10, maxBytes: Int = LinkV2.MAX_FORWARD_BYTES): LinkSyncPlan.Launch =
        assertIs<LinkSyncPlan.Launch>(plan(e, now, maxBytes))

    private fun json(l: LinkSyncPlan.Launch) = lenientJson.parseToJsonElement(String(l.bytes, Charsets.UTF_8)).jsonObject

    private fun accept(e: Env, l: LinkSyncPlan.Launch, status: String = "APPLIED", omitted: Int? = null, now: Long = start + 20): LinkSyncOutcome =
        LinkSender.recordResult(e.store, e.staging, gen, l.transfer, LinkV2.CODE_OK, status, omitted, now)

    private fun refuse(e: Env, l: LinkSyncPlan.Launch, status: String, now: Long = start + 20): LinkSyncOutcome =
        LinkSender.recordResult(e.store, e.staging, gen, l.transfer, LinkV2.CODE_CANCELED, status, null, now)

    private fun cardState(store: InMemoryStore, c: CharacterCard) =
        store.put(CompanionEngine.KEY_CHARACTER, lenientJson.encodeToString(CharacterCard.serializer(), c))

    @Test fun f01EmptyStateAppliedAndBaseAcknowledgedOnlyAfterResult() {
        val e = env()
        val l = launch(e)
        assertEquals(1L, l.seq)
        assertEquals(LinkV2.URI_PREFIX + l.transfer, l.uri)
        assertTrue(LinkV2.wireId(l.transfer) && LinkV2.wireId(l.person) && LinkV2.wireId(l.grant))
        assertNull(LinkState.acknowledgedBase(e.store, l.person, l.grant), "base is not acknowledged before a result")
        val ok = assertIs<LinkSyncOutcome.Accepted>(accept(e, l))
        assertEquals(LinkV2.Status.APPLIED, ok.status)
        assertEquals("Updated just now", ok.message)
        assertEquals(1L, LinkState.acknowledgedBase(e.store, l.person, l.grant))
        assertFalse(e.staging.exists(l.transfer), "staging bytes are removed after the result")
        val ui = LinkSender.uiState(e.store, gen, LinkPeerState.READY, start + 30)
        assertEquals("Updated just now", ui.lastMessage)
        assertEquals(start + 20, ui.lastFullSuccessAt)
        val doc = json(l)
        assertEquals(2, doc["v"]!!.jsonPrimitive.intOrNull)
        assertEquals("Mira", doc["name"]!!.jsonPrimitive.content)
        assertEquals(
            setOf("v", "person", "grant", "transfer", "seq", "at", "name", "fields", "facts", "edit", "memories", "messages", "moreMemories", "moreMessages"),
            doc.keys,
        )
        assertEquals(true, doc["edit"]!!.jsonObject.containsKey("interests"))
    }

    @Test fun f02ExactRetryReusesSameBytesTransferAndFreshAccess() {
        val e = env()
        val first = launch(e)
        // Lost result: absent STATUS with RESULT_CANCELED is unknown delivery, never "nothing happened".
        val unknown = LinkSender.recordResult(e.store, e.staging, gen, first.transfer, LinkV2.CODE_CANCELED, null, null, start + 20)
        assertIs<LinkSyncOutcome.Unknown>(unknown)
        assertEquals("Delivery not confirmed. Sync again to check.", LinkSender.uiState(e.store, gen, LinkPeerState.READY, start + 30).lastMessage)
        assertTrue(LinkSender.unresolved(e.store))
        assertNull(LinkState.acknowledgedBase(e.store, first.person, first.grant))

        val retry = launch(e, now = start + 40)
        assertTrue(retry.retry)
        assertEquals(first.transfer, retry.transfer)
        assertEquals(first.seq, retry.seq)
        assertTrue(first.bytes.contentEquals(retry.bytes), "exact retry keeps identical bytes")
        assertEquals(LinkV2.URI_PREFIX + first.transfer, retry.uri)

        val unchanged = assertIs<LinkSyncOutcome.Accepted>(accept(e, retry, status = "UNCHANGED", now = start + 50))
        assertEquals(LinkV2.Status.UNCHANGED, unchanged.status)
        assertEquals("Already up to date", unchanged.message)
        assertEquals(1L, LinkState.acknowledgedBase(e.store, retry.person, retry.grant))
        assertFalse(LinkSender.unresolved(e.store))
        assertFalse(e.staging.exists(retry.transfer))
    }

    @Test fun f03InvalidRefusalKeepsLastSuccessAndClearsAttempt() {
        val e = env()
        val first = launch(e)
        accept(e, first, now = start + 20)
        val second = launch(e, now = start + 30)
        assertEquals(2L, second.seq)
        val refused = assertIs<LinkSyncOutcome.Refused>(refuse(e, second, "INVALID", now = start + 40))
        assertEquals(LinkV2.Status.INVALID, refused.status)
        assertEquals("The copy couldn't be read. Try syncing again.", refused.message)
        assertEquals(1L, LinkState.acknowledgedBase(e.store, second.person, second.grant), "a refusal never advances the base")
        assertEquals(start + 20, LinkState.result(e.store).lastFullSuccessAt, "last full success stays")
        assertFalse(e.staging.exists(second.transfer))
        val ui = LinkSender.uiState(e.store, gen, LinkPeerState.READY, start + 50)
        assertEquals("The copy couldn't be read. Try syncing again.", ui.lastMessage)
        // A malformed pair is unknown delivery, not a recognized refusal.
        val third = launch(e, now = start + 60)
        val unknown = LinkSender.recordResult(e.store, e.staging, gen, third.transfer, LinkV2.CODE_OK, "STALE", null, start + 70)
        assertIs<LinkSyncOutcome.Unknown>(unknown)
        assertEquals("Delivery not confirmed. Sync again to check.", LinkSender.uiState(e.store, gen, LinkPeerState.READY, start + 80).lastMessage)
    }

    @Test fun f04StaleKeepsBaseAndShowsResolveMessage() {
        val e = env()
        val first = launch(e)
        accept(e, first, now = start + 20)
        val second = launch(e, now = start + 30)
        val refused = assertIs<LinkSyncOutcome.Refused>(refuse(e, second, "STALE", now = start + 40))
        assertEquals("Open Companion 2 to unlock or resolve the person, then sync again.", refused.message)
        assertEquals(1L, LinkState.acknowledgedBase(e.store, second.person, second.grant))
        assertFalse(LinkSender.unresolved(e.store))
    }

    @Test fun f05UnchangedAdvancesBaseAndRotatesEveryToken() {
        val e = env()
        val first = launch(e)
        accept(e, first, now = start + 20)
        val tokens1 = json(first)["edit"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }
        assertTrue(tokens1.isNotEmpty())
        val second = launch(e, now = start + 30)
        assertEquals(2L, second.seq)
        assertNotEquals(first.transfer, second.transfer)
        val tokens2 = json(second)["edit"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }
        assertEquals(tokens1.keys, tokens2.keys)
        for (k in tokens1.keys) assertNotEquals(tokens1[k], tokens2[k], "token for $k rotates on a new sequence")
        val grant = LinkState.activeGrant(e.store, gen)!!
        val person = LinkState.person(e.store)!!
        // A2: the new snapshot's tokens are tentative until its result is accepted; until then the
        // acknowledged s1 tokens remain the ones a return may legitimately use (L03: an unsent s8 build
        // must not kill the s7 approvals).
        assertTrue(LinkCapabilities.tokenMatches(e.store, card(), person, grant, "interests", tokens1.getValue("interests")))
        assertFalse(LinkCapabilities.tokenMatches(e.store, card(), person, grant, "interests", tokens2.getValue("interests")))
        val ok = assertIs<LinkSyncOutcome.Accepted>(accept(e, second, status = "UNCHANGED", now = start + 40))
        assertEquals("Already up to date", ok.message)
        assertEquals(2L, LinkState.acknowledgedBase(e.store, person, grant.id))
        // Acknowledging s2 promotes its tokens and invalidates the s1 approvals.
        assertFalse(LinkCapabilities.tokenMatches(e.store, card(), person, grant, "interests", tokens1.getValue("interests")))
        assertTrue(LinkCapabilities.tokenMatches(e.store, card(), person, grant, "interests", tokens2.getValue("interests")))
    }

    @Test fun f06NewGrantRevokesOldAndKeepsMonotonicSequence() {
        val e = env()
        val first = launch(e)
        accept(e, first, now = start + 20)
        val oldGrant = LinkState.activeGrant(e.store, gen)!!
        val person = LinkState.person(e.store)!!
        assertFalse(LinkSender.setAllowed(e.store, e.staging, gen, false, start + 30))
        assertFalse(LinkState.allowed(e.store, gen))
        val offPlan = assertIs<LinkSyncPlan.Blocked>(plan(e, now = start + 40))
        assertEquals(LinkSender.NOT_ALLOWED, offPlan.message)
        assertEquals(LinkSender.OFF_LINE, LinkSender.uiState(e.store, gen, LinkPeerState.READY, start + 40).offLine)
        assertTrue(LinkSender.setAllowed(e.store, e.staging, gen, true, start + 50))
        val newGrant = LinkState.activeGrant(e.store, gen)!!
        assertNotEquals(oldGrant.id, newGrant.id)
        assertEquals(person, newGrant.person, "the person identity survives a new grant")
        val second = launch(e, now = start + 60)
        assertEquals(2L, second.seq, "the sequence persists across grants")
        assertEquals(newGrant.id, second.grant)
    }

    @Test fun f07WrongPersonAndIdentityRules() {
        val e = env()
        val l = launch(e)
        val refused = assertIs<LinkSyncOutcome.Refused>(refuse(e, l, "WRONG_PERSON", now = start + 20))
        assertEquals(LinkSender.RESOLVE, refused.message)
        assertNull(LinkState.acknowledgedBase(e.store, l.person, l.grant))
        // Rename keeps the person UUID; a new person gets a new UUID; reset clears identity.
        val person = LinkState.person(e.store)!!
        cardState(e.store, card().copy(name = "Samira"))
        assertEquals(person, LinkState.person(e.store))
        assertEquals(person, launch(e, now = start + 30).person)
        LinkState.resetIdentity(e.store)
        assertNull(LinkState.person(e.store))
        assertNull(LinkState.activeGrant(e.store, gen))
        val fresh = LinkState.ensurePerson(e.store)
        assertNotEquals(person, fresh)
    }

    @Test fun f08UnknownDeliveryKeepsMarkerUntilExactRetryOrNewSnapshot() {
        val e = env()
        val first = launch(e, now = start + 10)
        // Result never arrived (process killed): startup turns it into the small unknown marker.
        LinkSender.cleanupOnStartup(e.store, e.staging, start + 20)
        assertTrue(LinkSender.unresolved(e.store))
        assertNull(LinkState.acknowledgedBase(e.store, first.person, first.grant))
        assertEquals("Delivery not confirmed. Sync again to check.", LinkSender.uiState(e.store, gen, LinkPeerState.READY, start + 30).lastMessage)
        // Within five minutes and unchanged source, the manual Sync retries the exact bytes.
        val exact = launch(e, now = start + 40)
        assertTrue(exact.retry)
        assertTrue(first.bytes.contentEquals(exact.bytes))
        // Source changed before a retry: a new snapshot with a larger sequence and new transfer ID.
        e.store.addMemory(Memory(text = "Sam is learning pottery", kind = Memory.KIND_FACT, importance = 5, createdAt = start + 45))
        val fresh = launch(e, now = start + 50)
        assertFalse(fresh.retry)
        assertEquals(2L, fresh.seq)
        assertNotEquals(exact.transfer, fresh.transfer)
        // After expiry, staging material is removed and the next Sync builds a new revision.
        LinkSender.cleanupOnStartup(e.store, e.staging, start + 50 + LinkV2.ATTEMPT_TTL_MS + 1)
        assertFalse(e.staging.exists(fresh.transfer))
        assertTrue(LinkSender.unresolved(e.store))
        val third = launch(e, now = start + 50 + LinkV2.ATTEMPT_TTL_MS + 2)
        assertEquals(3L, third.seq)
        assertFalse(third.retry)
        val ok = assertIs<LinkSyncOutcome.Accepted>(accept(e, third, status = "UNCHANGED", now = start + 50 + LinkV2.ATTEMPT_TTL_MS + 3))
        assertEquals("Already up to date", ok.message)
        assertEquals(3L, LinkState.acknowledgedBase(e.store, third.person, third.grant))
        assertFalse(LinkSender.unresolved(e.store))
        assertFalse(e.staging.exists(third.transfer))
    }

    @Test fun f09RevocationClosesAccessAndIgnoresLateResults() {
        val e = env()
        val l = launch(e, now = start + 10)
        assertFalse(LinkSender.setAllowed(e.store, e.staging, gen, false, start + 20))
        assertFalse(e.staging.exists(l.transfer), "revocation removes temporary material")
        assertFalse(LinkState.allowed(e.store, gen))
        val late = LinkSender.recordResult(e.store, e.staging, gen, l.transfer, LinkV2.CODE_OK, "APPLIED", null, start + 30)
        assertIs<LinkSyncOutcome.Ignored>(late)
        assertNull(LinkState.acknowledgedBase(e.store, l.person, l.grant), "a late result for a revoked grant never activates it")
        val ui = LinkSender.uiState(e.store, gen, LinkPeerState.READY, start + 40)
        assertFalse(ui.allowed)
        assertFalse(ui.canSync)
        assertEquals(LinkSender.OFF_LINE, ui.offLine)
    }

    @Test fun f10DeletedMemoryAndMalformedRowsAreExcludedButOnlyDamageCountsAsOmitted() {
        val e = env()
        val now = start + 100
        val deletedMemory = e.store.addMemory(Memory(text = "DELETED-MEMORY", kind = Memory.KIND_FACT, importance = 9, createdAt = 10))
        e.store.deleteMemories(listOf(deletedMemory))
        e.store.addMemory(Memory(text = " ", kind = Memory.KIND_FACT, importance = 8, createdAt = 20)) // malformed: blank
        val kept = e.store.addMemory(Memory(text = "Sam is learning pottery", kind = Memory.KIND_FACT, importance = 5, createdAt = 30))
        val deletedMsg = e.store.addMessage(Message(role = Role.USER, text = "DELETED-ROW", createdAt = 10, deliverAt = 10))
        e.store.deleteMessage(deletedMsg, 11)
        e.store.addMessage(Message(role = Role.USER, text = "UNSENT-FUTURE", createdAt = 10, deliverAt = now + 1000))
        e.store.addMessage(Message(role = Role.USER, text = "NOTICE-ROW", createdAt = 20, deliverAt = 20, kind = Message.KIND_NOTICE))
        e.store.addMessage(Message(role = Role.USER, text = "REACTION-ROW", createdAt = 21, deliverAt = 21, kind = Message.KIND_REACTION))
        e.store.addMessage(Message(role = Role.SYSTEM, text = "SYSTEM-ROW", createdAt = 22, deliverAt = 22))
        e.store.addMessage(Message(role = Role.USER, text = "IMAGE-ROW", createdAt = 23, deliverAt = 23, kind = Message.KIND_IMAGE))
        e.store.addMessage(Message(role = Role.USER, text = " ", createdAt = 24, deliverAt = 24)) // malformed: blank
        e.store.addMessage(Message(role = Role.USER, text = "How was studio?", createdAt = 25, deliverAt = 25))
        e.store.addMessage(Message(role = Role.COMPANION, text = "It went well", createdAt = 26, deliverAt = 26))
        e.store.addMessage(Message(role = Role.COMPANION, text = "FUTURE-COMPANION", createdAt = 27, deliverAt = now + 5000, kind = Message.KIND_OPENING))

        val l = launch(e, now = now)
        val text = String(l.bytes, Charsets.UTF_8)
        assertFalse(text.contains("DELETED-MEMORY") || text.contains("DELETED-ROW"))
        assertFalse(text.contains("UNSENT-FUTURE") || text.contains("FUTURE-COMPANION") || text.contains("NOTICE-ROW"))
        assertFalse(text.contains("REACTION-ROW") || text.contains("SYSTEM-ROW") || text.contains("IMAGE-ROW"))
        assertTrue(text.contains("Sam is learning pottery"))
        assertTrue(text.contains("How was studio?") && text.contains("It went well"))
        val doc = json(l)
        assertEquals(1, doc["moreMemories"]!!.jsonPrimitive.intOrNull)
        assertEquals(1, doc["moreMessages"]!!.jsonPrimitive.intOrNull)
        val mems = doc["memories"]!!.jsonArray
        assertEquals(1, mems.size)
        assertEquals("m$kept", mems[0].jsonObject["id"]!!.jsonPrimitive.content)
        assertEquals(listOf("How was studio?", "It went well"), doc["messages"]!!.jsonArray.map { it.jsonObject["text"]!!.jsonPrimitive.content })
        assertEquals(listOf("user", "companion"), doc["messages"]!!.jsonArray.map { it.jsonObject["role"]!!.jsonPrimitive.content })
    }

    @Test fun partialResultAcknowledgesTheBaseKeepsTheSkippedCountAndLastFullSuccess() {
        val e = env()
        val first = launch(e, now = start + 10)
        assertIs<LinkSyncOutcome.Accepted>(accept(e, first, now = start + 20))
        val fullSuccess = LinkState.result(e.store).lastFullSuccessAt
        assertEquals(start + 20, fullSuccess)
        val second = launch(e, now = start + 30)
        val partial = assertIs<LinkSyncOutcome.Accepted>(accept(e, second, status = "PARTIAL", omitted = 3, now = start + 40))
        assertEquals(LinkV2.Status.PARTIAL, partial.status)
        assertEquals("Updated, 3 items skipped.", partial.message)
        assertEquals(2L, LinkState.acknowledgedBase(e.store, second.person, second.grant))
        assertEquals(fullSuccess, LinkState.result(e.store).lastFullSuccessAt, "a partial result does not advance last full success")
        assertEquals(3, LinkState.result(e.store).partialOmitted)
        var ui = LinkSender.uiState(e.store, gen, LinkPeerState.READY, start + 50)
        assertEquals("Updated, 3 items skipped.", ui.lastMessage)
        assertEquals(3, ui.partialOmitted)
        assertEquals("Updated, 3 items skipped.", ui.partialMessage)
        // A later full success resolves and clears the partial notice.
        val third = launch(e, now = start + 60)
        val ok = assertIs<LinkSyncOutcome.Accepted>(accept(e, third, status = "UNCHANGED", now = start + 70))
        assertEquals("Already up to date", ok.message)
        assertNull(LinkState.result(e.store).partialOmitted)
        ui = LinkSender.uiState(e.store, gen, LinkPeerState.READY, start + 80)
        assertNull(ui.partialOmitted)
        assertNull(ui.partialMessage)
        assertEquals("Already up to date", ui.lastMessage)
        assertEquals(start + 70, ui.lastFullSuccessAt)
    }
}
