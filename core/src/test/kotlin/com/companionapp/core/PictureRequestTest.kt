package com.companionapp.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class PictureRequestTest {
    private val now = 1_800_000_000_000L
    private val clock = FixedClock(now)
    private val store = InMemoryStore()
    private val sent = mutableListOf<String>()
    private var disk = true
    private val card = CharacterCard(name = "Asha", age = "29", profileText = "Blue shirt and curls.",
        appearance = "Short curly hair. A scar through one eyebrow. A scar on the knee. Usually wears a blue shirt.")
    private var config = ImageGenConfig(enabled = true, models = listOf("a", "b"))
    private var onGenerate: () -> Unit = {}

    private val maker = ImageMaker(store, clock, { config }, { model, prompt, _ ->
        sent += prompt
        onGenerate()
        ImageResult(byteArrayOf(1), model, "P", 0.01, "gen-$model", 5)
    }, { null }, { listOf(EndpointInfo("P", null, null, 0, 1.0, perImageUsd = 0.01)) })

    private var files = 0
    private val moments = PictureMoments(store, clock, maker, { card }, { emptyMap() },
        save = { if (disk) "take_${++files}.jpg" else null }, delete = {},
        people = { listOf("Meenakshi", "Mina", "Minnie") })

    private fun ok(o: ImageSanitiser.Outcome) = assertIs<ImageSanitiser.Outcome.Ok>(o)

    @Test fun oneOffChoicesShapeThisRequestAndNotTheSavedLook() = runTest {
        val details = PicturePrompt.details(card, emptyMap())
        val choices = PictureChoices(leaveOut = setOf("A scar on the knee"), outfit = "a red T-shirt")
        assertTrue("A scar on the knee" in details, details.toString())
        val preview = ok(moments.promptFor("this morning", choices))
        assertTrue("red T-shirt" in preview.prompt && "eyebrow" in preview.prompt, preview.prompt)
        assertFalse("knee" in preview.prompt || "blue" in preview.prompt, preview.prompt)
        assertTrue(sent.isEmpty(), "previewing choices makes no provider calls")
        moments.make("chat_1", preview, asked = true)
        assertEquals(listOf(preview.prompt, preview.prompt), sent)
        val usual = ok(moments.promptFor("this morning")).prompt
        assertTrue("blue shirt" in usual && "knee" in usual, usual)
        val afterKeepStop = PicturePrompt.clearAfterRun(choices, keptAny = true)
        assertEquals(PictureChoices(), afterKeepStop)
        val nextPreview = ok(moments.promptFor("this morning", afterKeepStop)).prompt
        assertTrue("blue shirt" in nextPreview && "knee" in nextPreview, nextPreview)
        assertFalse("red T-shirt" in nextPreview, nextPreview)
        assertEquals(choices, PicturePrompt.clearAfterRun(choices, keptAny = false))
    }

    @Test fun aOneOffChangeStillHasToPassTheAdultAndContentRules() {
        assertIs<ImageSanitiser.Outcome.Refused>(moments.promptFor("tonight", PictureChoices(outfit = "lingerie")))
    }

    @Test fun formerNamesAndNicknamesNeverReachAPicture() {
        val prompt = ok(moments.promptFor("lunch with Mina, Minnie and Meenakshi")).prompt
        assertFalse("Mina" in prompt || "Minnie" in prompt || "Meenakshi" in prompt, prompt)
    }

    @Test fun aFailedSaveIsSavedAgainWithoutMakingItAgain() = runTest {
        disk = false
        val first = moments.make("chat_2", "tonight", asked = true)
        assertEquals(PictureMoments.UNSAVED, moments.failureNotice(first))
        assertEquals(0, maker.sentToday(true))
        assertEquals(2, sent.size)
        assertEquals("chat_2", moments.unsavedChat())
        disk = true
        val again = moments.make("chat_2", "tonight", asked = true)
        assertNull(moments.failureNotice(again))
        assertNull(moments.unsavedChat())
        assertEquals(2, sent.size, "nothing was generated again")
        assertEquals(2, PictureTakes.load(store, "chat_2").size)
        assertEquals(1, maker.sentToday(true))
    }

    @Test fun switchingPicturesOffStopsTheSecondTake() = runTest {
        onGenerate = { config = config.copy(enabled = false) }
        moments.make("chat_3", "tonight", asked = true)
        assertEquals(1, sent.size)
    }

    @Test fun eachTakeReservesItsOwnSpend() = runTest {
        val ledger = SpendLedger(store, { 0.06 }, clock)
        var calls = 0
        val capped = ImageMaker(store, clock, { config }, { model, _, _ ->
            val quote = CostEntry(at = now, job = "image_gen", model = model, provider = null, promptTokens = 0,
                completionTokens = 0, cachedTokens = 0, costUsd = 0.05, latencyMs = 0, ok = false)
            ledger.charge(quote, { r: ImageResult -> Charge(quote.copy(costUsd = 0.04), true, r.generationId) }) {
                calls++
                ImageResult(byteArrayOf(1), model, "P", 0.04, "g$calls", 5)
            }
        }, { null }, { listOf(EndpointInfo("P", null, null, 0, 1.0, perImageUsd = 0.01)) })
        val picture = capped.make("prompt", asked = true)
        assertEquals(1, calls, "the second take doesn't fit what is left")
        assertEquals(1, picture.usable.size)
    }

    @Test fun forgettingAFindAlsoDropsWhatWasWaitingToUseIt() {
        val settings = UserSettings()
        val b = repoBehaviour()
        val engine = CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { settings }, clock),
            { b }, { settings }, clock, Random(1))
        engine.scout.saveFind(Find("f1", "https://example.org/map", "Old railway map", gist = "A map.", foundAt = now))
        val opening = Opening("o1", "2027-01-15", now + 1, now + 2, "find", "maps", "shared find",
            listOf("look https://example.org/map"), 0.5, now)
        engine.outreach.saveOpening(opening)
        val gone = assertNotNull(engine.forgetFind("f1"))
        assertTrue(engine.scout.finds().isEmpty() && engine.outreach.pending().isEmpty())
        engine.undoForgetFind(gone)
        assertEquals(listOf("o1"), engine.outreach.pending().map { it.id })
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun tappingSaveTwiceKeepsOnePictureAndPaysForNothing() = runTest {
        val gate = CompletableDeferred<Unit>()
        val slow = PictureMoments(store, clock, maker, { card }, { emptyMap() },
            save = { if (!disk) null else { gate.await(); "slow_${++files}.jpg" } }, delete = {})
        disk = false
        slow.make("chat_3", "tonight", asked = true)
        disk = true
        val paid = sent.size
        val taps = List(2) { async { slow.saveWaiting("chat_3") } }
        runCurrent()
        gate.complete(Unit)
        assertEquals(listOf(true, false), taps.awaitAll())
        assertEquals(paid, sent.size)
        assertEquals(1, maker.sentToday(true))
        assertEquals(2, files, "each take is written once")
    }

    private fun images(): CompanionImages {
        val b = repoBehaviour()
        val s = UserSettings()
        val e = CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { s }, clock), { b }, { s }, clock, Random(1))
        return CompanionImages(e)
    }

    @Test fun stagedFailedSaveRecoversAcrossProcessRestartWithoutRegeneration() = runTest {
        val original = images().add("orig.jpg")
        assertNotNull(original)
        val stagedFiles = mutableMapOf<String, ByteArray>()
        fun newMoments() = PictureMoments(
            store, clock, maker, { card }, { emptyMap() },
            save = { if (disk) "take_${++files}.jpg" else null },
            delete = {},
            stage = { id, index, _, bytes ->
                val path = "stage_${id}_$index.bin"
                stagedFiles[path] = bytes
                path
            },
            readStaged = { path -> stagedFiles[path] },
            deleteStaged = { path -> stagedFiles.remove(path) },
        )

        disk = false
        val moments1 = newMoments()
        val first = moments1.make("chat_10", "tonight", asked = true)
        assertEquals(PictureMoments.UNSAVED, moments1.failureNotice(first))
        assertEquals(2, sent.size)
        assertEquals(0, maker.sentToday(true))
        assertEquals(2, stagedFiles.size)
        assertEquals(listOf("orig.jpg"), images().all().map { it.path })

        // Simulate process death by constructing a fresh PictureMoments over the same store and staged files.
        val moments2 = newMoments()
        assertEquals(2, sent.size, "reopen must trigger zero provider calls")
        assertEquals(PictureMoments.UnsavedState.LOCAL_SAVE_READY, moments2.unsavedState("chat_10"))
        assertEquals("chat_10", moments2.unsavedChat())

        disk = true
        assertTrue(moments2.saveWaiting("chat_10"))
        assertEquals(2, sent.size, "local recovery must not regenerate")
        assertEquals(2, PictureTakes.load(store, "chat_10").size)
        assertTrue(stagedFiles.isEmpty(), "staged bytes are cleaned up after save")
        assertTrue(store.kvKeys(PictureMoments.KEY_UNSAVED).isEmpty())
        assertEquals(1, maker.sentToday(true))
        assertEquals(listOf("orig.jpg"), images().all().map { it.path })
    }

    @Test fun unstagedFailedSaveShowsUnavailableAfterRestartWithoutRegeneration() = runTest {
        val original = images().add("orig.jpg")
        assertNotNull(original)
        fun newMoments() = PictureMoments(
            store, clock, maker, { card }, { emptyMap() },
            save = { if (disk) "take_${++files}.jpg" else null },
            delete = {},
            stage = { _, _, _, _ -> null },
            readStaged = { null },
            deleteStaged = {},
        )

        disk = false
        val moments1 = newMoments()
        val first = moments1.make("chat_11", "tonight", asked = true)
        assertEquals(PictureMoments.UNSAVED, moments1.failureNotice(first))
        assertEquals(2, sent.size)

        val moments2 = newMoments()
        assertEquals(PictureMoments.UnsavedState.UNAVAILABLE, moments2.unsavedState("chat_11"))
        assertNull(moments2.unsavedChat())
        assertTrue(moments2.hasUnavailableChat())
        assertFalse(moments2.saveWaiting("chat_11"))
        assertEquals(2, sent.size, "no automatic paid regeneration after lost bytes")
        assertEquals(listOf("orig.jpg"), images().all().map { it.path })
    }
}
