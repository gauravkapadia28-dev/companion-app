package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Fictional context/memory benchmark over 500 messages across two Pune trips, 1,000 tagged
 * memories and two active exclusions. All data and names are invented; no provider is called.
 */
class ContextMemoryBenchmarkTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val embedModel = "fictional-bench-embed-v1"
    private val embedDims = 16

    private data class BenchFixture(
        val store: InMemoryStore,
        val clock: FixedClock,
        val engine: CompanionEngine,
        val card: CharacterCard,
        val now: Long,
        val commuteMessageId: Long,
        val pianoMessageId: Long,
        val quoteTargetId: Long,
        val commuteMemoryId: Long,
        val pianoMemoryId: Long,
        val bookshopMemoryId: Long,
        val recall: Recall,
    )

    private fun label(n: Int): String {
        var x = n
        val out = StringBuilder()
        while (x > 0) {
            val rem = (x - 1) % 26
            out.append(('a'.code + rem).toChar())
            x = (x - 1) / 26
        }
        return out.reverse().toString()
    }

    private fun alignedVector(): FloatArray = FloatArray(embedDims) { if (it < embedDims / 2) 1f else 0f }

    private fun sparseVector(seed: Int): FloatArray =
        FloatArray(embedDims) { if (it == Math.floorMod(seed, embedDims)) 1f else 0f }

    private fun p95Ms(samples: List<Double>): Double {
        require(samples.isNotEmpty())
        val sorted = samples.sorted()
        val index = ceil(0.95 * sorted.size).toInt().coerceIn(1, sorted.size) - 1
        return sorted[index]
    }

    private fun fixture(): BenchFixture {
        val store = InMemoryStore()
        val day = LocalDate.of(2026, 12, 12)
        val ref = FixedClock(0, zone)
        val now = ref.at(day, LocalTime.of(20, 0))
        val clock = FixedClock(now, zone)
        val behaviour = repoBehaviour()
        val settings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = false, evolution = false)
        val router = Router(OpenRouterClient({ "fictional-bench-key" }), store, { behaviour }, { settings }, clock)
        val engine = CompanionEngine(store, router, { behaviour }, { settings }, clock, Random(11))
        val card = CharacterCard(name = "Mina", userName = "Alex", city = "Pune", work = "Illustrator")
        val tagger = MessageTagger(store, clock)

        // 500 fictional messages across two Pune trips, spread over the last 30 days.
        var commuteMessageId = 0L
        var pianoMessageId = 0L
        var quoteTargetId = 0L
        val stepMs = 30L * 86_400_000L / 500L
        val start = now - stepMs * 499L
        for (i in 1..500) {
            val ts = start + stepMs * (i - 1)
            val role = when (i) {
                15, 21, 401, 493 -> Role.USER
                16, 402 -> Role.COMPANION
                else -> if (i % 10 == 1) Role.USER else Role.COMPANION
            }
            val text = when (i) {
                15 -> "My train leaves at 8:10. Can we plan the first Pune trip on the way?"
                16 -> "Sounds good, we can talk about the first Pune trip on the 8:10 train."
                21 -> "Booked the first Pune trip for Saturday at the Deccan bookshop."
                401 -> "I'm going to Pune again with Leela this weekend."
                402 -> "Lovely, the second Pune trip moved to Sunday."
                493 -> "My piano lesson is at 8:10 on Saturday."
                else -> if (i <= 250) "First Pune trip note ${label(i)}." else "Second Pune trip note ${label(i)}."
            }
            val message = Message(
                role = role,
                text = text,
                createdAt = ts,
                deliverAt = ts,
                zoneId = zone.id,
                localDate = clock.zoned(ts).toLocalDate().toString(),
            )
            val id = store.addMessage(message)
            tagger.tagAndIndex(message.copy(id = id), card, emptyList())
            when (i) {
                15 -> commuteMessageId = id
                21 -> quoteTargetId = id
                493 -> pianoMessageId = id
            }
        }

        // 1,000 tagged memories, including the commute and piano fixtures at the same clock time.
        val guardBefore = Exclusions.guard(store)
        val consolidator = MemoryConsolidator(store, clock)
        var memoryCount = 0
        fun addMemory(memory: Memory): Long {
            val id = store.addMemory(memory)
            consolidator.indexMemory(memory.copy(id = id), guardBefore)
            memoryCount++
            return id
        }

        val commuteMemoryId = addMemory(
            Memory(
                text = "They usually take the 8:10 train to work",
                about = "commute",
                importance = 7,
                createdAt = now,
                lastUsedAt = now,
                pinned = true,
                sourceIds = listOf(commuteMessageId),
                tags = listOf("topic:commute", "topic:travel"),
                entityRefs = listOf(EntityRef("home", "pune")),
                embedding = alignedVector(),
                embedModel = embedModel,
            ),
        )
        val pianoMemoryId = addMemory(
            Memory(
                text = "Their piano lesson is at 8:10 on Saturdays",
                about = "piano",
                kind = Memory.KIND_PREFERENCE,
                importance = 7,
                createdAt = now,
                lastUsedAt = now,
                pinned = true,
                sourceIds = listOf(pianoMessageId),
                tags = listOf("topic:music", "topic:schedule"),
                entityRefs = listOf(EntityRef("activity", "piano")),
                embedding = alignedVector(),
                embedModel = embedModel,
            ),
        )
        val bookshopMemoryId = addMemory(
            Memory(
                text = "Their favourite bookshop in Baner hosts poetry evenings",
                about = "bookshop",
                importance = 4,
                createdAt = now,
                lastUsedAt = now,
                tags = listOf("topic:books", "topic:travel"),
            ),
        )
        addMemory(
            Memory(
                text = "First Pune trip was cancelled on Saturday",
                about = "first Pune trip",
                kind = Memory.KIND_EVENT,
                importance = 5,
                createdAt = now,
                lastUsedAt = now,
                tags = listOf("topic:travel"),
                entityRefs = listOf(EntityRef("home", "pune")),
            ),
        )
        addMemory(
            Memory(
                text = "Second Pune trip with Leela moved to Sunday",
                about = "second Pune trip",
                kind = Memory.KIND_EVENT,
                importance = 5,
                createdAt = now,
                lastUsedAt = now,
                tags = listOf("topic:travel"),
                entityRefs = listOf(EntityRef("home", "pune"), EntityRef("person", "leela")),
            ),
        )

        val topics = listOf("cooking", "cycling", "books", "music", "travel", "garden", "films", "puzzles")
        var n = 1
        while (memoryCount < 1000) {
            val topic = topics[(n - 1) % topics.size]
            val embedding = if (n % 25 == 0) alignedVector() else sparseVector(n)
            addMemory(
                Memory(
                    text = "$topic ${label(n)}",
                    about = "$topic-${label(n)}",
                    kind = if (n % 5 == 0) Memory.KIND_PREFERENCE else Memory.KIND_FACT,
                    importance = 3 + (n % 5),
                    createdAt = now,
                    lastUsedAt = now,
                    tags = listOf("topic:$topic", "topic:general"),
                    entityRefs = listOf(EntityRef("activity", "activity-${n % 12}")),
                    embedding = embedding,
                    embedModel = embedModel,
                ),
            )
            n++
        }

        // Two active exclusions: the commute time, and an unrelated bookshop place.
        val forgetter = DetailForgetting(store, clock)
        val commuteTime = forgetter.detailsOf(store.memory(commuteMemoryId)!!)
            .single { it.kind == DetailKind.TIME && it.value == "490" }
        checkNotNull(forgetter.forget(commuteMemoryId, commuteTime)) { "commute time exclusion was not saved" }
        val bookshopPlace = forgetter.detailsOf(store.memory(bookshopMemoryId)!!)
            .single { it.kind == DetailKind.PLACE && it.value.equals("Baner", ignoreCase = true) }
        checkNotNull(forgetter.forget(bookshopMemoryId, bookshopPlace)) { "bookshop place exclusion was not saved" }
        check(Exclusions.all(store).size == 2) { "fixture should have exactly two active exclusions" }

        store.index().saveIndexState(
            IndexState(indexName = "search_fts", schemaRev = 1, lastItemId = 1000, dirtyCount = 0),
        )

        return BenchFixture(
            store = store,
            clock = clock,
            engine = engine,
            card = card,
            now = now,
            commuteMessageId = commuteMessageId,
            pianoMessageId = pianoMessageId,
            quoteTargetId = quoteTargetId,
            commuteMemoryId = commuteMemoryId,
            pianoMemoryId = pianoMemoryId,
            bookshopMemoryId = bookshopMemoryId,
            recall = engine.memory.recall,
        )
    }

    @Test
    fun quoteHydrationP95Under30MsAt500Messages() {
        val f = fixture()
        val guard = Exclusions.guard(f.store)
        val hydrator = QuoteHydrator(f.store, f.clock) { f.engine.behaviour().context.quoteSurroundTurns }
        repeat(3) {
            val warm = hydrator.hydrate(f.quoteTargetId, f.card, guard, f.now)
            assertNotNull(warm.target)
            assertEquals(QuoteStatus.FULL, warm.status)
        }

        val samples = mutableListOf<Double>()
        repeat(20) {
            val started = System.nanoTime()
            val quote = hydrator.hydrate(f.quoteTargetId, f.card, guard, f.now)
            val elapsedMs = (System.nanoTime() - started) / 1_000_000.0
            assertNotNull(quote.target)
            samples += elapsedMs
        }
        val p95 = p95Ms(samples)
        assertTrue(p95 < 30.0, "Quote hydration P95 was $p95 ms (target < 30 ms); samples=$samples")
    }

    @Test
    fun hybridRecallP95Under100MsAt1000Memories() {
        val f = fixture()
        val query = "Pune trip piano lesson"
        val queryVector = FloatArray(embedDims) { 1f }
        val queryTags = setOf("topic:music")
        fun recall() = f.recall.recall(
            query = query,
            queryVector = queryVector,
            queryModel = embedModel,
            windowStartId = Long.MAX_VALUE,
            now = f.now,
            queryTags = queryTags,
        )

        repeat(3) {
            val warm = recall()
            assertTrue(warm.any { it.memory?.text?.contains("piano", ignoreCase = true) == true },
                "piano memory should be recalled in the warm-up: ${warm.map { it.line }}")
        }

        val samples = mutableListOf<Double>()
        repeat(20) {
            val started = System.nanoTime()
            val results = recall()
            val elapsedMs = (System.nanoTime() - started) / 1_000_000.0
            assertTrue(results.isNotEmpty(), "hybrid recall should return matches")
            samples += elapsedMs
        }
        val p95 = p95Ms(samples)
        assertTrue(p95 < 100.0, "Hybrid recall P95 was $p95 ms (target < 100 ms); samples=$samples")
    }

    @Test
    fun autoTagAndIndexInsertP95Under20Ms() {
        val f = fixture()
        val tagger = MessageTagger(f.store, f.clock)
        val texts = listOf(
            "Coffee in Pune tomorrow?",
            "Booked a film ticket for Sunday.",
            "My music playlist needs new songs.",
            "Planning a trip to the library.",
            "Fresh bread and tea in the morning.",
            "The garden needs water today.",
        )
        var seq = 0
        fun insert(): TurnTagResult {
            val text = texts[seq % texts.size] + " (${label(seq + 1)})"
            seq++
            val message = Message(
                role = Role.USER,
                text = text,
                createdAt = f.now,
                deliverAt = f.now,
                zoneId = zone.id,
                localDate = f.clock.zoned(f.now).toLocalDate().toString(),
            )
            val id = f.store.addMessage(message)
            return tagger.tagAndIndex(message.copy(id = id), f.card, emptyList())
        }

        repeat(3) {
            val warm = insert()
            assertTrue(warm.tags.isNotEmpty() || warm.temporal.isNotEmpty(), "warm-up insert should be tagged/indexed")
        }

        val samples = mutableListOf<Double>()
        repeat(50) {
            val started = System.nanoTime()
            val result = insert()
            val elapsedMs = (System.nanoTime() - started) / 1_000_000.0
            assertTrue(result.tags.isNotEmpty() || result.temporal.isNotEmpty(), "insert should be tagged/indexed")
            samples += elapsedMs
        }
        val p95 = p95Ms(samples)
        assertTrue(p95 < 20.0, "Auto tag/index insert P95 was $p95 ms (target < 20 ms); samples=$samples")
    }

    @Test
    fun zeroLeakageAfterForgetAcrossBenchDataset() = runTest {
        val f = fixture()
        assertEquals(2, Exclusions.all(f.store).size, "fixture should keep two active exclusions")
        val guard = Exclusions.guard(f.store)
        assertTrue(guard.states("My train leaves at 8:10."), "commute time must stay excluded")
        assertFalse(guard.states("My piano lesson is at 8:10 on Saturday."),
            "an unrelated piano lesson at the same time stays permitted")

        val incoming = Message(
            role = Role.USER,
            text = "What do you remember about my commute and piano lesson?",
            createdAt = f.now,
            deliverAt = f.now,
            zoneId = zone.id,
            localDate = f.clock.zoned(f.now).toLocalDate().toString(),
        )
        val incomingId = f.store.addMessage(incoming)
        f.engine.reactions.setReplyTo(incomingId, f.commuteMessageId)

        // 1. Assembled context: recent history and the hydrated commute quote stay clean.
        val assembler = ContextAssembler(f.engine) { f.engine.behaviour().context }
        val assembled = assembler.assembleForRead(f.card, listOf(incoming.copy(id = incomingId)), f.now)
        val commuteLine = Regex("""\b(?:train|commute)\b""", RegexOption.IGNORE_CASE)
        val historyText = assembled.recentHistory.joinToString("\n") { it.text }
        assertFalse(historyText.lines().any { "8:10" in it && commuteLine.containsMatchIn(it) },
            "commute 8:10 leaked into assembled context: $historyText")
        assertTrue(assembled.recentHistory.any { "8:10" in it.text && it.text.contains("piano", ignoreCase = true) },
            "piano lesson at 8:10 must survive assembled context: $historyText")

        val commuteQuote = assertNotNull(assembled.hydratedQuotes.singleOrNull(),
            "replying to the commute message should hydrate its quote")
        assertEquals(f.commuteMessageId, commuteQuote.targetId)
        val quoteBlock = commuteQuote.toPromptBlock(f.card.name, f.card.userName)
        assertFalse("8:10" in quoteBlock, "commute quote leaked the forgotten time: $quoteBlock")

        // 2. Hydrated quotes: commute hidden, piano still full.
        val hydrator = QuoteHydrator(f.store, f.clock) { f.engine.behaviour().context.quoteSurroundTurns }
        val pianoQuote = hydrator.hydrate(f.pianoMessageId, f.card, guard, f.now)
        assertEquals(QuoteStatus.FULL, pianoQuote.status)
        assertTrue("8:10" in pianoQuote.toPromptBlock(f.card.name, f.card.userName),
            "piano quote should keep its permitted time")

        // 3. Search/recall: only the piano lesson may mention 8:10.
        val queryVector = FloatArray(embedDims) { 1f }
        val results = f.recall.recall(
            query = "8:10 train commute piano lesson",
            queryVector = queryVector,
            queryModel = embedModel,
            windowStartId = Long.MAX_VALUE,
            now = f.now,
            queryTags = setOf("topic:music"),
        )
        val lines = results.map { it.line }
        assertTrue(lines.none { "8:10" in it && !it.contains("piano", ignoreCase = true) },
            "8:10 leaked outside the piano lesson in search: $lines")
        assertTrue(lines.any { "8:10" in it && it.contains("piano", ignoreCase = true) },
            "piano lesson at 8:10 must survive search: $lines")

        val keeperResults = f.engine.memory.recallFor(
            query = "8:10 train commute piano lesson",
            windowStartId = Long.MAX_VALUE,
            embed = false,
        )
        val keeperLines = keeperResults.map { it.line }
        assertTrue(keeperLines.none { "8:10" in it && !it.contains("piano", ignoreCase = true) },
            "8:10 leaked through MemoryKeeper recall: $keeperLines")
        assertTrue(keeperLines.any { "8:10" in it && it.contains("piano", ignoreCase = true) },
            "piano lesson at 8:10 must survive MemoryKeeper recall: $keeperLines")
    }
}
