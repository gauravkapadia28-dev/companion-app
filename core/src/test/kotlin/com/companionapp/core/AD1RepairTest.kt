package com.companionapp.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.LocalTime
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
 * Round 4, A-D1 (A3 + A7): editing a person without losing work.
 * Permanent regressions for audit probes P2, P3, P4 and P15 plus the healthy controls.
 */
class AD1RepairTest {
    private val b = repoBehaviour()
    private val options = b.options
    private val content = b.weekContent
    private val work = options.getValue("work")
    private val bakerId = "work_baker"
    private val bakerText = work.byId(bakerId)!!.text
    private val interestsFile = options.getValue("interests")
    private val bakingId = "interests_making_baking"
    private val woodworkId = "interests_making_woodwork"

    private class TestEnv(
        val engine: CompanionEngine,
        val clock: FixedClock,
        val store: Store,
        val client: FakeClient,
    )

    private fun env(
        card: CharacterCard? = null,
        store: Store = InMemoryStore(),
        client: FakeClient = FakeClient { _, _ -> "{}" },
    ): TestEnv {
        val clock = FixedClock(0).also { it.time = it.at(LocalDate.of(2027, 1, 8), LocalTime.of(12, 0)) }
        val settings = UserSettings(selectiveContext = true, pacing = false, slipOneIn = 0.0,
            outreach = false, web = false, evolution = false, dailyCapUsd = 5.0)
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(11))
        if (card != null) e.saveCharacter(card)
        return TestEnv(e, clock, store, client)
    }

    @Test fun activityRemovalDefersDetachAndUndoRestoresIt() {
        val week = WeekPlan(listOf(WeekActivity("act_1", WeekKinds.JOB, "Tutor")))
        val card = CharacterCard(name = "Test", week = week)
        val h = env(card)
        val linked = WeekLinks().link("act_1", "block1").setMode("act_1", WeekKindsHours.REGULAR)
        WeekLinks.write(h.store, linked)
        val removed = WeekEdit.removalPreview(week, "act_1", linked).plan
        val (next, id) = WeekEdit.addActivity(removed, WeekKinds.STUDY, "College")
        assertTrue(id != "act_1")
        assertEquals(linked, WeekLinks.read(h.store))
        val change = checkNotNull(h.engine.evolution.saveCardAndRoutine(card.copy(week = next), null))
        assertEquals(WeekLinks(), WeekLinks.read(h.store))
        assertTrue(h.engine.evolution.undo(change.id))
        assertEquals(linked, WeekLinks.read(h.store))
    }

    private fun user(text: String) = listOf(Message(role = Role.USER, text = text, createdAt = 1))

    // ---- P2 / D9: Send at the UI and engine boundary ----

    @Test fun p2BlankSendsAreRejectedRepeatedTextIsKeptAndComposerRevisionIsConsumedOnce() {
        val t = env(CharacterCard(name = "Mira", userName = "Alex"))
        val e = t.engine
        val first = e.receiveUserMessage("real message")
        assertTrue(first > 0)
        val dueAfterFirst = e.dueAt()
        val rowsAfterFirst = t.store.messagesAfter(0L).size

        // Direct blank sends leave no row and no due time (the P2 reproduction).
        assertEquals(0L, e.receiveUserMessage(""), "blank text never submits")
        assertEquals(0L, e.receiveUserMessage("   \n\t "))
        assertEquals(rowsAfterFirst, t.store.messagesAfter(0L).size, "no blank USER row is stored")
        assertEquals(dueAfterFirst, e.dueAt(), "a blank send never changes the due time")

        // Legitimate repeated text is stored every time: no deduplication.
        e.receiveUserMessage("ok")
        e.receiveUserMessage("ok")
        assertEquals(listOf("real message", "ok", "ok"),
            t.store.messagesAfter(0L).filter { it.role == Role.USER }.map { it.text })

        // A photo with no caption is a valid image message; a blank path is refused.
        val imageId = e.receiveUserImage("photo-1.jpg", "")
        assertTrue(imageId > 0)
        assertEquals(Message.KIND_IMAGE, t.store.messagesAfter(0L).last().kind)
        val countBefore = t.store.messagesAfter(0L).size
        assertEquals(0L, e.receiveUserImage("", "caption"))
        assertEquals(countBefore, t.store.messagesAfter(0L).size)

        // UI composer: a rapid second tap gets no ticket; a message typed during completion survives.
        val composer = ComposerState()
        assertNull(composer.consume(), "a blank composer never submits")
        composer.type("hello")
        val ticket = assertNotNull(composer.consume())
        assertEquals("hello", ticket.text)
        assertNull(composer.consume(), "the same revision cannot be consumed twice")
        assertEquals("", composer.text, "the composer clears at once")
        assertTrue(composer.completionMayClearDraft(ticket))
        composer.type("a newer message")
        assertFalse(composer.completionMayClearDraft(ticket), "a late completion never clears newer text")
        assertEquals("a newer message", composer.text)
        val second = assertNotNull(composer.consume())
        assertEquals("a newer message", second.text)

        // Photo send: one ticket, and the second tap cannot resubmit the cleared photo.
        val photoComposer = ComposerState()
        photoComposer.attachPhoto("photo-2.jpg")
        val photoTicket = assertNotNull(photoComposer.consume())
        assertEquals("photo-2.jpg", photoTicket.photoPath)
        assertNull(photoComposer.consume())

        // Two genuine identical messages from the UI path as well.
        val repeated = ComposerState()
        repeated.type("same words")
        val one = assertNotNull(repeated.consume())
        repeated.type("same words")
        val two = assertNotNull(repeated.consume())
        assertEquals("same words", one.text)
        assertEquals("same words", two.text)
        assertTrue(two.revision > one.revision)
    }

    // ---- P3 / D10: different-person import clears old draft provenance only after success ----

    @Test fun p3DifferentPersonReplacementClearsOldLedgersDraftsAndComposerOnlyAfterSuccess() {
        val backing = InMemoryStore()
        val failCard = java.util.concurrent.atomic.AtomicBoolean(false)
        val store = object : Store by backing {
            override fun put(key: String, value: String?) {
                if (failCard.get() && key == CompanionEngine.KEY_CHARACTER) throw IllegalStateException("disk full")
                backing.put(key, value)
            }
        }
        val t = env(CharacterCard(name = "Mira", replyPace = "steady"), store = store)
        val mira = LinkState.ensurePerson(store)
        fun seedOldPerson() {
            TagEffects.write(store, TagLedger(keys = mapOf("replyPace" to TagEffectState("steady", "quick"))))
            ConflictLedger.keep(store, "note_and_pick|work:pick:work_baker|They no longer run it.")
            WhoDraftStore.write(store, WhoDraft("local", "visit-1", 2, "{}", "{}"))
            PickerNavigation.write(store, PickerNavigation(field = "work", query = "bak", searchPage = 2))
            store.put(ComposerState.KEY_DRAFT, "unsent old person message")
        }
        seedOldPerson()

        // A failed replacement rolls back atomically: the old person keeps all of its state (P3 control).
        failCard.set(true)
        val failed = runCatching {
            store.transaction {
                check(t.engine.saveCharacter(CharacterCard(name = "Noor", replyPace = "steady"))) { "refused" }
                LinkState.replaceForNewPerson(store)
            }
        }
        assertTrue(failed.isFailure)
        assertEquals(mira, LinkState.person(store), "the old person identity is untouched")
        assertEquals("Mira", t.engine.character().name)
        assertNotNull(TagEffects.read(store).keys["replyPace"], "old tag ledger survives a failed replacement")
        assertEquals(1, ConflictLedger.read(store).size)
        assertNotNull(WhoDraftStore.read(store, "local"))
        assertEquals("unsent old person message", store.get(ComposerState.KEY_DRAFT))

        // Successful replacement clears old tag rollback history, previews and pending writes.
        failCard.set(false)
        store.transaction {
            check(t.engine.saveCharacter(CharacterCard(name = "Noor", replyPace = "steady")))
            LinkState.replaceForNewPerson(store)
        }
        assertNotEquals(mira, LinkState.person(store), "a different person gets a fresh identity")
        assertEquals("Noor", t.engine.character().name)
        assertTrue(TagEffects.read(store).keys.isEmpty(), "old tag provenance is cleared")
        assertTrue(ConflictLedger.read(store).isEmpty(), "kept conflicts belong to the old person")
        assertNull(WhoDraftStore.read(store, "local"), "old editing draft gone")
        assertEquals(PickerNavigation(field = "work"), PickerNavigation.read(store, "work"), "picker nav reset")
        assertNull(store.get(ComposerState.KEY_DRAFT), "old unsent composer text gone")

        // A rename of the same person keeps its own tag ledger and identity (no reset is triggered).
        val renameStore = InMemoryStore()
        val renameEnv = env(CharacterCard(name = "Mira"), store = renameStore)
        val keptPerson = LinkState.ensurePerson(renameStore)
        TagEffects.write(renameStore, TagLedger(keys = mapOf("replyPace" to TagEffectState("steady", "quick"))))
        renameEnv.engine.saveCharacter(CharacterCard(name = "Mira Sen"))
        assertEquals(keptPerson, LinkState.person(renameStore))
        assertNotNull(TagEffects.read(renameStore).keys["replyPace"], "same-person rename keeps its ledger")
    }

    // ---- P4 / D4: conflict isolation across every active path ----

    @Test fun p4DisputedNoteAndPickAreInactiveEverywhereUntilAnExplicitResolution() {
        val card = CharacterCard(name = "Mira", userName = "Alex",
            work = "They no longer run the early shift at a neighbourhood bakery.",
            home = "They live in Pune with two flatmates.",
            picks = mapOf("work" to listOf(bakerId), "interests" to listOf(bakingId)))
        val conflict = Facts.contradictions(card, options, content).single { it.kind == "note_and_pick" }
        assertEquals("work", conflict.field)
        assertTrue(bakerId in conflict.a, "the pick side names the conflicting choice: ${conflict.a}")
        assertTrue("no longer" in conflict.b)

        // Both disputed claims stay in the card and facts, but neither is active.
        val facts = Facts.fieldFacts(card, "work", options, content)
        assertEquals(2, facts.size)
        assertTrue(facts.all { it.conflicted && !it.active }, facts.toString())
        assertTrue(facts.any { it.text == bakerText } && facts.any { "no longer" in it.text })
        // Unrelated facts still work.
        assertTrue(Facts.fieldFacts(card, "interests", options, content).filter { it.active }
            .any { it.sourceId == "interests:pick:$bakingId" })
        assertTrue(Facts.fieldFacts(card, "home", options, content).filter { it.active }
            .any { "Pune" in it.text })

        // Prompts, generation, profile, export and Sync exclude both disputed claims.
        val ctx = suggestContext(card, b.tags.tags, emptyList(), emptyList(), options, content)
        assertFalse(bakerText in ctx || "no longer" in ctx, ctx)
        assertTrue("Pune" in ctx, ctx)
        val sel = SelectiveContext.select(card, ReadResult(topics = listOf("bakery", "shift"), query = "bakery shift"),
            user("how is the bakery shift going?"), emptyList(), options = options, weekContent = content)
        assertFalse(bakerText in sel.card || "no longer" in sel.card, sel.card)
        val source = Facts.profileSource(card, options, content)
        assertFalse(bakerText in source || "no longer" in source, source)
        val exported = CardExport.toV2(card, options = options, weekContent = content)
        val description = lenientJson.parseToJsonElement(exported).jsonObject["data"]!!.jsonObject["description"]!!
            .jsonPrimitive.content
        assertFalse(bakerText in description || "no longer" in description, description)
        assertTrue(card.work in exported && bakerId in exported,
            "the original card data stays lossless in the backup extension")
        val bridgeStore = InMemoryStore()
        val bridgeEnv = env(card = card, store = bridgeStore)
        val bridge = IntimacyBridge(bridgeStore, bridgeEnv.clock, { UserSettings(intimacyModule = true) },
            options = { options }, weekContent = { content })
        val sync = bridge.snapshotJson()
        assertFalse(bakerText in sync || "no longer" in sync, "normal Sync excludes disputed facts")
        assertFalse(bakerText in bridgeEnv.engine.suggestContext(card))
        // Companion 2 forward Sync excludes both claims from its fields and facts too.
        val linkStore = InMemoryStore()
        val linkEnv = env(card = card, store = linkStore)
        linkEnv.engine.saveCharacter(card)
        val grant = LinkGrant("g1", "p1", 3L, true, 1L)
        val built = assertIs<LinkSnapshot.BuildResult.Ok>(LinkSnapshot.build(linkStore, { card }, options, content,
            emptyList(), "p1", grant, "t1", 1, 1_700_000_000_000L)).built
        val wire = String(built.bytes, Charsets.UTF_8)
        assertFalse(bakerText in wire || "no longer" in wire, "forward Sync excludes disputed fields and facts")
        assertTrue("Pune" in wire, wire.take(500))

        // "Keep as written" is explicit, durable and restores both only because the owner kept both.
        ConflictLedger.keep(bridgeStore, Facts.conflictKey(conflict))
        val keptFacts = Facts.fieldFacts(card, "work", options, content,
            keptConflicts = ConflictLedger.read(bridgeStore))
        assertTrue(keptFacts.all { it.active && !it.conflicted }, keptFacts.toString())
        val keptCtx = bridgeEnv.engine.suggestContext(card)
        assertTrue(bakerText in keptCtx && "no longer" in keptCtx, "kept conflict reaches active context")

        // The explicit resolutions remove one side and make the survivor active again.
        val useWords = Facts.removePick(card, "work", bakerId)
        assertTrue(Facts.contradictions(useWords, options, content).none { it.kind == "note_and_pick" })
        assertTrue(Facts.fieldFacts(useWords, "work", options, content).single().active)
        val useChoice = Facts.archiveNote(card, "work", conflict.b)
        assertTrue(Facts.contradictions(useChoice, options, content).none { it.kind == "note_and_pick" })
        assertTrue(Facts.fieldFacts(useChoice, "work", options, content).single { it.active }.text.isNotBlank())
        val edited = Facts.replaceNote(card, "work", conflict.b,
            "They still run the early shift at a neighbourhood bakery.")
        assertTrue(Facts.contradictions(edited, options, content).none { it.kind == "note_and_pick" })
        assertTrue(Facts.fieldFacts(edited, "work", options, content).any { it.active })

        // Different times or subjects are not contradictions.
        val differentTime = CharacterCard(name = "Mira",
            work = "They no longer work the evening shift at the neighbourhood bakery.",
            picks = mapOf("work" to listOf(bakerId)))
        assertTrue(Facts.contradictions(differentTime, options, content).none { it.kind == "note_and_pick" })
        val differentSubject = CharacterCard(name = "Mira", work = "They used to live by the sea.",
            picks = mapOf("work" to listOf(bakerId)))
        assertTrue(Facts.contradictions(differentSubject, options, content).none { it.kind == "note_and_pick" })

        // A life wipe clears the kept-conflict ledger too.
        DataWiper.wipe(bridgeStore, DataWiper.LIFE)
        assertTrue(ConflictLedger.read(bridgeStore).isEmpty())
    }

    // ---- P15 / D14: stale generated prose stays separate from authored notes ----

    @Test fun p15StaleGeneratedProseIsRecoverableSeparatelyAndNeverAuthoredNotesOrActive() {
        val card = CharacterCard(name = "Mira", interests = "Generated stale paragraph.",
            picks = mapOf("interests" to listOf(bakingId)),
            fieldDrafts = mapOf("interests" to FieldDraft(listOf(woodworkId), "old", false)))
        assertEquals(DraftState.STALE, Facts.draftState(card, "interests", options, content))
        assertTrue(Facts.notes(card, "interests", options, content).isEmpty(),
            "stale generated prose is never presented as the owner's own words")
        assertEquals("Generated stale paragraph.", Facts.generatedDraft(card, "interests", options, content),
            "the recoverable generated draft is kept separately")
        val facts = Facts.fieldFacts(card, "interests", options, content)
        assertFalse(facts.any { it.text == "Generated stale paragraph." && it.active })
        assertTrue(facts.filter { it.active }.any { it.sourceId == "interests:pick:$bakingId" })
        val ctx = suggestContext(card, b.tags.tags, emptyList(), emptyList(), options, content)
        assertFalse("Generated stale paragraph." in ctx, ctx)
        val sel = SelectiveContext.select(card, ReadResult(topics = listOf("baking"), query = "baking"),
            user("do you still bake bread?"), emptyList(), options = options, weekContent = content)
        assertFalse("Generated stale paragraph." in sel.card, sel.card)
        assertFalse("Generated stale paragraph." in Facts.profileSource(card, options, content))
        val exported = CardExport.toV2(card, options = options, weekContent = content)
        val description = lenientJson.parseToJsonElement(exported).jsonObject["data"]!!.jsonObject["description"]!!
            .jsonPrimitive.content
        assertFalse("Generated stale paragraph." in description, description)
        assertTrue("Generated stale paragraph." in exported, "the original card stays recoverable in the extension")

        // Keeping it as own words makes it an authored, active note explicitly.
        val asWords = Facts.keepAsOwnWords(card, "interests")
        assertEquals(DraftState.NONE, Facts.draftState(asWords, "interests", options, content))
        assertTrue(Facts.notes(asWords, "interests", options, content).contains("Generated stale paragraph."))
        assertTrue(Facts.fieldFacts(asWords, "interests", options, content).filter { it.active }
            .any { it.text == "Generated stale paragraph." })
        assertNull(Facts.generatedDraft(asWords, "interests", options, content))

        // A current generated draft is a presentation of the picks, not an authored note either.
        val current = Facts.acceptDraft(CharacterCard(name = "Mira", picks = mapOf("interests" to listOf(bakingId))),
            "interests", "They bake on weekends.", listOf(bakingId), options, content)
        assertEquals(DraftState.CURRENT, Facts.draftState(current, "interests", options, content))
        assertTrue(Facts.notes(current, "interests", options, content).isEmpty())
        assertEquals("They bake on weekends.", Facts.generatedDraft(current, "interests", options, content))
        assertTrue(Facts.fieldFacts(current, "interests", options, content).filter { it.active }
            .all { it.origin != FactOrigin.NOTE })
    }
}
