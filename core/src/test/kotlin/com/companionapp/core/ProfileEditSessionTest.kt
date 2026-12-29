package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The private profile draft from reopening to Apply or Drop, using the same calls as the screens. */
class ProfileEditSessionTest {
    private val person = "person-1"
    private val base = CharacterCard(name = "Mira", pronouns = "she/her", relationship = "close friend")
    private val store = InMemoryStore()
    private val engine = run {
        val clock = FixedClock(0)
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        val client = FakeClient { _, _ -> """{"effects":[]}""" }
        CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(5))
            .also { it.saveCharacter(base) }
    }
    private val ev = engine.evolution

    private fun open() = ProfileEditSession(store, person, engine.character(), { 0L }, ev::dropEditReviews)

    private suspend fun review(session: ProfileEditSession): ShapingDraft {
        assertTrue(session.persist())
        val request = assertNotNull(session.beginSave())
        val review = ev.draftFromEdits(emptyMap(), cardAfter = session.draft.card, editId = request.editId,
            editRevision = request.editRevision, whileCurrent = { session.whileCurrent(request, it) })
        assertTrue(session.finish(request))
        return assertNotNull(review)
    }

    private fun apply(review: ShapingDraft) = ev.applyDraft(review.id) { WhoDraftStore.retireApplied(store, review) }

    @Test fun interestTogglesKeepUnknownIdsAndFreeTextThroughReviewAndDiscard() = runTest {
        val options = listOf("tea", "cycling", "yoga").map { OptionItem(it, "activity", it, it) }
        val catalog = mapOf("interests" to OptionFile("interests", options = options))
        fun CharacterCard.toggle(id: String) = copy(picks = OptionFit.togglePick(picks, id, catalog))
        val original = base.copy(interests = "Finch", picks = mapOf("interests" to listOf("legacy", "tea")))
        val expected = original.copy(picks = mapOf("interests" to listOf("legacy", "cycling")))
        engine.saveCharacter(original)
        open().apply {
            edit(original.toggle("cycling").toggle("tea"))
            assertTrue(persist())
            leave()
        }
        val restored = open()
        assertEquals(expected, restored.draft.card)
        val pending = review(restored)
        restored.leave()
        assertEquals(original, engine.character())
        assertNotNull(apply(pending))
        assertEquals(expected, engine.character())
        open().apply {
            edit(draft.card.toggle("yoga"))
            assertTrue(persist())
            assertTrue(retire(engine.character()))
            leave()
        }
        assertEquals(expected, open().draft.card)
    }

    @Test fun oversizedBioReplacementSurvivesPrivatelyUntilCorrected() = runTest {
        engine.saveCharacter(base)
        val prefix = "focus " + "word ".repeat(1998)
        val text = prefix + "focus"
        val proposal = assertNotNull(SuggestionPreview.preview(text, text.length, prefix.length, "two words", text))
        assertEquals(prefix + "two words", proposal)
        open().apply {
            edit(base.copy(biography = proposal))
            assertTrue(persist())
            leave()
        }
        val restored = open()
        assertEquals(proposal, restored.draft.card.biography)
        assertNotNull(ProfileLimits.over(restored.draft.card, base))
        assertEquals(1, ProfileLimits.excess("biography", proposal))
        assertEquals(base, engine.character())
        restored.edit(restored.draft.card.copy(biography = prefix + "one"))
        assertNull(ProfileLimits.over(restored.draft.card, base))
        assertNotNull(apply(review(restored)))
        assertEquals(prefix + "one", engine.character().biography)
    }

    /** Leaves a private relationship edit on the phone, then saves [elsewhere] as if from another screen. */
    private fun leaveDraftThenSave(elsewhere: CharacterCard) {
        open().apply { edit(base.copy(relationship = "flatmates")); leave() }
        engine.saveCharacter(elsewhere)
    }

    @Test fun restoredDraftCanBeReviewedAndAppliedWithOrWithoutAnotherEdit() = runTest {
        for (editAgain in listOf(false, true)) {
            engine.saveCharacter(base)
            leaveDraftThenSave(base.copy(pronouns = "they/them"))
            val session = open()
            if (editAgain) session.edit(session.draft.card.copy(city = "Pune"))
            val review = review(session)
            session.leave()

            assertNotNull(apply(review), "edited again: $editAgain")
            assertEquals("flatmates", engine.character().relationship)
            assertEquals("they/them", engine.character().pronouns)
            assertEquals(if (editAgain) "Pune" else "", engine.character().city)
            assertNull(WhoDraftStore.read(store, person))
        }
    }

    @Test fun editingDuringACheckLeavesNoReviewAndFreesSave() = runTest {
        val session = open()
        session.edit(base.copy(relationship = "flatmates"))
        assertTrue(session.persist())
        val request = assertNotNull(session.beginSave())
        assertNull(session.beginSave(), "one Save at a time")

        session.edit(base.copy(relationship = "neighbours"))
        assertNull(ev.draftFromEdits(emptyMap(), cardAfter = base, editId = request.editId,
            editRevision = request.editRevision, whileCurrent = { session.whileCurrent(request, it) }))
        assertFalse(session.finish(request))

        assertTrue(ev.drafts().isEmpty())
        assertNotNull(session.beginSave(), "Save works again after the outdated check ends")
        session.leave()
    }

    @Test fun anEditCannotLandBetweenTheCurrentCheckAndTheReviewWrite() {
        val session = open()
        session.edit(base.copy(relationship = "flatmates"))
        val request = assertNotNull(session.beginSave())
        val edited = CountDownLatch(1)
        lateinit var typing: Thread
        assertTrue(session.whileCurrent(request) {
            typing = thread { session.edit(base.copy(relationship = "neighbours")); edited.countDown() }
            assertFalse(edited.await(100, TimeUnit.MILLISECONDS), "the edit waits for the review write")
        })
        typing.join(5_000)
        assertEquals("neighbours", session.draft.card.relationship)
        assertFalse(session.finish(request))
        session.leave()
    }

    @Test fun genderSurvivesReviewWithoutChangingAgeOrPronouns() = runTest {
        val original = base.copy(age = "early thirties", pronouns = "they/them")
        engine.saveCharacter(original)
        assertEquals("", engine.character().gender)
        val edited = SuggestFields.apply(original, "gender", "nonbinary")
        assertEquals(original.copy(gender = "nonbinary"), edited)
        assertTrue(CreationText.textOnly(original, edited))
        assertEquals(Entry.Topic.BASICS, EditorFields.topicFor("gender"))
        open().apply { edit(edited); leave() }
        val session = open()
        assertEquals(edited, session.draft.card)
        assertEquals(original, engine.character())
        val ref = ProfileSearch.search(edited, emptyList(), "nonbinary").single().ref
        assertEquals("gender", ref.key)
        assertEquals("nonbinary", ProfileSearch.open(edited, emptyList(), ref)?.full)
        assertNotNull(apply(review(session)))
        session.leave()
        assertEquals(edited, engine.character())
        assertEquals(original, SuggestFields.apply(edited, "gender", ""))
    }

    @Test fun storySelectionRequiresItsOriginalIdAtFilingAndAfterRestart() = runTest {
        val old = ShapingEvent("se1", "Rain", whatHappened = "At the station")
        val peer = old.copy(id = "se2", whatHappened = "In the garden")
        engine.shaping.save(old)
        engine.shaping.save(peer)
        fun edit(id: String) = DetailEdit("", text = "Umbrella",
            filing = DetailFiling(links = listOf(ProfileLink(LinkKind.EVENT, id))))
        open().apply { editDetail(edit(old.id)); leave() }
        engine.shaping.delete(old.id)
        val session = open()
        assertFailsWith<IllegalArgumentException> { session.finishDetail(edit(old.id)) }
        assertEquals(edit(old.id), session.draft.detail)
        assertTrue(session.draft.card.profileEntries.isEmpty())
        session.editDetail(edit(peer.id))
        assertTrue(session.finishDetail(edit(peer.id)))
        session.leave()
        val restored = open()
        val link = restored.draft.card.profileEntries.single().links.single()
        assertEquals(ProfileLink(LinkKind.EVENT, peer.id), link)
        assertTrue(engine.character().profileEntries.isEmpty())
        assertNotNull(apply(review(restored)))
        restored.leave()
        engine.shaping.delete(peer.id)
        engine.shaping.save(old.copy(id = "se3"))
        val card = engine.character()
        assertEquals(link, card.profileEntries.single().links.single())
        assertFalse(ProfileDetails.available(card, emptyList(), link, engine.shaping.all()))
    }

    @Test fun importingCannotIntroduceALocalStoryLink() {
        fun card(id: String) = base.copy(profileEntries = listOf(
            ProfileEntry("note", "Umbrella", links = listOf(ProfileLink(LinkKind.EVENT, id)))))
        for ((id, same) in listOf("se1" to true, "se2" to true, "se1" to false)) {
            engine.saveCharacter(card("se1"))
            ev.importCard(card(id), sameCharacter = same)
            val links = engine.character().profileEntries.single().links
            if (same && id == "se1") assertEquals(listOf(ProfileLink(LinkKind.EVENT, id)), links)
            else assertTrue(links.isEmpty())
        }
    }

    @Test fun unfinishedAdditionNeverRetargetsByLabelAfterFieldRemoval() = runTest {
        val initial = base.copy(profileFields = listOf(ProfileField("a", "Work"), ProfileField("b", "Work")))
        engine.saveCharacter(initial)
        val edit = DetailEdit("", text = "Finch", filing = DetailFiling(note = "Slate", query = "Work", fieldId = "a"))
        open().apply { editDetail(edit); leave() }
        val newer = ProfileDetails.removeField(initial, "a")
        engine.saveCharacter(newer)
        val session = open()
        assertEquals(edit, session.draft.detail)
        val filing = assertNotNull(edit.filing)
        assertFalse(filing.resolved(session.draft.card))
        kotlin.test.assertFailsWith<IllegalArgumentException> { session.finishDetail(edit) }
        assertEquals(newer, session.draft.card)
        assertEquals(edit, session.draft.detail)
        assertTrue(filing.resolved(ProfileDetails.removeField(initial, "b")))
        val create = edit.copy(filing = filing.copy(fieldId = "", create = true))
        session.editDetail(create)
        assertTrue(session.finishDetail(create))
        assertFalse(session.finishDetail(create))
        session.leave()
        val restored = open()
        assertNull(restored.draft.detail)
        val card = restored.draft.card
        assertEquals(listOf("Work", "Work"), card.profileFields.map { it.label })
        assertEquals(card.profileFields.last().id, card.profileEntries.single().fieldId)
        assertEquals("Slate", card.profileEntries.single().note)
        assertEquals(newer, engine.character())
        assertNotNull(apply(review(restored)))
        restored.leave()
        assertEquals(card, engine.character())
    }

    @Test fun deletingTwinKeepsNoteUnderNewIdAndOnlyPublishesOnApply() = runTest {
        val one = ProfileEntry("pe1", "Finch", note = "Amber", tags = listOf("bird"))
        val two = one.copy(id = "pe2", note = "Slate", passage = BioPassage("Finch"),
            links = listOf(ProfileLink(LinkKind.PERSON, "c1")))
        val other = ProfileEntry("pe3", "Sketch", links = listOf(
            ProfileLink(LinkKind.ENTRY, one.id), ProfileLink(LinkKind.ENTRY, two.id)))
        val initial = base.copy(biography = "Finch", profileEntries = listOf(one, two, other))
        engine.saveCharacter(initial)
        val hits = ProfileSearch.search(initial, emptyList(), "Finch", tag = "bird")
        assertEquals(listOf(one.id, two.id), hits.map { it.ref.key })
        val stale = assertNotNull(ProfileSearch.Ref.decode(hits.last().ref.encode()))
        val noteId = ProfileDetails.nextEntryId(store, initial)
        fun verify(card: CharacterCard) {
            assertEquals("Finch", card.biography)
            assertEquals(listOf(one.id, other.id, noteId), card.profileEntries.map { it.id })
            assertEquals(one, ProfileDetails.entry(card, one.id))
            assertEquals(listOf(other.links.first()), ProfileDetails.entry(card, other.id)?.links)
            assertNull(ProfileSearch.open(card, emptyList(), stale))
            val note = ProfileSearch.search(card, emptyList(), "Slate", unfiledOnly = true).single()
            assertEquals(noteId, note.ref.key)
            assertEquals("Slate", ProfileSearch.open(card, emptyList(), note.ref)?.full)
            assertEquals(hits.first().ref, ProfileSearch.search(card, emptyList(), "Finch", tag = "bird").single().ref)
            assertEquals(two.id, card.profileRemoved.single().id)
        }
        val session = open()
        session.edit(ProfileDetails.delete(initial, two.id, noteId))
        val pending = review(session)
        session.leave()
        assertEquals(initial, engine.character())
        open().apply {
            verify(draft.card)
            leave()
        }
        assertEquals(initial, engine.character())
        assertNotNull(apply(pending))
        assertNull(WhoDraftStore.read(store, person))
        verify(engine.character())
        open().apply {
            verify(draft.card)
            leave()
        }
    }

    @Test fun movingOneTwinCannotSilentlyOverwriteANewerSiblingNote() = runTest {
        val one = ProfileEntry("one", "Finch", "a", note = "Amber",
            links = listOf(ProfileLink(LinkKind.PERSON, "c1")))
        val two = one.copy(id = "two", note = "Slate")
        val initial = base.copy(profileFields = listOf(ProfileField("a", "Meadow"), ProfileField("b", "Meadow")),
            profileEntries = listOf(one, two))
        engine.saveCharacter(initial)
        val moved = ProfileDetails.move(initial, "one", "b")
        open().apply {
            edit(moved)
            assertTrue(persist())
            leave()
        }
        assertEquals(initial, engine.character())
        val newer = ProfileDetails.setNote(initial, "two", "Rust").copy(city = "Pune")
        engine.saveCharacter(newer)
        open().apply {
            assertEquals(moved.copy(city = "Pune"), draft.card)
            assertTrue(persist())
            assertNull(beginSave())
            leave()
        }
        assertEquals(newer, engine.character())
        val reopened = open()
        assertNull(reopened.beginSave())
        assertTrue(reopened.keepSaved(setOf("profileEntries")))
        assertEquals(newer, reopened.draft.card)
        reopened.edit(ProfileDetails.move(reopened.draft.card, "one", "b"))
        val checked = review(reopened)
        reopened.leave()
        assertEquals(newer, engine.character())
        assertNotNull(apply(checked))
        val expected = newer.copy(profileEntries = listOf(one.copy(fieldId = "b", version = 1),
            two.copy(note = "Rust", version = 1)))
        assertEquals(expected, engine.character())
        assertNull(WhoDraftStore.read(store, person))
        open().apply {
            assertEquals(expected, draft.card)
            leave()
        }
    }

    @Test fun conflictSurvivesOtherEditsAndReopeningUntilSettled() {
        leaveDraftThenSave(base.copy(relationship = "neighbours"))
        open().apply {
            assertEquals(setOf("relationship"), draft.restoreConflicts)
            edit(draft.card.copy(city = "Pune"))
            assertNull(beginSave(), "nothing is saved over an undecided conflict")
            leave()
        }
        engine.saveCharacter(engine.character().copy(pronouns = "they/them"))
        val again = open()
        assertEquals(setOf("relationship"), again.draft.restoreConflicts)
        assertEquals("flatmates", again.draft.card.relationship)
        assertEquals("they/them", again.draft.card.pronouns)

        assertTrue(again.keepMine(setOf("relationship")))
        assertFalse(again.keepMine(setOf("relationship")), "already settled")
        again.leave()
        val settled = open()
        assertTrue(settled.draft.restoreConflicts.isEmpty(), "the choice is remembered")
        assertEquals("flatmates", settled.draft.card.relationship)
        assertEquals("Pune", settled.draft.card.city)
        settled.leave()
    }

    @Test fun keptWordsApplyOverTheNewerSavedValue() = runTest {
        leaveDraftThenSave(base.copy(relationship = "neighbours"))
        val session = open()
        assertTrue(session.keepMine(setOf("relationship")))
        assertNotNull(apply(review(session)))
        assertEquals("flatmates", engine.character().relationship)
        session.leave()
    }

    @Test fun reopeningADraftWithNothingLeftInItStillSavesLaterEdits() {
        open().apply {
            edit(base.copy(relationship = "flatmates"))
            edit(base)
            leave()
        }
        engine.saveCharacter(base.copy(pronouns = "they/them"))
        val session = open()
        assertEquals(2, session.draft.revision, "the visit continues from the copy on the phone")
        session.edit(session.draft.card.copy(city = "Pune"))
        assertTrue(session.persist())
        assertEquals("Pune", EditingDraft.decode(WhoDraftStore.read(store, person)!!.card)!!.city)
        session.leave()
    }

    @Test fun refusedPrivateWriteIsAFailureAndDiscardIsNotReportedAsDone() {
        val session = open()
        session.edit(base.copy(relationship = "flatmates"))
        assertTrue(session.persist())
        val other = WhoDraft(person, "another-visit", 1, EditingDraft.cardJson(base), EditingDraft.cardJson(base))
        store.put(WhoDraftStore.key(person), null)
        assertTrue(WhoDraftStore.start(store, other))

        assertFalse(session.persist())
        assertNotNull(session.lastError)
        assertFalse(session.retire(base))
        assertEquals("flatmates", session.draft.card.relationship)
        assertEquals(other, WhoDraftStore.read(store, person))
        session.leave()
    }

    @Test fun applyingOneReviewDropsOnlyItsSiblings() = runTest {
        val session = open()
        session.edit(base.copy(relationship = "flatmates", city = "Pune"))
        val removed = review(session)
        session.edit(base.copy(relationship = "flatmates"))
        val kept = review(session)
        val unrelated = assertNotNull(ev.draftFromEdits(emptyMap(), cardAfter = base.copy(work = "baker"), editId = "other"))

        assertTrue(runCatching { apply(removed) }.isFailure, "the older review no longer matches the draft")
        assertNotNull(apply(kept))
        assertEquals("dropped", ev.draft(removed.id)?.status)
        assertEquals("open", ev.draft(unrelated.id)?.status)
        assertNull(apply(removed))
        assertEquals("", engine.character().city, "an edit the user removed is never published")
        session.leave()
    }

    @Test fun droppingAnOldReviewKeepsWordsTypedSince() = runTest {
        val session = open()
        session.edit(base.copy(relationship = "flatmates"))
        val old = review(session)
        session.edit(base.copy(relationship = "neighbours"))
        session.leave()
        ev.dropDraft(old.id) { assertFalse(WhoDraftStore.retireDropped(store, old)) }
        assertEquals("dropped", ev.draft(old.id)?.status)

        val again = open()
        assertEquals("neighbours", again.draft.card.relationship)
        val latest = review(again)
        ev.dropDraft(latest.id) { assertTrue(WhoDraftStore.retireDropped(store, latest)) }
        assertNull(WhoDraftStore.read(store, person))
        again.leave()
    }

    @Test fun discardAfterRestoreClosesTheVisitAndTheNextEditStartsANewOne() = runTest {
        leaveDraftThenSave(base.copy(pronouns = "they/them"))
        val session = open()
        val review = review(session)
        val visit = session.draft.visitId
        assertTrue(session.retire(engine.character()))
        assertEquals("dropped", ev.draft(review.id)?.status)
        assertNull(WhoDraftStore.read(store, person))
        assertFalse(session.draft.dirty)

        session.edit(engine.character().copy(city = "Pune"))
        assertTrue(session.persist())
        assertNotEquals(visit, WhoDraftStore.read(store, person)?.visitId)
        session.leave()
    }

    @Test fun olderFailedWriteNeverReplacesANewerOne() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val written = mutableListOf<String>()
        val writer = DraftWriter<String>({ value ->
            if (value == "older") {
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
                if (written.isEmpty()) throw IllegalStateException("disk full")
            }
            written += value
        })
        writer.submit("older", typing = false)
        assertTrue(started.await(5, TimeUnit.SECONDS))
        writer.submit("newer", typing = false)
        release.countDown()
        writer.flush()
        writer.flush()
        assertEquals(listOf("newer"), written)
        assertNull(writer.lastError)
        writer.close()
    }

    @Test fun draftsStoredBeforeConflictsWereKeptStillLoad() {
        store.put(WhoDraftStore.key(person), """{"personKey":"$person","visitId":"v","revision":3,"card":"{}","base":"{}"}""")
        assertEquals(emptySet(), WhoDraftStore.read(store, person)?.conflicts)
    }
}
