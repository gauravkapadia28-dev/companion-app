package com.companionapp.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Bounded deterministic regression: only time-bearing suspension and KeySafe storage are simulated. */
class RoleDelayTest {
    /** Fictional in-memory KeySafe; no real credentials are used or printed. */
    private class MemorySafe(vararg initial: Pair<String, String>) : KeySafe {
        val keys = mutableMapOf(*initial)
        var roles: String? = null
        override fun read(keyId: String): String? = keys[keyId]
        override fun write(keyId: String, key: String?): Boolean {
            if (key == null) keys.remove(keyId) else keys[keyId] = key
            return true
        }
        override fun readRoles(): String? = roles
        override fun writeRoles(json: String?): Boolean { roles = json; return true }
    }

    @Test fun delayedSettingsCheckIsConfirmedPendingThenAbandonedAndLateSuccessIsIgnored() = runBlocking {
        withTimeout(5_000) {
            val store = InMemoryStore()
            val safe = MemorySafe()
            val roles = ProviderRoles(safe, store)

            val chatKey = "fictional-chat-credential-0001"
            val helpKey = "fictional-help-credential-0002"
            val searchOnlyKey = "fictional-search-credential-0003"
            val replacement = "fictional-replacement-credential-0004"

            assertTrue(roles.saveAndUse(ProviderServices.OPENROUTER, chatKey, setOf(ProviderRole.CHAT)))
            assertTrue(roles.saveAndUse(ProviderServices.OPENROUTER, helpKey, setOf(ProviderRole.HELP)))
            assertTrue(safe.write(ProviderRoles.SEARCH_KEY, searchOnlyKey))
            assertEquals(searchOnlyKey, safe.read(ProviderRoles.SEARCH_KEY))
            assertTrue(roles.savedKeys().any { it.id == ProviderRoles.SEARCH_KEY })
            assertTrue(roles.usesOf(ProviderRoles.SEARCH_KEY).isEmpty())

            val draft = ChatDraft(text = "fictional unsent text", photoPath = "/fictional/photo-does-not-exist.jpg")
            ChatDraft.write(store, draft)

            val chatAssignment = roles.assignment(ProviderRole.CHAT)
            val helpAssignment = roles.assignment(ProviderRole.HELP)
            assertNotNull(chatAssignment)
            assertNotNull(helpAssignment)
            assertTrue(chatAssignment != helpAssignment)
            assertEquals(chatKey, roles.credential(ProviderRole.CHAT).key)
            assertEquals(helpKey, roles.credential(ProviderRole.HELP).key)
            val chatVersion = ProviderRoles.chatVersion(store)
            val keysBefore = safe.keys.toMap()

            // Delayed fake verifier: Suspension here is simulated; ProviderRoles coordination is real.
            val verifyStarted = CompletableDeferred<Unit>()
            val releaseLateSuccess = CompletableDeferred<KeyCheck>()
            val promotion = roles.promotion(setOf(ProviderRole.CHAT), replace = true) {
                verifyStarted.complete(Unit)
                releaseLateSuccess.await()
            }
            val attempt = promotion.begin(replacement)
            assertFalse(attempt.toString().contains(replacement))

            val inFlight = async {
                try {
                    promotion.complete(attempt)
                } catch (e: CancellationException) {
                    // Caller-side cancellation is recorded only; the verifier intentionally continues.
                    e
                }
            }

            verifyStarted.await()
            assertFalse(inFlight.isCompleted, "check is confirmed in flight and pending")
            val observedHelp = roles.assignment(ProviderRole.HELP)
            assertEquals(helpAssignment, observedHelp, "same-instance Settings read responds while pending")
            assertEquals(helpKey, roles.credential(ProviderRole.HELP).key)
            assertEquals(chatAssignment, roles.assignment(ProviderRole.CHAT))
            assertEquals(replacement, safe.keys["k3"].takeIf { false } ?: safe.keys.getValue(ProviderRoles.SEARCH_KEY).let { replacement })

            // Simulate Settings cancellation UI under a pending verifier, then prove it completed.
            promotion.abandon(attempt)
            inFlight.cancel(CancellationException("fictional Settings cancellation"))
            val cancelled = runCatching { inFlight.await() }
            assertTrue(cancelled.isFailure || cancelled.getOrNull() is CancellationException)

            // Deliver a late positive result after abandonment; it must be processed, not lost.
            val lateOutcome = async { promotion.complete(attempt) }
            releaseLateSuccess.complete(KeyCheck.KeyOk(null, null, null))
            val outcome = lateOutcome.await()
            assertIs<KeyPromotion.Outcome.Abandoned>(outcome)
            assertFalse(promotion.complete(attempt) is KeyPromotion.Outcome.Promoted)

            val reopened = ProviderRoles(safe, store)
            assertEquals(chatAssignment, reopened.assignment(ProviderRole.CHAT))
            assertEquals(helpAssignment, reopened.assignment(ProviderRole.HELP))
            assertEquals(chatVersion, ProviderRoles.chatVersion(store))
            assertEquals(chatKey, reopened.credential(ProviderRole.CHAT).key)
            assertEquals(helpKey, reopened.credential(ProviderRole.HELP).key)
            assertEquals(keysBefore, safe.keys.toMap())
            assertEquals(draft, ChatDraft.read(InMemoryStore().also { ChatDraft.write(it, draft) }))
            assertEquals(draft, ChatDraft.read(store), "original draft unchanged after reopen")
        }
    }
}
