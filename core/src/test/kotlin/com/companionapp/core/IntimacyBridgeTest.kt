package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.jsonObject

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
    fun snapshotCarriesTheSchemaVersionAndAStableCompanionId() {
        save(card())
        val json = bridge.snapshotJson()
        val s = lenientJson.decodeFromString(IntimacyBridge.Snapshot.serializer(), json)
        assertEquals(1, s.schemaVersion)
        assertTrue(json.contains("\"schema_version\":1"), "schema_version is always written, even at its default")
        assertEquals(IntimacyBridge.COMPANION_ID, s.companionId)
        assertTrue(Regex("[A-Za-z0-9._:-]{1,128}").matches(s.companionId))
        // Renaming the character keeps the id, so Companion 2 sees an Update of the same companion.
        save(card().copy(name = "Samira"))
        val renamed = lenientJson.decodeFromString(IntimacyBridge.Snapshot.serializer(), bridge.snapshotJson())
        assertEquals(s.companionId, renamed.companionId)
    }

    @Test
    fun snapshotHasExactlyTheFieldsCompanion2Accepts() {
        // Companion 2 rejects unknown fields, so the top level must be exactly these keys.
        save(card())
        val top = kotlinx.serialization.json.Json.parseToJsonElement(bridge.snapshotJson()).jsonObject.keys
        assertEquals(setOf("schema_version", "companion_id", "persona", "relationship", "memories", "recentTranscript", "takenAt"), top)
    }

    @Test
    fun memoriesAreCappedAtFortyMostImportantFirst() {
        save(card())
        for (i in 1..50) store.addMemory(Memory(text = "m$i", kind = Memory.KIND_EVENT, importance = if (i == 50) 5 else 1, createdAt = i.toLong()))
        val s = lenientJson.decodeFromString(IntimacyBridge.Snapshot.serializer(), bridge.snapshotJson())
        assertEquals(40, s.memories.size)
        assertEquals("m50", s.memories.first().text)
    }

    @Test
    fun bridgeIsOffInDefaultSettings() {
        assertFalse(IntimacyBridge(store, clock, { UserSettings() }).enabled())
        assertFalse(UserSettings().intimacyModule)
    }

    @Test
    fun nothingComesBackIntoTheApp() {
        // One way only: the bridge has no method that takes anything from Companion 2.
        val names = IntimacyBridge::class.java.methods.map { it.name }
        assertTrue(names.none { it.contains("digest", ignoreCase = true) || it.startsWith("apply") }, names.toString())
    }
}
