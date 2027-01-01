package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Fictional, offline checks for dynamic quote, disambiguation, tagging, recall and budget context. */
class DynamicContextMemoryTest {
    private val refClock = FixedClock(0)
    private fun at(date: LocalDate, hour: Int, minute: Int = 0): Long =
        refClock.at(date, LocalTime.of(hour, minute))

    private val baseRead = """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":["Pune","trip"],"query":"Pune trip train","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""

    private fun buildEngine(
        client: OpenRouterClient,
        settings: UserSettings,
        clock: FixedClock,
        card: CharacterCard,
    ): CompanionEngine {
        val store = InMemoryStore()
        val behaviour = repoBehaviour()
        val router = Router(client, store, { behaviour }, { settings }, clock)
        return CompanionEngine(store, router, { behaviour }, { settings }, clock, Random(7)).also {
            it.saveCharacter(card)
        }
    }

    @Test
    fun fiveHundredMessageDistantQuoteHydratesFullTextAndFollowUp() = runTest {
        val longText =
            "My plan for the Monday Pune trip is to take the early train to Pune, pack the blue jacket and the notebook, " +
                "meet at the station by seven, and keep the whole evening free after we get back so we can talk properly " +
                "about everything that happened this week."
        assertTrue(longText.length > 180)

        val composeReply = """{"move":"reply","bubbles":["you said [[QUOTE:m12]] exactly"]}"""
        val client = FakeClient { _, messages ->
            if (messages.first().content.contains("You read the newest")) baseRead else composeReply
        }
        val clock = FixedClock(at(LocalDate.of(2027, 1, 2), 10))
        val settings = UserSettings(
            pacing = false,
            slipOneIn = 1.0,
            selectiveContext = false,
            outreach = false,
            web = false,
            evolution = false,
            dailyCapUsd = 5.0,
        )
        val card = CharacterCard(
            name = "Mira",
            userName = "Alex",
            city = "Mumbai",
            stage = "middle",
            voice = VoiceProfile(casing = "lowercase"),
            samples = "[banter] lol no way\nhaha ok fine",
        )
        val engine = buildEngine(client, settings, clock, card)
        val store = engine.store

        fun addMessage(role: Role, text: String, createdAt: Long): Message {
            val zoned = clock.zoned(createdAt)
            val stamped = Message(
                role = role,
                text = text,
                createdAt = createdAt,
                deliverAt = createdAt,
                localDate = zoned.toLocalDate().toString(),
                zoneId = zoned.zone.id,
            )
            val saved = stamped.copy(id = store.addMessage(stamped))
            engine.indexCommittedMessage(saved)
            return saved
        }

        val dec28 = LocalDate.of(2026, 12, 28)
        for (i in 1..500) {
            val role: Role
            val text: String
            val whenAt: Long
            when (i) {
                in 1..8 -> {
                    role = if (i % 2 == 0) Role.COMPANION else Role.USER
                    text = "earlier filler chat note"
                    whenAt = at(dec28, 21, 0) + (i - 1) * 60_000L
                }
                9 -> {
                    role = Role.USER
                    text = "I put the Monday train to Pune on the calendar"
                    whenAt = at(dec28, 23, 40)
                }
                10 -> {
                    role = Role.COMPANION
                    text = "Monday train to Pune sounds good to me"
                    whenAt = at(dec28, 23, 42)
                }
                11 -> {
                    role = Role.USER
                    text = "I will pack for the Pune trip before the train"
                    whenAt = at(dec28, 23, 44)
                }
                12 -> {
                    role = Role.USER
                    text = longText
                    whenAt = at(dec28, 23, 58)
                }
                13 -> {
                    role = Role.COMPANION
                    text = "the Monday Pune trip plan train station sounds really good"
                    whenAt = at(dec28, 23, 58) + 5_000L
                }
                14 -> {
                    role = Role.USER
                    text = "I will check the Monday Pune trip plan train station before the trip"
                    whenAt = at(dec28, 23, 58) + 10_000L
                }
                15 -> {
                    role = Role.COMPANION
                    text = "ok the Monday Pune trip plan train station is on my mind"
                    whenAt = at(dec28, 23, 58) + 15_000L
                }
                in 16..23 -> {
                    role = if (i % 2 == 0) Role.COMPANION else Role.USER
                    text = "ok"
                    whenAt = at(dec28, 23, 58) + (i - 12) * 5_000L
                }
                24 -> {
                    role = Role.USER
                    text = "Cancel the Monday Pune trip plan for the train to Pune and the evening station plan today"
                    whenAt = at(dec28, 23, 58) + (i - 12) * 5_000L
                }
                else -> {
                    role = if (i % 2 == 0) Role.COMPANION else Role.USER
                    text = "filler chat note"
                    whenAt = at(LocalDate.of(2026, 12, 29), 2) + (i - 25) * 60_000L
                }
            }
            addMessage(role, text, whenAt)
        }
        assertEquals(500, store.recentMessages(Int.MAX_VALUE).size)
        assertEquals(longText, store.message(12)?.text)

        val quote = engine.quoteHydrator.hydrate(12L, engine.character(), engine.router.exclusions(), clock.now())
        assertEquals(QuoteStatus.FULL, quote.status)
        assertEquals(12L, quote.target?.id)
        assertEquals(longText, quote.target?.text, "full distant message must not be truncated")
        assertEquals("2026-12-28", quote.target?.localDate)
        assertEquals("23:58", quote.target?.localTime)
        assertEquals("Asia/Kolkata", quote.target?.zoneId)
        assertFalse(quote.target?.dateApproximate ?: true)
        assertEquals(
            listOf(10L to Role.COMPANION, 11L to Role.USER, 13L to Role.COMPANION, 14L to Role.USER),
            quote.surrounding.map { it.id to it.role },
            "two turns on either side, including companion turns",
        )
        assertTrue(quote.hasCancellation)
        assertTrue(quote.followUps.any { it.id == 24L }, "the later cancellation is linked")
        val promptBlock = quote.toPromptBlock("Mira", "Alex")
        assertTrue(longText in promptBlock)
        assertTrue("2026-12-28 23:58 (Asia/Kolkata)" in promptBlock)
        assertTrue("A later linked message cancels what the quoted message was about." in promptBlock)
        assertTrue("Cancel the Monday Pune trip plan for the train to Pune and the evening station plan today" in promptBlock)

        // The exact verbatim token survives lowercase polishing and slips.
        val behaviour = repoBehaviour()
        val polisher = VoicePolisher { behaviour.voice }
        val polished = polisher.polish(listOf("remember [[QUOTE:m12]] exactly"), engine.character(), tired = false)
        assertTrue(polished.any { "[[QUOTE:m12]]" in it })
        val slips = Slips({ behaviour.voice.slips }, Random(1))
        val slipped = slips.apply(polished, chance = 1.0, corrections = false)
        assertTrue(slipped.bubbles.any { "[[QUOTE:m12]]" in it }, "slips must not corrupt the quote token")

        val due = engine.receiveUserMessage("Did you go to Pune?", replyTo = 12L)
        assertEquals(clock.now(), due)
        val outcome = engine.runDueExchange()
        assertTrue(outcome is ExchangeOutcome.Replied)
        val replies = (outcome as ExchangeOutcome.Replied).messages
        assertTrue(replies.any { longText in it.text }, "polished reply carries the full verbatim quote")
        assertTrue(replies.none { "[[QUOTE:" in it.text }, "the token is replaced after polish and slips")

        val exchangeId = replies.first { longText in it.text }.exchangeId!!
        val provenance = assertNotNull(store.index().provenance(exchangeId))
        assertTrue(12L in provenance.quotedMsgIds)
        assertTrue(24L in provenance.retrievedMsgIds)
        assertTrue(store.index().provenancesReferencingMessage(12L).any { it.exchangeId == exchangeId })
        assertTrue(store.index().provenancesReferencingMessage(24L).any { it.exchangeId == exchangeId })
    }

    @Test
    fun multiTripPuneDisambiguationLeaksZeroNamesOrRawChat() = runTest {
        val client = FakeClient { _, messages ->
            if (messages.first().content.contains("earlier context items")) {
                """{"selected":["C1"],"ambiguous":false,"ask_clarify":false}"""
            } else "{}"
        }
        val now = at(LocalDate.of(2027, 1, 18), 12)
        val clock = FixedClock(now)
        val settings = UserSettings(
            pacing = false,
            slipOneIn = 0.0,
            selectiveContext = false,
            outreach = false,
            web = false,
            evolution = false,
            dailyCapUsd = 5.0,
        )
        val card = CharacterCard(name = "Mira", userName = "Alex", city = "Mumbai", stage = "middle", samples = "haha ok fine")
        val engine = buildEngine(client, settings, clock, card)
        engine.life.records.saveCast(CastMember("c-leela", "Leela", "friend"))
        val store = engine.store

        fun addMessage(role: Role, text: String, createdAt: Long): Message {
            val zoned = clock.zoned(createdAt)
            val stamped = Message(
                role = role,
                text = text,
                createdAt = createdAt,
                deliverAt = createdAt,
                localDate = zoned.toLocalDate().toString(),
                zoneId = zoned.zone.id,
            )
            val saved = stamped.copy(id = store.addMessage(stamped))
            engine.indexCommittedMessage(saved)
            return saved
        }

        val monday = LocalDate.of(2026, 12, 28)
        val friday = LocalDate.of(2027, 1, 15)
        val sunday = LocalDate.of(2027, 1, 17)
        for (i in 1..355) {
            val role = if (i in setOf(12, 24, 310, 315)) Role.USER
            else if (i % 2 == 0) Role.COMPANION else Role.USER
            val (text, whenAt) = when (i) {
                12 -> "might take the train to Pune tomorrow" to at(monday, 18)
                24 -> "cancel the train to Pune today" to at(monday, 19)
                310 -> "booked the Saturday train to Pune with Leela" to at(friday, 10)
                315 -> "we moved the train to Pune with Leela to Sunday today" to at(friday, 11)
                in 1..11 -> "ok" to at(monday, 8) + i * 60_000L
                in 13..23 -> "ok" to at(monday, 18, 5) + (i - 13) * 3 * 60_000L
                in 25..309 -> "ok" to at(LocalDate.of(2026, 12, 29), 0) + (i - 25) * 5 * 60_000L
                in 311..314 -> "ok" to at(friday, 10, 10) + (i - 311) * 10 * 60_000L
                in 316..355 -> "ok" to at(sunday, 14) + (i - 316) * 5 * 60_000L
                else -> "ok" to at(monday, 8) + i * 60_000L
            }
            addMessage(role, text, whenAt)
        }
        assertEquals(355, store.recentMessages(Int.MAX_VALUE).size)
        assertEquals(12L, store.message(12)?.id)
        assertEquals(310L, store.message(310)?.id)

        suspend fun assemble(incoming: Message, exchangeId: Long): AssembledComposeContext =
            engine.contextAssembler.assembleForCompose(
                card = engine.character(),
                read = ReadResult(query = "Did you go to Pune?", topics = listOf("trip")),
                incoming = listOf(incoming),
                exchangeId = exchangeId,
                now = now,
                hardPromptTokens = 1200,
                lifeText = "",
                samplesText = "",
                findsText = "",
                sharedText = "",
                crisis = false,
            )

        val ask12 = Message(id = -101L, role = Role.USER, text = "Did you go to Pune?", createdAt = now, deliverAt = now)
        engine.reactions.setReplyTo(ask12.id, 12L)
        val ctx12 = assemble(ask12, 5001L)
        val quote12 = assertNotNull(ctx12.hydratedQuotes[12L])
        assertTrue(quote12.hasCancellation)
        assertTrue(quote12.followUps.any { it.id == 24L })
        assertTrue(quote12.followUps.none { it.id == 310L || it.id == 315L })
        assertTrue(quote12.competingFollowUps.none { it.id == 310L || it.id == 315L })
        assertTrue("might take the train to Pune tomorrow" in ctx12.retrievedEpisodesText)
        assertTrue("cancel the train to Pune today" in ctx12.retrievedEpisodesText)
        assertFalse("Leela" in ctx12.retrievedEpisodesText)
        assertFalse("booked the Saturday train" in ctx12.retrievedEpisodesText)
        assertFalse("moved the train to Pune" in ctx12.retrievedEpisodesText)

        val ask310 = Message(id = -102L, role = Role.USER, text = "Did you go to Pune?", createdAt = now, deliverAt = now)
        engine.reactions.setReplyTo(ask310.id, 310L)
        val ctx310 = assemble(ask310, 5002L)
        val quote310 = assertNotNull(ctx310.hydratedQuotes[310L])
        assertTrue(quote310.hasMove)
        assertTrue(quote310.followUps.any { it.id == 315L })
        assertTrue(quote310.followUps.none { it.id == 12L || it.id == 24L })
        assertTrue(quote310.competingFollowUps.none { it.id == 12L || it.id == 24L })
        assertTrue("booked the Saturday train to Pune with Leela" in ctx310.retrievedEpisodesText)
        assertTrue("we moved the train to Pune with Leela to Sunday today" in ctx310.retrievedEpisodesText)
        assertFalse("might take the train to Pune tomorrow" in ctx310.retrievedEpisodesText)
        assertFalse("cancel the train to Pune today" in ctx310.retrievedEpisodesText)

        val unquoted = Message(id = -103L, role = Role.USER, text = "Did you go to Pune?", createdAt = now, deliverAt = now)
        val before = client.calls.size
        val ctxUnquoted = assemble(unquoted, 5003L)
        assertTrue(ctxUnquoted.provenance.disambiguated)
        val selectCall = assertNotNull(
            client.calls.drop(before).firstOrNull { it.second.first().content.contains("earlier context items") },
            "unquoted ambiguous trips must call the opaque selector",
        )
        val payload = selectCall.second.last().content
        assertTrue("- C1 | kind=episode" in payload)
        assertTrue("- C2 | kind=episode" in payload)
        assertFalse("- C3" in payload)
        assertTrue("same_place_A" in payload)
        assertFalse("leela" in payload.lowercase(), "no person name may leave the phone")
        assertFalse("pune" in payload.lowercase(), "no place name may leave the phone")
        assertFalse("c-leela" in payload.lowercase())
        for (raw in listOf(
            "might take the train",
            "cancel the train",
            "booked the Saturday",
            "moved the train",
        )) {
            assertFalse(raw.lowercase() in payload.lowercase(), "raw chat leaked: $raw")
        }
    }

    @Test
    fun sourdoughNeverSurfacesPinnedCommute() = runTest {
        val client = FakeClient { _, _ -> "{}" }
        val now = at(LocalDate.of(2027, 1, 1), 12)
        val clock = FixedClock(now)
        val card = CharacterCard(name = "Mira", userName = "Alex", city = "Mumbai")
        val engine = buildEngine(
            client,
            UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = false, evolution = false),
            clock,
            card,
        )
        engine.store.addMemory(
            Memory(
                text = "You usually take the 8:10 train",
                about = "commute",
                importance = 8,
                strength = 365.0,
                createdAt = now - 86_400_000L,
                lastUsedAt = now,
                pinned = true,
                neverForget = true,
                sourceIds = listOf(1L),
            ),
        )

        val recalled = engine.memory.recallFor(
            query = "sourdough starter hydration",
            windowStartId = Long.MAX_VALUE,
            embed = false,
        )
        assertTrue(recalled.none { "8:10" in it.line || "train" in it.line }, "an unrelated pin must not be injected")
    }

    @Test
    fun tagEntityTemporalRecallAcross1200Memories() = runTest {
        val client = FakeClient { _, _ -> "{}" }
        val now = at(LocalDate.of(2027, 1, 1), 12)
        val day = 86_400_000L
        val clock = FixedClock(now)
        val card = CharacterCard(name = "Mira", userName = "Alex", city = "Mumbai")
        val engine = buildEngine(
            client,
            UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = false, evolution = false),
            clock,
            card,
        )
        val store = engine.store

        val fillerCount = 1194
        repeat(fillerCount) { i ->
            val createdAt = now - (i.toLong() * 360L * day / fillerCount)
            store.addMemory(
                Memory(
                    text = "Fictional filler note ${i + 1} about a calm afternoon",
                    about = "filler ${i + 1}",
                    importance = 2,
                    strength = 30.0,
                    createdAt = createdAt,
                    lastUsedAt = createdAt,
                    source = Memory.SOURCE_YOU,
                ),
            )
        }

        val taggedId = store.addMemory(
            Memory(
                text = "They keep a glass jar on the counter",
                about = "counter",
                importance = 6,
                strength = 1000.0,
                createdAt = now,
                lastUsedAt = now,
                tags = listOf("sourdough"),
                source = Memory.SOURCE_YOU,
            ),
        )
        val decoyId = store.addMemory(
            Memory(
                text = "They keep a glass jar on the counter",
                about = "counter",
                importance = 6,
                strength = 1000.0,
                createdAt = now,
                lastUsedAt = now,
                source = Memory.SOURCE_YOU,
            ),
        )

        engine.life.records.saveCast(CastMember("c1", "Leela", "friend"))
        engine.life.records.saveCast(CastMember("c1", "Lee", "friend"))
        val cast = engine.life.records.cast()
        assertEquals(listOf("Leela"), cast.single().formerNames)
        val tagger = MessageTagger(store, clock)
        val queryMessage = Message(
            role = Role.USER,
            text = "What did Lee decide?",
            createdAt = now,
            deliverAt = now,
            localDate = "2027-01-01",
            zoneId = "Asia/Kolkata",
        )
        val extraction = tagger.extract(queryMessage, card, cast, Exclusions.guard(store))
        val queryEntities = extraction.entities
            .filter { it.entityKind == "person" }
            .map { it.entityKind to it.entityId }
            .toSet()
        assertTrue(("person" to "c1") in queryEntities, "renamed Lee resolves to the same person id")
        val entityId = store.addMemory(
            Memory(
                text = "Leela chose the riverside picnic",
                about = "picnic",
                importance = 7,
                strength = 1000.0,
                createdAt = now,
                lastUsedAt = now,
                source = Memory.SOURCE_YOU,
                entityRefs = listOf(EntityRef("person", "c1")),
            ),
        )

        val temporalDate = LocalDate.of(2026, 9, 12)
        val temporalId = store.addMemory(
            Memory(
                text = "They attended a pottery fair",
                about = "pottery fair",
                importance = 6,
                strength = 1000.0,
                createdAt = now,
                lastUsedAt = now,
                eventAt = clock.at(temporalDate, LocalTime.MIDNIGHT),
                source = Memory.SOURCE_YOU,
            ),
        )

        val oldId = store.addMemory(
            Memory(
                text = "They lived in the blue flat near the market",
                about = "home",
                importance = 6,
                strength = 1000.0,
                createdAt = now - 300 * day,
                lastUsedAt = now,
                source = Memory.SOURCE_YOU,
            ),
        )
        val currentId = store.addMemory(
            Memory(
                text = "They live in the new flat near the river",
                about = "home",
                importance = 6,
                strength = 1000.0,
                createdAt = now - 30 * day,
                lastUsedAt = now,
                source = Memory.SOURCE_YOU,
            ),
        )
        val oldStored = assertNotNull(store.memory(oldId))
        store.updateMemory(oldStored.copy(supersededBy = currentId, validUntil = now - 30 * day, updatedAt = now - 30 * day))
        assertEquals(1200, store.memories().size)

        val tagHits = engine.memory.recallFor(
            query = "sourdough starter hydration",
            windowStartId = Long.MAX_VALUE,
            embed = false,
            queryTags = setOf("Sourdough"),
        )
        assertTrue(tagHits.any { it.memory?.id == taggedId }, "tag filter finds the tagged memory")
        assertTrue(tagHits.none { it.memory?.id == decoyId }, "the untagged decoy is not admitted by the tag filter")

        val entityHits = engine.memory.recallFor(
            query = "What did Lee decide?",
            windowStartId = Long.MAX_VALUE,
            embed = false,
            queryEntities = queryEntities,
        )
        assertTrue(entityHits.any { it.memory?.id == entityId }, "renamed entity recall finds the old Leela wording")

        val temporalHits = engine.memory.recallFor(
            query = "what happened",
            windowStartId = Long.MAX_VALUE,
            embed = false,
            queryDates = setOf(temporalDate.toString()),
        )
        assertTrue(temporalHits.any { it.memory?.id == temporalId }, "temporal filter finds the dated memory")

        val currentOnly = engine.memory.recallFor(
            query = "flat",
            windowStartId = Long.MAX_VALUE,
            embed = false,
        )
        assertTrue(currentOnly.any { it.memory?.id == currentId })
        assertTrue(currentOnly.none { it.memory?.id == oldId }, "superseded history is excluded from ordinary recall")

        val withHistory = engine.memory.recallFor(
            query = "flat",
            windowStartId = Long.MAX_VALUE,
            embed = false,
            historicalQuery = true,
        )
        val oldLine = assertNotNull(withHistory.firstOrNull { it.memory?.id == oldId }).line
        val currentLine = assertNotNull(withHistory.firstOrNull { it.memory?.id == currentId }).line
        assertTrue("blue flat" in oldLine)
        assertTrue("[previously:" in oldLine)
        assertTrue("new flat" in currentLine)
        assertFalse("[previously:" in currentLine)
    }

    @Test
    fun episodeSegmenterSplitsOnGapAndTopicShiftWithoutMergingQuotes() {
        val store = InMemoryStore()
        val clock = FixedClock(at(LocalDate.of(2027, 1, 10), 9))
        val segmenter = EpisodeSegmenter(store, clock, { 90 }, { 0.12 })

        fun add(role: Role, text: String, createdAt: Long): Message {
            val zoned = clock.zoned(createdAt)
            val msg = Message(
                role = role,
                text = text,
                createdAt = createdAt,
                deliverAt = createdAt,
                localDate = zoned.toLocalDate().toString(),
                zoneId = zoned.zone.id,
            )
            return msg.copy(id = store.addMessage(msg))
        }

        val t0 = at(LocalDate.of(2027, 1, 10), 9)
        val m1 = add(Role.USER, "I fed the sourdough starter with flour and warm water jars", t0)
        val ep1 = segmenter.segmentMessage(m1)
        assertTrue(ep1.id > 0)
        assertEquals(ep1.id, store.message(m1.id)?.episodeId)

        val m2At = t0 + 5 * 60_000L
        val m2 = add(Role.USER, "The telescope launchpad orbital rocket countdown", m2At)
        val ep2 = segmenter.segmentMessage(m2)
        assertNotEquals(ep1.id, ep2.id, "a topic shift within the time window starts a new episode")

        val m3At = m2At + 91 * 60_000L
        val m3 = add(Role.USER, "The telescope launchpad orbital rocket countdown again", m3At)
        val ep3 = segmenter.segmentMessage(m3)
        assertNotEquals(ep2.id, ep3.id, "a long gap starts a new episode even on the same topic")

        val m4At = m3At + 5 * 60_000L
        val m4 = add(Role.USER, "The telescope launchpad orbital rocket countdown once more", m4At)
        val ep4 = segmenter.segmentMessage(m4, quotedEpisodeId = ep1.id)
        assertEquals(ep3.id, ep4.id, "quoting an earlier episode never merges it with the current chat")
        assertNotEquals(ep1.id, ep4.id)
        assertEquals(m1.id, store.index().episode(ep1.id)?.endMsgId)
        assertEquals(ep3.id, store.message(m4.id)?.episodeId)
        assertEquals(3, store.index().episodes(10).size)
    }

    @Test
    fun messageTaggerHandlesMidnightTimezoneAnchorsAndTwoLeelas() {
        val store = InMemoryStore()
        val clock = FixedClock(at(LocalDate.of(2026, 12, 28), 23, 58))
        val tagger = MessageTagger(store, clock)
        val card = CharacterCard(name = "Mira", userName = "Alex", city = "Mumbai")
        val guard = Exclusions.guard(store)

        val late = Message(
            role = Role.USER,
            text = "We arrive tomorrow",
            createdAt = at(LocalDate.of(2026, 12, 28), 23, 58),
            deliverAt = at(LocalDate.of(2026, 12, 28), 23, 58),
            localDate = "2026-12-28",
            zoneId = "Asia/Kolkata",
        )
        val lateDates = tagger.extract(late, card, emptyList(), guard).temporal.map { it.resolvedDate }
        assertTrue("2026-12-29" in lateDates)

        val early = Message(
            role = Role.USER,
            text = "We leave tomorrow",
            createdAt = at(LocalDate.of(2026, 12, 29), 0, 2),
            deliverAt = at(LocalDate.of(2026, 12, 29), 0, 2),
            localDate = "2026-12-29",
            zoneId = "Asia/Kolkata",
        )
        val earlyDates = tagger.extract(early, card, emptyList(), guard).temporal.map { it.resolvedDate }
        assertEquals(setOf("2026-12-30"), earlyDates.toSet(), "four minutes past midnight tomorrow moves to the 30th")

        val utcInstant = Message(
            role = Role.USER,
            text = "We fly tomorrow",
            createdAt = Instant.parse("2026-12-28T18:30:00Z").toEpochMilli(),
            deliverAt = Instant.parse("2026-12-28T18:30:00Z").toEpochMilli(),
            zoneId = "Asia/Kolkata",
        )
        val utcDates = tagger.extract(utcInstant, card, emptyList(), guard).temporal.map { it.resolvedDate }
        assertEquals(setOf("2026-12-30"), utcDates.toSet(), "the timezone boundary anchors the local day")

        val cast = listOf(
            CastMember("c-leela-cousin", "Leela", "cousin"),
            CastMember("c-leela-colleague", "Leela", "colleague"),
        )
        val twoLeelas = Message(
            role = Role.USER,
            text = "I saw Leela at the station",
            createdAt = at(LocalDate.of(2027, 1, 15), 10),
            deliverAt = at(LocalDate.of(2027, 1, 15), 10),
            localDate = "2027-01-15",
            zoneId = "Asia/Kolkata",
        )
        val leelaPersons = tagger.extract(twoLeelas, card, cast, guard).entities
            .filter { it.entityKind == "person" }
        assertEquals(
            setOf("c-leela-cousin", "c-leela-colleague"),
            leelaPersons.map { it.entityId }.toSet(),
        )
        assertTrue(leelaPersons.all { it.ambiguous }, "two Leelas mark both matches ambiguous")

        val moved = Message(
            role = Role.USER,
            text = "moved Saturday's trip to Sunday",
            createdAt = at(LocalDate.of(2027, 1, 15), 10),
            deliverAt = at(LocalDate.of(2027, 1, 15), 10),
            localDate = "2027-01-15",
            zoneId = "Asia/Kolkata",
        )
        val movedResult = tagger.extract(moved, card, emptyList(), guard)
        val movedDates = movedResult.temporal.map { it.resolvedDate }.toSet()
        assertTrue("2027-01-16" in movedDates, "Saturday is anchored")
        assertTrue("2027-01-17" in movedDates, "Sunday is anchored too")
        assertTrue(movedResult.tags.any { it.tag == "act:moved" })
        assertTrue("moved" in movedResult.speechActs)
    }

    @Test
    fun contextBudgetNeverClipsAtomicQuote() {
        val behaviours = repoBehaviour()
        val budgets = behaviours.context.forPreset("COMPACT")
        assertEquals(2800, budgets.totalBudget)
        assertEquals(700, budgets.recentBudget)
        assertEquals(350, budgets.memoryBudget)
        assertEquals(budgets, behaviours.context.forPreset("compact"))

        val baseNote = "Pune trip plan note. "
        fun quoteFor(textLength: Int): Pair<HydratedQuote, BudgetBlock> {
            val text = baseNote.repeat(textLength / baseNote.length + 1).take(textLength)
            val quote = HydratedQuote(
                targetId = 12L,
                status = QuoteStatus.FULL,
                target = HydratedMessage(
                    id = 12L,
                    role = Role.USER,
                    text = text,
                    localDate = "2026-12-28",
                    localTime = "23:58",
                    zoneId = "Asia/Kolkata",
                    dateApproximate = false,
                    status = QuoteStatus.FULL,
                ),
                followUps = listOf(
                    HydratedMessage(
                        id = 24L,
                        role = Role.USER,
                        text = "Cancel the train to Pune today",
                        localDate = "2026-12-28",
                        localTime = "21:00",
                        zoneId = "Asia/Kolkata",
                        dateApproximate = false,
                        status = QuoteStatus.FULL,
                    ),
                ),
                hasCancellation = true,
            )
            return quote to quote.toBudgetBlock()
        }

        var textLength = 1300
        var pair = quoteFor(textLength)
        while (pair.second.tokens < 390) {
            textLength += 4
            pair = quoteFor(textLength)
        }
        while (pair.second.tokens > 400) {
            textLength -= 4
            pair = quoteFor(textLength)
        }
        val quote = pair.first
        val quoteBlock = pair.second
        val quoteText = assertNotNull(quote.target).text
        assertTrue(quoteBlock.tokens in 390..budgets.quoteBudget)
        assertTrue(quoteBlock.atomic && quoteBlock.priority == 0)

        val blocks = mutableListOf<BudgetBlock>()
        blocks += quoteBlock

        val needed = budgets.totalBudget - quoteBlock.tokens - 10
        assertTrue(needed in 2300..2400)
        var left = needed
        fun take(cap: Int): Int = minOf(cap, left).also { left -= it }

        val recentTotal = take(budgets.recentBudget)
        val base = recentTotal / budgets.recentMinTurns
        val extra = recentTotal % budgets.recentMinTurns
        repeat(budgets.recentMinTurns) { i ->
            blocks += BudgetBlock(
                id = "recent:$i",
                slot = "recent",
                priority = 1,
                text = "recent turn $i",
                tokens = base + if (i < extra) 1 else 0,
            )
        }
        val profileTotal = take(budgets.profileBudget)
        blocks += BudgetBlock("profile:interaction_preferences", "profile", 1, "profile prefs", tokens = profileTotal)
        val loopTotal = take(budgets.loopBudget)
        blocks += BudgetBlock("loop:1", "loop", 2, "open loop", tokens = loopTotal)
        val retrievedTotal = take(budgets.retrievedBudget)
        blocks += BudgetBlock("episode:1", "retrieved", 2, "earlier conversation", tokens = retrievedTotal)
        val memoryTotal = take(budgets.memoryBudget)
        blocks += BudgetBlock("memory:0", "memory", 2, "relevant memory", tokens = memoryTotal)
        val lifeTotal = take(budgets.lifeBudget)
        blocks += BudgetBlock("life:today", "life", 2, "today's life", tokens = lifeTotal)
        val fillTotal = take(budgets.fillBudget)
        blocks += BudgetBlock("fill:background", "fill", 2, "background details", tokens = fillTotal)
        assertEquals(0, left)

        blocks += BudgetBlock("profile:samples", "fill", 3, "soft profile samples", tokens = 120)
        blocks += BudgetBlock("fill:shared", "fill", 4, "soft shared fill", tokens = 80)

        val packed = BudgetPacker.pack(blocks, hardUsedTokens = 0, budgets = budgets)
        val keptQuote = assertNotNull(
            packed.blocks.firstOrNull { it.id == "quote:12" },
            "the P0 quote block must always be kept",
        )
        assertTrue(keptQuote.atomic)
        assertEquals(quoteBlock.text, keptQuote.text, "the atomic quote is not clipped")
        assertTrue(quoteText in keptQuote.text)
        assertTrue("Cancel the train to Pune today" in keptQuote.text)
        assertTrue("A later linked message cancels what the quoted message was about." in keptQuote.text)
        assertTrue("profile:samples" in packed.droppedIds, "P3 is dropped first")
        assertTrue("fill:shared" in packed.droppedIds, "P4 is dropped too")
        assertFalse(packed.overflowHard)
        assertTrue(packed.tokensUsed <= budgets.totalBudget)
    }

    @Test
    fun contextJsonAndMemoryJsonLoadCleanly() {
        val behaviour = repoBehaviour()
        val context = behaviour.context
        val balanced = context.forPreset("balanced")
        assertEquals(5000, balanced.totalBudget)
        assertEquals(600, balanced.quoteBudget)
        assertEquals(350, balanced.loopBudget)
        assertEquals(1100, balanced.recentBudget)
        assertEquals(4, balanced.recentMinTurns)
        assertEquals(30, balanced.recentMaxTurns)
        assertEquals(900, balanced.retrievedBudget)
        assertEquals(650, balanced.memoryBudget)
        assertEquals(450, balanced.profileBudget)
        assertEquals(450, balanced.lifeBudget)
        assertEquals(350, balanced.fillBudget)
        assertEquals(1800, balanced.readBudget)
        assertEquals(setOf("compact", "balanced", "deep"), context.presets.keys)
        assertEquals(2800, context.forPreset("compact").totalBudget)
        assertEquals(9600, context.forPreset("deep").totalBudget)
        assertEquals(6, context.forPreset("deep").recentMinTurns)
        assertEquals(90, context.episodeGapMinutes)
        assertEquals(0.12, context.topicShiftThreshold)
        assertEquals(2, context.quoteSurroundTurns)
        assertEquals(1.6, context.decisionTriggerRatio)
        assertEquals(8, context.decisionMaxCandidates)
        assertEquals(3, context.maxFeelingPulsesInPrompt)

        val memory = behaviour.memory
        assertEquals(30, memory.captureQuietMinutes)
        assertEquals("03:30", memory.nightlyAt)
        assertEquals(10, memory.recallMax)
        assertEquals(120, memory.captureWindowMessages)
        assertTrue(memory.protectedPatterns.any { "allerg" in it }, "protected patterns come from memory.json")
        assertTrue(memory.episodeCaptureTags)
    }
}
