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
        card = SupplementalDetails.add(card, "family", "ad1", "A receipt from the bookshop", 0)
        card = SupplementalDetails.add(card, "friends", "ad2", "A receipt from the bookshop", 0)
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
        assertEquals("Life so far \u00b7 detail", opened.title)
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

    @Test fun taggingChangesNoWordingOrSetting() {
        val before = card()
        val after = SupplementalDetails.tag(before, "friends", "ad2", "quiet texter")
        assertEquals(before.tags, after.tags)
        assertEquals(before.voice, after.voice)
        assertEquals(SupplementalDetails.find(before, "ad2")!!.second.version,
            SupplementalDetails.find(after, "ad2")!!.second.version)
    }
}
