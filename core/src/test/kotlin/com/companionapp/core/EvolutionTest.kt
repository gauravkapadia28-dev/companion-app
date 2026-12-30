package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EvolutionTest {
    private val zc = FixedClock(0)
    private val day = LocalDate.of(2026, 12, 14)
    private fun at(d: LocalDate, h: Int, m: Int = 0) = zc.at(d, LocalTime.of(h, m))

    private val shapingReply = """{"summary":"Riya now bakes for a living.","edits":{"work":"baker at Crumb and Co"}}"""

    private fun replies(extra: (String, String) -> String? = { _, _ -> null }): (String, List<ChatMessage>) -> String = { _, msgs ->
        val sys = msgs.first().content
        val user = msgs.last().content
        extra(sys, user) ?: when {
            sys.contains("You keep the shared history") ->
                """{"seen":[],"new":[{"type":"joke","text":"The goat that ate Arjun's umbrella","cue":"the goat incident","when":""},{"type":"ritual","text":"Saying good night with a moon emoji","cue":"","when":"every night"}]}"""
            sys.contains("You run the weekly review") -> """{"small":[{"title":"Picked up pottery","why":"She loved the class on Tuesday.","category":"interest","edits":{"interests":"sourdough baking, trail running, pottery"}}],
                "big":[{"title":"Leaves the studio for a bakery","why":"She keeps talking about baking full time.","category":"work","starts_on":"${day.plusDays(5)}","edits":{"work":"baker at Crumb and Co"},"story":"thinking about leaving the studio"},
                       {"title":"Breaks up with her partner","why":"tension","category":"breakup","starts_on":"${day.plusDays(30)}"}]}"""
            sys.contains("You check whether") -> """{"voice":0.5,"flattened":0.7,"agreeing":0.8,"notes":"It agrees with everything lately.","examples":["totally, you're right"]}"""
            sys.contains("You help") && sys.contains("studio") -> shapingReply
            sys.contains("may no longer fit") -> {
                // One effect for every record listed, best option first.
                val effects = Regex("""(\d+)\. \[(\w+)]""").findAll(user).joinToString(",") { m ->
                    val n = m.groupValues[1]; val kind = m.groupValues[2]
                    if (kind == "message") """{"n":$n,"what":"She told you about the studio","options":[{"label":"She got it wrong","action":"own_mistake"},{"label":"Always true","action":"always_true"}]}"""
                    else """{"n":$n,"what":"Mentions the studio","options":[{"label":"Rewrite","action":"replace","new_text":"Riya works as a baker at Crumb and Co"},{"label":"Keep","action":"keep"},{"label":"Remove","action":"remove"}]}"""
                }
                """{"effects":[$effects]}"""
            }
            sys.contains("You read the newest") -> """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""
            sys.contains("check a draft text message") -> """{"ok":true}"""
            else -> """{"move":"reply","bubbles":["haha not the goat incident again"]}"""
        }
    }

    private fun engine(client: OpenRouterClient, settings: UserSettings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)):
        Pair<CompanionEngine, FixedClock> {
        val store = InMemoryStore()
        val clock = FixedClock(at(day, 10))
        val b = repoBehaviour()
        val router = Router(client, store, { b }, { settings }, clock)
        val e = CompanionEngine(store, router, { b }, { settings }, clock, Random(5))
        e.saveCharacter(CharacterCard(name = "Riya", userName = "Arjun", city = "Pune", work = "designer at Studio Kiln",
            interests = "sourdough baking, trail running", stage = "middle",
            voice = VoiceProfile(casing = "lowercase"), samples = "[banter] lol no"))
        return e to clock
    }

    private fun talk(e: CompanionEngine, d: LocalDate, personal: Boolean) {
        e.store.addMessage(Message(role = Role.USER, text = "how was your day", createdAt = at(d, 20)))
        e.store.addMessage(Message(role = Role.COMPANION, text = "long but good", createdAt = at(d, 20, 5)))
        if (personal) e.store.addMemory(Memory(kind = Memory.KIND_EVENT, about = "Arjun", text = "Arjun talked about his dad's surgery",
            importance = 4, createdAt = at(d, 20, 6)))
    }

    @Test fun aStudioEditReturnsItsHistoryIdAndUndoRestoresIt() {
        val (e, _) = engine(FakeClient(replies()))
        val ev = e.evolution
        val before = e.character()
        val id = assertNotNull(ev.saveStudioEdit(before.copy(interests = "pottery, long walks")))
        assertEquals("pottery, long walks", e.character().interests)
        assertEquals(listOf(id), ev.history().map { it.id }, "one entry, whose id Undo can use after the screen closes")
        assertTrue(ev.undo(id))
        assertEquals(before.interests, e.character().interests)
        assertNull(ev.saveStudioEdit(e.character()), "nothing changed, so no new History entry")
        assertEquals(1, ev.history().size)
    }

    @Test fun behaviourHasEvolution() {
        val b = repoBehaviour()
        listOf("shared_history", "evolution", "consistency", "shaping", "impact").forEach { assertNotNull(b.models.jobs[it], it) }
        assertEquals(21, b.evolution.bigLeadDays)
        assertTrue(b.prompt("compose_situation").contains("{{shared}}"))
    }

    @Test fun closenessGrowsFromRealTalkAndCoolsOnlyALittleWhenApart() {
        val (e, clock) = engine(FakeClient(replies()))
        val ev = e.evolution
        assertEquals("middle", ev.stage())
        var d = day
        var days = 0
        while (ev.stage() != "close" && days < 200) {
            talk(e, d, personal = true)
            clock.time = at(d.plusDays(1), 3)
            ev.updateBond(d)
            d = d.plusDays(1); days++
        }
        assertEquals("close", ev.stage())
        assertTrue(days in 30..120, "close after $days days of real talk")
        assertTrue(e.composeMessages(e.character(), e.liveState(), emptyList(), emptyList(), ReadResult(), "").first().content.contains("You're very close"))
        val warm = ev.bond().warmth
        repeat(30) { clock.time = at(d.plusDays(1), 3); ev.updateBond(d); d = d.plusDays(1) }
        val after = ev.bond()
        assertTrue(after.warmth < warm, "it cools a little after a month apart")
        assertTrue(after.warmth >= ev.startFor("middle") * 0.7)
        assertEquals(ev.bond().familiarity, after.familiarity, "it doesn't forget who you are")
        // Changing the studio's stage starts the numbers again from there.
        e.saveCharacter(e.character().copy(stage = "early"))
        assertEquals("early", ev.stage())
    }

    @Test fun sharedHistoryIsNoticedAndComesBack() = runTest {
        val client = FakeClient(replies())
        val (e, clock) = engine(client)
        talk(e, day, personal = false)
        clock.time = at(day.plusDays(1), 3)
        e.evolution.noticeShared(day)
        assertEquals(2, e.evolution.sharedThings().size)
        assertTrue(e.evolution.sharedLines().contains("the goat incident"))
        clock.time = at(day.plusDays(1), 11)
        e.receiveUserMessage("you'll never guess what happened")
        clock.time = at(day.plusDays(1), 12)
        e.runDueExchange()
        val compose = client.calls.last { it.second.first().content.contains("OUTPUT") || it.second.last().content.contains("THE CHAT SO FAR") }
        assertTrue(compose.second.last().content.contains("goat"), "the joke was in front of it when it replied")
        val goat = e.evolution.sharedThings().first { it.type == "joke" }
        assertNotNull(e.store.get(Evolution.KEY_SHARED_USED + goat.id), "using it moves the rotation on")
    }

    @Test fun reviewAppliesSmallDriftsAndHoldsBigOnesForYourYes() = runTest {
        // A rate this high lets every week's review propose a big change, so the test sees one.
        val (e, clock) = engine(FakeClient(replies()), UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false, bigChangesPerYear = 365.0))
        val ev = e.evolution
        ev.review()
        assertTrue(e.character().interests.contains("pottery"), "a small drift applies at once")
        assertEquals("lowercase", e.character().voice.casing, "an edit keeps everything it doesn't touch")
        assertEquals("[banter] lol no", e.character().samples)
        val big = ev.pendingBig()
        assertEquals(1, big.size, "the breakup is off by default")
        assertEquals(day.plusDays(21).toString(), big.single().startsOn, "big changes start weeks ahead")
        assertEquals("designer at Studio Kiln", e.character().work)
        ev.approve(big.single().id)
        assertTrue(e.life.records.storylines().any { it.title.contains("leaving the studio") }, "the lead-up starts now")
        assertEquals("designer at Studio Kiln", e.character().work, "the change itself waits for its day")
        clock.time = at(day.plusDays(21), 9)
        assertEquals(1, ev.applyDue())
        assertEquals("baker at Crumb and Co", e.character().work)
        val change = ev.history().first { it.source == "evolution" && it.title.contains("bakery") }
        assertTrue(ev.undo(change.id))
        assertEquals("designer at Studio Kiln", e.character().work)
        assertEquals("undone", ev.proposals().first { it.id == big.single().id }.status)
    }

    @Test fun aYesOrNoCanBeTakenBackWhileItsMessageIsUp() = runTest {
        val (e, clock) = engine(FakeClient(replies()), UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false, bigChangesPerYear = 365.0))
        val ev = e.evolution
        ev.review()
        val big = ev.pendingBig().single()
        ev.decline(big.id)
        assertEquals("declined", ev.proposals().first { it.id == big.id }.status)
        assertTrue(ev.undoDecision(big.id))
        assertEquals("pending", ev.proposals().first { it.id == big.id }.status)
        assertNull(ev.proposals().first { it.id == big.id }.decidedAt)

        ev.approve(big.id)
        assertTrue(e.life.records.storylines().any { it.title == big.story }, "the lead-up starts on Yes")
        assertTrue(ev.undoDecision(big.id))
        assertEquals("pending", ev.proposals().first { it.id == big.id }.status)
        assertFalse(e.life.records.storylines().any { it.title == big.story }, "the lead-up story goes with the Yes")

        // Once the day comes and it applies, taking back the Yes undoes the applied change too.
        ev.approve(big.id)
        clock.time = at(day.plusDays(21), 9)
        assertEquals(1, ev.applyDue())
        assertTrue(ev.undoDecision(big.id))
        assertEquals("designer at Studio Kiln", e.character().work)
        assertFalse(ev.undoDecision(big.id), "a decision is taken back once")
        assertFalse(ev.undoDecision("nothing here"))
    }

    @Test fun undoKnowsWhichLaterChangesItWouldRollBackToo() {
        val (e, clock) = engine(FakeClient(replies()))
        val ev = e.evolution
        ev.writeUsualHours(Routine(), SimpleSchedule(wake = "07:00"), "wakes 07:00")
        clock.time += 1000
        ev.writeUsualHours(Routine(), SimpleSchedule(wake = "08:00"), "wakes 08:00")
        val changes = ev.history().filter { it.title == "Usual hours" }.sortedBy { it.at }
        assertEquals(2, changes.size)
        val (first, second) = changes
        assertEquals(listOf(second.id), ev.undoAlsoUndoes(first.id).map { it.id }, "both wrote the routine record, so undoing the first rolls the second back too")
        assertTrue(ev.undoAlsoUndoes(second.id).isEmpty())
        val studioId = assertNotNull(ev.saveStudioEdit(e.character().copy(interests = "pottery")))
        assertTrue(ev.undoAlsoUndoes(studioId).isEmpty(), "a card-only change rolls back nothing later")
    }

    @Test fun bigChangesFollowABaseRateNotTheModelsAppetite() = runTest {
        // The fake model proposes a big change every single week; over three years only about three get through.
        val (e, clock) = engine(FakeClient(replies()))
        var proposed = 0
        for (w in 0 until 156) {
            clock.time = at(day.plusDays(7L * w), 3)
            e.evolution.review()
            proposed += e.evolution.pendingBig().size
            e.evolution.pendingBig().forEach { e.evolution.decline(it.id) }
        }
        assertTrue(proposed in 1..8, "about one a year at the default rate, got $proposed in three years")
        val none = engine(FakeClient(replies()), UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false, bigChangesPerYear = 0.0)).first
        none.evolution.review()
        assertTrue(none.evolution.pendingBig().isEmpty(), "a rate of 0 means none")
    }

    @Test fun storylinesCantGrowIntoABigChangeWithoutYourYes() {
        val (e, _) = engine(FakeClient(replies()))
        assertTrue(e.life.isBigStory("she's been offered a role at a new firm and is thinking of resigning", self = true))
        assertTrue(e.life.isBigStory("signing the lease on a new flat", self = true))
        assertTrue(e.life.isBigStory("her aunt was taken to hospital", self = false))
        assertFalse(e.life.isBigStory("trying a new sourdough recipe", self = true))
    }

    @Test fun breakupCanBeTurnedOn() = runTest {
        val (e, _) = engine(FakeClient(replies()), UserSettings(slipOneIn = 0.0, pacing = false, allowBreakup = true, autoApplySmall = false, bigChangesPerYear = 365.0))
        e.evolution.review()
        assertEquals(2, e.evolution.pendingBig().size)
        assertFalse(e.character().interests.contains("pottery"), "with auto-apply off, small drifts wait too")
    }

    @Test fun studioFormEditsListKnockOnEffectsToo() = runTest {
        val (e, clock) = engine(FakeClient(replies()))
        val now = clock.now()
        e.store.addMemory(Memory(kind = Memory.KIND_FACT, about = "Riya", text = "Riya works at Studio Kiln making mugs", createdAt = now))
        val draft = e.evolution.draftFromEdits(mapOf("work" to "baker at Crumb and Co"))
        assertNotNull(draft, "an edit that touches what it remembers waits for you")
        assertTrue(draft.effects.isNotEmpty())
        assertEquals("designer at Studio Kiln", e.character().work, "the form's Save changes nothing yet")
        draft.effects.forEach { e.evolution.choose(draft.id, it.id, 0) }
        assertNotNull(e.evolution.applyDraft(draft.id))
        assertEquals("baker at Crumb and Co", e.character().work)
        // Even an edit that touches nothing waits for review.
        val interests = assertNotNull(e.evolution.draftFromEdits(mapOf("interests" to "pottery, long walks, old films, bread")))
        assertEquals("open", e.evolution.draft(interests.id)?.status)
        assertEquals(mapOf("interests" to "sourdough baking, trail running"), interests.before)
        assertTrue(interests.effects.isEmpty())
        assertEquals("sourdough baking, trail running", e.character().interests)
        assertNotNull(e.evolution.applyDraft(interests.id))
        assertEquals("pottery, long walks, old films, bread", e.character().interests)
        assertTrue(e.evolution.history().first().title.contains("studio", ignoreCase = true))
    }

    @Test fun shapingCapsTheProposalAndSavesBeforeAndNotes() = runTest {
        val client = FakeClient(replies { sys, _ ->
            if (sys.contains("You help") && sys.contains("studio"))
                """{"edits":{"name":"Mira","age":"30","pronouns":"they/them","city":"Mumbai","work":"vet"}}"""
            else null
        })
        val (e, _) = engine(client)
        val draft = e.evolution.shape("Make her a vet instead of a designer")
        val saved = assertNotNull(e.evolution.draft(draft.id))
        assertEquals(listOf("name", "age", "work"), saved.edits.keys.toList())
        assertEquals(mapOf("name" to "Riya", "age" to e.character().age, "work" to "designer at Studio Kiln"), saved.before)
        assertEquals(2, saved.notes.size)
        assertEquals("designer at Studio Kiln", e.character().work)
    }

    @Test fun studioReviewAppliesOnlyKeptFieldsAndUndoesThemTogether() = runTest {
        val (e, _) = engine(FakeClient(replies()))
        val ev = e.evolution
        val before = e.character()
        val draft = assertNotNull(ev.draftFromEdits(mapOf("name" to "Mira", "city" to "Mumbai", "work" to "vet")))
        ev.setFieldDecision(draft.id, "city", accept = false)
        ev.setFieldDecision(draft.id, "work", accept = false)
        val revised = assertNotNull(ev.editDraftField(draft.id, "work", "baker"))
        assertEquals(setOf("city"), revised.skipped)
        assertEquals(draft.before, revised.before)

        val change = assertNotNull(ev.applyDraft(draft.id))
        assertEquals(before.copy(name = "Mira", work = "baker"), e.character())
        assertEquals(change.id, ev.history().single().id)
        assertTrue(ev.undo(change.id))
        assertEquals(before, e.character())
    }

    @Test fun skippingEveryFieldDropsTheDraftWithoutConfirmingEffects() = runTest {
        val (e, clock) = engine(FakeClient(replies()))
        val ev = e.evolution
        e.store.addMemory(Memory(kind = Memory.KIND_FACT, about = "Riya", text = "Riya works at Studio Kiln", createdAt = clock.now()))
        val before = e.character()
        val draft = assertNotNull(ev.draftFromEdits(mapOf("work" to "vet")))
        assertTrue(ev.unconfirmed(draft).isNotEmpty())
        ev.setFieldDecision(draft.id, "work", accept = false)
        assertNull(ev.applyDraft(draft.id))
        assertEquals("dropped", ev.draft(draft.id)?.status)
        assertEquals(before, e.character())
        assertTrue(ev.history().isEmpty())
    }

    @Test fun shapingListsEveryKnockOnEffectAndAppliesThemAsOneChange() = runTest {
        val client = FakeClient(replies())
        val (e, clock) = engine(client)
        val now = clock.now()
        val mem = e.store.addMemory(Memory(kind = Memory.KIND_FACT, about = "Riya", text = "Riya works at Studio Kiln making mugs", createdAt = now))
        val unrelated = e.store.addMemory(Memory(kind = Memory.KIND_PREFERENCE, about = "Arjun", text = "Arjun likes strong tea", createdAt = now))
        e.life.records.saveDiary(DiaryEntry(day.minusDays(1).toString(), "Long glazing day at the Kiln."))
        e.store.addMessage(Message(role = Role.COMPANION, text = "kiln was a mess today lol", createdAt = now - 3_600_000))

        val draft = e.evolution.shape("she works at a bakery now instead of being a designer")
        assertEquals("baker at Crumb and Co", draft.edits["work"])
        assertEquals(setOf("memory", "diary", "message"), draft.effects.map { it.target }.toSet())
        assertTrue(draft.effects.none { it.targetId == unrelated.toString() })
        assertEquals("designer at Studio Kiln", e.character().work, "nothing changes before you apply")

        // Keep the diary as it was; the rest takes the first choice.
        val diary = draft.effects.first { it.target == "diary" }
        e.evolution.choose(draft.id, diary.id, 1)
        assertNull(e.evolution.applyDraft(draft.id), "nothing applies until every effect is confirmed")
        assertEquals("designer at Studio Kiln", e.character().work)
        e.evolution.draft(draft.id)!!.effects.filter { !it.confirmed }.forEach { e.evolution.choose(draft.id, it.id, 0) }
        val cs = e.evolution.applyDraft(draft.id)
        assertNotNull(cs)
        assertEquals("baker at Crumb and Co", e.character().work)
        assertEquals("Riya works as a baker at Crumb and Co", e.store.memory(mem)!!.text)
        assertEquals("Long glazing day at the Kiln.", e.life.records.diary(day.minusDays(1).toString())!!.text)
        assertTrue(e.store.memories().any { it.source == Memory.SOURCE_YOU && it.text.contains("wasn't right") }, "it owns the old message")
        assertEquals("kiln was a mess today lol", e.store.recentMessages(10).first { it.role == Role.COMPANION }.text, "sent messages are never rewritten")

        assertTrue(e.evolution.undo(cs.id))
        assertEquals("designer at Studio Kiln", e.character().work)
        assertEquals("Riya works at Studio Kiln making mugs", e.store.memory(mem)!!.text)
        assertTrue(e.store.memories().none { it.text.contains("wasn't right") })
        val retry = assertNotNull(e.evolution.applyDraft(draft.id))
        assertEquals(cs.id, retry.id, "a retry returns the original change without applying it again")
        assertEquals(e.evolution.history().single(), retry, "the stored History state, including Undo, is returned")
        assertEquals(1, e.evolution.history().size)
        assertEquals("designer at Studio Kiln", e.character().work)
    }

    @Test fun shapingUsesOldTermsOnlyFromSentencesTheGuardLetsItChange() = runTest {
        val client = FakeClient(replies { sys, _ ->
            if (sys.contains("You help") && sys.contains("studio"))
                """{"edits":{"work":"baker at Crumb and Co. She teaches pottery at Studio Kiln on weekends.","family":"Her sister is Nina."},"old_terms":["Kiln","Meera"]}"""
            else null
        })
        val (e, clock) = engine(client)
        e.saveCharacter(e.character().copy(
            work = "designer at Studio Kiln. She teaches pottery at Studio Kiln on weekends.",
            family = "Her sister is Meera.",
        ))
        val kiln = e.store.addMemory(Memory(text = "A long shift at the Kiln.", createdAt = clock.now()))
        e.store.addMemory(Memory(text = "Meera made tea.", createdAt = clock.now()))

        val draft = e.evolution.shape("make her a baker instead of a designer")

        assertEquals(setOf("work"), draft.edits.keys)
        assertEquals(listOf(kiln.toString()), draft.effects.map { it.targetId })
    }

    @Test fun aClarificationRewritesOneEffect() = runTest {
        var clarified = false
        val client = FakeClient(replies { sys, user ->
            if (sys.contains("may no longer fit") && user.contains("SAYS ABOUT THIS ONE")) {
                clarified = true
                """{"effects":[{"n":1,"what":"She still does pottery on weekends","options":[{"label":"Weekend pottery","action":"replace","new_text":"Riya still throws mugs at Studio Kiln on weekends"}]}]}"""
            } else null
        })
        val (e, clock) = engine(client)
        e.store.addMemory(Memory(kind = Memory.KIND_FACT, about = "Riya", text = "Riya works at Studio Kiln making mugs", createdAt = clock.now()))
        val draft = e.evolution.shape("she works at a bakery now instead of being a designer")
        val eff = draft.effects.single()
        val nd = e.evolution.clarify(draft.id, eff.id, "she still goes there on weekends")!!
        assertTrue(clarified)
        val ne = nd.effects.single()
        assertEquals("she still goes there on weekends", ne.clarification)
        assertEquals("Riya still throws mugs at Studio Kiln on weekends", ne.options.first().newText)
    }

    @Test fun theMonthlyCheckFlagsDriftTowardAgreeing() = runTest {
        val (e, clock) = engine(FakeClient(replies()))
        repeat(45) {
            e.store.addMessage(Message(role = Role.USER, text = "I think so", createdAt = clock.now() - 100_000L * (50 - it)))
            e.store.addMessage(Message(role = Role.COMPANION, text = "totally, you're right", createdAt = clock.now() - 100_000L * (50 - it) + 1))
        }
        assertTrue(e.evolution.consistencyDue())
        val r = e.evolution.checkConsistency()!!
        assertTrue(r.worrying(e.behaviour().evolution))
        assertEquals(r, e.evolution.lastConsistency())
        assertFalse(e.evolution.consistencyDue(), "once a month")
    }

    @Test fun theSandboxWritesAsTheEditedCharacterWithoutStoringAnything() = runTest {
        val client = FakeClient(replies())
        val (e, _) = engine(client)
        val before = e.store.recentMessages(10).size
        val edited = e.character().copy(work = "baker at Crumb and Co")
        val out = e.preview("what are you up to", "z-ai/glm-5.3-flash", edited)
        assertTrue(out.isNotEmpty())
        assertTrue(client.calls.last().second.first().content.contains("baker at Crumb and Co"))
        assertEquals(before, e.store.recentMessages(10).size)
        assertEquals("designer at Studio Kiln", e.character().work)

        val normal = e.preview("what are you up to", "z-ai/glm-5.3-flash")
        assertTrue(normal.isNotEmpty())
        val normalMessages = client.calls.last().second
        assertEquals(1, normalMessages.size)
        assertEquals("user", normalMessages.single().role)
        assertEquals("what are you up to", normalMessages.single().content)
        val sent = normalMessages.single().content
        assertFalse(sent.contains("baker at Crumb and Co"))
        assertFalse(sent.contains("Riya"))
        assertEquals(before, e.store.recentMessages(10).size)
        assertEquals("designer at Studio Kiln", e.character().work)
    }

    @Test fun dailyGainIsCappedAndKeepsProportions() {
        val (e, clock) = engine(FakeClient(replies()))
        val ev = e.evolution
        val before = ev.bond()
        talk(e, day, personal = true)
        ev.saveShared(SharedThing("sh1", "joke", "the goat incident", "goat", "", day.toString(), day.toString()))
        clock.time = at(day.plusDays(1), 3)
        ev.updateBond(day)
        val after = ev.bond()
        val cap = e.behaviour().evolution.maxDailyGain
        assertTrue(after.level() - before.level() <= cap + 1e-9, "rise is capped at $cap")
        assertTrue(after.level() > before.level(), "it still rises")
        // The four gains keep their proportions.
        val dF = after.familiarity - before.familiarity
        val dT = after.trust - before.trust
        val dW = after.warmth - before.warmth
        val dP = after.playfulness - before.playfulness
        assertTrue(dT > 0.0 && dP > 0.0)
        // The cap scales all four gains by the same factor, so their proportions match the uncapped ones.
        val rawF = (1.0 - before.familiarity) * 1.5
        val rawT = (1.0 - before.trust) * (1.0 + e.behaviour().evolution.personalGain / e.behaviour().evolution.dailyGain)
        assertEquals(dF / dT, rawF / rawT, 1e-6)
        assertTrue(dW > 0.0)
    }

    @Test fun userMaxDailyClosenessOverridesBehaviour() {
        val (e, clock) = engine(FakeClient(replies()), UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false,
            maxDailyCloseness = 0.002))
        val ev = e.evolution
        val before = ev.bond()
        talk(e, day, personal = true)
        clock.time = at(day.plusDays(1), 3)
        ev.updateBond(day)
        val rise = ev.bond().level() - before.level()
        assertTrue(rise <= 0.002 + 1e-9, "the user's cap wins, got $rise")
        assertTrue(rise > 0.0)
    }

    @Test fun nonFiniteUserCapFallsBackToBehaviour() {
        val (e, clock) = engine(FakeClient(replies()), UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false,
            maxDailyCloseness = Double.NaN))
        val ev = e.evolution
        val before = ev.bond()
        talk(e, day, personal = true)
        clock.time = at(day.plusDays(1), 3)
        ev.updateBond(day)
        val rise = ev.bond().level() - before.level()
        assertTrue(rise <= e.behaviour().evolution.maxDailyGain + 1e-9)
        assertTrue(rise > 0.0)
    }

    @Test fun decayIsNotCapped() {
        val (e, clock) = engine(FakeClient(replies()), UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false,
            maxDailyCloseness = 0.0))
        val ev = e.evolution
        val before = ev.bond()
        talk(e, day, personal = false)
        var d = day.plusDays(1)
        repeat(10) { clock.time = at(d.plusDays(1), 3); ev.updateBond(d); d = d.plusDays(1) }
        val after = ev.bond()
        assertTrue(after.warmth < before.warmth, "decay still happens with a zero cap")
        assertTrue(after.playfulness < before.playfulness)
    }

    @Test fun aHandEditInTheStudioCanBeUndone() {
        val (e, _) = engine(FakeClient(replies()))
        val before = e.character()
        val after = before.copy(city = "Mumbai")
        e.saveCharacter(after)
        e.evolution.recordStudioEdit(before, after)
        val cs = e.evolution.history().first()
        assertEquals(listOf("city changed"), cs.lines)
        e.evolution.undo(cs.id)
        assertEquals("Pune", e.character().city)
    }

    @Test fun aCityMoveReachesRoutinePastSamplesLoopsAndProfileAndUndoesTogether() = runTest {
        val moved = """[{"days":"Mon,Tue,Wed,Thu,Fri","start":"09:00","end":"18:00","what":"at the studio","where":"Studio Kiln, Mumbai","phone":"nearby","kind":"work"},{"days":"Mon,Tue,Wed,Thu,Fri,Sat,Sun","start":"23:00","end":"07:00","what":"asleep","phone":"asleep","kind":"sleep"}]"""
        val movedEscaped = moved.replace("\"", "\\\"")
        val client = FakeClient(replies { sys, user ->
            if (!sys.contains("may no longer fit")) null
            else {
                val effects = Regex("""(\d+)\. \[(\w+)]""").findAll(user).joinToString(",") { m ->
                    val n = m.groupValues[1]; val kind = m.groupValues[2]
                    when (kind) {
                        "profile" -> """{"n":$n,"what":"It was written about Pune","options":[{"label":"Leave it; it will show Out of date","action":"keep"}]}"""
                        "routine" -> """{"n":$n,"what":"The routine is set in Pune","options":[{"label":"Move it to Mumbai","action":"replace","new_text":"$movedEscaped"},{"label":"Keep","action":"keep"}]}"""
                        "shaping" -> """{"n":$n,"what":"The past event is about Pune","options":[{"label":"Rewrite it","action":"replace","new_text":"Moved to Mumbai for college"},{"label":"Keep","action":"keep"}]}"""
                        "sample" -> """{"n":$n,"what":"A sample line mentions Pune","options":[{"label":"Rewrite the line","action":"replace","new_text":"mumbai traffic is the worst"},{"label":"Keep","action":"keep"}]}"""
                        "loop" -> """{"n":$n,"what":"The loop is about a Pune flat","options":[{"label":"Rewrite it","action":"replace","new_text":"pay the Mumbai flat deposit"},{"label":"Keep","action":"keep"}]}"""
                        else -> """{"n":$n,"what":"It mentions Pune","options":[{"label":"Keep","action":"keep"}]}"""
                    }
                }
                """{"effects":[$effects]}"""
            }
        })
        val (e, clock) = engine(client)
        // Everything it has says Pune: a routine block, a past event, a sample line, a loop and a drafted profile.
        e.life.records.saveRoutine(Routine(listOf(
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "09:00", end = "18:00", what = "at the studio",
                where = "Studio Kiln, Pune", phone = "nearby", kind = "work"),
            RoutineBlock(start = "23:00", end = "07:00", what = "asleep", phone = "asleep", kind = "sleep"))))
        e.shaping.save(ShapingEvent("se1", title = "The college move", whatHappened = "Moved to Pune for college",
            effectNow = "Keeps old friends close"))
        val base = e.character()
        e.saveCharacter(base.copy(samples = "[banter] lol no\npune traffic is the worst", profileText = "Riya is a designer in Pune.",
            profileSource = e.profileDraft.sourceHash(base)))
        val loop = e.loops.add("user", "pay the Pune flat deposit", "event", "tomorrow", now = clock.now())
        assertFalse(e.profileOutOfDate(e.character()), "a fresh draft is up to date")

        val edits = mapOf("city" to "Mumbai")
        val found = e.evolution.affected(e.character(), edits)
        assertEquals(setOf("routine", "shaping", "sample", "loop", "profile"), found.map { it.first }.toSet())
        val draft = assertNotNull(e.evolution.draftFromEdits(edits))
        assertEquals(setOf("routine", "shaping", "sample", "loop", "profile"), draft.effects.map { it.target }.toSet())
        draft.effects.forEach { e.evolution.choose(draft.id, it.id, 0) }
        val change = assertNotNull(e.evolution.applyDraft(draft.id))

        assertEquals("Mumbai", e.character().city)
        assertEquals("Studio Kiln, Mumbai", e.life.records.routine()!!.blocks.single { it.kind == "work" }.where)
        assertEquals("Moved to Mumbai for college", e.shaping.get("se1")!!.whatHappened)
        assertEquals("Keeps old friends close", e.shaping.get("se1")!!.effectNow, "the rest of the event is kept")
        assertEquals("[banter] lol no\nmumbai traffic is the worst", e.character().samples)
        assertEquals("pay the Mumbai flat deposit", e.loops.get(loop.id)!!.what)
        assertEquals("Riya is a designer in Pune.", e.character().profileText, "the profile is never rewritten")
        assertTrue(e.profileOutOfDate(e.character()), "the edit marks the profile out of date")

        assertTrue(e.evolution.undo(change.id))
        assertEquals("Pune", e.character().city)
        assertEquals("Studio Kiln, Pune", e.life.records.routine()!!.blocks.single { it.kind == "work" }.where)
        assertEquals("Moved to Pune for college", e.shaping.get("se1")!!.whatHappened)
        assertEquals("[banter] lol no\npune traffic is the worst", e.character().samples)
        assertEquals("pay the Pune flat deposit", e.loops.get(loop.id)!!.what)
        assertFalse(e.profileOutOfDate(e.character()), "undo makes the profile up to date again")
    }

    @Test fun removingAnEffectCancelsTheLoopThroughItsOwnUpdateAndUndoReopensIt() = runTest {
        val client = FakeClient(replies { sys, user ->
            if (!sys.contains("may no longer fit")) null
            else {
                val effects = Regex("""(\d+)\. \[(\w+)]""").findAll(user).joinToString(",") { m ->
                    val n = m.groupValues[1]; val kind = m.groupValues[2]
                    when (kind) {
                        "loop" -> """{"n":$n,"what":"The loop is about a Pune flat","options":[{"label":"Drop the loop","action":"remove"},{"label":"Keep","action":"keep"}]}"""
                        "sample" -> """{"n":$n,"what":"A sample line mentions Pune","options":[{"label":"Drop the line","action":"remove"},{"label":"Keep","action":"keep"}]}"""
                        else -> """{"n":$n,"what":"It mentions Pune","options":[{"label":"Keep","action":"keep"}]}"""
                    }
                }
                """{"effects":[$effects]}"""
            }
        })
        val (e, clock) = engine(client)
        e.saveCharacter(e.character().copy(samples = "[banter] lol no\npune traffic is the worst"))
        val loop = e.loops.add("user", "pay the Pune flat deposit", "event", "tomorrow", now = clock.now())
        val draft = assertNotNull(e.evolution.draftFromEdits(mapOf("city" to "Mumbai")))
        assertEquals(setOf("sample", "loop"), draft.effects.map { it.target }.toSet())
        draft.effects.forEach { e.evolution.choose(draft.id, it.id, 0) }
        val change = assertNotNull(e.evolution.applyDraft(draft.id))

        assertEquals("cancelled", e.loops.get(loop.id)!!.state)
        assertEquals("[banter] lol no", e.character().samples)

        assertTrue(e.evolution.undo(change.id))
        assertEquals("open", e.loops.get(loop.id)!!.state)
        assertEquals("[banter] lol no\npune traffic is the worst", e.character().samples)
    }

    @Test fun aCityMoveLeavesTheOldFestivalListAndTheNextFetchIsForTheNewCity() = runTest {
        val client = FakeClient(replies { sys, _ ->
            if (sys.contains("List the festivals")) """[{"date":"2026-11-08","name":"Diwali","note":"lamps at home"}]""" else null
        })
        val (e, _) = engine(client)
        e.life.records.saveFestivals("Pune", 2026, listOf(Festival("2026-11-08", "Diwali", "lamps on FC Road")))
        val draft = assertNotNull(e.evolution.draftFromEdits(mapOf("city" to "Mumbai")))
        assertTrue(draft.effects.isEmpty(), "festivals are keyed by city and are not an effect to confirm")
        assertNotNull(e.evolution.applyDraft(draft.id))

        assertEquals("Mumbai", e.character().city)
        assertNotNull(e.life.records.festivals("Pune", 2026), "the old city's festival list stays in place")
        assertNull(e.life.festivals(2026), "the new city has none yet, so the nightly check fetches it")
        assertTrue(e.life.writeFestivals(2026))
        assertEquals("lamps at home", e.life.festivals(2026)!!.single().note, "fetched for the city it lives in now")
    }
}
