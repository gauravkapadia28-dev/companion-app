package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IntimacyBridgeTest {

    private val ON = UserSettings(intimacyModule = true)
    private val store = InMemoryStore()
    private val clock = FixedClock(1000)
    private val bridge = IntimacyBridge(store, clock, { ON })

    private fun card() = CharacterCard(
        name = "Sam", userName = "G", relationship = "partner", stage = "close",
        personality = "warm, teasing", values = "honesty", interests = "birds, baking",
    )

    private fun save(c: CharacterCard) =
        store.put(CompanionEngine.KEY_CHARACTER, lenientJson.encodeToString(CharacterCard.serializer(), c))

    private fun enabled() = IntimacyBridge(store, clock, { ON }, writeDigests = true)

    @Test
    fun snapshotIsWithheldWhenTheSettingIsOff() {
        save(card())
        store.addMemory(Memory(text = "G's sister visits in May", kind = Memory.KIND_EVENT, importance = 5, createdAt = 100))
        store.addMessage(Message(role = Role.USER, text = "hey", createdAt = 200, deliverAt = 200))
        val off = IntimacyBridge(store, clock, { UserSettings() })
        assertEquals("", off.snapshotJson())
        assertTrue(bridge.snapshotJson().isNotEmpty(), "same data is served once the setting is on")
    }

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
        assertNull(bridge.currentAdultEmulation())
        assertFalse(bridge.applyDigestJson(COLDER_NONE))
        assertNull(bridge.currentClosenessBand())
        assertNull(bridge.currentAdultEmulation())
        assertNull(store.get("intimacy.digestSlot"))
    }

    @Test
    fun eachCanonicalVectorIsAcceptedAndRoundTrips() {
        // Every one of the six v3 vectors is accepted, lands in the single slot, and
        // round-trips: the hint exposes exactly that (band, emulation) pair.
        val vectors = listOf(
            COLDER_NONE to (IntimacyBridge.ClosenessBand.COLDER to IntimacyBridge.AdultEmulation.NONE),
            COLDER_EMULATED to (IntimacyBridge.ClosenessBand.COLDER to IntimacyBridge.AdultEmulation.EMULATED),
            UNCHANGED_NONE to (IntimacyBridge.ClosenessBand.UNCHANGED to IntimacyBridge.AdultEmulation.NONE),
            UNCHANGED_EMULATED to (IntimacyBridge.ClosenessBand.UNCHANGED to IntimacyBridge.AdultEmulation.EMULATED),
            WARMER_NONE to (IntimacyBridge.ClosenessBand.WARMER to IntimacyBridge.AdultEmulation.NONE),
            WARMER_EMULATED to (IntimacyBridge.ClosenessBand.WARMER to IntimacyBridge.AdultEmulation.EMULATED),
        )
        for ((v, pair) in vectors) {
            val (band, emulation) = pair
            val fresh = InMemoryStore()
            val b = IntimacyBridge(fresh, clock, { ON }, writeDigests = true)
            assertTrue(b.applyDigestJson(v), "should accept " + v)
            assertEquals(band, b.currentClosenessBand(), "band hint for " + v)
            assertEquals(emulation, b.currentAdultEmulation(), "emulation hint for " + v)
            assertEquals(1, fresh.kvKeys("intimacy.digestSlot").size, "one slot for " + v)
        }
    }

    @Test
    fun rejectedPayloadsDropWithZeroPersistedChange() {
        save(card())
        val before = bridge.snapshotJson()
        val rejects = listOf(
            V2_COLDER, V2_UNCHANGED, V2_WARMER, // retired band-only v2 vectors: no dual acceptance
            """{"schema_version":2,"closeness_band":"COLDER","stop_requested":"YES"}""", // retired stop vector
            """{"schema_version":2,"closeness_band":"WARMER","stop_requested":"YES"}""", // retired stop vector
            """{"schema_version":3,"closeness_band":"colder","adult_emulation":"NONE"}""",
            """{"schema_version":"3","closeness_band":"COLDER","adult_emulation":"NONE"}""",
            """{"schema_version":3,"closeness_band":"COLDER","adult_emulation":"none"}""",
            """{"schema_version":3,"closeness_band":"COLDER","adult_emulation":"MIMICKED"}""",
            """{"schema_version":3,"closeness_band":"COLDER"}""", // v3 shape missing the emulation
            """{"schema_version":3,"closeness_band":"COLDER","adult_emulation":"NONE","extra":1}""",
            """{"adult_emulation":"NONE","closeness_band":"COLDER","schema_version":3}""", // key order swapped
            """{"closeness_band":"COLDER","adult_emulation":"NONE"}""",
            """{"closeness_band":"COLDER","schema_version":3}""",
            """{ "schema_version":3,"closeness_band":"COLDER","adult_emulation":"NONE"}""",
            """{"schema_version":3, "closeness_band":"COLDER","adult_emulation":"NONE"}""",
            """{"schema_version":3,"closeness_band":"COLDER","adult_emulation":"NONE"} """,
            """{"schema_version":3,"closeness_band":"COLDER","adult_emulation":"NONE"}""" + "\uFEFF",
            """{"schema_version":1,"closeness_band":"COLDER","adult_emulation":"NONE"}""",
            """{"startedAt":1,"endedAt":2,"turns":3,"summary":"a quiet night in"}""",
            """{"schema_version":3,"closeness_band":"COLDER","adult_emulation":"NONE","summary":"x"}""",
            "not json at all",
            "",
        )
        val b = enabled()
        for (r in rejects) {
            assertFalse(b.applyDigestJson(r), "should reject: " + r)
            assertNull(b.currentClosenessBand(), "no band hint after reject: " + r)
            assertNull(b.currentAdultEmulation(), "no emulation hint after reject: " + r)
            assertTrue(store.memories().isEmpty(), "no memory after reject: " + r)
            assertNull(store.get("intimacy.digestSlot"), "no slot after reject: " + r)
            assertEquals(before, bridge.snapshotJson(), "snapshot unchanged after reject: " + r)
        }
    }

    @Test
    fun payloadsOfIllegalByteLengthAreRejected() {
        // B4 pins the legal byte lengths {71, 74, 75, 78} (cap 78) on the accept set itself,
        // then rejects near-miss lengths: a 72-byte and a 77-byte payload drop with no slot.
        val vectors = listOf(COLDER_NONE, COLDER_EMULATED, UNCHANGED_NONE, UNCHANGED_EMULATED, WARMER_NONE, WARMER_EMULATED)
        assertEquals(setOf(71, 74, 75, 78), vectors.map { it.toByteArray(Charsets.UTF_8).size }.toSet())
        val byte72Payload = COLDER_NONE + "x" // 71 bytes plus one stray byte
        val byte77Payload = UNCHANGED_EMULATED.dropLast(1) // the 78-byte vector minus one byte
        assertEquals(72, byte72Payload.toByteArray(Charsets.UTF_8).size)
        assertEquals(77, byte77Payload.toByteArray(Charsets.UTF_8).size)
        val b = enabled()
        for (r in listOf(byte72Payload, byte77Payload)) {
            assertFalse(b.applyDigestJson(r), "should reject by length: " + r)
            assertNull(b.currentClosenessBand(), "no band hint after length reject: " + r)
            assertNull(b.currentAdultEmulation(), "no emulation hint after length reject: " + r)
            assertNull(store.get("intimacy.digestSlot"), "no slot after length reject: " + r)
        }
    }

    @Test
    fun secondAcceptInsideCooldownIsRejectedAndFirstSlotUnchanged() {
        val b = enabled()
        assertTrue(b.applyDigestJson(COLDER_NONE))
        assertEquals(IntimacyBridge.ClosenessBand.COLDER, b.currentClosenessBand())
        assertEquals(IntimacyBridge.AdultEmulation.NONE, b.currentAdultEmulation())
        assertFalse(b.applyDigestJson(UNCHANGED_NONE))
        assertFalse(b.applyDigestJson(WARMER_EMULATED))
        assertEquals(IntimacyBridge.ClosenessBand.COLDER, b.currentClosenessBand())
        assertEquals(IntimacyBridge.AdultEmulation.NONE, b.currentAdultEmulation())
        assertEquals(1, store.kvKeys("intimacy.digestSlot").size)
    }

    @Test
    fun acceptAfterCooldownReplacesNeverAppends() {
        val b = enabled()
        assertTrue(b.applyDigestJson(COLDER_NONE))
        clock.advance(360 * 60_000L)
        assertTrue(b.applyDigestJson(WARMER_EMULATED))
        assertEquals(IntimacyBridge.ClosenessBand.WARMER, b.currentClosenessBand())
        assertEquals(IntimacyBridge.AdultEmulation.EMULATED, b.currentAdultEmulation())
        assertEquals(1, store.kvKeys("intimacy.digestSlot").size)
        assertTrue(store.memories().isEmpty())
    }

    @Test
    fun expiryClearsSilentlyAndBackwardJumpsNeverResurrect() {
        val b = enabled()
        assertTrue(b.applyDigestJson(COLDER_NONE))
        clock.advance(360 * 60_000L + 1)
        assertNull(b.currentClosenessBand(), "expired slot exposes no hint")
        assertNull(store.get("intimacy.digestSlot"), "expired slot is deleted")
        clock.time = 1000
        assertNull(b.currentClosenessBand(), "backward jump does not resurrect")
    }

    @Test
    fun receiverExceptionMidApplyEqualsAReject() {
        val throwing = object : Store by store {
            override fun put(key: String, value: String?) {
                if (key == "intimacy.digestSlot") throw IllegalStateException("boom")
                store.put(key, value)
            }
        }
        val b = IntimacyBridge(throwing, clock, { ON }, writeDigests = true)
        assertFalse(b.applyDigestJson(COLDER_NONE))
        assertNull(b.currentClosenessBand())
        assertTrue(store.memories().isEmpty())
    }

    @Test
    fun hintExposesExactlyTheTwoEnumsWhileUnexpired() {
        // The live hint is exactly the two coarse facts, as control enums: the band and
        // the emulation, nothing else - in particular never a time.
        val b = enabled()
        assertNull(b.currentClosenessBand())
        assertNull(b.currentAdultEmulation())
        assertTrue(b.applyDigestJson(WARMER_EMULATED))
        assertEquals(IntimacyBridge.ClosenessBand.WARMER, b.currentClosenessBand())
        assertEquals(IntimacyBridge.AdultEmulation.EMULATED, b.currentAdultEmulation())
        clock.advance(360 * 60_000L)
        assertNull(b.currentClosenessBand())
        assertNull(b.currentAdultEmulation())
    }

    @Test
    fun hintNeverExposesTheHiddenExpiry() {
        // The slot's expiresAt stays hidden in the bridge's own row: no zero-arg method on
        // the bridge's public surface may hand back the hidden expiry value.
        val b = enabled()
        assertTrue(b.applyDigestJson(WARMER_NONE))
        val expiry = 1000L + 360 * 60_000L
        for (m in b.javaClass.methods) {
            if (m.parameterCount != 0) continue
            if (m.declaringClass == Any::class.java) continue // toString etc.
            val value = runCatching { m.invoke(b) }.getOrNull()
            assertFalse(value is Long && value == expiry, "hint surface ${m.name} exposes the hidden expiry")
        }
    }

    @Test
    fun retiredStopVectorsAreRejected() {
        // P18: stop signalling never crosses. The retired four-field vectors are
        // not canonical, so they are dropped and leave no slot behind.
        val b = enabled()
        assertFalse(b.applyDigestJson(UNCHANGED_YES))
        assertNull(b.currentClosenessBand())
        assertNull(b.currentAdultEmulation())
        assertNull(store.get("intimacy.digestSlot"))
    }

    @Test
    fun retiredV2VectorsAreRejected() {
        // B4: the v3 cutover accepts the six v3 vectors only - the retired band-only
        // v2 vectors are non-canonical bytes, rejected with zero state change.
        val b = enabled()
        for (v in listOf(V2_COLDER, V2_UNCHANGED, V2_WARMER)) {
            assertFalse(b.applyDigestJson(v), "should reject retired v2: " + v)
            assertNull(b.currentClosenessBand(), "no band hint after v2 reject: " + v)
            assertNull(b.currentAdultEmulation(), "no emulation hint after v2 reject: " + v)
            assertTrue(store.memories().isEmpty(), "no memory after v2 reject: " + v)
            assertNull(store.get("intimacy.digestSlot"), "no slot after v2 reject: " + v)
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
        val applied = IntimacyBridge(storeApplied, clock, { ON }, writeDigests = true)
        val plain = IntimacyBridge(storePlain, clock, { ON })

        assertTrue(applied.applyDigestJson(WARMER_NONE))
        assertEquals(plain.snapshotJson(), applied.snapshotJson(), "apply must not change snapshot bytes")

        clock.advance(360 * 60_000L)
        assertTrue(applied.applyDigestJson(COLDER_NONE))
        assertEquals(plain.snapshotJson(), applied.snapshotJson(), "replace must not change snapshot bytes")

        clock.advance(360 * 60_000L + 1)
        assertNull(applied.currentClosenessBand())
        assertEquals(plain.snapshotJson(), applied.snapshotJson(), "expiry must not change snapshot bytes")
    }

    @Test
    fun bridgeIsOffInDefaultSettings() {
        assertFalse(IntimacyBridge(store, clock, { UserSettings() }).enabled())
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
            "EMULATED", // canonical emulation token
            "ClosenessBand", "StopRequested", "AdultEmulation", // enum type names
            "closeness_band", "stop_requested", "schema_version", "adult_emulation", // digest field names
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
        assertTrue(bridge.applyDigestJson(WARMER_EMULATED), "hint live for this test")
        assertEquals(IntimacyBridge.ClosenessBand.WARMER, bridge.currentClosenessBand())
        assertEquals(IntimacyBridge.AdultEmulation.EMULATED, bridge.currentAdultEmulation())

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
        val bridge = IntimacyBridge(store, clock, { ON }, writeDigests = true)
        assertTrue(bridge.applyDigestJson(COLDER_NONE))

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
        assertTrue(bridge.applyDigestJson(WARMER_NONE))
        // The hint's only footprint is the bridge's own hidden slot row: no
        // message, memory, or prompt-input surface gains a copy of it.
        assertEquals(listOf("intimacy.digestSlot"), store.kvKeys("intimacy."))
        assertTrue(store.recentMessages(50).isEmpty(), "no transcript copy of the hint")
        assertTrue(store.memories().isEmpty(), "no memory copy of the hint")
    }

    @Test
    fun stringReturningSurfaceNeverCarriesTheSlot() {
        val b = enabled()
        assertTrue(b.applyDigestJson(WARMER_NONE))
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
        // B4: the six v3 canonical vectors - the whole accept set, fixed key order, no whitespace.
        private const val COLDER_NONE = """{"schema_version":3,"closeness_band":"COLDER","adult_emulation":"NONE"}"""
        private const val COLDER_EMULATED = """{"schema_version":3,"closeness_band":"COLDER","adult_emulation":"EMULATED"}"""
        private const val UNCHANGED_NONE = """{"schema_version":3,"closeness_band":"UNCHANGED","adult_emulation":"NONE"}"""
        private const val UNCHANGED_EMULATED = """{"schema_version":3,"closeness_band":"UNCHANGED","adult_emulation":"EMULATED"}"""
        private const val WARMER_NONE = """{"schema_version":3,"closeness_band":"WARMER","adult_emulation":"NONE"}"""
        private const val WARMER_EMULATED = """{"schema_version":3,"closeness_band":"WARMER","adult_emulation":"EMULATED"}"""
        // Retired at the v3 cutover: the band-only v2 vectors must be rejected like any other
        // non-canonical bytes - no dual acceptance of v2 and v3.
        private const val V2_COLDER = """{"schema_version":2,"closeness_band":"COLDER"}"""
        private const val V2_UNCHANGED = """{"schema_version":2,"closeness_band":"UNCHANGED"}"""
        private const val V2_WARMER = """{"schema_version":2,"closeness_band":"WARMER"}"""
        // P18: retired stop-bearing vector; the bridge must reject it.
        private const val UNCHANGED_YES = """{"schema_version":2,"closeness_band":"UNCHANGED","stop_requested":"YES"}"""
        private const val READ_JSON = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""

        private fun clockAt(h: Int): Long =
            Clock().at(java.time.LocalDate.of(2026, 12, 12), java.time.LocalTime.of(h, 0)) // a Saturday
    }
}
