package com.companionapp.core

/** Plain words for what they remember, on the list and on a memory's own screen. */
object MemoryText {
    /** Who a memory comes from, in the companion's name. */
    fun origin(m: Memory, name: String): String = when {
        m.isGuess -> "$name’s guess"
        m.source == Memory.SOURCE_YOU || m.sourceIds.isEmpty() -> "You told $name"
        m.sourceIds.size == 1 -> "You told $name · 1 message"
        else -> "You told $name · ${m.sourceIds.size} messages"
    }

    /** How sure they are of a memory today. */
    fun sure(r: Recollection): String = when (r) {
        Recollection.SURE -> "remembers clearly"
        Recollection.HEDGE -> "would check lightly"
        Recollection.ASK_AGAIN -> "would ask again"
    }
}
