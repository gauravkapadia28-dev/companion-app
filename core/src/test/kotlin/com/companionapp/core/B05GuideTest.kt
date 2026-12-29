package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** B05: the bundled guide. Offline, and reading it changes nothing. */
class B05GuideTest {
    @Test fun everyLinkOpensAnInstalledScreen() {
        EditorGuide.topics.flatMap { it.links }.forEach { assertEquals(it.to, EditorGuide.resolve(it.to)?.id) }
        assertEquals(EditorGuide.topics.size, EditorGuide.topics.map { it.id }.toSet().size)
    }

    @Test fun renamedLinksStillArriveAndUnknownOnesOpenNothing() {
        assertEquals(EditorGuide.Destination.WHO, EditorGuide.resolve("edit_details"))
        assertEquals(EditorGuide.Destination.ROUTINE, EditorGuide.resolve(" Routines "))
        assertEquals(EditorGuide.Destination.TEXTING, EditorGuide.resolve("reply_pace"))
        assertNull(EditorGuide.resolve("delete_everything"))
        assertNull(EditorGuide.resolve("https://example.test/settings"))
        assertNull(EditorGuide.resolve(""))
    }

    @Test fun replyLaterOffersBothAndChangesNeither() {
        val topic = EditorGuide.search("How do I make her reply later?").first()
        assertEquals("reply_later", topic.id)
        assertEquals(listOf(EditorGuide.Destination.ROUTINE, EditorGuide.Destination.TEXTING),
            topic.links.map { EditorGuide.resolve(it.to) })
        assertTrue(topic.links.all { it.why.isNotBlank() })
    }

    @Test fun herHoursLeadToRoutine() {
        assertEquals("hours", EditorGuide.search("Where do I change her hours?").first().id)
    }

    @Test fun anUncoveredQuestionMatchesNothing() {
        assertTrue(EditorGuide.search("teleportation").isEmpty())
        assertEquals(EditorGuide.topics, EditorGuide.search("  "))
    }
}
