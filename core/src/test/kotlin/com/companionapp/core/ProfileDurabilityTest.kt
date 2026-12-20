package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Round 3, B6/B7: picks and prose survive save, reload, export/import; Undo is immediate; drafts are previews. */
class ProfileDurabilityTest {
    private val b = repoBehaviour()
    private val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
    private val clock = FixedClock(0)

    private fun engine(store: Store, client: OpenRouterClient = FakeClient { _, _ -> "A drafted sentence." }): CompanionEngine {
        val router = Router(client, store, { b }, { settings }, clock)
        return CompanionEngine(store, router, { b }, { settings }, clock, Random(5))
    }

    private fun studentCard(): CharacterCard {
        val bio = b.options.getValue("biography")
        val order = bio.parts.map { it.id }
        val lastPart = bio.parts.last().id
        val bioPicks = bio.options.sortedBy { order.indexOf(it.part) }.take(20).map { it.id } +
            bio.options.last { it.part == lastPart }.id
        return CharacterCard(
            name = "Mira", age = "34", city = "Pune", relationshipKind = "close friend", userName = "Alex",
            work = "Third-year college student; tutors maths on weekends, in my own words.",
            biography = "My own words about college, exams and repeating a year.",
            interests = "guitar and cricket", appearance = "short dark hair and round glasses",
            picks = mapOf(
                "work" to listOf("work_job_student", "work_job_student_weekends"),
                "interests" to listOf("interests_music_guitar", "interests_depth_guitar_weekly", "interests_moving_cricket"),
                "biography" to bioPicks,
                "appearance" to listOf("appearance_hair_short_dark", "appearance_eyes_brown"),
            ),
        )
    }

    @Test fun picksAndProseSurviveSaveReloadAndSnapshotRestore() {
        val card = studentCard()
        assertTrue(card.picks.getValue("biography").size >= 21, "20+ picks with one in the last section")
        val store = InMemoryStore()
        assertTrue(engine(store).saveCharacter(card))
        val loaded = engine(store).character()
        assertEquals(card.picks, loaded.picks)
        assertEquals(card.work, loaded.work)
        assertEquals(card.biography, loaded.biography)
        assertEquals(card.interests, loaded.interests)
        assertEquals(card.picks.getValue("biography").last(), loaded.picks.getValue("biography").last(),
            "the last section's pick stays available")
        val restored = InMemoryStore()
        for (k in store.kvKeys("")) restored.put(k, store.get(k))
        val afterRestore = engine(restored).character()
        assertEquals(card, afterRestore, "save, export and import keep picks and prose exactly")
        val lastBio = b.options.getValue("biography").byId(card.picks.getValue("biography").last())!!
        assertTrue(lastBio.text in OptionFit.text(b.options.getValue("biography"), afterRestore.picks.getValue("biography")),
            "the last section's pick is still rendered from picks after restore")
    }

    @Test fun savingProseAndPicksThenUndoRestoresThePreviousState() {
        val store = InMemoryStore()
        val e = engine(store)
        val before = CharacterCard(name = "Mira", work = "college student", interests = "guitar",
            picks = mapOf("work" to listOf("work_job_student"), "interests" to listOf("interests_music_guitar")))
        e.saveCharacter(before)
        val after = before.copy(
            work = "third-year college student, tutors maths on weekends",
            picks = before.picks + ("work" to listOf("work_job_student", "work_job_student_weekends")) +
                ("biography" to listOf("biography_setback_retake_year")),
        )
        val id = assertNotNull(e.evolution.saveStudioEdit(after))
        assertEquals(after, e.character())
        assertTrue(e.evolution.undo(id), "the immediate Undo path reverses the save")
        assertEquals(before, e.character(), "previous prose and picks are back")
    }

    @Test fun writingFromPicksNeverOverwritesOwnWordsUntilAccepted() = runTest {
        val client = FakeClient { _, _ -> "They study and tutor at weekends." }
        val e = engine(InMemoryStore(), client)
        val card = studentCard()
        val written = e.writeFromPicks(card, "work")
        assertEquals("They study and tutor at weekends.", written, "the draft is returned as a preview")
        assertEquals("Third-year college student; tutors maths on weekends, in my own words.", card.work,
            "the card's own words are untouched by drafting")
        assertEquals(21, card.picks.getValue("biography").size, "picks are untouched by drafting")
        val applied = SuggestFields.apply(card, "work", written)
        assertEquals(written, applied.work)
        assertEquals(card.picks, applied.picks)
        assertEquals(card.interests, applied.interests)
        val failing = engine(InMemoryStore(), FakeClient { _, _ -> throw LlmException("offline", 503) })
        val fallback = failing.writeFromPicks(card, "work")
        // Round 4, A-D2: the old combined work_job_student pick resolves to its authored legacy wording
        // (still studying), so the fallback keeps that selected legacy fact rather than silently promoting it.
        assertTrue("still studying" in fallback.lowercase(), "fallback keeps the selected facts: $fallback")
        assertEquals("Third-year college student; tutors maths on weekends, in my own words.", card.work)
    }

    @Test fun staleProfileDraftIsMarkedAfterAFieldChanges() {
        val e = engine(InMemoryStore())
        val card = CharacterCard(name = "Mira", work = "college student", profileText = "A short profile.",
            profileSource = "placeholder")
        val hash = e.profileDraft.sourceHash(card)
        val drafted = card.copy(profileSource = hash)
        assertFalse(e.profileDraft.outOfDate(drafted), "fresh draft is not stale")
        assertTrue(e.profileDraft.outOfDate(drafted.copy(work = "college student who tutors weekends")),
            "changing a field marks the drafted profile out of date")
    }
}
