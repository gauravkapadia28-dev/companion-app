package com.companionapp.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Undo puts back only what still is as the change left it, and card saves commit with their History entry. */
class UndoKeepsNewerTest {
    private val clock = FixedClock(1_800_000_000_000L)

    private class FailingHistory(val backing: InMemoryStore = InMemoryStore()) : Store by backing {
        var fail = false
        override fun putRecord(kind: String, key: String, json: String?) {
            if (fail && kind == Evolution.K_CHANGE) error("History write failed")
            backing.putRecord(kind, key, json)
        }
    }

    private fun engine(store: Store = InMemoryStore(), reply: String = "{}"): CompanionEngine {
        val b = repoBehaviour()
        val s = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        return CompanionEngine(store, Router(FakeClient { _, _ -> reply }, store, { b }, { s }, clock), { b }, { s }, clock, Random(5))
            .also { it.saveCharacter(CharacterCard(name = "Mira", city = "York")) }
    }

    private fun hours(start: String) = Routine(listOf(RoutineBlock(days = "Mon", start = start, end = "17:00", what = "Work", kind = "work", id = "blk_1")))
    private fun ledger(value: String) = TagLedger(mapOf("replyPace" to TagEffectState(baseline = "steady", current = value)))
    private fun week(vararg ids: String) = WeekPlan(ids.map { WeekActivity(it, WeekKinds.JOB, "Job $it") })
    private fun links(vararg ids: String) = WeekLinks(ids.map { WeekRoutineLink(it, "id:$it") })

    /** Applies a draft whose one knock-on effect does [option] to memory [id]. */
    private fun memoryChange(e: CompanionEngine, id: Long, option: EffectOption, city: String): ChangeSet {
        val draft = ShapingDraft(id = "d$city", createdAt = clock.now(), request = city, summary = "", edits = mapOf("city" to city),
            before = mapOf("city" to e.character().city),
            effects = listOf(Effect(id = "e", target = "memory", targetId = id.toString(), what = "memory", current = "", options = listOf(option), chosen = 0, confirmed = true)))
        e.evolution.saveDraft(draft)
        return assertNotNull(e.evolution.applyDraft(draft.id))
    }

    @Test fun hoursAndTagSettingsEditedLaterSurviveUndo() {
        val e = engine()
        e.life.records.saveRoutine(hours("09:00"))
        TagEffects.write(e.store, ledger("steady"))
        val cs = assertNotNull(e.evolution.saveCardAndRoutine(e.character().copy(tags = "night owl"), hours("11:00"), tagLedger = ledger("slow")))
        e.life.applySchedule(hours("12:30"), WeekLinks())
        TagEffects.write(e.store, ledger("quick"))

        assertTrue(e.evolution.undoAlsoUndoes(cs.id).isEmpty())
        val result = e.evolution.undoWithResult(cs.id)

        assertTrue(result.undone)
        assertEquals("", e.character().tags)
        assertEquals(hours("12:30"), e.life.records.routine())
        assertEquals(ledger("quick"), TagEffects.read(e.store))
        val note = assertNotNull(HistoryText.skippedNote(result.skippedFields))
        assertTrue("Routine and hours" in note && "What their tags set" in note, note)
    }

    @Test fun undoingInOrderPutsEverythingBack() {
        val e = engine()
        e.life.records.saveRoutine(hours("09:00"))
        TagEffects.write(e.store, ledger("steady"))
        val a = assertNotNull(e.evolution.saveCardAndRoutine(e.character().copy(tags = "a"), hours("10:00"), tagLedger = ledger("slow")))
        val b = assertNotNull(e.evolution.saveCardAndRoutine(e.character().copy(tags = "b"), hours("11:00"), tagLedger = ledger("quick")))
        assertEquals(emptySet(), e.evolution.undoWithResult(b.id).skippedFields)
        assertEquals(hours("10:00"), e.life.records.routine())
        assertEquals(emptySet(), e.evolution.undoWithResult(a.id).skippedFields)
        assertEquals(hours("09:00"), e.life.records.routine())
        assertEquals(ledger("steady"), TagEffects.read(e.store))
    }

    @Test fun olderChangesWithoutAfterValuesStillRestoreRecords() {
        val e = engine()
        e.life.records.saveRoutine(hours("09:00"))
        val cs = assertNotNull(e.evolution.saveCardAndRoutine(e.character(), hours("10:00")))
        e.evolution.recordLinkChange(cs.copy(recordsAfter = emptyList()))
        e.life.records.saveRoutine(hours("12:00"))
        assertEquals(emptySet(), e.evolution.undoWithResult(cs.id).skippedFields)
        assertEquals(hours("09:00"), e.life.records.routine())
    }

    @Test fun aRewrittenMemoryEditedLaterSurvivesUndo() {
        val e = engine()
        val id = e.memory.addByYou("Lives in York", Memory.KIND_FACT, "Mira", 5)
        val cs = memoryChange(e, id, EffectOption("Rewrite", "replace", newText = "Lives in Bath"), "Bath")
        assertEquals("Lives in Bath", e.store.memory(id)?.text)
        e.memory.edit(id, "Lives near Bath", 5, pinned = true, neverForget = false)
        val result = e.evolution.undoWithResult(cs.id)
        assertEquals("Lives near Bath", e.store.memory(id)?.text)
        assertEquals(setOf(HistoryText.MEMORY), result.skippedFields)
        assertEquals("York", e.character().city)
    }

    @Test fun rewriteThenRemovalUndoInOrderKeepsTheSameMemory() {
        val e = engine()
        val id = e.memory.addByYou("Lives in York", Memory.KIND_FACT, "Mira", 5)
        e.memory.edit(id, "Lives in York", 5, pinned = true, neverForget = true)
        val a = memoryChange(e, id, EffectOption("Rewrite", "replace", newText = "Lives in Bath"), "Bath")
        clock.time += 1000
        val b = memoryChange(e, id, EffectOption("Remove", "remove"), "Leeds")
        assertNull(e.store.memory(id))
        assertEquals(emptySet(), e.evolution.undoWithResult(b.id).skippedFields)
        assertEquals("Lives in Bath", e.store.memory(id)?.text)
        assertEquals(emptySet(), e.evolution.undoWithResult(a.id).skippedFields)
        val back = assertNotNull(e.store.memory(id))
        assertEquals("Lives in York", back.text)
        assertTrue(back.pinned && back.neverForget)
    }

    @Test fun anAddedMemoryStaysOnceEditedPinnedOrConfirmedAgain() {
        val touches = mapOf<String, (CompanionEngine, Memory) -> Unit>(
            "edited" to { e, m -> e.memory.edit(m.id, "Reworded", m.importance, false, false) },
            "pinned" to { e, m -> e.memory.edit(m.id, m.text, m.importance, true, false) },
            "confirmed" to { e, m -> e.store.updateMemory(m.copy(mentions = m.mentions + 1)) },
            "recalled only" to { e, m -> e.store.updateMemory(m.copy(strength = m.strength + 1, lastUsedAt = m.lastUsedAt + 5)) },
        )
        for ((name, touch) in touches) {
            val e = engine()
            val cs = memoryChange(e, 999, EffectOption("Own it", "own_mistake"), "Bath")
            touch(e, assertNotNull(e.store.memory(cs.memoriesAdded.single())))
            val result = e.evolution.undoWithResult(cs.id)
            val stays = name != "recalled only"
            assertEquals(stays, e.store.memory(cs.memoriesAdded.single()) != null, name)
            assertEquals(if (stays) setOf(HistoryText.MEMORY) else emptySet(), result.skippedFields, name)
        }
    }

    @Test fun beingMentionedInChatDoesntBlockUndoOfAPerson() {
        val e = engine()
        e.life.records.saveCast(CastMember("c1", "Leela", "cousin"))
        val draft = ShapingDraft(id = "d", createdAt = 1, request = "x", summary = "", edits = mapOf("city" to "Bath"), before = mapOf("city" to "York"),
            effects = listOf(Effect(id = "e", target = "cast", targetId = "c1", what = "Leela", current = "",
                options = listOf(EffectOption("Rename", "replace", fields = mapOf("name" to "Lila"))), chosen = 0, confirmed = true)))
        e.evolution.saveDraft(draft)
        val cs = assertNotNull(e.evolution.applyDraft("d"))
        e.life.records.saveCast(e.life.records.cast().single().copy(lastMentioned = 77))
        assertEquals(emptySet(), e.evolution.undoWithResult(cs.id).skippedFields)
        assertEquals(CastMember("c1", "Leela", "cousin", lastMentioned = 77), e.life.records.cast().single())
    }

    @Test fun anActivityIdIsNotReusedAfterUndo() {
        val e = engine()
        assertNotNull(e.evolution.saveStudioEdit(e.character().copy(week = week("act_1"))))
        val added = assertNotNull(e.evolution.saveStudioEdit(e.character().copy(week = week("act_1", "act_2"))))
        assertTrue(e.evolution.undo(added))
        val (next, id) = WeekEdit.addActivity(WeekEdit.withReservedIds(e.store, checkNotNull(e.character().week)), WeekKinds.JOB, "New job")
        assertEquals("act_3", id)
        assertNotNull(e.evolution.saveStudioEdit(e.character().copy(week = next)))

        // Undoing back to no week at all doesn't start the numbers again either.
        val none = engine()
        val first = assertNotNull(none.evolution.saveStudioEdit(none.character().copy(week = week("act_4"))))
        assertTrue(none.evolution.undo(first))
        assertNull(none.character().week)
        assertEquals("act_5", WeekEdit.nextActivityId(WeekEdit.withReservedIds(none.store, WeekPlan())))
        // A link left from before the counters existed still holds its number.
        WeekLinks.write(none.store, links("act_9"))
        assertEquals("act_10", WeekEdit.nextActivityId(WeekEdit.withReservedIds(none.store, WeekPlan())))
    }

    @Test fun reimportingTheSamePersonKeepsLinksOfTheActivitiesThatRemain() {
        val e = engine()
        e.saveCharacter(e.character().copy(week = week("act_1", "act_2")))
        val before = links("act_1", "act_2")
        WeekLinks.write(e.store, before)
        val result = e.evolution.importCard(e.character().copy(city = "Bath", week = week("act_1")))
        assertFalse(result.newPerson)
        assertEquals(links("act_1"), WeekLinks.read(e.store))
        assertEquals(emptySet(), e.evolution.undoWithResult(assertNotNull(result.changeId)).skippedFields)
        assertEquals(before, WeekLinks.read(e.store))
        assertEquals("York", e.character().city)

        assertNull(e.evolution.importCard(e.character()).changeId, "the same card again changes nothing")
        assertEquals(before, WeekLinks.read(e.store))
    }

    @Test fun importingSomeoneNewClearsLinksAndLeavesNoHistoryPatch() {
        val e = engine()
        e.saveCharacter(e.character().copy(week = week("act_1")))
        WeekLinks.write(e.store, links("act_1"))
        val person = LinkState.replaceForNewPerson(e.store)
        val result = e.evolution.importCard(CharacterCard(name = "Asha", week = week("act_1")))
        assertTrue(result.newPerson)
        assertEquals(WeekLinks(), WeekLinks.read(e.store))
        assertTrue(LinkState.person(e.store) != person)
        assertNull(result.changeId, "fresh start must not leave the old companion patch in History")
    }

    @Test fun aFailedHistoryWriteLeavesCardLinksAndIdentityAlone() {
        val store = FailingHistory()
        val e = engine(store)
        e.saveCharacter(e.character().copy(week = week("act_1")))
        WeekLinks.write(store, links("act_1"))
        LinkState.replaceForNewPerson(store)
        fun everything() = store.kvKeys("").associateWith { store.get(it) } to store.records(Evolution.K_CHANGE)
        val before = everything()
        store.fail = true
        assertFailsWith<IllegalStateException> { e.evolution.importCard(CharacterCard(name = "Asha"), Evolution.ImportMode.UPDATE) }
        assertEquals(before, everything())
        assertFailsWith<IllegalStateException> { e.evolution.importCard(e.character().copy(city = "Bath", week = week("act_2")), Evolution.ImportMode.UPDATE) }
        assertEquals(before, everything())
        assertFailsWith<IllegalStateException> { e.evolution.saveStudioEdit(e.character().copy(city = "Bath")) }
        assertEquals(before, everything())
        store.fail = false
        assertNotNull(e.evolution.importCard(CharacterCard(name = "Asha"), Evolution.ImportMode.UPDATE).changeId)
    }

    @Test fun someoneElsesHomesNeverNameThisPhonesPeople() {
        val e = engine()
        e.life.records.saveCast(CastMember("c1", "Leela", "cousin"))
        val home = Home("home_1", city = "Pune", people = listOf(HomePerson("c1"), HomePerson("c1", name = "a flatmate"), HomePerson(name = "Tara")))
        e.evolution.importCard(CharacterCard(name = "Asha", homes = listOf(home)))
        assertEquals(listOf(HomePerson(name = "a flatmate"), HomePerson(name = "Tara")), e.character().homes.single().people)
        // The same person keeps theirs.
        e.evolution.importCard(e.character().copy(homes = listOf(home)), sameCharacter = true)
        assertEquals(home.people, e.character().homes.single().people)
    }
}
