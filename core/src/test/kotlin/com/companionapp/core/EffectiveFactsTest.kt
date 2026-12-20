package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.util.Locale
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Round 4, A5a: one deterministic fact read for the draft or committed card. Picked-only fields reach
 * suggestions, the preview, profile freshness, replies and export; a stale generated draft stays out of
 * active facts; authored notes survive edits; early reply branches stay minimal; structural edits are one
 * History item; drafts are re-checked against the latest committed state on Apply.
 */
class EffectiveFactsTest {
    private val b = repoBehaviour()
    private val options = b.options
    private val content = b.weekContent
    private val interestsFile = options.getValue("interests")
    private val bakingId = "interests_making_baking"
    private val woodworkId = "interests_making_woodwork"
    private val bakingText = interestsFile.byId(bakingId)!!.text
    private val woodworkText = interestsFile.byId(woodworkId)!!.text
    private val bakerText = options.getValue("work").byId("work_baker")!!.text
    private val teacherText = options.getValue("work").byId("work_teacher")!!.text
    private val glassesText = options.getValue("appearance").byId("appearance_detail_glasses")!!.text

    private fun engine(
        client: OpenRouterClient = FakeClient { _, _ -> "{}" },
        store: InMemoryStore = InMemoryStore(),
    ): CompanionEngine {
        val settings = UserSettings(selectiveContext = true, pacing = false, slipOneIn = 0.0, outreach = false,
            web = false, evolution = false)
        val clock = FixedClock(0)
        return CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
    }

    private fun user(text: String) = listOf(Message(role = Role.USER, text = text, createdAt = 1))

    @Test fun pickedOnlyInterestReachesSuggestionPreviewProfileReplyAndExport() = runTest {
        val card = CharacterCard(name = "Mira", userName = "Alex", relationshipKind = "friend",
            picks = mapOf("interests" to listOf(bakingId)))
        // one fact with a stable source id, its resolved assertion and its origin
        val facts = Facts.fieldFacts(card, "interests", options, content)
        assertEquals(1, facts.size)
        assertEquals("interests:pick:$bakingId", facts.single().sourceId)
        assertEquals(bakingText, facts.single().text)
        assertEquals(FactOrigin.PICK, facts.single().origin)
        // suggestion context carries the resolved pick; Fill the rest treats a picked-only field as filled
        val ctx = suggestContext(card, b.tags.tags, emptyList(), emptyList(), options, content)
        assertTrue("Interests: $bakingText" in ctx, ctx)
        assertFalse("interests" in SuggestFields.empty(card), "a picked-only field is filled")
        val client = FakeClient { _, _ -> """{"home":"A flat in Baner"}""" }
        val rest = engine(client).fillRest(card)
        assertEquals(setOf("home"), rest.keys)
        val asked = client.calls.single().second.last().content
            .substringAfter("EMPTY FIELDS TO DRAFT:").substringBefore("\n")
        assertFalse("interests" in asked, "Fill the rest must not draft a picked-only field: $asked")
        // profile freshness: pick ID, resolved text and origin are in the profile source; a new pick dirties it
        val e = engine()
        val source = e.profileDraft.sourceOf(card)
        assertTrue("interests:pick:$bakingId" in source && bakingText in source, source)
        val drafted = card.copy(profileText = "Mira bakes.", profileSource = e.profileDraft.sourceHash(card))
        assertFalse(e.profileDraft.outOfDate(drafted))
        assertTrue(e.profileDraft.outOfDate(drafted.copy(picks = mapOf("interests" to listOf(woodworkId)))),
            "a newly selected assertion dirties a clean profile")
        // reply selection: the picked-only interest reaches a topical reply as a fact from a pick
        val sel = SelectiveContext.select(card, ReadResult(topics = listOf("baking", "bread"), query = "bread"),
            user("what have you been baking lately?"), emptyList(), options = options, weekContent = content)
        assertTrue("Interests: $bakingText" in sel.card, sel.card)
        val fact = sel.selectedFacts.single { it.id == "interests:pick:$bakingId" }
        assertTrue(fact.fromPick)
        // export: the public description resolves the same facts; the native extension keeps the card
        val exported = CardExport.toV2(card, options = options, weekContent = content)
        assertTrue(bakingText in exported, exported.take(700))
        // preview -> accepted draft stores source IDs and revision; the card is unchanged until accepted
        val draftText = engine(FakeClient { _, _ -> "They bake bread most weekends." }).writeFromPicks(card, "interests")
        assertEquals("They bake bread most weekends.", draftText)
        assertEquals("", card.interests, "an unaccepted preview never writes the field")
        val accepted = Facts.acceptDraft(card, "interests", draftText, listOf(bakingId), options, content)
        assertEquals("They bake bread most weekends.", accepted.interests)
        assertEquals(listOf(bakingId), accepted.fieldDrafts.getValue("interests").sourceIds)
        assertEquals(DraftState.CURRENT, Facts.draftState(accepted, "interests", options, content))
    }

    @Test fun staleGeneratedJobIsExcludedFromActiveFactsUntilReconciled() {
        val seed = CharacterCard(name = "Mira", picks = mapOf("work" to listOf("work_baker")))
        val accepted = Facts.acceptDraft(seed, "work", "They run the early shift at a little bakery.",
            listOf("work_baker"), options, content)
        assertEquals(DraftState.CURRENT, Facts.draftState(accepted, "work", options, content))
        val current = Facts.fieldFacts(accepted, "work", options, content).filter { it.active }
        assertTrue(current.any { it.text == bakerText }, current.toString())
        assertFalse(current.any { "little bakery" in it.text }, "generated prose is not an extra vote: $current")
        // a dependent pick change marks the draft stale: its text is retained, never an active fact
        val changed = accepted.copy(picks = mapOf("work" to listOf("work_teacher")))
        assertEquals(DraftState.STALE, Facts.draftState(changed, "work", options, content))
        val facts = Facts.fieldFacts(changed, "work", options, content)
        assertTrue(facts.none { "little bakery" in it.text }, "stale prose excluded: $facts")
        assertTrue(facts.filter { it.active }.none { it.text == bakerText }, "old pick assertion gone: $facts")
        assertTrue(facts.filter { it.active }.any { "secondary school" in it.text }, "current pick fact present: $facts")
        assertTrue(Facts.notes(changed, "work", options, content).none { "little bakery" in it },
            "Round 4, A-D1 (D14): stale generated prose is never presented as the owner's own words")
        assertTrue(Facts.generatedDraft(changed, "work", options, content).orEmpty().contains("little bakery"),
            "the old generated draft is retained separately for history and review")
        val ctx = suggestContext(changed, b.tags.tags, emptyList(), emptyList(), options, content)
        assertFalse("little bakery" in ctx)
        assertTrue("secondary school" in ctx, ctx)
        val sel = SelectiveContext.select(changed, ReadResult(topics = listOf("teach", "school"), query = "teach school"),
            user("how is the teaching going?"), emptyList(), options = options, weekContent = content)
        assertFalse("little bakery" in sel.card, sel.card)
        assertTrue("secondary school" in sel.card, sel.card)
        // keeping a stale generated draft as authored words turns it back into an active note, explicitly
        val keptWords = Facts.keepAsOwnWords(changed, "work")
        assertTrue(Facts.notes(keptWords, "work", options, content).any { "little bakery" in it })
        assertNull(Facts.generatedDraft(keptWords, "work", options, content), "no longer a generated draft")
        // a label correction with unchanged meaning leaves the draft current; a meaning change makes it stale
        val relabelled = options + ("work" to options.getValue("work").copy(options = options.getValue("work").options.map {
            if (it.id == "work_baker") it.copy(label = "Pastry chef") else it
        }))
        val stillBaker = Facts.acceptDraft(seed, "work", "They bake.", listOf("work_baker"), options, content)
        assertEquals(DraftState.CURRENT, Facts.draftState(stillBaker, "work", relabelled, content))
        val reworded = options + ("work" to options.getValue("work").copy(options = options.getValue("work").options.map {
            if (it.id == "work_baker") it.copy(text = "They own a bakery.") else it
        }))
        assertEquals(DraftState.STALE, Facts.draftState(stillBaker, "work", reworded, content))
    }

    @Test fun notesOnlyProfileHasNoSynthesizedPicksAndLegacyMixedKeepsBoth() {
        val notesOnly = CharacterCard(name = "Mira", interests = "They bake bread on weekends.")
        val facts = Facts.fieldFacts(notesOnly, "interests", options, content)
        assertEquals(1, facts.size)
        assertEquals(FactOrigin.NOTE, facts.single().origin, "never synthesize checked chips from keyword matches")
        assertTrue(facts.none { it.sourceId.contains(":pick:") })
        val ctx = suggestContext(notesOnly, b.tags.tags, emptyList(), emptyList(), options, content)
        assertTrue("Interests: They bake bread on weekends." in ctx, ctx)
        val e = engine()
        assertFalse(":pick:" in e.profileDraft.sourceOf(notesOnly))
        // legacy mixed field: an authored note and a pick are both facts; an exact duplicate assertion is one
        val mixed = CharacterCard(name = "Mira", interests = " they bake bread on weekends. ",
            picks = mapOf("interests" to listOf(bakingId)))
        assertEquals(1, Facts.fieldFacts(mixed, "interests", options, content).size,
            "the same normalized assertion twice within one owner is one fact")
        // whitespace/case/punctuation deduplicate; negation, quantities, tense and time words stay distinct
        assertFalse(Facts.normalize("Used to work Saturdays") == Facts.normalize("Works Saturdays"))
        assertFalse(Facts.normalize("They have 2 cats") == Facts.normalize("They have 3 cats"))
        val different = CharacterCard(name = "Mira", interests = "They used to bake bread on weekends.",
            picks = mapOf("interests" to listOf(bakingId)))
        assertEquals(2, Facts.fieldFacts(different, "interests", options, content).size,
            "a differently inflected note is a separate fact, not a duplicate")
        val mixedSource = e.profileDraft.sourceOf(CharacterCard(name = "Mira", interests = "They help at a family shop.",
            picks = mapOf("interests" to listOf(bakingId))))
        assertTrue("interests:note:0" in mixedSource && "interests:pick:$bakingId" in mixedSource, mixedSource)
        assertTrue(woodworkText in e.profileDraft.sourceOf(CharacterCard(name = "Mira",
            picks = mapOf("interests" to listOf(woodworkId)))))
    }

    @Test fun contradictionsFlagExclusivePicksAndReplacementNotesWithoutDeletingText() {
        val exclusive = CharacterCard(name = "Mira",
            picks = mapOf("home" to listOf("home_lives_alone", "home_with_partner"), "interests" to listOf(bakingId)))
        val flags = Facts.contradictions(exclusive, options, content)
        assertTrue(flags.any { it.kind == "exclusive_picks" &&
            setOf(it.a, it.b) == setOf("home_lives_alone", "home_with_partner") }, flags.toString())
        assertTrue(flags.none { it.a == bakingId || it.b == bakingId }, "unrelated facts are not flagged: $flags")
        // an authored note that reads like an explicit replacement of a pick is flagged, never deleted
        val card = CharacterCard(name = "Mira", work = "They no longer run the early shift at a neighbourhood bakery.",
            picks = mapOf("work" to listOf("work_baker")))
        val noteFlags = Facts.contradictions(card, options, content)
        assertTrue(noteFlags.any { it.kind == "note_and_pick" && "no longer" in it.b && "work_baker" in it.a },
            noteFlags.toString())
        val facts = Facts.fieldFacts(card, "work", options, content)
        assertTrue(facts.any { "no longer" in it.text }, "the note stays in the facts: $facts")
        assertTrue(facts.any { it.text == bakerText }, "the pick stays in the facts: $facts")
        // an unrelated note is never flagged
        val unrelated = CharacterCard(name = "Mira", work = "They used to live by the sea.",
            picks = mapOf("work" to listOf("work_baker")))
        assertTrue(Facts.contradictions(unrelated, options, content).none { it.kind == "note_and_pick" })
    }

    @Test fun profileHashIsDeterministicAcrossMapOrderLocaleAndTemporaryDraftIds() {
        val a = CharacterCard(name = "Mira", userName = "Alex", interests = "Baking", relationshipKind = "close friend",
            picks = linkedMapOf("interests" to listOf(bakingId), "appearance" to listOf("appearance_detail_glasses")))
        val bCard = CharacterCard(name = "Mira", userName = "Alex", interests = "Baking", relationshipKind = "close friend",
            picks = linkedMapOf("appearance" to listOf("appearance_detail_glasses"), "interests" to listOf(bakingId)))
        val e = engine()
        assertEquals(e.profileDraft.sourceHash(a), e.profileDraft.sourceHash(bCard),
            "map serialization order is irrelevant")
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr"))
            assertEquals(e.profileDraft.sourceHash(a), e.profileDraft.sourceHash(bCard), "device locale is irrelevant")
        } finally {
            Locale.setDefault(before)
        }
        // two typed-week cards with the same facts and different temporary activity ids hash the same
        fun act(id: String, title: String, meaning: String) = WeekActivity(id = id, kind = WeekKinds.JOB, title = title,
            choices = listOf(WeekChoice(instanceId = "${'$'}id_c", id = "work_baker", questionId = "job_role",
                question = "What do they do?", label = "Baker", meaning = meaning)))
        val w1 = CharacterCard(name = "Mira", week = WeekPlan(activities = listOf(
            act("act_1", "Baker", bakerText), act("act_2", "Teacher", teacherText))))
        val w2 = CharacterCard(name = "Mira", week = WeekPlan(activities = listOf(
            act("tmp_9", "Baker", bakerText), act("tmp_7", "Teacher", teacherText))))
        assertEquals(Facts.profileSource(w1, options, content), Facts.profileSource(w2, options, content))
        assertEquals(e.profileDraft.sourceHash(w1), e.profileDraft.sourceHash(w2),
            "temporary draft ids never change the profile hash")
        // reordering that changes the lead affects only outputs that display a lead
        val swapped = w1.copy(week = WeekPlan(activities = listOf(
            act("act_2", "Teacher", teacherText), act("act_1", "Baker", bakerText))))
        assertTrue(WeekFacts.summaryLines(w1, content, options) != WeekFacts.summaryLines(swapped, content, options),
            "the lead changed in the summary lines")
        assertEquals(e.profileDraft.sourceHash(w1), e.profileDraft.sourceHash(swapped),
            "the profile lists every fact, so a reorder does not dirty it")
        assertTrue(e.profileDraft.sourceHash(w1) != e.profileDraft.sourceHash(
            w1.copy(week = WeekPlan(activities = listOf(act("act_1", "Baker", bakerText))))),
            "a newly selected assertion dirties the profile")
        // untouched legacy card keeps the clean status of its old prose-only hash
        val legacy = CharacterCard(name = "Mira", userName = "Alex", interests = "Baking and climbing")
        val legacyBody = "THE CARD\n" + suggestContext(legacy, b.tags.tags, emptyList(), emptyList())
        val legacyHash = UpdateSignature.sha256Hex(
            (legacyBody + "\n\nNAME: Mira\nUSER: Alex").toByteArray(Charsets.UTF_8))
        assertEquals(legacyHash, e.profileDraft.sourceHash(legacy), "the old formula still holds for a legacy card")
        assertFalse(e.profileDraft.outOfDate(legacy.copy(profileSource = legacyHash)))
    }

    @Test fun earlyReplyBranchesStayMinimalAndPhotoUsesAppearancePicks() {
        val card = CharacterCard(name = "Mira", age = "34", personality = "warm",
            appearance = "", biography = "They studied history at college.",
            picks = mapOf("appearance" to listOf("appearance_detail_glasses"),
                "interests" to listOf(bakingId), "biography" to listOf("biography_setback_retake_year")))
        val photo = SelectiveContext.select(card, ReadResult(picture = true),
            user("send me a selfie"), emptyList(), options = options, weekContent = content)
        assertEquals("photo", photo.mode)
        assertTrue("How you look: $glassesText" in photo.card, photo.card)
        assertFalse("Interests:" in photo.card || "Life so far:" in photo.card || "studied history" in photo.card)
        assertTrue(photo.selectedFacts.single { it.id == "appearance:pick:appearance_detail_glasses" }.fromPick)
        val glance = SelectiveContext.select(card, ReadResult(), user("hey, you around?"), emptyList(),
            options = options, weekContent = content)
        assertEquals("greeting", glance.mode)
        for (piece in listOf("Interests:", "How you look:", "Life so far:")) {
            assertFalse(piece in glance.card, "a greeting keeps only identity and voice: $piece in ${glance.card}")
        }
        val crisis = SelectiveContext.select(card, ReadResult(crisis = true), user("i feel awful"), emptyList(),
            options = options, weekContent = content)
        assertEquals("sensitive", crisis.mode)
        for (piece in listOf("Interests:", "How you look:", "Life so far:")) {
            assertFalse(piece in crisis.card, "a sensitive moment stays minimal: $piece in ${crisis.card}")
        }
        // pictures: appearance picks resolve, a stale generated look is excluded, biography stays out
        val accepted = Facts.acceptDraft(card.copy(picks = mapOf("appearance" to listOf("appearance_hair_short_dark"))),
            "appearance", "Old straight hair.", listOf("appearance_hair_short_dark"), options, content)
        val staleLook = accepted.copy(picks = mapOf("appearance" to listOf("appearance_detail_glasses")))
        val line = AppearanceSheet.line(staleLook, options)
        assertTrue(glassesText.trimEnd('.') in line, line)
        assertFalse("Old straight hair" in line, line)
        val prompt = assertIs<ImageSanitiser.Outcome.Ok>(PicturePrompt.forCard(card, options, "at a window"))
        assertTrue("round glasses" in prompt.prompt.lowercase(), prompt.prompt)
        assertFalse("studied history" in prompt.prompt, "biography never reaches an image request: ${prompt.prompt}")
        assertFalse("bake bread" in prompt.prompt, "an interest never reaches an image request: ${prompt.prompt}")
    }

    @Test fun structuralStudioEditIsOneHistoryItemAndBibleEditsStaysTextFields() = runTest {
        val e = engine()
        val before = CharacterCard(name = "Mira", work = "college student",
            picks = mapOf("work" to listOf("work_baker")),
            fieldDrafts = mapOf("work" to FieldDraft(listOf("work_baker"), "rev", false)))
        e.saveCharacter(before)
        val after = before.copy(picks = mapOf("work" to listOf("work_teacher")),
            fieldDrafts = mapOf("work" to FieldDraft(listOf("work_teacher"), "rev2", false)))
        assertEquals(emptyMap<String, String>(), e.evolution.bibleEdits(before, after), "bibleEdits stays the text fields only")
        assertTrue("picks changed" in e.evolution.structuralChanges(before, after))
        assertTrue("draft sources changed" in e.evolution.structuralChanges(before, after))
        assertEquals(after, e.evolution.withBible(after, before), "withBible never reverts structural fields")
        val id = assertNotNull(e.evolution.saveStudioEdit(after))
        val history = e.evolution.history()
        assertEquals(1, history.size, "a structural edit is one History item")
        assertEquals(id, history.single().id)
        assertTrue("picks" in history.single().cardPatch!!.fields)
        assertTrue("fieldDrafts" in history.single().cardPatch!!.fields)
        assertTrue(e.evolution.undo(id), "Undo restores the structural change")
        assertEquals(before, e.character())
    }

    @Test fun normalSyncSnapshotUsesTheSameResolvedFacts() {
        val store = InMemoryStore()
        val clock = FixedClock(0)
        val personalityPick = "personality_first_impression_warm"
        val personalityText = options.getValue("personality").byId(personalityPick)!!.text
        val card = CharacterCard(name = "Mira", userName = "Alex", relationship = "", relationshipKind = "partner",
            picks = mapOf("interests" to listOf(bakingId), "personality" to listOf(personalityPick)))
        store.put(CompanionEngine.KEY_CHARACTER, lenientJson.encodeToString(CharacterCard.serializer(), card))
        val bridge = IntimacyBridge(store, clock, { UserSettings(intimacyModule = true) },
            options = { options }, weekContent = { content })
        val json = bridge.snapshotJson()
        assertTrue(bakingText in json, "the picked-only interest resolves into the snapshot: $json")
        assertTrue(personalityText in json, "the picked-only personality resolves too: $json")
        assertTrue("\"relationship\":\"partner\"" in json, "the actual relationship kind is used when the label is blank")
        // profile freshness includes personality picks as well
        val e = engine()
        val source = e.profileDraft.sourceOf(card)
        assertTrue("personality:pick:$personalityPick" in source && personalityText in source, source)
    }

    @Test fun draftApplyRechecksTheLatestSavedStateAndUnrelatedEditsSurvive() = runTest {
        val e = engine()
        val saved = CharacterCard(name = "Mira", city = "Pune", personality = "Warm")
        e.saveCharacter(saved)
        // a draft whose affected terms are empty never needs a provider call
        val after = saved.copy(personality = "Warm and steady")
        val draft = assertNotNull(e.evolution.draftFromEdits(mapOf("personality" to "Warm and steady"),
            "Edited in test", cardAfter = after))
        // unrelated manual edits happen after the draft was made
        assertTrue(e.saveCharacter(saved.copy(personality = "Warm and calm", city = "Mumbai")))
        val conflicts = e.evolution.draftConflicts(draft.id)
        assertEquals(1, conflicts.size)
        assertEquals("personality", conflicts.single().field)
        assertEquals("Warm and calm", conflicts.single().saved)
        assertEquals("Warm and steady", conflicts.single().proposed)
        assertNull(e.evolution.applyDraft(draft.id), "a conflicting path is not overwritten silently")
        assertEquals("Warm and calm", e.character().personality)
        // choosing again on that path lets it apply; the unrelated city change survives
        assertNotNull(e.evolution.rebaseDraftField(draft.id, "personality", keepProposed = true))
        assertTrue(e.evolution.draftConflicts(draft.id).isEmpty())
        assertNotNull(e.evolution.applyDraft(draft.id))
        val now = e.character()
        assertEquals("Warm and steady", now.personality)
        assertEquals("Mumbai", now.city, "an unrelated manual change survives the stale draft")
        // a field already set to the proposed value is a true no-op, not a conflict
        val draft2 = assertNotNull(e.evolution.draftFromEdits(mapOf("personality" to "Bright"),
            "Edited in test", cardAfter = now.copy(personality = "Bright")))
        assertTrue(e.saveCharacter(now.copy(personality = "Bright")))
        assertTrue(e.evolution.draftConflicts(draft2.id).isEmpty(), "an already-applied value is a no-op")
        // a whole-card draft with a skipped edit applies the structural change but not the skipped path
        val base = e.character()
        val whole = base.copy(personality = "Gentle", picks = mapOf("interests" to listOf(bakingId)))
        val draft3 = assertNotNull(e.evolution.draftFromEdits(mapOf("personality" to "Gentle"),
            "Edited in test", cardAfter = whole))
        e.evolution.setFieldDecision(draft3.id, "personality", accept = false)
        assertNotNull(e.evolution.applyDraft(draft3.id))
        assertEquals("Bright", e.character().personality, "a skipped edit is not applied through the whole card")
        assertEquals(listOf(bakingId), e.character().picks["interests"], "the structural change is applied")
    }
}
