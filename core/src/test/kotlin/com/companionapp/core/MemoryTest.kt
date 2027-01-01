package com.companionapp.core

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MemoryTest {
    private val day0 = LocalDate.of(2026, 12, 12) // a Saturday
    private val ref = FixedClock(0)
    private fun at(d: LocalDate, h: Int, m: Int = 0) = ref.at(d, LocalTime.of(h, m))
    private val DAY = 86_400_000L

    private class Rig(val engine: CompanionEngine, val store: InMemoryStore, val clock: FixedClock, val client: FakeClient) {
        val keeper get() = engine.memory
    }

    private fun rig(settings: UserSettings = UserSettings(), replies: (String, List<ChatMessage>) -> String): Rig {
        val store = InMemoryStore()
        val clock = FixedClock(at(day0, 20))
        val b = repoBehaviour()
        val client = FakeClient(replies)
        val router = Router(client, store, { b }, { settings }, clock)
        val e = CompanionEngine(store, router, { b }, { settings }, clock, Random(3))
        e.saveCharacter(CharacterCard(name = "Asha", userName = "G", city = "Pune"))
        return Rig(e, store, clock, client)
    }

    private fun Rig.say(role: Role, text: String, t: Long, kind: String = Message.KIND_TEXT): Long =
        store.addMessage(Message(role = role, text = text, createdAt = t, deliverAt = t, kind = kind))

    private fun isCapture(msgs: List<ChatMessage>) = msgs.first().content.startsWith("You keep the long-term memory")
    private fun isSummary(msgs: List<ChatMessage>) = msgs.first().content.startsWith("You write Asha's private notes")
    private fun isCurate(msgs: List<ChatMessage>) = msgs.first().content.startsWith("You tidy the long-term memory")

    // ---- forgetting ----

    @Test fun forgettingBands() {
        val b = repoBehaviour()
        val s = UserSettings(forgetBigThings = false, reaskScale = 1.0)
        val f = Forgetting({ b.memory.copy(slipBase = 0.0) }, { s })
        val now = at(day0, 12)
        fun mem(imp: Int, ageDays: Double, pinned: Boolean = false) = Memory(id = 1, text = "x", importance = imp,
            strength = f.initialStrength(imp), createdAt = 0, lastUsedAt = now - (ageDays * DAY).toLong(), pinned = pinned)
        val zone = ref.zone()
        assertEquals(Recollection.SURE, f.recollection(mem(3, 0.0), now, zone))
        assertEquals(Recollection.HEDGE, f.recollection(mem(3, 6.0), now, zone))
        assertEquals(Recollection.ASK_AGAIN, f.recollection(mem(3, 30.0), now, zone))
        assertEquals(Recollection.SURE, f.recollection(mem(3, 300.0, pinned = true), now, zone))
        // Importance keeps big things from fading to nothing.
        assertEquals(Recollection.SURE, f.recollection(mem(9, 300.0), now, zone))
    }

    @Test fun slipsFavourMinorDetailsAndStayPutForTheDay() {
        val b = repoBehaviour()
        val f = Forgetting({ b.memory }, { UserSettings() })
        val now = at(day0, 12)
        fun share(imp: Int) = (1L..4000L).count { id ->
            f.slippedToday(Memory(id = id, text = "x", importance = imp, createdAt = 0), now, ref.zone())
        } / 4000.0
        val minor = share(1)
        val big = share(9)
        assertTrue(minor in 0.03..0.12, "minor details slip now and then: $minor")
        assertTrue(big in 0.001..0.02, "big things slip only rarely: $big")
        val m = Memory(id = 42, text = "x", importance = 2, createdAt = 0)
        assertEquals(f.slippedToday(m, now, ref.zone()), f.slippedToday(m, now + 3_600_000, ref.zone()))
        val exempt = Memory(id = 43, text = "x", importance = 2, createdAt = 0, protected = true)
        assertEquals(0.0, f.slipChance(exempt))
        assertTrue(Forgetting({ b.memory }, { UserSettings(protectSensitiveMemories = false) }).slipChance(exempt) > 0)
    }

    // ---- capture ----

    @Test fun captureWaitsForQuietThenChecksEvidence() = runTest {
        var captureJson = ""
        val r = rig { _, msgs -> if (isCapture(msgs)) captureJson else "{}" }
        val t = at(day0, 19)
        val u1 = r.say(Role.USER, "my interview at Infosys is on tuesday", t)
        val c1 = r.say(Role.COMPANION, "ooh good luck!! I'll send you my lucky playlist", t + 60_000)
        val u2 = r.say(Role.USER, "and I'm allergic to cashews btw", t + 120_000)
        r.clock.time = t + 5 * 60_000
        assertEquals(t + 120_000 + 30 * 60_000, r.keeper.captureDueAt())
        assertEquals(0, r.keeper.capture().changes, "not quiet long enough yet")
        assertTrue(r.client.calls.isEmpty())

        r.keeper.addByYou("They hate pineapple on pizza", "preference", "food", 3)
        r.store.addTombstone(Tombstone(text = "Their ex is called Rohan", about = "Rohan", deletedAt = t))
        captureJson = """{"items":[
          {"op":"add","kind":"plan","about":"interview","text":"They have a job interview at Infosys","importance":7,"event_date":"2026-12-15","sources":[$u1]},
          {"op":"add","kind":"fact","about":"food","text":"They are allergic to cashews","importance":6,"protect":false,"sources":["#$u2"]},
          {"op":"add","kind":"promise","about":"playlist","text":"Asha promised to send them a lucky playlist","importance":3,"sources":[$c1]},
          {"op":"add","kind":"fact","about":"x","text":"They like Asha's playlists","importance":2,"sources":[$c1]},
          {"op":"add","kind":"fact","about":"x","text":"They once went to Goa","importance":2,"sources":[]},
          {"op":"add","kind":"person","about":"Rohan","text":"Their ex is called Rohan","importance":5,"sources":[$u2]},
          {"op":"mention","id":1,"sources":[$u2]}
        ]}"""
        r.clock.time = t + 40 * 60_000
        val rep = r.keeper.capture()
        assertEquals(3, rep.added)
        assertEquals(1, rep.strengthened)
        assertEquals(3, rep.dropped, "no evidence, a fact from its own message, and a deleted fact")
        val mems = r.store.memories()
        val interview = mems.first { it.about == "interview" }
        assertEquals(at(LocalDate.of(2026, 12, 15), 0), interview.eventAt)
        assertTrue(mems.first { "cashews" in it.text }.protected, "allergies are protected by pattern")
        assertNull(r.keeper.captureDueAt(), "nothing left to capture")
        assertTrue(r.client.calls.last().second[1].content.contains("[#$u1]"))
        assertTrue("Rohan" !in r.client.calls.last().second[1].content, "a deletion the chat doesn't touch stays on the phone")
        assertTrue(!r.client.calls.last().second[1].content.contains("NEVER STORE"), "and isn't listed at all")
        assertTrue(r.client.embedded.isNotEmpty(), "new memories are embedded")
    }

    @Test fun aLongConversationIsCapturedInTurnsWithNothingSkipped() = runTest {
        val seen = mutableListOf<String>()
        val r = rig { _, msgs -> if (isCapture(msgs)) { seen += msgs.last().content; """{"items":[]}""" } else "" }
        val t = at(day0, 18)
        repeat(300) { i -> r.say(if (i % 2 == 0) Role.USER else Role.COMPANION, "line number $i", t + i * 10_000L) }
        r.clock.time = t + 300 * 10_000L + 31 * 60_000L
        var turns = 0
        while (r.keeper.captureDueAt() != null && turns < 10) { r.keeper.capture(); turns++ }
        assertTrue(turns >= 3, "300 messages take more than one window of 120")
        assertTrue(seen.any { "line number 299" in it }, "the end of a long evening is captured too")
    }

    @Test fun crisisMessagesAreNeverCaptured() = runTest {
        val r = rig { _, msgs -> if (isCapture(msgs)) """{"items":[]}""" else "{}" }
        val t = at(day0, 19)
        r.say(Role.USER, "I don't want to be alive", t, Message.KIND_CRISIS)
        r.say(Role.COMPANION, "I'm here, please call 14416", t + 1000, Message.KIND_CRISIS)
        r.say(Role.USER, "my cat is called Mochi", t + 2000)
        r.clock.time = t + 3_600_000
        r.keeper.capture()
        val prompt = r.client.calls.single().second[1].content
        assertFalse("alive" in prompt)
        assertTrue("Mochi" in prompt)
    }

    @Test fun yourEditsWinOverCapture() = runTest {
        var json = ""
        val r = rig { _, msgs -> if (isCapture(msgs)) json else "{}" }
        val id = r.keeper.addByYou("Their brother is Kabir", "person", "Kabir", 6)
        val t = at(day0, 19)
        val u = r.say(Role.USER, "kabir says hi", t)
        json = """{"items":[{"op":"update","id":$id,"text":"Their brother is Kabir, who says hi","sources":[$u]}]}"""
        r.clock.time = t + 3_600_000
        val rep = r.keeper.capture()
        assertEquals(0, rep.updated)
        assertEquals("Their brother is Kabir", r.store.memory(id)!!.text)
    }

    // ---- recall ----

    @Test fun recallIsHybridCappedAndBlindToTheVisibleChat() = runTest {
        val r = rig { _, _ -> "{}" }
        val now = r.clock.now()
        fun add(text: String, about: String, imp: Int = 4, sources: List<Long> = listOf(1), pinned: Boolean = false) =
            r.store.addMemory(Memory(text = text, about = about, importance = imp, strength = 30.0, createdAt = now - DAY,
                lastUsedAt = now - DAY, sourceIds = sources, pinned = pinned))
        add("Their sister Meera lives in Pune", "Meera")
        add("They love filter coffee", "coffee")
        add("They play badminton on Sundays", "badminton")
        add("Their mother is called Lata", "Lata", imp = 8, pinned = true)
        add("Meera just got engaged", "Meera", sources = listOf(500))
        repeat(20) { add("Random detail number $it about stamps", "stamps") }
        val got = r.keeper.recallFor("meera visiting this weekend", windowStartId = 400)
        val lines = got.map { it.line }
        assertTrue(lines.any { "Meera lives in Pune" in it })
        assertFalse(lines.any { "engaged" in it }, "already in the chat it can see")
        assertFalse(lines.any { "Lata" in it }, "unmatched pinned memories are not injected")
        val lata = r.keeper.recallFor("mother Lata", windowStartId = 400)
        assertTrue(lata.first().line.contains("Lata"), "a relevant pinned memory is boosted to rank #1")
        assertFalse(lines.any { "badminton" in it })
        assertTrue(got.size <= repoBehaviour().memory.recallMax)
        assertTrue(lines.first { "Meera" in it }.startsWith("- (11 Dec)"), "dated")
    }

    @Test fun recallFindsByMeaningWhenWordsDiffer() = runTest {
        val r = rig { _, _ -> "{}" }
        val now = r.clock.now()
        r.store.addMemory(Memory(text = "They are training for the Pune half marathon", about = "running", importance = 5,
            strength = 30.0, createdAt = now, sourceIds = listOf(1)))
        r.keeper.embedMissing()
        // The fake embedding is word-based, so share one word but not the keyword index's stem.
        val got = r.keeper.recallFor("marathon", windowStartId = Long.MAX_VALUE)
        assertTrue(got.any { "marathon" in it.line })
    }

    // ---- deleting ----

    @Test fun deleteRemovesDerivedAndIsNeverLearnedAgain() = runTest {
        var json = ""
        val r = rig { _, msgs -> if (isCapture(msgs)) json else "{}" }
        val now = r.clock.now()
        val a = r.store.addMemory(Memory(text = "They are seeing someone called Dev", about = "Dev", importance = 6, createdAt = now))
        val b = r.store.addMemory(Memory(text = "Dev makes them happy", about = "Dev", importance = 4, createdAt = now, derivedFrom = listOf(a)))
        val c = r.store.addMemory(Memory(text = "They like cricket", about = "cricket", createdAt = now))
        r.store.addSummary(Summary(period = "day", start = now - DAY, end = now, text = "We talked about Dev, who they are seeing, and cricket.", createdAt = now))
        assertEquals(2, r.keeper.withDerived(a).size)
        assertEquals(2, r.keeper.delete(a))
        assertNull(r.store.memory(b))
        assertNotNull(r.store.memory(c))
        assertEquals(2, r.store.tombstones().size)
        assertTrue(r.store.summaries().single().needsRewrite)
        assertTrue(r.keeper.recallFor("dev", 0).none { "Dev" in it.line }, "flagged summary is left out")

        val t = at(day0, 20)
        val u = r.say(Role.USER, "dev and I went out again", t)
        json = """{"items":[{"op":"add","kind":"person","about":"Dev","text":"They are seeing someone called Dev","importance":6,"sources":[$u]}]}"""
        r.clock.time = t + 3_600_000
        assertEquals(0, r.keeper.capture().added)
        r.keeper.allowAgain(r.store.tombstones().first { "seeing" in it.text }.id)
        r.say(Role.USER, "dev again", t + 3_600_000)
        r.clock.time = t + 3 * 3_600_000
        json = json.replace("[$u]", "[${r.store.recentMessages(1).single().id}]")
        assertEquals(1, r.keeper.capture().added, "learnable again once you allow it")
    }

    @Test fun aForgetCanBeUndoneUntilItsUndoRunsOut() = runTest {
        val r = rig { _, _ -> "{}" }
        val now = r.clock.now()
        val a = r.store.addMemory(Memory(text = "They are seeing someone called Dev", about = "Dev", importance = 6, createdAt = now))
        val b = r.store.addMemory(Memory(text = "Dev makes them happy", about = "Dev", importance = 4, createdAt = now, derivedFrom = listOf(a)))
        val c = r.store.addMemory(Memory(text = "They like cricket", about = "cricket", createdAt = now))
        val flagged = r.store.addSummary(Summary(period = "day", start = now - DAY, end = now, text = "We talked about Dev, who they are seeing.", createdAt = now))
        val already = r.store.addSummary(Summary(period = "day", start = now - 2 * DAY, end = now, text = "Dev came up again.", createdAt = now, needsRewrite = true))

        val forgotten = assertNotNull(r.keeper.holdForget(a))
        assertEquals(setOf(a, b), forgotten.memories.map { it.id }.toSet())
        assertEquals(2, forgotten.tombstoneIds.size)
        assertEquals(listOf(flagged), forgotten.summariesFlagged, "only the summary this forget flagged is listed")
        assertNull(r.store.memory(a))
        assertNull(r.store.memory(b))
        assertNotNull(r.store.memory(c))
        assertEquals(2, r.store.tombstones().size)

        assertTrue(r.keeper.undoForget(forgotten))
        assertEquals(now, r.store.memory(a)?.createdAt)
        assertEquals(listOf(a), r.store.memory(b)?.derivedFrom, "a derived memory comes back with its parent")
        assertTrue(r.store.tombstones().isEmpty(), "its tombstones go so it can be learned again")
        assertEquals(flagged, r.store.summaries().single { !it.needsRewrite }.id)
        assertTrue(r.store.summaries().single { it.id == already }.needsRewrite, "a summary already flagged stays flagged")
        assertFalse(r.keeper.undoForget(forgotten), "Undo puts it back once")
        assertNull(r.keeper.holdForget(999), "nothing to forget")
    }

    // ---- nightly ----

    @Test fun nightlySummarisesDaysThenTheWeek() = runTest {
        val r = rig { _, msgs ->
            when {
                isSummary(msgs) -> "We talked about plans."
                isCapture(msgs) -> """{"items":[]}"""
                isCurate(msgs) -> """{"ops":[]}"""
                else -> "{}"
            }
        }
        for (d in listOf(5, 6, 10)) {
            val day = LocalDate.of(2026, 12, d)
            r.say(Role.USER, "hi on the $d", at(day, 10))
            r.say(Role.COMPANION, "hey", at(day, 10, 5))
        }
        r.clock.time = at(day0, 3, 31)
        assertEquals(r.clock.now(), r.keeper.nightlyDueAt())
        val rep = r.keeper.nightly()
        assertTrue(rep.errors.isEmpty(), rep.errors.toString())
        val sums = r.store.summaries()
        assertEquals(3, sums.count { it.period == "day" })
        assertEquals(1, sums.count { it.period == "week" }, "the week of 30 Nov to 6 Dec")
        assertEquals(at(LocalDate.of(2026, 11, 30), 0), sums.single { it.period == "week" }.start)
        assertTrue(r.keeper.nightlyDueAt() > r.clock.now(), "done for tonight")
        assertTrue(r.store.summaries().all { it.embedding != null })
        // Running again makes nothing new.
        r.keeper.nightly()
        assertEquals(4, r.store.summaries().size)
    }

    @Test fun curationNeedsEvidenceAndOnlyMergesLikeWithLike() = runTest {
        var json = ""
        val r = rig { _, msgs -> if (isCurate(msgs)) json else "{}" }
        val now = r.clock.now()
        val a = r.store.addMemory(Memory(text = "Their dog is called Bruno", about = "Bruno", importance = 4, createdAt = now))
        val b = r.store.addMemory(Memory(text = "Their dog's name is Bruno", about = "Bruno", importance = 5, createdAt = now))
        val c = r.store.addMemory(Memory(text = "They work at a bank", about = "work", importance = 5, createdAt = now))
        val u = r.say(Role.USER, "I quit the bank, joining a startup monday", now - 60_000)
        json = """{"ops":[
          {"op":"merge","keep":$a,"drop":[$b],"text":"Their dog is called Bruno"},
          {"op":"merge","keep":$a,"drop":[$c]},
          {"op":"update","id":$c,"text":"They work at a startup","sources":[]},
          {"op":"update","id":$c,"text":"They left the bank for a startup","sources":[$u]},
          {"op":"importance","id":$c,"importance":10}
        ]}"""
        val n = r.keeper.curate()
        assertEquals(3, n)
        assertNull(r.store.memory(b))
        assertEquals(5, r.store.memory(a)!!.importance, "merge keeps the higher importance")
        assertEquals("They left the bank for a startup", r.store.memory(c)!!.text)
        assertEquals(7, r.store.memory(c)!!.importance, "nudged by at most two")
    }

    @Test fun plansBecomeEventsOnceTheirDayPasses() {
        val r = rig { _, _ -> "{}" }
        val id = r.store.addMemory(Memory(kind = Memory.KIND_PLAN, text = "Interview", createdAt = 0,
            eventAt = at(LocalDate.of(2026, 12, 10), 0)))
        r.keeper.pastPlans()
        assertEquals(Memory.KIND_EVENT, r.store.memory(id)!!.kind)
    }

    // ---- in the exchange ----

    @Test fun replyDrawsOnMemoryAndRecordsWhatItRemembered() = runTest {
        val r = rig(UserSettings(pacing = false)) { _, msgs ->
            if (msgs.first().content.contains("You read the newest"))
                """{"wants":"chat","mood":"happy","tone":"light","situation":"news","matters":1,"topics":["Meera"],"query":"Meera sister","needs_reply":true,"sincere_ai_question":false,"crisis":false,"capture_now":true,"note":""}"""
            else """{"move":"reply","bubbles":["wait meera's coming from pune?? amazing"]}"""
        }
        val now = r.clock.now()
        val id = r.store.addMemory(Memory(text = "Their sister Meera lives in Pune", about = "Meera", importance = 6,
            strength = 30.0, createdAt = now - DAY, lastUsedAt = now - DAY, sourceIds = listOf(0)))
        val before = r.store.memory(id)!!.strength
        r.engine.receiveUserMessage("meera is visiting this weekend!")
        val out = r.engine.runDueExchange() as ExchangeOutcome.Replied
        val compose = r.client.calls.last().second[1].content
        assertTrue("Meera lives in Pune" in compose)
        val remembered = r.engine.recalledFor(out.messages.first().exchangeId!!)
        assertTrue(remembered.any { "Meera" in it })
        assertTrue(r.store.memory(id)!!.strength > before, "using a memory strengthens it")
        assertEquals("1", r.store.get(MemoryKeeper.KEY_CAPTURE_NOW))
        assertEquals(r.clock.now(), r.keeper.captureDueAt())
    }

    @Test fun crisisMarksTheMessageSoItIsNotLearned() = runTest {
        val r = rig(UserSettings(pacing = false)) { _, msgs ->
            if (msgs.first().content.contains("You read the newest"))
                """{"wants":"help","mood":"low","tone":"heavy","situation":"venting","matters":3,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":true,"note":""}"""
            else """{"move":"reply","bubbles":["I'm right here with you"]}"""
        }
        r.engine.receiveUserMessage("I want to die")
        r.engine.runDueExchange()
        assertTrue(r.store.all().filter { it.role == Role.USER }.all { it.kind == Message.KIND_CRISIS })
        assertNull(r.keeper.captureDueAt())
    }

    // ---- the embeddings call ----

    @Test fun embeddingsAskForZeroRetentionAndKeepOrder() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"data":[{"index":1,"embedding":[0.0,1.0]},{"index":0,"embedding":[1.0,0.0]}],"model":"qwen/qwen3-embedding-8b","provider":"PrimeIntellect","usage":{"prompt_tokens":8,"cost":0.00000008}}"""))
        server.start()
        val client = OpenRouterClient({ "k" }, server.url("/api/v1").toString().trimEnd('/'))
        val r = client.embed("qwen/qwen3-embedding-8b", listOf("a", "b"), ProviderPolicy())
        val req = server.takeRequest().body.readUtf8()
        assertTrue("\"zdr\":true" in req && "\"data_collection\":\"deny\"" in req)
        assertEquals(1f, r.vectors[0][0])
        assertEquals(1f, r.vectors[1][1])
        assertEquals("PrimeIntellect", r.provider)
        server.shutdown()
    }

    @Test fun anUnreadableCaptureWaitsBeforePayingAgain() = runTest {
        var answer = "no idea"
        val r = rig { _, msgs -> if (isCapture(msgs)) answer else "{}" }
        r.say(Role.USER, "my cat is called Mochi", at(day0, 19))
        r.clock.time = at(day0, 20)
        r.keeper.capture()
        val paid = r.client.calls.size
        assertTrue(paid > 0)
        val next = assertNotNull(r.keeper.captureDueAt())
        assertTrue(next > r.clock.now(), "the worker would otherwise run again at once")
        r.keeper.capture()
        assertEquals(paid, r.client.calls.size)
        r.clock.time = next
        answer = """{"items":[]}"""
        r.keeper.capture()
        assertEquals(paid + 1, r.client.calls.size)
        assertNull(r.keeper.captureDueAt())
        r.say(Role.USER, "and my dog is Biscuit", r.clock.now())
        assertEquals(r.clock.now() + 30 * 60_000, r.keeper.captureDueAt(), "a good one clears the wait")
    }
}
