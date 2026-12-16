package com.companionapp.privatechat

import com.companion2.module.AdultEmulation
import com.companion2.module.ClosenessBand
import com.companion2.module.DigestV3
import com.companion2.module.LeakFilter
import com.companion2.module.MemoryLine
import com.companion2.module.PersonaSnapshot
import com.companion2.module.RelationshipState
import com.companion2.module.SessionSnapshot
import com.companion2.module.TranscriptLine
import com.companion2.module.contractJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.fail

class BridgeCompanionPortTest {

    // --- snapshot mapping ---

    @Test
    fun `realistic snapshot json parses into a SessionSnapshot`() {
        val json = """
            {
              "persona": {
                "name": "Aria",
                "userName": "Sam",
                "relationship": "close friend",
                "stage": "close",
                "personality": "warm, curious",
                "values": "honesty",
                "interests": "music, long walks",
                "voiceNotes": "soft; playful"
              },
              "relationship": {"warmth": 72, "trust": 64, "stage": "close", "notes": "steady"},
              "memories": [
                {"text": "Met at the bookstore", "kind": "fact", "importance": 4, "createdAt": 1700000000000}
              ],
              "recentTranscript": [
                {"role": "user", "text": "hi", "at": 1700000001000},
                {"role": "companion", "text": "hello", "at": 1700000002000}
              ],
              "takenAt": 1700000003000
            }
        """.trimIndent()

        val snapshot = BridgePortMapping.parseSnapshotJson(json) ?: fail("realistic snapshot json should parse")
        assertEquals("Aria", snapshot.persona.name)
        assertEquals("Sam", snapshot.persona.userName)
        assertEquals("close", snapshot.persona.stage)
        assertEquals("soft; playful", snapshot.persona.voiceNotes)
        assertEquals(72, snapshot.relationship.warmth)
        assertEquals(64, snapshot.relationship.trust)
        assertEquals(1, snapshot.memories.size)
        assertEquals("Met at the bookstore", snapshot.memories[0].text)
        assertEquals(4, snapshot.memories[0].importance)
        assertEquals(2, snapshot.recentTranscript.size)
        assertEquals("user", snapshot.recentTranscript[0].role)
        assertEquals("companion", snapshot.recentTranscript[1].role)
        assertEquals(1700000003000L, snapshot.takenAt)
    }

    @Test
    fun `snapshot encoded with contractJson decodes back through the mapping`() {
        val original = SessionSnapshot(
            persona = PersonaSnapshot(name = "Aria", userName = "Sam", stage = "close"),
            relationship = RelationshipState(warmth = 72, trust = 64, stage = "close"),
            memories = listOf(
                MemoryLine(text = "Met at the bookstore", kind = "fact", importance = 4, createdAt = 1700000000000L),
            ),
            recentTranscript = listOf(
                TranscriptLine(role = "user", text = "hi", at = 1700000001000L),
            ),
            takenAt = 1700000003000L,
        )
        val json = contractJson.encodeToString(SessionSnapshot.serializer(), original)
        assertEquals(original, BridgePortMapping.parseSnapshotJson(json))
    }

    @Test
    fun `empty json means no character yet`() {
        assertNull(BridgePortMapping.parseSnapshotJson(""))
    }

    @Test
    fun `garbage json fails closed`() {
        assertNull(BridgePortMapping.parseSnapshotJson("not json at all"))
        assertNull(BridgePortMapping.parseSnapshotJson("{"))
        assertNull(BridgePortMapping.parseSnapshotJson("[]"))
    }

    @Test
    fun `json missing takenAt fails closed`() {
        val json = """{"persona":{"name":"Aria"},"relationship":{"warmth":50}}"""
        assertNull(BridgePortMapping.parseSnapshotJson(json))
    }

    // --- digest canonicalization ---

    private val canonicalVectors: List<Pair<DigestV3, String>> = listOf(
        DigestV3(3, ClosenessBand.COLDER, AdultEmulation.NONE) to
            """{"schema_version":3,"closeness_band":"COLDER","adult_emulation":"NONE"}""",
        DigestV3(3, ClosenessBand.COLDER, AdultEmulation.EMULATED) to
            """{"schema_version":3,"closeness_band":"COLDER","adult_emulation":"EMULATED"}""",
        DigestV3(3, ClosenessBand.UNCHANGED, AdultEmulation.NONE) to
            """{"schema_version":3,"closeness_band":"UNCHANGED","adult_emulation":"NONE"}""",
        DigestV3(3, ClosenessBand.UNCHANGED, AdultEmulation.EMULATED) to
            """{"schema_version":3,"closeness_band":"UNCHANGED","adult_emulation":"EMULATED"}""",
        DigestV3(3, ClosenessBand.WARMER, AdultEmulation.NONE) to
            """{"schema_version":3,"closeness_band":"WARMER","adult_emulation":"NONE"}""",
        DigestV3(3, ClosenessBand.WARMER, AdultEmulation.EMULATED) to
            """{"schema_version":3,"closeness_band":"WARMER","adult_emulation":"EMULATED"}""",
    )

    @Test
    fun `every legal digest serializes to its exact canonical vector`() {
        assertEquals(6, canonicalVectors.size)
        for ((digest, expected) in canonicalVectors) {
            val serialized = BridgePortMapping.canonicalDigestJson(digest)
            assertEquals(expected, serialized)
            assertEquals(digest, LeakFilter.parse(expected))
        }
    }

    @Test
    fun `hardcoded vectors are the whole accept set`() {
        assertEquals(canonicalVectors.map { it.second }, LeakFilter.CANONICAL)
    }

    @Test
    fun `tampered digest strings fail the canonical check`() {
        val tampered = listOf(
            // extra space
            """{"schema_version":3, "closeness_band":"COLDER","adult_emulation":"NONE"}""",
            // different field order
            """{"closeness_band":"COLDER","schema_version":3,"adult_emulation":"NONE"}""",
            // added field
            """{"schema_version":3,"closeness_band":"COLDER","adult_emulation":"NONE","extra":1}""",
            // tampered schema version
            """{"schema_version":2,"closeness_band":"COLDER","adult_emulation":"NONE"}""",
            // tampered enum value
            """{"schema_version":3,"closeness_band":"HOTTER","adult_emulation":"NONE"}""",
        )
        for (bad in tampered) {
            assertNull(LeakFilter.parse(bad), "tampered vector must not parse: $bad")
        }
    }
}