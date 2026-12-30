package com.companionapp.core

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Offline regression for Help-only replacement and recovery after a refused save. */
class RoleWriteRecoveryTest {
    /** Fictional in-memory KeySafe; no real credentials are used or printed. */
    private class MemorySafe(vararg initial: Pair<String, String>) : KeySafe {
        val keys = mutableMapOf(*initial)
        var roles: String? = null
        var failRoleWrites = false

        override fun read(keyId: String): String? = keys[keyId]

        override fun write(keyId: String, key: String?): Boolean {
            if (key == null) keys.remove(keyId) else keys[keyId] = key
            return true
        }

        override fun readRoles(): String? = roles

        override fun writeRoles(json: String?): Boolean {
            if (failRoleWrites) return false
            roles = json
            return true
        }
    }

    @Test fun failedHelpReplacementPreservesEverythingAndSuccessfulHelpReplacementChangesOnlyHelp() = runBlocking {
        withTimeout(5_000) {
            val store = InMemoryStore()
            val safe = MemorySafe()
            val roles = ProviderRoles(safe, store)

            val chatKey = "fictional-chat-credential-0001"
            val helpKey = "fictional-help-credential-0002"
            val searchKey = "fictional-search-credential-0003"
            val replacementKey = "fictional-replacement-credential-0004"

            assertTrue(roles.saveAndUse(ProviderServices.OPENROUTER, chatKey, setOf(ProviderRole.CHAT)))
            assertTrue(roles.saveAndUse(ProviderServices.OPENROUTER, helpKey, setOf(ProviderRole.HELP)))
            assertTrue(safe.write(ProviderRoles.SEARCH_KEY, searchKey))

            val draft = ChatDraft(text = "fictional unsent text", photoPath = "/fictional/photo-does-not-exist.jpg")
            ChatDraft.write(store, draft)

            val originalChat = roles.assignment(ProviderRole.CHAT)
            val originalHelp = roles.assignment(ProviderRole.HELP)
            assertNotNull(originalChat)
            assertNotNull(originalHelp)
            assertTrue(originalChat != originalHelp)
            val originalKeys = safe.keys.toMap()

            safe.failRoleWrites = true
            val refused = roles.promotion(setOf(ProviderRole.HELP), replace = true) {
                KeyCheck.KeyOk(null, null, null)
            }.attempt(replacementKey)
            assertIs<KeyPromotion.Outcome.SaveFailed>(refused)
            safe.failRoleWrites = false

            val reopened = ProviderRoles(safe, store)
            assertEquals(originalChat, reopened.assignment(ProviderRole.CHAT))
            assertEquals(originalHelp, reopened.assignment(ProviderRole.HELP))
            assertEquals(originalKeys, safe.keys.toMap())
            assertEquals(draft, ChatDraft.read(store))

            val promoted = reopened.promotion(setOf(ProviderRole.HELP), replace = true) {
                KeyCheck.KeyOk(null, null, null)
            }.attempt(replacementKey)
            assertIs<KeyPromotion.Outcome.Promoted>(promoted)

            val finalRoles = ProviderRoles(safe, store)
            assertEquals(replacementKey, finalRoles.credential(ProviderRole.HELP).key)
            assertEquals(chatKey, finalRoles.credential(ProviderRole.CHAT).key)
            assertEquals(searchKey, safe.read(ProviderRoles.SEARCH_KEY))
            assertEquals(originalChat, finalRoles.assignment(ProviderRole.CHAT))
            assertEquals(draft, ChatDraft.read(store))
        }
    }
}
