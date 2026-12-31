package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** B06.4: a saved nonblank reply pin is tried alone, even when the pool or provider would substitute. */
class PinIsolationTest {
    private val start = 1_800_000_000_000L

    private fun router(replyModel: String?, tries: MutableList<String>, fail: Boolean): Router {
        val client = object : OpenRouterClient({ "k" }) {
            override suspend fun chat(model: String, messages: List<ChatMessage>, maxTokens: Int, temperature: Double,
                                      policy: ProviderPolicy, reasoning: JsonObject?): LlmResult {
                tries += model
                if (fail) throw LlmException("down", 503)
                return LlmResult("ok", model, "Fake", 1, 1, 0, 0.0, 1)
            }
        }
        val b = repoBehaviour(pool = true)
        return Router(client, InMemoryStore(), { b }, { UserSettings(replyModel = replyModel) }, FixedClock(start))
    }

    @Test fun pinnedReplyDoesNotFallbackToOtherModelsWhenProviderFails() = runTest {
        val tried = mutableListOf<String>()
        val r = router("x/pinned", tried, fail = true)
        assertFailsWith<LlmException> { r.call("compose", listOf(ChatMessage("user", "hi"))) }
        assertEquals(listOf("x/pinned"), tried)
    }

    @Test fun pinnedReplyIsTheModelThatAnswersOnSuccess() = runTest {
        val tried = mutableListOf<String>()
        val result = router("x/pinned", tried, fail = false).call("compose", listOf(ChatMessage("user", "hi")))
        assertEquals("x/pinned", result.model)
        assertEquals(listOf("x/pinned"), tried)
    }
}
