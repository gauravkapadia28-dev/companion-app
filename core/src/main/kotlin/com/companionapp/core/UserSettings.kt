package com.companionapp.core

import kotlinx.serialization.Serializable

/** What the phone's settings screen changes. Null means "use the behaviour layer's default". */
@Serializable
data class UserSettings(
    val replyModel: String? = null,
    val readModel: String? = null,
    val jobModels: Map<String, String> = emptyMap(),
    val dailyCapUsd: Double? = null,
    /** Show "Seen" under your messages when it has noticed them. */
    val readReceipts: Boolean = true,
    /** One slip in this many messages; 0 turns slips off. */
    val slipOneIn: Double? = null,
    val wordsPerMinute: Double? = null,
    /** Pace replies like a person. Off makes it answer at once (useful for testing). */
    val pacing: Boolean = true,
)
