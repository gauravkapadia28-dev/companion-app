package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Step B7: a picture's takes are recorded so they outlive the screen that made them. */
class PictureTakesTest {
    @Test fun recordsRoundTrip() {
        val store = InMemoryStore()
        val takes = listOf(
            StoredTake("meta/muse-image-2", "/images/gen_profile_1_a.jpg", 0.02),
            StoredTake("black-forest-labs/flux-3-1-image", "/images/gen_profile_1_b.jpg", null, "it didn't make a picture"),
        )
        PictureTakes.save(store, "profile_1", takes)
        assertEquals(takes, PictureTakes.load(store, "profile_1"))
        assertTrue(PictureTakes.load(store, "profile_2").isEmpty(), "nothing recorded yet")
        PictureTakes.clear(store, "profile_1")
        assertTrue(PictureTakes.load(store, "profile_1").isEmpty())
        assertNull(store.get(PictureTakes.KIND_PREFIX + "profile_1"))
    }

    @Test fun brokenJsonLoadsAsEmpty() {
        val store = InMemoryStore()
        store.put(PictureTakes.KIND_PREFIX + "chat_7", "{ not json")
        assertTrue(PictureTakes.load(store, "chat_7").isEmpty())
    }
}
