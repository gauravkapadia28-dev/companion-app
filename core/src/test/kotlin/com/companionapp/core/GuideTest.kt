package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GuideTest {
    @Test fun topicsAreUsableAndUnique() {
        assertTrue(Guide.topics.size >= 40)
        assertEquals(Guide.topics.size, Guide.topics.map { it.id }.toSet().size)
        Guide.topics.forEach { t ->
            assertTrue(t.steps.isNotEmpty() && t.question.isNotBlank(), t.id)
            t.destinations.forEach { assertEquals(it, GuideDestination.fromId(it.name), t.id) }
        }
        GuideContext.entries.forEach { c ->
            assertEquals(c.topicIds.size, Guide.forContext(c).size, c.name)
        }
    }

    @Test fun everyQuestionFindsItself() {
        Guide.topics.forEach { assertEquals(it.id, Guide.search(it.question).firstOrNull()?.id, it.question) }
    }

    @Test fun replyLaterGivesBothRoutineAndPace() {
        listOf("How do I make her reply later?", "reply later", "make them reply later").forEach { q ->
            val top = Guide.search(q).take(2)
            assertEquals(setOf("reply-later-busy", "reply-later-pace"), top.map { it.id }.toSet(), q)
            assertEquals(setOf(GuideDestination.ROUTINE_HOURS, GuideDestination.HOW_THEY_TEXT),
                top.flatMap { it.destinations }.toSet())
        }
    }

    @Test fun otherWordingsMatch() {
        assertEquals("hours", Guide.search("Where do I change her hours?").first().id)
        assertEquals("backup", Guide.search("save a copy of everything").first().id)
    }

    @Test fun unknownThingsOpenNothing() {
        assertNull(GuideDestination.fromId("BANK_ACCOUNT"))
        assertNull(GuideDestination.fromId(""))
        assertEquals(emptyList(), Guide.search("purple giraffe taxes"))
        assertEquals(emptyList(), Guide.search("how do I"))
    }

    @Test fun keyEntryOffersOnlyTheKeyTopic() {
        assertEquals(listOf("keys"), Guide.forContext(GuideContext.KEYS).map { it.id })
    }
}
