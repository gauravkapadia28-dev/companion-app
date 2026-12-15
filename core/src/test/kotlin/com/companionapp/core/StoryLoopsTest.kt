package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StoryLoopsTest {
    private val clock = FixedClock(0L, ZoneId.of("Asia/Kolkata"))
    private val store = InMemoryStore()
    private var cfg = LoopsConfig()
    private val loops = Loops(store, clock, { cfg }, Random(7))
    private val story = Storyline(
        id = "s1",
        title = "pottery class",
        nextStepOn = "2026-12-17",
        steps = listOf(StoryStep("2026-12-15", 0, "Joined the waiting list")),
    )

    init { clock.time = at("2026-12-15", 10) }

    private fun at(date: String, hour: Int) = clock.at(LocalDate.parse(date), LocalTime.of(hour, 0))

    @Test fun activeStoryMakesOneCompanionLoop() {
        loops.syncStories(listOf(story))
        val loop = loops.all().single()
        assertEquals("companion", loop.owner)
        assertEquals(story.id, loop.storyId)
        assertEquals("pottery class", loop.what)
        assertEquals("waiting_on", loop.kind)
        assertEquals("likely", loop.certainty)
        assertEquals(at(story.nextStepOn, 18), loop.dueAt)
        assertEquals("around Thu 17 Dec", loop.dueText)
        assertEquals(clock.now(), loop.createdAt)
        assertEquals(clock.now(), loop.updatedAt)
        assertEquals(loops.schedule(loop, clock.now()), loop.followUps)

        clock.advance(1_000)
        loops.syncStories(listOf(story))
        assertEquals(loop, loops.all().single())
    }

    @Test fun castStoriesArePrefixedAndSameTitlesStaySeparate() {
        val castStory = story.copy(id = "s2", title = "visa appeal", who = "Meera")
        val blankWho = story.copy(id = "s3", who = "")
        val chat = loops.add("companion", story.title)
        loops.syncStories(listOf(story, castStory, blankWho))

        val byStory = loops.open("companion").associateBy { it.storyId }
        assertEquals(4, loops.open("companion").size)
        assertEquals(chat, byStory.getValue(""))
        assertEquals(3, byStory.getValue(story.id).importance)
        assertEquals(3, byStory.getValue(blankWho.id).importance)
        assertEquals("Meera's visa appeal", byStory.getValue(castStory.id).what)
        assertEquals(2, byStory.getValue(castStory.id).importance)
    }

    @Test fun newStoryUsesTheCompanionCap() {
        cfg = cfg.copy(maxOpenPerOwner = 1)
        val companion = loops.add("companion", "another plan")
        val user = loops.add("user", "dentist")
        loops.syncStories(listOf(story))
        assertEquals(story.id, loops.open("companion").single().storyId)
        assertEquals("lapsed", loops.get(companion.id)?.state)
        assertEquals(user, loops.open("user").single())
    }

    @Test fun advancingStoryReschedulesWithoutUnmuting() {
        loops.syncStories(listOf(story))
        val first = loops.all().single()
        loops.markDone(first.id, 0, "in_reply", clock.now())
        loops.update(first.id, "muted", null, null, clock.now())
        clock.advance(86_400_000L)
        val step = StoryStep("2026-12-16", 1, "A place opened up")
        val advanced = story.copy(stage = 1, nextStepOn = "2026-12-21", steps = story.steps + step)

        loops.syncStories(listOf(advanced))
        val loop = loops.all().single()
        assertEquals(first.id, loop.id)
        assertEquals("muted", loop.state)
        assertEquals(at(advanced.nextStepOn, 18), loop.dueAt)
        assertEquals("around Mon 21 Dec", loop.dueText)
        assertEquals(step.text, loop.storyNote)
        assertEquals(clock.now(), loop.updatedAt)
        assertEquals(loops.schedule(loop, clock.now()), loop.followUps)
        assertTrue(loop.followUps.first().at > first.followUps.first().at)
    }

    @Test fun aReplyDoesNotConsumeARescheduledFollowUp() {
        loops.syncStories(listOf(story))
        val first = loops.all().single()
        clock.advance(86_400_000L)
        loops.syncStories(listOf(story.copy(nextStepOn = "2026-12-21")))
        val rescheduled = loops.all().single()

        loops.markDone(first.id, 0, "in_reply", clock.now(), expected = first.followUps.first())

        assertEquals(rescheduled, loops.all().single())
    }

    @Test fun aStepOnTheSameDateOnlyRefreshesTheNote() {
        loops.syncStories(listOf(story))
        val first = loops.all().single()
        clock.advance(1_000)
        val step = StoryStep("2026-12-15", 1, "The studio confirmed the time")
        loops.syncStories(listOf(story.copy(stage = 1, steps = story.steps + step)))
        assertEquals(first.copy(storyNote = step.text, updatedAt = clock.now()), loops.all().single())
    }

    @Test fun finishedAndInactiveStoriesCloseOpenAndMutedLoops() {
        val other = story.copy(id = "s2")
        loops.syncStories(listOf(story, other))
        val muted = loops.all().first { it.storyId == other.id }
        loops.update(muted.id, "muted", null, null, clock.now())
        clock.advance(86_400_000L)
        val ending = StoryStep("2026-12-16", 4, "The course wrapped up. ".repeat(12))
        val paused = StoryStep("2026-12-16", 1, "The studio cancelled the class")

        loops.syncStories(listOf(
            story.copy(stage = 4, steps = story.steps + ending),
            other.copy(active = false, stage = 1, steps = other.steps + paused),
        ))
        val outcomes = mapOf(story.id to ending.text.take(200), other.id to paused.text)
        assertEquals(2, loops.all().size)
        loops.all().forEach { loop ->
            assertEquals("done", loop.state)
            assertEquals(clock.now(), loop.closedAt)
            assertEquals(clock.now(), loop.updatedAt)
            assertEquals(outcomes.getValue(loop.storyId), loop.outcome)
        }
    }

    @Test fun removedStoryDeletesItsLoopAndUserDeletionSurvivesSync() {
        val other = story.copy(id = "s2")
        loops.syncStories(listOf(story, other))
        val removed = loops.all().first { it.storyId == story.id }
        loops.syncStories(listOf(other))
        assertNull(loops.get(removed.id))
        loops.delete(loops.all().single().id)

        val reopenedStoreView = Loops(store, clock, { cfg }, Random(8))
        reopenedStoreView.syncStories(listOf(other))
        assertTrue(reopenedStoreView.all().isEmpty())
    }

    @Test fun disabledStorySyncCreatesNothing() {
        cfg = cfg.copy(fromStories = false)
        loops.syncStories(listOf(story))
        assertTrue(loops.all().isEmpty())
        assertNull(store.get("loops.stories"))
    }

    @Test fun storyLineUsesTitleAndLatestStepForEveryFollowUpKind() {
        loops.syncStories(listOf(story))
        val loop = loops.all().single()
        val expected = "Still going on in your life: pottery class (latest: Joined the waiting list). Bring it up only if it fits the moment."
        for (kind in listOf("before", "after", "check")) {
            assertEquals(expected, loops.line(loop, FollowUp(clock.now(), kind), clock.now()))
        }
    }

    @Test fun lapseLeavesOverdueStoryLoopsOpen() {
        loops.syncStories(listOf(story))
        val loop = loops.all().single()
        loops.lapse(at("2027-01-20", 18))
        assertEquals(loop, loops.open("companion").single())
    }

    @Test fun lifeWipeClearsStoryLoopsAndRememberedIdsButKeepsChatLoops() {
        LifeRecords(store).saveStory(story)
        loops.syncStories(listOf(story))
        val chat = loops.add("companion", "another plan")
        assertNotNull(store.get("loops.stories"))

        DataWiper.wipe(store, DataWiper.LIFE)
        assertNull(store.get("loops.stories"))
        assertEquals(listOf(chat), loops.all())
    }

    @Test fun nightlySyncsSavedStoriesIntoEngineLoops() = runTest {
        val behaviour = repoBehaviour()
        val settings = UserSettings()
        val client = FakeClient { _, _ -> "{}" }
        val router = Router(client, store, { behaviour }, { settings }, clock)
        val engine = CompanionEngine(store, router, { behaviour }, { settings }, clock, Random(7))
        engine.life.records.saveStory(story)
        assertTrue(engine.loops.all().isEmpty())

        engine.life.nightly()

        assertEquals(story.id, engine.loops.open("companion").single().storyId)
    }
}
