package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** P3-26: forgetting has no leaks, and the offline emulation controls behave in the core. */
class ForgetLeakageAndEmulationTest {
    private fun engine(
        clock: FixedClock,
        settings: () -> UserSettings,
        store: Store = InMemoryStore(),
        behaviour: Behaviour = repoBehaviour(),
        client: OpenRouterClient = FakeClient { _, _ -> "{}" },
        card: CharacterCard = CharacterCard(name = "Mina", userName = "Alex", city = "Pune", stage = "middle"),
    ): CompanionEngine {
        val router = Router(client, store, { behaviour }, settings, clock)
        return CompanionEngine(store, router, { behaviour }, settings, clock, Random(7)).also { it.saveCharacter(card) }
    }

    private fun behaviourWithLife(life: LifeConfig): Behaviour {
        val b = repoBehaviour()
        return Behaviour(
            version = b.version,
            prompts = b.prompts,
            models = b.models,
            timing = b.timing,
            voice = b.voice,
            guardrails = b.guardrails,
            memory = b.memory,
            life = life,
            outreach = b.outreach,
            scout = b.scout,
            evolution = b.evolution,
            testing = b.testing,
            loops = b.loops,
            shaping = b.shaping,
            tags = b.tags,
            stance = b.stance,
            feelings = b.feelings,
            options = b.options,
            weekContent = b.weekContent,
            optionRules = b.optionRules,
            context = b.context,
        )
    }

    private fun String.hasForgottenTime(): Boolean =
        contains("8:10") || lowercase().contains("ten past eight")

    private fun ftsText(t: Triple<String, String, String>): String = "${t.first}\n${t.second}\n${t.third}"

    @Test
    fun forgetDepartureTimeZeroLeakageAcrossAllIndexes() = runTest {
        val day = LocalDate.of(2026, 12, 12)
        val zoneClock = FixedClock(0)
        fun at(d: LocalDate, h: Int, m: Int = 0): Long = zoneClock.at(d, LocalTime.of(h, m))
        val clock = FixedClock(at(day, 20))
        val store = InMemoryStore()
        val client = FakeClient { _, messages ->
            val system = messages.first().content
            when {
                system.contains("You keep the long-term memory") -> """{"items":[]}"""
                system.contains("private notes on their conversations") ->
                    "We practised interview questions and talked about the day."
                else -> "{}"
            }
        }
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = true, web = false)
        val e = engine(clock = clock, settings = { settings }, store = store, client = client)

        val commuteMsg = store.addMessage(Message(role = Role.USER,
            text = "My train leaves at 8:10 tomorrow. Can we practise my interview on the way?", createdAt = at(day.minusDays(1), 9)))
        val reply = store.addMessage(Message(role = Role.COMPANION, text = "sure, sounds good",
            createdAt = at(day.minusDays(1), 9, 1), deliverAt = at(day.minusDays(1), 9, 1)))
        val trainMsg = store.addMessage(Message(role = Role.USER, text = "I'm on the train now",
            createdAt = at(day.minusDays(1), 10)))
        val pianoMsg = store.addMessage(Message(role = Role.USER, text = "My piano lesson is at 8:10 on Saturday",
            createdAt = at(day.minusDays(1), 11)))

        val commuteId = store.addMemory(Memory(
            text = "They usually take the 8:10 train to work", about = "commute", importance = 6, pinned = true,
            createdAt = at(day.minusDays(1), 11), sourceIds = listOf(commuteMsg, trainMsg),
            eventAt = at(day.minusDays(1), 8, 10), tags = listOf("topic:commute"),
        ))
        val guessId = store.addMemory(Memory(
            text = "They leave home by eight", about = "morning", createdAt = at(day.minusDays(1), 11),
            source = Memory.SOURCE_CURATOR, derivedFrom = listOf(commuteId),
        ))
        val pianoId = store.addMemory(Memory(
            text = "Their piano lesson is at 8:10 on Saturdays", about = "piano", importance = 5,
            createdAt = at(day.minusDays(1), 11),
        ))
        val daySummaryId = store.addSummary(Summary(
            period = "day", start = at(day.minusDays(1), 0), end = at(day, 0), createdAt = 1,
            text = "They caught the ten past eight train and practised interview questions.",
            sourceMsgIds = listOf(commuteMsg, reply, trainMsg),
        ))
        val topicSummaryId = store.addSummary(Summary(
            period = "topic", start = at(day.minusDays(1), 0), end = at(day, 0), createdAt = 2,
            text = "The commute usually means the 8:10 train and practised answers.",
            scopeKey = "topic:commute", sourceMsgIds = listOf(commuteMsg), sourceMemIds = listOf(commuteId),
        ))

        val tagger = MessageTagger(store, clock)
        val card = e.character()
        for (id in listOf(commuteMsg, reply, trainMsg, pianoMsg)) {
            store.message(id)?.let { tagger.tagAndIndex(it, card, emptyList()) }
        }
        val consolidator = MemoryConsolidator(store, clock)
        for (id in listOf(commuteId, guessId, pianoId)) {
            store.memory(id)?.let { consolidator.indexMemory(it, Exclusions.guard(store)) }
        }
        val index = store.index()
        index.replaceItemTags(IndexItemType.MEMORY, commuteId, listOf(
            ItemTag(IndexItemType.MEMORY, commuteId, "topic:commute"),
            ItemTag(IndexItemType.MEMORY, commuteId, "departure:8:10"),
        ))
        index.replaceItemTemporal(IndexItemType.MEMORY, commuteId, listOf(
            ItemTemporal(IndexItemType.MEMORY, commuteId, "2026-12-11", "exact", "ten past eight"),
        ))
        index.upsertFts(IndexItemType.SUMMARY, daySummaryId, "day",
            store.summaries().first { it.id == daySummaryId }.text, "day")
        index.upsertFts(IndexItemType.SUMMARY, topicSummaryId, "topic:commute",
            store.summaries().first { it.id == topicSummaryId }.text, "topic:commute")

        val provenanceId = 77L
        index.saveProvenance(ExchangeProvenance(
            exchangeId = provenanceId, createdAt = clock.now(), contextMode = "balanced", tokenBudget = 4000,
            tokensUsed = 120, quotedMsgIds = listOf(commuteMsg), retrievedMsgIds = listOf(commuteMsg),
            memoryRefs = listOf(
                MemoryRefRecord(commuteId, 1, "SURE", 0.9),
                MemoryRefRecord(guessId, 1, "HEDGE", 0.7),
            ),
            summaryIds = listOf(daySummaryId, topicSummaryId),
        ))
        e.reminders.save(Reminder(
            id = "rem-train", about = "catch the train", text = "time for the train",
            at = clock.now() + 3_600_000L, usefulUntil = clock.now() + 7_200_000L,
            zone = clock.zone().id, timeWords = "at 8:10", createdAt = clock.now() - 60_000L,
            updatedAt = clock.now() - 60_000L,
        ))
        val pendingOpening = Opening(
            id = "op-commute", date = day.toString(), sendAt = clock.now() + 3_600_000L,
            staleAt = clock.now() + 7_200_000L, kind = "followup", topic = "the 8:10 train",
            why = "they usually catch the ten past eight train", bubbles = listOf("did you make it?"),
            score = 0.9, createdAt = clock.now() - 60_000L,
        )
        e.outreach.saveOpening(pendingOpening)

        assertTrue(store.memory(commuteId)!!.text.hasForgottenTime())
        assertTrue(index.tagsForItem(IndexItemType.MEMORY, commuteId).any { it.tag.hasForgottenTime() })
        assertTrue(index.temporalForItem(IndexItemType.MEMORY, commuteId).any { it.anchorText.hasForgottenTime() })
        assertTrue(e.outreach.pending().single().id == "op-commute")

        val forgetting = DetailForgetting(store, clock)
        val detail = forgetting.detailsOf(store.memory(commuteId)!!).single { it.kind == DetailKind.TIME }
        assertEquals("8:10", detail.shown)
        assertNotNull(forgetting.forget(commuteId, detail))

        assertEquals("They usually take the train to work", store.memory(commuteId)!!.text)
        assertTrue(store.memory(commuteId)!!.pinned)
        assertNull(store.memory(guessId))
        assertEquals("Their piano lesson is at 8:10 on Saturdays", store.memory(pianoId)!!.text)
        val guard = Exclusions.guard(store)
        assertTrue(guard.states("the 8:10 train"))
        assertFalse(guard.states("My piano lesson is at 8:10"))

        assertEquals(2, e.memory.rewriteFlagged())
        assertTrue(store.summaries().none { it.text.hasForgottenTime() })
        assertTrue(store.summaries().all { !it.needsRewrite })
        assertEquals("topic:commute", store.summaries().first { it.id == topicSummaryId }.scopeKey)
        assertEquals(listOf(commuteId), store.summaries().first { it.id == topicSummaryId }.sourceMemIds)

        val reminder = assertNotNull(e.reminders.get("rem-train"))
        assertEquals(Reminder.CANCELLED, reminder.state)
        assertEquals(ReminderWhy.FORGOTTEN.name, reminder.why)
        assertEquals("", reminder.timeWords)
        assertTrue(e.reminders.active().none { it.id == "rem-train" })
        assertFalse(store.record(Reminder.KIND, "rem-train")!!.hasForgottenTime())
        assertTrue(e.outreach.pending().isEmpty())
        val droppedOpening = e.outreach.openings().single()
        assertEquals("dropped", droppedOpening.status)
        assertEquals(DetailForgetting.FORGOTTEN_NOTE, droppedOpening.note)
        assertEquals(DetailForgetting.FORGOTTEN_NOTE, e.outreach.gate(pendingOpening, clock.now()))
        assertTrue(e.outreach.deliverDue(background = true).sent.isEmpty())

        assertNotNull(e.memory.captureDueAt())
        e.memory.capture(force = true)
        val captureCall = assertNotNull(client.calls.lastOrNull {
            it.second.firstOrNull()?.content?.contains("You keep the long-term memory") == true
        })
        val capturePrompt = captureCall.second.joinToString("\n") { it.content }
        assertTrue(capturePrompt.lowercase().contains("piano lesson"))
        val nonPianoCapture = capturePrompt.lines().filterNot { it.lowercase().contains("piano") }
        assertTrue(nonPianoCapture.none { it.hasForgottenTime() },
            nonPianoCapture.filter { it.hasForgottenTime() }.joinToString("\n"))

        val updatedProvenance = assertNotNull(store.index().provenance(provenanceId))
        assertTrue(updatedProvenance.summaryIds.isEmpty())
        assertEquals(-1L, updatedProvenance.memoryRefs.first { it.recollection == "REDACTED" }.id)
        val provenanceLines = DecisionText.provenanceLines(updatedProvenance, store, guard)
        assertTrue("A remembered detail was hidden (forgotten on purpose)." in provenanceLines, provenanceLines.toString())
        assertTrue(provenanceLines.none { it.hasForgottenTime() }, provenanceLines.toString())

        assertEquals(listOf("topic:commute"),
            store.index().tagsForItem(IndexItemType.MEMORY, commuteId).map { it.tag })
        val commuteTemporal = store.index().temporalForItem(IndexItemType.MEMORY, commuteId)
        assertEquals(listOf("2026-12-11"), commuteTemporal.map { it.resolvedDate })
        assertTrue(commuteTemporal.none { it.anchorText.hasForgottenTime() || it.resolvedDate.hasForgottenTime() })

        val (disambiguationMessages, _) = ContextDisambiguator(e.router).buildMessages(
            listOf("commute", "piano"),
            listOf(
                DisambiguationCandidate("memory:$commuteId", "memory", 1.0, "yesterday",
                    store.index().tagsForItem(IndexItemType.MEMORY, commuteId).map { it.tag }, "solo", emptyList(), false),
                DisambiguationCandidate("memory:$pianoId", "memory", 0.9, "yesterday",
                    listOf("piano"), "solo", emptyList(), false),
            ),
        )
        val disambiguationText = disambiguationMessages.joinToString("\n") { it.content }
        assertFalse(disambiguationText.hasForgottenTime(), disambiguationText)
        assertTrue("topic:commute" in disambiguationText)

        val snapshot = (store.index() as InMemoryIndex).snapshot()
        fun isPiano(type: String, id: Long) =
            (type == IndexItemType.MEMORY && id == pianoId) || (type == IndexItemType.MSG && id == pianoMsg)
        for ((key, value) in snapshot.ftsDocs) {
            if (isPiano(key.first, key.second)) continue
            assertFalse(ftsText(value).hasForgottenTime(), "FTS leaked for $key: ${ftsText(value)}")
        }
        for ((key, items) in snapshot.tags) {
            if (isPiano(key.first, key.second)) continue
            val text = items.joinToString("\n") { "${it.tag} ${it.source} ${it.weight}" }
            assertFalse(text.hasForgottenTime(), "tags leaked for $key")
        }
        for ((key, items) in snapshot.entities) {
            if (isPiano(key.first, key.second)) continue
            val text = items.joinToString("\n") { "${it.entityKind} ${it.entityId} ${it.ambiguous}" }
            assertFalse(text.hasForgottenTime(), "entities leaked for $key")
        }
        for ((key, items) in snapshot.temporal) {
            if (isPiano(key.first, key.second)) continue
            val text = items.joinToString("\n") { "${it.resolvedDate} ${it.precision} ${it.anchorText}" }
            assertFalse(text.hasForgottenTime(), "temporal leaked for $key")
        }
        for (p in snapshot.provenances.values) {
            assertFalse("${p.contextMode}\n${p.clarifyReason}".hasForgottenTime(), "provenance leaked")
        }
        for (ep in snapshot.episodes.values) {
            assertFalse("${ep.label}\n${ep.summaryText}\n${ep.eventKey}".hasForgottenTime(), "episode leaked")
        }
        for (summaryId in listOf(daySummaryId, topicSummaryId)) {
            val summaryDoc = assertNotNull(snapshot.ftsDocs[IndexItemType.SUMMARY to summaryId])
            assertFalse(ftsText(summaryDoc).hasForgottenTime(), "summary index leaked for $summaryId")
        }
        val commuteDoc = assertNotNull(snapshot.ftsDocs[IndexItemType.MEMORY to commuteId])
        assertFalse(ftsText(commuteDoc).hasForgottenTime())
        val pianoMemoryDoc = assertNotNull(snapshot.ftsDocs[IndexItemType.MEMORY to pianoId])
        assertTrue("8:10" in ftsText(pianoMemoryDoc))
        val pianoMessageDoc = assertNotNull(snapshot.ftsDocs[IndexItemType.MSG to pianoMsg])
        assertTrue("8:10" in ftsText(pianoMessageDoc))
    }

    @Test
    fun outreachFrictionModeRespectsAllThreeModes() = runTest {
        val day = LocalDate.of(2027, 1, 20)
        val zoneClock = FixedClock(0)
        fun at(h: Int, m: Int = 0): Long = zoneClock.at(day, LocalTime.of(h, m))
        val clock = FixedClock(at(13))
        var settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = true, web = false)
        val e = engine(clock = clock, settings = { settings })
        val now = clock.now()
        fun opening(id: String, kind: String) = Opening(
            id = id,
            date = e.life.dateOf(now).toString(),
            sendAt = now,
            staleAt = now + 3_600_000L,
            kind = kind,
            topic = "a small thing",
            why = "because I thought of you",
            bubbles = listOf("hey you"),
            score = 0.7,
            createdAt = now - 60_000L,
        )
        assertEquals("pause_affectionate", FrictionTuning().outreachFrictionMode)
        e.life.applyFriction(1, "they laughed at my plans", "none", emptyList(), now)

        assertEquals("things are still sore between you", e.outreach.gate(opening("a1", "affection"), now))
        assertEquals("things are still sore between you", e.outreach.gate(opening("p1", Message.KIND_PICTURE), now))
        assertNull(e.outreach.gate(opening("n1", "its_news"), now))

        e.saveFeelingsOverrides(FeelingsOverrides(friction = FrictionTuning(outreachFrictionMode = "pause_all")))
        assertEquals("things are still sore between you", e.outreach.gate(opening("a2", "affection"), now))
        assertEquals("things are still sore between you", e.outreach.gate(opening("n2", "its_news"), now))

        e.saveFeelingsOverrides(FeelingsOverrides(friction = FrictionTuning(outreachFrictionMode = "allow_gentle")))
        assertNull(e.outreach.gate(opening("a3", "affection"), now))
        assertNull(e.outreach.gate(opening("p3", Message.KIND_PICTURE), now))
        assertNull(e.outreach.gate(opening("n3", "its_news"), now))

        val imageConfig = repoBehaviour().models.images
        assertTrue(PictureSettings.spontaneousEnabled(UserSettings(imagesEnabled = true), imageConfig))
        assertFalse(PictureSettings.spontaneousEnabled(
            UserSettings(imagesEnabled = true, spontaneousImagesEnabled = false), imageConfig))

        val pictureClockNow = at(13, 1)
        val pictureClock = FixedClock(pictureClockNow)
        val pictureSettings = UserSettings(
            slipOneIn = 0.0, pacing = false, outreach = true, web = false,
            imagesEnabled = true, spontaneousImagesEnabled = false,
        )
        val pictureEngine = engine(clock = pictureClock, settings = { pictureSettings })
        pictureEngine.outreach.saveOpening(Opening(
            id = "pic-off", date = pictureEngine.life.dateOf(pictureClockNow).toString(),
            sendAt = pictureClockNow, staleAt = pictureClockNow + 3_600_000L,
            kind = Message.KIND_PICTURE, topic = "a quiet morning", why = "the light looked nice",
            bubbles = listOf("look at this"), score = 0.8, createdAt = pictureClockNow - 60_000L,
        ))
        val report = pictureEngine.outreach.deliverDue(background = true)
        assertTrue(report.sent.isEmpty())
        assertEquals("spontaneous pictures are off", report.dropped.single().note)
        assertEquals("dropped", pictureEngine.outreach.openings().single().status)
    }

    @Test
    fun scoutStrictBlocklistDefaultAllowsHobbyNounButBlocksNamesAndExclusions() = runTest {
        val day = LocalDate.of(2027, 1, 18)
        val zoneClock = FixedClock(0)
        fun at(h: Int, m: Int = 0): Long = zoneClock.at(day, LocalTime.of(h, m))
        val clock = FixedClock(at(10))
        var settings = UserSettings(
            slipOneIn = 0.0, pacing = false, web = true,
            neverSearch = "oakwood", strictScoutBlocklist = false,
        )
        val store = InMemoryStore()
        val queryReply = """{"queries":["woodworking techniques","zareen exhibition","Vikram woodworking plans","alex weekend plans","oakwood glue","launch code at 8:10"]}"""
        val client = FakeClient { _, messages ->
            if (messages.first().content.contains("looks up on the web today")) queryReply else "{}"
        }
        val card = CharacterCard(
            name = "Mina", userName = "Alex", city = "Pune", stage = "middle",
            interestEntries = listOf(Interest("in1", "woodworking")),
        )
        val e = engine(clock = clock, settings = { settings }, store = store, client = client, card = card)

        store.addMemory(Memory(
            text = "Met zareen after work; enjoys woodworking with Vikram", about = "people",
            createdAt = clock.now(),
        ))
        val privateMemory = store.addMemory(Memory(
            text = "The launch code is at 8:10", about = "launch", createdAt = clock.now(),
        ))
        val forgetting = DetailForgetting(store, clock)
        val detail = forgetting.detailsOf(store.memory(privateMemory)!!).single { it.kind == DetailKind.TIME }
        assertNotNull(forgetting.forget(privateMemory, detail))
        store.deleteMemories(listOf(privateMemory))
        assertTrue(Exclusions.guard(store).states("launch code at 8:10"))

        val asked = mutableListOf<String>()
        e.web = {
            object : WebSearch {
                override val name = "fake-web"
                override val serviceId = "fake"
                override val pricePerRequest = 0.001
                override suspend fun search(query: String, count: Int): List<WebResult> {
                    asked += query
                    return emptyList()
                }
                override suspend fun fetch(url: String): WebPage? = null
            }
        }

        assertNull(e.scout.blockedBy("woodworking techniques"))
        assertEquals("zareen", e.scout.blockedBy("zareen exhibition"))
        assertEquals("vikram", e.scout.blockedBy("Vikram woodworking plans"))
        assertEquals("alex", e.scout.blockedBy("alex weekend plans"))
        assertEquals("oakwood", e.scout.blockedBy("oakwood glue"))
        assertNull(e.scout.blockedBy("launch code at 8:10"))

        val report = e.scout.run()
        assertEquals(listOf("woodworking techniques"), asked)
        val blocked = report.blocked.joinToString("\n")
        for (term in listOf("zareen", "vikram")) {
            assertTrue(term in blocked, "expected $term among blocked: $blocked")
        }
        assertFalse("8:10" in asked.joinToString(" "))

        settings = settings.copy(strictScoutBlocklist = true)
        assertEquals("woodworking", e.scout.blockedBy("woodworking techniques"))
    }

    @Test
    fun remindersIgnoreStaleRevisionReplay() {
        val day = LocalDate.of(2027, 1, 20)
        val zoneClock = FixedClock(0)
        fun at(h: Int, m: Int = 0): Long = zoneClock.at(day, LocalTime.of(h, m))
        val clock = FixedClock(at(20, 50))
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = true, web = false)
        val e = engine(clock = clock, settings = { settings })

        val planA = e.loops.add("user", "stretch", now = clock.now())
        val planB = e.loops.add("user", "water the plants", now = clock.now())
        e.reminders.save(Reminder(
            id = "rem-a", planId = planA.id, about = "stretch", text = "time to stretch",
            at = at(21), usefulUntil = at(22), zone = clock.zone().id, timeWords = "at 9",
            createdAt = at(20), updatedAt = at(20), revision = 1,
        ))
        e.reminders.save(Reminder(
            id = "rem-b", planId = planB.id, about = "water the plants", text = "time to water the plants",
            at = at(21, 5), usefulUntil = at(22, 5), zone = clock.zone().id, timeWords = "at 9:05",
            createdAt = at(20), updatedAt = at(20), revision = 1,
        ))

        assertNull(e.reminders.move("rem-a", at(21, 10), now = at(20, 50), words = "at 9:10"))
        val moved = assertNotNull(e.reminders.get("rem-a"))
        assertEquals(2, moved.revision)
        assertEquals(at(21, 10), moved.at)

        val now = at(21, 15)
        val delivered = e.reminderDesk.deliverForAlarm("rem-a", expectedRevision = 1, now = now)
        assertEquals(listOf("rem-b"), delivered.map { e.reminders.sentAs(it.id)?.id })
        assertEquals("time to water the plants", delivered.single().text)

        val stale = assertNotNull(e.reminders.get("rem-a"))
        assertEquals(moved, stale, "stale alarm leaves the moved reminder untouched")
        assertEquals(Reminder.SET, stale.state)
        assertNull(stale.messageId)
        val unrelated = assertNotNull(e.reminders.get("rem-b"))
        assertEquals(Reminder.SENT, unrelated.state)
        assertEquals(delivered.single().id, unrelated.messageId)
        assertEquals(now, unrelated.sentAt)
    }

    @Test
    fun lifeEngineAskedDaysLookbackAndEventCooldown() {
        val today = LocalDate.of(2027, 2, 15)
        val baseClock = FixedClock(0)
        fun at(clock: FixedClock, d: LocalDate, h: Int): Long = clock.at(d, LocalTime.of(h, 0))
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, illnessEnabled = false)

        val askedClock = FixedClock(at(baseClock, today, 12))
        val askedEngine = engine(
            clock = askedClock, settings = { settings },
            card = CharacterCard(name = "Mira", userName = "Sam", city = "Pune", stage = "middle"),
        )
        val day21 = today.minusDays(21)
        val day22 = today.minusDays(22)
        val marker = "the blue kite landed in the guava tree"
        askedEngine.life.records.savePlan(DayPlan(
            date = day21.toString(),
            blocks = listOf(PlanBlock(
                start = askedClock.at(day21, LocalTime.of(17, 0)),
                end = askedClock.at(day21, LocalTime.of(18, 0)),
                what = "garden rescue", note = marker,
            )),
            source = "nightly",
        ))
        assertEquals(90, UserSettings().askedDaysLookback)
        val context21 = askedEngine.life.context(askedClock.now(), "What happened on $day21?")
        assertTrue(marker in context21, context21)
        assertTrue("Earlier days that may be meant" in context21, context21)
        val context22 = askedEngine.life.context(askedClock.now(), "What happened on $day22?")
        assertFalse(marker in context22, context22)
        assertFalse("Earlier days that may be meant" in context22, context22)

        val textureItems = (1..30).map { EventItem("texture detail %02d".format(it)) }
        val weekendItems = (1..30).map { EventItem("weekend errand %02d".format(it)) }
        val baseLife = repoBehaviour().life
        val customLife = baseLife.copy(
            events = listOf(
                EventTable(category = "texture", perDay = 100.0, max = 1, items = textureItems),
                EventTable(category = "weekend", perDay = 100.0, max = 1, weekendOnly = true, items = weekendItems),
            ),
            illness = baseLife.illness.copy(perYear = 0.0),
            eventCooldownDays = 7,
        )
        val customBehaviour = behaviourWithLife(customLife)
        val cooldownClock = FixedClock(at(baseClock, today, 12))
        val cooldownEngine = engine(
            clock = cooldownClock, settings = { settings }, behaviour = customBehaviour,
            card = CharacterCard(name = "Mira", userName = "Sam", city = "Pune", stage = "middle"),
        )
        val start = LocalDate.of(2027, 2, 1)
        val seen = mutableListOf<Pair<LocalDate, String>>()
        for (i in 0 until 20) {
            val d = start.plusDays(i.toLong())
            cooldownEngine.life.ensureDay(d)
            val texture = cooldownEngine.life.records.events(d.toString()).orEmpty().filter { it.category == "texture" }
            assertEquals(1, texture.size, "expected one texture event on $d")
            seen += d to texture.single().text
        }
        for (i in seen.indices) {
            for (j in i + 1 until seen.size) {
                val gap = seen[j].first.toEpochDay() - seen[i].first.toEpochDay()
                if (gap in 1..7) {
                    assertNotEquals(seen[i].second, seen[j].second,
                        "texture repeated at ${seen[i].first} and ${seen[j].first}: ${seen[i].second}")
                }
            }
        }
        assertTrue(seen.map { it.second }.distinct().size > 2)

        val anchor = LocalDate.of(2027, 2, 5)
        val days = listOf(LocalDate.of(2027, 2, 6), LocalDate.of(2027, 2, 7), LocalDate.of(2027, 2, 8))
        val orders = listOf(
            listOf(days[0], days[1], days[2]),
            listOf(days[0], days[2], days[1]),
            listOf(days[1], days[0], days[2]),
            listOf(days[1], days[2], days[0]),
            listOf(days[2], days[0], days[1]),
            listOf(days[2], days[1], days[0]),
        )
        val snapshots = orders.map { order ->
            val permClock = FixedClock(at(baseClock, LocalDate.of(2027, 2, 9), 12))
            val permEngine = engine(
                clock = permClock, settings = { settings }, behaviour = customBehaviour,
                card = CharacterCard(name = "Mira", userName = "Sam", city = "Pune", stage = "middle"),
            )
            permEngine.life.ensureDay(anchor)
            order.forEach { permEngine.life.ensureDay(it) }
            days.associateWith { d ->
                val plan = assertNotNull(permEngine.life.records.plan(d.toString()))
                val events = permEngine.life.records.events(d.toString()).orEmpty()
                plan.copy(blocks = plan.blocks.map { it.copy(eventId = "") }) to events.map { it.copy(id = "") }
            }
        }
        val first = snapshots.first()
        orders.indices.forEach { i ->
            assertEquals(first, snapshots[i], "weekend order ${orders[i]} differs")
        }
    }

    @Test
    fun bondLedgerEnforcesDailyCapAndRevertsOnDelete() {
        val day = LocalDate.of(2027, 1, 20)
        val clock = FixedClock(0).also { it.time = it.at(day, LocalTime.of(12, 0)) }
        val store = InMemoryStore()
        val ledger = BondLedger(store, clock)
        val date = day.toString()
        store.putRecord(LifeRecords.K_STATE, "bond", lenientJson.encodeToString(
            Bond.serializer(),
            Bond(familiarity = 0.5, trust = 0.55, warmth = 0.53, playfulness = 0.5, fromStage = "middle"),
        ))

        assertEquals(0.03, ledger.record(date, "trust", 0.03, "talked", sourceMsgId = 1L, maxDailyCap = 0.05), 1e-9)
        assertEquals(0.02, ledger.record(date, "warmth", 0.02, "talked", sourceMsgId = 1L, maxDailyCap = 0.05), 1e-9)
        assertEquals(0.02, ledger.record(date, "trust", 0.04, "personal", sourceMsgId = 2L, maxDailyCap = 0.05), 1e-9)
        assertEquals(0.01, ledger.record(date, "warmth", 0.01, "talked", sourceMsgId = 2L, maxDailyCap = 0.05), 1e-9)
        assertEquals(0.0, ledger.record(date, "trust", 0.02, "extra", sourceMsgId = 3L, maxDailyCap = 0.05), 1e-9)
        assertEquals(0.05, ledger.dayTotals(date)["trust"] ?: 0.0, 1e-9)
        assertEquals(0.03, ledger.dayTotals(date)["warmth"] ?: 0.0, 1e-9)
        assertTrue(store.index().bondEventsForMessage(3L).isEmpty())

        val revertedAt = clock.now() + 5_000L
        val reverted = ledger.revertForMessage(1L, revertedAt, floorShare = 0.0)
        assertEquals(setOf("trust", "warmth"), reverted.keys)
        assertEquals(0.03, reverted["trust"] ?: 0.0, 1e-9)
        assertEquals(0.02, reverted["warmth"] ?: 0.0, 1e-9)
        assertEquals(0.02, ledger.dayTotals(date)["trust"] ?: 0.0, 1e-9)
        assertEquals(0.01, ledger.dayTotals(date)["warmth"] ?: 0.0, 1e-9)
        assertTrue(store.index().bondEventsForMessage(1L).all { it.revertedAt == revertedAt })
        assertTrue(store.index().bondEventsForMessage(2L).all { it.revertedAt == null })
        assertTrue(store.index().bondEventsForMessage(3L).isEmpty())

        val bond = lenientJson.decodeFromString(
            Bond.serializer(),
            assertNotNull(store.record(LifeRecords.K_STATE, "bond")),
        )
        assertEquals(0.5, bond.familiarity, 1e-9)
        assertEquals(0.52, bond.trust, 1e-9)
        assertEquals(0.51, bond.warmth, 1e-9)
        assertEquals(0.5, bond.playfulness, 1e-9)
        assertEquals("middle", bond.fromStage)
    }
}
