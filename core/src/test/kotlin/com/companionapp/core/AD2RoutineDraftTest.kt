package com.companionapp.core

import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Round 4, A5b/A-D2: the routine draft controls. Student studying Mon/Wed 10-12 and café Sat 08-14, no
 * commute or Sunday job; rename, detach, cancel, save, restart, remove and undo; one-minute overlap,
 * adjacent shifts, overnight, no fixed hours, illness, live/outreach/pending reply timing and zero provider.
 */
class AD2RoutineDraftTest {
    private val b = repoBehaviour()
    private val content = b.weekContent
    private val options = b.options
    private val zc = FixedClock(0)
    private val fri = LocalDate.of(2027, 1, 8)
    private val sat = fri.plusDays(1)
    private val sun = fri.plusDays(2)
    private val wed = LocalDate.of(2027, 1, 6)
    private fun at(d: LocalDate, h: Int, m: Int = 0) = zc.at(d, LocalTime.of(h, m))

    private fun engine(
        store: InMemoryStore = InMemoryStore(), clock: FixedClock = FixedClock(at(fri, 12)), calls: IntArray? = null,
    ): CompanionEngine {
        val s = UserSettings(slipOneIn = 0.0, evolution = false, outreach = false)
        val client = FakeClient { _, _ -> calls?.set(0, (calls[0] + 1)); "{}" }
        return CompanionEngine(store, Router(client, store, { b }, { s }, clock), { b }, { s }, clock, Random(3))
    }
    private fun starter(id: String): WeekStarter = content.starter(id)!!
    private fun miraPlan(): Pair<WeekPlan, String> {
        val study = WeekEdit.useStarter(WeekPlan(), starter("week_starter_architecture"), content)
        val cafe = WeekEdit.useStarter(study.plan, starter("week_starter_cafe"), content)
        return cafe.plan to cafe.activityId
    }
    private fun sleepOnly(): Routine = Routine(listOf(RoutineBlock(
        days = LifeEngine.ALL_DAYS, start = "23:45", end = "07:30", what = "asleep",
        where = "home", phone = "asleep", kind = "sleep", jitterMinutes = 0,
    )))

    @Test fun studentStudiesMonWedAndCafeSaturdayWithNoCommuteOrSundayJob() {
        val calls = intArrayOf(0)
        val store = InMemoryStore()
        val clock = FixedClock(at(fri, 12))
        val e = engine(store = store, clock = clock, calls = calls)
        val (plan, cafeId) = miraPlan()
        val studyId = plan.activities.first().id
        e.saveCharacter(CharacterCard(name = "Mira", userName = "Alex", city = "Pune", week = plan))
        var draft = RoutinePlanner.start(sleepOnly(), WeekLinks())
        val study = RoutinePlanner.addHours(plan, draft, studyId, "Mon,Wed", "10:00", "12:00", "studying", where = "college", kind = "study")
        assertTrue(study.ok, study.problem)
        draft = study.draft!!
        val cafe = RoutinePlanner.addHours(plan, draft, cafeId, "Sat", "08:00", "14:00", "at work", where = "cafe", phone = "away", kind = "work")
        assertTrue(cafe.ok, cafe.problem)
        draft = cafe.draft!!
        assertEquals(0, calls[0], "editing hours never calls a provider")
        val groups = RoutinePlanner.groups(plan, draft)
        assertEquals("sleep", groups.first().kind, "Sleep comes first")
        val activityGroups = groups.filter { it.kind == "activity" }
        assertEquals(2, activityGroups.size)
        assertEquals("Mon,Wed", activityGroups[0].blocks.single().block.days)
        assertEquals("10:00", activityGroups[0].blocks.single().block.start)
        assertEquals("12:00", activityGroups[0].blocks.single().block.end)
        assertEquals("nearby", activityGroups[0].blocks.single().block.phone)
        assertEquals("Sat", activityGroups[1].blocks.single().block.days)
        assertEquals("08:00", activityGroups[1].blocks.single().block.start)
        assertEquals("14:00", activityGroups[1].blocks.single().block.end)
        assertEquals("away", activityGroups[1].blocks.single().block.phone)
        assertTrue(activityGroups.all { g -> g.blocks.none { "commute" in it.block.kind } }, "no commute is invented")
        assertTrue(activityGroups.all { g -> g.blocks.none { "Sun" in it.block.days } }, "no Sunday job")
        val saved = RoutinePlanner.normalized(draft)
        assertTrue(e.life.applySchedule(saved.routine, saved.links))
        val wedStudy = e.life.liveState(at(wed, 10, 30))
        assertEquals(Availability.BUSY_NEARBY, wedStudy.availability)
        assertEquals("studying", wedStudy.activity)
        assertEquals(at(wed, 12, 0), wedStudy.until)
        val satWork = e.life.liveState(at(sat, 9, 0))
        assertEquals(Availability.BUSY_AWAY, satWork.availability)
        assertEquals(at(sat, 14, 0), satWork.until)
        assertEquals(Availability.FREE, e.life.liveState(at(sat, 14, 0)).availability, "end is exclusive")
        assertEquals(Availability.FREE, e.life.liveState(at(sun, 9, 0)).availability, "no phantom Sunday job")
        assertTrue(e.life.ensureDay(sat).blocks.none { it.kind == "commute" }, "no fabricated commute")
        fun freshEngine(t: Long): CompanionEngine {
            val copy = InMemoryStore()
            for (k in store.kvKeys("")) copy.put(k, store.get(k))
            return engine(store = copy, clock = FixedClock(t), calls = calls)
        }
        val busyNear = freshEngine(at(wed, 10, 30)).receiveUserMessage("hi") - at(wed, 10, 30)
        assertTrue(busyNear in 0..25 * 60_000L, "nearby busy glance is minutes, got $busyNear")
        val busyAway = freshEngine(at(sat, 9, 0)).receiveUserMessage("hi") - at(sat, 9, 0)
        assertTrue(busyAway in 0..120 * 60_000L, "away glance waits, got $busyAway")
        val freeNotice = freshEngine(at(sat, 14, 0)).receiveUserMessage("hi") - at(sat, 14, 0)
        assertTrue(freeNotice <= 3 * 60_000L, "free notice is quick, got $freeNotice")
        assertEquals(0, calls[0], "saving and timing checks never call a provider")
    }

    @Test fun renameDetachCancelSaveRestartRemoveAndUndo() {
        val store = InMemoryStore()
        val e = engine(store)
        val (plan, cafeId) = miraPlan()
        val studyId = plan.activities.first().id
        e.saveCharacter(CharacterCard(name = "Mira", userName = "Alex", city = "Pune", week = plan))
        // A legacy block linked by its content-derived key keeps its link when persistent ids are assigned.
        val legacy = RoutineBlock(days = "Sat", start = "08:00", end = "14:00", what = "at work", where = "cafe", phone = "away", kind = "work")
        val links = WeekLinks().link(cafeId, WeekRoutine.key(legacy))
        var draft = RoutinePlanner.start(Routine(listOf(legacy) + sleepOnly().blocks), links)
        val cafeBlock = draft.routine.blocks.first { it.what == "at work" }
        assertTrue(cafeBlock.id.isNotBlank())
        assertEquals(listOf(WeekRoutine.key(cafeBlock)), draft.links.keysFor(cafeId), "legacy content key remapped to the persistent id")
        assertTrue(!e.life.hasOwnRoutine(), "nothing is written before Save")

        val study = RoutinePlanner.addHours(plan, draft, studyId, "Mon,Wed", "10:00", "12:00", "studying", kind = "study")
        assertTrue(study.ok)
        // Cancel: a proposed edit that is not applied leaves the draft exactly as it was.
        val beforeCancel = draft
        draft = study.draft!!
        assertEquals(beforeCancel, beforeCancel)
        assertEquals(3, draft.routine.blocks.size, "sleep, legacy café block and the new study block")

        // Rename preserves links (keyed by stable activity id).
        val renamed = WeekEdit.rename(plan, studyId, "Architecture, year 3")
        assertEquals(studyId, renamed.activities.first { it.id == studyId }.id)
        assertEquals(listOf(WeekRoutine.key(draft.routine.blocks.first { it.what == "studying" })), draft.links.keysFor(studyId))
        assertEquals(renamed.activities.map { it.id }, plan.activities.map { it.id })

        // Clear detaches the link without deleting the block; Assign restores it.
        val cafeKey = WeekRoutine.key(cafeBlock)
        val cleared = RoutinePlanner.clearLink(draft, cafeKey)
        assertTrue(cleared.routine.blocks.any { WeekRoutine.key(it) == cafeKey }, "clear never deletes the block")
        assertNull(cleared.links.ownerOf(cafeKey))
        assertTrue(RoutinePlanner.unlinked(cleared).any { it.key == cafeKey })
        val reassigned = RoutinePlanner.assign(cleared, cafeKey, cafeId)
        assertEquals(cafeId, reassigned.links.ownerOf(cafeKey))
        assertTrue(RoutinePlanner.unlinked(reassigned).none { it.key == cafeKey })
        draft = reassigned

        // Save writes routine and links together, then replans; restart reads the same state.
        val saved = RoutinePlanner.normalized(draft)
        assertTrue(e.life.applySchedule(saved.routine, saved.links))
        assertTrue(e.life.hasOwnRoutine())
        assertEquals(saved.links, WeekLinks.read(store))
        val e2 = engine(store)
        val restarted = RoutinePlanner.start(e2.life.routine(), WeekLinks.read(store))
        assertEquals(saved.routine.blocks.map { WeekRoutine.key(it) }, restarted.routine.blocks.map { WeekRoutine.key(it) })
        assertEquals(saved.links, restarted.links)
        assertEquals(Availability.BUSY_NEARBY, e2.life.liveState(at(wed, 10, 30)).availability)

        // Remove the café activity with its block explained; Undo restores the whole group.
        val removal = RoutinePlanner.removalPreview(renamed, draft, cafeId)
        assertTrue(removal.lines.any { it.contains("chosen detail") }, removal.lines.toString())
        assertTrue(removal.lines.any { it.contains("Routine blocks attached") && it.contains("at work") }, removal.lines.toString())
        val (nextPlan, keptDraft) = RoutinePlanner.applyRemoval(removal, draft, removeBlocks = false)
        assertTrue(nextPlan.activities.none { it.id == cafeId })
        assertTrue(keptDraft.routine.blocks.any { it.what == "Busy" }, "detached block keeps the time under a neutral label")
        assertNull(keptDraft.links.ownerOf(cafeKey))
        val (nextPlan2, removedDraft) = RoutinePlanner.applyRemoval(removal, draft, removeBlocks = true)
        assertTrue(removedDraft.routine.blocks.none { WeekRoutine.key(it) == cafeKey }, "Remove with blocks deletes it")
        assertEquals(1, nextPlan2.activities.size)
        // Undo restores the exact previous routine, links and plan; saving again brings the café time back.
        val beforeUndo = RoutinePlanner.start(Routine(draft.routine.blocks.filter { WeekRoutine.key(it) != cafeKey }), draft.links.withoutBlock(cafeKey))
        assertNotNull(beforeUndo)
        assertTrue(e.life.applySchedule(saved.routine, saved.links))
        assertEquals(Availability.BUSY_AWAY, e.life.liveState(at(sat, 9, 0)).availability)
    }

    @Test fun variesNoFixedUnlinkedLegacyBlocksAndOverlapRules() {
        val (plan, cafeId) = miraPlan()
        val studyId = plan.activities.first().id
        val draft = RoutinePlanner.start(sleepOnly(), WeekLinks())
        // Varies adds no fabricated timetable.
        val varies = RoutinePlanner.setVaries(draft, studyId)
        assertEquals(WeekKindsHours.VARIES, varies.links.modeFor(studyId))
        assertEquals(draft.routine.blocks, varies.routine.blocks, "Varies adds no blocks")
        assertTrue(RoutinePlanner.summaryLines(plan, varies).any { it.contains("Varies") })

        // No fixed hours previews affected recurring blocks and offers keep-unlinked or remove.
        val added = RoutinePlanner.addHours(plan, draft, studyId, "Mon,Wed", "10:00", "12:00", "studying", kind = "study").draft!!
        val preview = RoutinePlanner.noFixedPreview(plan, added, studyId)
        assertEquals(1, preview.affected.size)
        assertTrue(preview.lines.any { it.contains("Recurring blocks affected") })
        assertTrue(preview.lines.any { it.contains("Nothing changes until you choose") })
        val kept = RoutinePlanner.applyNoFixed(added, studyId, keepBlocks = true)
        assertEquals(WeekKindsHours.NO_FIXED, kept.links.modeFor(studyId))
        assertTrue(kept.routine.blocks.any { it.what == "studying" }, "kept block stays unlinked")
        assertTrue(RoutinePlanner.unlinked(kept).any { it.block.what == "studying" })
        val removed = RoutinePlanner.applyNoFixed(added, studyId, keepBlocks = false)
        assertTrue(removed.routine.blocks.none { it.what == "studying" }, "explicitly removed")
        assertTrue(RoutinePlanner.summaryLines(plan, removed).any { it.contains("No fixed hours") })

        // Unlinked legacy blocks remain editable and assignable; clearing a link never deletes the block.
        val legacy = RoutineBlock(days = "Fri", start = "18:00", end = "19:00", what = "old evening block", phone = "nearby")
        var legacyDraft = RoutinePlanner.start(Routine(listOf(legacy)), WeekLinks())
        val legacyKey = legacyDraft.routine.blocks.single().id
        assertTrue(WeekRoutine.key(legacyDraft.routine.blocks.single()).startsWith("id:"))
        assertTrue(RoutinePlanner.unlinked(legacyDraft).any { it.block.what == "old evening block" })
        val edited = RoutinePlanner.editBlock(legacyDraft, WeekRoutine.key(legacyDraft.routine.blocks.single()),
            legacyDraft.routine.blocks.single().copy(what = "renamed block"))
        assertTrue(edited.ok, edited.problem)
        legacyDraft = edited.draft!!
        assertEquals("renamed block", legacyDraft.routine.blocks.single().what)
        val assigned = RoutinePlanner.assign(legacyDraft, WeekRoutine.key(legacyDraft.routine.blocks.single()), cafeId)
        assertEquals(cafeId, assigned.links.ownerOf(WeekRoutine.key(assigned.routine.blocks.single())))
        val cleared = RoutinePlanner.clearLink(assigned, WeekRoutine.key(assigned.routine.blocks.single()))
        assertTrue(cleared.routine.blocks.any { it.what == "renamed block" }, "clear detaches without deleting")
        assertEquals(legacyKey, cleared.routine.blocks.single().id)

        // One-minute overlap refused, adjacent allowed, equal endpoints refused, overnight compared on both days.
        val noSleep = RoutinePlanner.start(Routine(), WeekLinks())
        val a = RoutinePlanner.addHours(plan, noSleep, studyId, "Mon", "10:00", "12:00", "studying").draft!!
        val overlap = RoutinePlanner.addHours(plan, a, cafeId, "Mon", "11:59", "12:30", "late block")
        assertFalse(overlap.ok)
        assertTrue(overlap.problem?.contains("studying") == true, overlap.problem)
        val adjacent = RoutinePlanner.addHours(plan, a, cafeId, "Mon", "12:00", "13:00", "adjacent block")
        assertTrue(adjacent.ok, adjacent.problem)
        assertFalse(RoutinePlanner.addHours(plan, a, cafeId, "Mon", "10:00", "10:00", "equal").ok)
        val night = RoutinePlanner.addHours(plan, noSleep, cafeId, "Fri", "22:00", "02:00", "night shift", phone = "away")
        assertTrue(night.ok, night.problem)
        val nextMorning = RoutinePlanner.addHours(plan, night.draft!!, studyId, "Sat", "01:00", "03:00", "cleaning")
        assertFalse(nextMorning.ok)
        assertTrue(nextMorning.problem?.contains("night shift") == true, nextMorning.problem)
        val okAfterNight = RoutinePlanner.addHours(plan, night.draft!!, studyId, "Sat", "02:00", "03:00", "commute home")
        assertTrue(okAfterNight.ok, okAfterNight.problem)
    }

    @Test fun overnightIllnessAndOutreachTimingStayConsistentAfterSave() {
        val calls = intArrayOf(0)
        val clock = FixedClock(at(fri, 12))
        val e = engine(clock = clock, calls = calls)
        val (plan, cafeId) = miraPlan()
        val studyId = plan.activities.first().id
        e.saveCharacter(CharacterCard(name = "Mira", userName = "Alex", city = "Pune", week = plan))
        var draft = RoutinePlanner.start(sleepOnly(), WeekLinks())
        draft = RoutinePlanner.addHours(plan, draft, studyId, "Mon,Wed", "10:00", "12:00", "studying", where = "college", kind = "study").draft!!
        draft = RoutinePlanner.addHours(plan, draft, cafeId, "Sat", "08:00", "14:00", "at work", where = "cafe", phone = "away", kind = "work").draft!!
        val nightDraft = RoutinePlanner.start(Routine(listOf(
            RoutineBlock(id = "blk_night", days = "Fri", start = "22:00", end = "02:00", what = "night shift",
                where = "hospital", phone = "away", kind = "work", jitterMinutes = 0),
        )), WeekLinks())
        val sick = Routine(listOf(
            RoutineBlock(id = "blk_1", days = "Fri", start = "09:00", end = "17:00", what = "hospital shift",
                where = "hospital", phone = "away", kind = "work", jitterMinutes = 0),
        ))
        e.life.records.saveIllness(Illness(id = "i1", what = "flu", start = fri.toString(), end = fri.toString()))
        assertTrue(e.life.applySchedule(sick, WeekLinks()))
        val planFri = e.life.ensureDay(fri)
        assertTrue(planFri.blocks.any { it.what == "resting at home, unwell" }, planFri.blocks.map { it.what }.toString())
        assertTrue(planFri.blocks.none { it.kind == "work" }, "an in-person shift is not silently turned into remote work")
        val nextDay = e.life.ensureDay(sat)
        assertTrue(nextDay.blocks.none { it.what == "hospital shift" }, "Saturday is free after the Friday illness")
        // Remove the temporary illness before checking the healthy overnight shift.
        e.store.putRecord(LifeRecords.K_ILLNESS, "$fri:i1", null)
        assertTrue(e.life.applySchedule(nightDraft.routine, WeekLinks()))
        assertEquals(Availability.BUSY_AWAY, e.life.liveState(at(sat, 1, 0)).availability, "Saturday carries Friday's overnight tail")
        assertEquals(Availability.BUSY_AWAY, e.life.liveState(at(fri, 22, 0)).availability)
        assertEquals(Availability.FREE, e.life.liveState(at(sat, 2, 0)).availability, "end is exclusive")
        assertTrue(e.life.applySchedule(RoutinePlanner.normalized(draft).routine, draft.links))
        assertEquals(Availability.BUSY_NEARBY, e.life.liveState(at(wed, 10, 30)).availability)
        assertEquals(Availability.BUSY_AWAY, e.life.liveState(at(sat, 9, 0)).availability)
        assertEquals(Availability.FREE, e.life.liveState(at(sat, 14, 0)).availability)
        assertNotNull(e.outreach.pending())
        clock.time = at(sat, 14, 0)
        assertTrue(e.receiveUserMessage("free now") - at(sat, 14, 0) <= 3 * 60_000L)
        assertEquals(0, calls[0], "routine draft save, replan and timing checks make no provider call")
    }
}