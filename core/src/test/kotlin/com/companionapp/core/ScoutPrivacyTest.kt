package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ScoutPrivacyTest {
    @Test
    fun lowercaseNameInMemoryBlocksGeneratedQueriesRegardlessOfCase() {
        val privateMemory = Memory(
            id = 1L, kind = Memory.KIND_PERSON, about = "Jo", text = "Met zareen after work",
            importance = 3, strength = 1.0, mentions = 1, createdAt = 0L, updatedAt = 0L, lastUsedAt = 0L,
            eventAt = null, sourceIds = emptyList(), source = "chat", pinned = false, neverForget = false,
            protected = false, derivedFrom = emptyList(), embedding = null, embedModel = null,
        )
        val personaMemory = privateMemory.copy(id = 2L, about = "mira", text = "Interested in ceramics")
        val terms = scoutPersonalTerms(
            userName = "", city = "", neverSearch = "", companion = "Mira",
            memories = listOf(privateMemory, personaMemory), commonWords = listOf("met", "after", "work"),
        )

        assertEquals("zareen", scoutBlockedTerm("zareen exhibitions", terms))
        assertEquals("zareen", scoutBlockedTerm("ZAREEN's exhibitions", terms))
        assertEquals("jo", scoutBlockedTerm("JO exhibitions", terms))
        assertNull(scoutBlockedTerm("ceramics exhibitions", terms))
    }
}
