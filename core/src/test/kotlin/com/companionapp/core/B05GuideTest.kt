package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** B05: the bundled guide. Offline, and reading it changes nothing. */
class B05GuideTest {
    @Test fun everyLinkOpensAnInstalledScreen() {
        Guide.topics.flatMap { it.links }.forEach { assertEquals(it.to, Guide.resolve(it.to)?.id) }
        assertEquals(Guide.topics.size, Guide.topics.map { it.id }.toSet().size)
    }

    @Test fun renamedLinksStillArriveAndUnknownOnesOpenNothing() {
        assertEquals(Guide.Destination.ROUTINE, Guide.resolve(" Routines "))
        assertEquals(Guide.Destination.TEXTING, Guide.resolve("reply_pace"))
        assertNull(Guide.resolve("delete_everything"))
        assertNull(Guide.resolve("https://example.test/settings"))
        assertNull(Guide.resolve(""))
    }

    @Test fun replyLaterOffersBothAndChangesNeither() {
        val topic = Guide.search("How do I make her reply later?").first()
        assertEquals("reply_later", topic.id)
        assertEquals(listOf(Guide.Destination.ROUTINE, Guide.Destination.TEXTING),
            topic.links.map { Guide.resolve(it.to) })
        assertTrue(topic.links.all { it.why.isNotBlank() })
    }

    @Test fun herHoursLeadToRoutine() {
        assertEquals("hours", Guide.search("Where do I change her hours?").first().id)
    }

    @Test fun anUncoveredQuestionMatchesNothing() {
        assertTrue(Guide.search("teleportation").isEmpty())
        assertEquals(Guide.topics, Guide.search("  "))
    }
}
