package com.companionapp.core

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FakeWeb(var results: (String) -> List<WebResult> = { emptyList() }, var pages: (String) -> WebPage? = { null }) : WebSearch {
    override val name = "fake-web"
    override val pricePerRequest = 0.001
    val queries = mutableListOf<String>()
    val fetched = mutableListOf<String>()
    override suspend fun search(query: String, count: Int): List<WebResult> { queries += query; return results(query) }
    override suspend fun fetch(url: String): WebPage? { fetched += url; return pages(url) }
}

class ScoutTest {
    private val zc = FixedClock(0)
    private val day = LocalDate.of(2026, 12, 14)
    private fun at(h: Int, m: Int = 0) = zc.at(day, LocalTime.of(h, m))

    private val longPage = "Bakers are trying a stiffer starter kept cold, which they say gives a milder sour. ".repeat(5) +
        "\n![loaf](https://bread.example/img/loaf.jpg)\nMore text."

    private fun replies(queries: String): (String, List<ChatMessage>) -> String = { _, msgs ->
        val sys = msgs.first().content
        when {
            sys.contains("looks up on the web today") -> queries
            sys.contains("came across these pages") -> """{"finds":[{"n":1,"keep":true,"gist":"Bakers are keeping a stiffer starter cold for a milder sour.","why_for_you":"you bake","topic":"sourdough starters","shareable":true}]}"""
            sys.contains("You check festival dates") -> """{"festivals":[{"name":"Diwali","date":"2027-10-29","confident":true},{"name":"Holi","date":"2027-03-30","confident":false}]}"""
            sys.contains("Describe a photo") -> "A red road bike leaning on a wall, with a new bell on the handlebar."
            sys.contains("You read the newest") -> """{"wants":"chat","mood":"fine","tone":"light","situation":"banter","matters":1,"topics":[],"query":"","needs_reply":true,"sincere_ai_question":false,"crisis":false,"note":""}"""
            sys.contains("check a draft text message") -> """{"ok":true}"""
            else -> """{"move":"reply","bubbles":["oh nice","look https://bread.example/starter and https://made.up/fake"]}"""
        }
    }

    private fun engine(client: OpenRouterClient, web: WebSearch?, settings: UserSettings = UserSettings(slipOneIn = 0.0, pacing = false)):
        Pair<CompanionEngine, FixedClock> {
        val store = InMemoryStore()
        val clock = FixedClock(at(10))
        val b = repoBehaviour()
        val router = Router(client, store, { b }, { settings }, clock)
        val e = CompanionEngine(store, router, { b }, { settings }, clock, Random(5))
        e.saveCharacter(CharacterCard(name = "Riya", userName = "Arjun", city = "Pune", work = "designer",
            interests = "sourdough baking, trail running, old Hindi film songs"))
        e.web = { web }
        store.addMemory(Memory(kind = Memory.KIND_PERSON, about = "Meera", text = "Arjun's sister Meera is moving to Bangalore",
            createdAt = clock.now()))
        return e to clock
    }

    private fun bakingWeb() = FakeWeb(
        results = { q -> listOf(WebResult("Cold starters", "https://bread.example/starter", "snip", "sum", "Bread Example", null, null, 2.1, 2),
            WebResult("Junk", "https://junk.example/x", "", "", null, null, null, 0.2, 0)) },
        pages = { u -> WebPage(u, "Cold starters", longPage) },
    )

    @Test fun behaviourHasScout() {
        val b = repoBehaviour()
        assertEquals(2, b.scout.everyDays)
        listOf("scout_queries", "scout_digest", "festival_check", "vision").forEach { assertNotNull(b.models.jobs[it], it) }
        assertTrue(b.prompt("compose_situation").contains("{{finds}}"))
        assertTrue(b.prompt("outreach_write").contains("{{finds}}"))
    }

    @Test fun searchesOnlyItsInterestsAndKeepsWhatItRead() = runTest {
        val client = FakeClient(replies("""{"queries":["cold sourdough starter techniques","Meera flats in Bangalore","Arjun interview tips"]}"""))
        val web = bakingWeb()
        val (e, _) = engine(client, web)
        val report = e.scout.run()
        assertEquals(listOf("cold sourdough starter techniques"), web.queries, "anything naming him or his people never left the phone")
        assertEquals(2, report.blocked.size)
        assertEquals(listOf("https://bread.example/starter"), web.fetched, "only the good result was opened")
        val finds = e.scout.finds()
        assertEquals(1, finds.size)
        assertEquals("https://bread.example/img/loaf.jpg", finds.single().image)
        assertTrue(finds.single().gist.contains("stiffer starter"))
        // The digest is the only model call that sees what it knows he likes; the query call sees only its own interests.
        val queryCall = client.calls.first { it.second.first().content.contains("looks up on the web") }.second.last().content
        assertFalse(queryCall.contains("Arjun"))
        assertFalse(queryCall.contains("Meera"))
        // Each request is in the cost log at the service's price.
        val costs = e.store.recentCosts(20).filter { it.model == "fake-web" }
        assertEquals(2, costs.size)
        assertEquals(0.002, costs.sumOf { it.costUsd }, 1e-9)
    }

    @Test fun cityStaysOutUnlessAllowed() {
        val (e, _) = engine(FakeClient(replies("{}")), FakeWeb())
        assertEquals("pune", e.scout.blockedBy("weekend markets in Pune"))
        assertNull(e.scout.blockedBy("weekend trail running tips"))
        assertNotNull(e.scout.blockedBy("call +91 98200 12345"))
    }

    @Test fun pickedOnlyInterestsReachScoutQueriesThroughTheResolver() = runTest {
        val b = repoBehaviour()
        val item = b.options.getValue("interests").options.first { it.part != "depth" && !it.legacy && it.text.isNotBlank() }
        val store = InMemoryStore()
        val clock = FixedClock(at(10))
        val client = FakeClient(replies("{\"queries\":[\"${item.text.replace("\"", "")}\"]}"))
        val settings = UserSettings(slipOneIn = 0.0, pacing = false)
        val e = CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock, Random(5))
        e.saveCharacter(CharacterCard(name = "Riya", userName = "Arjun", city = "Pune", interests = "",
            picks = mapOf("interests" to listOf(item.id))))
        val web = FakeWeb()
        e.web = { web }
        val report = e.scout.run()
        val queryCall = client.calls.first { it.second.first().content.contains("looks up on the web") }.second.last().content
        assertTrue(queryCall.contains(item.text.trim()), "the picked-only interest resolves into the scout prompt: $queryCall")
        assertTrue(queryCall.contains(item.id).not(), "the prompt carries the resolved assertion, not the raw option id")
    }

    @Test fun dailyBudgetStopsRequests() = runTest {
        val client = FakeClient(replies("""{"queries":["cold sourdough starter techniques","trail shoes for wet rock"]}"""))
        val web = bakingWeb()
        val (e, _) = engine(client, web, UserSettings(slipOneIn = 0.0, pacing = false, webRequestsPerDay = 1))
        e.scout.run()
        assertEquals(1, web.queries.size)
        assertTrue(web.fetched.isEmpty())
        assertEquals(1, e.scout.usedToday())
    }

    @Test fun offOrNoKeyMeansNoSearch() = runTest {
        val (e, _) = engine(FakeClient(replies("""{"queries":["x"]}""")), null)
        assertFalse(e.scout.available())
        assertEquals(0, e.scout.run().searched)
        val (e2, _) = engine(FakeClient(replies("""{"queries":["x"]}""")), FakeWeb(), UserSettings(web = false))
        assertFalse(e2.scout.due())
    }

    @Test fun itNeverSendsALinkItMadeUp() = runTest {
        val client = FakeClient(replies("""{"queries":["cold sourdough starter techniques"]}"""))
        val (e, clock) = engine(client, bakingWeb())
        e.scout.run()
        e.receiveUserMessage("what are you up to")
        clock.time += 1000
        e.runDueExchange()
        val sent = e.store.recentMessages(10).filter { it.role == Role.COMPANION }.joinToString(" ") { it.text }
        assertTrue(sent.contains("https://bread.example/starter"))
        assertFalse(sent.contains("made.up"))
        assertNotNull(e.scout.finds().single().sharedAt, "the find is marked as sent")
        // Compose saw the find.
        val compose = client.calls.last { it.second.first().content.contains("LINKS AND PHOTOS") }.second.last().content
        assertTrue(compose.contains("Bakers are keeping"))
    }

    @Test fun linksYouSentMayComeBack() {
        val (e, _) = engine(FakeClient(replies("{}")), FakeWeb())
        e.receiveUserMessage("look at this https://you.example/thing")
        val out = e.scout.guardLinks(listOf("haha https://you.example/thing", "https://nope.example/z"))
        assertEquals(listOf("haha https://you.example/thing"), out)
    }

    @Test fun aPhotoIsLookedAtOnceAndDescribed() = runTest {
        val client = FakeClient(replies("{}"))
        val (e, clock) = engine(client, null)
        e.imageBytes = { byteArrayOf(1, 2, 3) }
        e.receiveUserImage("/images/1.jpg", "new bell!!")
        clock.time += 1000
        e.runDueExchange()
        val vision = client.calls.filter { it.second.any { m -> m.imageDataUrl != null } }
        assertEquals(1, vision.size)
        assertTrue(vision.single().second.last().imageDataUrl!!.startsWith("data:image/jpeg;base64,"))
        val compose = client.calls.last { it.second.first().content.contains("LINKS AND PHOTOS") }.second.last().content
        assertTrue(compose.contains("(sent a photo: A red road bike"), compose)
        assertTrue(compose.contains("new bell!!"))
        val msg = e.store.recentMessages(10).first { it.kind == Message.KIND_IMAGE }
        assertEquals("/images/1.jpg", e.imagePath(msg.id))
        // Later transcripts reuse the description without another look.
        e.receiveUserMessage("anyway")
        clock.time += 1000
        e.runDueExchange()
        assertEquals(1, client.calls.count { it.second.any { m -> m.imageDataUrl != null } })
    }

    @Test fun aLinkYouSendIsPreviewedFromThePhone() = runTest {
        val client = FakeClient(replies("{}"))
        val (e, clock) = engine(client, null)
        var asked = 0
        e.linkPreview = { u -> asked++; LinkPreview(u, "Ten trail runs near Pune", "Routes for every level", "Trails Mag") }
        e.receiveUserMessage("we should do one of these https://trails.example/ten")
        clock.time += 1000
        e.runDueExchange()
        val compose = client.calls.last { it.second.first().content.contains("LINKS AND PHOTOS") }.second.last().content
        assertTrue(compose.contains("(link: Ten trail runs near Pune - Routes for every level)"), compose)
        assertEquals(1, asked)
    }

    @Test fun festivalDatesAreCorrectedOnlyWhenSure() = runTest {
        val client = FakeClient(replies("{}"))
        val (e, _) = engine(client, FakeWeb(results = { q -> listOf(WebResult("$q", "https://cal.example/$q", "snip", "falls on", null, null, null, 2.0, 1)) }))
        e.life.records.saveFestivals(e.character().city, 2027, listOf(Festival("2027-11-08", "Diwali"), Festival("2027-03-22", "Holi")))
        val r = e.scout.checkFestivals(2027)
        assertTrue(r.contains("corrected 1"), r)
        val f = e.life.festivals(2027)!!
        assertEquals("2027-10-29", f.first { it.name == "Diwali" }.date)
        assertEquals("2027-03-22", f.first { it.name == "Holi" }.date)
        assertEquals("already checked", e.scout.checkFestivals(2027))
    }

    @Test fun deepSeekWebTalksToTheApi() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"results":[{"title":"T","url":"https://a.example/1","snippet":"s","summary":"sum","site_name":"A","rerank_score":2.3,"authority":3},{"title":"bad","url":"ftp://x"}]}"""))
        server.enqueue(MockResponse().setBody("""{"title":"Page","content":"# Page\nhello"}"""))
        server.enqueue(MockResponse().setResponseCode(404).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"bad key"}}"""))
        server.start()
        val web = DeepSeekWeb({ "sk-test" }, server.url("/v1/tools").toString().trimEnd('/'))
        val rs = web.search("trail shoes", 5)
        assertEquals(1, rs.size)
        assertEquals(2.3, rs.single().score)
        val req = server.takeRequest()
        assertEquals("/v1/tools/search", req.path)
        assertEquals("Bearer sk-test", req.getHeader("Authorization"))
        assertTrue(req.body.readUtf8().contains("\"query\":\"trail shoes\""))
        assertEquals("Page", web.fetch("https://a.example/1")!!.title)
        assertNull(web.fetch("https://a.example/2"))
        val err = assertFailsWith<WebException> { web.search("x", 1) }
        assertEquals(401, err.status)
        server.shutdown()
    }

    @Test fun linkPreviewReadsTheCard() {
        val html = """<html><head><title>Fallback</title><meta property="og:title" content="Ten trail runs &amp; more">
            <meta name="description" content="Routes for every level"><meta property="og:image" content="/img/a.jpg"></head></html>"""
        val p = LinkPreviewer.parse("https://www.trails.example/ten", html)
        assertEquals("Ten trail runs & more", p.title)
        assertEquals("Routes for every level", p.description)
        assertEquals("https://www.trails.example/img/a.jpg", p.image)
        assertEquals("trails.example", p.site)
        assertEquals(listOf("https://x.example/a"), LinkPreviewer.urlsIn("see https://x.example/a."))
    }
}
