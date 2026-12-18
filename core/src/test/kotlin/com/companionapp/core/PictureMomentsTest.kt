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
                        saved: MutableList<String> = mutableListOf(), deleted: MutableList<String> = mutableListOf()): PictureMoments {
        var n = 0
        return PictureMoments(store, clock, maker, { card }, { repoBehaviour().options },
            save = { bytes -> "kept_${++n}.jpg".also { saved += it } },
            delete = { path -> deleted += path })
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
