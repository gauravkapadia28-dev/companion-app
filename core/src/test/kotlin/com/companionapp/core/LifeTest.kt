package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LifeTest {
    private val zc = FixedClock(0)
    private val monday = LocalDate.of(2026, 12, 14)
    private fun at(d: LocalDate, h: Int, m: Int = 0) = zc.at(d, LocalTime.of(h, m))

    private val readJson = """{"wants":"chat","mood":"fine","tone":"light","situation":"question","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""

    private val pune = """{"months":[""" + (1..12).joinToString(",") { m ->
        val wet = m in 6..9
        """{"lowC":${if (m in 11..2 + 12 || m <= 2) 13 else 22},"highC":${if (wet) 29 else 32},"rainDays":${if (wet) 20 else 1},"conditions":["clear","hazy"]}"""
    } + """],"illnessMonths":[6,7,8,9],"note":"monsoon June to September"}"""

    private fun puneClimate() = lenientJson.decodeFromString(Climate.serializer(), pune.replaceFirst("{", "{\"place\":\"Pune\","))

    private fun lifeReplies(extra: (String, List<ChatMessage>) -> String? = { _, _ -> null }): (String, List<ChatMessage>) -> String = { model, msgs ->
        val sys = msgs.first().content
        extra(model, msgs) ?: when {
            sys.contains("You read the newest") -> readJson
            sys.contains("help set up the everyday life") -> """{"routine":[
                {"days":"Mon,Tue,Wed,Thu,Fri,Sat,Sun","start":"23:30","end":"07:15","what":"asleep","phone":"asleep","kind":"sleep"},
                {"days":"Mon,Tue,Wed,Thu,Fri","start":"07:15","end":"08:15","what":"getting ready","phone":"nearby","kind":"morning"},
                {"days":"Mon,Tue,Wed,Thu,Fri","start":"08:30","end":"09:15","what":"on the bus","phone":"nearby","kind":"commute"},
                {"days":"Mon,Tue,Wed,Thu,Fri","start":"09:15","end":"18:00","what":"at the studio","where":"design studio","phone":"nearby","kind":"work"},
                {"days":"Tue,Thu","start":"19:00","end":"20:30","what":"bouldering","phone":"away","kind":"exercise","chance":0.8}],
              "people":[{"name":"Meera","relation":"best friend from college","traits":"loud, loyal, chaotic"},
                        {"name":"Arjun","relation":"younger brother","traits":"lazy, funny"}]}"""
            sys.contains("typical climate") -> pune
            sys.contains("List the festivals") -> Regex("Year: (\\d{4})").find(msgs.last().content)!!.groupValues[1].let { y ->
                """[{"date":"$y-12-25","name":"Christmas","note":"lights on FC Road"},{"date":"$y-11-08","name":"Diwali","note":"lamps"}]""" }
            sys.contains("private diary entry") -> "Long day at the studio. The bus was a nightmare. Meera called about her flat hunt; still nothing."
            sys.contains("You plan one day") -> """{"plan":[
                {"start":"07:20","end":"08:10","what":"getting ready, burnt the toast","phone":"nearby","kind":"morning","note":"burnt toast"},
                {"start":"08:30","end":"09:15","what":"on the bus","phone":"nearby","kind":"commute","note":"stuck behind a procession"},
                {"start":"09:15","end":"18:00","what":"at the studio","where":"design studio","phone":"nearby","kind":"work","note":"client review of the banking app"},
                {"start":"18:30","end":"22:30","what":"home, cooking dal","phone":"free","kind":"home","note":""}],
              "steps":[{"id":"s1","stage":1,"text":"Meera saw two flats, hated both"}],
              "new_story":{"title":"Learning to make sourdough","who":"self","kind":"hobby","text":"Bought a starter on a whim"},
              "new_people":[]}"""
            sys.contains("check a draft text message") -> """{"ok":true}"""
            else -> """{"move":"reply","bubbles":["long day honestly"]}"""
        }
    }

    private fun engine(client: OpenRouterClient, clockAt: Long = at(monday, 21), card: CharacterCard? = null):
        Pair<CompanionEngine, FixedClock> {
        val store = InMemoryStore()
        val clock = FixedClock(clockAt)
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0)
        val router = Router(client, store, { b }, { settings }, clock)
        val e = CompanionEngine(store, router, { b }, { settings }, clock, Random(3))
        e.saveCharacter(card ?: CharacterCard(name = "Riya", userName = "G", city = "Pune", work = "designer",
            samples = "[banter] lol no\nhaha ok"))
        return e to clock
    }

    @Test fun routineComesFromTheTimetableUntilItHasItsOwn() {
        val (e, _) = engine(FakeClient(lifeReplies()))
        val life = e.life
        // Round 4, A5b: a new card seeds only sleep; no weekday job, commute or lunch is invented.
        assertEquals(Availability.ASLEEP, life.liveState(at(monday, 3)).availability)
        val workHours = life.liveState(at(monday, 11))
        assertEquals(Availability.FREE, workHours.availability)
        assertEquals("free time at home", workHours.activity)
        assertEquals(Availability.FREE, life.liveState(at(monday, 22)).availability)
        val saturday = monday.minusDays(2)
        assertTrue(life.ensureDay(saturday).blocks.none { it.kind == "work" }, "no work at the weekend")
        assertTrue(life.ensureDay(monday).blocks.none { it.kind == "commute" || it.what == "lunch" },
            "no fabricated commute or lunch")
        // The plan is stored, so asking twice gives the same day.
        assertEquals(life.ensureDay(monday), life.ensureDay(monday))
        // Already configured seed hours keep one neutral commitment on those days, and once it has its own
        // routine that routine replaces the seed.
        val configured = LifeEngine.defaultRoutine(SimpleSchedule(workDays = "Mon,Tue,Wed,Thu,Fri",
            workStart = "09:30", workEnd = "18:30", workPhone = "nearby"))
        assertEquals(listOf("asleep", "Regular commitment"), configured.blocks.map { it.what })
        assertTrue(configured.blocks.none { it.kind == "commute" || it.what == "lunch" })
        life.records.saveRoutine(configured)
        life.replanFrom(monday)
        val work = life.liveState(at(monday, 11))
        assertEquals("Regular commitment", work.activity)
        assertEquals(Availability.BUSY_NEARBY, work.availability)
        assertEquals(Availability.FREE, life.liveState(at(saturday, 11)).availability,
            "no commitment on Saturday: the configured days are weekdays only")
    }

    @Test fun eventsComeAtRealisticRates() {
        val (e, _) = engine(FakeClient(lifeReplies()))
        val life = e.life
        // Round 4, A5b: a new card seeds only sleep, so this test gives a typical configured day (the old
        // default-shaped routine) to measure event rates against.
        life.records.saveRoutine(Routine(listOf(
            RoutineBlock(days = LifeEngine.ALL_DAYS, start = "23:45", end = "07:30", what = "asleep", phone = "asleep", kind = "sleep", jitterMinutes = 20),
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "07:30", end = "08:20", what = "getting ready", phone = "nearby", kind = "morning", jitterMinutes = 10),
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "08:50", end = "09:30", what = "on the way to work", phone = "nearby", kind = "commute", jitterMinutes = 10),
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "09:30", end = "18:30", what = "at work", where = "work", phone = "nearby", kind = "work", jitterMinutes = 15),
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "13:00", end = "13:45", what = "lunch", where = "work", phone = "free", kind = "meal", jitterMinutes = 10),
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "18:30", end = "19:10", what = "heading home", phone = "nearby", kind = "commute", jitterMinutes = 10),
            RoutineBlock(days = LifeEngine.ALL_DAYS, start = "20:45", end = "21:30", what = "dinner", where = "home", phone = "free", kind = "meal", jitterMinutes = 25),
            RoutineBlock(days = "Sat,Sun", start = "12:00", end = "16:00", what = "out running errands", phone = "nearby", kind = "errand", chance = 0.6, jitterMinutes = 25),
        )))
        life.records.saveCast(CastMember("c1", "Meera", "friend"))
        var texture = 0; var social = 0
        val days = 140
        for (i in 0 until days) {
            val d = monday.plusDays(i.toLong())
            life.ensureDay(d)
            val ev = life.records.events(d.toString()).orEmpty()
            texture += ev.count { it.category == "texture" }
            social += ev.count { it.category == "social" }
            assertTrue(ev.all { it.date == d.toString() })
        }
        val perDay = texture.toDouble() / days
        val perWeek = social * 7.0 / days
        assertTrue(perDay in 0.5..1.4, "texture per day $perDay")
        assertTrue(perWeek in 0.8..2.8, "social per week $perWeek")
        // A social plan becomes an evening block with people.
        val withDinner = (0 until days).map { monday.plusDays(it.toLong()) }.first { d ->
            life.records.events(d.toString()).orEmpty().any { it.block != null }
        }
        assertTrue(life.ensureDay(withDinner).blocks.any { it.phone == "people" && it.kind == "social" && it.with == "Meera" })
    }

    @Test fun coldsFollowTheBaseRateAndTheSeason() {
        val (e, _) = engine(FakeClient(lifeReplies()))
        val life = e.life
        life.records.saveClimate(puneClimate())
        val start = LocalDate.of(2027, 1, 1)
        for (i in 0 until 365 * 4) life.ensureDay(start.plusDays(i.toLong()))
        val colds = life.records.illnesses()
        val perYear = colds.size / 4.0
        assertTrue(perYear in 1.0..4.5, "colds per year $perYear")
        val inSeason = colds.count { LocalDate.parse(it.start).monthValue in 6..9 }
        assertTrue(inSeason * 3 >= colds.size, "monsoon months get more than their share: $inSeason of ${colds.size}")
        val ill = colds.first()
        val d = LocalDate.parse(ill.start)
        assertTrue(life.ensureDay(d).blocks.none { it.kind == "exercise" })
    }

    @Test fun weatherCarriesForwardWithinTheClimate() {
        val (e, _) = engine(FakeClient(lifeReplies()))
        val life = e.life
        life.records.saveClimate(puneClimate())
        val jul = LocalDate.of(2027, 7, 1)
        val ws = (0 until 31).map { life.weather(jul.plusDays(it.toLong()))!! }
        assertTrue(ws.all { it.highC in 22.0..36.0 && it.lowC < it.highC })
        assertTrue(ws.count { it.rain } >= 12, "monsoon July is mostly wet: ${ws.count { it.rain }}")
        val jan = LocalDate.of(2027, 1, 1)
        val dry = (0 until 31).map { life.weather(jan.plusDays(it.toLong()))!! }
        assertTrue(dry.count { it.rain } <= 5)
        val steps = dry.zipWithNext { a, b -> abs(a.highC - b.highC) }.average()
        assertTrue(steps < 3.0, "day to day changes are gradual: $steps")
        assertEquals(dry[3], life.weather(jan.plusDays(3)), "stored once")
    }

    @Test fun weatherDoesNotDependOnWhetherYesterdayIsCached() {
        val (coldCache, _) = engine(FakeClient(lifeReplies()))
        val (warmCache, _) = engine(FakeClient(lifeReplies()))
        coldCache.life.records.saveClimate(puneClimate())
        warmCache.life.records.saveClimate(puneClimate())
        val day = LocalDate.of(2027, 7, 1)

        assertNotNull(warmCache.life.weather(day.minusDays(1)))
        val expected = assertNotNull(coldCache.life.weather(day))
        assertEquals(expected, warmCache.life.weather(day))
    }

    @Test fun moodFollowsSleepEventsAndPeople() {
        val (e, _) = engine(FakeClient(lifeReplies()))
        val life = e.life
        // A short night: up at 07:30 after going to bed at 03:00.
        life.records.saveRoutine(Routine(listOf(
            RoutineBlock(start = "03:00", end = "07:30", what = "asleep", phone = "asleep", kind = "sleep", jitterMinutes = 0),
            RoutineBlock(start = "18:00", end = "23:00", what = "at a wedding", phone = "people", kind = "social", jitterMinutes = 0),
        )))
        life.records.saveEvents(monday.toString(), listOf(
            LifeEvent("e1", monday.toString(), at(monday, 9), "rough", "a deadline at work got moved up", Feelings(mood = -0.2, stress = 0.3), 18.0)))
        val morning = life.feelings(at(monday, 10)).f
        assertTrue(morning.energy < 0.4, "short sleep leaves it tired: ${morning.energy}")
        assertTrue(morning.stress > 0.45)
        val line = life.moodLine(at(monday, 10), lateNight = false)
        assertTrue((line.contains("tired", true) || line.contains("low on energy")) && line.contains("after a deadline at work got moved up"), line)
        val late = life.feelings(at(monday, 22, 30)).f
        assertTrue(late.social < 0.4, "hours among people drain it: ${late.social}")
        assertTrue(life.moodLine(at(monday, 22, 30), false).contains("peopled out"))
    }

    @Test fun nightlyDraftsItsLifeWritesTheDiaryAndPlansTheDay() = runTest {
        val client = FakeClient(lifeReplies())
        val (e, clock) = engine(client, clockAt = at(monday, 3, 30))
        val life = e.life
        // Yesterday happened on its routine.
        life.ensureDay(monday.minusDays(1))
        val r = life.nightly()
        assertTrue(r.errors.isEmpty(), r.errors.toString())
        assertTrue(life.hasOwnRoutine())
        assertEquals(setOf("Meera", "Arjun"), life.records.cast().map { it.name }.toSet())
        assertNotNull(life.records.climate("Pune"))
        assertEquals(2, life.festivals(2026)!!.size)
        assertTrue(life.festivals(2027) != null, "December also writes next year's")
        assertTrue(life.records.diary(monday.minusDays(1).toString())!!.text.contains("bus"))
        val plan = life.records.plan(monday.toString())!!
        assertEquals("nightly", plan.source)
        assertTrue(plan.blocks.any { it.note.contains("client review") })
        assertTrue(plan.blocks.any { it.kind == "sleep" }, "its night is kept")
        val story = life.records.storylines().single()
        assertEquals("Learning to make sourdough", story.title)
        assertTrue(story.nextStepOn > monday.toString())
        // Its day now drives its state.
        assertEquals("at the studio", life.liveState(at(monday, 11)).activity)
        // A second run the same night does nothing new.
        val calls = client.calls.size
        life.nightly()
        assertEquals(calls, client.calls.size)
        assertTrue(life.nightlyDone(clock.now()))
    }

    @Test fun aFailedDayPlanIsNotPaidForAgainAfterEveryReply() = runTest {
        var broken = true
        val client = FakeClient(lifeReplies { _, msgs -> if (broken && msgs.first().content.contains("You plan one day")) "sorry" else null })
        val (e, clock) = engine(client, clockAt = at(monday, 8))
        val life = e.life
        life.nightly()
        assertFalse(life.nightlyDone(clock.now()))
        assertFalse(life.catchUpDue(clock.now() + 60_000))
        clock.time += 60 * 60_000L
        assertTrue(life.catchUpDue(clock.now()))
        broken = false
        life.nightly()
        assertTrue(life.nightlyDone(clock.now()))
        assertTrue(life.catchUpDue(clock.now() + 86_400_000L), "the next day starts afresh")
    }

    @Test fun storylinesMoveOnlyWhenDueAndBigOnesWaitForYou() = runTest {
        var newStory = """{"title":"Quitting to go freelance","who":"self","kind":"work","text":"Thinking about handing in notice"}"""
        val client = FakeClient(lifeReplies { _, msgs ->
            if (msgs.first().content.contains("You plan one day")) """{"plan":[],
                "steps":[{"id":"s1","stage":3,"text":"Meera signed for a flat"},{"id":"s2","stage":1,"text":"should not happen"}],
                "new_story":$newStory,"new_people":[]}""" else null
        })
        val (e, _) = engine(client, clockAt = at(monday, 3, 30))
        val life = e.life
        life.records.saveCast(CastMember("c1", "Meera", "friend"))
        life.records.saveRoutine(Routine(listOf(
            RoutineBlock(days = LifeEngine.ALL_DAYS, start = "23:45", end = "07:30", what = "asleep", phone = "asleep", kind = "sleep", jitterMinutes = 20),
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "09:30", end = "18:30", what = "at work", kind = "work", jitterMinutes = 15),
        )))
        life.records.saveClimate(puneClimate())
        life.records.saveFestivals(e.character().city, 2026, emptyList()); life.records.saveFestivals(e.character().city, 2027, emptyList())
        life.records.saveStory(Storyline("s1", "Meera's flat hunt", "Meera", "friend", 1, monday.toString(),
            listOf(StoryStep("2026-12-10", 1, "Meera started looking"))))
        life.records.saveStory(Storyline("s2", "Arjun's exams", "Arjun", "family", 0, monday.plusDays(5).toString()))
        life.nightly()
        val s1 = life.records.storylines().first { it.id == "s1" }
        assertEquals(2, s1.stage, "one stage at most")
        assertEquals("Meera signed for a flat", s1.steps.last().text)
        assertEquals(0, life.records.storylines().first { it.id == "s2" }.steps.size, "not due, so not moved")
        assertEquals(2, life.records.storylines().size, "quitting work is big, so it isn't started on its own")
        // An empty plan keeps the routine's plan.
        assertTrue(life.records.plan(monday.toString())!!.blocks.any { it.what == "at work" })
        newStory = "null"
    }

    @Test fun eveningReplyKnowsHowItsDayWent() = runTest {
        val client = FakeClient(lifeReplies())
        val (e, clock) = engine(client, clockAt = at(monday, 3, 30))
        e.life.ensureDay(monday.minusDays(1))
        e.life.nightly()
        clock.time = at(monday, 21, 15)
        clock.time = e.receiveUserMessage("how was your day?")
        e.runDueExchange() as ExchangeOutcome.Replied
        val compose = client.calls.last { it.second.first().content.contains("You are writing as") }.second
        val situation = compose.last().content
        assertTrue(situation.contains("So far today:"), situation)
        assertTrue(situation.contains("client review of the banking app"))
        assertTrue(situation.contains("Recent days, from your diary"))
        assertTrue(situation.contains("Learning to make sourdough"))
    }

    @Test fun continuityCheckRedraftsAContradiction() = runTest {
        var composes = 0
        val client = FakeClient(lifeReplies { _, msgs ->
            val sys = msgs.first().content
            when {
                sys.contains("check a draft text message") -> """{"ok":false,"problem":"says it was at the gym but it was at work all day"}"""
                sys.contains("You are writing as") -> { composes++
                    if (composes == 1) """{"move":"reply","bubbles":["just got back from the gym, dead"]}"""
                    else """{"move":"reply","bubbles":["work was endless today"]}""" }
                else -> null
            }
        })
        val (e, clock) = engine(client, clockAt = at(monday, 18, 40))
        clock.time = e.receiveUserMessage("what have you been up to")
        val out = e.runDueExchange() as ExchangeOutcome.Replied
        assertEquals(2, composes)
        assertEquals("work was endless today", out.messages.single().text)
        assertTrue(e.store.get(CompanionEngine.KEY_LAST_CONTINUITY)!!.contains("gym"))
    }

    @Test fun frictionNeedsACauseShowsAndHealsWithRepair() = runTest {
        var read = readJson.replace("\"note\":\"\"", "\"friction\":2,\"friction_cause\":\"they forgot our dinner plan\",\"note\":\"\"")
        val client = FakeClient(lifeReplies { _, msgs -> if (msgs.first().content.contains("You read the newest")) read else null })
        val (e, clock) = engine(client, clockAt = at(monday, 21))
        clock.time = e.receiveUserMessage("oh no was that tonight")
        e.runDueExchange()
        assertTrue(e.life.moodLine(clock.now(), false).contains("still a bit hurt that they forgot our dinner plan"))
        // A day later it raises it once, lightly.
        read = readJson
        clock.time = at(monday.plusDays(1), 20)
        clock.time = e.receiveUserMessage("hey")
        e.runDueExchange()
        val compose = client.calls.last { it.second.first().content.contains("You are writing as") }.second.last().content
        assertTrue(compose.contains("Something still bothers you: they forgot our dinner plan"))
        assertNotNull(e.life.records.friction()!!.raisedAt)
        // The apology softens the hurt without clearing it or recording a resolved repair.
        read = readJson.replace("\"note\":\"\"", "\"repair\":true,\"note\":\"\"")
        clock.time += 3_600_000L
        clock.time = e.receiveUserMessage("i'm really sorry about dinner, that was crap of me")
        e.runDueExchange()
        val softened = assertNotNull(e.life.records.friction(), "softening leaves a mild friction in place")
        assertEquals(1, softened.level)
        assertFalse(e.store.memories().any { it.kind == Memory.KIND_SHARED && it.text.contains("forgot our dinner plan") })
        clock.time += 13 * 3_600_000L
        assertNull(e.life.frictionNow(clock.now()))
    }

    @Test fun frictionIsHiddenBeforeItStartsWithoutChangingTheRecord() {
        val (e, _) = engine(FakeClient(lifeReplies()))
        val life = e.life
        val start = at(monday, 20)
        life.applyFriction(2, "they forgot our dinner plan", "none", emptyList(), start)
        val stored = assertNotNull(life.records.friction())

        assertNull(life.frictionNow(start - 1))
        assertEquals(stored, life.records.friction())
        assertEquals(stored, life.frictionNow(start))
    }

    @Test fun mildFrictionFadesOnItsOwn() {
        val (e, _) = engine(FakeClient(lifeReplies()))
        e.life.applyFriction(1, "they laughed at my gig plans", "none", emptyList(), at(monday, 20))
        assertNotNull(e.life.frictionNow(at(monday, 21)))
        assertNotNull(e.life.frictionNow(at(monday, 23, 30)), "still there the same evening")
        assertNull(e.life.frictionNow(at(monday.plusDays(1), 9)), "gone by the next morning")
        e.life.applyFriction(0, "", "none", emptyList(), at(monday, 23, 40))
        assertNull(e.life.records.friction(), "no cause, no friction")
    }

    @Test fun partialRepairShortensButNeverClears() {
        val (e, _) = engine(FakeClient(lifeReplies()))
        val life = e.life
        val t0 = at(monday, 20)
        life.applyFriction(1, "they laughed at my gig plans", "none", emptyList(), t0)
        val before = life.records.friction()!!
        assertNull(life.applyFriction(0, "", "partial", emptyList(), t0 + 3_600_000L))
        val after = life.records.friction()!!
        assertEquals(1, after.repairs)
        assertTrue(after.shortenedBy > 0.0)
        assertTrue(life.endsAt(after) < life.endsAt(before))
        // A second partial shortens by less than the first.
        val firstCut = after.shortenedBy
        life.applyFriction(0, "", "partial", emptyList(), t0 + 2 * 3_600_000L)
        val third = life.records.friction()!!
        assertEquals(2, third.repairs)
        assertTrue(third.shortenedBy - firstCut < firstCut)
    }

    @Test fun fullRepairClearsMildAndSoftensReal() {
        val (e, _) = engine(FakeClient(lifeReplies()))
        val life = e.life
        val t0 = at(monday, 20)
        life.applyFriction(1, "they laughed at my gig plans", "none", emptyList(), t0)
        val cleared = life.applyFriction(0, "", "full", emptyList(), t0 + 3_600_000L)
        assertNotNull(cleared)
        assertNull(life.records.friction())
        assertEquals(t0 + 3_600_000L, life.records.frictionClearedAt())

        life.applyFriction(2, "they forgot our dinner plan", "none", emptyList(), t0)
        assertNull(life.applyFriction(0, "", "full", emptyList(), t0 + 3_600_000L), "softening does not clear friction")
        val softened = assertNotNull(life.records.friction())
        assertEquals(1, softened.level)
        assertEquals(t0 + 3_600_000L, softened.since)
        assertNull(softened.raisedAt)
    }

    @Test fun maxHoursEndsAnyFriction() {
        val (e, _) = engine(FakeClient(lifeReplies()))
        val life = e.life
        val t0 = at(monday, 20)
        life.applyFriction(2, "they forgot our dinner plan", "none", emptyList(), t0)
        life.markFrictionRaised(t0 + 20 * 3_600_000L)
        assertNotNull(life.frictionNow(t0 + 35 * 3_600_000L))
        assertNull(life.frictionNow(t0 + 37 * 3_600_000L), "hard cap ends it")
        assertNull(life.records.friction())
    }

    @Test fun softWordsNearTheEnd() {
        val (e, _) = engine(FakeClient(lifeReplies()))
        val life = e.life
        val t0 = at(monday, 20)
        life.applyFriction(1, "they laughed at my gig plans", "none", emptyList(), t0)
        val end = life.endsAt(life.records.friction()!!)
        val near = end - 3_600_000L
        assertTrue(life.moodLine(near, false).contains("nearly let go of being put out"))
        assertTrue(life.moodLine(t0 + 3_600_000L, false).contains("slightly put out"))
    }

    @Test fun afterglowFollowsAFullRepairThenFades() {
        val (e, _) = engine(FakeClient(lifeReplies()))
        val life = e.life
        val t0 = at(monday, 20)
        life.applyFriction(1, "they laughed at my gig plans", "none", emptyList(), t0)
        life.applyFriction(0, "", "full", emptyList(), t0 + 3_600_000L)
        assertTrue(life.moodLine(t0 + 3_600_000L + 60_000L, false).contains("You've made up"))
        assertFalse(life.moodLine(t0 + 3_600_000L + 3 * 3_600_000L, false).contains("You've made up"))
    }

    @Test fun userOverridesAreClamped() {
        val store = InMemoryStore()
        val clock = FixedClock(at(monday, 21))
        val b = repoBehaviour()
        val settings = UserSettings(frictionMildHours = 0.5, frictionMaxHours = 100.0, frictionAfterglowHours = -1.0)
        val router = Router(FakeClient(lifeReplies()), store, { b }, { settings }, clock)
        val e = CompanionEngine(store, router, { b }, { settings }, clock, Random(3))
        val c = e.life.frictionCfg()
        assertEquals(1.0, c.mildHours)
        assertEquals(72.0, c.maxHours)
        assertEquals(0.0, c.afterglowHours)
    }

    @Test fun partialRepairMakesItEndSooner() {
        val (e, _) = engine(FakeClient(lifeReplies()))
        val life = e.life
        val t0 = at(monday, 8)
        life.applyFriction(1, "they laughed at my gig plans", "none", emptyList(), t0)
        val plainEnd = life.endsAt(life.records.friction()!!)
        life.applyFriction(0, "", "partial", emptyList(), t0 + 3_600_000L)
        val end = life.endsAt(life.records.friction()!!)
        assertTrue(end < plainEnd, "a quick sorry shortens it")
        assertNotNull(life.frictionNow(end - 60_000L), "but doesn't end it at once")
        assertNull(life.frictionNow(end + 60_000L), "and it is gone once its shortened life is over")
    }

    @Test fun aThreeDayGapStartsNoFriction() {
        val (e, _) = engine(FakeClient(lifeReplies()))
        val life = e.life
        val t0 = at(monday, 20)
        assertNull(life.frictionNow(t0 + 3 * 86_400_000L))
        assertNull(life.records.friction())
    }

    @Test fun frictionDoesNotChangeNoticeTiming() {
        val (a, _) = engine(FakeClient(lifeReplies()))
        val (b, _) = engine(FakeClient(lifeReplies()))
        val t0 = at(monday, 21)
        b.life.applyFriction(2, "they forgot our dinner plan", "none", emptyList(), t0)
        assertEquals(a.timing.noticeDelayMs(a.liveState(t0), t0), b.timing.noticeDelayMs(b.liveState(t0), t0))
    }

    @Test fun awayItsRoutinePausesAndItsWeatherFollowsThePlace() {
        val (e, _) = engine(FakeClient(lifeReplies()))
        val life = e.life
        life.records.saveRoutine(LifeEngine.defaultRoutine(SimpleSchedule(workDays = "Mon,Tue,Wed,Thu,Fri",
            workStart = "09:30", workEnd = "18:30", workPhone = "nearby")))
        life.records.saveClimate(Climate("Goa", List(12) { MonthClimate(24.0, 33.0, 0.0, listOf("sunny")) }))
        life.records.savePlace(LocationPeriod("p1", "Goa", monday.toString(), monday.plusDays(4).toString(), "cousin's wedding"))
        val plan = life.ensureDay(monday)
        assertTrue(plan.blocks.none { it.kind == "work" })
        assertEquals("Goa", plan.place)
        assertEquals(Availability.WITH_PEOPLE, life.liveState(at(monday, 13)).availability)
        assertTrue(life.statusLine(at(monday, 13)).contains("Goa"))
        assertEquals("sunny", life.weather(monday)!!.conditions)
        assertTrue(life.context(at(monday, 13)).contains("You're away in Goa (cousin's wedding)"))
        assertFalse(life.ensureDay(monday.plusDays(7)).blocks.none { it.kind == "work" }, "back to work the Monday after")
    }
}
