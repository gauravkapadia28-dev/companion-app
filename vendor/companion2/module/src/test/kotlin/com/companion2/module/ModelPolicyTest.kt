package com.companion2.module

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelPolicyTest {

    // clock() = 0 in every harness below, so the UTC month key is fixed.
    private val monthKey = "1970-01"

    private class FakeModel : ModelClient {
        var calls = 0
        var lastModel: String? = null

        override suspend fun complete(model: String, system: String, messages: List<String>, maxTokens: Int, temperature: Double): ModelReply {
            calls++
            lastModel = model
            return ModelReply("test", 10, 5, 0.05, 10)
        }
    }

    private fun harness(
        model: ModelClient,
        policy: ModelPolicy,
        store: InMemoryModuleStore = InMemoryModuleStore(),
        config: ModuleConfig = ModuleConfig(),
    ): SessionManager {
        val gate = AdultGate(store.gateStorage) { 0 }
        gate.confirmAdult(at = 0)
        gate.unlock(at = 0)
        return SessionManager(
            port = FakePort(),
            store = store,
            gate = gate,
            prompts = PromptPack {
                if (it == "session_system.txt") "persona {{persona}} | history {{history}}" else null
            },
            model = model,
            clock = { 0 },
            policy = policy,
            config = config,
            variantId = 1,
        )
    }

    private fun policy(
        pinned: String = "test",
        cap: Double = 10.0,
        monthCap: Double = 10.0,
        sessionSoft: Double = cap / 2,
        monthSoft: Double = monthCap / 2,
    ) = ModelPolicy(
        pinnedModel = pinned,
        allowlist = setOf(pinned),
        perSessionCostCapUsd = cap,
        monthlyBudgetCapUsd = monthCap,
        perSessionSoftLimitUsd = sessionSoft,
        monthlySoftLimitUsd = monthSoft,
    )

    @Test
    fun pinnedModelIsTheIdSentToTheModel() = runTest {
        val model = FakeModel()
        val store = InMemoryModuleStore()
        store.createVariant(label = null, policy = OutboundBoundary.Policy.SEALED, at = 0)
        val manager = harness(model, policy(pinned = "allowed-model"), store)
        val sessionId = manager.enter()
        manager.turn(sessionId, "test")
        assertEquals(1, model.calls)
        assertEquals("allowed-model", model.lastModel)
    }

    @Test
    fun policyConstructionFailsClosedWhenPinnedIsNotAllowlisted() {
        assertFailsWith<IllegalArgumentException> {
            ModelPolicy(
                pinnedModel = "other-model",
                allowlist = setOf("allowed-model"),
                perSessionCostCapUsd = 1.0,
                monthlyBudgetCapUsd = 10.0,
            )
        }
    }

    @Test
    fun monthlyCapRefusesSessionAndLeavesSpendUnchanged() {
        val policy = policy(pinned = "test", monthCap = 1.0)
        val store = InMemoryModuleStore()
        store.createVariant(label = null, policy = OutboundBoundary.Policy.SEALED, at = 0)
        store.put(1, monthKey, "1.01")
        val port = FakePort()
        val gate = AdultGate(store.gateStorage) { 0 }
        gate.confirmAdult(at = 0)
        gate.unlock(at = 0)
        val manager = SessionManager(
            port = port,
            store = store,
            gate = gate,
            prompts = PromptPack { null },
            model = FakeModel(),
            clock = { 0 },
            policy = policy,
            variantId = 1,
        )
        assertFailsWith<IllegalStateException> { manager.enter() }
        assertEquals("1.01", store.get(1, monthKey))
        assertEquals(0, port.snapshotCount)
    }

    @Test
    fun perSessionCapStopsCallsBeforeTheModel() = runTest {
        // P13: the cap is enforced from PERSISTED session spend. One reply of
        // 0.05 exactly meets the 0.05 cap, so the NEXT turn is refused before
        // the model is called.
        val policy = policy(pinned = "test", cap = 0.05)
        val model = FakeModel()
        val store = InMemoryModuleStore()
        store.createVariant(label = null, policy = OutboundBoundary.Policy.SEALED, at = 0)
        val manager = harness(model, policy, store)
        val sessionId = manager.enter()
        manager.turn(sessionId, "test")
        assertFailsWith<IllegalStateException> { manager.turn(sessionId, "test2") }
        assertEquals(1, model.calls)
        assertEquals("0.05", store.get(1, monthKey))
        assertEquals("0.05", store.get(1, SessionManager.KEY_SPEND))
        assertEquals("0.05", store.get(1, SessionManager.sessionSpendKey(sessionId)))
    }

    @Test
    fun sessionCapBindsAcrossManagerRestart() = runTest {
        val policy = policy(pinned = "test", cap = 0.05)
        val model = FakeModel()
        val store = InMemoryModuleStore()
        store.createVariant(label = null, policy = OutboundBoundary.Policy.SEALED, at = 0)
        val manager = harness(model, policy, store)
        val sessionId = manager.enter()
        manager.turn(sessionId, "one")
        // A fresh SessionManager over the SAME store sees the persisted spend.
        val restarted = harness(model, policy, store)
        assertFailsWith<IllegalStateException> { restarted.turn(sessionId, "two") }
        assertEquals(1, model.calls)
    }

    @Test
    fun oneReplyOverCapRefusesTheNextTurn() = runTest {
        // Bounded overshoot: a call that pushes spend past the cap completes
        // (its cost is real), but the next turn is refused.
        val policy = policy(pinned = "test", cap = 0.06)
        val model = FakeModel()
        val store = InMemoryModuleStore()
        store.createVariant(label = null, policy = OutboundBoundary.Policy.SEALED, at = 0)
        val manager = harness(model, policy, store)
        val sessionId = manager.enter()
        manager.turn(sessionId, "one")
        manager.turn(sessionId, "two")
        assertFailsWith<IllegalStateException> { manager.turn(sessionId, "three") }
        assertEquals(2, model.calls)
        assertEquals("0.1", store.get(1, SessionManager.KEY_SPEND))
        assertEquals("0.1", store.get(1, SessionManager.sessionSpendKey(sessionId)))
    }

    @Test
    fun unknownCostFailsClosedAndRecordsNothing() = runTest {
        val unknownModel = object : ModelClient {
            var calls = 0
            override suspend fun complete(model: String, system: String, messages: List<String>, maxTokens: Int, temperature: Double): ModelReply {
                calls++
                return ModelReply("lost-cost reply", 10, 5, -1.0, 4)
            }
        }
        val store = InMemoryModuleStore()
        store.createVariant(label = null, policy = OutboundBoundary.Policy.SEALED, at = 0)
        val manager = harness(unknownModel, policy(pinned = "test"), store)
        val sessionId = manager.enter()
        val reply = manager.turn(sessionId, "one")
        assertEquals("lost-cost reply", reply)
        assertNull(store.get(1, SessionManager.KEY_SPEND), "unknown cost must not reach the lifetime total")
        assertNull(store.get(1, monthKey), "unknown cost must not reach the month slice")
        assertNull(store.get(1, SessionManager.sessionSpendKey(sessionId)))
        assertFailsWith<IllegalStateException> { manager.turn(sessionId, "two") }
        assertEquals(1, unknownModel.calls)
    }

    @Test
    fun rejectedTurnWritesNothing() = runTest {
        val policy = policy(pinned = "test", cap = 0.05)
        val model = FakeModel()
        val store = InMemoryModuleStore()
        store.createVariant(label = null, policy = OutboundBoundary.Policy.SEALED, at = 0)
        val manager = harness(model, policy, store)
        val sessionId = manager.enter()
        manager.turn(sessionId, "one")
        val turnsBefore = store.turns(1, sessionId).size
        val spendBefore = store.get(1, SessionManager.KEY_SPEND)
        val monthBefore = store.get(1, monthKey)
        assertFailsWith<IllegalStateException> { manager.turn(sessionId, "two") }
        assertEquals(turnsBefore, store.turns(1, sessionId).size)
        assertEquals(spendBefore, store.get(1, SessionManager.KEY_SPEND))
        assertEquals(monthBefore, store.get(1, monthKey))
        assertEquals(1, model.calls)
    }

    @Test
    fun monthRolloverBooksEachTurnInItsOwnSlice() = runTest {
        val model = FakeModel()
        val store = InMemoryModuleStore()
        store.createVariant(label = null, policy = OutboundBoundary.Policy.SEALED, at = 0)
        val gate = AdultGate(store.gateStorage) { 0 }
        val start = 1767225599000L // 2025-12-31T23:59:59Z
        gate.confirmAdult(at = start)
        gate.unlock(at = start)
        var now = start
        val manager = SessionManager(
            port = FakePort(),
            store = store,
            gate = gate,
            prompts = PromptPack {
                if (it == "session_system.txt") "persona {{persona}} | history {{history}}" else null
            },
            model = model,
            clock = { now },
            policy = policy(pinned = "test"),
            variantId = 1,
        )
        val sessionId = manager.enter(now)
        manager.turn(sessionId, "before midnight", now)
        now = 1767225601000L // 2026-01-01T00:00:01Z
        manager.turn(sessionId, "after midnight", now)
        assertEquals("0.05", store.get(1, "2025-12"))
        assertEquals("0.05", store.get(1, "2026-01"))
        assertEquals("0.1", store.get(1, SessionManager.KEY_SPEND))
    }

    @Test
    fun monthlyCapEnforcedOnSecondTurnNotOnlyEnter() = runTest {
        val policy = policy(pinned = "test", cap = 10.0, monthCap = 0.049)
        val model = FakeModel()
        val store = InMemoryModuleStore()
        store.createVariant(label = null, policy = OutboundBoundary.Policy.SEALED, at = 0)
        val manager = harness(model, policy, store)
        val sessionId = manager.enter()
        manager.turn(sessionId, "one")
        assertFailsWith<IllegalStateException> { manager.turn(sessionId, "two") }
        assertEquals(1, model.calls)
    }

    @Test
    fun monthlyCapIsSharedAcrossVariantsByDesign() = runTest {
        // The monthly budget is the operator's overall budget: the check sums
        // the month slice over ALL variants (threat-model R16). This test pins
        // that intent so it is not mistaken for an isolation bug.
        val model = FakeModel()
        val store = InMemoryModuleStore()
        store.createVariant(label = null, policy = OutboundBoundary.Policy.SEALED, at = 0)
        store.createVariant(label = null, policy = OutboundBoundary.Policy.SEALED, at = 0)
        val gate = AdultGate(store.gateStorage) { 0 }
        gate.confirmAdult(at = 0)
        gate.unlock(at = 0)
        val prompts = PromptPack {
            if (it == "session_system.txt") "persona {{persona}} | history {{history}}" else null
        }
        val managerA = SessionManager(
            port = FakePort(), store = store, gate = gate, prompts = prompts,
            model = model, clock = { 0 }, policy = policy(pinned = "test", monthCap = 0.049), variantId = 1,
        )
        val managerB = SessionManager(
            port = FakePort(), store = store, gate = gate, prompts = prompts,
            model = model, clock = { 0 }, policy = policy(pinned = "test", monthCap = 0.049), variantId = 2,
        )
        val a = managerA.enter()
        managerA.turn(a, "one") // books 0.05 into the shared month slice
        assertFailsWith<IllegalStateException> { managerB.enter() }
    }

    @Test
    fun refreshReportNeverMutatesPolicy() = runTest {
        val policy = policy(pinned = "test")
        val refresher = ModelPolicyRefresher {
            // OpenRouter prices are USD per token; the report shows per-million.
            """{"data":[{"id":"test","pricing":{"prompt":"0.00000027","completion":"0.0000011"}},{"id":"cheap","pricing":{"prompt":"0.00000001","completion":"0.00000002"}}]}"""
        }
        val report = refresher.weeklyRefreshReport(policy)
        assertTrue("Pinned model: test" in report)
        assertTrue("Current pricing: \$0.27/M prompt, \$1.1/M completion" in report, "per-token prices must be converted to per-million")
        assertTrue("Cheapest listed model: cheap at \$0.01/M prompt" in report)
        assertTrue("Auto-rotation is OFF" in report)
        assertEquals(policy, ModelPolicy(
            pinnedModel = policy.pinnedModel,
            openRouterBaseUrl = policy.openRouterBaseUrl,
            allowlist = policy.allowlist,
            perSessionCostCapUsd = policy.perSessionCostCapUsd,
            monthlyBudgetCapUsd = policy.monthlyBudgetCapUsd,
        ))
    }

    @Test
    fun parseOpenRouterModelsConvertsPerTokenToPerMillion() {
        val json = """{"data":[{"id":"deepseek-flash","pricing":{"prompt":"0.00000015","completion":"0.00000060"}}]}"""
        val result = parseOpenRouterModels(json)
        val models = (result as ParseResult.Parsed).models
        assertEquals(1, models.size)
        assertEquals("deepseek-flash", models[0].id)
        assertEquals(0.15, models[0].usdPerMillionPrompt)
        assertEquals(0.6, models[0].usdPerMillionCompletion)
    }

    @Test
    fun parseOpenRouterModelsSkipsJunkEntriesButParses() {
        val json = """{"data":[
            {"id":"good","pricing":{"prompt":"0.0000003","completion":"0.0000012"}},
            {"id":"bad","pricing":{"prompt":"invalid","completion":"invalid"}},
            {"id":"no-pricing"},
            "not-even-an-object"
        ]}"""
        val result = parseOpenRouterModels(json)
        val models = (result as ParseResult.Parsed).models
        assertEquals(1, models.size)
        assertEquals("good", models[0].id)
        assertEquals(0.3, models[0].usdPerMillionPrompt)
        assertEquals(1.2, models[0].usdPerMillionCompletion)
    }

    @Test
    fun parseOpenRouterModelsEmptyDataIsParsedEmpty() {
        val result = parseOpenRouterModels("""{"data":[]}""")
        val models = (result as ParseResult.Parsed).models
        assertTrue(models.isEmpty())
    }

    @Test
    fun parseOpenRouterModelsMalformedCarriesShortReason() {
        val broken = parseOpenRouterModels("not json at all")
        assertTrue(broken is ParseResult.Malformed)
        val reason = (broken as ParseResult.Malformed).reason
        assertTrue(reason.isNotBlank(), "reason was blank")
        assertTrue(broken.reason.length <= 140)

        val noData = parseOpenRouterModels("""{"object":"list"}""")
        assertTrue(noData is ParseResult.Malformed)
        assertTrue("data" in (noData as ParseResult.Malformed).reason)
    }

    @Test
    fun refresherReportStatesFailureOnMalformedListing() = runTest {
        val policy = policy(pinned = "test")
        val report = ModelPolicyRefresher { "gateway timeout page" }.weeklyRefreshReport(policy)
        assertTrue("REFRESH FAILED" in report, "a malformed listing must be reported as a failure")
        assertTrue("Pinned model: test" in report)
    }

    @Test
    fun refresherReportWarnsWhenPinnedModelMissing() = runTest {
        val policy = policy(pinned = "test")
        val report = ModelPolicyRefresher {
            """{"data":[{"id":"other","pricing":{"prompt":"0.0000003","completion":"0.0000009"}}]}"""
        }.weeklyRefreshReport(policy)
        assertTrue("WARNING: pinned model not found in OpenRouter listing" in report)
        assertTrue("REFRESH FAILED" !in report)
    }

    // ---- P17: soft limits warn via spendStatus; only hard caps block ----

    private fun spendHarness(policy: ModelPolicy): Pair<SessionManager, FakeModel> {
        val model = FakeModel()
        val store = InMemoryModuleStore()
        store.createVariant(label = null, policy = OutboundBoundary.Policy.SEALED, at = 0)
        return harness(model, policy, store) to model
    }

    @Test
    fun spendStatusIsOkBelowTheSoftLimit() = runTest {
        val (manager, _) = spendHarness(policy(pinned = "test", cap = 10.0, sessionSoft = 5.0))
        val sessionId = manager.enter()
        assertEquals(SpendLevel.OK, manager.spendStatus(sessionId).sessionLevel)
        assertEquals(SpendLevel.OK, manager.spendStatus(sessionId).monthLevel)
    }

    @Test
    fun softLimitWarnsButNeverBlocks() = runTest {
        // FakeModel charges 0.05/call; soft 0.04 < 0.05 means the FIRST turn
        // already reports SOFT_EXCEEDED — and the second turn still runs.
        val (manager, model) = spendHarness(policy(pinned = "test", cap = 10.0, sessionSoft = 0.04, monthSoft = 10.0))
        val sessionId = manager.enter()
        manager.turn(sessionId, "one")
        assertEquals(SpendLevel.SOFT_EXCEEDED, manager.spendStatus(sessionId).sessionLevel)
        assertEquals(SpendLevel.OK, manager.spendStatus(sessionId).monthLevel)
        manager.turn(sessionId, "two")
        assertEquals(2, model.calls)
    }

    @Test
    fun monthlySoftLevelIsReportedAgainstAllVariantsSpend() = runTest {
        val (manager, _) = spendHarness(policy(pinned = "test", cap = 10.0, sessionSoft = 0.04, monthSoft = 0.04))
        val sessionId = manager.enter()
        manager.turn(sessionId, "one")
        assertEquals(SpendLevel.SOFT_EXCEEDED, manager.spendStatus(sessionId).monthLevel)
        assertEquals(SpendLevel.SOFT_EXCEEDED, manager.spendStatus(sessionId).sessionLevel)
    }

    @Test
    fun hardExceededIsReportedAndStillRefusesTheNextTurn() = runTest {
        // cap 0.05 = exactly one reply; after it the level is HARD_EXCEEDED
        // and the pre-call refusal from P13 still fires.
        val (manager, model) = spendHarness(policy(pinned = "test", cap = 0.05, sessionSoft = 0.04, monthSoft = 10.0))
        val sessionId = manager.enter()
        manager.turn(sessionId, "one")
        assertEquals(SpendLevel.HARD_EXCEEDED, manager.spendStatus(sessionId).sessionLevel)
        assertFailsWith<IllegalStateException> { manager.turn(sessionId, "two") }
        assertEquals(1, model.calls)
    }

    @Test
    fun policyConstructionRejectsSoftAboveHard() {
        assertFailsWith<IllegalArgumentException> {
            policy(pinned = "test", cap = 0.05, sessionSoft = 0.06)
        }
        assertFailsWith<IllegalArgumentException> {
            policy(pinned = "test", monthCap = 1.0, monthSoft = 2.0)
        }
    }
}
