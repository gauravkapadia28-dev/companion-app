package com.companionapp.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CardMigrationTest {
    private val fixture = File("src/test/resources/fixtures/card-v1.json").readText()
    private val tags = repoBehaviour().tags.tags

    private class RecordingStore(private val backing: InMemoryStore = InMemoryStore()) : Store by backing {
        val writes = mutableListOf<String>()
        var failVersionWrite = false

        override fun put(key: String, value: String?) {
            writes += "put:$key"
            if (failVersionWrite && key == CardMigration.KEY_DATA_VERSION) error("test interruption")
            backing.put(key, value)
        }

        override fun putRecord(kind: String, key: String, json: String?) {
            writes += "record:$kind/$key"
            backing.putRecord(kind, key, json)
        }

        override fun nextId(counterKey: String): Long {
            writes += "nextId:$counterKey"
            return backing.nextId(counterKey)
        }
    }

    private fun engine(store: Store = InMemoryStore(), client: FakeClient = FakeClient { _, _ -> "{}" }): CompanionEngine {
        val clock = FixedClock(FixedClock(0).at(LocalDate.of(2026, 12, 12), LocalTime.of(20, 0)))
        val b = repoBehaviour()
        val s = UserSettings()
        return CompanionEngine(store, Router(client, store, { b }, { s }, clock), { b }, { s }, clock, Random(7))
    }

    private fun withUnknownProperty(raw: String): String {
        val o = lenientJson.parseToJsonElement(raw).jsonObject.toMutableMap()
        o["futureOnly"] = JsonPrimitive("keep-me")
        return JsonObject(o).toString()
    }

    private fun snapshot(store: Store): List<Any?> = listOf(
        store.get(CompanionEngine.KEY_CHARACTER),
        store.get(CardMigration.KEY_BEFORE),
        store.get(CardMigration.KEY_DATA_VERSION),
        store.get(CompanionEngine.KEY_SETTINGS),
        store.record(LifeRecords.K_ROUTINE, "routine"),
        store.records(LifeRecords.K_FESTIVALS),
        store.records(Evolution.K_PROPOSAL),
        store.records(Evolution.K_DRAFT),
        store.get(CompanionEngine.KEY_PENDING_TURN),
        store.recentMessages(Int.MAX_VALUE),
    )

    private fun seedSnapshot(store: RecordingStore, e: CompanionEngine, raw: String, marker: String?) {
        store.put(CompanionEngine.KEY_CHARACTER, raw)
        store.put(CardMigration.KEY_DATA_VERSION, marker)
        store.put(CardMigration.KEY_BEFORE, "previous-copy")
        store.put(CompanionEngine.KEY_SETTINGS, """{"web":false}""")
        LifeRecords(store).saveRoutine(Routine(listOf(RoutineBlock(
            days = "Sat,Sun", start = "00:45", end = "09:30", what = "asleep",
            phone = "asleep", kind = "sleep", jitterMinutes = 0,
        ))))
        e.evolution.saveProposal(Proposal("p1", "small", "habit", "Quieter", "why",
            edits = mapOf("neverList" to "never shout", "profileInReplies" to "true"), createdAt = 1))
        e.evolution.saveDraft(ShapingDraft("d1", "be gentler", "gentler",
            mapOf("neverList" to "never mock them", "personality" to "gentle"), emptyList(), 1))
        val pendingId = store.addMessage(Message(role = Role.USER, text = "unchanged", createdAt = 0))
        store.put(CompanionEngine.KEY_PENDING_TURN, PendingTurn(1, 0, pendingId, null).encode())
    }

    private fun migrated(): CharacterCard =
        lenientJson.decodeFromString(CharacterCard.serializer(), CardMigration.migrate(fixture, tags).card.toString())

    @Test fun fixtureMigratesToTheExpectedCard() {
        val c = migrated()
        assertEquals("close friend", c.relationshipKind)
        assertEquals("best friend", c.relationship, "the text itself is kept")
        assertEquals("babe", c.neverWords)
        assertEquals("never talk about my ex", c.neverDo)
        assertFalse("voice note sender" in c.tags)
        assertTrue("quick responder" in c.tags && "night owl" in c.tags && "banter" in c.tags)
        assertEquals("quick", c.replyPace, "quick responder sets a quick pace")
        assertEquals("sometimes", c.textsFirst); assertEquals("on", c.fixTypos); assertEquals("even", c.usualMood)
        // Round 4, A5b: the old default-looking work hours are already configured legacy hours and are kept;
        // the new empty work-day defaults apply only to a new card. sleepShift is still not applied here.
        assertEquals(SimpleSchedule(wake = "07:30", sleep = "23:45", workDays = "Mon,Tue,Wed,Thu,Fri",
            workStart = "09:30", workEnd = "18:30", workPhone = "nearby"), c.schedule,
            "configured legacy hours are preserved; sleepShift is not applied during the move")
        assertEquals("Asha", c.name); assertEquals("hahaha", c.voice.laugh)
        assertTrue(CardMigration.migrate(fixture, tags).profileWasInReplies)
    }

    @Test fun migratingTwiceChangesNothing() {
        val once = CardMigration.migrate(fixture, tags).card
        assertFalse(CardMigration.needs(once))
        val card = lenientJson.encodeToString(CharacterCard.serializer(), migrated())
        assertFalse(CardMigration.needs(card), "a saved new-shape card is never migrated again")
    }

    @Test fun relationshipKindAndNeverSplitLeanSafe() {
        assertEquals("partner", CardMigration.relationshipKind("my girlfriend"))
        assertEquals("partner", CardMigration.relationshipKind("Husband"))
        assertEquals("close friend", CardMigration.relationshipKind("best friend"))
        assertEquals("close friend", CardMigration.relationshipKind("close friend"))
        assertEquals("friend", CardMigration.relationshipKind("friend from work"))
        assertEquals("close friend", CardMigration.relationshipKind("flatmate"))
        assertEquals("close friend", CardMigration.relationshipKind(""))
        val (words, does) = CardMigration.splitNever("babe\nbro\nlol ok\nnever talk about my ex\nuse slurs\nmention the job\nno politics please")
        assertEquals(listOf("babe", "bro", "lol ok"), words)
        assertEquals(listOf("never talk about my ex", "use slurs", "mention the job", "no politics please"), does)
    }

    @Test fun handSetValuesAreNeverOverwritten() {
        val o = lenientJson.parseToJsonElement(fixture).jsonObject.toMutableMap()
        o["tags"] = JsonPrimitive("emoji heavy, one-word replier, typo tolerant")
        o["voice"] = JsonObject((o["voice"] as JsonObject) + ("emojiRate" to JsonPrimitive(0.5)))
        val c = lenientJson.decodeFromString(CharacterCard.serializer(), CardMigration.migrate(JsonObject(o), tags).card.toString())
        assertEquals(0.5, c.voice.emojiRate, "a hand-set emoji rate stays")
        assertEquals(14, c.voice.usualWordsMax, "a hand-set word range stays")
        assertEquals("off", c.fixTypos)
    }

    @Test fun startupMoveIsCompleteAndRunsOnce() {
        val store = InMemoryStore()
        store.put(CompanionEngine.KEY_CHARACTER, fixture)
        store.putRecord(LifeRecords.K_FESTIVALS, "2026", """[{"date":"2026-11-08","name":"Diwali"}]""")
        val e = engine(store)
        e.evolution.saveProposal(Proposal("p1", "small", "habit", "Quieter", "why", edits = mapOf("neverList" to "never shout", "profileInReplies" to "true"), createdAt = 1))
        e.evolution.saveDraft(ShapingDraft("d1", "be gentler", "gentler", mapOf("neverList" to "never mock them", "personality" to "gentle"), emptyList(), 1))

        assertTrue(e.migrateData())
        assertEquals(fixture, store.get(CardMigration.KEY_BEFORE), "the untouched card is kept")
        assertEquals("2", store.get(CardMigration.KEY_DATA_VERSION))
        assertEquals("1", store.get(CardMigration.KEY_PROFILE_NOTE))
        assertEquals("never talk about my ex", e.character().neverDo)
        assertFalse(CardMigration.needs(store.get(CompanionEngine.KEY_CHARACTER)!!))
        assertEquals("Diwali", e.life.festivals(2026)!!.single().name, "the list moved to the city's key")
        assertNotNull(store.record(LifeRecords.K_FESTIVALS, "pune|2026"))
        assertEquals(mapOf("neverDo" to "never shout"), e.evolution.proposals().single().edits)
        assertEquals(mapOf("neverDo" to "never mock them", "personality" to "gentle"), e.evolution.drafts().single().edits)
        // Approving the moved proposal now changes the card, because neverDo is editable.
        assertEquals("never shout", e.evolution.cardWith(e.evolution.proposals().single().edits).neverDo)

        val after = store.get(CompanionEngine.KEY_CHARACTER)
        assertFalse(e.migrateData(), "a second run changes nothing")
        assertEquals(after, store.get(CompanionEngine.KEY_CHARACTER))
        assertEquals(fixture, store.get(CardMigration.KEY_BEFORE))

        // A restored old backup brings the old card back; the move runs again.
        store.put(CompanionEngine.KEY_CHARACTER, fixture); store.put(CardMigration.KEY_DATA_VERSION, null)
        assertTrue(e.migrateData())
        assertEquals("babe", e.character().neverWords)
    }

    @Test fun futureOldShapeIsBlockedBeforeAnyMigrationWrite() {
        val store = RecordingStore()
        val client = FakeClient { _, _ -> error("unexpected provider call") }
        val e = engine(store, client)
        val raw = withUnknownProperty(fixture)
        seedSnapshot(store, e, raw, "99")
        val before = snapshot(store)
        store.writes.clear()

        assertFalse(e.migrateData(), "a readable card marked as a future version must not be migrated")
        assertEquals("Asha", e.character().name, "the unsupported card stays readable without legacy conversion")
        assertEquals(before, snapshot(store), "the complete saved snapshot stays byte-for-byte intact")
        assertTrue(store.writes.isEmpty(), "attempted writes: ${store.writes}")
        assertTrue(client.calls.isEmpty() && client.embedded.isEmpty(), "no provider call is allowed")
    }

    @Test fun futureCurrentShapeIsBlockedBeforeAnyWriteOrProviderCall() {
        val store = RecordingStore()
        val client = FakeClient { _, _ -> error("unexpected provider call") }
        val e = engine(store, client)
        val raw = withUnknownProperty(CardMigration.migrate(fixture, tags).card.toString())
        seedSnapshot(store, e, raw, "99")
        val before = snapshot(store)
        store.writes.clear()

        assertFalse(e.migrateData())
        assertEquals(Readiness.UnsupportedVersion(CardMigration.UnsupportedReason.FUTURE, "99"), e.readiness())
        assertFalse(e.readiness().allowsWork)
        assertFalse(e.saveCharacter(CharacterCard(name = "Must not overwrite")))
        assertEquals(before, snapshot(store))
        assertTrue(store.writes.isEmpty(), "attempted writes: ${store.writes}")
        assertTrue(client.calls.isEmpty() && client.embedded.isEmpty())
    }

    @Test fun futureMarkerWithUndecodableCardStaysUnsupported() {
        val store = RecordingStore()
        val e = engine(store)
        store.put(CompanionEngine.KEY_CHARACTER, """{"name":"Asha","replyPace":{"speed":2}}""")
        store.put(CardMigration.KEY_DATA_VERSION, "99")
        store.writes.clear()

        assertEquals(Readiness.UnsupportedVersion(CardMigration.UnsupportedReason.FUTURE, "99"), e.readiness())
        assertFalse(e.saveCharacter(CharacterCard(name = "Must not overwrite")))
        assertTrue(store.writes.isEmpty(), "attempted writes: ${store.writes}")
    }

    @Test fun malformedExplicitMarkerIsBlockedWithItsOwnRecoveryReason() {
        for (marker in listOf("not-a-version", "2.5", "")) {
            val store = RecordingStore()
            val client = FakeClient { _, _ -> error("unexpected provider call") }
            val e = engine(store, client)
            seedSnapshot(store, e, withUnknownProperty(fixture), marker)
            val before = snapshot(store)
            store.writes.clear()

            assertFalse(e.migrateData(), "marker '$marker' must not be treated as legacy")
            assertEquals(Readiness.UnsupportedVersion(CardMigration.UnsupportedReason.MALFORMED, marker), e.readiness())
            assertEquals(before, snapshot(store))
            assertTrue(store.writes.isEmpty(), "attempted writes for '$marker': ${store.writes}")
            assertTrue(client.calls.isEmpty() && client.embedded.isEmpty())
        }
    }

    @Test fun unsupportedCardCannotClearOrReplayPendingReview() {
        val store = RecordingStore()
        val e = engine(store)
        seedSnapshot(store, e, withUnknownProperty(fixture), "99")
        Entry.markReviewPending(store)
        val before = snapshot(store)
        store.writes.clear()
        assertNull(e.retryPendingReview())
        assertEquals(Readiness.UnsupportedVersion(CardMigration.UnsupportedReason.FUTURE, "99"), e.readiness())
        assertEquals(before, snapshot(store))
        assertTrue(store.writes.isEmpty(), "attempted writes: ${store.writes}")
    }

    @Test fun currentDataAndFreshInstallRemainStable() {
        val currentStore = RecordingStore()
        val currentEngine = engine(currentStore)
        val current = withUnknownProperty(CardMigration.migrate(fixture, tags).card.toString())
        seedSnapshot(currentStore, currentEngine, current, CardMigration.VERSION.toString())
        val currentBefore = snapshot(currentStore)
        currentStore.writes.clear()
        assertFalse(currentEngine.migrateData())
        assertEquals(Readiness.Ready, currentEngine.readiness())
        assertEquals(currentBefore, snapshot(currentStore))
        assertTrue(currentStore.writes.isEmpty(), "current data attempted writes: ${currentStore.writes}")

        val freshStore = RecordingStore()
        val freshEngine = engine(freshStore)
        val freshBefore = snapshot(freshStore)
        freshStore.writes.clear()
        assertEquals(Readiness.AbsentSetup, freshEngine.readiness())
        assertTrue(freshEngine.readiness().allowsWork)
        assertFalse(freshEngine.migrateData())
        assertEquals(freshBefore, snapshot(freshStore))
        assertTrue(freshStore.writes.isEmpty(), "fresh install attempted writes: ${freshStore.writes}")

        val markerOnlyStore = RecordingStore()
        markerOnlyStore.put(CardMigration.KEY_DATA_VERSION, "99")
        val markerOnlyEngine = engine(markerOnlyStore)
        val markerOnlyBefore = snapshot(markerOnlyStore)
        markerOnlyStore.writes.clear()
        assertEquals(Readiness.UnsupportedVersion(CardMigration.UnsupportedReason.FUTURE, "99"), markerOnlyEngine.readiness())
        assertFalse(markerOnlyEngine.migrateData())
        assertEquals(markerOnlyBefore, snapshot(markerOnlyStore), "a marker-only incompatible store is not fresh setup")
        assertTrue(markerOnlyStore.writes.isEmpty())
    }

    @Test fun invalidJsonKeepsCorruptRecoveryPrecedenceAndDoesNotWrite() {
        val store = RecordingStore()
        val e = engine(store)
        store.put(CompanionEngine.KEY_CHARACTER, "{broken")
        store.put(CardMigration.KEY_DATA_VERSION, "99")
        val before = snapshot(store)
        store.writes.clear()
        assertEquals(Readiness.CorruptCard, e.readiness())
        assertFalse(e.migrateData())
        assertEquals(before, snapshot(store))
        assertTrue(store.writes.isEmpty(), "attempted writes: ${store.writes}")
    }

    @Test fun interruptedSupportedUpgradeRollsBackAndDeliberateRetrySucceedsOnce() {
        val store = RecordingStore()
        val client = FakeClient { _, _ -> error("unexpected provider call") }
        val e = engine(store, client)
        seedSnapshot(store, e, fixture, "1")
        val before = snapshot(store)
        store.writes.clear()
        store.failVersionWrite = true
        assertFailsWith<IllegalStateException> { e.migrateData() }
        store.failVersionWrite = false
        assertEquals(before, snapshot(store), "the final marker failure rolls back every earlier write")
        assertTrue(store.writes.isNotEmpty(), "the attempted writes must be recorded even after rollback")

        val reopened = engine(store, client)
        assertTrue(reopened.readiness().allowsWork)
        assertTrue(reopened.migrateData(), "a deliberate retry of the supported upgrade succeeds")
        assertEquals("2", store.get(CardMigration.KEY_DATA_VERSION))
        assertEquals(fixture, store.get(CardMigration.KEY_BEFORE), "the original supported card is kept")
        val after = snapshot(store)
        assertFalse(reopened.migrateData(), "the completed upgrade runs only once")
        assertEquals(after, snapshot(store))
        assertTrue(client.calls.isEmpty() && client.embedded.isEmpty())
    }

    @Test fun unmigratedCardIsReadInMemoryWithoutSaving() {
        val store = InMemoryStore()
        store.put(CompanionEngine.KEY_CHARACTER, fixture)
        val e = engine(store)
        assertEquals("babe", e.character().neverWords)
        assertEquals(fixture, store.get(CompanionEngine.KEY_CHARACTER))
    }

    @Test fun anUnreadableCardIsNeverOverwrittenWithABlankOne() {
        val store = InMemoryStore()
        val e = engine(store)
        store.put(CompanionEngine.KEY_CHARACTER, """{"name": "Asha", "voice": "not an object"""")
        val blank = e.character()
        assertEquals("", blank.name, "character() still hands out a blank card")
        assertFalse(e.saveCharacter(blank.copy(name = "Oops")))
        assertTrue(store.get(CompanionEngine.KEY_CHARACTER)!!.contains("not an object"), "the stored card is untouched")
        assertTrue(store.recentMessages(5).any { it.kind == Message.KIND_NOTICE })
        assertFalse(e.migrateData() && store.get(CompanionEngine.KEY_CHARACTER)!!.contains("Oops"))
        store.put(CompanionEngine.KEY_CHARACTER, null)
        assertTrue(e.saveCharacter(CharacterCard(name = "New")), "with nothing stored, saving works")
    }

    @Test fun oldExportImportsMigrated() {
        val v2 = """{"spec":"chara_card_v2","spec_version":"2.0","data":{"name":"Asha","extensions":{"companion_app":$fixture}}}"""
        assertEquals(migrated(), CardExport.fromV2(v2, tags))
        val exported = CardExport.toV2(migrated())
        assertTrue(""""tags":["quick responder","banter","night owl"]""" in exported)
        assertEquals(migrated(), CardExport.fromV2(exported, tags))
    }

    @Test fun undoingAnOldNeverListChangeSkipsIt() {
        val store = InMemoryStore()
        val e = engine(store)
        e.saveCharacter(migrated())
        val patch = CardPatch(JsonObject(mapOf("neverList" to JsonPrimitive("babe"))),
            JsonObject(mapOf("neverList" to JsonPrimitive("babe\nnever talk about my ex"))))
        store.putRecord(Evolution.K_CHANGE, "cs1", lenientJson.encodeToString(ChangeSet.serializer(),
            ChangeSet("cs1", 5, "Studio edit", "studio", lines = listOf("neverList changed"), cardPatch = patch)))
        val before = store.get(CompanionEngine.KEY_CHARACTER)
        val r = e.evolution.undoWithResult("cs1")
        assertTrue(r.undone)
        assertEquals(setOf("neverList"), r.skippedFields)
        assertEquals(before, store.get(CompanionEngine.KEY_CHARACTER))
        // Its old value still shows in the history of Things they don't do.
        store.putRecord(Evolution.K_CHANGE, "cs2", lenientJson.encodeToString(ChangeSet.serializer(),
            ChangeSet("cs2", 6, "Studio edit", "studio", cardPatch = patch)))
        assertEquals("babe", e.evolution.fieldHistory("neverDo").first().value)
        assertNull(e.evolution.fieldHistory("neverWords").firstOrNull())
    }
}
