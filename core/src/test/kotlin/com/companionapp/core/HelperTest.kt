package com.companionapp.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "A review that survives a change", from the technical plan, plus what a request may contain. */
class HelperTest {
    private val clock = FixedClock(1_800_000_000_000L)
    private val behaviour = repoBehaviour()
    private var failWrites = false
    private val memory = InMemoryStore()
    private val store = object : Store by memory {
        override fun put(key: String, value: String?) {
            if (failWrites && key.startsWith(HelperReviews.KEY_PREFIX)) error("disk full")
            memory.put(key, value)
        }
    }
    private var answer = """{"rows":[]}"""
    private val client = FakeClient { _, _ -> answer }
    private val engine = CompanionEngine(store, Router(client, store, { behaviour }, { UserSettings() }, clock),
        { behaviour }, { UserSettings() }, clock, Random(3))

    private fun reviews(person: String = "p1") = HelperReviews(store, person, engine::helpCatalogue, clock::now)

    private val bio = "Mina studies accounting. On Fridays she works at Oak Leaf from 5 pm until 9 pm. She keeps a pressed leaf."
    private val hours = RoutineDraft(Routine(), WeekLinks())

    /** Two jobs labelled Bookshop, and a Borrowed bookmarks field under each of two fields named after them. */
    private fun mina(text: String = bio): HelpProfile {
        var card = CharacterCard(name = "Mina", relationship = "", biography = text, week = WeekPlan(listOf(
            WeekActivity("act_1", WeekKinds.JOB, "Bookshop", "Oak Leaf"), WeekActivity("act_2", WeekKinds.JOB, "Bookshop", "Campus"))))
        card = ProfileDetails.addField(card, "pf1", "Oak Leaf", topic = "WEEK")
        card = ProfileDetails.addField(card, "pf2", "Campus", topic = "WEEK")
        card = ProfileDetails.addField(card, "pf3", "Borrowed bookmarks", parentId = "pf1")
        card = ProfileDetails.addField(card, "pf4", "Borrowed bookmarks", parentId = "pf2")
        return HelpProfile(ProfileDetails.add(card, "pe1", "Copper key", fieldId = "pf3"), hours)
    }

    private fun row(place: String, text: String = "", quote: String = "", ref: String = "", needs: String = "", act: String = "add", more: String = "") =
        """{"ref":"$ref","place":"$place","do":"$act","text":"$text","quote":"$quote","needs":[${if (needs.isEmpty()) "" else "\"$needs\""}]$more}"""

    private val organise = HelpAsk(HelpAction.ORGANISE, source = HelpSpots.BIO)
    private val fillWeek = HelpAsk(HelpAction.FILL, topics = setOf("WEEK"))
    private val friday = ""","days":"Fri","start":"17:00","end":"21:00""""
    private val fridayQuote = "On Fridays she works at Oak Leaf from 5 pm until 9 pm"

    private suspend fun HelperReviews.ask(ask: HelpAsk, p: HelpProfile, vararg rows: String): HelpOutcome {
        answer = """Here you go {"rows":[${rows.joinToString(",")}]}"""
        val built = assertIs<HelpBuild.Ready>(engine.helpRequest(this, ask, p))
        return engine.askHelper(this, built.request) { p }
    }

    private fun HelperReviews.at(p: HelpProfile, value: String) = check(p).first { it.row.shown == value }
    private fun HelpProfile.card(f: (CharacterCard) -> CharacterCard) = copy(card = f(card))
    private fun HelpProfile.bio(text: String) = card { it.copy(biography = text) }

    // ---- the request ----

    @Test fun thePreviewIsExactlyWhatIsSentAndHoldsNoConversation() = runTest {
        store.addMessage(Message(role = Role.USER, text = "my interview is on Thursday", createdAt = 1))
        store.addMemory(Memory(text = "Has an interview on Thursday", createdAt = 1))
        store.addSummary(Summary(period = "day", start = 0, end = 1, text = "Talked about the interview", createdAt = 1))
        val r = reviews()
        val p = mina()
        val request = assertIs<HelpBuild.Ready>(engine.helpRequest(r, organise, p)).request
        assertTrue(client.calls.isEmpty(), "a preview sends nothing")
        assertEquals(HelpOutcome.Ready(0), engine.askHelper(r, request) { p })
        val sent = client.calls.single().second
        assertEquals(request.messages, sent)
        val text = sent.joinToString("\n") { it.content }
        request.parts.forEach { assertTrue(it.text in text, it.title) }
        assertFalse("interview" in text)
        assertTrue(bio in text && "field:pf4 | Career and student life › Campus › Borrowed bookmarks" in text)
        assertTrue("{{" !in text)
    }

    @Test fun aDraftThatChangedAfterThePreviewIsShownAgainInsteadOfSent() = runTest {
        val r = reviews()
        val request = assertIs<HelpBuild.Ready>(engine.helpRequest(r, organise, mina())).request
        assertIs<HelpOutcome.Changed>(engine.askHelper(r, request) { mina("Mina studies law.") })
        assertTrue(client.calls.isEmpty())
        assertFalse(r.working)
    }

    @Test fun theWholeTextIsReadOrNothingIsSent() {
        val end = "Correction, she never worked at Oak Leaf."
        val long = mina((1..480).joinToString(" ") { "word$it" } + ". " + end)
        assertTrue(end in assertIs<HelpBuild.Ready>(engine.helpRequest(reviews(), organise, long)).request.messages.last().content)
        val tooLong = (1..2_001).joinToString(" ") { "w$it" }
        val over = assertIs<HelpBuild.TooLong>(engine.helpRequest(reviews(), organise, mina(tooLong)))
        assertEquals(2_001, over.words)
        assertTrue(tooLong.substring(0, over.readTo).endsWith("w2000"))
    }

    @Test fun fillingGapsLeavesFilledAnswersAloneAndListsCollapsedAndCustomPlaces() = runTest {
        val r = reviews()
        val p = mina().card { it.copy(work = "Two bookshops") }
        val spots = assertIs<HelpBuild.Ready>(engine.helpRequest(r, fillWeek, p)).request.spots.map { it.id }
        assertFalse("answer:work" in spots || HelpSpots.BIO in spots)
        assertTrue(spots.containsAll(listOf("field:pf3", "field:pf4", "question:act_1:job_commute", "question:act_2:job_commute")), "$spots")
        r.ask(fillWeek, p, row("answer:work", "One bookshop"), row("question:act_2:job_commute", "Cycles in"))
        assertEquals(listOf("Cycles in"), r.rows.map { it.value })
        assertTrue(r.rows.single().isIdea)
    }

    @Test fun invalidRowsAreLeftOutAndTheRestStay() = runTest {
        val r = reviews()
        r.ask(organise, mina(),
            row("activities", "Accounting", "studies accounting", more = ""","kind":"study""""),
            row("activities", "Pilot", "flies planes", more = ""","kind":"job""""),
            row("answer:city", "Delhi", "nothing like this"),
            row("nowhere", "x", "studies accounting"),
            row("field:pf4", "y".repeat(5_000), "a pressed leaf"),
            row("hours:act_1", quote = fridayQuote, more = ""","days":"Someday","start":"17:00","end":"21:00""""),
            row("hours:new", quote = "On Fridays", needs = "missing", more = friday))
        assertEquals(listOf("Accounting"), r.rows.map { it.value })
        val visits = mina("She visits Delhi and visited Oak Leaf.")
        val s = reviews("p2")
        s.ask(organise, visits, row("answer:city", "Delhi", "visits Delhi"),
            row("activities", "Shop assistant", "visited Oak Leaf", more = ""","kind":"job""""))
        assertTrue(s.rows.isEmpty(), "a visit isn't a home or a job")
        answer = "I can't help with that"
        val built = assertIs<HelpBuild.Ready>(engine.helpRequest(s, organise, visits)).request
        assertEquals(HelpOutcome.Unreadable, engine.askHelper(s, built) { visits })
    }

    // ---- the table ----

    @Test fun aCorrectionAtTheEndIsShownWithTheJobAndHoldsWhatDependsOnIt() = runTest {
        val p = mina("On Fridays she works at Oak Leaf from 5 pm until 9 pm. She works at Campus on Mondays. Correction, she never worked at Oak Leaf.")
        val r = reviews()
        r.ask(organise, p,
            row("activity:act_1", quote = "Correction, she never worked at Oak Leaf", act = "remove"),
            row("hours:act_1", quote = fridayQuote, more = friday),
            row("hours:act_2", quote = "She works at Campus on Mondays", more = ""","days":"Mon","start":"09:00","end":"12:00""""))
        val byPlace = r.check(p).associateBy { it.row.spot.id }
        assertNull(byPlace.getValue("activity:act_1").held)
        assertEquals("Correction, she never worked at Oak Leaf.", byPlace.getValue("hours:act_1").conflict)
        assertNull(byPlace.getValue("hours:act_2").held, "Campus is untouched")
        val done = r.accept(p, r.rows.map { it.id }) {}
        assertEquals(listOf("act_2"), done.profile.card.week!!.activities.map { it.id })
        assertEquals(listOf("Mon"), done.profile.hours!!.routine.blocks.map { it.days })
        assertTrue(r.rows.isEmpty())
    }

    @Test fun anotherDayAsksWhetherBothApply() = runTest {
        val p = mina("$fridayQuote. She works Thursdays.")
        val r = reviews()
        r.ask(organise, p, row("hours:act_1", quote = fridayQuote, more = friday))
        val asked = r.check(p).single()
        assertEquals("She works Thursdays.", asked.conflict)
        assertTrue(r.accept(p, listOf(asked.row.id)) {}.accepted.isEmpty())
        r.settle(asked.row.id, asked.conflict!!)
        assertNull(r.check(p).single().held)
    }

    @Test fun aClassWaitsForItsCourseAndAnEditedIdeaStaysPending() = runTest {
        var r = reviews()
        var p = mina()
        r.ask(organise, p,
            row("activities", "Accounting", "studies accounting", ref = "c", more = ""","kind":"study""""),
            row("hours:new", quote = "studies accounting", needs = "c", more = ""","days":"Tue","start":"10:00","end":"12:00""""))
        r.ask(HelpAsk(HelpAction.IDEAS, places = setOf("field:pf4")), p, row("field:pf4", "Bus ticket"))
        val (course, hoursRow, idea) = r.rows
        r.edit(idea.id, "Tram ticket from 1998")
        r.pick(idea.id, false)
        val alone = r.accept(p, listOf(hoursRow.id)) {}
        assertTrue(alone.accepted.isEmpty())
        assertEquals(listOf(course.id), r.check(p).first { it.row.id == hoursRow.id }.missing)

        p = r.accept(p, listOf(course.id)) {}.profile
        assertEquals(listOf("Bookshop", "Bookshop", "Accounting"), p.card.week!!.activities.map { it.title })
        r = reviews() // a restart
        assertEquals(listOf("Tram ticket from 1998"), r.rows.filter { it.edited && !it.picked }.map { it.value })
        assertNull(r.check(p).first { it.row.id == hoursRow.id }.held)
        assertTrue(r.accept(p, listOf(course.id)) { error("nothing to save") }.accepted.isEmpty(), "accepted once")
        p = r.accept(p, listOf(hoursRow.id)) {}.profile
        assertEquals(listOf("Tue"), WeekRoutine.refs("act_3", p.hours!!.routine, p.hours!!.links).map { it.block.days })
    }

    @Test fun leavingTheCourseOutHoldsItsClassUntilOneIsChosen() = runTest {
        val r = reviews()
        val p = mina()
        r.ask(organise, p,
            row("activities", "Accounting", "studies accounting", ref = "c", more = ""","kind":"study""""),
            row("hours:new", quote = "studies accounting", needs = "c", more = friday))
        r.dismiss(r.rows.first().id)
        assertEquals("Choose what this belongs to.", r.check(p).single().held)
        r.link(r.rows.single().id, "act_2", p)
        assertNull(r.check(p).single().held)
    }

    @Test fun anEquivalentLeafIsSuppressedAndADistinctOneIsStillOffered() = runTest {
        val r = reviews()
        val before = mina()
        val now = before.card { ProfileDetails.add(it, "pe2", "Pressed leaf", fieldId = "pf3") }
        val request = assertIs<HelpBuild.Ready>(engine.helpRequest(r, fillWeek, before)).request
        r.begin(request, before)
        r.edited(now)
        val answer = """{"rows":[${row("field:pf3", "A pressed leaf from an atlas")},${row("field:pf3", "Bus ticket")},${row("field:pf4", "A pressed leaf")}]}"""
        assertEquals(HelpOutcome.Ready(2), r.receive(request.id, answer, now))
        assertEquals(listOf("field:pf3" to "Bus ticket", "field:pf4" to "A pressed leaf"), r.rows.map { it.spot.id to it.value })
        assertEquals("Already there.", r.dropped.single().reason)
        val done = r.accept(now, r.rows.map { it.id }) {}
        assertEquals(listOf("Copper key", "Pressed leaf", "Bus ticket"), ProfileDetails.contents(done.profile.card, "pf3").entries.map { it.text })
    }

    @Test fun changingATargetAndPuttingItBackRetiresItsRow() = runTest {
        val p = mina().card { it.copy(home = "A flat") }
        val ask = HelpAsk(HelpAction.IDEAS, places = setOf("answer:home", "answer:city"))
        val rows = arrayOf(row("answer:home", "A houseboat", act = "replace"), row("answer:city", "Pune"))
        for (whileWaiting in listOf(true, false)) for (edit in listOf<(CharacterCard) -> CharacterCard>(
            { it.copy(home = "") }, { it.copy(picks = mapOf("home" to listOf("x"))) })) {
            val r = reviews("p-$whileWaiting-${edit.hashCode()}")
            if (whileWaiting) {
                val request = assertIs<HelpBuild.Ready>(engine.helpRequest(r, ask, p)).request
                r.begin(request, p)
                r.edited(p.card(edit)); r.edited(p)
                r.receive(request.id, """{"rows":[${rows.joinToString(",")}]}""", p)
            } else {
                r.ask(ask, p, *rows)
                r.edited(p.card(edit)); r.edited(p)
            }
            assertEquals(listOf("Pune"), r.rows.map { it.value }, "an unrelated edit leaves the other row")
            assertEquals("A houseboat", r.dropped.single().row.value)
        }
    }

    @Test fun aTopicLeftAloneIsHonouredEverywhereUntilItIsLifted() = runTest {
        val p = mina("She lives in Delhi now.")
        val r = reviews()
        val request = assertIs<HelpBuild.Ready>(engine.helpRequest(r, organise, p)).request
        r.begin(request, p)
        r.leaveAlone(Entry.Topic.HOME)
        r.askAbout(Entry.Topic.HOME)
        r.receive(request.id, """{"rows":[${row("answer:city", "Delhi", "lives in Delhi")}]}""", p)
        assertTrue(r.rows.isEmpty(), "lifting it again doesn't let the old answer in")
        r.leaveAlone(Entry.Topic.HOME)
        val again = reviews()
        for (ask in listOf(organise, HelpAsk(HelpAction.FILL), HelpAsk(HelpAction.FIX, question = "She moved")))
            assertTrue(assertIs<HelpBuild.Ready>(engine.helpRequest(again, ask, p)).request.spots.none { it.topic == "HOME" })
        assertIs<HelpBuild.Nothing>(engine.helpRequest(again, HelpAsk(HelpAction.FILL, topics = setOf("HOME")), p))
        again.askAbout(Entry.Topic.HOME)
        assertIs<HelpBuild.Ready>(engine.helpRequest(again, HelpAsk(HelpAction.FILL, topics = setOf("HOME")), p))
    }

    @Test fun rowsFollowAnIdThroughARenameAndNeverMoveToALookalike() = runTest {
        val r = reviews()
        val p = mina()
        r.ask(fillWeek, p, row("field:pf4", "Bus ticket"), row("question:act_2:job_commute", "Cycles in"))
        val renamed = p.card { c -> ProfileDetails.renameField(c, "pf2", "University shop").let { it.copy(week = WeekEdit.rename(it.week!!, "act_2", "Uni books", "")) } }
        assertEquals("Career and student life › University shop › Borrowed bookmarks", r.at(renamed, "Bus ticket").path)
        assertEquals("Career and student life › Uni books › How they get there", r.at(renamed, "Cycles in").path)
        val replaced = renamed.card { c ->
            val gone = WeekEdit.removalPreview(c.week!!, "act_2").plan
            ProfileDetails.removeField(c, "pf2").copy(week = WeekEdit.addActivity(gone, WeekKinds.JOB, "Bookshop", "Campus").first)
        }
        assertTrue(r.check(replaced).isEmpty())
        assertEquals(2, r.dropped.size)
    }

    @Test fun aCorrectedBioBlocksTheShiftAndForgettingAMemoryRemovesItsWarning() = runTest {
        val r = reviews()
        val p = mina()
        r.ask(organise, p, row("hours:act_1", quote = fridayQuote, more = friday),
            row("activities", "Accounting", "studies accounting", more = ""","kind":"study""""))
        val shift = r.rows.first()
        val practise = Memory(id = 7, text = "They agreed to practise at 8 on Friday", createdAt = 0)
        assertEquals(listOf(7L), r.check(p, listOf(practise)).first().clashes.map { it.memoryId })
        assertTrue(r.check(p, emptyList()).all { it.clashes.isEmpty() })
        assertFalse("practise" in store.get(HelperReviews.KEY_PREFIX + "p1")!!)

        val corrected = p.bio("$bio Correction, she never worked at Oak Leaf.")
        val done = r.accept(corrected, r.rows.map { it.id }) {}
        assertEquals(1, done.accepted.size)
        assertEquals("Something else you wrote may say otherwise.", done.left.getValue(shift.id))
        r.edited(p.bio("Mina studies accounting."))
        r.edited(p)
        assertTrue(r.rows.isEmpty(), "its passage went, so putting it back doesn't revive the row")
    }

    // ---- decisions ----

    @Test fun aDismissedSuggestionStaysAwayInOtherWordsUnlessAskedFor() = runTest {
        val r = reviews()
        val p = mina()
        r.ask(fillWeek, p, row("field:pf4", "A pressed leaf from an atlas"))
        r.dismiss(r.rows.single().id)
        val rows = arrayOf(row("field:pf4", "Pressed leaf found in an old atlas"), row("field:pf3", "Pressed leaf in an atlas"))
        r.ask(fillWeek, p, *rows)
        assertEquals(listOf("field:pf3"), r.rows.map { it.spot.id }, "the other shop's leaf is its own suggestion")
        r.ask(fillWeek.copy(evenDismissed = true), p, *rows)
        assertEquals(setOf("field:pf3", "field:pf4"), r.rows.map { it.spot.id }.toSet())
    }

    @Test fun organisingNeverRecreatesADeletedDetail() = runTest {
        val kept = "She keeps a pressed leaf."
        val start = bio.indexOf(kept)
        val made = mina().card { ProfileDetails.add(it, "pe2", "Pressed leaf from Oak Leaf", fieldId = "pf4",
            passage = BioPassages.capture(it.biography, start, start + kept.length)) }
        val p = made.card { ProfileDetails.delete(it, "pe2") }
        val r = reviews()
        r.ask(organise, p, row("field:pf4", "Leaves", "keeps a pressed leaf"), row("answer:interests", "A pressed leaf from Oak Leaf", "a pressed leaf"),
            row("activities", "Accounting", "studies accounting", more = ""","kind":"study""""))
        assertEquals(listOf("Accounting"), r.rows.map { it.value })
        val reloaded = lenientJson.decodeFromString(CharacterCard.serializer(), lenientJson.encodeToString(CharacterCard.serializer(), p.card))
        assertEquals(listOf("pe2"), reloaded.profileRemoved.map { it.id })
        assertFalse("Pressed leaf from Oak Leaf" in CardExport.toV2(p.card), "a shared card doesn't carry deleted words")
        assertTrue(ProfileDetails.add(p.card, "pe9", "pressed leaf from Oak Leaf").profileRemoved.isEmpty())
    }

    @Test fun undoOfADeletedDetailTakesItsMarkerAway() {
        engine.saveCharacter(mina().card)
        val before = engine.character()
        engine.saveCharacter(ProfileDetails.delete(before, "pe1"))
        val change = engine.evolution.recordStudioEdit(before, engine.character())!!
        assertTrue(engine.evolution.undo(change))
        assertEquals(before.profileEntries, engine.character().profileEntries)
        assertTrue(engine.character().profileRemoved.isEmpty())
    }

    @Test fun aFailedSaveKeepsEveryChoiceAndNeedsNoNewRequest() = runTest {
        val r = reviews()
        val p = mina()
        r.ask(fillWeek, p, row("field:pf4", "Bus ticket"))
        val id = r.rows.single().id
        assertFailsWith<IllegalStateException> { r.accept(p, listOf(id)) { error("disk full") } }
        assertEquals(listOf(id), r.rows.map { it.id })
        assertEquals(1, reviews().rows.size)
        var saved: HelpProfile? = null
        assertEquals(listOf(id), r.accept(p, listOf(id)) { saved = it }.accepted)
        assertEquals("Bus ticket", ProfileDetails.contents(assertNotNull(saved).card, "pf4").entries.single().text)
        assertTrue(reviews().rows.isEmpty())

        val request = assertIs<HelpBuild.Ready>(engine.helpRequest(r, fillWeek, p)).request
        r.begin(request, p)
        failWrites = true
        assertEquals(HelpOutcome.NotSaved, r.receive(request.id, """{"rows":[${row("field:pf3", "Bus ticket")}]}""", p))
        failWrites = false
        assertEquals(HelpOutcome.Ready(1), r.saveAgain(p))
        assertEquals(1, client.calls.size)
    }

    @Test fun cancelledReplacedAndInterruptedRequestsChangeNothing() = runTest {
        val r = reviews()
        val p = mina()
        fun request() = assertIs<HelpBuild.Ready>(engine.helpRequest(r, fillWeek, p)).request
        val late = """{"rows":[${row("field:pf4", "Bus ticket")}]}"""
        val first = request(); r.begin(first, p); r.cancel(first.id)
        assertEquals(HelpOutcome.Ignored, r.receive(first.id, late, p))
        assertNull(r.interrupted)
        val second = request(); r.begin(second, p)
        val third = request(); r.begin(third, p)
        assertEquals(HelpOutcome.Ignored, r.receive(second.id, late, p))
        assertEquals(fillWeek, reviews().interrupted, "the question is still there after a restart")
        assertEquals(HelpOutcome.Ready(1), r.receive(third.id, late, p))
        assertNull(reviews().interrupted)

        val gate = CompletableDeferred<Unit>()
        val slow = object : OpenRouterClient({ "k" }) {
            override suspend fun chat(model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double,
                                      policy: ProviderPolicy, reasoning: kotlinx.serialization.json.JsonObject?): LlmResult { gate.await(); error("unused") }
        }
        val waiting = CompanionEngine(store, Router(slow, store, { behaviour }, { UserSettings() }, clock), { behaviour }, { UserSettings() }, clock)
        val job = async { waiting.askHelper(r, request()) { p } }
        yield()
        assertTrue(r.working)
        job.cancel(); job.join()
        assertFalse(r.working)
        assertEquals(1, r.rows.size)
    }

    @Test fun limitsHoldARowWithoutTrimmingIt() = runTest {
        val r = reviews()
        val p = mina()
        val long = (1..53).joinToString(" ") { "w$it" }
        r.ask(HelpAsk(HelpAction.IDEAS, places = setOf("answer:relationship", "answer:age", "hours:act_1")), p,
            row("answer:relationship", long), row("answer:age", "16"), row("hours:act_1", more = ""","days":"Thursdays","end":"21:00""""))
        assertEquals(listOf("Cut 3 words to add this.", "They have to be 18 or older.", "Add a start time."), r.check(p).map { it.held })
        assertEquals(long, r.rows.first().value)
        assertEquals("Thu until 21:00", r.rows.last().shown)
        r.edit(r.rows.last().id, "", HelpHours("Thu", "17:00", "21:00"))
        assertNull(r.check(p).last().held)
        assertTrue(r.rows.last().edited)
    }

    @Test fun selectedWordsAreReplacedInPlace() = runTest {
        val r = reviews()
        val p = mina()
        val at = bio.indexOf("a pressed leaf")
        val ask = HelpAsk(HelpAction.IDEAS, places = setOf(HelpSpots.BIO), source = HelpSpots.BIO, within = BioPassages.capture(bio, at, at + 14))
        r.ask(ask, p, row(HelpSpots.BIO, "a dried fern", act = "replace"))
        assertEquals("a pressed leaf", r.rows.single().old)
        val moved = p.bio("A new start. $bio")
        assertEquals("A new start. " + bio.replace("a pressed leaf", "a dried fern"), r.accept(moved, r.rows.map { it.id }) {}.profile.card.biography)
    }

    @Test fun fixTellsAMistakeFromAChange() = runTest {
        val p = mina()
        val linked = p.copy(hours = RoutinePlanner.addHours(p.card.week!!, hours, "act_1", "Fri", "17:00", "21:00", "").draft)
        val ask = HelpAsk(HelpAction.FIX, question = "She left Oak Leaf last week")
        val r = reviews()
        r.ask(ask, linked, row("activity:act_1", quote = "She left Oak Leaf last week", act = "end"),
            row("detail:pe1", "Silver key", act = "replace", more = ""","was":"before""""))
        val done = r.accept(linked, r.rows.map { it.id }) {}.profile
        assertTrue(done.card.week!!.activity("act_1")!!.past)
        assertTrue(done.hours!!.routine.blocks.isEmpty())
        assertEquals(EarlierWording("Copper key", WordingChange.PREVIOUSLY), ProfileDetails.entry(done.card, "pe1")!!.earlier.single())
        assertEquals(bio, done.card.biography)
    }

    @Test fun theEditorSavesAcceptedRowsWithItsPrivateDraft() = runTest {
        val p = mina()
        engine.saveCharacter(p.card)
        val r = reviews()
        fun open(helper: HelperReviews) = ProfileEditSession(store, "p1", engine.character(), { 0L }, { 0 }, helper)
        val session = open(r)
        r.ask(fillWeek, p, row("field:pf4", "Bus ticket"), row("answer:work", "Two shops"))
        session.edit(session.draft.card.copy(work = "One shop"))
        session.edit(session.draft.card.copy(work = ""))
        assertEquals(listOf("Bus ticket"), r.rows.map { it.value })
        assertEquals(1, session.acceptHelp(r.rows.map { it.id }).accepted.size)
        session.edit(session.draft.card.copy(city = "Pune"))
        session.leave()
        val reopened = open(reviews())
        assertEquals("Bus ticket", ProfileDetails.contents(reopened.draft.card, "pf4").entries.single().text)
        assertEquals("Pune", reopened.draft.card.city)
        assertTrue(ProfileDetails.contents(engine.character(), "pf4").entries.isEmpty(), "only Save publishes it")
        reopened.leave()
    }

    @Test fun suggestionsFollowSomeoneNewAndADiscardKeepsDecisions() = runTest {
        val r = reviews(HelperReviews.CREATING)
        val p = mina()
        r.ask(fillWeek, p, row("field:pf4", "Bus ticket"), row("field:pf3", "Tram map"))
        r.dismiss(r.rows.last().id)
        HelperReviews.moveTo(store, "new")
        val moved = reviews("new")
        assertEquals(listOf("Bus ticket"), moved.rows.map { it.value })
        moved.discard()
        moved.ask(fillWeek, p, row("field:pf3", "Tram map"), row("field:pf4", "Bus ticket"))
        assertEquals(listOf("Bus ticket"), moved.rows.map { it.value })
    }

    @Test fun leaveAloneAndPreferNotToSayStayOutOfHelperContextAndDetails() = runTest {
        val r = reviews()
        var card = mina().card.copy(
            home = "Secret attic flat above the canal",
            city = "Hidden Harbor",
            age = "29",
            preferNotToSay = listOf("age"),
        )
        card = ProfileDetails.addField(card, "pfHome", "Spare key", topic = "HOME")
        card = ProfileDetails.add(card, "peHome", "Hidden behind the fern pot", fieldId = "pfHome")
        r.leaveAlone(Entry.Topic.HOME)
        val built = assertIs<HelpBuild.Ready>(engine.helpRequest(r, fillWeek, HelpProfile(card, hours)))
        val wire = built.request.messages.joinToString("\n") { it.content }
        assertFalse("Secret attic flat" in wire, "leaveAlone topic prose leaked")
        assertFalse("Hidden Harbor" in wire, "leaveAlone city leaked")
        assertFalse("Hidden behind the fern pot" in wire, "leaveAlone saved detail leaked")
        assertFalse("29" in wire, "preferNotToSay value leaked")
        assertFalse(built.request.spots.any { it.id == "answer:age" }, "preferNotToSay field offered")
    }

    @Test fun retiringTheEditorSessionDiscardsWaitingHelperRowsWhileKeepingDecisions() = runTest {
        val p = mina()
        engine.saveCharacter(p.card)
        val r = reviews()
        val session = ProfileEditSession(store, "p1", engine.character(), { 0L }, { 0 }, r)
        r.ask(fillWeek, p, row("field:pf4", "Bus ticket"), row("field:pf3", "Tram map"))
        r.dismiss(r.rows.last().id)
        r.leaveAlone(Entry.Topic.HOME)
        session.edit(session.draft.card.copy(city = "Pune"))
        assertTrue(session.retire(engine.character()))
        val reopened = reviews()
        assertTrue(reopened.rows.isEmpty())
        assertEquals(setOf("HOME"), reopened.leaveAlone)
        reopened.ask(fillWeek, p, row("field:pf3", "Tram map"), row("field:pf4", "Bus ticket"))
        assertEquals(listOf("Bus ticket"), reopened.rows.map { it.value })
    }

    @Test fun delayedHelperResponseRetiresChangedTargetKeepsUnrelatedAndClearsRemovedMemoryClash() = runTest {
        val gate = CompletableDeferred<String>()
        val delayedClient = object : OpenRouterClient({ "k" }) {
            override suspend fun chat(
                model: String,
                messages: List<ChatMessage>,
                maxTokens: Int,
                temperature: Double,
                policy: ProviderPolicy,
                reasoning: kotlinx.serialization.json.JsonObject?,
            ): LlmResult {
                val text = gate.await()
                return LlmResult(text, model, "Mock", 1, 1, 0, 0.0, 1)
            }
        }
        val delayedEngine = CompanionEngine(store, Router(delayedClient, store, { behaviour }, { UserSettings() }, clock),
            { behaviour }, { UserSettings() }, clock, Random(7))
        val p = mina()
        val clashMem = store.addMemory(Memory(text = "Has piano practice on Fridays at 18:00", createdAt = clock.now()))
        val r = HelperReviews(store, "pDelay", delayedEngine::helpCatalogue, clock::now)
        val ask = HelpAsk(HelpAction.IDEAS, places = setOf("answer:work", "answer:city"))
        val request = assertIs<HelpBuild.Ready>(delayedEngine.helpRequest(r, ask, p)).request
        val job = async { delayedEngine.askHelper(r, request) { p } }
        yield()
        assertTrue(r.working)
        // Change target field away and back while request is in flight, and remove the clashing memory.
        val away = p.card { it.copy(work = "Temporary edit") }
        r.edited(away)
        r.edited(p)
        store.deleteMemories(listOf(clashMem))
        gate.complete("""{"rows":[${row("answer:work", "Two bookshops")},${row("answer:city", "Jaipur")}]}""")
        assertIs<HelpOutcome.Ready>(job.await())
        val reopened = HelperReviews(store, "pDelay", delayedEngine::helpCatalogue, clock::now)
        assertEquals(listOf("Jaipur"), reopened.rows.map { it.value })
        assertTrue(reopened.check(p, store.memories()).all { it.clashes.isEmpty() })
    }
}
