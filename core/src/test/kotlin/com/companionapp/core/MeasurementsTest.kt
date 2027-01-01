package com.companionapp.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** P2-42: numeric height conversion, bounds and legacy card compatibility. */
class MeasurementsTest {
    @Test fun roundTripCmToFtInWithinOneCm() {
        for (cm in 120..230) {
            val (feet, inches) = Measurements.cmToFtIn(cm)
            assertTrue(feet in 3..7, "feet for $cm cm: $feet")
            assertTrue(inches in 0..11, "inches for $cm cm: $inches")
            val back = Measurements.ftInToCm(feet, inches)
            assertTrue(abs(back - cm) <= 1, "$cm cm -> ${feet}'$inches\" -> $back cm")
        }
    }

    @Test fun rejectsOutOfBoundsHeights() {
        for (cm in listOf(119, 231, -1)) {
            assertFalse(Measurements.isValidHeightCm(cm), "$cm should be rejected")
            assertNotNull(Measurements.validateHeightCm(cm), "$cm should have a validation message")
        }
        assertTrue(Measurements.isValidHeightCm(null))
        assertTrue(Measurements.isValidHeightCm(Measurements.MIN_HEIGHT_CM))
        assertTrue(Measurements.isValidHeightCm(Measurements.MAX_HEIGHT_CM))
        assertNull(Measurements.validateHeightCm(Measurements.MIN_HEIGHT_CM))
        assertNull(Measurements.validateHeightCm(Measurements.MAX_HEIGHT_CM))
    }

    @Test fun legacyCardWithoutHeightCmDeserializesAsNull() {
        val card = lenientJson.decodeFromString(
            CharacterCard.serializer(),
            """{"name":"Mina","age":"29","appearance":"Tall, short dark hair."}""",
        )
        assertNull(card.heightCm)
        assertEquals("Mina", card.name)
        assertEquals("Tall, short dark hair.", card.appearance)
    }
}
