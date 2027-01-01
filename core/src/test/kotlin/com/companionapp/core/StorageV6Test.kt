package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StorageV6Test {

    @Test
    fun legacyUserSettingsDefaultsSafely() {
        val settings = lenientJson.decodeFromString(
            UserSettings.serializer(),
            """{"replyModel":"openai/test"}""",
        )

        assertEquals("openai/test", settings.replyModel)
        assertFalse(settings.linkPreviews)
        assertFalse(settings.strictScoutBlocklist)
        assertEquals("cm", settings.heightUnit)
        assertEquals("balanced", settings.contextPreset)
        assertTrue(settings.illnessEnabled)
        assertEquals(90, settings.askedDaysLookback)
    }

    @Test
    fun legacyCharacterCardAndMessageDefaults() {
        val card = lenientJson.decodeFromString(
            CharacterCard.serializer(),
            """{"name":"Mina"}""",
        )

        assertEquals("Mina", card.name)
        assertNull(card.heightCm)
        assertTrue(card.interactionPreferences.isEmpty())
        assertTrue(card.stanceWeights.isEmpty())
        assertNull(card.stanceRepeatPenalty)

        val picture = Message(
            role = Role.COMPANION,
            text = "a picture from my morning",
            createdAt = 1_000L,
            kind = Message.KIND_PICTURE,
        )
        assertTrue(picture.canDelete)
        assertFalse(picture.canEditOrDelete)
    }

    @Test
    fun memoryAndSummaryNewFieldsRoundTrip() {
        val store = InMemoryStore()
        val memory = Memory(
            id = 0,
            kind = Memory.KIND_FACT,
            about = "commute",
            text = "Takes the 8:10 train to Pune",
            importance = 4,
            strength = 8.5,
            mentions = 3,
            createdAt = 1_000L,
            updatedAt = 2_000L,
            lastUsedAt = 3_000L,
            eventAt = 4_000L,
            sourceIds = listOf(11L, 12L),
            source = Memory.SOURCE_CHAT,
            pinned = true,
            neverForget = false,
            protected = true,
            derivedFrom = listOf(5L),
            memoryType = MemoryType.PROCEDURAL,
            confidence = Confidence.CONFIRMED,
            validFrom = 5_000L,
            validUntil = 6_000L,
            supersededBy = 9L,
            tags = listOf("commute"),
            entityRefs = listOf(EntityRef("person", "c3")),
            episodeId = 44L,
            version = 2,
        )

        val memoryId = store.addMemory(memory)
        val read = assertNotNull(store.memory(memoryId))
        assertSameMemory(memory.copy(id = memoryId), read)

        val restored = HeldMemory.of(read, "").memory()
        assertSameMemory(read, restored)
        assertNull(restored.embedding)
        assertNull(restored.embedModel)

        val summary = Summary(
            period = "week",
            start = 10L,
            end = 20L,
            text = "A week of commute notes",
            createdAt = 30L,
            needsRewrite = true,
            scopeKey = "topic:commute",
            sourceMsgIds = listOf(1L, 2L),
            sourceMemIds = listOf(memoryId),
            contentHash = "hash-1",
        )
        val summaryId = store.addSummary(summary)
        val readSummary = store.summaries().single()
        assertEquals(summaryId, readSummary.id)
        assertEquals(summary.period, readSummary.period)
        assertEquals(summary.start, readSummary.start)
        assertEquals(summary.end, readSummary.end)
        assertEquals(summary.text, readSummary.text)
        assertEquals(summary.createdAt, readSummary.createdAt)
        assertEquals(summary.needsRewrite, readSummary.needsRewrite)
        assertEquals(summary.scopeKey, readSummary.scopeKey)
        assertEquals(summary.sourceMsgIds, readSummary.sourceMsgIds)
        assertEquals(summary.sourceMemIds, readSummary.sourceMemIds)
        assertEquals(summary.contentHash, readSummary.contentHash)
    }

    @Test
    fun inMemoryIndexTagEntityTemporalAndFtsQueries() {
        val index = InMemoryIndex()

        val episodeId = index.saveEpisode(
            ConversationEpisode(
                startMsgId = 1L,
                endMsgId = 4L,
                startAt = 1_000L,
                endAt = 2_000L,
                localDate = "2027-01-01",
                label = "first",
            ),
        )
        assertTrue(episodeId > 0L)
        val updatedId = index.saveEpisode(
            ConversationEpisode(
                id = episodeId,
                startMsgId = 1L,
                endMsgId = 5L,
                startAt = 1_000L,
                endAt = 2_500L,
                localDate = "2027-01-01",
                label = "updated",
            ),
        )
        assertEquals(episodeId, updatedId)
        assertEquals("updated", index.episode(episodeId)?.label)
        assertEquals(1, index.episodes(10).size)

        val type = IndexItemType.MEMORY

        index.replaceItemTags(
            type,
            101L,
            listOf(ItemTag(type, 101L, "Commute"), ItemTag(type, 101L, "Train")),
        )
        index.replaceItemTags(type, 102L, listOf(ItemTag(type, 102L, "Booking")))
        index.replaceItemTags(type, 103L, listOf(ItemTag(type, 103L, "Hobby")))

        index.replaceItemEntities(
            type,
            101L,
            listOf(ItemEntity(type, 101L, "person", "c3"), ItemEntity(type, 101L, "place", "pune")),
        )
        index.replaceItemEntities(type, 102L, listOf(ItemEntity(type, 102L, "place", "leela")))
        index.replaceItemEntities(type, 103L, listOf(ItemEntity(type, 103L, "activity", "piano")))

        index.replaceItemTemporal(type, 101L, listOf(ItemTemporal(type, 101L, "2027-01-02")))
        index.replaceItemTemporal(type, 102L, listOf(ItemTemporal(type, 102L, "2027-01-03")))
        index.replaceItemTemporal(type, 103L, listOf(ItemTemporal(type, 103L, "2027-01-04")))

        index.upsertFts(type, 101L, "Pune train", "Pune train to the city", "commute")
        index.upsertFts(type, 102L, "Leela booking", "Booked Leela for Friday", "booking")
        index.upsertFts(type, 103L, "piano lesson", "Piano lesson at five", "hobby")

        assertEquals(listOf(type to 101L), index.itemsByTags(listOf("COMMUTE")))
        assertTrue((type to 102L) in index.itemsByTags(listOf("booking"), type))
        assertTrue(index.itemsByTags(listOf("booking"), IndexItemType.SUMMARY).isEmpty())

        assertEquals(listOf(type to 101L), index.itemsByEntities(listOf("person" to "c3")))
        assertTrue((type to 102L) in index.itemsByEntities(listOf("place" to "leela"), type))

        assertEquals(listOf(type to 101L), index.itemsByDates(listOf("2027-01-02")))
        assertTrue((type to 103L) in index.itemsByDates(listOf("2027-01-04"), type))

        val hits = index.searchFts("Pune train")
        assertTrue(hits.isNotEmpty())
        assertEquals(101L, hits.first().itemId)
        assertTrue(hits.all { it.bm25Score > 0.0 })
        assertTrue(hits.zipWithNext().all { (a, b) -> a.bm25Score >= b.bm25Score })
        assertTrue(index.searchFts("booking").any { it.itemId == 102L })

        val readOnly = ReadOnlyStoreIndex(index)
        assertEquals(index.tagsForItem(type, 101L), readOnly.tagsForItem(type, 101L))
        assertEquals(index.entitiesForItem(type, 101L), readOnly.entitiesForItem(type, 101L))
        assertEquals(index.temporalForItem(type, 101L), readOnly.temporalForItem(type, 101L))
        assertEquals(index.itemsByTags(listOf("commute")), readOnly.itemsByTags(listOf("commute")))
        assertEquals(index.itemsByEntities(listOf("person" to "c3")), readOnly.itemsByEntities(listOf("person" to "c3")))
        assertEquals(index.itemsByDates(listOf("2027-01-02")), readOnly.itemsByDates(listOf("2027-01-02")))
        assertEquals(index.episode(episodeId), readOnly.episode(episodeId))
        assertEquals(index.latestEpisode(), readOnly.latestEpisode())
        assertEquals(index.episodes(10), readOnly.episodes(10))
        assertEquals(index.searchFts("Pune train"), readOnly.searchFts("Pune train"))

        assertEquals(
            0L,
            readOnly.saveEpisode(
                ConversationEpisode(
                    startMsgId = 9L,
                    endMsgId = 10L,
                    startAt = 9_000L,
                    endAt = 10_000L,
                    localDate = "2027-01-09",
                ),
            ),
        )
        assertEquals(1, index.episodes(10).size)

        readOnly.replaceItemTags(type, 101L, listOf(ItemTag(type, 101L, "changed")))
        assertTrue(index.tagsForItem(type, 101L).any { it.tag == "commute" })

        readOnly.replaceItemEntities(type, 101L, listOf(ItemEntity(type, 101L, "person", "other")))
        assertTrue(index.entitiesForItem(type, 101L).any { it.entityId == "c3" })

        readOnly.replaceItemTemporal(type, 101L, listOf(ItemTemporal(type, 101L, "2030-01-01")))
        assertTrue(index.temporalForItem(type, 101L).any { it.resolvedDate == "2027-01-02" })

        readOnly.upsertFts(type, 101L, "changed", "changed", "changed")
        assertTrue(index.searchFts("Pune train").any { it.itemId == 101L })
        readOnly.deleteFts(type, 102L)
        assertTrue(index.searchFts("booking").any { it.itemId == 102L })

        val provenance = ExchangeProvenance(
            exchangeId = 1L,
            createdAt = 1L,
            contextMode = "balanced",
            tokenBudget = 100,
            tokensUsed = 10,
        )
        index.saveProvenance(provenance)
        assertEquals(provenance, readOnly.provenance(1L))
        val droppedProvenance = provenance.copy(exchangeId = 2L)
        readOnly.saveProvenance(droppedProvenance)
        assertNull(index.provenance(2L))

        assertEquals(
            0L,
            readOnly.addBondEvent(
                BondEvent(
                    localDate = "2027-01-01",
                    dimension = "trust",
                    delta = 0.5,
                    reason = "test",
                    createdAt = 1L,
                ),
            ),
        )
        assertTrue(index.bondEventsOn("2027-01-01").isEmpty())
        val bondId = index.addBondEvent(
            BondEvent(
                localDate = "2027-01-01",
                dimension = "trust",
                delta = 0.5,
                reason = "test",
                createdAt = 1L,
            ),
        )
        assertTrue(bondId > 0L)
        assertEquals(1, readOnly.bondEventsOn("2027-01-01").size)
        readOnly.revertBondEvents(listOf(bondId), at = 99L)
        assertNull(index.bondEventsOn("2027-01-01").single().revertedAt)

        index.saveIndexState(IndexState(indexName = "test", schemaRev = 6))
        assertEquals(6, readOnly.indexState("test")?.schemaRev)
        readOnly.saveIndexState(IndexState(indexName = "test", schemaRev = 7))
        assertEquals(6, index.indexState("test")?.schemaRev)

        readOnly.purgeIndexFor(type, 101L)
        assertTrue(index.tagsForItem(type, 101L).isNotEmpty())
        assertTrue(index.searchFts("Pune train").any { it.itemId == 101L })

        index.purgeIndexFor(type, 101L)
        assertTrue(index.tagsForItem(type, 101L).isEmpty())
        assertTrue(index.entitiesForItem(type, 101L).isEmpty())
        assertTrue(index.temporalForItem(type, 101L).isEmpty())
        assertFalse(index.itemsByTags(listOf("commute")).contains(type to 101L))
        assertFalse(index.itemsByEntities(listOf("person" to "c3")).contains(type to 101L))
        assertFalse(index.itemsByDates(listOf("2027-01-02")).contains(type to 101L))
        assertFalse(index.searchFts("Pune train").any { it.itemId == 101L })
        assertTrue(index.searchFts("booking").any { it.itemId == 102L })
        assertTrue(index.searchFts("piano").any { it.itemId == 103L })
    }

    @Test
    fun inMemoryStoreTransactionRollsBackIndexWrites() {
        val store = InMemoryStore()
        val index = store.index()
        val type = IndexItemType.MEMORY

        val failure = runCatching {
            store.transaction {
                index.replaceItemTags(type, 1L, listOf(ItemTag(type, 1L, "commute")))
                index.replaceItemEntities(type, 1L, listOf(ItemEntity(type, 1L, "person", "c3")))
                index.replaceItemTemporal(type, 1L, listOf(ItemTemporal(type, 1L, "2027-01-02")))
                index.upsertFts(type, 1L, "Pune train", "Pune train commute", "commute")
                val bondId = index.addBondEvent(
                    BondEvent(
                        localDate = "2027-01-01",
                        dimension = "trust",
                        delta = 0.5,
                        reason = "test",
                        createdAt = 1L,
                    ),
                )
                assertTrue(bondId > 0L)
                error("boom")
            }
        }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertEquals("boom", failure?.message)
        assertTrue(index.tagsForItem(type, 1L).isEmpty())
        assertTrue(index.entitiesForItem(type, 1L).isEmpty())
        assertTrue(index.temporalForItem(type, 1L).isEmpty())
        assertTrue(index.searchFts("Pune train").isEmpty())
        assertTrue(index.itemsByTags(listOf("commute")).isEmpty())
        assertTrue(index.bondEventsOn("2027-01-01").isEmpty())
    }

    @Test
    fun sharedUrlsFindsLinksPast300Messages() {
        val store = InMemoryStore()
        store.addMessage(
            Message(
                role = Role.USER,
                text = "route is https://example.org/map",
                createdAt = 1L,
                deliverAt = 1L,
            ),
        )
        for (i in 1..350) {
            store.addMessage(
                Message(
                    role = if (i % 2 == 0) Role.USER else Role.COMPANION,
                    text = "dummy message $i",
                    createdAt = 1_000L + i,
                    deliverAt = 1_000L + i,
                ),
            )
        }

        assertTrue("https://example.org/map" in store.sharedUrls())
    }

    private fun assertSameMemory(expected: Memory, actual: Memory) {
        assertEquals(expected.id, actual.id)
        assertEquals(expected.kind, actual.kind)
        assertEquals(expected.about, actual.about)
        assertEquals(expected.text, actual.text)
        assertEquals(expected.importance, actual.importance)
        assertEquals(expected.strength, actual.strength, 0.0)
        assertEquals(expected.mentions, actual.mentions)
        assertEquals(expected.createdAt, actual.createdAt)
        assertEquals(expected.updatedAt, actual.updatedAt)
        assertEquals(expected.lastUsedAt, actual.lastUsedAt)
        assertEquals(expected.eventAt, actual.eventAt)
        assertEquals(expected.sourceIds, actual.sourceIds)
        assertEquals(expected.source, actual.source)
        assertEquals(expected.pinned, actual.pinned)
        assertEquals(expected.neverForget, actual.neverForget)
        assertEquals(expected.protected, actual.protected)
        assertEquals(expected.derivedFrom, actual.derivedFrom)
        assertEquals(expected.memoryType, actual.memoryType)
        assertEquals(expected.confidence, actual.confidence)
        assertEquals(expected.validFrom, actual.validFrom)
        assertEquals(expected.validUntil, actual.validUntil)
        assertEquals(expected.supersededBy, actual.supersededBy)
        assertEquals(expected.tags, actual.tags)
        assertEquals(expected.entityRefs, actual.entityRefs)
        assertEquals(expected.episodeId, actual.episodeId)
        assertEquals(expected.version, actual.version)
    }
}
