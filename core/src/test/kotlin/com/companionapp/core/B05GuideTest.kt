package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** B05: the unified bundled guide. Offline, and reading it changes nothing. */
class B05GuideTest {
    @Test fun everyLinkOpensAnInstalledScreen() {
        val known = GuideDestination.entries.toSet()
        Guide.topics.flatMap { it.destinations }.forEach { assertTrue(it in known) }
        assertEquals(Guide.topics.size, Guide.topics.map { it.id }.toSet().size)
    }

    @Test fun renamedLinksStillArriveAndUnknownOnesOpenNothing() {
        assertEquals(GuideDestination.WHO_ARE, Guide.resolve("edit_details"))
        assertEquals(GuideDestination.ROUTINE_HOURS, Guide.resolve(" Routines "))
        assertEquals(GuideDestination.HOW_THEY_TEXT, Guide.resolve("reply_pace"))
        assertEquals(GuideDestination.PROFILE_SEARCH, Guide.resolve("profile_search"))
        assertEquals(GuideDestination.PROFILE_SEARCH, Guide.resolve("search"))
        assertNull(Guide.resolve("delete_everything"))
        assertNull(Guide.resolve("https://example.test/settings"))
        assertNull(Guide.resolve(""))
    }

    @Test fun replyLaterOffersBothAndChangesNeither() {
        val matches = Guide.search("How do I make her reply later?")
        val dests = matches.flatMap { it.destinations }.toSet()
        assertTrue(GuideDestination.ROUTINE_HOURS in dests, "expected ROUTINE_HOURS in $dests")
        assertTrue(GuideDestination.HOW_THEY_TEXT in dests, "expected HOW_THEY_TEXT in $dests")
    }

    @Test fun herHoursLeadToRoutine() {
        val matches = Guide.search("Where do I change her hours?")
        assertTrue(matches.any { GuideDestination.ROUTINE_HOURS in it.destinations })
    }

    @Test fun anUncoveredQuestionMatchesNothing() {
        assertTrue(Guide.search("teleportation").isEmpty())
    }
}
