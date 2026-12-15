package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IntimacyBridgeTest {

    private val store = InMemoryStore()
    private val clock = FixedClock(1000)
    private val bridge = IntimacyBridge(store, clock, { UserSettings() })

    private fun card() = CharacterCard(
        name = "Sam", userName = "G", relationship = "partner", stage = "close",
        personality = "warm, teasing", values = "honesty", interests = "birds, baking",
    )

    private fun save(c: CharacterCard) =
        store.put(CompanionEngine.KEY_CHARACTER, lenientJson.encodeToString(CharacterCard.serializer(), c))

    private fun enabled() = IntimacyBridge(store, clock, { UserSettings() }, writeDigests = true)

    @Test
    fun emptyWhenThereIsNoCharacterYet() {
        assertEquals("", bridge.snapshotJson())
    }

    @Test
    fun snapshotCarriesPersonaMemoriesAndTranscript() {
        save(card())
        store.addMemory(Memory(text = "G's sister visits in May", kind = Memory.KIND_EVENT, importance = 5, createdAt = 100))
        store.addMessage(Message(role = Role.USER, text = "hey", createdAt = 200, deliverAt = 200))
        store.addMessage(Message(role = Role.COMPANION, text = "hey you", createdAt = 210, deliverAt = 210))
        store.addMessage(Message(role = Role.SYSTEM, text = "internal", createdAt = 211, deliverAt = 211))

        val s = lenientJson.decodeFromString(IntimacyBridge.Snapshot.serializer(), bridge.snapshotJson())
        assertEquals("Sam", s.persona.name)
        assertEquals("partner", s.persona.relationship)
        assertEquals("close", s.persona.stage)
        assertEquals("G's sister visits in May", s.memories.single().text)
        assertEquals(listOf("user", "companion"), s.recentTranscript.map { it.role })
        assertEquals(1000, s.takenAt)
    }

    @Test
    fun snapshotIsCapped() {
        save(card())
        for (i in 1..30) store.addMessage(Message(role = Role.USER, text = "m$i", createdAt = i.toLong(), deliverAt = i.toLong()))
        val s = lenientJson.decodeFromString(IntimacyBridge.Snapshot.serializer(), bridge.snapshotJson())
        assertEquals(20, s.recentTranscript.size)
    }

    @Test
    fun digestOffByDefault() {
        assertNull(bridge.currentClosenessBand())
        assertNull(bridge.currentStopRequested())
        assertFalse(bridge.applyDigestJson(COLDER_NO))
        assertNull(bridge.currentClosenessBand())
        assertNull(store.get("intimacy.digestSlot"))
    }

    @Test
    fun eachCanonicalVectorIsAccepted() {
        val vectors = listOf(COLDER_NO, UNCHANGED_NO, WARMER_NO, UNCHANGED_YES)
        for (v in vectors) {
            val fresh = InMemoryStore()
            val b = IntimacyBridge(fresh, clock, { UserSettings() }, writeDigests = true)
            assertTrue(b.applyDigestJson(v), "should accept " + v)
            assertTrue(b.currentClosenessBand() != null || b.currentStopRequested() != null, "hint for " + v)
        }
    }

    @Test
    fun rejectedPayloadsDropWithZeroPersistedChange() {
        save(card())
        val before = bridge.snapshotJson()
        val rejects = listOf(
            """{"schema_version":2,"closeness_band":"COLDER","stop_requested":"YES"}""",
            """{"schema_version":2,"closeness_band":"WARMER","stop_requested":"YES"}""",
            """{"schema_version":2,"closeness_band":"colder","stop_requested":"NO"}""",
            """{"schema_version":"2","closeness_band":"COLDER","stop_requested":"NO"}""",
            """{"schema_version":2,"closeness_band":"COLDER","stop_requested":"NO","extra":1}""",
            """{"schema_version":2,"closeness_band":"COLDER"}""",
            """{"closeness_band":"COLDER","stop_requested":"NO"}""",
            """{"closeness_band":"COLDER","stop_requested":"NO","schema_version":2}""",
            """{ "schema_version":2,"closeness_band":"COLDER","stop_requested":"NO"}""",
            """{"schema_version":2, "closeness_band":"COLDER","stop_requested":"NO"}""",
            """{"schema_version":2,"closeness_band":"COLDER","stop_requested":"NO"} """,
            """{"schema_version":2,"closeness_band":"COLDER","stop_requested":"NO"}""" + "\uFEFF",
            """{"schema_version":1,"closeness_band":"COLDER","stop_requested":"NO"}""",
            """{"startedAt":1,"endedAt":2,"turns":3,"summary":"a quiet night in"}""",
            """{"schema_version":2,"closeness_band":"COLDER","stop_requested":"NO","summary":"x"}""",
            "not json at all",
            "",
        )
        val b = enabled()
        for (r in rejects) {
            assertFalse(b.applyDigestJson(r), "should reject: " + r)
            assertNull(b.currentClosenessBand(), "no hint after reject: " + r)
            assertNull(b.currentStopRequested(), "no hint after reject: " + r)
            assertTrue(store.memories().isEmpty(), "no memory after reject: " + r)
            assertNull(store.get("intimacy.digestSlot"), "no slot after reject: " + r)
            assertEquals(before, bridge.snapshotJson(), "snapshot unchanged after reject: " + r)
        }
    }

    @Test
    fun secondAcceptInsideCooldownIsRejectedAndFirstSlotUnchanged() {
        val b = enabled()
        assertTrue(b.applyDigestJson(COLDER_NO))
        assertEquals(IntimacyBridge.ClosenessBand.COLDER, b.currentClosenessBand())
        assertFalse(b.applyDigestJson(UNCHANGED_NO))
        assertFalse(b.applyDigestJson(WARMER_NO))
        assertEquals(IntimacyBridge.ClosenessBand.COLDER, b.currentClosenessBand())
        assertEquals(IntimacyBridge.StopRequested.NO, b.currentStopRequested())
        assertEquals(1, store.kvKeys("intimacy.digestSlot").size)
    }

    @Test
    fun acceptAfterCooldownReplacesNeverAppends() {
        val b = enabled()
        assertTrue(b.applyDigestJson(COLDER_NO))
        clock.advance(360 * 60_000L)
        assertTrue(b.applyDigestJson(WARMER_NO))
        assertEquals(IntimacyBridge.ClosenessBand.WARMER, b.currentClosenessBand())
        assertEquals(1, store.kvKeys("intimacy.digestSlot").size)
        assertTrue(store.memories().isEmpty())
    }

    @Test
    fun expiryClearsSilentlyAndBackwardJumpsNeverResurrect() {
        val b = enabled()
        assertTrue(b.applyDigestJson(COLDER_NO))
        clock.advance(360 * 60_000L + 1)
        assertNull(b.currentClosenessBand(), "expired slot exposes no hint")
        assertNull(b.currentStopRequested())
        assertNull(store.get("intimacy.digestSlot"), "expired slot is deleted")
        clock.time = 1000
        assertNull(b.currentClosenessBand(), "backward jump does not resurrect")
        assertNull(b.currentStopRequested())
    }

    @Test
    fun receiverExceptionMidApplyEqualsAReject() {
        val throwing = object : Store by store {
            override fun put(key: String, value: String?) {
                if (key == "intimacy.digestSlot") throw IllegalStateException("boom")
                store.put(key, value)
            }
        }
        val b = IntimacyBridge(throwing, clock, { UserSettings() }, writeDigests = true)
        assertFalse(b.applyDigestJson(COLDER_NO))
        assertNull(b.currentClosenessBand())
        assertNull(b.currentStopRequested())
        assertTrue(store.memories().isEmpty())
    }

    @Test
    fun hintExposesOnlyTheTwoEnumPropertiesWhileUnexpired() {
        val b = enabled()
        assertNull(b.currentClosenessBand())
        assertNull(b.currentStopRequested())
        assertTrue(b.applyDigestJson(UNCHANGED_YES))
        assertEquals(IntimacyBridge.ClosenessBand.UNCHANGED, b.currentClosenessBand())
        assertEquals(IntimacyBridge.StopRequested.YES, b.currentStopRequested())
        clock.advance(360 * 60_000L)
        assertNull(b.currentClosenessBand())
        assertNull(b.currentStopRequested())
    }

    @Test
    fun stoppedSlotCarriesNoWarmthSignal() {
        val b = enabled()
        assertTrue(b.applyDigestJson(UNCHANGED_YES))
        assertEquals(IntimacyBridge.StopRequested.YES, b.currentStopRequested())
        assertEquals(IntimacyBridge.ClosenessBand.UNCHANGED, b.currentClosenessBand())
        for (v in listOf(COLDER_NO, UNCHANGED_NO, WARMER_NO, UNCHANGED_YES)) {
            val parsed = lenientJson.decodeFromString(IntimacyBridge.DigestV2.serializer(), v)
            assertTrue(
                parsed.stopRequested == IntimacyBridge.StopRequested.NO || parsed.closenessBand == IntimacyBridge.ClosenessBand.UNCHANGED,
                "no vector combines a stop with a warmth direction: " + v,
            )
        }
    }

    @Test
    fun snapshotBytesUnchangedByAnyApply() {
        // Twin stores seeded identically: one takes a digest, one never does. At any clock
        // reading the two snapshots must be byte-identical (the re-ingestion regression).
        val storeApplied = InMemoryStore()
        val storePlain = InMemoryStore()
        for (s in listOf(storeApplied, storePlain)) {
            s.put(CompanionEngine.KEY_CHARACTER, lenientJson.encodeToString(CharacterCard.serializer(), card()))
            s.addMemory(Memory(text = "G's sister visits in May", kind = Memory.KIND_EVENT, importance = 5, createdAt = 100))
            s.addMessage(Message(role = Role.USER, text = "hey", createdAt = 200, deliverAt = 200))
        }
        val applied = IntimacyBridge(storeApplied, clock, { UserSettings() }, writeDigests = true)
        val plain = IntimacyBridge(storePlain, clock, { UserSettings() })

        assertTrue(applied.applyDigestJson(WARMER_NO))
        assertEquals(plain.snapshotJson(), applied.snapshotJson(), "apply must not change snapshot bytes")

        clock.advance(360 * 60_000L)
        assertTrue(applied.applyDigestJson(COLDER_NO))
        assertEquals(plain.snapshotJson(), applied.snapshotJson(), "replace must not change snapshot bytes")

        clock.advance(360 * 60_000L + 1)
        assertNull(applied.currentClosenessBand())
        assertEquals(plain.snapshotJson(), applied.snapshotJson(), "expiry must not change snapshot bytes")
    }

    @Test
    fun bridgeIsOffInDefaultSettings() {
        assertFalse(bridge.enabled())
        assertFalse(UserSettings().intimacyModule)
    }

    // ---- The hint must never become text (contract tests) ----
    // A live hint may be USED by the app's prompt builder (branch on the enum),
    // but its vocabulary — enum names, digest field names, the slot key — must
    // never reach model-visible text, persisted turns, memories, or snapshots.
    // Snapshot-bytes tests alone do not catch a future paraphrase path; these
    // do: they run the real engine exchange and re-read the real store.

    private fun assertClean(text: String, where: String) {
        val vocabulary = listOf(
            "WARMER", "COLDER", "UNCHANGED", // canonical band tokens (case-sensitive on purpose)
            "ClosenessBand", "StopRequested", // enum type names
            "closeness_band", "stop_requested", "schema_version", // digest field names
            "intimacy.digestSlot", // the hidden slot key
        )
        for (token in vocabulary) {
            assertFalse(text.contains(token), "digest vocabulary \"$token\" leaked into $where")
        }
    }

    @Test
    fun hintNeverReachesTheModelVisiblePrompt() = runTest {
        val store = InMemoryStore()
        val clock = FixedClock(clockAt(20))
        val b = repoBehaviour()
        val settings = { UserSettings() }
        val client = FakeClient { _, msgs ->
            if (msgs.first().content.contains("You read the newest")) READ_JSON
            else """{"move":"reply","bubbles":["haha no."]}"""
        }
        val router = Router(client, store, { b }, settings, clock)
        val e = CompanionEngine(store, router, { b }, settings, clock, Random(7))
        e.saveCharacter(CharacterCard(name = "Asha", userName = "G", city = "Pune", stage = "middle",
            samples = "[banter] lol no way\n[comfort] ugh that's rough, come here\nhaha ok fine"))

        val bridge = IntimacyBridge(store, clock, settings, writeDigests = true)
        assertTrue(bridge.applyDigestJson(WARMER_NO), "hint live for this test")
        assertEquals(IntimacyBridge.ClosenessBand.WARMER, bridge.currentClosenessBand())

        // A full exchange runs with the hint live; whatever the prompt builder
        // did with it, nothing digest-flavored may reach the model.
        val due = e.receiveUserMessage("guess what happened")
        clock.time = due
        e.runDueExchange()

        assertTrue(client.calls.isNotEmpty(), "the exchange must have called the model")
        for ((_, msgs) in client.calls) {
            for (m in msgs) assertClean(m.content, "prompt sent to the model")
        }
    }

    @Test
    fun turnsAndMemoriesWrittenWhileHintLiveStayClean() {
        val store = InMemoryStore()
        val clock = FixedClock(1000)
        val bridge = IntimacyBridge(store, clock, { UserSettings() }, writeDigests = true)
        assertTrue(bridge.applyDigestJson(COLDER_NO))

        // A turn and a memory persisted through the normal write paths while
        // the hint is live, then re-read from the store.
        store.addMessage(Message(role = Role.USER, text = "a normal turn", createdAt = 1001, deliverAt = 1001))
        store.addMessage(Message(role = Role.COMPANION, text = "a normal reply", createdAt = 1002, deliverAt = 1002))
        store.addMemory(Memory(text = "a normal memory", kind = Memory.KIND_EVENT, importance = 5, createdAt = 1003))

        for (m in store.recentMessages(50)) assertClean(m.text, "transcript row")
        for (m in store.memories()) assertClean(m.text, "memory row")
        assertClean(bridge.snapshotJson(), "snapshot (the snapshot-producing query result)")
    }

    @Test
    fun hintPersistsOnlyInTheBridgeSlotRow() {
        val store = InMemoryStore()
        val clock = FixedClock(1000)
        val bridge = IntimacyBridge(store, clock, { UserSettings() }, writeDigests = true)
        assertTrue(bridge.applyDigestJson(WARMER_NO))
        // The hint's only footprint is the bridge's own hidden slot row: no
        // message, memory, or prompt-input surface gains a copy of it.
        assertEquals(listOf("intimacy.digestSlot"), store.kvKeys("intimacy."))
        assertTrue(store.recentMessages(50).isEmpty(), "no transcript copy of the hint")
        assertTrue(store.memories().isEmpty(), "no memory copy of the hint")
    }

    @Test
    fun stringReturningSurfaceNeverCarriesTheSlot() {
        val b = enabled()
        assertTrue(b.applyDigestJson(UNCHANGED_YES))
        // The bridge's public surface returns typed enums for the hint; every
        // zero-arg String-returning method (today: snapshotJson) must itself
        // be free of digest vocabulary, so a future String-shaped accessor
        // cannot smuggle the slot out unnoticed.
        for (m in b.javaClass.methods) {
            if (m.returnType != String::class.java || m.parameterCount != 0) continue
            if (m.declaringClass == Any::class.java) continue // toString etc.
            val value = runCatching { m.invoke(b) as? String }.getOrNull() ?: continue
            assertClean(value, "String-returning surface method ${m.name}")
        }
    }

    companion object {
        private const val COLDER_NO = """{"schema_version":2,"closeness_band":"COLDER","stop_requested":"NO"}"""
        private const val UNCHANGED_NO = """{"schema_version":2,"closeness_band":"UNCHANGED","stop_requested":"NO"}"""
        private const val WARMER_NO = """{"schema_version":2,"closeness_band":"WARMER","stop_requested":"NO"}"""
        private const val UNCHANGED_YES = """{"schema_version":2,"closeness_band":"UNCHANGED","stop_requested":"YES"}"""
        private const val READ_JSON = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""

        private fun clockAt(h: Int): Long =
            Clock().at(java.time.LocalDate.of(2026, 12, 12), java.time.LocalTime.of(h, 0)) // a Saturday
    }
}
