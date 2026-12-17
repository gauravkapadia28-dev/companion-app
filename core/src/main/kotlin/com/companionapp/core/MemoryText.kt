package com.companionapp.core

/** Plain words for what they remember, on the list and on a memory's own screen. */
object MemoryText {
    /** How sure they are of a memory today. */
    fun sure(r: Recollection): String = when (r) {
        Recollection.SURE -> "remembers clearly"
        Recollection.HEDGE -> "would check lightly"
        Recollection.ASK_AGAIN -> "would ask again"
    }
}
