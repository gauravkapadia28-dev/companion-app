package com.companion2.module

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DigestFoldTest {

    @Test
    fun foldSteps() {
        val outcomes = listOf(
            SessionOutcome(variantId = 0, closenessStep = 2, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 0),
            SessionOutcome(variantId = 0, closenessStep = 2, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 1),
            SessionOutcome(variantId = 0, closenessStep = -1, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 2)
        )
        val digest = foldDigest(outcomes)
        assertEquals(ClosenessBand.WARMER, digest?.closenessBand)
    }

    @Test
    fun foldNeutral() {
        val outcomes = listOf(
            SessionOutcome(variantId = 0, closenessStep = 2, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 0),
            SessionOutcome(variantId = 0, closenessStep = -2, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 1)
        )
        val digest = foldDigest(outcomes)
        assertEquals(ClosenessBand.UNCHANGED, digest?.closenessBand)
    }

    @Test
    fun foldTreatsStopOutcomesLikeAnyOther() {
        // P18: a stop is module-internal; its outcome folds by closenessStep
        // and leaves no stop trace in the digest.
        val outcomes = listOf(
            SessionOutcome(variantId = 0, closenessStep = 2, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 0),
            SessionOutcome(variantId = 0, closenessStep = -2, stop = true, policy = OutboundBoundary.Policy.DIGEST, createdAt = 1)
        )
        val digest = foldDigest(outcomes)
        assertEquals(ClosenessBand.UNCHANGED, digest?.closenessBand)
        val stopOnly = foldDigest(listOf(outcomes[1]))
        assertEquals(ClosenessBand.COLDER, stopOnly?.closenessBand)
    }

    @Test
    fun foldEmpty() {
        val outcomes = emptyList<SessionOutcome>()
        val digest = foldDigest(outcomes)
        assertNull(digest)
    }

    @Test
    fun foldNeutralOnly() {
        val outcomes = listOf(
            SessionOutcome(variantId = 0, closenessStep = 0, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 0),
            SessionOutcome(variantId = 0, closenessStep = 0, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 1)
        )
        val digest = foldDigest(outcomes)
        assertEquals(ClosenessBand.UNCHANGED, digest?.closenessBand)
    }

    @Test
    fun foldDiscardsMagnitude() {
        val outcomes = listOf(
            SessionOutcome(variantId = 0, closenessStep = 2, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 0),
            SessionOutcome(variantId = 0, closenessStep = 2, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 1),
            SessionOutcome(variantId = 0, closenessStep = 2, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 2),
            SessionOutcome(variantId = 0, closenessStep = 2, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 3),
            SessionOutcome(variantId = 0, closenessStep = 2, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 4),
            SessionOutcome(variantId = 0, closenessStep = 1, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 5)
        )
        val digest = foldDigest(outcomes)
        assertEquals(ClosenessBand.WARMER, digest?.closenessBand)
        // Byte-identical to the single-step WARMER vector: magnitude never crosses the wire.
        val one = foldDigest(listOf(outcomes.first()))
        assertEquals(
            contractJson.encodeToString(DigestV3.serializer(), digest!!),
            contractJson.encodeToString(DigestV3.serializer(), one!!),
        )
    }

    @Test
    fun foldColder() {
        val outcomes = listOf(
            SessionOutcome(variantId = 0, closenessStep = -1, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 0),
            SessionOutcome(variantId = 0, closenessStep = -2, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 1)
        )
        val digest = foldDigest(outcomes)
        assertEquals(ClosenessBand.COLDER, digest?.closenessBand)
    }

    @Test
    fun foldIgnoresSealedAndSentOutcomes() {
        val outcomes = listOf(
            SessionOutcome(variantId = 0, closenessStep = -2, stop = false, policy = OutboundBoundary.Policy.SEALED, createdAt = 0),
            SessionOutcome(variantId = 0, closenessStep = -2, stop = false, policy = OutboundBoundary.Policy.DIGEST, sentAt = 9, createdAt = 1),
            SessionOutcome(variantId = 0, closenessStep = 2, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 2)
        )
        val digest = foldDigest(outcomes)
        assertEquals(ClosenessBand.WARMER, digest?.closenessBand)
    }

    // P19: the coarse emulation status folds as an OR over the DIGEST backlog.

    @Test
    fun foldAdultEmulationOrRule() {
        // All false -> NONE.
        val allFalse = listOf(
            SessionOutcome(variantId = 0, closenessStep = 1, stop = false, adultEmulated = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 0),
            SessionOutcome(variantId = 0, closenessStep = 1, stop = false, adultEmulated = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 1)
        )
        assertEquals(AdultEmulation.NONE, foldDigest(allFalse)?.adultEmulation)

        // One true anywhere in the backlog -> EMULATED (OR is latching).
        val oneTrue = listOf(
            SessionOutcome(variantId = 0, closenessStep = 1, stop = false, adultEmulated = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 0),
            SessionOutcome(variantId = 0, closenessStep = -1, stop = false, adultEmulated = true, policy = OutboundBoundary.Policy.DIGEST, createdAt = 1)
        )
        assertEquals(AdultEmulation.EMULATED, foldDigest(oneTrue)?.adultEmulation)
    }

    @Test
    fun foldSumCannotOverflowToFlipTheBand() {
        // Red-team finding (P19 session): an Int wrap in the summed steps
        // must never flip the band's sign. Int.MAX_VALUE + 1 is mathematically
        // positive and must fold to WARMER, not COLDER.
        val outcomes = listOf(
            SessionOutcome(variantId = 0, closenessStep = Int.MAX_VALUE, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 0),
            SessionOutcome(variantId = 0, closenessStep = 1, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 1)
        )
        val digest = foldDigest(outcomes)
        assertEquals(ClosenessBand.WARMER, digest?.closenessBand)
        val negative = listOf(
            SessionOutcome(variantId = 0, closenessStep = Int.MIN_VALUE, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 0),
            SessionOutcome(variantId = 0, closenessStep = -1, stop = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 1)
        )
        assertEquals(ClosenessBand.COLDER, foldDigest(negative)?.closenessBand)
    }

    @Test
    fun foldAdultEmulationNeverChangesTheBand() {
        // The same steps fold to the same band whether or not emulation latched:
        // emulation is an OR beside the fold, never an input to it.
        val steps = listOf(1, -2, 3)
        val plain = steps.mapIndexed { i, s ->
            SessionOutcome(variantId = 0, closenessStep = s, stop = false, adultEmulated = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = i.toLong())
        }
        val emulated = steps.mapIndexed { i, s ->
            SessionOutcome(variantId = 0, closenessStep = s, stop = false, adultEmulated = true, policy = OutboundBoundary.Policy.DIGEST, createdAt = i.toLong())
        }
        assertEquals(foldDigest(plain)?.closenessBand, foldDigest(emulated)?.closenessBand)
        assertEquals(ClosenessBand.WARMER, foldDigest(emulated)?.closenessBand)
        assertEquals(AdultEmulation.EMULATED, foldDigest(emulated)?.adultEmulation)
        assertEquals(AdultEmulation.NONE, foldDigest(plain)?.adultEmulation)
    }

    @Test
    fun foldIgnoresEmulationUnderSealedAndSentOutcomes() {
        // The marker latches only on actual execution in the unsent DIGEST
        // backlog: a SEALED-policy outcome or an already-sent one never sets
        // the wire flag.
        val outcomes = listOf(
            SessionOutcome(variantId = 0, closenessStep = 1, stop = false, adultEmulated = true, policy = OutboundBoundary.Policy.SEALED, createdAt = 0),
            SessionOutcome(variantId = 0, closenessStep = 1, stop = false, adultEmulated = true, policy = OutboundBoundary.Policy.DIGEST, sentAt = 9, createdAt = 1),
            SessionOutcome(variantId = 0, closenessStep = 0, stop = false, adultEmulated = false, policy = OutboundBoundary.Policy.DIGEST, createdAt = 2)
        )
        val digest = foldDigest(outcomes)
        assertEquals(AdultEmulation.NONE, digest?.adultEmulation)
    }

    @Test
    fun serializationPinsTheExactCanonicalBytes() {
        // P19: the wire form is byte-identical to the canonical vectors; the
        // encoder may not add whitespace, reorder keys, or change casing.
        assertEquals(
            """{"schema_version":3,"closeness_band":"WARMER","adult_emulation":"EMULATED"}""",
            contractJson.encodeToString(DigestV3.serializer(), DigestV3(3, ClosenessBand.WARMER, AdultEmulation.EMULATED)),
        )
        assertEquals(
            """{"schema_version":3,"closeness_band":"COLDER","adult_emulation":"NONE"}""",
            contractJson.encodeToString(DigestV3.serializer(), DigestV3(3, ClosenessBand.COLDER, AdultEmulation.NONE)),
        )
    }
}