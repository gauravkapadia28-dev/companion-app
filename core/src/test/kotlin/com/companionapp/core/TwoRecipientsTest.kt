package com.companionapp.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TwoRecipientsTest {
    @Test
    fun previewSendsOnlyExactSampleToTwoRecipients() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(reply("first plain reply")))
        server.enqueue(MockResponse().setBody(reply("second plain reply")))
        server.start()
        try {
            val store = InMemoryStore()
            val clock = FixedClock(1_234_567L)
            val behaviour = repoBehaviour()
            val settings = UserSettings(
                replyModel = "override/should-not-be-used",
                dailyCapUsd = 0.0,
            )
            val client = OpenRouterClient({ "sk-test" }, server.url("/api/v1").toString().trimEnd('/'))
            val router = Router(client, store, { behaviour }, { settings }, clock)
            val engine = CompanionEngine(store, router, { behaviour }, { settings }, clock)

            // Distinct fictional markers, each seeded through a real path.
            val bioMarker = "BIO_MARKER_FICTIONAL_JUNIPER_QUILL"
            val chatMarker = "CHAT_MARKER_FICTIONAL_ORBIT_LANTERN"
            val pinnedMarker = "PINNED_MEMORY_MARKER_FICTIONAL_VELVET_COMET"
            val planMarker = "PLAN_MARKER_FICTIONAL_HARBOR_ECHO"
            val sample = "exact user sample\nwith spacing"
            val models = listOf("recipient/one", "recipient/two")

            // Seed real distinct Bio on the stored character card.
            val card = engine.character().copy(
                name = "Nova",
                userName = "Ash",
                biography = "$bioMarker: grew up mapping tidal caves.",
            )
            assertTrue(engine.saveCharacter(card))

            // Seed real Chat history (user and companion bubbles).
            val userMsgId = store.addMessage(
                Message(role = Role.USER, text = "$chatMarker user line", createdAt = 100L, deliverAt = 100L, seenAt = 100L)
            )
            store.addMessage(
                Message(role = Role.COMPANION, text = "$chatMarker companion line", createdAt = 200L, deliverAt = 200L)
            )
            val historyBefore = store.messagesAfter(0)
            assertTrue(userMsgId > 0)

            // Seed a real pinned memory that is also never-forget.
            val pinnedId = store.addMemory(
                Memory(
                    kind = Memory.KIND_FACT,
                    about = "Ash",
                    text = "$pinnedMarker pinned fact",
                    createdAt = 300L,
                    updatedAt = 300L,
                    lastUsedAt = 300L,
                    pinned = true,
                    neverForget = true,
                )
            )
            assertTrue(pinnedId > 0)
            val memoriesBefore = store.memoriesIncludingPending().map { it.copy() }
            assertTrue(memoriesBefore.any { it.pinned && it.neverForget && pinnedMarker in it.text })

            // Seed a real plan record.
            val planKey = "plan-1"
            store.putRecord("plan", planKey, "{\"title\":\"$planMarker\"}")
            val plansBefore = store.records("plan")
            assertTrue(plansBefore.any { planKey == it.first && planMarker in it.second })

            // Verify every seeded marker is genuinely present before the previews.
            assertTrue(bioMarker in engine.character().biography)
            assertTrue(historyBefore.any { chatMarker in it.text })

            val before = store.messagesAfter(0)
            val costsBefore = store.recentCosts(100)
            val behaviourBefore = behaviour

            val results = models.map { model -> async { engine.preview(sample, model) } }.awaitAll()

            // Original assertions preserved; replies are matched to their observed requests.
            assertEquals(
                setOf(listOf("first plain reply"), listOf("second plain reply")),
                results.toSet(),
            )
            assertEquals(before, store.messagesAfter(0))
            assertEquals(2, server.requestCount)

            val requests = CopyOnWriteArrayList<String>()
            repeat(2) { requests.add(server.takeRequest().body.readUtf8()) }
            val capturedModels = requests.map { Json.parseToJsonElement(it).jsonObject["model"]!!.jsonPrimitive.content }
            assertEquals(models.toSet(), capturedModels.toSet())
            val replyByModel = mapOf(
                "recipient/one" to listOf("first plain reply"),
                "recipient/two" to listOf("second plain reply"),
            )
            assertEquals(
                models.map { replyByModel.getValue(it) }.toSet(),
                results.toSet(),
            )

            // Every seeded marker must be absent from both entire decoded request bodies.
            val markers = listOf(bioMarker, chatMarker, pinnedMarker, planMarker)
            requests.forEach { body ->
                markers.forEach { marker ->
                    assertFalse(marker in body, "request body leaked marker: $marker")
                }
            }

            // Every seeded marker must be absent from the reply diagnostics output too.
            val diagnostics = results.flatten().joinToString("\n")
            markers.forEach { marker ->
                assertFalse(marker in diagnostics, "reply diagnostics leaked marker: $marker")
            }

            // Each request carries exactly the single exact user sample and nothing else.
            requests.forEach { body ->
                val messages = Json.parseToJsonElement(body).jsonObject["messages"]!!.jsonArray
                assertEquals(1, messages.size)
                val message = messages.single().jsonObject
                assertEquals("user", message["role"]!!.jsonPrimitive.content)
                assertEquals(sample, message["content"]!!.jsonPrimitive.content)
                assertFalse(message.containsKey("image_url"))
            }

            // No change to history, learning, plans and selection.
            assertEquals(before, store.messagesAfter(0))
            assertEquals(historyBefore, store.messagesAfter(0))
            assertEquals(
                memoriesBefore,
                store.memoriesIncludingPending().map { it.copy() },
            )
            assertEquals(plansBefore, store.records("plan"))
            assertEquals(behaviourBefore, behaviour)
            assertEquals(models.toSet(), capturedModels.toSet())
            assertTrue(store.message(userMsgId) != null, "seeded user message must still exist")

            // Zero-cost success: preview must not spend budget or retry another model.
            // Denial itself is covered by PreviewRefusalTest.
            assertEquals(costsBefore, store.recentCosts(100))
            assertEquals(0.0, store.costSince(0L))
            assertEquals(2, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    private fun reply(text: String): String =
        """{"model":"mock/model","choices":[{"message":{"role":"assistant","content":"$text"}}]}"""
}
