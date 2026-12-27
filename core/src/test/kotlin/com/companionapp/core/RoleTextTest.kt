package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoleTextTest {
    private class Safe(vararg keys: Pair<String, String>) : KeySafe {
        val keys = mutableMapOf(*keys)
        var json: String? = null
        override fun read(keyId: String) = keys[keyId]
        override fun write(keyId: String, key: String?): Boolean { if (key == null) keys.remove(keyId) else keys[keyId] = key; return true }
        override fun readRoles() = json
        override fun writeRoles(json: String?): Boolean { this.json = json; return true }
    }

    private val or = ProviderServices.OPENROUTER

    @Test fun eachRoleShowsItsServiceAndOnlyTheLastFourCharacters() {
        val roles = ProviderRoles(Safe("openrouter" to "sk-or-secret-1234", "deepseek" to "sk-ds-secret-9876"), InMemoryStore())
        assertEquals("OpenRouter · ends in …1234", RoleText.summary(roles, ProviderRole.CHAT))
        roles.saveAndUse(or, "sk-or-secret-5678", setOf(ProviderRole.HELP))
        assertEquals("OpenRouter · ends in …5678", RoleText.summary(roles, ProviderRole.HELP))
        assertEquals("OpenRouter · ends in …1234", RoleText.summary(roles, ProviderRole.CHAT))
        roles.clear(ProviderRole.CHAT)
        assertEquals("Choose later", RoleText.summary(roles, ProviderRole.CHAT))
        assertEquals("Not used at the moment", RoleText.keyUses(roles, "openrouter"))
        assertEquals("Used for In-app help", RoleText.keyUses(roles, roles.assignment(ProviderRole.HELP)!!.keyId))
        assertEquals("Search only", RoleText.keyUses(roles, ProviderRoles.SEARCH_KEY))
        assertEquals(listOf("openrouter"), RoleText.offered(roles, ProviderRole.CHAT, or).map { it.id }.filter { it == "openrouter" })
        assertTrue(RoleText.offered(roles, ProviderRole.CHAT, ProviderServices.DEEPSEEK).isEmpty())
    }

    @Test fun removingASharedKeyListsWhatStops() {
        val roles = ProviderRoles(Safe("openrouter" to "sk-or-secret-1234"), InMemoryStore())
        assertEquals("Chat and In-app help will stop until you choose another key.", RoleText.removing(roles, "openrouter"))
        roles.clear(ProviderRole.CHAT)
        assertEquals("In-app help will stop until you choose another key.", RoleText.removing(roles, "openrouter"))
    }

    @Test fun aMissingRoleOrAReachedCapIsNamedAndOtherErrorsAreLeftToTheScreen() {
        val roles = ProviderRoles(Safe(), InMemoryStore())
        val missing = roles.problem(ProviderRole.HELP)!!
        assertTrue("In-app help" in missing)
        assertEquals(missing + ".", RoleText.callProblem(NoProviderException(ProviderRole.HELP, missing)))
        assertTrue("$2.00" in RoleText.callProblem(CapReachedException(2.0, 2.0))!!)
        assertNull(RoleText.callProblem(LlmException("HTTP 500")))
        roles.saveAndUse(or, "sk-or-secret-1234", setOf(ProviderRole.HELP))
        assertNull(roles.problem(ProviderRole.HELP))
    }

    @Test fun aFailedCheckOrSaveSaysThePreviousKeyIsStillUsed() {
        val attempt = KeyPromotion({ KeyCheck.NoKey }, { true }).begin("sk-secret")
        val refused = KeyPromotion.Outcome.Refused(attempt, KeyCheck.Offline("Couldn't reach OpenRouter."))
        assertEquals("Couldn't reach OpenRouter. Your previous key is still in use.", RoleText.outcome(refused, true))
        assertEquals("Couldn't reach OpenRouter.", RoleText.outcome(refused, false))
        val unsaved = KeyPromotion.Outcome.SaveFailed(attempt, KeyCheck.NoKey)
        assertEquals("Couldn't save the new key. Your previous key is still in use.", RoleText.outcome(unsaved, true))
        assertNull(RoleText.outcome(KeyPromotion.Outcome.Abandoned(attempt), true))
    }

    @Test fun todaysSpendingIsSplitByPurposeWithWhatIsStillBeingChecked() {
        fun cost(at: Long, job: String, usd: Double, purpose: String = "") = CostEntry(at = at, job = job, model = "m", provider = null,
            promptTokens = 0, completionTokens = 0, cachedTokens = 0, costUsd = usd, latencyMs = 0, ok = true, purpose = purpose)
        val held = listOf(HeldCharge(1, cost(20, "compose", 0.05, "chat")))
        val log = listOf(cost(5, "compose", 9.0), cost(10, "compose", 0.02, "chat"), cost(11, "field_suggest", 0.01), cost(12, "search", 0.03))
        assertEquals(listOf(
            UseSpend(ProviderUse.CHAT, 2, 0.07, 0.05), UseSpend(ProviderUse.HELP, 1, 0.01, 0.0), UseSpend(ProviderUse.SEARCH, 1, 0.03, 0.0),
        ), RoleText.spendByUse(log, held, since = 10).map { it.copy(usd = Math.round(it.usd * 100) / 100.0) })
        assertEquals("1 charge still being checked, up to $0.05", RoleText.pending(held))
        assertNull(RoleText.pending(emptyList()))
    }

    @Test fun everyRoleSaysWhatItReceives() {
        for (role in ProviderRole.entries) assertTrue(RoleText.receives(role).isNotBlank() && RoleText.handles(role).isNotBlank())
        assertFalse("memor" in RoleText.receives(ProviderRole.HELP).substringBefore("Never"))
        assertTrue("messages" in RoleText.receives(ProviderRole.CHAT))
    }
}
