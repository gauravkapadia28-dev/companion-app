package com.companionapp.core

import kotlin.test.*

class PrivateDetailBoundaryTest {
    @Test fun unconfirmedDetailSurvivesReopenAndCancelRestoresOriginalCard() {
        val store = InMemoryStore()
        val original = CharacterCard(name = "Nova", relationship = "")
        val tooLong = "x".repeat(241)
        val detail = DetailEdit(
            topic = "interests",
            text = tooLong,
            tags = "coast,night",
            tagFocus = true,
            tagStart = 2,
            tagEnd = 5
        )
        fun session() = ProfileEditSession(store, "nova-key", original, { 1L }, { 0 })

        val first = session()
        first.openTopic("INTERESTS")
        first.editDetail(detail)
        assertFalse(detail.valid)
        assertEquals(detail, first.draft.detail)
        first.leave()

        val reopened = session()
        assertEquals("INTERESTS", reopened.draft.topicId)
        val restored = assertNotNull(reopened.draft.detail)
        assertEquals(detail, restored)
        assertFalse(restored.valid)
        assertEquals(2, restored.tagStart)
        assertEquals(5, restored.tagEnd)
        assertTrue(restored.tagFocus)
        assertEquals("coast,night", restored.tags)

        val corrected = restored.copy(text = "x".repeat(240))
        reopened.editDetail(corrected)
        assertTrue(corrected.valid)
        assertTrue(reopened.draft.detail!!.valid)
        reopened.leave()

        val afterReopen = session()
        val correctedAfterReopen = assertNotNull(afterReopen.draft.detail)
        assertTrue(correctedAfterReopen.valid)
        afterReopen.editDetail(null)
        assertNull(afterReopen.draft.detail)
        afterReopen.leave()

        val finalReopen = session()
        assertNull(finalReopen.draft.detail)
        assertEquals(original, finalReopen.draft.card)
        finalReopen.leave()
    }
}
