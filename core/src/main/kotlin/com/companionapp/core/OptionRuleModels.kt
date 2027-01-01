package com.companionapp.core

import kotlinx.serialization.Serializable

@Serializable
data class OptionGroup(
    val id: String,
    val kind: String = "mutex",
    val label: String = "",
)

@Serializable
data class OptionRule(
    val id: String,
    /** "excludes" (hard block + switch dialog) or "softens" (ranking/hint only). */
    val type: String = "excludes",
    val whenAll: List<String> = emptyList(),
    val whenAny: List<String> = emptyList(),
    /** Entries use prefixes "id:", "part:", or "tag:". */
    val targets: List<String> = emptyList(),
    val reason: String = "",
)

@Serializable
data class CrossOptionRules(
    val version: Int = 1,
    val rules: List<OptionRule> = emptyList(),
)
