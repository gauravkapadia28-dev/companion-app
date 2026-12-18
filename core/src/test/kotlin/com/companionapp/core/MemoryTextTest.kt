package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals

class MemoryTextTest {
    @Test fun surenessInPlainWords() {
        assertEquals("remembers clearly", MemoryText.sure(Recollection.SURE))
        assertEquals("would check lightly", MemoryText.sure(Recollection.HEDGE))
        assertEquals("would ask again", MemoryText.sure(Recollection.ASK_AGAIN))
    }
}
