package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.runBlocking

class ProviderReturnTest {
    @Test fun unlistedJobsStayChatAndNonChatUsesAreNotOrdinaryChat() {
        assertEquals(ProviderRole.CHAT, JobRoles.roleOf("future_unlisted_job"))
        assertEquals(ProviderUse.CHAT, JobRoles.useOf("future_unlisted_job"))
        assertEquals(ProviderRole.HELP, JobRoles.roleOf("image_prompt"))
        assertEquals(ProviderUse.HELP, JobRoles.useOf("image_prompt"))
        assertEquals(ProviderUse.CHECK, JobRoles.useOf("check"))
        assertEquals(ProviderUse.CHECK, JobRoles.useOf("pool_check"))
        assertEquals(ProviderUse.SEARCH, JobRoles.useOf("search"))
        assertEquals(ProviderUse.SEARCH, JobRoles.useOf("fetch"))
        assertEquals(ProviderUse.PICTURES, JobRoles.useOf("image_gen"))
    }

    @Test fun successfulFictionalVerificationReachesCheckOnce() = runBlocking {
        var calls = 0
        val promotion = KeyPromotion(
            check = { calls += 1; KeyCheck.KeyOk(null, null, null) },
            write = { true },
        )
        val outcome = promotion.attempt("fictional-key")
        assertIs<KeyPromotion.Outcome.Promoted>(outcome)
        assertEquals(1, calls)
    }
}
