package com.companionapp.core

import kotlin.math.roundToInt

object Measurements {
    const val MIN_HEIGHT_CM = 120
    const val MAX_HEIGHT_CM = 230
    const val UNIT_CM = "cm"
    const val UNIT_FT_IN = "ft_in"
    val LEGACY_HEIGHT_PREFIX: String = "appearance_height_"

    fun isValidHeightCm(cm: Int?): Boolean = cm == null || cm in MIN_HEIGHT_CM..MAX_HEIGHT_CM

    fun validateHeightCm(cm: Int): String? =
        if (cm in MIN_HEIGHT_CM..MAX_HEIGHT_CM) null
        else "Height must be between $MIN_HEIGHT_CM cm (3'11\") and $MAX_HEIGHT_CM cm (7'7\")."

    fun cmToFtIn(cm: Int): Pair<Int, Int> {
        val totalInches = (cm / 2.54).roundToInt()
        return (totalInches / 12) to (totalInches % 12)
    }

    fun ftInToCm(feet: Int, inches: Int): Int =
        ((feet * 12 + inches) * 2.54).roundToInt()

    fun heightBand(cm: Int): String = when {
        cm < 158 -> "short"
        cm < 168 -> "slightly under average height"
        cm <= 176 -> "average height"
        cm <= 186 -> "tall"
        else -> "very tall"
    }

    fun format(cm: Int, unit: String = UNIT_CM): String {
        val (ft, inch) = cmToFtIn(cm)
        return if (unit == UNIT_FT_IN) "$ft'$inch\" ($cm cm)" else "$cm cm ($ft'$inch\")"
    }

    fun describeForPrompt(cm: Int): String {
        val (ft, inch) = cmToFtIn(cm)
        return "$cm cm tall ($ft'$inch\", ${heightBand(cm)})"
    }

    fun isLegacyHeightPick(id: String): Boolean = id.startsWith(LEGACY_HEIGHT_PREFIX)

    /** Reference-only map; never auto-applied or surfaced as a prefill banner (Q6). */
    val LEGACY_HEIGHT_REFERENCE_CM: Map<String, Int> = mapOf(
        "appearance_height_petite" to 154,
        "appearance_height_short" to 158,
        "appearance_height_short_light" to 158,
        "appearance_height_short_steady" to 158,
        "appearance_height_shortish" to 164,
        "appearance_height_just_under" to 164,
        "appearance_height_average" to 170,
        "appearance_height_average_new" to 170,
        "appearance_height_average_solid" to 170,
        "appearance_height_above_average" to 176,
        "appearance_height_tallish" to 180,
        "appearance_height_tall" to 185,
        "appearance_height_tall_light" to 185,
        "appearance_height_willowy" to 185,
        "appearance_height_very_tall" to 193,
        "appearance_height_head_taller" to 193,
    )
}
