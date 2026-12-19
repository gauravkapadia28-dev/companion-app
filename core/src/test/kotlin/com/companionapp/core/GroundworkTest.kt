package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/** A card with every field filled, shared by the groundwork tests and later steps. */
object TestCards {
    fun full() = CharacterCard(
        name = "Asha", age = "29", pronouns = "she/her", relationship = "best friend", relationshipKind = "close friend", stage = "close",
        userName = "G", city = "Pune", work = "Product designer at a small studio", home = "A rented flat in Baner with one flatmate",
        family = "Parents in Nashik, a younger sister Maya", friends = "Arjun from school, a climbing group",
        personality = "Warm, teasing, a little impatient, honest even when it stings",
        tags = "quick responder, banter, night owl",
        values = "Loyalty, honesty", interests = "Bouldering, old Hindi films, filter coffee",
        biography = "Grew up in Nashik, moved to Pune for college and stayed.",
        profileText = "Asha is the friend who texts back before you've put the phone down.",
        imagePrompt = "a woman in her late twenties with short hair",
        voice = VoiceProfile(usualWordsMin = 2, usualWordsMax = 14, maxBubbles = 3, casing = "mostly-lowercase",
            laugh = "hahaha", emoji = "😭 🙄", emojiRate = 0.15, petPhrases = "no but listen", endsWithFullStop = false,
            notes = "Uses 'yaar' with close friends."),
        samples = "[banter] lol no way\n[comfort] ugh that's rough, come here\nhaha ok fine",
        neverWords = "babe", neverDo = "never talk about my ex",
    )

    /** The test card's two people and one past event. */
    fun populate(e: CompanionEngine) {
        e.life.records.saveCast(CastMember("c1", "Maya", "sister", "funny, studies law"))
        e.life.records.saveCast(CastMember("c2", "Arjun", "oldest friend", "calm, lives in Mumbai"))
        e.shaping.save(ShapingEvent("se1", title = "Losing the studio job", whenText = "two years ago",
            whatHappened = "The first studio she worked at shut down overnight.", effectNow = "Saves more than she needs to.",
            triggers = listOf("job", "layoff"), showsUp = "sometimes"))
    }
}

class GroundworkTest {
    private val day = LocalDate.of(2026, 12, 12)

    private class RecordingClient : OpenRouterClient({ "k" }) {
        val sent = mutableListOf<Pair<String, List<ChatMessage>>>()
        override suspend fun chat(model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double,
                                  policy: ProviderPolicy, reasoning: kotlinx.serialization.json.JsonObject?): LlmResult {
            sent += model to messages
            return LlmResult("{}", model, "TestProvider", 10, 5, 0, 0.0001, 5)
        }
        override suspend fun embed(model: String, inputs: List<String>, policy: ProviderPolicy): EmbedResult =
            EmbedResult(inputs.map { FakeClient.hashVector(it) }, model, "TestProvider", 1, 0.0, 1)
    }

    private fun engine(client: OpenRouterClient): CompanionEngine {
        val clock = FixedClock(FixedClock(0).at(day, LocalTime.of(20, 0)))
        val b = repoBehaviour()
        // Golden prompt template test: keep the full-card context so the template itself is pinned.
        val settings = UserSettings(selectiveContext = false)
        val store = InMemoryStore()
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(7))
        e.saveCharacter(TestCards.full())
        TestCards.populate(e)
        return e
    }

    private fun composeSystem(e: CompanionEngine): List<ChatMessage> {
        val card = e.character()
        val now = e.clock.now()
        val incoming = listOf(Message(role = Role.USER, text = "guess who got the job", createdAt = now))
        return e.composeMessages(card, LiveState(Availability.FREE, "at home", null), emptyList(), incoming, ReadResult(), "")
    }

    private fun assertFilled(where: String, text: String) {
        val i = text.indexOf("{{")
        if (i >= 0) fail("$where still has a placeholder: ${text.substring(i, minOf(text.length, i + 40))}")
    }

    @Test fun everyPromptIsFullyFilled() = runTest {
        val client = RecordingClient()
        val e = engine(client)
        composeSystem(e).forEach { assertFilled("reply prompt (${it.role})", it.content) }
        assertFilled("outreach voice prompt", e.voiceSystem(e.character()))
        // Helpers that build their own prompts: run each and check everything that went out.
        ProfileDraft(e).draft(e.character(), ProfileLength.values().first(), ProfileVoice.values().first())
        TagAssist(e).suggest(e.character(), "", listOf("banter"))
        e.shapingAssist.suggest(e.shaping.get("se1")!!, "effectNow")
        e.suggestField(e.character(), "personality")
        e.fillRest(e.character().copy(interests = "", values = ""))
        e.suggestPeople()
        e.suggestStorylines()
        e.writeFromPicks(e.character().copy(picks = mapOf("work" to listOf("work_baker"))), "work")
        assertTrue(client.sent.isNotEmpty())
        client.sent.forEach { (_, msgs) -> msgs.forEach { assertFilled("helper prompt", it.content) } }
        // Every other listed prompt: filled with the names its call sites give it.
        val b = e.behaviour()
        val given = mapOf("name" to "Asha", "user" to "G", "period" to "week", "resources" to "a helpline")
        val builtElsewhere = setOf("compose_system", "compose_situation", "outreach_write")
        Behaviour.PROMPTS.filter { it !in builtElsewhere }.forEach { p ->
            assertFilled("prompt $p", fill(b.prompt(p), given))
        }
    }

    @Test fun replyPromptMatchesGolden() {
        val e = engine(RecordingClient())
        val system = composeSystem(e).first().content
        val file = File("src/test/resources/golden/compose_system.txt")
        if (System.getenv("UPDATE_GOLDEN") == "1" || !file.exists()) {
            file.parentFile.mkdirs(); file.writeText(system)
        }
        assertEquals(file.readText(), system, "The reply prompt changed. Rerun with UPDATE_GOLDEN=1 if that was meant.")
    }

    @Test fun neverDoGuidesThePromptButNeverCutsWords() {
        val p = VoicePolisher { repoBehaviour().voice }
        val card = CharacterCard(neverWords = "babe", neverDo = "never talk about my ex")
        val out = p.polish(listOf("never talk about my ex. babe listen. ok fine"), card, tired = false)
        assertEquals(listOf("never talk about my ex. ok fine"), out, "neverDo is guidance only; neverWords still filters")
    }

    @Test fun neverListsGoToThePromptUnderTheirOwnHeadings() {
        val e = engine(RecordingClient())
        val system = composeSystem(e).first().content
        assertTrue("Words you never use:\n- babe" in system, "the words list is missing from the reply prompt")
        assertTrue("Things you don't do:\n- never talk about my ex" in system, "the things list is missing from the reply prompt")
        val voice = e.voiceSystem(e.character())
        assertTrue("Words you never use:\n- babe" in voice, "the words list is missing from the outreach prompt")
        assertTrue("Things you don't do:\n- never talk about my ex" in voice, "the things list is missing from the outreach prompt")
    }

    @Test fun emptyNeverListsLeaveNoStrayHeading() {
        val e = engine(RecordingClient())
        fun systemFor(neverWords: String, neverDo: String): String {
            e.saveCharacter(TestCards.full().copy(neverWords = neverWords, neverDo = neverDo))
            return composeSystem(e).first().content
        }
        val neither = systemFor("", "")
        assertFalse("Words you never use" in neither, "an empty words list left its heading behind")
        assertFalse("Things you don't do" in neither, "an empty things list left its heading behind")
        assertTrue("You are texting.\n\nMEMORY" in neither, "the NEVER section leaves one clean gap")

        val wordsOnly = systemFor("babe", "")
        assertTrue("Words you never use:\n- babe\n\nMEMORY" in wordsOnly)
        assertFalse("Things you don't do" in wordsOnly, "an empty things list left its heading behind")

        val thingsOnly = systemFor("", "never talk about my ex")
        assertFalse("Words you never use" in thingsOnly, "an empty words list left its heading behind")
        assertTrue("Things you don't do:\n- never talk about my ex\n\nMEMORY" in thingsOnly)

        e.saveCharacter(TestCards.full().copy(neverWords = "", neverDo = ""))
        val voice = e.voiceSystem(e.character())
        assertFalse("Words you never use" in voice)
        assertFalse("Things you don't do" in voice)
    }

    @Test fun tagVocabularyHangsTogether() {
        val dir = listOf(File("../behaviour"), File("behaviour")).first { it.exists() }
        val root = lenientJson.parseToJsonElement(File(dir, "settings/tags.json").readText()).jsonObject
        val tags = (root["tags"] as JsonArray).map { it.jsonObject }
        fun s(o: JsonObject, k: String) = (o[k] as JsonPrimitive).content
        val ids = tags.map { s(it, "id") }
        assertEquals(ids.size, ids.toSet().size, "two tags share an id")
        val labels = tags.map { s(it, "label").lowercase() }
        assertEquals(labels.size, labels.toSet().size, "two tags share a label: " + labels.groupBy { it }.filter { it.value.size > 1 }.keys)
        tags.forEach { t ->
            for (k in listOf("near", "far")) (t[k] as? JsonArray)?.forEach { ref ->
                val id = (ref as JsonPrimitive).content
                assertTrue(id in ids, "${s(t, "id")} names unknown tag $id in $k")
            }
            (t["sets"] as? JsonObject)?.forEach { (field, value) ->
                val allowed = TAG_SETS[field] ?: fail("${s(t, "id")} sets unknown field $field")
                val v = (value as JsonPrimitive).content
                assertTrue(allowed(v), "${s(t, "id")} sets $field to an unknown value $v")
            }
        }
        // Labels are what cards store, so a label may disappear (through the migration) but never change.
        val known = File("src/test/resources/fixtures/tag-labels.txt").readLines().filter { it.isNotBlank() }.toSet()
        val removed = REMOVED_TAG_LABELS.toSet()
        labels.forEach { assertTrue(it in known, "new or renamed tag label: $it") }
        (known - removed).forEach { assertTrue(it in labels, "tag label disappeared without the migration: $it") }
    }

    @Test fun tagsSetValuesAndMentionNoVoiceNotesOrReplyTimes() {
        val vocab = repoBehaviour().tags.tags
        assertTrue(vocab.none { RemovedTags.isRemoved(it.label) })
        val byLabel = vocab.associateBy { it.label }
        assertEquals("quick", byLabel["quick responder"]!!.sets["replyPace"]!!.content)
        assertEquals("rarely", byLabel["low message volume"]!!.sets["textsFirst"]!!.content)
        assertEquals(120, byLabel["night owl"]!!.sets["sleepShift"]!!.content.toInt())
        val banned = Regex("voice note|voice memo|\\bgifs?\\b|\\bmemes?\\b|within seconds|reply days|replies? (slowly|late)|\\bhours? later")
        vocab.forEach { assertTrue(!banned.containsMatchIn(it.prompt.lowercase()), "${it.label}: ${it.prompt}") }
    }

    @Test fun migrationFixtureIsTodaysShape() {
        val file = File("src/test/resources/fixtures/card-v1.json")
                val text = file.readText()
        val o = lenientJson.parseToJsonElement(text).jsonObject
        for (k in listOf("neverList", "profileInReplies", "schedule", "relationship", "tags")) assertTrue(k in o, "fixture lacks $k")
        assertEquals("best friend", (o["relationship"] as JsonPrimitive).content)
        val tags = (o["tags"] as JsonPrimitive).content
        assertTrue("voice note sender" in tags && "quick responder" in tags)
    }

    companion object {
        /** The fields a tag's `sets` entry may name, and the values each takes. */
        val TAG_SETS: Map<String, (String) -> Boolean> = mapOf(
            "replyPace" to { v -> v in setOf("quick", "steady", "slow", "patchy") },
            "textsFirst" to { v -> v in setOf("rarely", "sometimes", "often") },
            "fixTypos" to { v -> v in setOf("on", "off") },
            "usualMood" to { v -> v in setOf("bright", "even", "low-key", "changeable") },
            "emojiRate" to { v -> v.toDoubleOrNull()?.let { it in 0.0..1.0 } == true },
            "usualWordsMax" to { v -> v.toIntOrNull()?.let { it in 1..60 } == true },
            "sleepShift" to { v -> v.toIntOrNull()?.let { it in -240..240 } == true },
            "phoneAway" to { v -> v in setOf("evening", "random") },
        )
        /** Labels taken out of the vocabulary in step 2 and from cards by the migration in step 3. */
        val REMOVED_TAG_LABELS = RemovedTags.LABELS
    }
}
