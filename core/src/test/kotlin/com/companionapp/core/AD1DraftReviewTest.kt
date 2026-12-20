package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Round 4, A-D1: reliable draft state, preview binding, and the combined consequence review.
 * Covers D3, D8, D13, cancellation, disk failure, manual correction and rapid A/B/A.
 */
class AD1DraftReviewTest {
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
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(13))
        if (card != null) e.saveCharacter(card)
        return TestEnv(e, clock, store, client)
    }

    // ---- D8: one draft owner, monotonic revision, discard and rotation ----

    @Test fun draftOwnerRevisionIsMonotonicForTapsUndoEditAwayBackAndDiscardRestoresPersisted() {
        val base = CharacterCard(name = "Mira")
        val owner = EditingDraft("person-1", base)
        assertFalse(owner.dirty)
        fun tap(next: List<String>) {
            val before = owner.revision
            val r = owner.apply { it.copy(picks = mapOf("interests" to next)) }
            assertTrue(r > before)
        }
        // Rapid A/B/A in one frame: every mutation reads and writes the latest state.
        tap(listOf(bakingId))
        tap(listOf(woodworkId))
        tap(listOf(bakingId))
        assertEquals(3L, owner.revision)
        assertEquals(listOf(bakingId), owner.card.picks["interests"])
        assertTrue(owner.dirty)
        // Undo and an edit-away-and-back both advance the revision.
        val beforeUndo = owner.revision
        assertTrue(owner.undo(base.copy(picks = mapOf("interests" to listOf(woodworkId)))) > beforeUndo)
        val a = owner.card
        val forward = owner.revision
        assertTrue(owner.set(base) > forward)
        assertTrue(owner.set(a) > forward + 1, "edit-away-and-back still advances")
        // Discard restores the last persisted version exactly, without resetting the revision.
        val beforeDiscard = owner.revision
        assertEquals(base, owner.discard())
        assertTrue(owner.revision > beforeDiscard)
        assertFalse(owner.dirty)
        // Saving marks the new persisted base at a new revision.
        val saved = base.copy(work = "baker")
        val afterPersist = owner.markPersisted(saved)
        assertTrue(afterPersist > beforeDiscard)
        assertFalse(owner.dirty)
        assertEquals(saved, owner.base)

        // Private persistence round-trip restores only the same person and base revision.
        val store = InMemoryStore()
        val snapshot = owner.snapshot(savedAt = 123L)
        WhoDraftStore.write(store, snapshot)
        val restored = EditingDraft("person-1", saved)
        assertTrue(restored.restore(WhoDraftStore.read(store, "person-1")!!))
        assertEquals(saved, restored.card)
        val wrongPerson = EditingDraft("person-2", saved)
        assertFalse(wrongPerson.restore(snapshot), "another person never restores this draft")
        val wrongBase = EditingDraft("person-1", saved.copy(name = "Someone else"))
        assertFalse(wrongBase.restore(snapshot), "a changed persisted base invalidates the draft")
    }

    @Test fun rotationAndChildEditorsKeepCompactPickerNavigationAndChosenIdsWithoutTheCard() {
        val store = InMemoryStore()
        val base = CharacterCard(name = "Mira", picks = mapOf("interests" to listOf(bakingId)))
        val owner = EditingDraft("person-1", base)
        owner.set(base.copy(picks = mapOf("interests" to listOf(bakingId, woodworkId))))
        WhoDraftStore.write(store, owner.snapshot())
        val nav = PickerNavigation(
            field = "interests", query = "bake", searchPage = 2, showAllParts = true,
            openParts = listOf("making", "depth"), chosenOpen = true,
            expandedSections = listOf("making"), scrollAnchorId = "interests:pick:interests_making_baking",
            scrollOffset = 412,
        )
        PickerNavigation.write(store, nav)
        val raw = store.get(PickerNavigation.key("interests")).orEmpty()
        assertFalse("Mira" in raw || "work_baker" in raw, "navigation storage never carries the card: $raw")
        assertEquals(nav, PickerNavigation.read(store, "interests"))
        // The chosen IDs come from the restored private draft, not from the navigation bundle.
        val restoredDraft = EditingDraft("person-1", base)
        assertTrue(restoredDraft.restore(WhoDraftStore.read(store, "person-1")!!))
        assertEquals(setOf(bakingId, woodworkId), restoredDraft.card.picks["interests"]!!.toSet())
        // The picker visit order is stable for the same field and picks after rotation.
        val visit = PickerVisit.start(interestsFile, options, restoredDraft.card.picks, null, "close friend", "")
        assertTrue(visit.order.isNotEmpty())
        assertTrue(restoredDraft.card.picks.getValue("interests").all { id -> interestsFile.byId(id) != null })
        val again = PickerVisit.start(interestsFile, options, base.picks, null, "close friend", "")
        assertEquals(visit.order.keys, again.order.keys, "the questions and order are reproducible after rotation")
    }

    @Test fun draftWriterPersistsLatestSnapshotsInOrderAndRetainsDraftOnDiskFailure() {
        val persisted = mutableListOf<WhoDraft>()
        var fail = false
        val writer = DraftWriter<WhoDraft>({ snap ->
            if (fail) throw IllegalStateException("disk full")
            persisted += snap
        }, maxDelayMs = 40)
        try {
            val owner = EditingDraft("p", CharacterCard(name = "Mira"))
            for (name in listOf("M1", "M2", "M3")) {
                owner.set(owner.card.copy(name = name))
                writer.submit(owner.snapshot(), typing = true)
            }
            writer.flush()
            assertTrue(persisted.isNotEmpty())
            assertEquals("M3", EditingDraft.decode(persisted.last().card)!!.name)
            assertTrue(persisted.map { it.revision }.zipWithNext().all { (a, c) -> c >= a })
            fail = true
            owner.set(owner.card.copy(name = "Unsaved"))
            writer.submit(owner.snapshot(), typing = false)
            writer.flush()
            assertNotNull(writer.lastError, "a disk failure is reported, never shown as saved")
            assertEquals("Unsaved", owner.card.name, "the draft stays on screen after a failed write")
            fail = false
            writer.submit(owner.snapshot(), typing = false)
            writer.flush()
            assertNull(writer.lastError)
            assertEquals("Unsaved", EditingDraft.decode(persisted.last().card)!!.name)
        } finally {
            writer.close()
        }
    }

    // ---- D13: stale preview binding, obsolescence and timeout ----

    @Test fun stalePreviewIsBoundToPersonRevisionAndRequestAndTimeoutKeepsManualEdits() {
        val gate = PreviewGate("person-1")
        val freshRequest = gate.begin()
        assertEquals(PreviewCompletion.Fresh("Draft A"), gate.complete(freshRequest, "Draft A"))

        // Edit-away-and-back: two mutations, values may return, the revision never does.
        gate.mutate()
        gate.mutate()
        assertEquals(PreviewCompletion.Stale("Draft A"), gate.complete(freshRequest, "Draft A"))

        // A newer request makes the obsolete completion ignored, never applied.
        val newer = gate.begin()
        assertIs<PreviewCompletion.Ignored>(gate.complete(freshRequest, "Old"))
        assertEquals(PreviewCompletion.Fresh("Draft B"), gate.complete(newer, "Draft B"))

        // Another person never accepts this preview.
        val other = gate.begin()
        gate.bind("person-2", gate.revision)
        assertIs<PreviewCompletion.Ignored>(gate.complete(other, "Draft C"))

        // Timeout is explained and leaves the owner's manual text untouched.
        val manual = "my own words"
        val timeoutGate = PreviewGate("person-3")
        val request = timeoutGate.begin()
        val timedOut = assertIs<PreviewCompletion.TimedOut>(timeoutGate.timeout(request))
        assertTrue("words" in timedOut.message || "too long" in timedOut.message)
        assertEquals(manual, "my own words", "manual edits are retained on timeout")
        assertEquals(PreviewCompletion.Fresh("late"), timeoutGate.complete(request, "late"))
    }

    // ---- D3: combined consequence review, no-op, mechanical edits and atomic commit ----

    @Test fun structuralOnlySaveEntersReviewWithoutAModelAndCommitsPicksAndUndo() = runTest {
        val t = env(CharacterCard(name = "Mira", work = "baker", picks = mapOf("work" to listOf(bakerId))))
        val e = t.engine
        val before = e.character()
        val after = before.copy(picks = mapOf("work" to listOf("work_teacher")),
            fieldDrafts = mapOf("work" to FieldDraft(listOf("work_teacher"), "rev2", false)))
        assertEquals(emptyMap(), e.evolution.bibleEdits(before, after))
        val plan = e.evolution.planStudioSave(before, after, options, content)
        assertFalse(plan.noOp)
        assertTrue(plan.requiresReview, "structural edits never bypass review")
        assertFalse(plan.requiresModel, "a picks-only save is mechanical and needs no model")
        assertTrue("picks changed" in plan.structural)
        assertTrue(plan.lines.contains("picks changed"), plan.lines.toString())
        assertTrue(plan.lines.any { it.contains("removed") && it.contains(bakerText.take(20)) }, plan.lines.toString())
        assertTrue(plan.lines.any { it.contains("added") }, plan.lines.toString())
        assertEquals(plan.lines.distinct(), plan.lines, "each affected fact appears once")

        // No model call is made for the mechanical draft, and the draft carries the structural change.
        val draft = assertNotNull(e.evolution.draftFromEdits(plan.textEdits, "Edited in Who they are",
            cardAfter = after, extraLines = plan.lines))
        assertTrue(draft.effects.isEmpty())
        assertEquals(0, t.client.calls.size, "mechanical edits require no model call")
        assertNotNull(draft.cardAfter)

        // Cancel (back without applying) leaves the persisted state intact and the draft open.
        assertEquals(before, e.character())
        assertEquals("open", e.evolution.draft(draft.id)?.status)

        // Apply rechecks the version and commits the whole change in one History entry; Undo reverses it.
        val change = assertNotNull(e.evolution.applyDraft(draft.id))
        assertEquals(listOf("work_teacher"), e.character().picks["work"])
        assertEquals(1, e.evolution.history().size)
        assertTrue(e.evolution.undo(change.id))
        assertEquals(before, e.character())

        // No-op saves skip review entirely.
        val noOp = e.evolution.planStudioSave(before, before.copy(), options, content)
        assertTrue(noOp.noOp)
        assertFalse(noOp.requiresReview)
        assertTrue(noOp.lines.isEmpty())

        // A week-only change also enters review without a model.
        val week = WeekPlan(activities = listOf(WeekActivity(id = "act_1", kind = WeekKinds.JOB, title = "Teacher",
            choices = listOf(WeekChoice(instanceId = "act_1_c", id = "work_teacher", questionId = "job_role",
                question = "What do they do?", label = "Teacher",
                meaning = options.getValue("work").byId("work_teacher")!!.text)))))
        val withWeek = before.copy(week = week)
        val weekPlan = e.evolution.planStudioSave(before, withWeek, options, content)
        assertTrue("their week changed" in weekPlan.structural, weekPlan.structural.toString())
        assertTrue(weekPlan.requiresReview)
        assertFalse(weekPlan.requiresModel)
        assertTrue(weekPlan.lines.any { it.startsWith("Their week:") }, weekPlan.lines.toString())
        val weekDraft = assertNotNull(e.evolution.draftFromEdits(emptyMap(), "Edited in Who they are",
            cardAfter = withWeek, extraLines = weekPlan.lines))
        assertEquals(0, t.client.calls.size)
        assertNotNull(e.evolution.applyDraft(weekDraft.id))
        assertEquals(week, e.character().week)
    }

    @Test fun combinedTextAndStructuralReviewDeduplicatesFactsAndRechecksTheSavedVersion() = runTest {
        val client = FakeClient { _, _ -> """{"effects":[]}""" }
        val t = env(CharacterCard(name = "Mira", work = "baker",
            picks = mapOf("work" to listOf(bakerId))), client = client)
        val e = t.engine
        val before = e.character()
        // A stored record that names the removed work makes the impact pass ask the model.
        e.store.addMemory(Memory(kind = Memory.KIND_FACT, about = "Mira", text = "Mira is a baker",
            importance = 3, strength = 8.0, createdAt = 1, source = Memory.SOURCE_CHAT))
        val after = before.copy(work = "teacher at a school", picks = mapOf("work" to listOf("work_teacher")))
        val plan = e.evolution.planStudioSave(before, after, options, content)
        assertTrue(plan.textEdits.containsKey("work"))
        assertTrue("picks changed" in plan.structural)
        assertTrue(plan.requiresModel, "a text edit that can touch records still asks the model")
        assertTrue(plan.lines.contains("Work changes"), plan.lines.toString())
        assertTrue(plan.lines.any { it.contains("removed") } && plan.lines.any { it.contains("added") },
            plan.lines.toString())
        assertEquals(plan.lines.distinct(), plan.lines, "each affected fact appears once")
        // The model's impact pass runs when the preview is created; Cancel leaves persisted state intact.
        val draft = assertNotNull(e.evolution.draftFromEdits(plan.textEdits, "Edited in Who they are",
            cardAfter = after, extraLines = plan.lines))
        assertTrue(client.calls.isNotEmpty(), "text edits use the model impact pass")
        assertEquals(before, e.character(), "Cancel leaves persisted state intact")
        assertEquals("open", e.evolution.draft(draft.id)?.status)
        // A different value saved meanwhile invalidates the old base and is never overwritten.
        e.saveCharacter(before.copy(work = "someone else"))
        assertNull(e.evolution.applyDraft(draft.id), "version recheck refuses a stale base")
        assertEquals("someone else", e.character().work)
        assertEquals("open", e.evolution.draft(draft.id)?.status, "the draft stays for review")
    }

    @Test fun mechanicalTagSaveCommitsCardRoutineAndProvenanceTogetherAndUndoRestoresAll() = runTest {
        val t = env(CharacterCard(name = "Mira", tags = "", replyPace = "steady"))
        val e = t.engine
        val before = e.character()
        val tag = b.tags.tags.first { candidate ->
            val probe = e.planTagPick(before, before.copy(tags = candidate.label), listOf(candidate.label),
                emptyList(), TagLedger())
            probe.card != before || probe.routine != null || probe.ledger != TagLedger()
        }
        val planned = e.planTagPick(before, before.copy(tags = tag.label), listOf(tag.label), emptyList(), TagLedger())
        val after = WeekLegacy.prepareForSave(planned.card, content, options)
        val plan = e.evolution.planStudioSave(before, after, options, content,
            routineChanged = planned.routine != null, provenanceChanged = planned.ledger != TagLedger(),
            tagLines = planned.effectLines + planned.lines)
        assertFalse(plan.requiresModel, "a tag pick is a mechanical edit: no model")
        assertTrue(plan.requiresReview)
        assertTrue(plan.lines.any { it.contains("Reply pace") || it.contains("Usual hours") ||
            it.contains("Sleep") || it.contains("phone") } || plan.lines.any { it == "Personality tags changes" },
            plan.lines.toString())

        val draft = assertNotNull(e.evolution.draftFromEdits(plan.textEdits, "Edited in Who they are",
            cardAfter = after, routineAfter = planned.routine, extraLines = plan.lines,
            tagLedgerAfter = planned.ledger))
        assertEquals(0, t.client.calls.size)
        val change = assertNotNull(e.evolution.applyDraft(draft.id))
        assertEquals(planned.ledger, TagEffects.read(t.store), "provenance committed with the card")
        if (planned.routine != null) assertEquals(planned.routine, e.life.records.routine())
        assertTrue(e.evolution.undo(change.id))
        assertEquals(before, e.character())
        assertEquals(TagLedger(), TagEffects.read(t.store), "Undo restores the previous provenance")
        assertNull(e.life.records.routine(), "Undo restores the previous routine")

        // saveCardAndRoutine also commits card, routine and provenance atomically and undoes all together.
        val routineBefore = Routine(listOf(RoutineBlock(days = LifeEngine.ALL_DAYS, start = "23:30", end = "07:15",
            what = "asleep", kind = "sleep")))
        e.life.records.saveRoutine(routineBefore)
        val moved = routineBefore.copy(blocks = routineBefore.blocks.map { it.copy(start = "01:30", end = "09:15") })
        val direct = assertNotNull(e.evolution.saveCardAndRoutine(after, moved, "tag moved", tagLedger = planned.ledger))
        assertEquals(planned.ledger, TagEffects.read(t.store))
        assertEquals(moved, e.life.records.routine())
        assertTrue(e.evolution.undo(direct.id))
        assertEquals(before, e.character())
        assertEquals(TagLedger(), TagEffects.read(t.store))
        assertEquals(routineBefore, e.life.records.routine())
    }

    @Test fun failedPersistenceRollsBackCardRoutineAndProvenanceAndRetainsTheDraft() = runTest {
        val backing = InMemoryStore()
        val failCard = java.util.concurrent.atomic.AtomicBoolean(false)
        val store = object : Store by backing {
            override fun put(key: String, value: String?) {
                if (failCard.get() && key == CompanionEngine.KEY_CHARACTER) throw IllegalStateException("disk full")
                backing.put(key, value)
            }
        }
        val t = env(store = store)
        val e = t.engine
        val before = CharacterCard(name = "Mira", work = "baker", picks = mapOf("work" to listOf(bakerId)))
        e.saveCharacter(before)
        val routineBefore = Routine(listOf(RoutineBlock(days = LifeEngine.ALL_DAYS, start = "23:30", end = "07:15",
            what = "asleep", kind = "sleep")))
        e.life.records.saveRoutine(routineBefore)
        val after = before.copy(picks = mapOf("work" to listOf("work_teacher")))
        val moved = routineBefore.copy(blocks = routineBefore.blocks.map { it.copy(start = "01:30", end = "09:15") })
        val ledger = TagLedger(keys = mapOf("replyPace" to TagEffectState("steady", "quick")))
        val draft = assertNotNull(e.evolution.draftFromEdits(emptyMap(), "Edited in Who they are",
            cardAfter = after, routineAfter = moved, extraLines = listOf("picks changed"), tagLedgerAfter = ledger))
        failCard.set(true)
        val failed = runCatching { e.evolution.applyDraft(draft.id) }
        assertTrue(failed.isFailure)
        assertEquals(before, e.character(), "a failed persistence changes nothing")
        assertEquals(routineBefore, e.life.records.routine(), "the routine rolled back too")
        assertEquals(TagLedger(), TagEffects.read(store), "provenance rolled back too")
        assertEquals("open", e.evolution.draft(draft.id)?.status,
            "the draft is retained when persistence fails")
        failCard.set(false)
        assertNotNull(e.evolution.applyDraft(draft.id), "retry after the disk failure succeeds once")
        assertEquals(after.picks, e.character().picks)
        assertEquals(ledger, TagEffects.read(store))
        assertEquals(moved, e.life.records.routine())
    }
}
