package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Round 3, D5: S2 (two distinct companions), S3 (friction arc), S4 (forgetting and corrections). */
class BehaviourScenariosTest {
    private val zone = FixedClock(0)
    private val monday = LocalDate.of(2027, 1, 4)
    private fun at(d: LocalDate, h: Int, m: Int = 0) = zone.at(d, LocalTime.of(h, m))

    private fun readJson(tone: String = "light", situation: String = "banter", matters: Int = 1,
                         friction: Int = 0, cause: String = "", repair: String = "none") =
        """{"wants":"chat","mood":"fine","tone":"$tone","situation":"$situation","matters":$matters,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":"","friction":$friction,"friction_cause":"$cause","repair_quality":"$repair"}"""

    private fun engine(clock: FixedClock, card: CharacterCard, client: OpenRouterClient, settings: UserSettings, seed: Int = 7): CompanionEngine {
        val store = InMemoryStore()
        val b = repoBehaviour()
        return CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(seed))
            .also { it.saveCharacter(card) }
    }

    private suspend fun exchange(e: CompanionEngine, clock: FixedClock, text: String): ExchangeOutcome.Replied {
        clock.time = maxOf(clock.time, e.receiveUserMessage(text))
        return e.runDueExchange() as ExchangeOutcome.Replied
    }

    @Test fun s2_twoDifferentCompanionsOverTheSameSeededWeekDifferObservably() = runTest {
        data class Step(val situation: String, val tone: String, val matters: Int, val text: String)
        val week = listOf(
            Step("comfort", "light", 2, "rough day"),
            Step("affection", "light", 1, "thinking of you"),
            Step("plans", "light", 1, "what should we do saturday"),
            Step("news", "light", 1, "i got the job"),
            Step("greeting", "light", 1, "hey"),
            Step("banter", "light", 1, "you won't believe this"),
            Step("plans", "normal", 2, "when should we meet"),
        )
        val partner = CharacterCard(name = "Mika", userName = "Alex", city = "Pune", relationshipKind = "partner",
            relationship = "partner", stage = "middle", voice = VoiceProfile(casing = "lowercase", usualWordsMax = 8),
            samples = "[banter] lol no way\n[affection] miss u already")
        val confidant = CharacterCard(name = "Sana", userName = "Alex", city = "Pune", relationshipKind = "friend",
            relationship = "old friend", stage = "middle", voice = VoiceProfile(casing = "normal", usualWordsMax = 20),
            samples = "[banter] Good evening.\n[comfort] Let us make a plan.")
        val settings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = false, evolution = false)

        suspend fun run(card: CharacterCard): Triple<List<String>, List<String>, List<String>> {
            val clock = FixedClock(at(monday, 20, 0))
            var read = readJson()
            val prompts = mutableListOf<String>()
            val stances = mutableListOf<String>()
            val replies = mutableListOf<String>()
            val client = FakeClient { _, msgs ->
                val sys = msgs.first().content
                if (sys.contains("You read the newest")) read
                else {
                    val all = msgs.joinToString("\n") { it.content }
                    prompts += all
                    if ("You're partners" in all) """{"move":"reply","bubbles":["hey you. i missed you today."]}"""
                    else """{"move":"reply","bubbles":["Good evening, Alex. I have planned our week carefully."]}"""
                }
            }
            val e = engine(clock, card, client, settings)
            for ((i, s) in week.withIndex()) {
                clock.time = at(monday.plusDays(i.toLong()), 20, i * 5)
                read = readJson(s.tone, s.situation, s.matters)
                val out = exchange(e, clock, s.text)
                assertEquals(1, out.messages.size)
                replies += out.messages.single().text
                stances += assertNotNull(e.decisionFor(out.messages.single().exchangeId!!)).stance
                clock.time = out.lastDeliverAt + 60_000
            }
            return Triple(replies, stances, prompts)
        }
        val (partnerReplies, partnerStances, partnerPrompts) = run(partner)
        val (confidentReplies, confidentStances, confidentPrompts) = run(confidant)

        // The reply strings above are scripted model outputs: they exercise delivery of different registers,
        // not live model quality. The genuine prompt/state evidence is asserted here (compose prompts only;
        // any continuity/helper calls are not reply prompts):
        val partnerReplyPrompts = partnerPrompts.filter { "You are writing as" in it }
        val confidentReplyPrompts = confidentPrompts.filter { "You are writing as" in it }
        assertTrue(partnerReplyPrompts.isNotEmpty() && confidentReplyPrompts.isNotEmpty())
        assertTrue(partnerReplyPrompts.all { "You're partners" in it }, "the partner register is in every partner reply prompt")
        assertTrue(confidentReplyPrompts.none { "You're partners" in it }, "the confidant prompt carries a different register")
        assertTrue(partnerReplies.all { it == it.lowercase() }, "scripted partner output is delivered in lowercase")
        assertTrue(confidentReplies.all { it.startsWith("Good evening") }, "scripted confidant output is delivered as written")
        assertNotEquals(partnerReplies, confidentReplies, "sent messages differ, not just prompts")
        assertTrue(partnerPrompts.zip(confidentPrompts).all { it.first != it.second }, "registers differ")
        assertNotEquals(partnerStances, confidentStances, "code-chosen approaches differ across the week")
        val affectionate = setOf("warm_short", "reassure", "plan_together")
        assertTrue(partnerStances.count { it in affectionate } >= confidentStances.count { it in affectionate },
            "partner leans affectionate/concrete approaches: $partnerStances vs $confidentStances")
    }

    @Test fun s3_frictionArcShowsBrushOffVersusRepairCapsAndNoAffectionateOutreach() = runTest {
        val clock = FixedClock(at(monday, 20, 0))
        var read = readJson()
        val settings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = true, web = false, evolution = false,
            frictionMildHours = 1.0, frictionMaxHours = 8.0, frictionAfterglowHours = 12.0)
        val prompts = mutableListOf<String>()
        val client = FakeClient { _, msgs ->
            val sys = msgs.first().content
            if (sys.contains("You read the newest")) read
            else {
                val all = msgs.joinToString("\n") { it.content }
                prompts += all
                if ("brushed past what hurt" in all) """{"move":"reply","bubbles":["ok then"]}"""
                else """{"move":"reply","bubbles":["thank you for saying that"]}"""
            }
        }
        val card = CharacterCard(name = "Mira", userName = "Alex", city = "Pune", stage = "middle",
            work = "college student", samples = "[banter] lol no way")
        val e = engine(clock, card, client, settings)

        read = readJson(friction = 2, cause = "you forgot our call", repair = "none")
        exchange(e, clock, "you forgot our call again")
        val hurt = assertNotNull(e.life.frictionNow(clock.now()))
        assertEquals(2, hurt.level)

        val opening = Opening("aff", e.life.dateOf(clock.now()).toString(), clock.now(), clock.now() + 3_600_000L,
            "affection", "thinking of you", "because I thought of you", listOf("hey you"), 0.7, clock.now() - 60_000L, "pending")
        e.outreach.saveOpening(opening)
        val blocked = e.outreach.gate(opening, clock.now())
        assertNotNull(blocked)
        assertTrue("sore" in blocked)
        val dropped = e.outreach.deliverDue(background = true)
        assertTrue(dropped.sent.isEmpty())

        clock.time = at(monday, 21, 0)
        read = readJson(repair = "full")
        val brush = exchange(e, clock, "whatever, get over it, sorry lol")
        assertEquals(2, assertNotNull(e.life.frictionNow(clock.now())).level, "brush-off leaves friction active")
        assertEquals(listOf("ok then"), brush.messages.map { it.text })
        assertTrue(prompts.last().contains("brushed past what hurt"))

        clock.time = at(monday, 23, 0)
        read = readJson(repair = "full")
        val first = exchange(e, clock, "I'm really sorry, I shouldn't have forgotten our call, that was unfair")
        assertEquals(1, assertNotNull(e.life.frictionNow(clock.now())).level,
            "a sincere repair softens a real hurt to mild before it clears")
        assertTrue(e.store.memories().none { "We had a bit of friction because" in it.text })
        // Delivered text is scripted model output (delivery evidence); friction state and prompts are genuine.
        assertEquals(listOf("thank you for saying that"), first.messages.map { it.text })
        assertNotEquals(brush.messages.map { it.text }, first.messages.map { it.text })
        assertTrue("brushed past what hurt" !in prompts.last())

        clock.time = at(monday, 23, 30)
        read = readJson(repair = "full")
        val second = exchange(e, clock, "I mean it, I am sorry I hurt you, I want to make it up to you")
        assertNull(e.life.frictionNow(clock.now()), "the made-up step clears the softened hurt")
        assertTrue(e.store.memories().any { "We had a bit of friction because" in it.text })
        assertNotEquals(brush.messages.map { it.text }, second.messages.map { it.text })
        assertTrue("brushed past what hurt" !in prompts.last())

        assertTrue("made up" in e.life.moodLine(at(monday.plusDays(1), 9), false),
            "afterglow shows the morning after making up")

        clock.time = at(monday.plusDays(1), 10, 0)
        e.life.applyFriction(1, "a small thing", "none", emptyList(), clock.now())
        clock.time += 90 * 60_000L
        assertNull(e.life.frictionNow(clock.time), "user-edited mild duration (1h) expires")
        clock.time = at(monday.plusDays(1), 12, 0)
        e.life.applyFriction(2, "a big hurt", "none", emptyList(), clock.time)
        assertNotNull(e.life.frictionNow(clock.time))
        clock.time += 8 * 3_600_000L + 60_000L
        assertNull(e.life.frictionNow(clock.time), "the cap (8h) stops a sulk running on")
    }

    @Test fun s4_forgettingBandsCorrectionsAndTombstonesHold() = runTest {
        val t0 = at(monday, 10, 0)
        val clock = FixedClock(t0)
        val store = InMemoryStore()
        val cfg = repoBehaviour().memory
        val settings = UserSettings(pacing = false, slipOneIn = 0.0, outreach = false, web = false, evolution = false)
        val forgetting = Forgetting({ cfg }, { settings })
        val recall = Recall(store, { cfg }, forgetting, clock)
        val zoneId = ZoneId.of("Asia/Kolkata")
        val minor = Memory(text = "They like the blue mug by the window", about = "mug", importance = 2,
            strength = forgetting.initialStrength(2), createdAt = t0, lastUsedAt = t0)
        val big = Memory(text = "Their mother died last spring", about = "mother", importance = 9,
            strength = forgetting.initialStrength(9), createdAt = t0, lastUsedAt = t0)
        val eightDays = t0 + 8 * 86_400_000L
        assertEquals(Recollection.ASK_AGAIN, forgetting.recollection(minor, eightDays, zoneId),
            "a minor detail is re-asked rather than asserted")
        assertEquals(Recollection.SURE, forgetting.recollection(big, eightDays, zoneId),
            "a big fact is still remembered clearly")
        assertTrue(forgetting.slipChance(minor) > forgetting.slipChance(big), "minor details slip more")
        assertTrue(forgetting.slipChance(big) > 0.0, "even big things can be forgotten occasionally")
        val forgotBig = (0 until 3650).any { d ->
            forgetting.slippedToday(big, t0 + d * 86_400_000L, zoneId)
        }
        assertTrue(forgotBig, "a big fact is forgotten on some days")
        val askLine = recall.line(minor, Recollection.ASK_AGAIN)
        assertTrue("ask again" in askLine && "by the window" !in askLine,
            "asking again never asserts the forgotten detail: $askLine")

        val b = repoBehaviour()
        val e = CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { settings }, clock), { b },
            { settings }, clock, Random(5))
        e.saveCharacter(CharacterCard(name = "Mira", userName = "Alex"))
        val id = e.memory.addByYou("Their sister is called Meera", "fact", "sister", 7)
        clock.time = eightDays
        val edited = assertNotNull(e.memory.edit(id, "Their sister is called Meera now", 7, pinned = true, neverForget = true))
        assertEquals("Their sister is called Meera now", edited.text)
        assertEquals(0.0, forgetting.slipChance(edited))
        assertEquals(Recollection.SURE, forgetting.recollection(edited, eightDays + 1000L * 86_400_000L, zoneId))
        val recalled = e.memory.recallFor("sister", Long.MAX_VALUE, embed = false)
        assertTrue(recalled.any { "Meera now" in it.line }, "the correction is what comes back")

        assertTrue(e.memory.delete(id) > 0)
        val tombs = store.tombstones()
        assertTrue(Recall.matchesTombstone("Their sister is called Meera now", null, null, tombs, 0.6, 0.86))
        val afterDelete = e.memory.recallFor("sister", Long.MAX_VALUE, embed = false)
        assertTrue(afterDelete.none { "Meera" in it.line }, "deleted fact stays forgotten")
    }
}
