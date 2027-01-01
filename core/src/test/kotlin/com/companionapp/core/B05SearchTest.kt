package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** B05: offline search and exact source return. Fictional fixtures, no model, no web. */
class B05SearchTest {
    private val cast = listOf(
        CastMember("c1", "Leela", "cousin"),
        CastMember("c2", "Leela", "bookshop colleague"),
    )

    private fun card(): CharacterCard {
        var card = CharacterCard(name = "Mina", biography = "She keeps tickets in a blue tin. Leela draws the route.",
            family = "Keepsakes matter.", friends = "Keepsakes matter.", tags = "rail fan, night owl")
        card = SupplementalDetails.add(card, "family", "ad1", "A receipt from the bookshop", 0, allowLegacyImport = true)
        card = SupplementalDetails.add(card, "friends", "ad2", "A receipt from the bookshop", 0, allowLegacyImport = true)
        return SupplementalDetails.tag(card, "family", "ad1", "rail trips, rail trips ,")
    }

    private fun search(card: CharacterCard, query: String = "", tag: String? = null, person: String? = null) =
        ProfileSearch.search(card, cast, query, tag, person)

    @Test fun meetingOpensTheRelationshipField() {
        val card = CharacterCard(meeting = "We met at a film club.")
        val hit = search(card, "film club").single()
        assertEquals("meeting", hit.ref.key)
        assertEquals("How you met", hit.title)
        val passage = assertNotNull(ProfileSearch.open(card, cast, hit.ref))
        assertEquals(card.meeting, passage.full)
        assertEquals("meeting", passage.field)
        assertEquals(Entry.Topic.RELATIONSHIP, EditorFields.topicFor(hit.ref.key))
    }

    @Test fun nothingIsListedUntilSomethingIsAsked() {
        assertTrue(search(card()).isEmpty())
    }

    @Test fun identicalLabelsAndWordsStayApart() {
        val receipts = search(card(), "receipt")
        assertEquals(listOf("ad1", "ad2"), receipts.map { it.ref.key })
        val sentences = search(card(), "keepsakes matter")
        assertEquals(listOf("Family", "Friends"), sentences.map { it.title })
        assertNotEquals(sentences[0].ref, sentences[1].ref)
        assertEquals(2, search(card(), person = "c1").count { it.ref.kind == ProfileSearch.Kind.PERSON } +
            search(card(), person = "c2").count { it.ref.kind == ProfileSearch.Kind.PERSON })
    }

    @Test fun twoIdenticalSentencesInOneFieldOpenAtTheirOwnPlace() {
        val card = CharacterCard(home = "Plants. A cat.\nPlants.")
        val hits = ProfileSearch.search(card, emptyList(), "plants")
        assertEquals(listOf(0, 15), hits.map { ProfileSearch.open(card, emptyList(), it.ref)!!.start })
    }

    @Test fun aTagFindsItsEntryAndAPersonFindsWhereTheyAreNamed() {
        assertEquals(listOf("ad1"), search(card(), tag = "rail trips").map { it.ref.key })
        assertEquals(listOf("rail fan", "night owl", "rail trips"), ProfileSearch.tags(card()))
        val named = search(card(), person = "c1")
        assertTrue(named.any { it.snippet == "Leela draws the route." })
        assertTrue(named.none { it.ref.key == "c2" })
    }

    @Test fun aMovedEntryIsFoundWhereItNowIs() {
        val before = card()
        val ref = search(before, tag = "rail trips").single().ref
        val moved = SupplementalDetails.move(before, "family", "biography", "ad1")
        val opened = assertNotNull(ProfileSearch.open(moved, cast, ref))
        assertEquals("biography", opened.field)
        assertEquals("Bio \u00b7 detail", opened.title)
        assertEquals(listOf("rail trips"), SupplementalDetails.find(moved, "ad1")!!.second.tags)
    }

    @Test fun aPassageFollowsTextAddedAboveItAndADeletedOneSaysSo() {
        val before = card()
        val ref = ProfileSearch.search(before, cast, "blue tin").single().ref
        val longer = before.copy(biography = "Born by the sea.\n" + before.biography)
        val opened = assertNotNull(ProfileSearch.open(longer, cast, ref))
        assertEquals(ref.passage, opened.full.substring(opened.start, opened.end))
        assertNull(ProfileSearch.open(before.copy(biography = "Leela draws the route."), cast, ref))
        assertNull(ProfileSearch.open(SupplementalDetails.remove(before, "family", "ad1"), cast,
            ProfileSearch.Ref(ProfileSearch.Kind.DETAIL, "ad1")))
    }

    @Test fun aReferenceSurvivesBeingSaved() {
        val ref = ProfileSearch.Ref(ProfileSearch.Kind.FIELD, "home", "A | b: c.", 1)
        assertEquals(ref, ProfileSearch.Ref.decode(ref.encode()))
        assertNull(ProfileSearch.Ref.decode("nonsense"))
    }

    @Test fun aPassageIsNotOpenedInsideAnEarlierLongerSentence() {
        val card = CharacterCard(home = "The Cat. Cat.")
        val hits = ProfileSearch.search(card, emptyList(), "cat")
        val ref = hits.last().ref
        assertEquals("Cat.", ref.passage)
        val opened = assertNotNull(ProfileSearch.open(card, emptyList(), ref))
        assertEquals("Cat.", opened.full.substring(opened.start, opened.end))
        assertEquals(card.home.lastIndexOf("Cat."), opened.start)
    }

    @Test fun aDeletedPassageThatLivesOnInsideALongerSentenceIsGone() {
        val before = CharacterCard(home = "The Cat. Cat.")
        val ref = ProfileSearch.search(before, emptyList(), "cat").last().ref
        val after = before.copy(home = "The Cat.")
        assertNull(ProfileSearch.open(after, emptyList(), ref))
    }

    @Test fun duplicateSentencesKeepTheirOwnNthAfterTextMoves() {
        val before = CharacterCard(home = "The Cat. Cat.\nCat.")
        val cats = ProfileSearch.search(before, emptyList(), "cat").filter { it.ref.passage == "Cat." }
        assertEquals(listOf(0, 1), cats.map { it.ref.nth })
        val third = cats.last().ref
        val moved = before.copy(home = "A note first.\n" + before.home)
        val opened = assertNotNull(ProfileSearch.open(moved, emptyList(), third))
        assertEquals(third.passage, opened.full.substring(opened.start, opened.end))
        assertEquals(moved.home.lastIndexOf("Cat."), opened.start)
        val fewer = before.copy(home = "The Cat. Cat.")
        assertEquals(fewer.home.lastIndexOf("Cat."), assertNotNull(ProfileSearch.open(fewer, emptyList(), third)).start)
    }

    @Test fun aNegativeNthIsNotAPassage() {
        val card = CharacterCard(home = "Plants. A cat.")
        val ref = ProfileSearch.Ref(ProfileSearch.Kind.FIELD, "home", "Plants.", -1)
        assertNull(ProfileSearch.open(card, emptyList(), ref))
    }

    @Test fun tagAndPersonFiltersMustBothMatch() {
        var c = CharacterCard(name = "Mina", biography = "Leela keeps a ticket.")
        c = SupplementalDetails.add(c, "family", "ad1", "Leela keeps a ticket", 0, allowLegacyImport = true)
        c = SupplementalDetails.tag(c, "family", "ad1", "rail trips")
        c = SupplementalDetails.add(c, "friends", "ad2", "A ticket for Max", 0, allowLegacyImport = true)
        c = SupplementalDetails.tag(c, "friends", "ad2", "rail trips")
        val hits = ProfileSearch.search(c, cast, "", tag = "rail trips", person = "c1")
        assertEquals(listOf("ad1"), hits.map { it.ref.key })
    }

    @Test fun taggingChangesNoWordingOrSetting() {
        val before = card()
        val after = SupplementalDetails.tag(before, "friends", "ad2", "quiet texter")
        assertEquals(before.tags, after.tags)
        assertEquals(before.voice, after.voice)
        assertEquals(SupplementalDetails.find(before, "ad2")!!.second.version,
            SupplementalDetails.find(after, "ad2")!!.second.version)
    }

    @Test fun movedTwinKeepsItsOwnNoteAndLinksAcrossCardReloads() {
        val first = ProfileEntry("one", "Meadow Finch", "a", note = "Amber", tags = listOf("bird"),
            links = listOf(ProfileLink(LinkKind.PERSON, "c1")))
        val second = first.copy(id = "two", note = "Slate")
        var card = CharacterCard(name = "Mina",
            profileFields = listOf(ProfileField("a", "Meadow"), ProfileField("b", "Meadow")),
            profileEntries = listOf(first, second))
        fun reload(next: CharacterCard) {
            val codec = CharacterCard.serializer()
            card = lenientJson.decodeFromString(codec, lenientJson.encodeToString(codec, next))
        }
        fun hits() = search(card, "Finch", "bird", "c1")
        assertEquals(listOf("one", "two"), hits().map { it.ref.key })
        val ref = assertNotNull(ProfileSearch.Ref.decode(hits()[1].ref.encode()))
        for ((index, parent) in listOf("b", "").withIndex()) {
            reload(ProfileDetails.move(card, "two", parent))
            assertEquals(listOf(first, second.copy(fieldId = parent, version = index + 1)), card.profileEntries)
            val opened = assertNotNull(ProfileSearch.open(card, cast, ref))
            assertEquals(if (parent.isEmpty()) "Unfiled" else "Meadow", opened.title)
            assertEquals("Meadow Finch\nSlate\nbird", opened.full)
            assertEquals(listOf("one", "two"), hits().map { it.ref.key })
        }
        assertEquals(ref, ProfileSearch.search(card, cast, "Finch", "bird", "c1", unfiledOnly = true).single().ref)
        reload(ProfileDetails.delete(card, "two"))
        assertNull(ProfileSearch.open(card, cast, ref))
        assertEquals("one", hits().single().ref.key)
        assertEquals(listOf(first), card.profileEntries)
    }

    @Test fun savedTwinsFollowIdsAcrossMovesAndDeletion() {
        val a = ProfileField("a", "North Meadow", formerLabels = listOf("Orchard"))
        val b = ProfileField("b", "North Meadow")
        val first = ProfileEntry("one", "Finch", "a", tags = listOf("bird"))
        val twin = first.copy(id = "two", fieldId = "b")
        val card = CharacterCard(name = "Mina", profileFields = listOf(a, b), profileEntries = listOf(first, twin))
        fun hits(q: String) = ProfileSearch.search(card, emptyList(), q)
        assertEquals(listOf("one", "two"), hits("North").map { it.ref.key })
        assertEquals(2, hits("North").map { it.title }.distinct().size)
        val ref = ProfileSearch.Ref.decode(hits("Orchard").single().ref.encode())!!
        val moved = card.copy(profileEntries = listOf(twin, first.copy(fieldId = "missing")))
        assertEquals("Unfiled", ProfileSearch.open(moved, emptyList(), ref)?.title)
        assertEquals(listOf("bird"), ProfileSearch.tags(moved))
        assertEquals(ref, ProfileSearch.search(moved, emptyList(), "", tag = "bird", unfiledOnly = true).single().ref)
        assertEquals(null, ProfileSearch.open(moved.copy(profileEntries = listOf(twin)), emptyList(), ref))
        val empty = card.copy(profileEntries = emptyList())
        val fields = ProfileSearch.search(empty, emptyList(), "North")
        assertEquals(listOf("a", "b"), fields.map { it.ref.key })
        val renamed = empty.copy(profileFields = listOf(b, a.copy(label = "South")))
        assertEquals("South", ProfileSearch.open(renamed, emptyList(), fields.first().ref)?.full)
        assertEquals(null, ProfileSearch.open(empty.copy(profileFields = listOf(b)), emptyList(), fields.first().ref))
    }
}
