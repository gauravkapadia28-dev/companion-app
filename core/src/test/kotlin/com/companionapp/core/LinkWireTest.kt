package com.companionapp.core

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Round 4, A7/A8 wire recipes: status pairing, byte boundaries, strict JSON and UTF-16 limits. */
class LinkWireTest {

    private fun validReturn(memory: String = "Hi", transfer: String = "r1"): String =
        "{\"v\":2,\"person\":\"p1\",\"grant\":\"g1\",\"transfer\":\"$transfer\",\"base\":7,\"changes\":[],\"memory\":${JsonPrimitive(memory)}}"

    private fun parse(s: String) = LinkV2.parseReturn(s)
    private fun ok(s: String): LinkV2.ReturnPacket = assertIs<LinkV2.ReturnParse.Ok>(parse(s)).packet
    private fun bad(s: String) = assertEquals(LinkV2.ReturnParse.Invalid, parse(s), s.take(120))

    @Test fun resultCodeAndStatusMustPairExactly() {
        for (ok in listOf("APPLIED", "UNCHANGED")) {
            val r = assertIs<LinkV2.ParsedResult.Accepted>(LinkV2.parseResult(LinkV2.CODE_OK, ok, null, forward = true))
            assertEquals(ok, r.status.name)
        }
        val partial = assertIs<LinkV2.ParsedResult.Accepted>(LinkV2.parseResult(LinkV2.CODE_OK, "PARTIAL", 3, forward = true))
        assertEquals(3, partial.omitted)
        assertEquals(LinkV2.ParsedResult.Unknown, LinkV2.parseResult(LinkV2.CODE_OK, "PARTIAL", null, forward = true))
        assertEquals(LinkV2.ParsedResult.Unknown, LinkV2.parseResult(LinkV2.CODE_OK, "PARTIAL", -1, forward = true))
        assertEquals(LinkV2.ParsedResult.Unknown, LinkV2.parseResult(LinkV2.CODE_OK, "PARTIAL", 3, forward = false))
        assertEquals(LinkV2.ParsedResult.Unknown, LinkV2.parseResult(LinkV2.CODE_OK, "STALE", null, forward = true))
        assertEquals(LinkV2.ParsedResult.Unknown, LinkV2.parseResult(LinkV2.CODE_OK, null, null, forward = true))
        assertEquals(LinkV2.ParsedResult.Unknown, LinkV2.parseResult(LinkV2.CODE_CANCELED, "APPLIED", null, forward = true))
        assertEquals(LinkV2.ParsedResult.Unknown, LinkV2.parseResult(LinkV2.CODE_CANCELED, null, null, forward = true))
        assertEquals(LinkV2.ParsedResult.Unknown, LinkV2.parseResult(7, "APPLIED", null, forward = true))
        for (s in listOf("OFF", "LOCKED", "STALE", "WRONG_PERSON", "UNSUPPORTED", "INVALID", "TOO_LARGE", "BUSY", "STORAGE")) {
            val r = assertIs<LinkV2.ParsedResult.Refused>(LinkV2.parseResult(LinkV2.CODE_CANCELED, s, null, forward = true))
            assertEquals(s, r.status.name)
        }
        assertEquals(LinkV2.ParsedResult.Unknown, LinkV2.parseResult(LinkV2.CODE_OK, "applied", null, forward = true))
    }

    @Test fun returnBytesBoundaryAt32KiBBeforeDecodingIncludesTrailingWhitespace() {
        val base = validReturn().toByteArray(Charsets.UTF_8)
        val padded = base + ByteArray(LinkV2.MAX_RETURN_BYTES - base.size) { ' '.code.toByte() }
        assertEquals(LinkV2.MAX_RETURN_BYTES, padded.size)
        assertEquals("Hi", assertIs<LinkV2.ReturnParse.Ok>(LinkV2.parseReturn(padded)).packet.memory)
        val over = padded + ' '.code.toByte()
        assertEquals(LinkV2.MAX_RETURN_BYTES + 1, over.size)
        assertEquals(LinkV2.ReturnParse.TooLarge, LinkV2.parseReturn(over))
    }

    @Test fun strictJsonRejectsDuplicatesMalformedUtf8BomDepthAndControls() {
        // Duplicate member name after unescaping, even inside an ignored object.
        assertFailsWith<StrictJsonException> { StrictJson.parse("""{"na\u006de":"a","name":"b"}""") }
        assertFailsWith<StrictJsonException> { StrictJson.parse("""{"a":{"x":1,"\u0078":2}}""") }
        // Invalid UTF-8 byte sequence and BOM.
        assertFailsWith<StrictJsonException> { StrictJson.parse(byteArrayOf('"'.code.toByte(), 0xFF.toByte(), '"'.code.toByte())) }
        assertFailsWith<StrictJsonException> { StrictJson.parse(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "{}".toByteArray()) }
        // Thirteenth nested container is rejected (root counts as one).
        val twelve = "[".repeat(12) + "]".repeat(12)
        assertIs<SJson.Arr>(StrictJson.parse(twelve))
        assertFailsWith<StrictJsonException> { StrictJson.parse("[" + twelve + "]") }
        // NUL, unescaped controls, unpaired surrogates and trailing garbage.
        assertFailsWith<StrictJsonException> { StrictJson.parse("{\"a\":\"line\\u0000break\"}") }
        assertFailsWith<StrictJsonException> { StrictJson.parse("{\"a\":\"raw\u0001control\"}") }
        assertFailsWith<StrictJsonException> { StrictJson.parse("{\"a\":\"\\ud800\"}") }
        assertFailsWith<StrictJsonException> { StrictJson.parse("{\"a\":\"\\udc00\"}") }
        assertFailsWith<StrictJsonException> { StrictJson.parse("{\"a\":1} trailing") }
        // A valid surrogate pair and newline/tab are allowed.
        assertIs<SJson.Obj>(StrictJson.parse("{\"a\":\"\\ud83d\\ude00\\n\\t\"}"))
    }

    @Test fun returnTextFieldRulesAndLimits() {
        // Composed vs decomposed accents, RTL and quotes are preserved exactly as approved.
        val composed = "caf\u00E9 \u00E9t\u00E9"
        val decomposed = "cafe\u0301"
        val rtl = "\u0645\u0631\u062D\u0628\u0627"
        val quotes = "She said \"hi\" \\ and\na tab\there"
        for (text in listOf(composed, decomposed, rtl, quotes)) {
            assertEquals(text, ok(validReturn(text)).memory)
        }
        // Explicit null is an invalid type; omitted optional keys are fine.
        bad("""{"v":2,"person":"p1","grant":"g1","transfer":"r1","base":7,"changes":[],"memory":null}""")
        ok("""{"v":2,"person":"p1","grant":"g1","transfer":"r1","base":7,"changes":[{"field":"pronouns","token":"e1","value":"they/them"}]}""")
        // Leading/trailing whitespace on an approved value is INVALID; blank is invalid.
        bad(validReturn(" leading"))
        bad(validReturn("trailing "))
        bad(validReturn(""))
        bad(validReturn("   "))
        // Lengths count UTF-16 code units.
        assertEquals("a".repeat(280), ok(validReturn("a".repeat(280))).memory)
        bad(validReturn("a".repeat(281)))
        val emoji280 = "\uD83D\uDE00".repeat(140)
        assertEquals(280, emoji280.length)
        assertEquals(emoji280, ok(validReturn(emoji280)).memory)
        bad(validReturn(emoji280 + "a"))
        // Per-field limits and enum values.
        for ((field, limit) in listOf("pronouns" to 80, "userName" to 80, "petPhrases" to 240, "voiceNotes" to 600,
            "personality" to 1200, "work" to 1200, "add_work" to 240, "add_interests" to 240)) {
            val value = "a".repeat(limit)
            val change = "{\"field\":\"$field\",\"token\":\"e1\",\"value\":${JsonPrimitive(value)}}"
            ok("{\"v\":2,\"person\":\"p1\",\"grant\":\"g1\",\"transfer\":\"r1\",\"base\":7,\"changes\":[$change]}")
            val over = "a".repeat(limit + 1)
            bad("{\"v\":2,\"person\":\"p1\",\"grant\":\"g1\",\"transfer\":\"r1\",\"base\":7,\"changes\":[{\"field\":\"$field\",\"token\":\"e1\",\"value\":${JsonPrimitive(over)}}]}")
        }
        for ((field, values) in mapOf("replyPace" to listOf("quick", "steady", "slow", "patchy"),
            "usualMood" to listOf("bright", "even", "low-key", "changeable"), "fixTypos" to listOf("on", "off"))) {
            for (v in values) ok("{\"v\":2,\"person\":\"p1\",\"grant\":\"g1\",\"transfer\":\"r1\",\"base\":7,\"changes\":[{\"field\":\"$field\",\"token\":\"e1\",\"value\":\"$v\"}]}")
            bad("{\"v\":2,\"person\":\"p1\",\"grant\":\"g1\",\"transfer\":\"r1\",\"base\":7,\"changes\":[{\"field\":\"$field\",\"token\":\"e1\",\"value\":\"nope\"}]}")
        }
        // Relationship note limit and kind rules.
        ok("""{"v":2,"person":"p1","grant":"g1","transfer":"r1","base":7,"changes":[],"relationship":{"note":"${"a".repeat(240)}"}}""")
        bad("""{"v":2,"person":"p1","grant":"g1","transfer":"r1","base":7,"changes":[],"relationship":{"note":"${"a".repeat(241)}"}}""")
        // Unsupported major version is separate from invalid shape.
        assertEquals(LinkV2.ReturnParse.Unsupported, parse(validReturn().replace("\"v\":2", "\"v\":3")))
        bad(validReturn().replace("\"v\":2", "\"v\":\"2\""))
        bad(validReturn().replace("\"v\":2", "\"v\":2.0"))
        // Identity/base types and IDs.
        bad(validReturn().replace("\"base\":7", "\"base\":-1"))
        bad(validReturn().replace("\"base\":7", "\"base\":7.5"))
        bad(validReturn().replace("\"base\":7", "\"base\":\"7\""))
        bad(validReturn().replace("\"person\":\"p1\"", "\"person\":\"p 1\""))
        bad(validReturn().replace("\"person\":\"p1\"", "\"person\":\"${"a".repeat(65)}\""))
        // Unknown keys at every level, duplicate change fields, plain+add_ together, null change.
        bad(validReturn().replace("\"memory\":\"Hi\"", "\"memory\":\"Hi\",\"note\":\"x\""))
        bad("{\"v\":2,\"person\":\"p1\",\"grant\":\"g1\",\"transfer\":\"r1\",\"base\":7,\"changes\":[{\"field\":\"work\",\"token\":\"e1\",\"value\":\"A\"},{\"field\":\"add_work\",\"token\":\"e2\",\"value\":\"B\"}]}")
        bad("{\"v\":2,\"person\":\"p1\",\"grant\":\"g1\",\"transfer\":\"r1\",\"base\":7,\"changes\":[{\"field\":\"work\",\"token\":\"e1\",\"value\":\"A\",\"extra\":1}]}")
        bad("{\"v\":2,\"person\":\"p1\",\"grant\":\"g1\",\"transfer\":\"r1\",\"base\":7,\"changes\":[null]}")
        bad("{\"v\":2,\"person\":\"p1\",\"grant\":\"g1\",\"transfer\":\"r1\",\"base\":7,\"changes\":[{\"field\":\"work\",\"token\":\"bad token\",\"value\":\"A\"}]}")
    }

    @Test fun forwardSnapshotPreservesSupplementaryEmojiAccentsRtlAndQuotesExactly() {
        val store = InMemoryStore()
        store.put(CompanionEngine.KEY_CHARACTER, lenientJson.encodeToString(CharacterCard.serializer(), CharacterCard(name = "Mira")))
        val staging = LinkStaging(Files.createTempDirectory("link-wire-").toFile())
        assertTrue(LinkSender.setAllowed(store, staging, 1L, true, 1000))
        val emoji280 = "\uD83D\uDE00".repeat(140)
        val texts = listOf(
            emoji280,                                    // 280 UTF-16 code units, 140 glyphs
            emoji280 + "a",                              // 281 UTF-16 code units: no v1 cap forward
            "caf\u00E9 \u00E9t\u00E9",                   // composed
            "cafe\u0301",                                // decomposed, never normalized
            "\u0645\u0631\u062D\u0628\u0627",            // right-to-left
            "She said \"hi\" \\ and\na tab\there",        // escaping
        )
        texts.forEachIndexed { i, t ->
            store.addMemory(Memory(text = t, kind = Memory.KIND_FACT, importance = 10 - i, createdAt = 100L + i))
        }
        val l = assertIs<LinkSyncPlan.Launch>(LinkSender.planSync(store, staging, 1L, LinkPeerState.READY, 2000))
        StrictJson.parse(l.bytes) // the sender's bytes are strict JSON
        val text = String(l.bytes, Charsets.UTF_8)
        val d = lenientJson.parseToJsonElement(text).jsonObject
        val got = d["memories"]!!.jsonArray.map { it.jsonObject["text"]!!.jsonPrimitive.content }
        assertEquals(texts, got)
        assertFalse(got[2] == got[3], "composed and decomposed accents stay different: no silent normalization")
        assertTrue(text.contains("\\\"hi\\\""), "quote escaping is present in the serialized bytes")
        assertTrue(l.bytes.size > text.length, "escaped UTF-8 size is counted, not code-point count")
    }
}
