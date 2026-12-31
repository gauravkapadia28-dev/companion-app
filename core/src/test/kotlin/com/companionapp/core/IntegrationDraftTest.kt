package com.companionapp.core

import kotlin.test.*

class IntegrationDraftTest {
    private val mina = CharacterCard(name = "Mina", relationship = "")

    @Test fun explicitSecondPassageSurvivesReloadButNeverRedirectsToTheRemainingTwin() {
        val line = "one two three four five six Finch seven eight nine ten eleven twelve"
        val bio = "$line\n$line"
        val entry = ProfileEntry("x", "Bird", note = "Slate", passage = BioPassage("Finch"))
        val card = mina.copy(biography = bio, profileEntries = listOf(entry))
        val choices = assertIs<PassageState.Ambiguous>(ProfileDetails.passageState(card, entry)).choices
        assertEquals(2, choices.size)
        val choice = choices.last()
        val selected = ProfileDetails.choosePassage(card, "x", choice)
        val codec = CharacterCard.serializer()
        val reopened = lenientJson.decodeFromString(codec, lenientJson.encodeToString(codec, selected))
        val saved = reopened.profileEntries.single()
        assertEquals(choice, ProfileDetails.passageState(reopened, saved))
        assertEquals(bio.lastIndexOf("Finch"), choice.start)
        assertEquals(saved.passage, BioPassages.selected(bio, choice.start, choice.end))
        val changed = reopened.copy(biography = line)
        val pending = assertIs<PassageState.Ambiguous>(ProfileDetails.passageState(changed, saved))
        assertEquals(changed, ProfileDetails.choosePassage(changed, "x", choice))
        val confirmed = ProfileDetails.choosePassage(changed, "x", pending.choices.single())
        assertEquals(choices.first(), ProfileDetails.passageState(confirmed, confirmed.profileEntries.single()))
        val unlinked = ProfileDetails.setPassage(changed, "x", null)
        assertNull(unlinked.profileEntries.single().passage)
        assertEquals("Slate", unlinked.profileEntries.single().note)
        assertEquals(line, unlinked.biography)
    }

    @Test fun draftLinksSurviveRestartAndOnlyAffectTheChosenIds() {
        val store = InMemoryStore()
        val people = listOf(CastMember("a", "Leela"), CastMember("b", "Leela"))
        val person = ProfileLink(LinkKind.PERSON, "b")
        val target = ProfileLink(LinkKind.ENTRY, "two")
        val original = mina.copy(profileEntries = listOf(ProfileEntry("one", "Finch"), ProfileEntry("two", "Finch")))
        val edit = DetailEdit("", text = "Ticket", tags = "rail", filing = DetailFiling(
            note = "Slate", links = listOf(person, target)))
        fun session(card: CharacterCard) = ProfileEditSession(store, "owner", card, { 1L }, { 0 })
        session(original).apply { editDetail(edit); leave() }
        session(original).apply {
            assertEquals(edit, draft.detail)
            assertFailsWith<IllegalArgumentException> { finishDetail(edit, people.take(1)) }
            assertEquals(original, draft.card)
            assertTrue(finishDetail(edit, people))
            leave()
        }
        val reopened = session(original)
        val card = reopened.draft.card
        val added = card.profileEntries.last()
        assertEquals(listOf(person, target), added.links)
        assertEquals(original.profileEntries, card.profileEntries.take(2))
        fun matches(c: CharacterCard, who: String) = ProfileSearch.search(c, people, "Ticket", "rail", who)
        assertTrue(matches(card, "a").isEmpty())
        assertEquals(added.id, matches(card, "b").single().ref.key)
        assertEquals(listOf(added), ProfileDetails.linkedTo(card, LinkKind.ENTRY, "two"))
        assertTrue(ProfileDetails.linkedTo(card, LinkKind.ENTRY, "one").isEmpty())
        val deleted = ProfileDetails.delete(card, "two")
        assertFalse(ProfileDetails.available(deleted, people, target))
        assertFailsWith<IllegalArgumentException> { ProfileDetails.addFromDraft(store, deleted, edit, 1, people) }
        reopened.edit(ProfileDetails.unlink(deleted, added.id, person))
        reopened.leave()
        session(original).apply {
            val kept = draft.card.profileEntries.last()
            assertTrue(kept.links.isEmpty())
            assertEquals(listOf("rail"), kept.tags)
            assertEquals("Slate", kept.note)
            assertTrue(matches(draft.card, "b").isEmpty())
            leave()
        }
    }

    @Test fun topicAppliesOnlyToANewFieldAndNeverMovesAnExistingField() {
        val store = InMemoryStore()
        val original = ProfileField("pf1", "School", topic = "FAMILY")
        val base = mina.copy(profileFields = listOf(original))
        val filing = DetailFiling(topic = "INTERESTS")
        val edit = DetailEdit("", text = "Chess", filing = filing)
        val unfiled = ProfileDetails.addFromDraft(store, base, edit, 1)
        assertEquals("Chess", ProfileDetails.unfiled(unfiled).single().text)
        val create = edit.copy(text = "Go", filing = filing.copy(query = "School", create = true))
        val added = ProfileDetails.addFromDraft(store, unfiled, create, 2)
        val use = edit.copy(text = "Photos", filing = filing.copy(query = "School", fieldId = "pf1"))
        val finished = ProfileDetails.addFromDraft(store, added, use, 3)
        FirstRun.write(store, FirstRun.State(card = finished, screen = FirstRun.SCREEN_SEARCH,
            searchTopic = "INTERESTS", searchReturn = FirstRun.SCREEN_TOPICS))
        val restored = FirstRun.read(store)
        assertEquals("INTERESTS", restored.searchTopic)
        assertEquals(FirstRun.SCREEN_TOPICS, restored.searchReturn)
        assertEquals(listOf(original, ProfileField("pf2", "School", topic = "INTERESTS")), restored.card.profileFields)
        assertEquals(listOf("", "pf2", "pf1"), restored.card.profileEntries.map { it.fieldId })
    }

    @Test fun selectedBioSourceSurvivesDraftRestartAndEditingTheFiledWords() {
        val store = InMemoryStore()
        val bio = "At dawn North wind.\nAt dusk North wind. Near the lake."
        val start = bio.lastIndexOf("North wind")
        val source = assertNotNull(BioPassages.capture(bio, start, start + "North wind".length))
        val edit = DetailEdit("", text = "Evening breeze", filing = DetailFiling(
            source = source, topic = "LIFE_SO_FAR", note = "Slate"))
        FirstRun.write(store, FirstRun.State(card = mina.copy(biography = bio), detail = edit))
        val reopened = FirstRun.read(store)
        assertEquals(edit, reopened.detail)
        assertTrue(reopened.card.profileEntries.isEmpty())
        val after = ProfileDetails.addFromDraft(store, reopened.card, assertNotNull(reopened.detail), 4)
        val entry = after.profileEntries.single()
        assertEquals(bio, after.biography)
        assertEquals("Evening breeze", entry.text)
        assertEquals("Slate", entry.note)
        assertEquals(source, entry.passage)
        val shifted = after.copy(biography = "Yesterday.\n$bio")
        val match = assertIs<PassageState.Found>(ProfileDetails.passageState(shifted, entry))
        assertEquals(shifted.biography.lastIndexOf("North wind"), match.start)
        assertIs<PassageState.Ambiguous>(ProfileDetails.passageState(after.copy(biography = "$bio\n$bio"), entry))
        assertEquals(PassageState.Gone, ProfileDetails.passageState(after.copy(biography = ""), entry))
    }

    @Test fun bothTopicFormatsAndLegacyStepsResumeWithoutChangingTheCard() {
        val store = InMemoryStore()
        for ((path, topic) in listOf(
            "" to Entry.Topic.PERSONALITY,
            """"topicId":"VALUES","trail":["TOPICS"],""" to Entry.Topic.VALUES,
            """"screen":"topic","topic":"INTERESTS","field":"interests",""" to Entry.Topic.INTERESTS,
        )) {
            val raw = """{${path}"step":4,"card":{"name":"Mina","relationship":""}}"""
            store.put(FirstRun.KEY, raw)
            repeat(2) {
                val state = FirstRun.readDraft(store).state
                assertEquals(topic, FirstRun.place(state).topic)
                assertEquals(topic, Creation.topic(state))
                assertEquals(mina, state.card)
                assertEquals(raw, store.get(FirstRun.KEY))
            }
        }
    }

    @Test fun unfinishedDetailSurvivesCreationWithoutPublishingIt() {
        val store = InMemoryStore()
        val edit = DetailEdit("interests", text = "a".repeat(241), tags = "coast", tagFocus = true)
        val state = FirstRun.State(screen = "topic", topic = "INTERESTS", detail = edit)
        FirstRun.write(store, state)
        val read = FirstRun.readDraft(store)
        assertTrue(read.real)
        assertTrue(FirstRun.hasContent(read.state))
        assertEquals(edit, read.state.detail)
        assertFalse(edit.valid)
        assertTrue(edit.copy(text = "a".repeat(240)).valid)
        assertFalse(edit.copy(text = "a", tags = "b".repeat(121)).valid)
        assertTrue(read.state.card.additionalDetails.isEmpty())
    }

    @Test fun privateDetailReopensWithItsOwnerAndDiscardRetiresIt() {
        val store = InMemoryStore()
        fun session(owner: String) = ProfileEditSession(store, owner, mina, { 1L }, { 0 })
        val edit = DetailEdit("interests", "old", "Sea glass", "coast", true)
        val first = session("first")
        first.openTopic("INTERESTS")
        first.editDetail(edit)
        first.leave()
        val second = session("second")
        assertNull(second.draft.detail)
        second.leave()
        val again = session("first")
        assertEquals(edit, again.draft.detail)
        assertEquals("INTERESTS", again.draft.topicId)
        assertTrue(again.retire(mina))
        first.editDetail(edit)
        again.leave()
        assertNull(WhoDraftStore.read(store, "first"))
        assertFalse(store.get(WhoDraftStore.key("first")).orEmpty().contains("Sea glass"))
    }

    @Test fun combinedChatDraftImportsLegacyPointersOnceAndHonoursOwner() {
        val store = InMemoryStore()
        val id = store.addMessage(Message(role = Role.COMPANION, text = "hi", createdAt = 1, deliverAt = 1))
        store.put(ComposerState.KEY_DRAFT, "unsent")
        ReplyDraft.save(store, 3, null, id)
        PhotoDraft.save(store, 3, "test.jpg")
        repeat(2) { assertEquals(ChatDraft("unsent", "test.jpg", id), ChatDraft.resume(store, 3, 2)) }
        assertNull(store.get(ReplyDraft.KEY))
        assertNull(store.get(PhotoDraft.KEY))
        LinkState.replaceForNewPerson(store)
        assertTrue(ChatDraft.resume(store, 3, 2).isEmpty)
        PhotoDraft.save(store, 3, "old.jpg")
        assertNull(ChatDraft.resume(store, 4, 2).photoPath)
    }
}
