package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Step 9: one context block for every suggestion, and the two helpers that suggest a field or fill the rest. */
class SuggestContextTest {
    private fun engine(
        client: OpenRouterClient, saved: CharacterCard = CharacterCard(name = "Asha", userName = "G", city = "Pune"),
        clock: FixedClock = FixedClock(0), store: InMemoryStore = InMemoryStore(), settings: UserSettings = UserSettings(),
    ): CompanionEngine {
        val b = repoBehaviour()
        return CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
            .also { it.saveCharacter(saved) }
    }

    @Test fun theContextCarriesEveryPartInOneBlock() {
        val e = engine(FakeClient { _, _ -> "{}" })
        e.life.records.saveCast(CastMember("c1", "Maya", "sister"))
        e.shaping.save(ShapingEvent("se1", title = "Losing the studio job", effectNow = "Saves more than she needs to."))
        val card = CharacterCard(
            name = "Asha", age = "29", pronouns = "she/her", relationship = "best friend", relationshipKind = "partner", stage = "close",
            userName = "G", city = "Pune", work = "Designer", home = "A flat in Baner", family = "Parents in Nashik",
            friends = "Arjun from school", personality = "Warm, teasing", tags = "quick responder", values = "Loyalty",
            interests = "Bouldering", biography = "Grew up in Nashik.",
            voice = VoiceProfile(usualWordsMin = 2, usualWordsMax = 14, maxBubbles = 3, casing = "lowercase", laugh = "hahaha",
                emoji = "😭", emojiRate = 0.1, endsWithFullStop = false),
            replyPace = "quick", textsFirst = "rarely", fixTypos = "off", usualMood = "bright")
        val ctx = e.suggestContext(card)
        for (part in listOf(
            "Name: Asha", "Home: A flat in Baner", "Family: Parents in Nashik", "Friends: Arjun from school",
            "What they are to you: best friend", "Talks like: partner, close stage",
            "How they text: 2 to 14 words a message, up to 3 bubbles; all lowercase",
            "Personality tags: quick responder (sets ", "replyPace quick",
            "Their people: Maya (sister)",
            "- Losing the studio job: How it shows now: Saves more than she needs to.",
        )) assertTrue(part in ctx, "missing '$part' in:\n$ctx")
        assertFalse("Empty fields" in ctx, "every field is filled on this card")
        // The fields still empty are named last.
        val partly = CharacterCard(name = "Asha")
        val ctx2 = e.suggestContext(partly)
        assertTrue(ctx2.endsWith("Empty fields: " + SuggestFields.empty(partly).joinToString(", ")), ctx2)
    }

    @Test fun theContextIsCappedAndPastEventsGiveWayFirst() {
        val e = engine(FakeClient { _, _ -> "{}" })
        val long = "It shows up whenever something reminds her of that year. ".repeat(2)
        repeat(40) { i -> e.shaping.save(ShapingEvent("se$i", title = "Event $i", effectNow = long)) }
        val ctx = e.suggestContext(CharacterCard(name = "Asha", personality = "Warm"))
        assertTrue(ctx.length <= 900 * 4, "the context is capped: ${ctx.length} chars")
        assertTrue("- Event 0: How it shows now:" in ctx, "the first past events stay")
        assertFalse("Event 39" in ctx, "the last past events are dropped first")
        assertTrue("Personality: Warm" in ctx, "the card's own fields stay")
    }

    @Test fun fillingFieldsInAnyOrderGivesTheSameContext() {
        val e = engine(FakeClient { _, _ -> "{}" })
        fun draft(order: List<Pair<String, String>>) = order.fold(CharacterCard()) { c, (k, v) ->
            when (k) {
                "personality" -> c.copy(personality = v); "interests" -> c.copy(interests = v)
                "city" -> c.copy(city = v); "home" -> c.copy(home = v); else -> c
            }
        }
        val fields = listOf("personality" to "Warm and wry", "interests" to "Baking", "city" to "Pune", "home" to "A flat in Baner")
        assertEquals(e.suggestContext(draft(fields)), e.suggestContext(draft(fields.reversed())))
    }

    @Test fun tagSuggestionsSeeTheDraftTheScreenHasNotTheSavedCard() = runTest {
        val client = FakeClient { _, _ -> """{"tags":["fond of maps"]}""" }
        val e = engine(client, saved = CharacterCard(name = "Asha", personality = "Saved personality"))
        val draft = CharacterCard(name = "Asha", personality = "Wry and quietly kind, just typed")
        val out = e.tagAssist.suggest(draft, "", listOf("banter"))
        assertEquals(listOf("fond of maps"), out)
        val prompt = client.calls.single().second.last().content
        assertTrue("Personality: Wry and quietly kind, just typed" in prompt, prompt)
        assertTrue("TAGS PICKED: banter" in prompt)
        assertFalse("Saved personality" in prompt, "the saved card must not leak into a draft's suggestions")
    }

    @Test fun theNightlyPlanPromptOnlySeesTheSavedCardEvenWhenAScreenHasADraft() = runTest {
        val draft = CharacterCard(name = "Draft Name", personality = "Drafted personality")
        val client = FakeClient { _, msgs ->
            val sys = msgs.first().content
            when {
                sys.contains("You plan one day in the life of") -> """{"plan":[
                    {"start":"07:20","end":"08:10","what":"getting ready","phone":"nearby","kind":"morning","note":""},
                    {"start":"09:00","end":"18:00","what":"at the studio","phone":"nearby","kind":"work","note":""},
                    {"start":"18:30","end":"22:30","what":"home","phone":"free","kind":"home","note":""}],
                  "steps":[{"id":"s1","stage":1,"text":"a step on"}],"new_story":{"title":"Learning sourdough","who":"self","kind":"hobby","text":"Bought a starter"},"new_people":[]}"""
                else -> """{"ok":true}"""
            }
        }
        val day = LocalDate.of(2027, 1, 4)
        val clock = FixedClock(FixedClock(0).at(day, LocalTime.of(21, 0)))
        val e = engine(client, saved = CharacterCard(name = "Asha", userName = "G", city = "Pune", personality = "Saved and steady"), clock = clock)
        e.life.ensureDay(day)
        // A screen is showing a draft that was never saved: the screen helpers use it, the nightly plan must not.
        e.suggestField(draft, "interests")
        e.fillRest(draft)
        assertTrue(e.life.planDay(day), "the night plan ran")
        val prompts = client.calls.map { it.second.last().content }
        assertEquals(2, prompts.count { "THE CARD\nName: Draft Name" in it }, "the two screen helpers saw the draft")
        val planPrompt = prompts.single { "TODAY'S PLAN FROM ITS ROUTINE" in it }
        assertTrue("Name: Asha" in planPrompt && "Personality: Saved and steady" in planPrompt, planPrompt.take(400))
        assertFalse("Draft Name" in planPrompt, "the nightly plan must use the saved card only")
        assertFalse("Drafted personality" in planPrompt)
    }

    @Test fun suggestFieldSendsTheDraftAndTakesSixOptions() = runTest {
        val client = FakeClient { _, _ ->
            """{"options":["Wry and warm","Quietly kind","Sharp but fair","a fourth","a fifth","a sixth","a seventh"]}"""
        }
        val e = engine(client, saved = CharacterCard(name = "Saved name", personality = "Saved personality"))
        val draft = CharacterCard(name = "Draft name", personality = "Draft personality")
        val out = e.suggestField(draft, "personality")
        assertEquals(listOf("Wry and warm", "Quietly kind", "Sharp but fair", "a fourth", "a fifth", "a sixth"), out)
        val user = client.calls.single().second.last().content
        assertTrue("Personality: Draft personality" in user, user.take(300))
        assertTrue("FIELD: personality" in user)
        assertFalse("Saved personality" in user)
        assertFalse("ALREADY SUGGESTED" in user, "nothing was shown yet, so the block is left out")
        assertEquals("field_suggest", e.store.recentCosts(10).single().job)
    }

    @Test fun detailUsesOnlyCurrentWordsAndShownIdeas() = runTest {
        val client = FakeClient { _, _ -> """{"options":["Robin","Sparrow"]}""" }
        val e = engine(client, saved = CharacterCard(name = "HiddenName", biography = "HiddenBio"))
        val edit = DetailEdit("", text = "Finch", tags = "HiddenTag",
            filing = DetailFiling(note = "HiddenNote", fieldId = "HiddenField",
                links = listOf(ProfileLink(LinkKind.EVENT, "HiddenEvent"))))
        assertEquals(listOf("Sparrow"), e.suggestDetail(edit.text, listOf("Robin")))
        val messages = client.calls.single().second
        assertTrue("CURRENT VALUE: Finch" in messages.last().content)
        assertTrue("FIELD: detail" in messages.last().content)
        assertTrue("Robin" in messages.last().content)
        assertFalse(messages.any { "Hidden" in it.content || "THE CARD" in it.content })
        assertEquals("field_suggest", e.store.recentCosts(10).single().job)
    }
    @Test fun voiceStyleSuggestsBothFieldsWithoutSavedCard() = runTest {
        val client = FakeClient { _, _ -> """{"options":["Sparrow"]}""" }
        val e = engine(client, saved = CharacterCard(name = "HiddenName", biography = "HiddenBio"))
        assertEquals(listOf("Sparrow"), e.suggestVoiceStyle(false, "Finch", listOf("Robin")))
        val emoji = client.calls.single().second
        assertTrue("FIELD: emoji they use" in emoji.last().content)
        assertTrue("CURRENT VALUE: Finch" in emoji.last().content)
        assertTrue("Robin" in emoji.last().content)
        assertFalse(emoji.any { "Hidden" in it.content || "THE CARD" in it.content })
        assertEquals(listOf("Sparrow"), e.suggestVoiceStyle(true, "Hee", listOf("Ha")))
        val laugh = client.calls.last().second
        assertTrue("FIELD: how they laugh" in laugh.last().content)
        assertTrue("CURRENT VALUE: Hee" in laugh.last().content)
        assertTrue("Ha" in laugh.last().content)
        assertFalse(laugh.any { "Hidden" in it.content || "THE CARD" in it.content })
    }

    @Test fun samplePromptIsPrivate() = runTest {
        val client = FakeClient { _, _ -> """{"options":["Robin","Sparrow"]}""" }
        val e = engine(client, saved = CharacterCard(name = "HiddenName", biography = "HiddenBio",
            samples = "HiddenSample", neverCallMe = "HiddenLimit"))
        val current = "[banter] Finch\n[comfort] Here"
        assertEquals(listOf("Sparrow"), e.suggestSample(current, listOf("Robin")))
        val messages = client.calls.single().second
        assertTrue("FIELD: sample message" in messages.last().content)
        assertTrue("CURRENT VALUE: $current" in messages.last().content)
        assertTrue("Robin" in messages.last().content)
        assertFalse(messages.any { "Hidden" in it.content || "THE CARD" in it.content })
        assertEquals("field_suggest", e.store.recentCosts(10).single().job)
    }

    @Test fun sixIdeasComeBackDifferentFromTheSeedsAndShown() = runTest {
        val client = FakeClient { _, _ ->
            """{"options":["Warm and steady","Quietly funny","Sharp-eyed","Late-night cook","Old-film fan","Reads comics","Sits quietly","Drops by"]}"""
        }
        val e = engine(client)
        val draft = CharacterCard(name = "Asha", userName = "G", age = "29", relationshipKind = "close friend",
            picks = mapOf("work" to listOf("work_baker")))
        val seeds = e.optionSeeds(draft, "personality")
        assertEquals(12, seeds.size, "twelve seed lines come from the personality catalogue")
        val out = e.suggestField(draft, "personality", shown = listOf("Warm and steady", "Something else"), seeds = seeds)
        assertEquals(listOf("Quietly funny", "Sharp-eyed", "Late-night cook", "Old-film fan", "Reads comics", "Sits quietly"), out,
            "the repeated idea is dropped and six come back")
        val user = client.calls.single().second.last().content
        assertTrue("OPTIONS ALREADY ON THE PICKER (for inspiration, suggest different things):" in user)
        seeds.forEach { assertTrue(it in user, "seed line missing from the prompt: $it") }
        assertTrue("ALREADY SUGGESTED (do not repeat):" in user)
        assertTrue("- Warm and steady" in user)
        assertTrue("- Something else" in user)
    }

    @Test fun seedsSpreadAcrossPartsAndRespectTheFilter() {
        val file = OptionFile("work", parts = listOf(OptionPart("a", "A"), OptionPart("b", "B")),
            options = listOf(
                OptionItem("w_a1", "a", "Alpha one", "A one."),
                OptionItem("w_a2", "a", "Alpha two", "A two."),
                OptionItem("w_a3", "a", "Alpha three", "A three."),
                OptionItem("w_a4", "a", "Alpha four", "A four."),
                OptionItem("w_b1", "b", "Beta one", "B one."),
                OptionItem("w_b2", "b", "Beta two", "B two."),
                OptionItem("w_b3", "b", "Beta three", "B three."),
                OptionItem("w_blocked", "a", "Blocked", "Hidden.", far = listOf("w_b1")),
            ))
        val lines = seedOptions(mapOf("work" to file), "work", setOf("w_b1"), 30, "close friend")
        val ready = seedOptions(mapOf("work" to file), "work", setOf("w_b1"), 30, "close friend", textOnly = true)
        assertEquals(lines.map { it.substringAfter(": ") }, ready)
        // Round 4, A4: a legacy far edge no longer hides an option, so the far-linked one is still a seed.
        assertEquals(7, lines.size)
        assertTrue(lines.any { "Hidden." in it }, "a legacy far edge only ranks lower; it never hides a seed: $lines")
        assertTrue(lines.none { "B one." in it }, "the picked option itself is never a seed: $lines")
        val parts = lines.map { l -> file.options.first { l.contains(it.label) }.part }
        assertEquals(setOf("a", "b"), parts.take(2).toSet(), "every part is taken from before any part repeats: $parts")
        assertEquals(parts[0], parts[2], "round-robin: one per part before a second from any part: $parts")
        assertEquals(parts[1], parts[3], "round-robin: one per part before a second from any part: $parts")
    }

    @Test fun fillRestDraftsOnlyTheEmptyFieldsKeyedByFieldName() = runTest {
        val client = FakeClient { _, _ ->
            """{"interests":"Baking and long walks","home":"A flat above a bakery","personality":"Should be ignored","oops":"not a field"}"""
        }
        val e = engine(client)
        val draft = CharacterCard(name = "Riya", personality = "Chosen already")
        val out = e.fillRest(draft)
        assertEquals(setOf("interests", "home"), out.keys, "only empty fields, keyed by field name")
        assertEquals("Baking and long walks", out["interests"])
        assertEquals("A flat above a bakery", out["home"])
        val user = client.calls.single().second.last().content
        assertTrue("EMPTY FIELDS TO DRAFT: " + SuggestFields.empty(draft).joinToString(", ") in user, user.takeLast(300))
        assertEquals("fill_rest", e.store.recentCosts(10).single().job)
        val full = CharacterCard(name = "Riya", age = "29", pronouns = "she/her", relationship = "friend", userName = "G",
            city = "Pune", work = "Designer", personality = "Warm", values = "Loyalty", interests = "Baking",
            biography = "Grew up in Pune.", home = "A flat", family = "Parents", friends = "Arjun")
        assertTrue(e.fillRest(full).isEmpty(), "nothing is asked when nothing is empty")
    }

    @Test fun badJsonGivesNothingNeverAnErrorStringInAField() = runTest {
        val e = engine(FakeClient { _, _ -> "I'm sorry, I can't help with that." })
        assertTrue(e.suggestField(CharacterCard(name = "Riya"), "personality").isEmpty())
        assertTrue(e.fillRest(CharacterCard(name = "Riya")).isEmpty())
    }

    @Test fun suggestContextIncludesHeightOnlyWhenSet() {
        val e = engine(FakeClient { _, _ -> "{}" })
        val base = CharacterCard(name = "Asha", age = "29", city = "Pune")
        val legacy = lenientJson.decodeFromString(CharacterCard.serializer(),
            """{"name":"Asha","age":"29","city":"Pune"}""")
        val without = e.suggestContext(base.copy(heightCm = null))
        assertFalse("Height:" in without, without)
        assertEquals(without, e.suggestContext(legacy), "a null height is byte-identical to a legacy card without a height field")
        assertEquals(e.profileDraft.sourceHash(base.copy(heightCm = null)), e.profileDraft.sourceHash(legacy),
            "the profile hash is unchanged when height is unset")
        val withHeight = e.suggestContext(base.copy(heightCm = 172))
        assertTrue("Height: ${Measurements.format(172)}" in withHeight, withHeight)
        assertTrue(e.profileDraft.sourceHash(base.copy(heightCm = null)) != e.profileDraft.sourceHash(base.copy(heightCm = 172)),
            "setting a height changes the profile hash")
    }

    @Test fun voiceSampleAndDetailSuggestIncludeCardContextWhenDraftProvided() = runTest {
        val client = FakeClient { _, _ -> """{"options":["Sparrow"]}""" }
        val e = engine(client, saved = CharacterCard(name = "HiddenName", biography = "HiddenBio"))
        val draft = CharacterCard(name = "DraftName", personality = "Draft personality", city = "Pune")
        e.suggestVoiceStyle(false, "Finch", listOf("Robin"), draft = draft)
        e.suggestSample("[banter] Finch", listOf("Robin"), draft = draft)
        e.suggestDetail("Finch", listOf("Robin"), draft = draft)
        assertEquals(3, client.calls.size)
        for ((_, messages) in client.calls) {
            val user = messages.last().content
            assertTrue("THE CARD" in user, user.take(300))
            assertTrue("Name: DraftName" in user, user.take(300))
            assertTrue("Personality: Draft personality" in user, user.take(300))
            assertFalse("HiddenName" in user || "HiddenBio" in user, "the saved card must not leak into a draft's suggestion")
        }
    }

    @Test fun truncatedJsonReturnsTypedFailedNotSilentEmpty() = runTest {
        val e = engine(FakeClient { _, _ -> "{\"options\":[\"Warm and wry\"," })
        val field = assertIs<SuggestResult.Failed>(e.suggestFieldResult(CharacterCard(name = "Riya"), "personality"))
        assertEquals(SuggestErrors.PARSE_MESSAGE, field.message)
        assertEquals("bad_json", field.code)
        val fill = assertIs<SuggestResult.Failed>(e.fillRestResult(CharacterCard(name = "Riya")))
        assertEquals(SuggestErrors.PARSE_MESSAGE, fill.message)
        assertEquals("bad_json", fill.code)
    }

    @Test fun aCapReachedIsThrownNotSwallowed() = runTest {
        val store = InMemoryStore()
        val clock = FixedClock(FixedClock(0).at(LocalDate.of(2027, 1, 4), LocalTime.of(10, 0)))
        val e = engine(FakeClient { _, _ -> "{}" }, clock = clock, store = store, settings = UserSettings(dailyCapUsd = 0.01))
        store.addCost(CostEntry(at = clock.now(), job = "compose", model = "m", provider = null, promptTokens = 0,
            completionTokens = 0, cachedTokens = 0, costUsd = 0.02, latencyMs = 1, ok = true))
        assertFailsWith<CapReachedException> { e.suggestField(CharacterCard(name = "Riya"), "interests") }
        assertFailsWith<CapReachedException> { e.fillRest(CharacterCard(name = "Riya")) }
    }

    @Test fun aReleaseMissingEitherNewJobIsRefused() {
        val dir = listOf(File("../behaviour"), File("behaviour")).first { it.exists() }
        val files = dir.walkTopDown().filter { it.isFile }
            .associate { it.relativeTo(dir).path.replace(File.separatorChar, '/') to it.readText() }
        val sync = BehaviourSync(InMemoryStore(), { files[it] }, FixedClock(0)) { null }
        val tag = "behaviour-v" + files.getValue("VERSION").trim()
        assertNull(sync.validate(files, tag), "the repo's own behaviour is valid")
        val root = lenientJson.parseToJsonElement(files.getValue("settings/models.json")).jsonObject
        for (job in listOf("field_suggest", "fill_rest")) {
            val jobs = root.getValue("jobs").jsonObject.filterKeys { it != job }
            val edited = JsonObject(root + ("jobs" to JsonObject(jobs)))
            val without = files + ("settings/models.json" to lenientJson.encodeToString(JsonObject.serializer(), edited))
            val why = sync.validate(without, tag)
            assertTrue(why != null && "no model for" in why && job in why, "a release without $job must be refused: $why")
        }
    }
}
