package com.companionapp.core

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Round 2, item 6: two takes per picture, the $0.05 hard stop, the allowance and the sanitiser. */
class ImageGenTest {
    private val start = 1_800_000_000_000L
    private val cfg = ImageGenConfig(enabled = true, models = listOf("meta/muse-image-2", "black-forest-labs/flux-3-1-image"))
    private val listed = listOf(EndpointInfo("P", null, null, 0, 1.0, perImageUsd = 0.01))

    private fun maker(store: Store = InMemoryStore(), clock: FixedClock = FixedClock(start), c: ImageGenConfig = cfg,
                      prices: suspend (String) -> List<EndpointInfo> = { listed },
                      cost: (String) -> Double? = { 0.01 }, made: MutableList<String> = mutableListOf()) =
        ImageMaker(store, clock, { c }, { model, _, _ ->
            made += model
            ImageResult(byteArrayOf(1, 2, 3), model, "P", cost(model), "gen-$model", 5)
        }, { null }, prices)

    @Test fun everyPictureComesAsTwoTakesOneFromEachModel() = runTest {
        val made = mutableListOf<String>()
        val p = maker(made = made).make("A photo of one adult.")
        assertEquals(listOf("meta/muse-image-2", "black-forest-labs/flux-3-1-image"), made)
        assertEquals(2, p.usable.size)
        assertNull(p.stopNotice)
    }

    @Test fun anImageOverTheLimitStopsEverythingWithANotice() = runTest {
        val store = InMemoryStore()
        val made = mutableListOf<String>()
        val m = maker(store, made = made, cost = { if (it.startsWith("meta")) 0.07 else 0.01 })
        val p = m.make("x")
        assertEquals(listOf("meta/muse-image-2"), made, "the second take isn't made once the first is over")
        assertEquals(1, p.usable.size, "the picture that was made is kept")
        assertEquals("Picture making stopped: the last picture cost $0.07, over your $0.05 limit.", p.stopNotice)
        assertNotNull(m.stop())
        assertFalse(m.maySendUnasked())
        val again = m.make("y")
        assertTrue(again.takes.isEmpty())
        assertEquals(p.stopNotice, again.notTried)
        m.resume()
        assertNull(m.stop())
    }

    @Test fun aCostNobodyCanConfirmCountsAsOver() = runTest {
        val m = maker(cost = { null })
        val p = m.make("x")
        assertNotNull(p.stopNotice)
        assertTrue("no cost OpenRouter could confirm" in p.stopNotice!!)
    }

    @Test fun aListedPriceOverTheLimitOrUnknownMeansNoCall() = runTest {
        val made = mutableListOf<String>()
        val dear = maker(made = made, prices = { m -> if (m.startsWith("meta")) listOf(EndpointInfo("P", null, null, 0, 1.0, perImageUsd = 0.08)) else listed })
        val p = dear.make("x")
        assertEquals(listOf("black-forest-labs/flux-3-1-image"), made, "only the model within the limit is called")
        assertEquals(1, p.usable.size)
        assertNull(p.stopNotice)
        val unknown = maker(prices = { throw IllegalStateException("offline") })
        assertTrue(unknown.make("x").usable.isEmpty(), "no listed price ever seen: no call")
    }

    @Test fun theLastKnownPriceIsUsedWhenTheListCantBeRead() = runTest {
        val store = InMemoryStore()
        val clock = FixedClock(start)
        var offline = false
        val m = maker(store, clock, prices = { if (offline) throw IllegalStateException("offline") else listed })
        m.make("x")
        offline = true
        clock.advance(2 * 86_400_000L)
        assertEquals(2, m.make("y").usable.size)
    }

    @Test fun theAllowanceIsTwoToFourAndAskedPicturesDontUseIt() = runTest {
        val store = InMemoryStore()
        val clock = FixedClock(start)
        val m = maker(store, clock)
        repeat(30) { d ->
            val n = maker(InMemoryStore(), FixedClock(start + d * 86_400_000L)).allowanceToday()
            assertTrue(n in 2..4)
        }
        val allowed = m.allowanceToday()
        repeat(allowed) { m.make("x") }
        assertFalse(m.maySendUnasked())
        assertTrue(m.mayMakeAsked())
        m.make("asked", asked = true)
        assertEquals(1, m.sentToday(true))
        assertEquals(allowed, m.sentToday(false))
        clock.advance(86_400_000L)
        assertTrue(m.maySendUnasked(), "a new day, a new allowance")
    }

    @Test fun theProfileSetMovesNeitherDailyCounter() = runTest {
        val store = InMemoryStore()
        val clock = FixedClock(start)
        val m = maker(store, clock)
        val profile = m.make("profile prompt", asked = true, counted = false)
        assertEquals(2, profile.usable.size)
        assertEquals(0, m.sentToday(true), "the profile set does not count toward the ten asked pictures")
        assertEquals(0, m.sentToday(false))
        m.make("chat prompt", asked = true)
        assertEquals(1, m.sentToday(true), "a counted asked make still increments the asked counter")
        assertEquals(0, m.sentToday(false))
        m.make("outreach prompt", asked = false)
        assertEquals(1, m.sentToday(true))
        assertEquals(1, m.sentToday(false), "a counted unasked make still increments the unasked counter")
    }

    @Test fun offMeansOff() = runTest {
        val p = maker(c = cfg.copy(enabled = false)).make("x")
        assertTrue(p.takes.isEmpty())
        assertFalse(repoBehaviour().models.images.enabled, "stays off until the picture screens ship")
        assertEquals(0.05, repoBehaviour().models.images.maxUsdPerImage)
        assertEquals(2, repoBehaviour().models.images.takes)
    }

    @Test fun theSanitiserKeepsPicturesAdultAndPlain() {
        assertIs<ImageSanitiser.Outcome.Refused>(ImageSanitiser.clean("A photo", age = ""))
        assertIs<ImageSanitiser.Outcome.Refused>(ImageSanitiser.clean("A photo", age = "17"))
        assertIs<ImageSanitiser.Outcome.Refused>(ImageSanitiser.clean("A photo with her kids at the park", age = "34"))
        assertIs<ImageSanitiser.Outcome.Refused>(ImageSanitiser.clean("A nude photo", age = "34"))
        val ok = assertIs<ImageSanitiser.Outcome.Ok>(ImageSanitiser.clean(
            "Asha at the beach in a bikini , holding a knife to cut fruit with Gaurav", age = "about 29", names = listOf("Asha", "Gaurav")))
        assertFalse("Asha" in ok.prompt || "Gaurav" in ok.prompt || "knife" in ok.prompt || "bikini" in ok.prompt)
        assertTrue("swimwear" in ok.prompt)
        assertFalse(" ," in ok.prompt)
        val long = ImageSanitiser.clean((1..300).joinToString(" ") { "word" }, age = "30")
        assertEquals(ImageSanitiser.MAX_WORDS, assertIs<ImageSanitiser.Outcome.Ok>(long).prompt.split(' ').size)
        // "kidding" or "skidded" aren't "kid".
        assertIs<ImageSanitiser.Outcome.Ok>(ImageSanitiser.clean("Laughing, clearly kidding around", age = "30"))
    }

    @Test fun thePromptIsLooksThenSceneThenStyle() {
        val p = ImagePrompt.build("Tall, short dark hair.", "At a bakery counter at dawn.")
        assertTrue(p.indexOf("Looks:") < p.indexOf("Scene:") && p.indexOf("Scene:") < p.indexOf("Style:"))
    }

    @Test fun theImagesCallAsksForBytesAndCarriesTheLimitWithoutZdr() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"id":"gen-1","model":"meta/muse-image-2","provider":"Meta","data":[{"b64_json":"AQID"}],"usage":{"cost":0.01}}"""))
        server.start()
        val client = OpenRouterClient({ "test-key" }, server.url("/api/v1").toString().trimEnd('/'))
        val r = client.generateImage("meta/muse-image-2", "A photo", resolution = "1K", quality = "low", maxUsdPerImage = 0.05)
        assertEquals(3, r.bytes.size)
        assertEquals(0.01, r.costUsd)
        assertEquals("gen-1", r.generationId)
        val req = server.takeRequest()
        assertEquals("/api/v1/images", req.path)
        val body = req.body.readUtf8()
        assertTrue(""""response_format":"b64_json"""" in body, body)
        assertTrue(""""max_price":{"image":0.05}""" in body, body)
        assertFalse("zdr" in body, "pictures are the one job without zero retention, as he accepted")
        server.shutdown()
    }

    @Test fun aBlankResolutionOrQualityIsLeftOutOfTheImageBody() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"data":[{"b64_json":"AQID"}]}"""))
        server.enqueue(MockResponse().setBody("""{"data":[{"b64_json":"AQID"}]}"""))
        server.start()
        val client = OpenRouterClient({ "test-key" }, server.url("/api/v1").toString().trimEnd('/'))
        client.generateImage("meta/muse-image-2", "A photo", resolution = "", quality = "   ", maxUsdPerImage = 0.05)
        val blank = server.takeRequest().body.readUtf8()
        assertFalse(""""resolution"""" in blank, blank)
        assertFalse(""""quality"""" in blank, blank)
        client.generateImage("meta/muse-image-2", "A photo", resolution = "1K", quality = "low", maxUsdPerImage = 0.05)
        val given = server.takeRequest().body.readUtf8()
        assertTrue(""""resolution":"1K"""" in given, given)
        assertTrue(""""quality":"low"""" in given, given)
        server.shutdown()
    }

    @Test fun routerLogsEachImageAgainstTheCap() = runTest {
        val store = InMemoryStore()
        val client = object : OpenRouterClient({ "k" }) {
            override suspend fun generateImage(model: String, prompt: String, references: List<String>, resolution: String?,
                                               quality: String?, maxUsdPerImage: Double?) =
                ImageResult(byteArrayOf(1), model, "P", null, "g", 3)
        }
        val r = Router(client, store, { repoBehaviour() }, { UserSettings() }, FixedClock(start))
        r.generateImage("meta/muse-image-2", "A photo", emptyList(), cfg)
        assertEquals(0.05, r.spentToday(), 1e-9, "an unconfirmed cost is counted at the limit")
    }
}
