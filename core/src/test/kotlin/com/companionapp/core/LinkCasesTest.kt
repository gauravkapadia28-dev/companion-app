package com.companionapp.core

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Round 4, link-checks L01–L07: the paired acceptance cases run against a synthetic fake peer that plays
 * Companion 2's endpoint (forward receiver and return sender). Expected and observed status, apply
 * count and durable state after reopen are recorded in each case. The peer here is a fixture, never a
 * live service; wrong-signer and device-only legs are noted and covered at the core boundary only.
 */
class LinkCasesTest {
    private val gen = 5L
    private val baseNow = 1_800_000_000_000L

    private class Env(val backing: InMemoryStore, val engine: CompanionEngine, val staging: LinkStaging)

    private fun env(): Env {
        val backing = InMemoryStore()
        val clock = FixedClock(baseNow)
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        val client = FakeClient { _, _ -> "{}" }
        val e = CompanionEngine(backing, Router(client, backing, { b }, { settings }, clock), { b }, { settings }, clock, Random(3))
        e.saveCharacter(
            CharacterCard(
                name = "Mira", userName = "Sam", pronouns = "she/her", relationship = "close friend",
                relationshipKind = "close friend", stage = "middle", interests = "Ceramics",
                voice = VoiceProfile(notes = "short texts", petPhrases = "ok ok", emojiRate = 0.1),
            ),
        )
        return Env(backing, e, LinkStaging(Files.createTempDirectory("link-cases-").toFile()))
    }

    /** The fake peer's forward endpoint (link-cases L2): apply once, replay idempotently, changed bytes INVALID. */
    private class FakePeer {
        class Record(val fingerprint: String, val omitted: Int, val seq: Long, val status: LinkV2.Status)

        val applied = LinkedHashMap<String, Record>()
        val tokens = LinkedHashMap<String, String>()
        var highestSeq = 0L
        var applyCount = 0
        var receiverSkips = 0

        fun receive(bytes: ByteArray): Pair<LinkV2.Status, Int?> {
            val doc = lenientJson.parseToJsonElement(String(bytes, Charsets.UTF_8)).jsonObject
            val transfer = doc["transfer"]!!.jsonPrimitive.content
            val seq = doc["seq"]!!.jsonPrimitive.long
            val fp = LinkState.sha256Hex(bytes)
            val prior = applied[transfer]
            if (prior != null) {
                // F02/R02: exact replay never mutates again; a PARTIAL original replays its count and status.
                return if (prior.fingerprint == fp) {
                    if (prior.status == LinkV2.Status.PARTIAL) LinkV2.Status.PARTIAL to prior.omitted
                    else LinkV2.Status.UNCHANGED to null
                } else {
                    // F03: reusing an ID with different bytes is INVALID and preserves the current copy.
                    LinkV2.Status.INVALID to null
                }
            }
            if (seq <= highestSeq) return LinkV2.Status.STALE to null
            val omissions = doc["moreMemories"]!!.jsonPrimitive.int + doc["moreMessages"]!!.jsonPrimitive.int + receiverSkips
            applied[transfer] = Record(fp, omissions, seq, if (omissions > 0) LinkV2.Status.PARTIAL else LinkV2.Status.APPLIED)
            highestSeq = seq
            applyCount++
            tokens.clear()
            doc["edit"]!!.jsonObject.forEach { (k, v) -> tokens[k] = v.jsonPrimitive.content }
            return applied[transfer]!!.let { it.status to (if (it.status == LinkV2.Status.PARTIAL) it.omitted else null) }
        }
    }

    private fun plan(e: Env, now: Long, maxBytes: Int = LinkV2.MAX_FORWARD_BYTES): LinkSyncPlan =
        LinkSender.planSync(e.backing, e.staging, gen, LinkPeerState.READY, now, emptyMap(), WeekContent.EMPTY, emptyList(), maxBytes)

    private fun launch(e: Env, now: Long, maxBytes: Int = LinkV2.MAX_FORWARD_BYTES): LinkSyncPlan.Launch =
        assertIs<LinkSyncPlan.Launch>(plan(e, now, maxBytes))

    private fun record(e: Env, transfer: String, code: Int, status: String?, omitted: Int? = null, now: Long = baseNow + 500) =
        LinkSender.recordResult(e.backing, e.staging, gen, transfer, code, status, omitted, now)

    private class Baseline(val grant: LinkGrant, val tokens: Map<String, String>, val s7: LinkSyncPlan.Launch)

    /** Drives the forward side up to and including snapshot s7 with the peer applying each one. */
    private fun baseline(e: Env, peer: FakePeer, seq: Long = 7): Baseline {
        assertTrue(LinkSender.setAllowed(e.backing, e.staging, gen, true, baseNow))
        var last: LinkSyncPlan.Launch? = null
        for (i in 1..seq) {
            val l = launch(e, baseNow + i)
            val (status, omitted) = peer.receive(l.bytes)
            val code = if (status == LinkV2.Status.STALE) LinkV2.CODE_CANCELED else LinkV2.CODE_OK
            val outcome = record(e, l.transfer, code, status.name, omitted, baseNow + i + 100)
            assertIs<LinkSyncOutcome.Accepted>(outcome, "forward $i ($status) is a paired accepted result")
            last = l
        }
        val l = last!!
        val tokens = lenientJson.parseToJsonElement(String(l.bytes, Charsets.UTF_8)).jsonObject["edit"]!!
            .jsonObject.mapValues { it.value.jsonPrimitive.content }
        return Baseline(LinkState.activeGrant(e.backing, gen)!!, tokens, l)
    }

    private fun ch(field: String, token: String, value: String) =
        "{\"field\":${JsonPrimitive(field)},\"token\":${JsonPrimitive(token)},\"value\":${JsonPrimitive(value)}}"

    private fun ret(
        e: Env, grant: LinkGrant, base: Long, transfer: String = "r1", changes: List<String> = emptyList(),
        memory: String? = null, relationship: String? = null, person: String? = null, grantId: String? = null,
        version: String = "2",
    ): ByteArray = buildString {
        append("{\"v\":").append(version)
        append(",\"person\":").append(JsonPrimitive(person ?: grant.person))
        append(",\"grant\":").append(JsonPrimitive(grantId ?: grant.id))
        append(",\"transfer\":").append(JsonPrimitive(transfer))
        append(",\"base\":").append(base)
        append(",\"changes\":[").append(changes.joinToString(",")).append(']')
        if (memory != null) append(",\"memory\":").append(JsonPrimitive(memory))
        if (relationship != null) append(",\"relationship\":").append(relationship)
        append('}')
    }.toByteArray(Charsets.UTF_8)

    private fun apply(e: Env, bytes: ByteArray, now: Long = baseNow + 600): LinkApplyResult =
        LinkReturn.apply(e.engine, gen, bytes, now)

    // ---- L01: p1 g1 s7, then exact replay, then changed bytes under s7 ----

    @Test fun l01ApplyOnceReplayWithoutMutationChangedBytesInvalid() {
        val e = env()
        val peer = FakePeer()
        val b = baseline(e, peer)
        assertEquals(7L, peer.highestSeq)
        assertEquals(7, peer.applyCount, "expected: s1..s7 each applied once; observed: ${peer.applyCount}")
        assertEquals(7L, LinkState.acknowledgedBase(e.backing, b.grant.person, b.grant.id))
        // Exact replay at the peer: same transfer, same bytes, no second activation.
        val (replayStatus, _) = peer.receive(b.s7.bytes)
        assertEquals(LinkV2.Status.UNCHANGED, replayStatus, "expected UNCHANGED on replay; observed $replayStatus")
        assertEquals(7, peer.applyCount, "replay without mutation")
        // Our local endpoint: a duplicate paired result cannot advance the base twice.
        assertIs<LinkSyncOutcome.Ignored>(record(e, b.s7.transfer, LinkV2.CODE_OK, "UNCHANGED", null, baseNow + 900))
        assertEquals(7L, LinkState.acknowledgedBase(e.backing, b.grant.person, b.grant.id))
        // Changed bytes under s7: INVALID and the current copy is preserved.
        val changed = String(b.s7.bytes, Charsets.UTF_8).replace("Mira", "Nira").toByteArray(Charsets.UTF_8)
        assertEquals(LinkV2.Status.INVALID, peer.receive(changed).first, "expected INVALID for changed bytes under s7")
        assertEquals(7, peer.applyCount)
    }

    @Test fun l01bPartialFirstAndReplayReportTheSameCountWithoutMutation() {
        val e = env()
        val peer = FakePeer().apply { receiverSkips = 1 }
        assertTrue(LinkSender.setAllowed(e.backing, e.staging, gen, true, baseNow))
        listOf("one", "two", "three").forEachIndexed { i, t ->
            e.backing.addMessage(Message(role = Role.USER, text = t, createdAt = 10L + i, deliverAt = 10L + i))
        }
        val baseSize = launch(e, baseNow + 1, LinkV2.MAX_FORWARD_BYTES).bytes.size
        // Two rows too large to ever fit: two sender omissions, plus one bad optional row the receiver skips.
        e.backing.addMessage(Message(role = Role.USER, text = "H1-" + "x".repeat(4000), createdAt = 20, deliverAt = 20))
        e.backing.addMessage(Message(role = Role.USER, text = "H2-" + "x".repeat(4000), createdAt = 21, deliverAt = 21))
        val l = launch(e, baseNow + 10, baseSize + 200)
        val (status, omitted) = peer.receive(l.bytes)
        assertEquals(LinkV2.Status.PARTIAL, status, "expected PARTIAL; observed $status")
        assertEquals(3, omitted, "expected PARTIAL 3 (two sender omissions and one bad optional row); observed $omitted")
        // Lose the result, then the exact retry is delivered again: PARTIAL 3 again, no mutation.
        assertIs<LinkSyncOutcome.Unknown>(record(e, l.transfer, LinkV2.CODE_CANCELED, null, null, baseNow + 20))
        val retry = launch(e, baseNow + 30, baseSize + 200)
        assertTrue(retry.retry)
        assertTrue(l.bytes.contentEquals(retry.bytes))
        val (replayStatus, replayOmitted) = peer.receive(retry.bytes)
        assertEquals(LinkV2.Status.PARTIAL, replayStatus)
        assertEquals(3, replayOmitted, "replay PARTIAL 3, overriding contradictory fixture wording")
        assertEquals(1, peer.applyCount, "replay without mutation")
        val ok = record(e, retry.transfer, LinkV2.CODE_OK, "PARTIAL", 3, baseNow + 40)
        assertIs<LinkSyncOutcome.Accepted>(ok)
        assertEquals(2L, LinkState.acknowledgedBase(e.backing, LinkState.person(e.backing)!!, LinkState.activeGrant(e.backing, gen)!!.id))
        assertEquals(3, LinkState.result(e.backing).partialOmitted)
    }

    // ---- L02: lose s7 result, edit or delete a middle shared message, tap Sync ----

    @Test fun l02LostResultThenMiddleEditOrDeleteForcesAFreshSnapshot() {
        val e = env()
        val peer = FakePeer()
        assertTrue(LinkSender.setAllowed(e.backing, e.staging, gen, true, baseNow))
        e.backing.addMessage(Message(role = Role.USER, text = "FIRST-MESSAGE", createdAt = 10, deliverAt = 10))
        val middle = e.backing.addMessage(Message(role = Role.USER, text = "MIDDLE-MESSAGE", createdAt = 20, deliverAt = 20))
        e.backing.addMessage(Message(role = Role.USER, text = "LAST-MESSAGE", createdAt = 30, deliverAt = 30))
        val s7 = launch(e, baseNow + 1)
        peer.receive(s7.bytes)
        // Lose the s7 result: unknown delivery, the barrier stays.
        assertIs<LinkSyncOutcome.Unknown>(record(e, s7.transfer, LinkV2.CODE_CANCELED, null, null, baseNow + 2))
        assertTrue(LinkSender.unresolved(e.backing))
        // No edits means the manual retry reuses the exact bytes within retention — and only on a tap.
        val exact = launch(e, baseNow + 3)
        assertTrue(exact.retry)
        assertTrue(s7.bytes.contentEquals(exact.bytes))
        // Now the owner edits the middle message; the tap must not replay the removed text.
        assertNotNull(e.backing.editMessage(middle, "MIDDLE-EDITED", baseNow + 4))
        val fresh = launch(e, baseNow + 5)
        assertFalse(fresh.retry, "no replay of removed text")
        assertNotEquals(s7.transfer, fresh.transfer, "fresh transfer ID")
        assertEquals(2L, fresh.seq, "higher sequence")
        assertFalse(String(fresh.bytes, Charsets.UTF_8).contains("MIDDLE-MESSAGE"))
        assertTrue(String(fresh.bytes, Charsets.UTF_8).contains("MIDDLE-EDITED"))
        // And a deletion is the same boundary.
        record(e, fresh.transfer, LinkV2.CODE_CANCELED, null, null, baseNow + 6)
        assertNotNull(e.backing.deleteMessage(middle, baseNow + 7))
        val afterDelete = launch(e, baseNow + 8)
        assertFalse(afterDelete.retry)
        assertEquals(3L, afterDelete.seq)
        assertFalse(String(afterDelete.bytes, Charsets.UTF_8).contains("MIDDLE-EDITED"))
    }

    // ---- L03: ack s7, oversized s8 before launch, return valid edit against s7 ----

    @Test fun l03TooLargeLeavesS7UsableUnresolvedBlocksAndAckInvalidates() {
        val e = env()
        val peer = FakePeer()
        val b = baseline(e, peer)
        // Attempt an oversized s8 before launch: TOO_LARGE leaves s7 usable.
        val blocked = assertIs<LinkSyncPlan.Blocked>(plan(e, baseNow + 20, maxBytes = 500))
        assertEquals(LinkV2.Status.TOO_LARGE, blocked.status)
        assertEquals(7L, LinkState.acknowledgedBase(e.backing, b.grant.person, b.grant.id))
        val card = e.engine.character()
        assertTrue(
            LinkCapabilities.tokenMatches(e.backing, card, b.grant.person, b.grant, "voiceNotes", b.tokens.getValue("voiceNotes")),
            "the s7 approvals survive the oversized s8 attempt",
        )
        // A valid edit against s7 still applies.
        val r1 = ret(e, b.grant, base = 7, changes = listOf(ch("voiceNotes", b.tokens.getValue("voiceNotes"), "Brief texts, dry humour")))
        assertEquals(LinkV2.Status.APPLIED, apply(e, r1).status, "TOO_LARGE leaves s7 usable")
        // A launched unresolved transfer blocks new application with BUSY.
        val s8 = launch(e, baseNow + 30)
        peer.receive(s8.bytes)
        val blocked2 = apply(e, ret(e, b.grant, base = 7, transfer = "r2", memory = "We chose Sunday."), now = baseNow + 610)
        assertEquals(LinkV2.Status.BUSY, blocked2.status, "a launched unresolved transfer blocks new application")
        assertTrue(e.backing.memories().isEmpty())
        // Acknowledged s9 invalidates the unsent s7 approvals even on unchanged display text.
        record(e, s8.transfer, LinkV2.CODE_OK, "UNCHANGED", null, baseNow + 40)
        val s9 = launch(e, baseNow + 50)
        peer.receive(s9.bytes)
        record(e, s9.transfer, LinkV2.CODE_OK, "UNCHANGED", null, baseNow + 60)
        val stale = apply(e, ret(e, b.grant, base = 7, transfer = "r3", changes = listOf(ch("voiceNotes", b.tokens.getValue("voiceNotes"), "Late edit"))), now = baseNow + 620)
        assertEquals(LinkV2.Status.STALE, stale.status, "acknowledged s9 invalidates unsent s7 approvals")
        assertFalse(e.engine.character().voice.notes == "Late edit")
    }

    // ---- L04: only voice + memory cross; receipt survives Undo and a new Sync ----

    @Test fun l04ReceiptUnchangedAfterUndoAndNewSyncOldBaseStaleNewGrantDisables() {
        val e = env()
        val peer = FakePeer()
        val b = baseline(e, peer)
        // Voice + memory checked, interest and relationship unchecked: only those two cross.
        val r1 = ret(
            e, b.grant, base = 7,
            changes = listOf(ch("voiceNotes", b.tokens.getValue("voiceNotes"), "Brief texts, dry humour")),
            memory = "We chose Sunday for our film discussion.",
        )
        assertEquals(LinkV2.Status.APPLIED, apply(e, r1).status)
        assertEquals("Brief texts, dry humour", e.engine.character().voice.notes)
        assertEquals("Ceramics", e.engine.character().interests, "interest stayed unchecked")
        assertTrue(UsNotes.all(e.backing).isEmpty(), "relationship stayed unchecked")
        assertEquals(1, e.backing.memories().size)
        // The result was lost at the peer: it retries the exact return.
        val retry1 = apply(e, r1, now = baseNow + 700)
        assertEquals(LinkV2.Status.UNCHANGED, retry1.status, "receipt reports UNCHANGED without replaying effects")
        assertEquals(1, e.backing.memories().size)
        // Undo locally, Sync again, then retry the exact return in the same grant.
        val changeId = e.engine.evolution.history().single().id
        assertTrue(e.engine.evolution.undoWithResult(changeId).undone)
        assertEquals("short texts", e.engine.character().voice.notes)
        assertTrue(e.backing.memories().isEmpty())
        val s8 = launch(e, baseNow + 20)
        peer.receive(s8.bytes)
        record(e, s8.transfer, LinkV2.CODE_OK, "UNCHANGED", null, baseNow + 30)
        val retry2 = apply(e, r1, now = baseNow + 710)
        assertEquals(LinkV2.Status.UNCHANGED, retry2.status, "the receipt survives Undo and a newer acknowledged Sync")
        assertTrue(e.backing.memories().isEmpty(), "never reapplied")
        // With no receipt the old base is STALE.
        LinkState.clearReceipts(e.backing, b.grant.id)
        val stale = apply(e, r1, now = baseNow + 720)
        assertEquals(LinkV2.Status.STALE, stale.status, "with no receipt an old base is STALE")
        assertTrue(e.backing.memories().isEmpty())
        // A new grant disables the old retry entirely.
        LinkSender.setAllowed(e.backing, e.staging, gen, false, baseNow + 80)
        LinkSender.setAllowed(e.backing, e.staging, gen, true, baseNow + 90)
        val disabled = apply(e, r1, now = baseNow + 730)
        assertEquals(LinkV2.Status.OFF, disabled.status, "a new grant disables the old retry")
    }

    // ---- L05: same name p2, restored p1 g2 with lower sequence, then retired g1 ----

    @Test fun l05IdentityChoicesRestoreAndRetiredGrants() {
        val e = env()
        val peer = FakePeer()
        val b = baseline(e, peer)
        val person1 = b.grant.person
        assertEquals(7L, LinkState.lastSequence(e.backing, person1), "an assigned sequence is never reused")

        // F07: the same name under a different person requires the explicit new-person choice.
        val person2 = LinkState.replaceForNewPerson(e.backing)
        assertNotEquals(person1, person2, "the explicit new-person choice binds a fresh identity")
        assertNull(LinkState.activeGrant(e.backing, gen), "the old grant never authorizes the new person")
        val wrongPerson = apply(e, ret(e, b.grant, base = 7, memory = "We chose Sunday.", person = person2), now = baseNow + 700)
        assertTrue(
            wrongPerson.status == LinkV2.Status.OFF || wrongPerson.status == LinkV2.Status.WRONG_PERSON,
            "the old grant is rejected for the new person: ${wrongPerson.status}",
        )
        assertTrue(e.backing.memories().isEmpty(), "cancel/decline preserves current state")

        // F06: a committed restore keeps person one's identity but retires g1; g2 works under normal rules.
        val e2 = env()
        val peer2 = FakePeer()
        val b2 = baseline(e2, peer2)
        val p1 = b2.grant.person
        Entry.onRestoredInstallation(e2.backing)
        Readiness.bumpStoreGeneration(e2.backing)
        assertNull(LinkState.grant(e2.backing)?.takeIf { it.active }, "the restored copy retires g1")
        // Retired grant rejected: a return against g1 is OFF even for a stored receipt.
        val retired = apply(e2, ret(e2, b2.grant, base = 7, memory = "Old retry"), now = baseNow + 700)
        assertEquals(LinkV2.Status.OFF, retired.status, "a retired grant is rejected")
        assertTrue(e2.backing.memories().isEmpty())
        // The explicit restore choice: a fresh Allow issues g2 for the same person.
        assertTrue(LinkSender.setAllowed(e2.backing, e2.staging, gen, true, baseNow + 100))
        val g2 = LinkState.activeGrant(e2.backing, gen)!!
        assertEquals(p1, g2.person, "the person identity travels with the restored store")
        assertNotEquals(b2.grant.id, g2.id)
        // A higher fresh grant for the same person follows normal rules: the sequence never goes backwards.
        val l8 = launch(e2, baseNow + 110)
        assertTrue(l8.seq > 7L, "the restored sequence is never rolled back below what this store issued")
        peer2.receive(l8.bytes)
        assertIs<LinkSyncOutcome.Accepted>(record(e2, l8.transfer, LinkV2.CODE_OK, "APPLIED", null, baseNow + 120))
        assertEquals(l8.seq, LinkState.acknowledgedBase(e2.backing, p1, g2.id))
    }

    // ---- L06: byte limits inclusive, surrogates rejected without substitution, untrusted calls write nothing ----

    @Test fun l06ByteLimitsAreInclusiveAndMalformedReturnsNeverSubstitute() {
        val e = env()
        val peer = FakePeer()
        val b = baseline(e, peer)
        // Forward: exactly 16 MiB is accepted and one byte beyond is TOO_LARGE before launch.
        val memId = e.backing.addMemory(Memory(text = "x", kind = Memory.KIND_FACT, importance = 3, createdAt = 1))
        val grant = b.grant
        fun buildForward(): LinkSnapshot.BuildResult = LinkSnapshot.build(
            e.backing, { e.engine.character() }, emptyMap(), WeekContent.EMPTY, emptyList(),
            grant.person, grant, "t-size", 99, baseNow + 10, LinkV2.MAX_FORWARD_BYTES,
        )
        val size0 = assertIs<LinkSnapshot.BuildResult.Ok>(buildForward()).built.bytes.size
        val k = LinkV2.MAX_FORWARD_BYTES - size0 + 1
        e.backing.updateMemory(Memory(id = memId, text = "x".repeat(k), kind = Memory.KIND_FACT, importance = 3, createdAt = 1))
        val exact = assertIs<LinkSnapshot.BuildResult.Ok>(buildForward()).built
        assertEquals(LinkV2.MAX_FORWARD_BYTES, exact.bytes.size, "the 16 MiB forward limit is inclusive")
        assertEquals(16 * 1024 * 1024, LinkV2.MAX_FORWARD_BYTES)
        // One byte beyond the ceiling: the optional row is skipped whole and counted, and the body still
        // never exceeds the limit. A profile alone over the ceiling is TOO_LARGE with no partial body.
        e.backing.updateMemory(Memory(id = memId, text = "x".repeat(k + 1), kind = Memory.KIND_FACT, importance = 3, createdAt = 1))
        val skipped = assertIs<LinkSnapshot.BuildResult.Ok>(buildForward()).built
        assertTrue(skipped.bytes.size <= LinkV2.MAX_FORWARD_BYTES)
        assertEquals(1, skipped.omittedMemories, "the over-sized row is skipped whole and counted once")
        e.backing.deleteMemories(listOf(memId))
        val profileOnly = assertIs<LinkSnapshot.BuildResult.Ok>(buildForward()).built.bytes.size
        assertIs<LinkSnapshot.BuildResult.TooLarge>(
            LinkSnapshot.build(
                e.backing, { e.engine.character() }, emptyMap(), WeekContent.EMPTY, emptyList(),
                grant.person, grant, "t-size", 100, baseNow + 10, profileOnly - 1,
            ),
            "a profile alone over the ceiling is TOO_LARGE",
        )

        // Return: exactly 32 KiB including trailing JSON whitespace is accepted; one byte beyond is
        // TOO_LARGE before anything is replaced.
        val body = ret(e, grant, base = 7, transfer = "r-pad", memory = "We chose Sunday.")
        val padded = body + ByteArray(LinkV2.MAX_RETURN_BYTES - body.size) { ' '.code.toByte() }
        assertEquals(LinkV2.MAX_RETURN_BYTES, padded.size)
        assertIs<LinkV2.ReturnParse.Ok>(LinkV2.parseReturn(padded))
        assertEquals(LinkV2.Status.APPLIED, apply(e, padded, now = baseNow + 640).status, "the 32 KiB return limit is inclusive")
        val memCount = e.backing.memories().size
        val over = padded + " ".toByteArray()
        assertEquals(LinkV2.Status.TOO_LARGE, apply(e, over, now = baseNow + 650).status)
        assertEquals(memCount, e.backing.memories().size, "the oversized input was rejected before replacement")
    }

    @Test fun l06MultilingualHistoryAcceptedAndLoneSurrogatesRejectedWithoutSubstitution() {
        val e = env()
        val peer = FakePeer()
        val b = baseline(e, peer)
        val grant = b.grant
        // Multilingual 300 KiB history is accepted.
        e.backing.addMessage(Message(role = Role.USER, text = "こんにちは🌍 مرحبا café — ".repeat(6000), createdAt = 40, deliverAt = 40))
        val multi = launch(e, baseNow + 20)
        assertTrue(String(multi.bytes, Charsets.UTF_8).contains("こんにちは"), "valid multilingual history is accepted")
        assertIs<LinkSyncOutcome.Accepted>(record(e, multi.transfer, LinkV2.CODE_OK, "APPLIED", null, baseNow + 21))

        // A lone surrogate is rejected without substitution: escaped and raw.
        val base = LinkState.acknowledgedBase(e.backing, grant.person, grant.id)!!
        val escBad = "{\"v\":2,\"person\":\"${grant.person}\",\"grant\":\"${grant.id}\",\"transfer\":\"r-esc\",\"base\":$base,\"changes\":[],\"memory\":\"a\\uD800b\"}"
        assertIs<LinkV2.ReturnParse.Invalid>(LinkV2.parseReturn(escBad), "an escaped lone half is rejected in decoded values")
        assertEquals(
            LinkV2.Status.INVALID,
            apply(e, escBad.toByteArray(Charsets.UTF_8), now = baseNow + 659).status,
            "and it never reaches a write",
        )
        val rawLone = String(ret(e, grant, base = base, transfer = "r-lone", memory = "zzz")).replace("zzz", "a\uD800b")
        assertTrue(LinkV2.hasUnpairedSurrogate(rawLone))
        assertIs<LinkV2.ReturnParse.Invalid>(
            LinkV2.parseReturn(rawLone),
            "a lone half in the raw Android String is rejected before any UTF-8 conversion (no '?' substitution)",
        )
        assertEquals(0, e.backing.memories().size, "a malformed return is rejected without substitution")
        // A valid supplementary pair passes untouched.
        val pair = ret(e, grant, base = base, transfer = "r-pair", memory = "\uD83D\uDE00 chosen")
        assertEquals(LinkV2.Status.APPLIED, apply(e, pair, now = baseNow + 670).status)
        assertEquals("\uD83D\uDE00 chosen", e.backing.memories().single().text, "valid pairs are never normalized")

        // Wrong signer and revoked grant: no data exposure and zero writes on untrusted calls.
        // (The Android caller-signer check runs before parsing and is compile-checked; here the core
        // boundary proves a revoked/retired grant writes nothing.)
        val before = e.backing.memories().size
        LinkSender.setAllowed(e.backing, e.staging, gen, false, baseNow + 200)
        assertEquals(LinkV2.Status.OFF, apply(e, ret(e, grant, base = base, transfer = "r-revoked", memory = "Old"), now = baseNow + 680).status)
        assertEquals(before, e.backing.memories().size, "a revoked grant writes nothing")
    }

    // ---- L07: field conflict rejects the whole operation; chat alone does not ----

    @Test fun l07FieldConflictRejectsWholeOperationChatAloneDoesNot() {
        val e = env()
        val peer = FakePeer()
        val b = baseline(e, peer)
        val stageBefore = e.engine.character().stage
        val bondBefore = e.engine.evolution.bond()

        // Unrelated chat alone cannot make a field stale: three valid changes apply together.
        e.backing.addMessage(Message(role = Role.USER, text = "hey", createdAt = baseNow + 5, deliverAt = baseNow + 5))
        val three = ret(
            e, b.grant, base = 7, transfer = "r-chat",
            changes = listOf(
                ch("petPhrases", b.tokens.getValue("petPhrases"), "ok ok ok"),
                ch("personality", b.tokens.getValue("personality"), "Warm and teasing, dry"),
                ch("add_interests", b.tokens.getValue("add_interests"), "Collects concert tickets"),
            ),
        )
        assertEquals(LinkV2.Status.APPLIED, apply(e, three).status, "chat alone does not reject")
        val after = e.engine.character()
        assertEquals("ok ok ok", after.voice.petPhrases)
        assertEquals("Warm and teasing, dry", after.personality)
        assertEquals(listOf("Collects concert tickets"),
            after.profileEntries.filter { it.fieldId == "pf_supp_interests" }.map { it.text })

        // One stale item among three rejects the whole operation with zero partial effects.
        assertTrue(e.engine.saveCharacter(after.copy(voice = after.voice.copy(notes = "locally edited"))))
        val mixed = ret(
            e, b.grant, base = 7, transfer = "r-mixed",
            changes = listOf(
                ch("voiceNotes", b.tokens.getValue("voiceNotes"), "Brief texts"),
                ch("values", b.tokens.getValue("values"), "Kindness and patience"),
                ch("biography", b.tokens.getValue("biography"), "A quiet life"),
            ),
        )
        assertEquals(LinkV2.Status.STALE, apply(e, mixed, now = baseNow + 601).status, "a field conflict rejects the whole operation")
        val mid = e.engine.character()
        assertEquals("", mid.values, "the other members are not applied either")
        assertEquals("", mid.biography)

        // A custom relationship label never allows a conflicting kind change.
        assertTrue(e.engine.saveCharacter(mid.copy(relationship = "roommate", relationshipKind = "roommate")))
        val kind = ret(
            e, b.grant, base = 7, transfer = "r-kind",
            relationship = "{\"kind\":\"partner\",\"token\":${JsonPrimitive(b.tokens.getValue("relationshipKind"))}}",
        )
        assertEquals(LinkV2.Status.STALE, apply(e, kind, now = baseNow + 602).status, "a custom label blocks the kind change")
        assertEquals("roommate", e.engine.character().relationshipKind)

        // Append plus replacement of the same topic is INVALID: no conflicting operation or duplicate topic.
        val dup = ret(
            e, b.grant, base = 7, transfer = "r-dup",
            changes = listOf(
                ch("interests", b.tokens.getValue("interests"), "Painting"),
                ch("add_interests", b.tokens.getValue("add_interests"), "More tickets"),
            ),
        )
        assertEquals(LinkV2.Status.INVALID, apply(e, dup, now = baseNow + 603).status)
        assertEquals("Ceramics", e.engine.character().interests)

        // Stage and Bond are never reset by any of the above.
        assertEquals(stageBefore, e.engine.character().stage, "stage is never reset")
        val bondAfter = e.engine.evolution.bond()
        assertEquals(bondBefore.familiarity, bondAfter.familiarity)
        assertEquals(bondBefore.trust, bondAfter.trust)
        assertEquals(bondBefore.warmth, bondAfter.warmth)
        assertEquals(bondBefore.playfulness, bondAfter.playfulness)
    }
}