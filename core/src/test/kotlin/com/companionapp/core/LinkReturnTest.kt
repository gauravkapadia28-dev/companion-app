package com.companionapp.core

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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

/** Round 4, A8: approved return validation, atomic apply, receipts, subset fixture and conditional Undo. */
class LinkReturnTest {
    private val gen = 5L
    private val baseNow = 1_800_000_000_000L

    private class Env(
        val backing: InMemoryStore,
        val store: Store,
        val engine: CompanionEngine,
        val client: FakeClient,
        val staging: LinkStaging,
    )

    private fun env(wrap: ((InMemoryStore) -> Store)? = null): Env {
        val backing = InMemoryStore()
        val store = wrap?.invoke(backing) ?: backing
        val clock = FixedClock(baseNow)
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        val client = FakeClient { _, _ -> "{}" }
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(3))
        e.saveCharacter(CharacterCard(
            name = "Mira", userName = "Sam", pronouns = "she/her", relationship = "close friend",
            relationshipKind = "close friend", stage = "middle", interests = "Ceramics",
            voice = VoiceProfile(notes = "short texts", petPhrases = "ok ok", emojiRate = 0.1),
        ))
        return Env(backing, store, e, client, LinkStaging(Files.createTempDirectory("link-return-").toFile()))
    }

    private fun allow(e: Env) = assertTrue(LinkSender.setAllowed(e.store, e.staging, gen, true, baseNow))

    /** Acknowledged baseline; returns the grant and the edit tokens from the last snapshot. */
    private fun baseline(e: Env, seq: Long = 7): Pair<LinkGrant, Map<String, String>> {
        allow(e)
        var tokens = emptyMap<String, String>()
        for (i in 1..seq) {
            val l = assertIs<LinkSyncPlan.Launch>(
                LinkSender.planSync(e.store, e.staging, gen, LinkPeerState.READY, baseNow + i),
            )
            assertIs<LinkSyncOutcome.Accepted>(
                LinkSender.recordResult(e.store, e.staging, gen, l.transfer, LinkV2.CODE_OK, "APPLIED", null, baseNow + i),
            )
            tokens = lenientJson.parseToJsonElement(String(l.bytes, Charsets.UTF_8)).jsonObject["edit"]!!
                .jsonObject.mapValues { it.value.jsonPrimitive.content }
        }
        return LinkState.activeGrant(e.store, gen)!! to tokens
    }

    private fun ch(field: String, token: String, value: String) =
        "{\"field\":${JsonPrimitive(field)},\"token\":${JsonPrimitive(token)},\"value\":${JsonPrimitive(value)}}"

    private fun ret(
        e: Env, grant: LinkGrant, base: Long, transfer: String = "r1", changes: List<String> = emptyList(),
        memory: String? = null, relationship: String? = null, person: String? = null, grantId: String? = null,
        version: String = "2", extraFields: String = "",
    ): ByteArray = buildString {
        append("{\"v\":").append(version)
        append(",\"person\":").append(JsonPrimitive(person ?: grant.person))
        append(",\"grant\":").append(JsonPrimitive(grantId ?: grant.id))
        append(",\"transfer\":").append(JsonPrimitive(transfer))
        append(",\"base\":").append(base)
        append(",\"changes\":[").append(changes.joinToString(",")).append(']')
        if (memory != null) append(",\"memory\":").append(JsonPrimitive(memory))
        if (relationship != null) append(",\"relationship\":").append(relationship)
        append(extraFields)
        append('}')
    }.toByteArray(Charsets.UTF_8)

    private fun apply(e: Env, bytes: ByteArray, now: Long = baseNow + 100, post: (() -> Unit)? = null) =
        LinkReturn.apply(e.engine, gen, bytes, now, post)

    @Test fun r01FirstReturnAppliesEverythingAtomicallyWithOneHistoryEntry() {
        val e = env()
        val (grant, tokens) = baseline(e)
        val r1 = ret(
            e, grant, base = 7,
            changes = listOf(ch("voiceNotes", tokens.getValue("voiceNotes"), "Brief texts, dry humour")),
            memory = "We chose Sunday for our film discussion.",
            relationship = "{\"note\":\"We can talk openly about family now.\"}",
        )
        var post = 0
        val result = apply(e, r1, post = { post++ })
        assertEquals(LinkV2.Status.APPLIED, result.status)
        assertTrue(result.applied)
        assertEquals(1, post, "post-commit invalidation runs once after a new commit")
        val card = e.engine.character()
        assertEquals("Brief texts, dry humour", card.voice.notes)
        assertEquals("ok ok", card.voice.petPhrases, "other voice members are preserved")
        assertEquals(0.1, card.voice.emojiRate)
        assertEquals("Ceramics", card.interests, "no unrelated field changes")
        val mem = e.store.memories().single()
        assertEquals("We chose Sunday for our film discussion.", mem.text)
        assertEquals(Memory.KIND_FACT, mem.kind)
        assertEquals("Us together", mem.about)
        assertEquals(6, mem.importance)
        assertEquals(Memory.SOURCE_YOU, mem.source)
        assertFalse(mem.pinned || mem.neverForget)
        val note = UsNotes.all(e.store).single()
        assertEquals("We can talk openly about family now.", note.text)
        assertEquals("companion2", note.source)
        val history = e.engine.evolution.history()
        assertEquals(1, history.size)
        assertEquals("From Companion 2", history[0].title)
        assertEquals("companion2", history[0].source)
        assertTrue(history[0].lines.none { it.contains("Brief texts") || it.contains("film discussion") || it.contains("talk openly") })
        assertNull(history[0].cardPatch, "conditional link undo is not the generic snapshot rewind")
        assertTrue(history[0].memoriesAdded.isEmpty(), "added memory is not on the blind-removal path")
        assertTrue(history[0].records.isEmpty())
        assertNotNull(history[0].linkUndo)
        assertEquals(0, e.client.calls.size, "the return path makes no model calls")
        assertTrue(e.engine.evolution.drafts().isEmpty(), "no secondary approval flow is opened")
    }

    @Test fun r02ExactRetryIsUnchangedAndHasNoEffects() {
        val e = env()
        val (grant, tokens) = baseline(e)
        val r1 = ret(e, grant, base = 7, changes = listOf(ch("voiceNotes", tokens.getValue("voiceNotes"), "Brief texts, dry humour")),
            memory = "We chose Sunday for our film discussion.", relationship = "{\"note\":\"We can talk openly about family now.\"}")
        assertEquals(LinkV2.Status.APPLIED, apply(e, r1).status)
        val card = e.engine.character()
        val memCount = e.store.memories().size
        val notes = UsNotes.all(e.store).size
        val history = e.engine.evolution.history().size
        var post = 0
        val again = apply(e, r1, now = baseNow + 200, post = { post++ })
        assertEquals(LinkV2.Status.UNCHANGED, again.status)
        assertFalse(again.applied)
        assertEquals(0, post)
        assertEquals(card, e.engine.character())
        assertEquals(memCount, e.store.memories().size)
        assertEquals(notes, UsNotes.all(e.store).size)
        assertEquals(history, e.engine.evolution.history().size)
        assertEquals(0, e.client.calls.size)
    }

    @Test fun r03SameTransferDifferentBytesIsInvalid() {
        val e = env()
        val (grant, tokens) = baseline(e)
        val first = ret(e, grant, base = 7, changes = listOf(ch("voiceNotes", tokens.getValue("voiceNotes"), "First wording")))
        assertEquals(LinkV2.Status.APPLIED, apply(e, first).status)
        val before = e.engine.character()
        val changed = ret(e, grant, base = 7, changes = listOf(ch("voiceNotes", tokens.getValue("voiceNotes"), "Second wording")))
        assertEquals(LinkV2.Status.INVALID, apply(e, changed, now = baseNow + 200).status)
        assertEquals(before, e.engine.character(), "an earlier approval is never patched")
    }

    @Test fun r04LocalVoiceEditBeforeFirstReturnIsStaleWithZeroWrites() {
        val e = env()
        val (grant, tokens) = baseline(e)
        val before = e.engine.character()
        assertTrue(e.engine.saveCharacter(before.copy(voice = before.voice.copy(notes = "longer notes"))))
        val r1 = ret(e, grant, base = 7, changes = listOf(ch("voiceNotes", tokens.getValue("voiceNotes"), "Brief texts, dry humour")),
            memory = "We chose Sunday for our film discussion.", relationship = "{\"note\":\"We can talk openly about family now.\"}")
        val result = apply(e, r1)
        assertEquals(LinkV2.Status.STALE, result.status)
        assertFalse(result.applied)
        assertEquals("longer notes", e.engine.character().voice.notes)
        assertTrue(e.store.memories().isEmpty(), "zero inserts including the memory")
        assertTrue(UsNotes.all(e.store).isEmpty())
        assertTrue(e.engine.evolution.history().isEmpty())
    }

    @Test fun r05UnrelatedChatDoesNotMakeAFieldStale() {
        val e = env()
        val (grant, tokens) = baseline(e)
        e.store.addMessage(Message(role = Role.USER, text = "hey", createdAt = baseNow + 20, deliverAt = baseNow + 20))
        val r1 = ret(e, grant, base = 7, changes = listOf(ch("voiceNotes", tokens.getValue("voiceNotes"), "Brief texts, dry humour")))
        assertEquals(LinkV2.Status.APPLIED, apply(e, r1).status)
        assertEquals("Brief texts, dry humour", e.engine.character().voice.notes)
    }

    @Test fun r06NewerAcknowledgedBaseMakesTheOldPacketStale() {
        val e = env()
        val (grant, tokens) = baseline(e)
        val s8 = assertIs<LinkSyncPlan.Launch>(
            LinkSender.planSync(e.store, e.staging, gen, LinkPeerState.READY, baseNow + 30),
        )
        assertEquals(8L, s8.seq)
        assertIs<LinkSyncOutcome.Accepted>(
            LinkSender.recordResult(e.store, e.staging, gen, s8.transfer, LinkV2.CODE_OK, "UNCHANGED", null, baseNow + 31),
        )
        val r1 = ret(e, grant, base = 7, changes = listOf(ch("voiceNotes", tokens.getValue("voiceNotes"), "Brief texts, dry humour")),
            memory = "We chose Sunday for our film discussion.")
        val result = apply(e, r1)
        assertEquals(LinkV2.Status.STALE, result.status)
        assertTrue(e.store.memories().isEmpty())
        assertEquals("short texts", e.engine.character().voice.notes)
    }

    @Test fun r07ExactRetryAfterUndoOrNewerBaseNeverReapplies() {
        val e = env()
        val (grant, tokens) = baseline(e)
        val r1 = ret(e, grant, base = 7, changes = listOf(ch("voiceNotes", tokens.getValue("voiceNotes"), "Brief texts, dry humour")),
            memory = "We chose Sunday for our film discussion.", relationship = "{\"note\":\"We can talk openly about family now.\"}")
        val applied = apply(e, r1)
        assertEquals(LinkV2.Status.APPLIED, applied.status)
        val changeId = assertNotNull(applied.changeId)
        val undo = e.engine.evolution.undoWithResult(changeId)
        assertTrue(undo.undone)
        assertTrue(undo.skippedItems.isEmpty(), "everything was still unchanged: ${undo.skippedItems}")
        assertEquals("short texts", e.engine.character().voice.notes)
        assertTrue(e.store.memories().isEmpty())
        assertTrue(UsNotes.all(e.store).isEmpty())
        // The receipt stays: exact retry reports UNCHANGED and never redoes the edits.
        assertEquals(LinkV2.Status.UNCHANGED, apply(e, r1, now = baseNow + 300).status)
        assertEquals("short texts", e.engine.character().voice.notes)
        assertTrue(e.store.memories().isEmpty())
        assertTrue(UsNotes.all(e.store).isEmpty())
        // A newer acknowledged snapshot also leaves the exact receipt as UNCHANGED.
        val s8 = assertIs<LinkSyncPlan.Launch>(
            LinkSender.planSync(e.store, e.staging, gen, LinkPeerState.READY, baseNow + 310),
        )
        assertIs<LinkSyncOutcome.Accepted>(
            LinkSender.recordResult(e.store, e.staging, gen, s8.transfer, LinkV2.CODE_OK, "UNCHANGED", null, baseNow + 311),
        )
        assertEquals(LinkV2.Status.UNCHANGED, apply(e, r1, now = baseNow + 320).status)
        assertTrue(e.store.memories().isEmpty())
        assertTrue(e.engine.evolution.history().any { it.id == changeId && it.undone })
    }

    private class FailingStore(private val backing: InMemoryStore) : Store by backing {
        var failNote = false
        var failReceipt = false
        override fun putRecord(kind: String, key: String, json: String?) {
            if (failNote && kind == UsNotes.KIND) throw IllegalStateException("injected note failure")
            backing.putRecord(kind, key, json)
        }
        override fun put(key: String, value: String?) {
            if (failReceipt && key.startsWith(LinkState.KEY_RECEIPT_PREFIX)) throw IllegalStateException("injected receipt failure")
            backing.put(key, value)
        }
    }

    @Test fun r08FailureAfterMemoryBeforeNoteRollsBackEverythingAndRetrySucceedsOnce() {
        val e = env { FailingStore(it) }
        val failing = e.store as FailingStore
        val (grant, tokens) = baseline(e)
        val r1 = ret(e, grant, base = 7, changes = listOf(ch("voiceNotes", tokens.getValue("voiceNotes"), "Brief texts, dry humour")),
            memory = "We chose Sunday for our film discussion.", relationship = "{\"note\":\"We can talk openly about family now.\"}")
        val before = e.engine.character()
        val historyBefore = e.engine.evolution.history().size
        failing.failNote = true
        val failed = apply(e, r1)
        assertEquals(LinkV2.Status.STORAGE, failed.status)
        assertFalse(failed.applied)
        assertEquals(before, e.engine.character())
        assertTrue(e.store.memories().isEmpty(), "the memory insert rolled back")
        assertTrue(UsNotes.all(e.store).isEmpty())
        assertEquals(historyBefore, e.engine.evolution.history().size)
        assertNull(LinkState.receipt(e.store, grant.id, "r1"))
        assertEquals(0, e.client.calls.size)
        failing.failNote = false
        val retry = apply(e, r1, now = baseNow + 200)
        assertEquals(LinkV2.Status.APPLIED, retry.status)
        assertEquals(1, e.store.memories().size)
        assertEquals(1, UsNotes.all(e.store).size)
        assertEquals("Brief texts, dry humour", e.engine.character().voice.notes)
        assertEquals(LinkV2.Status.UNCHANGED, apply(e, r1, now = baseNow + 300).status)
        assertEquals(1, e.store.memories().size)
    }

    @Test fun r08CrashJustBeforeCommitRollsBackAndJustAfterCommitReplaysUnchanged() {
        val e = env { FailingStore(it) }
        val failing = e.store as FailingStore
        val (grant, tokens) = baseline(e)
        val r1 = ret(e, grant, base = 7, changes = listOf(ch("voiceNotes", tokens.getValue("voiceNotes"), "Brief texts, dry humour")),
            memory = "We chose Sunday for our film discussion.", relationship = "{\"note\":\"We can talk openly about family now.\"}")
        val before = e.engine.character()
        failing.failReceipt = true // last write before the transaction commits
        assertEquals(LinkV2.Status.STORAGE, apply(e, r1).status)
        assertEquals(before, e.engine.character())
        assertTrue(e.store.memories().isEmpty() && UsNotes.all(e.store).isEmpty() && e.engine.evolution.history().isEmpty())
        failing.failReceipt = false
        val applied = apply(e, r1, now = baseNow + 200)
        assertEquals(LinkV2.Status.APPLIED, applied.status)
        // Restart: a new engine over the same store sees the committed pair and the receipt.
        val clock = FixedClock(baseNow + 300)
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        val restarted = CompanionEngine(e.store, Router(e.client, e.store, { b }, { settings }, clock), { b }, { settings }, clock, Random(4))
        assertEquals("Brief texts, dry humour", restarted.character().voice.notes)
        assertEquals(1, restarted.store.memories().size)
        assertEquals(1, UsNotes.all(restarted.store).size)
        val replay = LinkReturn.apply(restarted, gen, r1, baseNow + 310)
        assertEquals(LinkV2.Status.UNCHANGED, replay.status)
        assertEquals(1, restarted.store.memories().size)
    }

    @Test fun r09MalformedShapesAreInvalidWhileMemoryAloneIsValid() {
        val e = env()
        val (grant, tokens) = baseline(e)
        val voice = tokens.getValue("voiceNotes")
        val bad = listOf(
            // both forms of relationship
            ret(e, grant, 7, transfer = "b1", memory = "Valid memory", relationship = "{\"note\":\"A note\",\"kind\":\"partner\",\"token\":${JsonPrimitive(tokens.getValue("relationshipKind"))}}"),
            // a rating / unknown key at the root
            ret(e, grant, 7, transfer = "b2", memory = "Valid memory", extraFields = ",\"rating\":5"),
            // repeated topic (replacement and addition)
            ret(e, grant, 7, transfer = "b3", changes = listOf(ch("interests", tokens.getValue("interests"), "Painting"), ch("add_interests", tokens.getValue("add_interests"), "Collects tickets"))),
            // empty changes alone
            ret(e, grant, 7, transfer = "b4", changes = emptyList()),
            // unknown field / operation
            ret(e, grant, 7, transfer = "b5", changes = listOf(ch("age", "e1", "30"))),
            // unsupported enum value
            ret(e, grant, 7, transfer = "b6", changes = listOf(ch("replyPace", tokens.getValue("replyPace"), "slowest"))),
            // kind without its token
            ret(e, grant, 7, transfer = "b7", relationship = "{\"kind\":\"partner\"}"),
            // unchecked item represented by null
            ret(e, grant, 7, transfer = "b8", changes = emptyList(), extraFields = ",\"memory\":null"),
            // control character / leading whitespace on an approved value
            ret(e, grant, 7, transfer = "b9", memory = " leading space"),
            ret(e, grant, 7, transfer = "b10", memory = "line\u0000break"),
            // memory too long in UTF-16 code units (140 emoji = 280, plus one ASCII = 281)
            ret(e, grant, 7, transfer = "b11", memory = "\uD83D\uDE00".repeat(140) + "a"),
            // unknown enum/relationship kind
            ret(e, grant, 7, transfer = "b12", relationship = "{\"kind\":\"soulmate\",\"token\":${JsonPrimitive(tokens.getValue("relationshipKind"))}}"),
        )
        for ((i, bytes) in bad.withIndex()) {
            val r = apply(e, bytes, now = baseNow + 100 + i)
            assertEquals(LinkV2.Status.INVALID, r.status, "bad shape ${i + 1} must be INVALID")
            assertFalse(r.applied)
        }
        assertTrue(e.store.memories().isEmpty() && UsNotes.all(e.store).isEmpty() && e.engine.evolution.history().isEmpty())
        // A memory alone with an empty changes array is valid.
        val ok = apply(e, ret(e, grant, 7, transfer = "r-memory", changes = emptyList(), memory = "We chose Sunday."))
        assertEquals(LinkV2.Status.APPLIED, ok.status)
        assertEquals("We chose Sunday.", e.store.memories().single().text)
    }

    @Test fun r10WrongPersonDisabledLinkAndMissingBase() {
        val e = env()
        val (grant, tokens) = baseline(e)
        val voice = tokens.getValue("voiceNotes")
        // Wrong person with an active link.
        val wrong = ret(e, grant, 7, transfer = "w1", changes = listOf(ch("voiceNotes", voice, "Brief texts")), person = "p_other")
        assertEquals(LinkV2.Status.WRONG_PERSON, apply(e, wrong).status)
        // Wrong grant id while another grant is active: retired/unknown grant is OFF.
        val oldGrant = ret(e, grant, 7, transfer = "w2", changes = listOf(ch("voiceNotes", voice, "Brief texts")), grantId = "g_old")
        assertEquals(LinkV2.Status.OFF, apply(e, oldGrant).status)
        // No acknowledged base and no unresolved attempt: STALE.
        val fresh = env()
        allow(fresh)
        val g2 = LinkState.activeGrant(fresh.store, gen)!!
        val b2 = repoBehaviour()
        val freshTokens = LinkCapabilities.ensure(fresh.store, fresh.engine.character(), g2.person, g2, b2.options, b2.weekContent, b2.tags.tags).edit
        val noBase = ret(fresh, g2, 1, transfer = "w3", changes = listOf(ch("voiceNotes", freshTokens.getValue("voiceNotes"), "Brief texts")))
        assertEquals(LinkV2.Status.STALE, apply(fresh, noBase).status)
        // Disabled link: OFF, even for a retry of an already stored receipt.
        val r1 = ret(e, grant, 7, changes = listOf(ch("voiceNotes", voice, "Brief texts")))
        assertEquals(LinkV2.Status.APPLIED, apply(e, r1).status)
        assertFalse(LinkSender.setAllowed(e.store, e.staging, gen, false, baseNow + 200))
        assertEquals(LinkV2.Status.OFF, apply(e, r1, now = baseNow + 210).status)
        // A restored installation replaces the grant even with the same database.
        val e2 = env()
        val (grant2, tokens2) = baseline(e2)
        val r2 = ret(e2, grant2, 7, changes = listOf(ch("voiceNotes", tokens2.getValue("voiceNotes"), "Brief texts")))
        Entry.onRestoredInstallation(e2.store)
        assertFalse(LinkState.allowed(e2.store, gen))
        assertEquals(LinkV2.Status.OFF, apply(e2, r2).status)
    }

    @Test fun exactApprovalSubsetFixtureBitsA_B_M_R() {
        // 0000: no packet at all; an empty changes array alone is not a valid return.
        assertEquals(LinkV2.ReturnParse.Invalid, LinkV2.parseReturn("""{"v":2,"person":"p1","grant":"g1","transfer":"r1","base":7,"changes":[]}"""))
        // 1010: voice + memory, no interest change and no original note.
        run {
            val e = env(); val (grant, t) = baseline(e)
            val r = ret(e, grant, 7, transfer = "sub1010",
                changes = listOf(ch("voiceNotes", t.getValue("voiceNotes"), "Brief texts, dry humour")),
                memory = "We chose Sunday for our film discussion.")
            assertEquals(LinkV2.Status.APPLIED, apply(e, r).status)
            assertEquals("Brief texts, dry humour", e.engine.character().voice.notes)
            assertEquals(1, e.store.memories().size)
            assertTrue(UsNotes.all(e.store).isEmpty())
            assertEquals("Ceramics", e.engine.character().interests)
            assertTrue(e.engine.character().additionalDetails.isEmpty())
        }
        // 1111: two changes and both optional keys; the baseline interest stays.
        run {
            val e = env(); val (grant, t) = baseline(e)
            val r = ret(e, grant, 7, transfer = "sub1111",
                changes = listOf(
                    ch("voiceNotes", t.getValue("voiceNotes"), "Brief texts, dry humour"),
                    ch("add_interests", t.getValue("add_interests"), "Collects concert tickets"),
                ),
                memory = "We chose Sunday for our film discussion.",
                relationship = "{\"note\":\"We can talk openly about family now.\"}")
            assertEquals(LinkV2.Status.APPLIED, apply(e, r).status)
            val card = e.engine.character()
            assertEquals("Ceramics", card.interests, "add_ appends a new detail, never replaces")
            assertEquals(listOf("Collects concert tickets"),
                card.profileEntries.filter { it.fieldId == "pf_supp_interests" }.map { it.text })
            assertEquals(1, e.store.memories().size)
            assertEquals(1, UsNotes.all(e.store).size)
            assertEquals("Brief texts, dry humour", card.voice.notes)
        }
        // Alternate-kind run: R is kind partner with the relationshipKind token, not a note.
        run {
            val e = env(); val (grant, t) = baseline(e)
            val bondBefore = e.engine.evolution.bond()
            val stageBefore = e.engine.character().stage
            val r = ret(e, grant, 7, transfer = "subkind",
                changes = listOf(
                    ch("voiceNotes", t.getValue("voiceNotes"), "Brief texts, dry humour"),
                    ch("add_interests", t.getValue("add_interests"), "Collects concert tickets"),
                ),
                memory = "We chose Sunday for our film discussion.",
                relationship = "{\"kind\":\"partner\",\"token\":${JsonPrimitive(t.getValue("relationshipKind"))}}")
            assertEquals(LinkV2.Status.APPLIED, apply(e, r).status)
            val card = e.engine.character()
            assertEquals("partner", card.relationshipKind)
            assertTrue(UsNotes.all(e.store).isEmpty())
            assertEquals(stageBefore, card.stage, "stage is untouched")
            assertEquals(bondBefore.familiarity, e.engine.evolution.bond().familiarity)
            assertEquals(bondBefore.trust, e.engine.evolution.bond().trust)
            assertEquals(bondBefore.warmth, e.engine.evolution.bond().warmth)
            assertEquals(bondBefore.playfulness, e.engine.evolution.bond().playfulness)
            assertEquals(bondBefore.fromStage, e.engine.evolution.bond().fromStage)
        }
    }

    @Test fun workedUndoPreservesEditedMemoryAndEmojiWhileRestoringTheVoiceNote() {
        val e = env()
        val (grant, tokens) = baseline(e)
        val r1 = ret(e, grant, base = 7,
            changes = listOf(ch("voiceNotes", tokens.getValue("voiceNotes"), "Brief texts, dry humour")),
            memory = "We chose Sunday for our film discussion.",
            relationship = "{\"note\":\"We can talk openly about family now.\"}")
        val applied = apply(e, r1)
        assertEquals(LinkV2.Status.APPLIED, applied.status)
        val changeId = assertNotNull(applied.changeId)
        val memoryId = e.store.memories().single().id
        // Owner edits the returned memory and changes emoji frequency (unrelated voice member).
        e.engine.memory.edit(memoryId, "Sam and I chose Sunday for the film discussion", 8, true, false)
        val card = e.engine.character()
        assertTrue(e.engine.saveCharacter(card.copy(voice = card.voice.copy(emojiRate = 0.5))))
        val undo = e.engine.evolution.undoWithResult(changeId)
        assertTrue(undo.undone)
        assertEquals(listOf("Memory: changed"), undo.skippedItems)
        val afterCard = e.engine.character()
        assertEquals(0.5, afterCard.voice.emojiRate, "Undoing a voice note cannot roll back a later emoji change")
        assertEquals("short texts", afterCard.voice.notes, "the unchanged voice note returns")
        assertEquals(1, e.store.memories().size, "the edited memory survives")
        assertEquals("Sam and I chose Sunday for the film discussion", e.store.memories().single().text)
        assertTrue(e.store.memories().single().pinned)
        assertTrue(UsNotes.all(e.store).isEmpty(), "the unchanged relationship note disappears")
        assertTrue(e.engine.evolution.history().single().undone)
        assertNotNull(LinkState.receipt(e.store, grant.id, "r1"), "the success receipt is retained through Undo")
        // Retrying r1 now reports already received and applies nothing again.
        val retry = apply(e, r1, now = baseNow + 400)
        assertEquals(LinkV2.Status.UNCHANGED, retry.status)
        assertEquals(1, e.store.memories().size)
        assertTrue(UsNotes.all(e.store).isEmpty())
        assertEquals("short texts", e.engine.character().voice.notes)
        assertEquals(1, e.engine.evolution.history().size)
    }

    @Test fun conditionalUndoSkipsNewerEditsRestoredValuesRemovedItemsAndPartialItems() {
        // Newer edit restored the prior value: Already changed, leave it alone.
        run {
            val e = env(); val (grant, t) = baseline(e)
            val r = ret(e, grant, 7, changes = listOf(ch("voiceNotes", t.getValue("voiceNotes"), "New voice note")))
            val cid = assertNotNull(apply(e, r).changeId)
            val c = e.engine.character()
            assertTrue(e.engine.saveCharacter(c.copy(voice = c.voice.copy(notes = "short texts"))))
            val undo = e.engine.evolution.undoWithResult(cid)
            assertTrue(undo.skippedItems.contains("voiceNotes: already changed"))
            assertEquals("short texts", e.engine.character().voice.notes)
        }
        // Edit away and back to the approved value bumps the version: changed since, leave it alone.
        run {
            val e = env(); val (grant, t) = baseline(e)
            val r = ret(e, grant, 7, changes = listOf(ch("voiceNotes", t.getValue("voiceNotes"), "New voice note")))
            val cid = assertNotNull(apply(e, r).changeId)
            val c = e.engine.character()
            assertTrue(e.engine.saveCharacter(c.copy(voice = c.voice.copy(notes = "Other"))))
            assertTrue(e.engine.saveCharacter(e.engine.character().copy(voice = e.engine.character().voice.copy(notes = "New voice note"))))
            val undo = e.engine.evolution.undoWithResult(cid)
            assertTrue(undo.skippedItems.contains("voiceNotes: changed since"))
            assertEquals("New voice note", e.engine.character().voice.notes)
        }
        // Three items, undo two and skip one: an edited voice note survives while the others return.
        run {
            val e = env(); val (grant, t) = baseline(e)
            val r = ret(e, grant, 7, changes = listOf(
                ch("voiceNotes", t.getValue("voiceNotes"), "New voice note"),
                ch("add_interests", t.getValue("add_interests"), "Collects concert tickets"),
            ), memory = "We chose Sunday for our film discussion.", relationship = "{\"note\":\"We can talk openly about family now.\"}")
            val cid = assertNotNull(apply(e, r).changeId)
            val c = e.engine.character()
            assertTrue(e.engine.saveCharacter(c.copy(voice = c.voice.copy(notes = "Edited later"))))
            val undo = e.engine.evolution.undoWithResult(cid)
            assertEquals(listOf("voiceNotes: already changed"), undo.skippedItems)
            assertEquals("Edited later", e.engine.character().voice.notes)
            assertTrue(
                e.engine.character().profileEntries.none { it.fieldId == "pf_supp_interests" },
                "the unchanged added detail is removed",
            )
            assertTrue(e.store.memories().isEmpty(), "the unchanged memory is removed")
            assertTrue(UsNotes.all(e.store).isEmpty())
        }
        // A pin-only memory edit (same text) still counts as a later user edit.
        run {
            val e = env(); val (grant, t) = baseline(e)
            val r = ret(e, grant, 7, memory = "We chose Sunday for our film discussion.")
            val cid = assertNotNull(apply(e, r).changeId)
            val m = e.store.memories().single()
            e.engine.memory.edit(m.id, m.text, m.importance, true, false)
            val undo = e.engine.evolution.undoWithResult(cid)
            assertTrue(undo.skippedItems.contains("Memory: changed"))
            assertEquals(1, e.store.memories().size)
            assertTrue(e.store.memories().single().pinned)
        }
    }

    @Test fun supplementalDetailsAreEditableFactsRemovableExportedAndConditionallyUndone() {
        val e = env()
        val (grant, t) = baseline(e)
        val r = ret(e, grant, 7, changes = listOf(ch("add_interests", t.getValue("add_interests"), "Collects concert tickets")),
            memory = "We chose Sunday for our film discussion.")
        val cid = assertNotNull(apply(e, r).changeId)
        val card = e.engine.character()
        assertTrue(card.additionalDetails.isEmpty(), "the returned detail is auto-converted")
        val entry = card.profileEntries.single { it.fieldId == "pf_supp_interests" }
        assertTrue(LinkV2.wireId(entry.id.removePrefix("supp_interests_")))
        assertEquals("Collects concert tickets", entry.text)
        assertTrue(entry.note.contains("companion2"))
        val b = repoBehaviour()
        val facts = ProfileReplies.facts(card)
        assertTrue(facts.any { it.id == "entry:${entry.id}" && it.field == "interests" && it.text.startsWith("Collects concert tickets") })
        val export = CardExport.toV2(card, options = b.options, weekContent = b.weekContent)
        assertTrue(export.contains("Collects concert tickets"), "the card export surfaces the detail")
        // The migrated detail is a stand-alone editable line: editing bumps its own version; undo leaves it alone.
        val edited = ProfileDetails.edit(card, entry.id, "Collects signed concert tickets")
        assertEquals(1, edited.profileEntries.single { it.id == entry.id }.version)
        assertTrue(e.engine.saveCharacter(edited))
        val undo = e.engine.evolution.undoWithResult(cid)
        assertTrue(undo.skippedItems.contains("Additional interests detail: changed"))
        assertTrue(undo.skippedItems.contains("Memory: changed").not(), "the untouched memory is removed")
        assertEquals("Collects signed concert tickets", e.engine.character().profileEntries.single { it.id == entry.id }.text)
        assertTrue(e.store.memories().isEmpty())
        // Removing a detail is ordinary deletion; a replay never restores it.
        val removed = ProfileDetails.delete(e.engine.character(), entry.id)
        assertTrue(e.engine.saveCharacter(removed))
        assertTrue(e.engine.character().profileEntries.none { it.id == entry.id })
        assertEquals(LinkV2.Status.UNCHANGED, apply(e, r, now = baseNow + 500).status)
        assertTrue(e.engine.character().profileEntries.none { it.id == entry.id })
    }

    @Test fun forgottenMemoryIsNotResurrectedByUndoAndUnrelatedDetailsStayRemoved() {
        val e = env()
        val (grant, t) = baseline(e)
        val r = ret(e, grant, 7, changes = listOf(ch("add_interests", t.getValue("add_interests"), "Collects concert tickets")),
            memory = "We chose Sunday for our film discussion.")
        val cid = assertNotNull(apply(e, r).changeId)
        val memId = e.store.memories().single().id
        assertNotNull(e.engine.memory.holdForget(memId))
        val entry = e.engine.character().profileEntries.single { it.fieldId == "pf_supp_interests" }
        assertTrue(e.engine.saveCharacter(ProfileDetails.delete(e.engine.character(), entry.id)))
        val undo = e.engine.evolution.undoWithResult(cid)
        assertTrue(undo.skippedItems.contains("Memory: already removed"))
        assertTrue(undo.skippedItems.contains("Additional interests detail: already removed"))
        assertTrue(e.store.memories().isEmpty(), "a forgotten memory is never resurrected from history")
        assertTrue(e.engine.character().additionalDetails.isEmpty())
        assertTrue(e.engine.character().profileEntries.none { it.id == entry.id })
    }

    @Test fun memoryLimitCountsUtf16CodeUnitsAndNeverTruncates() {
        val e = env()
        val (grant, _) = baseline(e)
        val emoji = "\uD83D\uDE00".repeat(140) // 280 UTF-16 units, 140 glyphs
        assertEquals(280, emoji.length)
        val r = ret(e, grant, 7, transfer = "r280", memory = emoji)
        assertEquals(LinkV2.Status.APPLIED, apply(e, r).status)
        assertEquals(emoji, e.store.memories().single().text, "no silent truncation or normalization")
        // Voice note limit: 600 fits, 601 is a shape error.
        val other = env(); val (g, _) = baseline(other)
        val long = "v".repeat(600)
        val voice604 = ret(other, g, 7, transfer = "r600", changes = listOf(ch("voiceNotes", tokensVoice(other), long)))
        assertEquals(LinkV2.Status.APPLIED, apply(other, voice604).status)
        assertEquals(long, other.engine.character().voice.notes)
    }

    private fun tokensVoice(e: Env): String {
        val b = repoBehaviour()
        val grant = LinkState.activeGrant(e.store, gen)!!
        return LinkCapabilities.ensure(e.store, e.engine.character(), grant.person, grant, b.options, b.weekContent, b.tags.tags).edit.getValue("voiceNotes")
    }
}
