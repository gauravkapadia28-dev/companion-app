package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IntimacyBridgeTest {

    private val store = InMemoryStore()
    private val bridge = IntimacyBridge(store, FixedClock(1000), { UserSettings() })

    private fun card() = CharacterCard(
        name = "Sam", userName = "G", relationship = "partner", stage = "close",
        personality = "warm, teasing", values = "honesty", interests = "birds, baking",
    )

    private fun save(c: CharacterCard) =
        store.put(CompanionEngine.KEY_CHARACTER, lenientJson.encodeToString(CharacterCard.serializer(), c))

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
        assertNull(bridge.applyDigestJson("""{"startedAt":1,"endedAt":2,"turns":3,"summary":"a quiet night in"}"""))
    }

    @Test
    fun digestWritesOnePlainMemoryWhenEnabled() {
        val on = IntimacyBridge(store, FixedClock(1000), { UserSettings() }, writeDigests = true)
        val id = on.applyDigestJson("""{"startedAt":1,"endedAt":2,"turns":3,"summary":"a quiet night in"}""")
        assertTrue(id != null)
        val m = store.memory(id!!)
        assertEquals("a quiet night in", m!!.text)
        assertEquals(Memory.KIND_SHARED, m.kind)
    }

    @Test
    fun digestWithAnExplicitSummaryIsRefusedEvenWhenEnabled() {
        val on = IntimacyBridge(store, FixedClock(1000), { UserSettings() }, writeDigests = true)
        assertNull(on.applyDigestJson("""{"startedAt":1,"endedAt":2,"turns":3,"summary":"sexual things"}"""))
        assertTrue(store.memories().isEmpty())
    }

    @Test
    fun bridgeIsOffInDefaultSettings() {
        assertFalse(bridge.enabled())
        assertFalse(UserSettings().intimacyModule)
    }
}
