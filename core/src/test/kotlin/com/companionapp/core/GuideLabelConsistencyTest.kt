package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Phase 6 (P6-01): Guide label consistency, aliases, and retired label checks. */
class GuideLabelConsistencyTest {
    @Test fun memoryForgetStepUsesForgetNotDelete() {
        val memoryTopics = Guide.topics.filter { "memory" in it.id || GuideDestination.MEMORY in it.destinations }
        assertTrue(memoryTopics.isNotEmpty())
        for (topic in memoryTopics) {
            for (step in topic.steps) {
                assertFalse("tap \u201cDelete\u201d" in step, "Stale 'tap Delete' in ${topic.id}: $step")
                assertFalse("tap \"Delete\"" in step, "Stale 'tap Delete' in ${topic.id}: $step")
            }
        }
        val fixMemory = Guide.topics.first { it.id == "fix-memory" }
        assertTrue(fixMemory.steps.any { "Forget" in it }, "fix-memory should reference Forget")
    }

    @Test fun everyGuideTopicUsesKnownDestination() {
        val known = GuideDestination.entries.toSet()
        for (topic in Guide.topics) {
            for (dest in topic.destinations) {
                assertTrue(dest in known, "Unknown destination $dest in ${topic.id}")
            }
        }
    }

    @Test fun replyLaterReturnsBothRoutineAndPace() {
        val results = Guide.search("reply later")
        val dests = results.flatMap { it.destinations }.toSet()
        assertTrue(GuideDestination.ROUTINE_HOURS in dests, "reply later should include ROUTINE_HOURS")
        assertTrue(GuideDestination.HOW_THEY_TEXT in dests, "reply later should include HOW_THEY_TEXT")
    }

    @Test fun renamedAliasesResolveSafely() {
        assertEquals(GuideDestination.ROUTINE_HOURS, Guide.resolve("routines"))
        assertEquals(GuideDestination.HOW_THEY_TEXT, Guide.resolve("reply_pace"))
        assertEquals(GuideDestination.WHO_ARE, Guide.resolve("edit_details"))
        assertEquals(GuideDestination.PROFILE_SEARCH, Guide.resolve("profile_search"))
        assertNull(Guide.resolve("nonexistent_screen"))
    }

    @Test fun retiredLabelsAbsentFromGuide() {
        val allText = Guide.topics.joinToString("\n") { t ->
            listOf(t.question, t.steps.joinToString(" "), t.wordings.joinToString(" ")).joinToString(" ")
        }
        assertFalse("The model that reads your messages" in allText, "Retired label 'The model that reads your messages' found in Guide")
        assertFalse("Make pictures of their day" in allText, "Retired label 'Make pictures of their day' found in Guide")
    }
}
