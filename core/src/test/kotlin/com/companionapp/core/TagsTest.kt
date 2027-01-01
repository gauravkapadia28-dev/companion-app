package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TagsTest {
    private val readJson = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""

    private fun smallVocab() = TagVocab {
        TagsConfig(listOf(
            Tag(id = "a", label = "alpha", group = "g1", near = listOf("b"), far = listOf("c")),
            Tag(id = "b", label = "beta", group = "g1"),
            Tag(id = "c", label = "gamma", group = "g2"),
            Tag(id = "d", label = "delta", group = "g2"),
        ))
    }

    @Test fun repoTagsLoadAndAreConsistent() {
        val cfg = repoBehaviour().tags
        assertTrue(cfg.tags.size >= 250, "expected at least 250 tags, got ${cfg.tags.size}")
        val ids = cfg.tags.map { it.id }
        assertEquals(ids.size, ids.toSet().size, "ids are unique")
        val labels = cfg.tags.map { it.label.trim().lowercase() }
        assertEquals(labels.size, labels.toSet().size, "labels are unique")
        val idSet = ids.toSet()
        for (t in cfg.tags) {
            for (n in t.near) assertTrue(n in idSet, "${t.id} near ${n} is dangling")
            for (f in t.far) assertTrue(f in idSet, "${t.id} far ${f} is dangling")
        }
    }

    @Test fun rankPutsNearAboveUnrelatedAndHidesFar() {
        val v = smallVocab()
        val ranked = v.rank(listOf("alpha"))
        val ids = ranked.map { it.id }
        assertTrue(ids.indexOf("b") < ids.indexOf("d"), "near tag above unrelated: $ids")
        assertFalse("c" in ids, "far tag hidden: $ids")
        assertFalse("a" in ids, "picked tag excluded")
        val all = v.rank(listOf("alpha"), showAll = true).map { it.id }
        assertTrue("c" in all, "far tag shown with showAll: $all")
    }

    @Test fun rankWithNothingPickedSpreadsAcrossGroups() {
        val v = smallVocab()
        val ids = v.rank(emptyList(), limit = 4).map { it.id }
        assertEquals(listOf("a", "c", "b", "d"), ids)
    }

    @Test fun filterByPrefixAkaAndExcludesPicked() {
        val v = TagVocab {
            TagsConfig(listOf(
                Tag(id = "1", label = "night owl", aka = listOf("nocturnal")),
                Tag(id = "2", label = "early bird"),
                Tag(id = "3", label = "night person"),
            ))
        }
        val night = v.filter("night", emptyList()).map { it.label }
        assertEquals(listOf("night owl", "night person"), night, "label prefix before whole-word match")
        assertEquals(listOf("night owl"), v.filter("noct", emptyList()).map { it.label }, "aka prefix")
        assertTrue(v.filter("night", listOf("night owl")).none { it.label == "night owl" }, "picked excluded")
        assertTrue(v.filter("   ", emptyList()).isEmpty(), "blank query gives nothing")
    }

    @Test fun filterMatchesWholeQueryEndingInPunctuation() {
        val v = TagVocab {
            TagsConfig(listOf(
                Tag(id = "1", label = "fluent in C++"),
                Tag(id = "2", label = "fluent in C++17"),
            ))
        }
        assertEquals(listOf("1"), v.filter(" c++ ", emptyList()).map { it.id })
    }

    @Test fun parseFormatRoundTripAndDedupe() {
        val v = smallVocab()
        val parsed = v.parse("  Night Owl , night owl, , custom tag ")
        assertEquals(listOf("Night Owl", "custom tag"), parsed)
        assertEquals("Night Owl, custom tag", v.format(parsed))
        assertEquals(parsed, v.parse(v.format(parsed)))
    }

    @Test fun phrasesForKnownAndCustom() {
        val v = TagVocab {
            TagsConfig(listOf(
                Tag(id = "1", label = "night owl", prompt = "You stay up late and think best after midnight."),
                Tag(id = "2", label = "quiet"),
            ))
        }
        assertEquals(listOf("You stay up late and think best after midnight.", "You are quiet.", "You are my own tag."),
            v.phrases(listOf("night owl", "quiet", "my own tag")))
    }

    @Test fun cardTextIncludesTagPrompt() {
        val base = repoBehaviour()
        val b = Behaviour(base.version, base.prompts, base.models, base.timing, base.voice, base.guardrails,
            base.memory, base.life, base.outreach, base.scout, base.evolution, base.testing, base.loops, base.shaping,
            TagsConfig(listOf(Tag(id = "night_owl", label = "night owl", prompt = "You stay up late and think best after midnight."))))
        val store = InMemoryStore()
        val clock = FixedClock(0)
        val e = CompanionEngine(store, Router(FakeClient { _, _ -> "ok" }, store, { b }, { UserSettings() }, clock),
            { b }, { UserSettings() }, clock, Random(1))
        val card = CharacterCard(name = "Riya", tags = "night owl")
        assertTrue(e.cardTextFor(card).contains("You stay up late and think best after midnight."))
    }

    @Test fun tagAssistMapsToVocabularyAndDropsPicked() = runTest {
        val base = repoBehaviour()
        val b = Behaviour(base.version, base.prompts, base.models, base.timing, base.voice, base.guardrails,
            base.memory, base.life, base.outreach, base.scout, base.evolution, base.testing, base.loops, base.shaping,
            TagsConfig(listOf(
                Tag(id = "night_owl", label = "night owl", aka = listOf("nocturnal")),
                Tag(id = "picked_one", label = "picked one", aka = listOf("already chosen")),
                Tag(id = "calm", label = "calm", aka = listOf("laid-back")),
            )))
        val client = FakeClient { _, _ ->
            """{"tags":[" NOCTURNAL ","picked one","already chosen"," laid-back ","bad phrase with too many words"]}"""
        }
        val store = InMemoryStore()
        val clock = FixedClock(0)
        val e = CompanionEngine(store, Router(client, store, { b }, { UserSettings() }, clock),
            { b }, { UserSettings() }, clock, Random(1))
        e.saveCharacter(CharacterCard(name = "Riya"))
        val out = e.tagAssist.suggest(e.character(), "", listOf("picked one", "laid-back"))
        assertEquals(listOf("night owl"), out)
    }

    @Test fun repoTagsFarEdgesAreSymmetric() {
        val cfg = repoBehaviour().tags
        val byId = cfg.tags.associateBy { it.id }
        for (t in cfg.tags) {
            for (f in t.far) {
                val other = byId.getValue(f)
                assertTrue(t.id in other.far, "${t.id} far ${f}, but ${f} does not name ${t.id} far")
            }
        }
    }

    @Test fun tagVocabHiddenIsBidirectional() {
        val v = TagVocab {
            TagsConfig(listOf(
                Tag(id = "a", label = "alpha", far = listOf("b")),
                Tag(id = "b", label = "beta"),
            ))
        }
        assertTrue("b" in v.hidden(listOf("alpha")), "picking alpha hides beta")
        assertTrue("a" in v.hidden(listOf("beta")), "picking beta hides alpha")
    }

    @Test fun tagVocabFilterExcludesSameMutexGroup() {
        val v = TagVocab {
            TagsConfig(listOf(
                Tag(id = "quick", label = "quick reply", mutexGroup = "reply_pace"),
                Tag(id = "slow", label = "slow reply", mutexGroup = "reply_pace"),
                Tag(id = "mornings", label = "slow mornings"),
            ))
        }
        assertEquals(listOf("slow reply", "slow mornings"), v.filter("slow", emptyList()).map { it.label })
        assertEquals(listOf("slow mornings"), v.filter("slow", listOf("quick reply")).map { it.label },
            "same mutex group is excluded from filter")
    }

    @Test fun removedVoiceNoteTagAbsentFromRepoTags() {
        val cfg = repoBehaviour().tags
        assertTrue(cfg.tags.none { it.id == "com_long_audio_messages" }, "the removed voice-note tag id is gone")
        assertTrue(cfg.tags.none { t -> RemovedTags.isRemoved(t.label) || t.aka.any { RemovedTags.isRemoved(it) } },
            "no removed voice-note or meme wording remains")
    }

    @Test fun zeroCollidingAkaAliasesInRepoTags() {
        val cfg = repoBehaviour().tags
        val labels = cfg.tags.map { it.label.trim().lowercase() }.toSet()
        val owner = mutableMapOf<String, String>()
        for (t in cfg.tags) {
            for (raw in t.aka) {
                val aka = raw.trim().lowercase()
                assertTrue(aka.isNotEmpty(), "${t.id} has a blank alias")
                assertTrue(aka !in labels, "${t.id} alias '$raw' collides with a tag label")
                val prev = owner.put(aka, t.id)
                assertTrue(prev == null, "alias '$raw' collides between $prev and ${t.id}")
            }
        }
    }

    @Test fun tagSuggestPromptRendersCharacterNameWithoutSingleBraces() = runTest {
        val base = repoBehaviour()
        val store = InMemoryStore()
        val clock = FixedClock(0)
        val client = FakeClient { _, _ -> """{"tags":["warm"]}""" }
        val e = CompanionEngine(store, Router(client, store, { base }, { UserSettings() }, clock),
            { base }, { UserSettings() }, clock, Random(1))
        e.saveCharacter(CharacterCard(name = "Riya"))
        e.tagAssist.suggest(e.character(), "", emptyList())
        val system = client.calls.last().second.first { it.role == "system" }.content
        assertTrue(system.contains("Riya"), "character name is rendered: $system")
        assertFalse(system.contains("{name}"), "no literal single-brace placeholder remains: $system")
        assertFalse(system.contains("{{name}}"), "no unfilled placeholder remains: $system")
    }
}
