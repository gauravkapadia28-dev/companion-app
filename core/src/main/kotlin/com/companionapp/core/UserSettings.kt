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
    /** How often it re-asks about things: 0.5 less, 1 normal, 2 more. Minor details are always re-asked more. */
    val reaskScale: Double = 1.0,
    /** Let it occasionally forget something bigger, as people do. */
    val forgetBigThings: Boolean = true,
    /** Never forget things that would hurt to forget, such as an allergy or a bereavement. */
    val protectSensitiveMemories: Boolean = true,
    /** Let it be put out when you give it a real reason (never for being away). */
    val friction: Boolean = true,
)
