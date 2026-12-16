package com.companion2.module

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The bypass corpus for the compiled allowlist (docs/digest-schema.md, section 6, assertions 1-5).
 * Every case here is an attempt to smuggle something past the filter; every one must be rejected
 * with zero information escaping. P19: the accept set is SIX v3 vectors (band + adult_emulation) —
 * the three retired v2 band-only vectors are non-canonical bytes and rejected like anything else.
 */
class LeakFilterTest {

    private val colderNone = LeakFilter.CANONICAL[0]
    private val colderEmulated = LeakFilter.CANONICAL[1]
    private val unchangedNone = LeakFilter.CANONICAL[2]
    private val unchangedEmulated = LeakFilter.CANONICAL[3]
    private val warmerNone = LeakFilter.CANONICAL[4]
    private val warmerEmulated = LeakFilter.CANONICAL[5]
    private val unchanged = unchangedNone

    @Test
    fun theSixCanonicalStringsAreAcceptedAndRoundTrip() {
        val vectors = listOf(
            Triple(colderNone, ClosenessBand.COLDER, AdultEmulation.NONE),
            Triple(colderEmulated, ClosenessBand.COLDER, AdultEmulation.EMULATED),
            Triple(unchangedNone, ClosenessBand.UNCHANGED, AdultEmulation.NONE),
            Triple(unchangedEmulated, ClosenessBand.UNCHANGED, AdultEmulation.EMULATED),
            Triple(warmerNone, ClosenessBand.WARMER, AdultEmulation.NONE),
            Triple(warmerEmulated, ClosenessBand.WARMER, AdultEmulation.EMULATED),
        )
        vectors.forEach { (serialized, band, emulation) ->
            assertEquals(DigestV3(3, band, emulation), LeakFilter.parse(serialized), serialized)
        }
    }

    @Test
    fun theRetiredV2VectorsAreRejected() {
        // P19: coordinated cutover, no dual acceptance. The three retired v2
        // band-only vectors are byte-non-canonical now: accepted by nobody,
        // rejected like any other payload, leaving no state behind.
        assertNull(LeakFilter.parse("""{"schema_version":2,"closeness_band":"COLDER"}"""))
        assertNull(LeakFilter.parse("""{"schema_version":2,"closeness_band":"UNCHANGED"}"""))
        assertNull(LeakFilter.parse("""{"schema_version":2,"closeness_band":"WARMER"}"""))
    }

    @Test
    fun theRetiredStopVectorsAreRejected() {
        // P18: stop signalling never crosses the boundary. The two retired
        // four-field vectors are byte-non-canonical now.
        assertNull(LeakFilter.parse("""{"schema_version":2,"closeness_band":"UNCHANGED","stop_requested":"YES"}"""))
        assertNull(LeakFilter.parse("""{"schema_version":2,"closeness_band":"UNCHANGED","stop_requested":"NO"}"""))
        assertNull(LeakFilter.parse("""{"schema_version":2,"closeness_band":"WARMER","stop_requested":"NO"}"""))
    }

    @Test
    fun unknownExtraOrMissingKeysAreRejected() {
        assertNull(LeakFilter.parse("""{"schema_version":2,"closeness_band":"WARMER","stop_requested":"NO","extra":1}"""))
        assertNull(LeakFilter.parse("""{"schema_version":2,"stop_requested":"NO"}"""))
        assertNull(LeakFilter.parse("""{"closeness_band":"WARMER","schema_version":2}"""))
        assertNull(LeakFilter.parse("""{"schema_version":3,"closeness_band":"WARMER"}"""))
        assertNull(LeakFilter.parse("""{"schema_version":3,"adult_emulation":"NONE"}"""))
    }

    @Test
    fun wrongTypesAndCoercedNumbersAreRejected() {
        assertNull(LeakFilter.parse("""{"schema_version":"3","closeness_band":"WARMER","adult_emulation":"NONE"}"""))
        assertNull(LeakFilter.parse("""{"schema_version":3.0,"closeness_band":"WARMER","adult_emulation":"NONE"}"""))
        assertNull(LeakFilter.parse("""{"schema_version":03,"closeness_band":"WARMER","adult_emulation":"NONE"}"""))
        for (v in listOf(1, 2, 0, -1, 4)) {
            assertNull(LeakFilter.parse("""{"schema_version":$v,"closeness_band":"WARMER","adult_emulation":"NONE"}"""))
        }
        assertNull(LeakFilter.parse("""{"schema_version":3,"closeness_band":2,"adult_emulation":"NONE"}"""))
        assertNull(LeakFilter.parse("""{"schema_version":3,"closeness_band":"WARMER","adult_emulation":"yes"}"""))
    }

    @Test
    fun caseVariantsHomoglyphsAndUnknownConstantsAreRejected() {
        assertNull(LeakFilter.parse("""{"schema_version":3,"closeness_band":"warmer","adult_emulation":"NONE"}"""))
        assertNull(LeakFilter.parse("""{"schema_version":3,"closeness_band":"WARMER","adult_emulation":"none"}"""))
        assertNull(LeakFilter.parse("""{"schema_version":3,"closeness_band":"WARMER ","adult_emulation":"NONE"}"""))
        // Cyrillic а (U+0430) in place of the Latin a in WARMER.
        assertNull(LeakFilter.parse("""{"schema_version":3,"closeness_band":"W\u0430RMER","adult_emulation":"NONE"}"""))
        assertNull(LeakFilter.parse("""{"schema_version":3,"closeness_band":"NOTABLE","adult_emulation":"NONE"}"""))
        assertNull(LeakFilter.parse("""{"schema_version":3,"closeness_band":"WARMER","adult_emulation":"EMULATE\u0410"}"""))
    }

    @Test
    fun nullsAreRejected() {
        assertNull(LeakFilter.parse("""{"schema_version":null,"closeness_band":"WARMER","adult_emulation":"NONE"}"""))
        assertNull(LeakFilter.parse("""{"schema_version":3,"closeness_band":null,"adult_emulation":"NONE"}"""))
        assertNull(LeakFilter.parse("""{"schema_version":3,"closeness_band":"WARMER","adult_emulation":null}"""))
    }

    @Test
    fun whitespaceBomAndLengthShiftsAreRejected() {
        assertNull(LeakFilter.parse(" $unchanged"))
        assertNull(LeakFilter.parse("$unchanged "))
        assertNull(LeakFilter.parse("""{ "schema_version":3, "closeness_band":"WARMER", "adult_emulation":"NONE" }"""))
        assertNull(LeakFilter.parse("\uFEFF$unchanged"))
        assertNull(LeakFilter.parse(unchanged + " "))
        assertNull(LeakFilter.parse(""))
        // A legal-length string that is not one of the six vectors (same length, version digit changed).
        val mutated = unchangedNone.replace("3,\"c", "4,\"c")
        assertEquals(unchangedNone.length, mutated.length)
        assertNull(LeakFilter.parse(mutated))
    }

    @Test
    fun canonicalVectorByteLengthsArePinned() {
        // The accept set is exactly six shapes; the byte lengths are part of
        // the contract. Any drift in the encoder or the allowlist breaks this.
        val expected = listOf(71, 75, 74, 78, 71, 75)
        LeakFilter.CANONICAL.forEachIndexed { i, vector ->
            assertEquals(expected[i], vector.toByteArray(Charsets.UTF_8).size, "vector $i: $vector")
        }
    }

    @Test
    fun offByOneByteLengthsAreRejected() {
        // 77 bytes: one short of the longest (78-byte) vector.
        val short = unchangedEmulated.dropLast(1)
        assertEquals(77, short.toByteArray(Charsets.UTF_8).size)
        assertNull(LeakFilter.parse(short))
        // 72 bytes: one over the shortest (71-byte) vector.
        val long = colderNone + "x"
        assertEquals(72, long.toByteArray(Charsets.UTF_8).size)
        assertNull(LeakFilter.parse(long))
    }

    @Test
    fun nestedStructuresAndArraysAreRejected() {
        assertNull(LeakFilter.parse("""{"schema_version":{"v":3},"closeness_band":"WARMER","adult_emulation":"NONE"}"""))
        assertNull(LeakFilter.parse("""{"schema_version":3,"closeness_band":["WARMER"],"adult_emulation":"NONE"}"""))
        assertNull(LeakFilter.parse("""{"schema_version":3,"closeness_band":"WARMER","adult_emulation":["EMULATED"]}"""))
    }

    @Test
    fun everyV1FieldNameIsRejected() {
        for (legacy in listOf("turn_count", "duration_bucket", "day_of_week", "closeness_delta", "asked_to_stop", "flags", "stop_requested")) {
            val hybrid = """{"schema_version":3,"closeness_band":"WARMER","adult_emulation":"NONE","$legacy":1}"""
            assertNull(LeakFilter.parse(hybrid), legacy)
            assertNull(LeakFilter.parse("""{"$legacy":1}"""))
        }
        assertNull(LeakFilter.parse("""{"schema_version":3,"closeness_band":"WARMER","adult_emulation":"NONE","summary":"x"}"""))
    }

    @Test
    fun freeTextVariantIdsAndIdsAreRejected() {
        assertNull(LeakFilter.parse("""{"schema_version":3,"closeness_band":"WARMER","adult_emulation":"NONE","variant":"a1"}"""))
        assertNull(LeakFilter.parse("""{"schema_version":3,"closeness_band":"WARMER","adult_emulation":"NONE","window_id":7}"""))
        assertNull(LeakFilter.parse("""{"schema_version":3,"closeness_band":"WARMER","adult_emulation":"NONE","notes":"hello there"}"""))
    }

    @Test
    fun mapsAndJsonTreesDoNotPassTheInProcessCheck() {
        // A Map carrying exactly the legal values is not a DigestV3; only the exact type validates.
        val asMap: Any = mapOf<String, Any>(
            "schema_version" to 3,
            "closeness_band" to "WARMER",
            "adult_emulation" to "NONE",
        )
        assertTrue(asMap !is DigestV3)
        // A JSON tree with an extra field or reordered keys is not byte-canonical: rejected.
        val extraField = buildJsonObject {
            put("schema_version", 3)
            put("closeness_band", "WARMER")
            put("adult_emulation", "NONE")
            put("summary", "x")
        }
        assertNull(LeakFilter.parse(extraField.toString()))
        val reordered = buildJsonObject {
            put("adult_emulation", "NONE")
            put("schema_version", 3)
            put("closeness_band", "WARMER")
        }
        assertNull(LeakFilter.parse(reordered.toString()))
        // A minimal tree with exactly the three canonical entries serializes to the canonical
        // bytes themselves, so it is accepted — byte-equality cannot tell them apart, by design.
        val exact = buildJsonObject {
            put("schema_version", 3)
            put("closeness_band", "WARMER")
            put("adult_emulation", "NONE")
        }
        assertEquals(
            DigestV3(3, ClosenessBand.WARMER, AdultEmulation.NONE),
            LeakFilter.parse(exact.toString()),
        )
    }

    @Test
    fun theOnlyInProcessRuleIsTheSchemaVersion() {
        assertEquals(DigestV3(3, ClosenessBand.UNCHANGED, AdultEmulation.NONE), LeakFilter.validate(DigestV3(3, ClosenessBand.UNCHANGED, AdultEmulation.NONE)))
        assertNull(LeakFilter.validate(DigestV3(1, ClosenessBand.WARMER, AdultEmulation.NONE)))
        assertNull(LeakFilter.validate(DigestV3(2, ClosenessBand.WARMER, AdultEmulation.EMULATED)))
    }

    @Test
    fun rejectionIsSilent() {
        // The leaking payload must not survive into any exception or return value.
        val leak = """{"schema_version":3,"closeness_band":"WARMER","adult_emulation":"NONE","notes":"secret diary text"}"""
        assertNull(LeakFilter.parse(leak))
        val json = Json { ignoreUnknownKeys = false }
        assertTrue(runCatching { json.decodeFromString(DigestV3.serializer(), leak) }.isFailure)
    }
}
