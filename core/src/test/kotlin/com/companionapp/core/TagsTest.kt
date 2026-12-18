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
}
