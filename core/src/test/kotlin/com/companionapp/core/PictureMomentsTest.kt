package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Step B8: when a picture is made, what its prompt carries, and keeping one of its takes. */
class PictureMomentsTest {
    private val start = 1_800_000_000_000L
    private val clock = FixedClock(start)
    private val cfg = ImageGenConfig(enabled = true, models = listOf("meta/muse-image-2", "black-forest-labs/flux-3-1-image"))

    private fun maker(store: Store = InMemoryStore(), c: ImageGenConfig = cfg,
                      made: MutableList<String> = mutableListOf()): ImageMaker =
        ImageMaker(store, clock, { c }, { model, _, _ ->
            made += model
            ImageResult(byteArrayOf(1, 2, 3), model, "P", 0.01, "gen-$model", 5)
        }, { null }, { listOf(EndpointInfo("P", null, null, 0, 1.0, perImageUsd = 0.01)) })

    private fun moments(store: InMemoryStore = InMemoryStore(), maker: ImageMaker = maker(store),
                        card: CharacterCard = CharacterCard(name = "Asha", userName = "G", age = "29",
                            appearance = "Tall, short dark hair.", work = "A secret job",
                            personality = "A secret personality"),
                        saved: MutableList<String> = mutableListOf(), deleted: MutableList<String> = mutableListOf(),
                        people: () -> List<String> = { emptyList() }): PictureMoments {
        var n = 0
        return PictureMoments(store, clock, maker, { card }, { repoBehaviour().options },
            save = { bytes -> "kept_${++n}.jpg".also { saved += it } },
            delete = { path -> deleted += path }, people = people)
    }

    @Test fun decideMakesWhileUnderTheLimit() {
        assertEquals(PictureMoments.Decision.Make, moments().decide(askedToday = 3, askAfter = 10, pendingAsk = false, userMessage = "send one"))
    }

    @Test fun decideAsksAfterTheTenth() {
        assertEquals(PictureMoments.Decision.AskFirst, moments().decide(askedToday = 10, askAfter = 10, pendingAsk = false, userMessage = "send one"))
    }

    @Test fun pendingAskMakesOnAnythingButARefusal() {
        val m = moments()
        assertIs<PictureMoments.Decision.Make>(m.decide(10, 10, pendingAsk = true, userMessage = "yeah go on"))
        assertIs<PictureMoments.Decision.Nothing>(m.decide(10, 10, pendingAsk = true, userMessage = "no"))
        assertIs<PictureMoments.Decision.Nothing>(m.decide(10, 10, pendingAsk = true, userMessage = "  Not now "))
    }

    @Test fun pendingAskAnswersAreSortedThreeWays() {
        val m = moments()
        assertEquals(PictureMoments.Answer.YES, m.answerTo("yes please"))
        assertEquals(PictureMoments.Answer.YES, m.answerTo("Sure, go on."))
        assertEquals(PictureMoments.Answer.YES, m.answerTo("ok"))
        assertEquals(PictureMoments.Answer.NO, m.answerTo("no thanks"))
        assertEquals(PictureMoments.Answer.NO, m.answerTo("No."))
        assertEquals(PictureMoments.Answer.NO, m.answerTo("nah, maybe tomorrow"))
        assertEquals(PictureMoments.Answer.OTHER, m.answerTo("guess who got the job"))
    }

    @Test fun aClearYesMakesAndEverythingElseClearsTheAsk() {
        val m = moments()
        assertEquals(PictureMoments.Decision.Make, m.decide(10, 10, pendingAsk = true, userMessage = "yes please"))
        assertEquals(PictureMoments.Decision.Make, m.decide(10, 10, pendingAsk = true, userMessage = "sure, go on"))
        assertEquals(PictureMoments.Decision.Make, m.decide(10, 10, pendingAsk = true, userMessage = "ok"))
        assertEquals(PictureMoments.Decision.Nothing, m.decide(10, 10, pendingAsk = true, userMessage = "no thanks"))
        assertEquals(PictureMoments.Decision.Nothing, m.decide(10, 10, pendingAsk = true, userMessage = "No."))
        assertEquals(PictureMoments.Decision.Nothing, m.decide(10, 10, pendingAsk = true, userMessage = "guess who got the job"))
    }

    @Test fun aPendingAskEndsAtTheEndOfTheDay() {
        val store = InMemoryStore()
        val m = moments(store = store)
        val today = "2027-01-15"
        val yesterday = "2027-01-14"
        store.put("image.ask_pending", yesterday)
        assertFalse(m.pendingAskToday(today))
        assertNull(store.get("image.ask_pending"), "an ask from an earlier day is cleared")
        store.put("image.ask_pending", today)
        assertTrue(m.pendingAskToday(today))
        assertEquals(today, store.get("image.ask_pending"), "today's ask stays")
    }

    @Test fun theFivePictureOutcomesGiveTheRightLine() {
        val m = moments()
        val make = m.plan(enabled = true, stopped = false, askedToday = 3, askAfter = 10,
            pendingAsk = false, requested = true, userMessage = "send one")
        assertEquals(PictureMoments.Plan.MAKE, make)
        assertEquals("A picture of you is going out just after this reply. You can mention it naturally, but don't promise anything else.",
            m.replyLine(make))

        val askFirst = m.plan(enabled = true, stopped = false, askedToday = 10, askAfter = 10,
            pendingAsk = false, requested = true, userMessage = "send one")
        assertEquals(PictureMoments.Plan.ASK_FIRST, askFirst)
        assertEquals("You'll ask whether they want one more picture after this reply (that's ten today). Don't promise a picture yet.",
            m.replyLine(askFirst))

        val off = m.plan(enabled = false, stopped = false, askedToday = 3, askAfter = 10,
            pendingAsk = false, requested = true, userMessage = "send one")
        assertEquals(PictureMoments.Plan.OFF, off)
        assertEquals("No picture will follow: picture making is off. Don't promise one.", m.replyLine(off))

        val stopped = m.plan(enabled = true, stopped = true, askedToday = 3, askAfter = 10,
            pendingAsk = false, requested = true, userMessage = "send one")
        assertEquals(PictureMoments.Plan.STOPPED, stopped)
        assertEquals("No picture will follow: picture making stopped over the cost limit. Don't promise one.",
            m.replyLine(stopped))

        val atLimit = m.plan(enabled = true, stopped = false, askedToday = 10, askAfter = 10,
            pendingAsk = true, requested = false, userMessage = "no thanks")
        assertEquals(PictureMoments.Plan.AT_LIMIT, atLimit)
        assertEquals("No picture will follow: today's pictures are used up. Don't promise one.", m.replyLine(atLimit))

        assertEquals(PictureMoments.Plan.NONE, m.plan(enabled = true, stopped = false, askedToday = 3, askAfter = 10,
            pendingAsk = false, requested = false, userMessage = "hello"))
        assertNull(m.replyLine(PictureMoments.Plan.NONE))
    }

    @Test fun aCrisisExchangeNeverPlansAPicture() {
        val m = moments()
        // Even a pending ask answered "ok", or a read that flagged a picture, plans nothing in a crisis.
        assertEquals(PictureMoments.Plan.NONE, m.plan(enabled = true, stopped = false, askedToday = 3, askAfter = 10,
            pendingAsk = true, requested = true, userMessage = "ok", crisis = true))
        assertEquals(PictureMoments.Plan.NONE, m.plan(enabled = true, stopped = false, askedToday = 10, askAfter = 10,
            pendingAsk = false, requested = true, userMessage = "send one", crisis = true))
        assertNull(m.replyLine(m.plan(enabled = true, stopped = false, askedToday = 3, askAfter = 10,
            pendingAsk = true, requested = true, userMessage = "please", crisis = true)))
    }

    @Test fun afterAReplyARetryOrACrisisNeverMakesAPicture() {
        val m = moments()
        fun after(crisis: Boolean = false, replay: Boolean = false) = m.afterReply(enabled = true, stopped = false,
            askedToday = 3, askAfter = 10, pendingAsk = false, requested = true, userMessage = "send one",
            crisis = crisis, replay = replay)
        assertEquals(PictureMoments.Plan.MAKE, after(), "an ordinary request still makes one")
        assertEquals(PictureMoments.Plan.NONE, after(replay = true), "a retried exchange makes none")
        assertEquals(PictureMoments.Plan.NONE, after(crisis = true), "a crisis exchange makes none")
    }

    @Test fun afterAReplyAYesToThePendingAskMakesOneAndACrisisNeverDoes() {
        val m = moments()
        fun after(message: String, crisis: Boolean = false) = m.afterReply(enabled = true, stopped = false,
            askedToday = 10, askAfter = 10, pendingAsk = true, requested = false, userMessage = message,
            crisis = crisis, replay = false)
        assertEquals(PictureMoments.Plan.MAKE, after("ok"), "a clear yes after the tenth picture makes one more")
        assertEquals(PictureMoments.Plan.AT_LIMIT, after("no thanks"), "a no clears the ask without a picture")
        assertEquals(PictureMoments.Plan.NONE, after("ok", crisis = true), "never in a crisis, even to a yes")
    }

    @Test fun aFailedMakeLeavesANoticeAndNoPictureMessage() = runTest {
        val store = InMemoryStore()
        val failing = ImageMaker(store, clock, { cfg }, { _, _, _ -> throw LlmException("no picture today", 500) },
            { null }, { listOf(EndpointInfo("P", null, null, 0, 1.0, perImageUsd = 0.01)) })
        val m = moments(store = store, maker = failing)
        val picture = m.make("chat_1", "at home in the evening", asked = true)
        assertTrue(picture.usable.isEmpty(), "no usable takes")
        assertTrue(PictureTakes.load(store, "chat_1").isEmpty(), "nothing to build a picture message from")
        assertEquals("Couldn't make that picture: no picture today", m.failureNotice(picture))

        // A picture with no take and no problem reads as the plain line.
        assertEquals("Couldn't make that picture.", m.failureNotice(ImagePicture(emptyList())))

        // The sanitiser's reason comes through verbatim.
        val refused = moments(store = store, card = CharacterCard(name = "Asha", userName = "G", age = "16",
            appearance = "Tall."))
        val refusal = refused.make("chat_2", "at home in the evening", asked = true)
        assertTrue(refusal.usable.isEmpty())
        assertEquals("Their age needs to read as 18 or over before pictures can be made.", refused.failureNotice(refusal))

        // ImageMaker's own reason (pictures off) comes through verbatim.
        val offMaker = maker(store = store, c = cfg.copy(enabled = false))
        val off = moments(store = store, maker = offMaker)
        val offPicture = off.make("chat_3", "at home in the evening", asked = true)
        assertEquals("Picture making is off.", off.failureNotice(offPicture))
    }

    @Test fun thePromptCarriesLooksAndASceneOnly() {
        val m = moments()
        val out = m.promptFor("at the market this morning")
        assertIs<ImageSanitiser.Outcome.Ok>(out)
        assertTrue(out.prompt.startsWith("A photo of one adult. Looks: Tall, short dark hair. Scene: at the market this morning"),
            out.prompt)
        assertFalse("secret" in out.prompt.lowercase(), "card fields beyond the look never enter a picture prompt: ${out.prompt}")
        // Names are replaced by the sanitiser: the user's and the companion's.
        val named = moments(card = CharacterCard(name = "Asha", userName = "Gopal", age = "29", appearance = "Asha looking tall, Gopal's favourite jumper"))
        val namedOut = named.promptFor("at home in the evening")
        assertIs<ImageSanitiser.Outcome.Ok>(namedOut)
        assertFalse("Asha" in namedOut.prompt, namedOut.prompt)
        assertFalse("Gopal" in namedOut.prompt, namedOut.prompt)
        assertTrue("the person" in namedOut.prompt, namedOut.prompt)
    }

    @Test fun theSceneComesFromTheirLifeAndTimeOfDayNeverChat() {
        val z = FixedClock(0)
        val store = InMemoryStore()
        store.addMessage(Message(role = Role.USER, text = "at the secret market", createdAt = z.at(LocalDate.of(2027, 1, 4), LocalTime.of(8, 0))))
        val m = PictureMoments(store, z, maker(), { CharacterCard(name = "Asha", age = "29", appearance = "Tall.") },
            { repoBehaviour().options }, save = { "p.jpg" }, delete = {})
        val d = LocalDate.of(2027, 1, 4)
        assertEquals("this morning, at work", m.sceneFor(z.at(d, LocalTime.of(8, 30)), "at work"))
        assertEquals("this afternoon, heading home", m.sceneFor(z.at(d, LocalTime.of(13, 0)), "heading home"))
        assertEquals("this evening, dinner", m.sceneFor(z.at(d, LocalTime.of(19, 0)), "dinner"))
        assertEquals("tonight, free time", m.sceneFor(z.at(d, LocalTime.of(22, 0)), null))
        assertEquals("tonight, free time", m.sceneFor(z.at(d, LocalTime.of(22, 0)), "   "))
        assertFalse("secret" in m.sceneFor(z.at(d, LocalTime.of(22, 0)), null), "chat never reaches a scene")
    }

    @Test fun thePromptIsGroundedInTheGeneratedDescriptionWithinTheLimits() {
        val profile = "Asha has hazel eyes. She teaches guitar in the evenings and bakes bread on Sundays with Priya. " +
            (1..60).joinToString(" ") { "softly" }
        val m = moments(card = CharacterCard(name = "Asha", userName = "Gopal", age = "29",
            appearance = "Tall, short dark hair.", profileText = profile, work = "A secret job"),
            people = { listOf("Priya") })
        val out = m.promptFor("at home in the evening")
        assertIs<ImageSanitiser.Outcome.Ok>(out)
        val prompt = out.prompt
        assertTrue(prompt.startsWith("A photo of one adult. Looks: Tall, short dark hair. Description: "), prompt)
        assertTrue("hazel eyes" in prompt, "the visual description grounds the picture: $prompt")
        assertFalse("teaches guitar" in prompt, "unrelated biography stays local")
        assertTrue("Scene: at home in the evening" in prompt)
        assertTrue(("Style: " + ImagePrompt.STYLE) in prompt)
        assertTrue(prompt.split(' ').size <= ImageSanitiser.MAX_WORDS, "stays inside the 120-word cap")
        assertFalse("Asha" in prompt || "Priya" in prompt || "Gopal" in prompt, "names are replaced: $prompt")
        assertFalse("secret" in prompt.lowercase(), "unrelated card fields stay out: $prompt")

        val longText = (1..80).joinToString(" ") { "trait$it" }
        val built = ImagePrompt.build("Tall.", "at home", longText)
        assertEquals(ImagePrompt.MAX_DESCRIPTION_WORDS,
            built.substringAfter("Description: ").substringBefore(" Scene:").split(' ').size,
            "the description is capped so the scene and style still fit")
    }

    @Test fun everyNameOnThePeopleListIsRemoved() {
        val m = moments(card = CharacterCard(name = "Asha", userName = "G", age = "29",
            appearance = "Priya's favourite jumper, tall."), people = { listOf("Priya") })
        val out = m.promptFor("at home in the evening")
        assertIs<ImageSanitiser.Outcome.Ok>(out)
        assertFalse("Priya" in out.prompt, out.prompt)
        assertTrue("the person" in out.prompt, out.prompt)
    }

    @Test fun aWeekOldUntouchedPictureKeepsTheFirstTake() {
        val store = InMemoryStore()
        val now = start
        val msgId = store.addMessage(Message(role = Role.COMPANION, text = "", createdAt = now - 7 * 86_400_000L,
            kind = Message.KIND_PICTURE))
        PictureTakes.save(store, msgId.toString(), listOf(StoredTake("m1", "a.jpg"), StoredTake("m2", "b.jpg")))
        val deleted = mutableListOf<String>()
        val added = mutableListOf<String>()
        val m = moments(store = store, deleted = deleted)
        m.tidyOldTakes(now, add = { path -> added += path; CompanionImage("ci1", path, now, isMain = true) })
        assertEquals(listOf("a.jpg"), added, "the first usable take is added to the ten")
        assertEquals(listOf("b.jpg"), deleted, "the other take file is deleted")
        assertEquals("a.jpg", m.keptPath(msgId.toString()), "the kept link points at the first take")
        assertTrue(PictureTakes.load(store, msgId.toString()).isEmpty(), "the record is cleared")
    }

    @Test fun youngTakesAreLeftAlone() {
        val store = InMemoryStore()
        val now = start
        val msgId = store.addMessage(Message(role = Role.COMPANION, text = "", createdAt = now,
            kind = Message.KIND_PICTURE))
        PictureTakes.save(store, msgId.toString(), listOf(StoredTake("m1", "a.jpg"), StoredTake("m2", "b.jpg")))
        PictureTakes.save(store, "profile_1", listOf(StoredTake("m1", "p.jpg")))
        val deleted = mutableListOf<String>()
        val added = mutableListOf<String>()
        val m = moments(store = store, deleted = deleted)
        m.tidyOldTakes(now, add = { path -> added += path; CompanionImage("ci1", path, now, isMain = true) })
        assertTrue(added.isEmpty(), "nothing added")
        assertTrue(deleted.isEmpty(), "nothing deleted")
        assertEquals(2, PictureTakes.load(store, msgId.toString()).size, "the young record is untouched")
        assertEquals(1, PictureTakes.load(store, "profile_1").size, "profile takes are left alone")
        assertNull(m.keptPath(msgId.toString()))
    }

    @Test fun aFullTenStillLeavesNothingDangling() {
        val store = InMemoryStore()
        val now = start
        val msgId = store.addMessage(Message(role = Role.COMPANION, text = "", createdAt = now - 8 * 86_400_000L,
            kind = Message.KIND_PICTURE))
        PictureTakes.save(store, msgId.toString(), listOf(StoredTake("m1", "a.jpg"), StoredTake("m2", "b.jpg")))
        val deleted = mutableListOf<String>()
        val m = moments(store = store, deleted = deleted)
        m.tidyOldTakes(now, add = { null })
        assertEquals(setOf("a.jpg", "b.jpg"), deleted.toSet(), "every take file is deleted")
        assertTrue(PictureTakes.load(store, msgId.toString()).isEmpty(), "the record is cleared")
        assertNull(m.keptPath(msgId.toString()))
    }

    @Test fun aKeptPictureStaysLinkedToItsMessage() = runTest {
        val store = InMemoryStore()
        val m = moments(store = store)
        assertNotNull(m.make("chat_11", "at home in the evening", asked = true))
        val takes = PictureTakes.load(store, "chat_11")
        val kept = m.keep("chat_11", 0) { path -> CompanionImage("ci1", path, start, isMain = true) }
        assertEquals(takes[0].path, kept)
        assertNull(store.get(PictureTakes.KIND_PREFIX + "chat_11"), "the takes record is cleared as before")
        assertEquals(takes[0].path, m.keptPath("chat_11"), "keep then reload shows the same file")
    }

    @Test fun deletingTheMessageLeavesNothingDangling() {
        val store = InMemoryStore()
        PictureTakes.save(store, "77", listOf(StoredTake("m1", "a.jpg"), StoredTake("m2", "b.jpg")))
        PictureTakes.saveKept(store, "77", "a.jpg")
        val deleted = mutableListOf<String>()
        PictureTakes.dropMessage(store, "77") { path -> deleted += path }
        assertEquals(listOf("b.jpg"), deleted, "only the unkept take's file is deleted")
        assertNull(store.get(PictureTakes.KIND_PREFIX + "77"))
        assertNull(store.get(PictureTakes.KEPT_PREFIX + "77"))
    }

    @Test fun makeRecordsTakesAndKeepKeepsOne() = runTest {
        val store = InMemoryStore()
        val deleted = mutableListOf<String>()
        val m = moments(store = store, deleted = deleted)
        val picture = m.make("chat_11", "at home in the evening", asked = true)
        assertNotNull(picture, "a picture was made")
        assertEquals(2, picture.usable.size, "two takes, one per model")
        val takes = PictureTakes.load(store, "chat_11")
        assertEquals(2, takes.size, "both takes are recorded under the id")
        assertEquals(listOf("meta/muse-image-2", "black-forest-labs/flux-3-1-image"), takes.map { it.model })
        assertTrue(takes.all { it.path.isNotEmpty() && it.costUsd == 0.01 })

        val added = mutableListOf<String>()
        val kept = m.keep("chat_11", 0) { path -> added += path; CompanionImage("ci1", path, start, isMain = true) }
        assertEquals(takes[0].path, kept)
        assertEquals(listOf(takes[0].path), added, "take 0's path joins the set")
        assertEquals(listOf(takes[1].path), deleted, "take 1's file is deleted")
        assertNull(store.get(PictureTakes.KIND_PREFIX + "chat_11"), "the record is cleared")

        // A full set keeps nothing and deletes every take file.
        PictureTakes.save(store, "chat_12", listOf(StoredTake("m1", "a.jpg"), StoredTake("m2", "b.jpg")))
        deleted.clear()
        val refused = moments(store = store, deleted = deleted).keep("chat_12", 0) { null }
        assertEquals(PictureMoments.FULL, refused)
        assertEquals(setOf("a.jpg", "b.jpg"), deleted.toSet())
        assertTrue(PictureTakes.load(store, "chat_12").isEmpty())
        // Missing takes read as a plain reason, never a crash.
        assertEquals(PictureMoments.GONE, m.keep("nothing_here", 0) { CompanionImage("x", it, start) })
    }
}
