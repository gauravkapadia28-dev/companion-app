package com.companionapp.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Round 4 follow-up: documented implementation gaps closed in A2, A4, A5a and A5b. */
class Round4GapClosureTest {
    private val zc = FixedClock(0)
    private val fri = LocalDate.of(2027, 1, 8)
    private fun at(d: LocalDate, h: Int, m: Int = 0) = zc.at(d, LocalTime.of(h, m))

    private fun engine(card: CharacterCard = CharacterCard(name = "Mira", userName = "Alex", city = "Pune")): CompanionEngine {
        val store = InMemoryStore()
        val clock = FixedClock(at(fri, 12))
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, evolution = false)
        val e = CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(3))
        e.saveCharacter(card)
        return e
    }

    @Test fun tagRemovalRestoresUsualHoursUnlessAManualEditIntervened() {
        val e = engine()
        val b = repoBehaviour()
        val shiftTag = b.tags.tags.first { tag -> tag.sets.containsKey("sleepShift") && (tag.sets["sleepShift"]?.content?.toIntOrNull() ?: 0) != 0 }
        val before = e.character()
        val routineBefore = Routine(listOf(RoutineBlock(days = LifeEngine.ALL_DAYS, start = "23:45", end = "07:30",
            what = "asleep", where = "home", phone = "asleep", kind = "sleep", jitterMinutes = 20)))
        e.life.records.saveRoutine(routineBefore)
        val added = e.planTagPick(before, before.copy(tags = shiftTag.label), listOf(shiftTag.label), emptyList(), TagLedger())
        assertNotNull(added.routine, "the shift moves the routine")
        assertTrue(added.ledger.routine.any { it.tag.equals(shiftTag.label, true) })
        assertTrue(added.card.schedule != before.schedule)
        e.life.records.saveRoutine(added.routine)
        e.saveCharacter(added.card)

        val removed = e.planTagPick(added.card, added.card.copy(tags = ""), emptyList(), listOf(shiftTag.label), added.ledger)
        assertTrue(removed.lines.any { it.contains("back to how they were before") }, removed.lines.toString())
        assertEquals(before.schedule, removed.card.schedule, "the seed hours return")
        assertEquals(routineBefore, removed.routine, "the routine returns exactly")
        assertTrue(removed.ledger.routine.isEmpty())

        // Now with a manual routine edit after the tag: hours stay as edited and the reason is explained.
        e.life.records.saveRoutine(added.routine)
        e.saveCharacter(added.card)
        val edited = added.routine!!.copy(blocks = added.routine.blocks.map { blk ->
            if (blk.kind == "sleep") blk.copy(start = shiftClock(blk.start, 15)) else blk
        })
        e.life.records.saveRoutine(edited)
        val afterManual = e.planTagPick(added.card, added.card.copy(tags = ""), emptyList(), listOf(shiftTag.label), added.ledger)
        assertTrue(afterManual.note.contains("edited after ${shiftTag.label}"), afterManual.note)
        assertEquals(added.card.schedule, afterManual.card.schedule, "a later manual edit stops the restore")
        assertNull(afterManual.routine, "no routine overwrite after a manual edit")
        assertTrue(afterManual.ledger.routine.isEmpty())
    }

    @Test fun lifeWipeClearsTheDraftTagLedgerAndResetClearsIdentity() {
        val e = engine()
        TagEffects.write(e.store, TagLedger(keys = mapOf("replyPace" to TagEffectState("steady", "quick"))))
        assertNotNull(e.store.get(TagEffects.KEY_LEDGER))
        DataWiper.wipe(e.store, DataWiper.LIFE)
        assertNull(e.store.get(TagEffects.KEY_LEDGER), "a life reset clears the draft tag ledger too")
        LinkState.ensurePerson(e.store)
        LinkSender.setAllowed(e.store, LinkStaging(java.nio.file.Files.createTempDirectory("gap-").toFile()), 1L, true, 1000)
        LinkState.resetIdentity(e.store)
        assertNull(LinkState.person(e.store))
        assertFalse(LinkState.allowed(e.store, 1L))
    }

    @Test fun draftWriterCoalescesTypingPersistsDiscreteInOrderAndFlushes() {
        val persisted = mutableListOf<String>()
        var fail = false
        val writer = DraftWriter<FirstRun.State>({ s ->
            if (fail) throw IllegalStateException("disk full")
            persisted += s.card.name
        }, maxDelayMs = 60)
        try {
            for (i in 1..5) writer.submit(FirstRun.State(step = 2, card = CharacterCard(name = "M$i")), typing = true)
            assertTrue(writer.awaitWrites(1, 2000), "typing is persisted within the coalescing window")
            assertEquals(listOf("M5"), persisted, "rapid typing coalesces to the newest draft")
            writer.submit(FirstRun.State(step = 2, card = CharacterCard(name = "Discrete1")), typing = false)
            writer.submit(FirstRun.State(step = 2, card = CharacterCard(name = "Discrete2")), typing = false)
            assertTrue(writer.awaitWrites(3, 2000))
            assertEquals(listOf("M5", "Discrete1", "Discrete2"), persisted, "discrete actions keep order off the caller thread")

            writer.submit(FirstRun.State(step = 2, card = CharacterCard(name = "Flushed")), typing = true)
            writer.flush()
            assertEquals("Flushed", persisted.last(), "flush persists the pending draft before navigation/Save")

            fail = true
            writer.submit(FirstRun.State(step = 2, card = CharacterCard(name = "Fail")), typing = false)
            writer.flush()
            assertNotNull(writer.lastError, "a failed write is reported, never shown as saved")
            fail = false
            writer.submit(FirstRun.State(step = 2, card = CharacterCard(name = "Recovered")), typing = false)
            writer.flush()
            assertNull(writer.lastError)
            assertEquals("Recovered", persisted.last())
        } finally {
            writer.close()
        }
    }

    @Test fun hairColourAllowsOneBaseColourWhileStreaksRootsAndGreyingCoexist() {
        val options = repoBehaviour().options
        val appearance = options.getValue("appearance")
        assertTrue(OptionRules.exclusive("appearance_hair_colour_black", "appearance_hair_colour_brown", options))
        assertFalse(OptionRules.exclusive("appearance_hair_colour_black", "appearance_hair_colour_silver_streak", options))
        assertFalse(OptionRules.exclusive("appearance_hair_colour_black", "appearance_hair_colour_bleached_ends", options))
        assertFalse(OptionRules.exclusive("appearance_hair_colour_silver_streak", "appearance_hair_colour_bleached_ends", options))
        val picked = setOf("appearance_hair_colour_black")
        val conflicts = OptionFit.conflicts(appearance, picked, allOptions = options)
        assertTrue(conflicts.any { it.option.id == "appearance_hair_colour_brown" && "appearance_hair_colour_black" in it.blocking })
        assertFalse(conflicts.any { it.option.id == "appearance_hair_colour_silver_streak" })
        val fitting = OptionFit.fitting(appearance, picked, allOptions = options).map { it.id }.toSet()
        assertFalse("appearance_hair_colour_brown" in fitting)
        assertTrue("appearance_hair_colour_silver_streak" in fitting)
    }

    @Test fun imagePromptBecomesOutdatedOnLooksChangeButIsNeverOverwritten() {
        val options = repoBehaviour().options
        val card = CharacterCard(name = "Mira", appearance = "Short dark hair").copy(
            imagePrompt = "A photo of one adult. Looks: Short dark hair. Scene: At home.",
        )
        val saved = card.copy(imagePromptSource = ImagePrompt.sourceFor(card, options))
        assertFalse(ImagePrompt.isOutdated(saved, options))
        val hairChanged = saved.copy(appearance = "Long copper hair", picks = mapOf("appearance" to listOf("appearance_hair_colour_copper")))
        assertTrue(ImagePrompt.isOutdated(hairChanged, options))
        assertEquals("A photo of one adult. Looks: Short dark hair. Scene: At home.", hairChanged.imagePrompt, "the saved prompt is kept as approved")
    }

    @Test fun conflictingNotesAndPicksAreFlaggedAndResolvedExplicitly() {
        val options = mapOf("interests" to OptionFile(
            field = "interests", status = OptionFile.STATUS_COMPLETE,
            parts = listOf(OptionPart(id = "main", label = "Interests")),
            options = listOf(OptionItem(id = "interest_ceramics", part = "main", label = "Ceramics", text = "Makes pottery.")),
        ))
        val card = CharacterCard(name = "Mira", interests = "No longer makes pottery. Loves music.",
            picks = mapOf("interests" to listOf("interest_ceramics")))
        val conflicts = Facts.contradictions(card, options)
        val noteAndPick = conflicts.firstOrNull { it.kind == "note_and_pick" }
        assertNotNull(noteAndPick)
        assertTrue(noteAndPick.b.contains("No longer makes pottery"))
        val archived = Facts.archiveNote(card, "interests", noteAndPick.b)
        assertEquals("Loves music.", archived.interests, "archiving removes only the conflicting sentence")
        assertEquals(card.picks, archived.picks, "the choice stays")
        val useWords = Facts.removePick(card, "interests", "interest_ceramics")
        assertEquals(emptyList(), useWords.picks["interests"], "Use my words removes the conflicting pick")
        assertTrue(useWords.interests.contains("No longer makes pottery"))
        val edited = Facts.replaceNote(card, "interests", noteAndPick.b, "Still enjoys pottery on weekends.")
        assertTrue(edited.interests.contains("Still enjoys pottery on weekends."))
        assertFalse(edited.interests.contains("No longer makes pottery"))

        val twoNotes = CharacterCard(name = "Mira", interests = "Used to love pottery every weekend. Actually pottery is too messy for weekends.")
        val noteNote = Facts.contradictions(twoNotes, emptyMap()).firstOrNull { it.kind == "note_and_note" }
        assertNotNull(noteNote, "a replacement-cue note sharing two content words with another note is flagged")
        assertTrue(Facts.sentences(twoNotes.interests).contains(noteNote.a))
        assertTrue(Facts.sentences(twoNotes.interests).contains(noteNote.b))
    }

    @Test fun pastEventLinkRemovalKeepsTheEventByDefaultAndNeverDeletesANamedPerson() {
        val e = engine()
        val life = e.life
        life.records.saveCast(CastMember(id = "c1", name = "Leela", relation = "friend"))
        val event = ShapingEvent(id = "se1", title = "Tutoring job", whatHappened = "Tutored at a centre",
            effectNow = "Enjoys explaining things", sourcePick = "biography_pick_tutor")
        e.shaping.save(event)
        assertEquals(listOf("se1"), e.shaping.linkedTo("biography_pick_tutor").map { it.id })
        // Default Keep historical event leaves the event in their past; removing the linked event touches no person.
        e.evolution.deleteShapingEvent("se1")
        assertTrue(e.shaping.linkedTo("biography_pick_tutor").isEmpty())
        assertEquals(listOf("Leela"), life.records.cast().map { it.name }, "a named person is never cascaded")
    }

    @Test fun aDifferentCardGetsAFreshLinkIdentityAndClearsOldState() {
        val e = engine()
        val old = LinkState.replaceForNewPerson(e.store)
        val oldGrant = LinkState.createGrant(e.store, 1, at(fri, 9))
        LinkState.allocateSequence(e.store, old)
        LinkState.saveReceipt(e.store, LinkReceipt(person = old, grant = oldGrant.id, transfer = "r1", fingerprint = "f"))
        val fresh = LinkState.replaceForNewPerson(e.store)
        assertNotEquals(old, fresh)
        assertEquals(fresh, LinkState.person(e.store))
        assertEquals(0L, LinkState.lastSequence(e.store, fresh))
        assertNull(LinkState.grant(e.store))
        assertNull(LinkState.receipt(e.store, oldGrant.id, "r1"))
        // A later save of the same person (rename) never issues a new id.
        LinkState.ensurePerson(e.store)
        assertEquals(fresh, LinkState.person(e.store))
    }

    @Test fun savedBlocksAreExactOwnerSetSessionsProtectedFromLegacyPaintOrder() {
        val e = engine()
        val life = e.life
        life.records.saveRoutine(Routine(listOf(
            RoutineBlock(id = "blk_1", days = "Fri", start = "10:00", end = "12:00", what = "studio session",
                kind = "study", jitterMinutes = 30, phone = "nearby"),
            RoutineBlock(days = "Fri", start = "11:00", end = "13:00", what = "lunch", kind = "meal", jitterMinutes = 0, phone = "free"),
        )))
        life.replanFrom(fri)
        val plan = life.ensureDay(fri)
        val studio = plan.blocks.first { it.what == "studio session" }
        assertEquals(at(fri, 10), studio.start, "a saved persistent block has zero jitter")
        assertEquals(at(fri, 12), studio.end)
        assertTrue(plan.blocks.filter { it.what == "lunch" }.all { it.end <= studio.start || it.start >= studio.end },
            "a legacy block painted first is clipped around the owner-set session, never the other way")
    }

    @Test fun illnessShowsRestingUnavailableAndPreservesTheNextNormalShift() {
        val e = engine()
        val life = e.life
        life.records.saveRoutine(Routine(listOf(RoutineBlock(id = "blk_1", days = LifeEngine.ALL_DAYS, start = "09:00", end = "17:00",
            what = "hospital shift", where = "hospital", kind = "work", jitterMinutes = 30, phone = "away"))))
        life.records.saveIllness(Illness(id = "i1", what = "flu", start = fri.toString(), end = fri.toString()))
        val sick = life.ensureDay(fri)
        assertTrue(sick.blocks.any { it.what == "resting at home, unwell" }, sick.blocks.map { it.what }.toString())
        assertTrue(sick.blocks.none { it.what.contains("working from home") }, "an in-person shift is never turned into remote work")
        val next = life.ensureDay(fri.plusDays(1))
        val normalShift = next.blocks.first { it.what == "hospital shift" }
        assertEquals(at(fri.plusDays(1), 9), normalShift.start, "the next normal shift is preserved at its exact time")
        assertEquals(at(fri.plusDays(1), 17), normalShift.end)
    }

    @Test fun timeZoneChangeInvalidatesFutureDatedPlansButNotMessageTimestamps() {
        var zone = ZoneId.of("Asia/Kolkata")
        var time = at(fri, 12)
        val clock = object : Clock({ zone }) { override fun now() = time }
        val store = InMemoryStore()
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, evolution = false)
        val e = CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(3))
        e.saveCharacter(CharacterCard(name = "Mira"))
        e.life.records.saveRoutine(Routine(listOf(RoutineBlock(id = "blk_1", days = LifeEngine.ALL_DAYS, start = "09:00", end = "17:00",
            what = "shift", kind = "work", jitterMinutes = 0))))
        val plan = DayPlan(fri.plusDays(1).toString(), listOf(PlanBlock(at(fri.plusDays(1), 9), at(fri.plusDays(1), 10), "kept plan", kind = "you")), "you")
        store.putRecord(LifeRecords.K_PLAN, plan.date, lenientJson.encodeToString(DayPlan.serializer(), plan))
        val sentAt = at(fri, 11)
        val msgId = store.addMessage(Message(role = Role.USER, text = "hi", createdAt = sentAt, deliverAt = sentAt))
        e.life.ensureDay(fri)
        assertEquals(plan.date, store.record(LifeRecords.K_PLAN, plan.date)?.let { lenientJson.decodeFromString(DayPlan.serializer(), it) }?.date)
        zone = ZoneId.of("America/New_York")
        e.life.ensureDay(fri)
        assertNull(store.record(LifeRecords.K_PLAN, plan.date), "future dated plans are invalidated on a time-zone change")
        assertEquals(sentAt, store.message(msgId)!!.deliverAt, "delivered message timestamps are never rewritten")
    }
}
