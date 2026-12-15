package com.companionapp.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AuditFixesTest {
    private fun zeroRandom() = object : Random() {
        override fun nextBits(bitCount: Int): Int = 0
    }

    @Test
    fun omissionEditsTheCoreOfAPunctuatedToken() {
        val slips = Slips({ SlipConfig(substitution = 0.0, omission = 1.0, insertion = 0.0) }, zeroRandom())

        assertEquals(SlipResult(listOf("((hllo!))"), true, null), slips.apply(listOf("((hello!))"), 1.0))
    }

    @Test
    fun insertionDoublesALetterInsteadOfLeadingPunctuation() {
        val slips = Slips({ SlipConfig(substitution = 0.0, omission = 0.0, insertion = 1.0) }, zeroRandom())

        assertEquals(SlipResult(listOf("((hhello!))"), true, null), slips.apply(listOf("((hello!))"), 1.0))
    }

    @Test
    fun skewedDrawRejectsNonpositiveUnorderedAndNonfiniteBounds() {
        val timing = TimingModel({ error("No timing config needed for skewed draws") }, Random(1))
        val invalid = listOf(
            Triple(0.0, 1.0, 2.0),
            Triple(-1.0, 1.0, 2.0),
            Triple(2.0, 1.0, 3.0),
            Triple(1.0, 3.0, 2.0),
            Triple(1.0, Double.NaN, 2.0),
            Triple(1.0, 2.0, Double.POSITIVE_INFINITY),
        )

        for ((lo, median, hi) in invalid) {
            assertFailsWith<IllegalArgumentException> { timing.skewed(lo, median, hi) }
        }
        assertEquals(2.0, timing.skewed(2.0, 2.0, 2.0))
    }

    @Test
    fun jsonExtractionSkipsInvalidBraceCandidatesAndRespectsQuotedBraces() {
        val expected = JsonObject(mapOf("text" to JsonPrimitive("a } and a {")))
        val valid = """{"text":"a } and a {"}"""

        assertEquals(expected, extractJsonObject("""Draft {"broken": } then $valid"""))
        assertEquals(expected, extractJsonObject("Unclosed { followed by $valid"))
        assertNull(extractJsonObject("""Only {"broken": }"""))
    }
}
