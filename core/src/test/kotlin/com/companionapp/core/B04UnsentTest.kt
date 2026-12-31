package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** B04.3: the unsent photo comes back for the same person only. */
class B04UnsentTest {
    @Test fun thePhotoSurvivesAReopen() {
        val store = InMemoryStore()
        PhotoDraft.save(store, 3, "/files/images/1.jpg")
        assertEquals("/files/images/1.jpg", PhotoDraft.restore(store, 3))
        assertEquals("/files/images/1.jpg", PhotoDraft.restore(store, 3), "reading does not consume it")
    }

    @Test fun removingOrSendingForgetsIt() {
        val store = InMemoryStore()
        PhotoDraft.save(store, 3, "/files/images/1.jpg")
        PhotoDraft.save(store, 3, null)
        assertNull(PhotoDraft.restore(store, 3))
    }

    @Test fun anotherInstallationOrPersonNeverGetsIt() {
        val store = InMemoryStore()
        PhotoDraft.save(store, 3, "/files/images/1.jpg")
        assertNull(PhotoDraft.restore(store, 4))
        LinkState.replaceForNewPerson(store)
        assertNull(PhotoDraft.restore(store, 3))
    }
}
