package com.companionapp.core

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** docs/review/data-inventory.md against the code: what is stored, and what each delete, export and restore does with it. */
class DataInventoryTest {
    private class Row(val names: List<String>, val backup: String, val delete: String)

    private val rows = File(StoredNames.root, "docs/review/data-inventory.md").readLines()
        .filter { it.startsWith("| ") && "`" in it }
        .map { line ->
            val cells = line.trim().trim('|').split("|").map { it.trim() }
            assertEquals(6, cells.size, "a cell for every column: $line")
            assertTrue(cells.none { it.isEmpty() }, "nothing left blank: $line")
            Row(Regex("`([^`]+)`").findAll(cells[0]).map { it.groupValues[1] }.toList(), cells[1], cells[4])
        }
    private fun names(space: String) = rows.flatMap { it.names }.filter { it.startsWith("$space/") }.map { it.removePrefix("$space/") }

    // ---- everything stored is listed ----

    private fun matches(listed: String, stored: String) = when {
        listed.endsWith("*") -> stored == listed.dropLast(1)
        // Clearing by the start of a name covers names that are listed by themselves.
        stored.endsWith(".") -> listed.startsWith(stored)
        else -> listed == stored
    }

    private fun unlisted(stored: Set<String>, listed: List<String>) = stored.filter { s ->
        listed.none { matches(it, s) || s.endsWith(".") && it.startsWith(s) }
    }

    @Test fun everyStoredNameIsInTheInventory() {
        val found = StoredNames.find()
        assertTrue(found.kv.size > 100 && found.records.size > 30, "the source was read")
        assertEquals(emptyList(), found.unknown, "a store call whose name can't be read: use a constant or a literal")
        val help = "Add it to docs/review/data-inventory.md and check what backup, the exports, each delete and Companion 2 do with it"
        assertEquals(emptyList(), unlisted(found.kv, names("kv")), help)
        assertEquals(emptyList(), unlisted(found.records, names("rec")), help)
        // A clearing prefix without its own records isn't enough to call a new "foo.*" listed.
        assertEquals(listOf("brand.new.", "brand_new"), unlisted(setOf("brand.new.", "brand_new"), names("kv") + names("rec")))
    }

    @Test fun nothingListedHasGone() {
        val found = StoredNames.find()
        assertEquals(emptyList(), names("kv").filter { n -> found.kv.none { it == n.removeSuffix("*") } })
        assertEquals(emptyList(), names("rec").filter { it !in found.records })
        val all = rows.flatMap { it.names }
        assertEquals(all.distinct(), all, "listed once")
    }

    @Test fun everyTableIsListed() {
        val sql = File(StoredNames.root, "app/src/main/java/com/companionapp/SqliteStore.kt").readText()
        val tables = Regex("""CREATE (?:VIRTUAL )?TABLE (?:IF NOT EXISTS )?(\w+)""")
            .findAll(sql).map { it.groupValues[1] }.toSet()
        assertEquals(tables - setOf("kv", "life", "search_fts", "search_fts_fallback"), names("table").toSet())
    }

    // ---- delete does what the table says ----

    private val parts = listOf(DataWiper.CHAT, DataWiper.MEMORY, DataWiper.LIFE, DataWiper.COSTS)

    private fun seeded() = InMemoryStore().apply {
        names("kv").forEach { put(it.replace("*", "9"), "1") }
        names("rec").forEach { putRecord(it, "9", "{}") }
        addMessage(Message(role = Role.USER, text = "hi", createdAt = 5))
        addMessage(Message(role = Role.USER, text = "see https://example.org/test", createdAt = 6))
        val index = index() as InMemoryIndex
        index.saveEpisode(ConversationEpisode(startMsgId = 1, endMsgId = 2, startAt = 5, endAt = 6, localDate = "2026-01-01"))
        index.replaceItemTags(IndexItemType.MSG, 1, listOf(ItemTag(IndexItemType.MSG, 1, "tea")))
        index.replaceItemEntities(IndexItemType.MSG, 1, listOf(ItemEntity(IndexItemType.MSG, 1, "person", "p1")))
        index.replaceItemTemporal(IndexItemType.MSG, 1, listOf(ItemTemporal(IndexItemType.MSG, 1, "2026-01-01")))
        index.saveProvenance(ExchangeProvenance(exchangeId = 1, createdAt = 5, contextMode = "normal", tokenBudget = 100, tokensUsed = 1))
        index.addBondEvent(BondEvent(localDate = "2026-01-01", dimension = "trust", delta = 0.1, reason = "test", createdAt = 5))
        index.saveIndexState(IndexState(indexName = "item_tags", schemaRev = 6))
        addMemory(Memory(text = "likes chai", createdAt = 5))
        addSummary(Summary(period = "day", start = 0, end = 9, text = "tea", createdAt = 5))
        addTombstone(Tombstone(text = "has a cat", about = "", deletedAt = 5))
        addCost(CostEntry(at = 5, job = "compose", model = "m", provider = null, promptTokens = 1, completionTokens = 1, cachedTokens = 0, costUsd = 0.1, latencyMs = 1, ok = true))
        // Real ones, so what reads them while deleting finds something it understands.
        kvKeys("memory.exclusion.").forEach { put(it, null) }
        put("memory.exclusion.9", """{"id":9,"kind":"TIME","about":"train","subject":["train"],"values":["490"],"at":5}""")
        put("memory.wrong_claim.9", """{"old":"has a cat","new":"has a dog","at":5}""")
    }

    private fun has(store: Store, name: String): Boolean = name.substringAfter('/').let { n ->
        when (name.substringBefore('/')) {
            "kv" -> if (n.endsWith("*")) store.kvKeys(n.dropLast(1)).isNotEmpty() else store.get(n) != null
            "rec" -> store.records(n).isNotEmpty()
            else -> when (n) {
                "messages" -> store.messagesAfter(0).isNotEmpty()
                "memories" -> store.memoriesIncludingPending().isNotEmpty()
                "summaries" -> store.summaries().isNotEmpty()
                "tombstones" -> store.tombstones().isNotEmpty()
                "cost_log" -> store.recentCosts(1).isNotEmpty()
                "conversation_episodes" -> (store.index() as? InMemoryIndex)?.hasAnyIndexData(n) == true
                "item_tags" -> (store.index() as? InMemoryIndex)?.hasAnyIndexData(n) == true
                "item_entities" -> (store.index() as? InMemoryIndex)?.hasAnyIndexData(n) == true
                "item_temporal" -> (store.index() as? InMemoryIndex)?.hasAnyIndexData(n) == true
                "exchange_provenance" -> (store.index() as? InMemoryIndex)?.hasAnyIndexData(n) == true
                "bond_events" -> (store.index() as? InMemoryIndex)?.hasAnyIndexData(n) == true
                "index_state" -> (store.index() as? InMemoryIndex)?.hasAnyIndexData(n) == true
                "shared_urls" -> store.sharedUrls().isNotEmpty()
                else -> error("No check for table $n")
            }
        }
    }

    @Test fun eachDeleteRemovesWhatTheInventorySaysAndNothingElse() {
        for (part in parts) {
            val store = seeded()
            DataWiper.wipe(store, part)
            for (row in rows) if (!row.delete.startsWith("partly")) {
                val words = row.delete.substringBefore(" except").split(",").map { it.trim() }
                assertTrue(words == listOf("everything only") || words.all { it in parts }, "Delete is written in the agreed words: ${row.delete}")
                for (name in row.names) if (!name.startsWith("file/"))
                    assertEquals(part !in words, has(store, name), "$name after deleting $part")
            }
        }
    }

    @Test fun deletingTheChatTakesItsPhotosAndLeavesThePictureStop() {
        val store = InMemoryStore()
        store.put("image.path.1", "/i/mine.jpg"); store.put("image.path.2", "/i/kept.jpg"); store.put("image.stop", "{}")
        val gone = mutableListOf<String>()
        DataWiper.wipe(store, DataWiper.CHAT, { gone += it }, { setOf("/i/kept.jpg") })
        assertEquals(listOf("/i/mine.jpg"), gone)
        assertNotNull(store.get("image.stop"), "pictures over the price stay stopped")
    }

    @Test fun deletingTheirMemoryIsNotUndoneByReadingTheOldChatAgain() {
        val store = InMemoryStore()
        fun say(at: Long) = store.addMessage(Message(role = Role.USER, text = "my train leaves at 8:10", createdAt = at))
        say(1_000); say(2_000)
        store.put(MemoryKeeper.KEY_CURATED_AT, "1500")
        store.addTombstone(Tombstone(text = "Works at the Harbour bakery", about = "", deletedAt = 1_500))
        store.addMemory(Memory(text = "Takes the train", createdAt = 1_000))
        DataWiper.wipe(store, DataWiper.MEMORY)
        assertTrue(store.memories().isEmpty())
        val since = store.get(MemoryKeeper.KEY_CAPTURED)!!.toLong()
        assertTrue(captureCandidates(store, since).isEmpty(), "nothing old is learned again")
        assertEquals("2001", store.get(MemoryKeeper.KEY_STARTS_AT))
        assertEquals("2001", store.get(MemoryKeeper.KEY_CURATED_AT))
        assertTrue(Exclusions.guard(store).states("She works at the Harbour bakery"), "the chat still says it, so it stays held back")
        say(3_000)
        assertEquals(1, captureCandidates(store, since).size, "what is said from now on is")
    }

    private fun engine(store: Store, now: Long, called: () -> Unit = {}): CompanionEngine {
        val clock = FixedClock(now)
        val client = FakeClient { _, _ -> called(); "{}" }
        return CompanionEngine(store, Router(client, store, { repoBehaviour() }, { UserSettings() }, clock), { repoBehaviour() }, { UserSettings() }, clock)
    }

    @Test fun deletedAccountsAreNotWrittenAgainFromTheOldChat() = kotlinx.coroutines.test.runTest {
        val day = 86_400_000L
        val now = 1_800_000_000_000L
        val store = InMemoryStore()
        repeat(4) { store.addMessage(Message(role = Role.USER, text = "message $it", createdAt = now - 2 * day + it)) }
        var calls = 0
        DataWiper.wipe(store, DataWiper.MEMORY)
        assertEquals(0, engine(store, now) { calls++ }.memory.summarise())
        assertEquals(0, calls)
    }

    @Test fun deletingTheirMemoryStopsThemAskingAboutOldPlansButKeepsAPromisedReminder() {
        val store = InMemoryStore()
        fun plan(id: String, story: String = "") = store.putRecord(Loops.KIND, id,
            lenientJson.encodeToString(OpenLoop.serializer(), OpenLoop(id, "user", "interview", storyId = story)))
        plan("loop1"); plan("loop2"); plan("loop3", story = "s1")
        store.putRecord(Reminder.KIND, "rem1", """{"id":"rem1","planId":"loop2","at":5}""")
        store.putRecord(Reminder.KIND, "rem2", """{"id":"rem2","planId":"loop1","at":5,"state":"sent"}""")
        fun opening(id: String, status: String) = store.putRecord(Outreach.K_OPENING, id, lenientJson.encodeToString(Opening.serializer(),
            Opening(id, "2026-12-12", 1, 2, "text", "interview", "", listOf("how did it go"), 1.0, 1, status)))
        opening("o1", "pending"); opening("o2", "sent")
        DataWiper.wipe(store, DataWiper.MEMORY)
        assertEquals(listOf("loop2", "loop3"), store.records(Loops.KIND).map { it.first })
        assertEquals(listOf("rem1"), store.records(Reminder.KIND).map { it.first })
        assertEquals(listOf("o2"), store.records(Outreach.K_OPENING).map { it.first })
    }

    @Test fun aNewLifeNeverReusesAnIdOrInheritsHours() {
        val store = InMemoryStore()
        store.put(LifeRecords.KEY_LAST_BLOCK, "7"); store.put(ShapingEvents.KEY_NEXT, "4")
        WeekLinks.write(store, WeekLinks(listOf(WeekRoutineLink("act_1", "id:b7")), mapOf("act_1" to "regular")))
        DataWiper.wipe(store, DataWiper.LIFE)
        assertEquals("7", store.get(LifeRecords.KEY_LAST_BLOCK))
        assertEquals("4", store.get(ShapingEvents.KEY_NEXT))
        assertEquals(WeekLinks(modes = mapOf("act_1" to "regular")), WeekLinks.read(store))
    }

    // ---- backup and restore ----

    /** The backup is a copy of the whole database, so a table or record can only be missed by living somewhere else. */
    @Test fun everythingInTheDatabaseIsInABackup() {
        for (row in rows) {
            val outside = row.names.all { it.startsWith("file/") }
            if (!outside) assertTrue(row.backup.startsWith("yes"), "${row.names}")
        }
    }

    @Test fun aRestoredCopyNeverCarriesPermission() {
        val cleared = rows.filter { "cleared after a restore" in it.backup }.flatMap { it.names }
        assertTrue(cleared.size > 5)
        val store = seeded()
        store.put(LinkState.KEY_GRANT, """{"id":"g","person":"p","installation":1}""")
        store.put("companionlink.receipt.9", null); store.put("companionlink.receipt.g.t", "{}")
        Entry.onRestoredInstallation(store)
        LinkSender.onRestoredOrReset(store, LinkStaging(java.nio.file.Files.createTempDirectory("inventory-").toFile()))
        assertFalse(LinkState.grant(store)!!.active)
        assertEquals(LinkResultState(), LinkState.result(store))
        // The grant stays as an inactive record, and the last result starts again. The generation is bumped at start-up.
        val left = cleared.filter { has(store, it) } - setOf("kv/companionlink.grant", "kv/companionlink.result", "kv/readiness.store_generation")
        assertEquals(emptyList(), left)
    }

    // ---- exports ----

    private var ids = 0

    /** Every field filled in, whatever is added to the card later. */
    @OptIn(ExperimentalSerializationApi::class)
    private fun filled(d: SerialDescriptor, name: String): JsonElement = when (val kind = d.kind) {
        PrimitiveKind.STRING -> JsonPrimitive(if (name.endsWith("id", ignoreCase = true)) "id${ids++}" else "$name text")
        PrimitiveKind.BOOLEAN -> JsonPrimitive(true)
        PrimitiveKind.DOUBLE, PrimitiveKind.FLOAT -> JsonPrimitive(0.5)
        is PrimitiveKind -> JsonPrimitive(3)
        SerialKind.ENUM -> JsonPrimitive(d.getElementName(d.elementsCount - 1))
        StructureKind.LIST -> JsonArray(listOf(filled(d.getElementDescriptor(0), name)))
        StructureKind.MAP -> JsonObject(mapOf("${name}_key" to filled(d.getElementDescriptor(1), name)))
        StructureKind.CLASS -> JsonObject((0 until d.elementsCount).associate { d.getElementName(it) to filled(d.getElementDescriptor(it), d.getElementName(it)) })
        is PolymorphicKind -> error("$name: ${d.serialName}")
        else -> error("$name: $kind")
    }

    @Test fun aCardFileBringsBackEveryFieldOfTheCharacter() {
        val card = lenientJson.decodeFromString(CharacterCard.serializer(), filled(CharacterCard.serializer().descriptor, "card").toString())
        val back = CardExport.fromV2(CardExport.toV2(card))
        val expected = WeekLegacy.portable(card).copy(profileRemoved = emptyList())
        fun fields(c: CharacterCard) = lenientJson.encodeToJsonElement(CharacterCard.serializer(), c).jsonObject
        for ((field, value) in fields(expected)) assertEquals(value, fields(back)[field], field)
        assertEquals(expected, back)
        val previewed = CardImport.preview(CardExport.toV2(card))
        assertNull(previewed.error)
        assertEquals(expected, previewed.card)
    }

    @Test fun theChatFileHasWhatIsVisibleAndNothingElse() {
        val store = InMemoryStore()
        fun add(text: String, role: Role = Role.USER, kind: String = Message.KIND_TEXT, deliver: Long = 10) =
            store.addMessage(Message(role = role, text = text, createdAt = 10, deliverAt = deliver, kind = kind))
        add("hello"); add("the lake", kind = Message.KIND_IMAGE); add("", Role.COMPANION, Message.KIND_PICTURE)
        add("later", Role.COMPANION, deliver = 5_000); add("a notice", Role.SYSTEM, Message.KIND_NOTICE)
        store.deleteMessage(add("taken back"), 11)
        store.addMemory(Memory(text = "secret memory", createdAt = 1)); store.put("settings", "secret setting")
        val lines = ChatExport.text(store, FixedClock(100), CharacterCard(name = "Mina", userName = "Alex")).lines()
        assertEquals(listOf("Alex: hello", "Alex: [photo] the lake", "Mina: [picture]"), lines.map { it.substringAfter("  ") })
    }

    // ---- Companion 2 ----

    @Test fun onlyTheListedRecordsReachCompanion2() {
        val store = InMemoryStore()
        val card = CharacterCard(name = "Mina", personality = "sent personality", homes = listOf(Home("home_1", label = "kept home")),
            profileEntries = listOf(ProfileEntry("pe1", text = "kept entry")), bondPeriods = listOf(BondPeriod("b1", "kept bond")),
            userNicknames = listOf(UserNickname("b2", "kept nickname")))
        store.put(CompanionEngine.KEY_CHARACTER, lenientJson.encodeToString(CharacterCard.serializer(), card))
        store.addMessage(Message(role = Role.USER, text = "sent message", createdAt = 10))
        store.deleteMessage(store.addMessage(Message(role = Role.USER, text = "kept deleted", createdAt = 10)), 11)
        store.addMemory(Memory(text = "sent memory", createdAt = 10))
        store.addSummary(Summary(period = "day", start = 0, end = 9, text = "kept summary", createdAt = 5))
        store.addTombstone(Tombstone(text = "kept tombstone", about = "", deletedAt = 5))
        UsNotes.add(store, "sent note", 10)
        val life = LifeRecords(store)
        life.saveCast(CastMember("p1", "sent person"))
        store.putRecord(ShapingEvents.KIND, "se1", """{"id":"se1","title":"t","effectNow":"sent past"}""")
        // Everything else, holding words that would show up.
        for (kind in names("rec") - setOf(LifeRecords.K_CAST, UsNotes.KIND, ShapingEvents.KIND, LifeRecords.K_ROUTINE, LifeRecords.K_JOIN, LifeRecords.K_APART))
            store.putRecord(kind, "x", """{"id":"x","date":"2026-12-12","text":"kept $kind","what":"kept $kind","name":"kept $kind","title":"kept $kind","owner":"user"}""")
        for (key in names("kv")) if (!key.startsWith("companionlink") && !key.startsWith("memory.") && key != "character")
            store.put(key.replace("*", "x"), "kept $key")
        assertTrue(LinkSender.setAllowed(store, LinkStaging(java.nio.file.Files.createTempDirectory("inventory-").toFile()), 1, true, 20))
        val built = assertIs<LinkSnapshot.BuildResult.Ok>(LinkSnapshot.build(store, { card }, emptyMap(), WeekContent.EMPTY, emptyList(),
            LinkState.person(store)!!, LinkState.activeGrant(store, 1)!!, "t".repeat(16), 1, 100)).built
        val sent = String(built.bytes, Charsets.UTF_8)
        for (word in listOf("personality", "message", "memory", "note", "person", "past")) assertTrue("sent $word" in sent, word)
        assertFalse("kept " in sent, sent.substringAfter("kept ", "").take(40))
    }
}
