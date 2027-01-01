package com.companionapp.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileDetailsTest {
    private val clock = FixedClock(1_800_000_000_000L)
    private val sentence = "Mina keeps the train tickets from her trips with Leela in a blue tin."
    private val bio = "Mina grew up in York. $sentence She likes maps."
    private val people = mapOf("c1" to "Leela")
    private val leela = ProfileLink(LinkKind.PERSON, "c1")

    /** The receipt and the tickets in Keepsakes, as at the end of S14. */
    private fun walkthrough(): CharacterCard {
        val store = InMemoryStore()
        var card = CharacterCard(name = "Mina", biography = bio)
        val field = ProfileDetails.nextFieldId(store, card)
        card = ProfileDetails.addField(card, field, "Keepsakes")
        card = ProfileDetails.add(card, "pe1", "She kept the receipt for her first book.", fieldId = field)
        val start = card.biography.indexOf(sentence)
        card = ProfileDetails.add(card, "pe2", sentence, fieldId = field,
            passage = BioPassages.capture(card.biography, start, start + sentence.length))
        card = ProfileDetails.tag(card, "pe2", "rail trips")
        return ProfileDetails.link(card, "pe2", leela)
    }

    private fun details(card: CharacterCard, query: String, filter: ProfileSearch.Filter = ProfileSearch.Filter()) =
        ProfileSearch.search(card, query, filter, people)

    private fun engine(store: Store = InMemoryStore()): CompanionEngine {
        val b = repoBehaviour()
        val s = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        return CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { s }, clock), { b }, { s }, clock, Random(5))
    }

    @Test
    fun ticketsAndReceiptWalkthrough() {
        var card = walkthrough()
        card = lenientJson.decodeFromString(CharacterCard.serializer(), lenientJson.encodeToString(CharacterCard.serializer(), card))
        val found = details(card, "blue tin").single() as ProfileSearch.Hit.Detail
        assertEquals("pe2", found.entryId)
        assertTrue(found.alsoInBio is PassageState.Found)
        assertEquals("pe2", (details(card, "", ProfileSearch.Filter(tag = "rail trips")).single() as ProfileSearch.Hit.Detail).entryId)
        assertEquals("pe2", (details(card, "", ProfileSearch.Filter(personId = "c1")).single() as ProfileSearch.Hit.Detail).entryId)

        card = card.copy(biography = "A new paragraph about school.\n\n" + card.biography)
        card = ProfileDetails.moveField(card, "pf1", "LIFE_SO_FAR")
        val linked = ProfileDetails.linkedTo(card, LinkKind.PERSON, "c1").single()
        val at = ProfileDetails.passageState(card, linked) as PassageState.Found
        assertEquals(sentence, card.biography.substring(at.start, at.end))
        assertEquals(2, ProfileDetails.contents(card, "pf1").entries.size)

        card = ProfileDetails.delete(card, "pe2")
        val after = details(card, "blue tin").single() as ProfileSearch.Hit.Words
        assertEquals(sentence, after.snippet)
        assertEquals(listOf("pe1"), card.profileEntries.map { it.id })
    }

    @Test
    fun twoFieldsWithOneNameStayApartAndRenamesStayFindable() {
        var card = ProfileDetails.addField(walkthrough(), "pf2", "Keepsakes", topic = "HOME")
        card = ProfileDetails.add(card, "pe3", "A seashell.", fieldId = "pf2")
        assertEquals(2, ProfileDetails.matchingFields(card, "keep").size)
        assertNotEquals(ProfileDetails.location(card, "pf1"), ProfileDetails.location(card, "pf2"))
        card = ProfileDetails.renameField(card, "pf2", "Things she saves")
        val hit = details(card, "Keepsakes", ProfileSearch.Filter(topic = "HOME")).single() as ProfileSearch.Hit.Detail
        assertEquals("Things she saves", hit.heading)
        assertEquals("Keepsakes", hit.formerly)
        card = ProfileDetails.removeField(card, "pf1")
        assertEquals(listOf("pe1", "pe2"), ProfileDetails.unfiled(card).map { it.id })
        assertEquals(listOf("rail trips"), ProfileDetails.entry(card, "pe2")!!.tags)
    }

    @Test
    fun removeOnlyTheChosenParentAndPromoteItsChildOnce() {
        var card = ProfileDetails.moveField(walkthrough(), "pf1", "HOME")
        card = ProfileDetails.addField(card, "pf2", "Keepsakes", topic = "HOME")
        card = ProfileDetails.addField(card, "pf3", "Sketches", parentId = "pf1")
        card = ProfileDetails.add(card, "pe3", "Map", fieldId = "pf3")
        card = ProfileDetails.setNote(card, "pe3", "York")
        card = ProfileDetails.setNote(card, "pe2", "Slate")
        card = ProfileDetails.link(card, "pe3", ProfileLink(LinkKind.ENTRY, "pe2"))
        val before = ProfileDetails.contents(card, "pf1")
        assertEquals(listOf("pe1", "pe2"), before.entries.map { it.id })
        assertEquals("pf3", before.fields.single().id)
        kotlin.test.assertFailsWith<IllegalArgumentException> { ProfileDetails.moveField(card, "pf1", "", "pf3") }
        for (target in listOf("", "pf2")) {
            val removed = ProfileDetails.removeField(card, "pf1", target)
            val codec = CharacterCard.serializer()
            val restored = lenientJson.decodeFromString(codec, lenientJson.encodeToString(codec, removed))
            assertEquals(listOf("pf2", "pf3"), restored.profileFields.map { it.id })
            assertEquals(card.profileFields[1], restored.profileFields.first())
            assertEquals("Homes & city › Sketches", ProfileDetails.location(restored, "pf3"))
            assertEquals(card.profileEntries.map {
                if (it.fieldId == "pf1") it.copy(fieldId = target, version = it.version + 1) else it
            }, restored.profileEntries)
            assertEquals(restored, ProfileDetails.removeField(restored, "pf1", target))
        }
    }

    @Test
    fun renameThenMoveOnlyOneTwinAndNeverIndexATypo() {
        val first = ProfileField("a", "Meadow")
        val second = first.copy(id = "b")
        val start = CharacterCard(name = "Mina", profileFields = listOf(first, second),
            profileEntries = listOf(ProfileEntry("one", "Finch", "a"), ProfileEntry("two", "Finch", "b")))
        val renamed = ProfileDetails.renameField(start, "b", "Orchrd")
        val fixed = ProfileDetails.renameField(renamed, "b", "Orchard", correctingTypo = true)
        val moved = ProfileDetails.moveField(fixed, "b", "LIFE_SO_FAR")
        assertEquals(first, moved.profileFields.first())
        assertEquals(start.profileEntries, moved.profileEntries)
        assertEquals("Life story › Orchard", ProfileDetails.location(moved, "b"))
        assertTrue(details(moved, "Orchrd").isEmpty())
        val former = details(moved, "Meadow", ProfileSearch.Filter(topic = "LIFE_SO_FAR")).single()
        assertEquals("two", (former as ProfileSearch.Hit.Detail).entryId)
        assertEquals("Meadow", former.formerly)
    }

    @Test
    fun identicalPassagesAskInsteadOfGuessing() {
        val passage = BioPassages.capture(bio, bio.indexOf(sentence), bio.indexOf(sentence) + sentence.length)!!
        val twice = "$bio\n$bio"
        val state = BioPassages.resolve(twice, passage)
        assertTrue(state is PassageState.Ambiguous)
        assertEquals(2, state.choices.size)
        assertEquals(PassageState.Gone, BioPassages.resolve("She likes maps.", passage))
    }

    @Test
    fun deletingKeepsTheBioAndCanKeepTheNote() {
        var card = ProfileDetails.setNote(walkthrough(), "pe2", "Leela sketches the route.")
        card = ProfileDetails.link(card, "pe1", ProfileLink(LinkKind.ENTRY, "pe2"))
        val preview = ProfileDetails.deletion(card, "pe2")!!
        assertEquals("pe1", preview.linkedFrom.single().id)
        assertTrue(preview.passage is PassageState.Found)
        val after = ProfileDetails.delete(card, "pe2", keepNoteAs = "pe3")
        assertEquals(bio, after.biography)
        assertEquals(listOf("pe1", "pe3"), after.profileEntries.map { it.id })
        assertTrue(ProfileDetails.entry(after, "pe1")!!.links.isEmpty())
        assertNull(ProfileDetails.entry(after, "pe3")!!.passage)
    }

    @Test
    fun idsAreNeverReusedAfterUndo() {
        val store = InMemoryStore()
        val engine = engine(store)
        engine.saveCharacter(CharacterCard(name = "Mina"))
        val before = engine.character()
        val id = ProfileDetails.nextEntryId(store, before)
        engine.saveCharacter(ProfileDetails.add(before, id, "A detail."))
        val change = engine.evolution.recordStudioEdit(before, engine.character())!!
        assertTrue(engine.evolution.undo(change))
        assertTrue(engine.character().profileEntries.isEmpty())
        assertNotEquals(id, ProfileDetails.nextEntryId(store, engine.character()))
        // An imported ID is reserved by the save itself.
        engine.saveCharacter(ProfileDetails.add(engine.character(), "pe40", "Imported."))
        assertEquals("pe41", ProfileDetails.nextEntryId(store, CharacterCard()))
    }

    @Test
    fun undoingOneMoveKeepsANewerNoteElsewhere() {
        val engine = engine()
        engine.saveCharacter(walkthrough())
        val before = engine.character()
        engine.saveCharacter(ProfileDetails.edit(before, "pe2", "The tickets are in a scrapbook.", WordingChange.PREVIOUSLY))
        val move = engine.evolution.recordStudioEdit(before, engine.character())!!
        engine.saveCharacter(ProfileDetails.setNote(engine.character(), "pe1", "A newer note."))
        val result = engine.evolution.undoWithResult(move)
        assertTrue(result.undone)
        assertTrue(result.skippedFields.isEmpty())
        assertEquals(sentence, ProfileDetails.entry(engine.character(), "pe2")!!.text)
        assertEquals("A newer note.", ProfileDetails.entry(engine.character(), "pe1")!!.note)
    }

    @Test
    fun oldWordingIsLabelledInSearchAndNeverCurrentInReplies() {
        val scrapbook = "The tickets live in a scrapbook."
        val moved = ProfileDetails.edit(walkthrough(), "pe2", scrapbook, WordingChange.PREVIOUSLY)
        val hit = details(moved, "blue tin").single() as ProfileSearch.Hit.Detail
        assertEquals(WordingChange.PREVIOUSLY, hit.earlier!!.change)
        fun reply(card: CharacterCard) = SelectiveContext.select(card, ReadResult(topics = listOf("train tickets")),
            listOf(Message(role = Role.USER, text = "where are the train tickets?", createdAt = 0)), emptyList()).card
        val previously = reply(moved)
        assertTrue(scrapbook in previously)
        assertTrue("(Before, no longer true: $sentence)" in previously)
        assertFalse("Life so far: $sentence" in previously)

        val corrected = reply(ProfileDetails.edit(walkthrough(), "pe2", scrapbook, WordingChange.CORRECTED))
        assertTrue(scrapbook in corrected)
        assertFalse("blue tin" in corrected)

        val pending = walkthrough().let { c ->
            c.copy(biography = "", profileEntries = c.profileEntries.map { it.copy(attributionPending = true) })
        }
        assertFalse("tickets" in reply(pending))
    }

    @Test
    fun cardExportAndImportKeepDetails() {
        val card = walkthrough()
        val read = CardImport.preview(CardExport.toV2(card)).card!!
        assertEquals(card.profileFields, read.profileFields)
        assertEquals(card.profileEntries, read.profileEntries)
    }

    @Test
    fun savedDetailsAreNotPartOfTheCompanion2Snapshot() {
        val store = InMemoryStore()
        val plain = CharacterCard(name = "Mina", biography = bio)
        val detailed = walkthrough()
        assertEquals(LinkSnapshot.sourceSignature(store, plain, clock.now()),
            LinkSnapshot.sourceSignature(store, detailed, clock.now()))
    }
}
