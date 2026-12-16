package com.companion2.module

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BoundaryTest {

    private fun digest(band: ClosenessBand = ClosenessBand.UNCHANGED, emulation: AdultEmulation = AdultEmulation.NONE) =
        DigestV3(schemaVersion = 3, closenessBand = band, adultEmulation = emulation)

    @Test
    fun sealedLetsNothingThrough() {
        assertNull(OutboundBoundary(OutboundBoundary.Policy.SEALED).outbound(digest()))
    }

    @Test
    fun digestPolicyPassesALegalDigest() {
        val out = OutboundBoundary(OutboundBoundary.Policy.DIGEST).outbound(digest(ClosenessBand.WARMER))
        assertEquals(digest(ClosenessBand.WARMER), out)
    }

    @Test
    fun digestPolicyRejectsAWrongSchemaVersion() {
        val boundary = OutboundBoundary(OutboundBoundary.Policy.DIGEST)
        assertNull(boundary.outbound(DigestV3(1, ClosenessBand.UNCHANGED, AdultEmulation.NONE)))
        assertNull(boundary.outbound(DigestV3(2, ClosenessBand.WARMER, AdultEmulation.EMULATED)))
    }
}
