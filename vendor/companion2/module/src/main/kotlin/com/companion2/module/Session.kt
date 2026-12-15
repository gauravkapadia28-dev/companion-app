package com.companion2.module

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun foldDigest(outcomes: List<SessionOutcome>): DigestV3? {
    val digestOutcomes = outcomes.filter { it.policy == OutboundBoundary.Policy.DIGEST && it.sentAt == null }
    if (digestOutcomes.isEmpty()) return null

    // Owner verdict 2025-12-15 (R15, final): stop outcomes fold by their
    // closenessStep like any other outcome. The stop fact itself never
    // crosses the boundary — there is no stop field in DigestV3.
    // Summed in Long: Int overflow must never flip the band's sign
    // (red-team finding, P19 session).
    val sum = digestOutcomes.sumOf { it.closenessStep.toLong() }
    val band = when {
        sum > 0 -> ClosenessBand.WARMER
        sum < 0 -> ClosenessBand.COLDER
        else -> ClosenessBand.UNCHANGED
    }

    // P19: the coarse emulation status is the OR of the per-session execution
    // markers over the same backlog — latched only on actual execution, never
    // on a request or a mode selection. It never changes band or eligibility.
    val emulated = digestOutcomes.any { it.adultEmulated }

    return DigestV3(
        schemaVersion = 3,
        closenessBand = band,
        adultEmulation = if (emulated) AdultEmulation.EMULATED else AdultEmulation.NONE
    )
}

class SessionManager(
    private val port: CompanionPort,
    private val store: ModuleStore,
    private val gate: AdultGate,
    private val prompts: PromptPack,
    private val model: ModelClient,
    private val clock: () -> Long,
    private val policy: ModelPolicy = ModelPolicy.DEFAULT,
    private val config: ModuleConfig = ModuleConfig(),
    private val variantId: Long,
    /**
     * Per-crossing approval gate (owner decision 7). The module UI MUST inject
     * the real per-crossing approval prompt; this default exists so a
     * misconfigured module fails CLOSED (no digest crosses), not open.
     */
    var approver: (DigestV3) -> Boolean = { false }
) {
    fun enter(now: Long = clock()): Long {
        gate.requireOpen(now)
        require(store.variant(variantId) != null) { "Variant $variantId does not exist" }

        val monthlySpend = monthlySpendUsd(now)
        if (monthlySpend >= policy.monthlyBudgetCapUsd) {
            error("monthly model budget cap exceeded")
        }
        
        val snapshot = port.snapshot(now)
            ?: error("the companion has no character yet; set one up in the companion app first")
        store.markVariantUsed(variantId, now)
        return store.openSession(variantId, SessionRecord(variantId = variantId, startedAt = now, snapshotJson = contractJson.encodeToString(SessionSnapshot.serializer(), snapshot)))
    }

    /**
     * Runs one model turn on an open session.
     *
     * The gate is checked FIRST, before the session lookup, before the user
     * turn is recorded, and before any model call: a locked or lapsed module
     * makes no model calls, period (docs/review-2025-12-15.md C4).
     *
     * Lapse-in-session semantics:
     * - If the gate is closed at turn time, this call fails with the standard
     *   lock error. Nothing is written: no user turn, no companion turn, no
     *   store mutation, no model call. The session remains open in the store
     *   but is unusable until the gate re-opens.
     * - A session open across a lapse does NOT auto-close and does NOT emit
     *   anything. [exit] on it still runs the normal outbound rules
     *   (fold -> cooldown -> approver), and the stop-bypass applies ONLY to an
     *   explicit user stop passed by the caller. A gate lapse or error must
     *   never produce a digest by itself.
     *
     * A session whose `endedAt` is already set is rejected with an error and
     * nothing is written.
     *
     * Cost enforcement (docs/review-2025-12-15.md H1/H2):
     * - Session spend is PERSISTED in the store (`spend.session.<id>`), so the
     *   per-session cap binds across process restarts.
     * - The user turn is recorded only AFTER every pre-call check passes: a
     *   refused turn writes nothing — no turns, no spend, no month slice.
     * - OpenRouter reports cost post-call, so the pre-call cap check refuses
     *   once recorded spend already meets `perSessionCostCapUsd`. A single
     *   call may therefore overshoot the cap by at most one reply (bounded by
     *   `config.maxTokens`); the reconciliation below refuses the NEXT turn.
     * - An unknown cost (`ModelReply.costUsd < 0`, P10) fails closed: the
     *   reply is kept (it already happened) but NO spend is recorded and the
     *   next turn is refused until the operator clears the marker.
     * - The SOFT limits (P17) never block a turn — they only feed
     *   [spendStatus] for the module UI to surface.
     */
    suspend fun turn(sessionId: Long, userText: String, now: Long = clock()): String {
        gate.requireOpen(now)
        val session = store.session(variantId, sessionId) ?: error("no session $sessionId")
        check(session.endedAt == null) { "session $sessionId has already ended" }

        require(policy.pinnedModel in policy.allowlist)

        // Monthly budget cap is enforced here as well as in [enter]: a
        // long-lived session must not keep calling after the month is spent.
        val monthlySpend = monthlySpendUsd(now)
        if (monthlySpend >= policy.monthlyBudgetCapUsd) {
            error("monthly model budget cap exceeded")
        }

        // Per-session cap, read from the persisted spend (restart-safe).
        if (sessionSpendUsd(sessionId) >= policy.perSessionCostCapUsd) {
            error("per-session cost cap exceeded")
        }
        // Fail closed on unknown cost from a previous reply (see KDoc above).
        check(store.get(variantId, sessionUnknownKey(sessionId)) == null) {
            "session $sessionId has an unaccounted model cost; further turns are refused"
        }

        val snapshot = contractJson.decodeFromString(SessionSnapshot.serializer(), session.snapshotJson)
        val prior = store.turns(variantId, sessionId)
        store.addTurn(variantId, Turn(variantId = variantId, sessionId = sessionId, role = ROLE_USER, text = userText, at = now))
        val history = prior.joinToString("\n") { "${if (it.role == ROLE_USER) snapshot.persona.userName.ifBlank { "You" } else snapshot.persona.name.ifBlank { "Them" } }: ${it.text}" }
        val system = PromptPack.fill(prompts.sessionSystem, mapOf(
            "persona" to renderPersona(snapshot),
            "relationship" to renderRelationship(snapshot),
            "memories" to snapshot.memories.joinToString("\n") { "- ${it.text}" },
            "transcript" to snapshot.recentTranscript.joinToString("\n") { "${it.role}: ${it.text}" },
            "history" to history,
        ))
        val reply = model.complete(
            model = policy.pinnedModel,
            system = system,
            messages = listOf(userText),
            maxTokens = config.maxTokens,
            temperature = config.temperature,
        )
        if (reply.costUsd < 0.0) {
            // Unknown cost (P10): the reply already happened, so keep it, but
            // record NO spend anywhere and refuse the next turn (fail closed).
            store.put(variantId, sessionUnknownKey(sessionId), "1")
        } else {
            store.put(variantId, sessionSpendKey(sessionId), (sessionSpendUsd(sessionId) + reply.costUsd).toString())
            recordSpend(reply.costUsd, now)
        }
        store.addTurn(variantId, Turn(variantId = variantId, sessionId = sessionId, role = ROLE_COMPANION, text = reply.text, at = now))
        return reply.text
    }

    /**
     * Closes the session and runs the outbound rules (fold -> cooldown ->
     * approver). Deliberately does NOT consult the gate: a session open across
     * a gate lapse still closes normally, and a lapse or error must never
     * produce a digest by itself.
     *
     * Owner verdict 2025-12-15 (R15, final): a stop is MODULE-INTERNAL only.
     * The [stop] flag is recorded on the outcome (the module's own UI may
     * know) but triggers no special emission: a stop-driven close emits only
     * through the ordinary rules — the same fold, the same cooldown, the same
     * approval tap, and a digest that carries no stop fact.
     *
     * P19: [adultEmulated] latches the coarse emulation marker for this
     * session's outcome. It MUST be set only when adult interactions were
     * actually emulated during the session — never on a request, a mode
     * selection, or a textual assertion. It folds (OR) into the digest's
     * `adult_emulation` enum and changes nothing else: not the band, not the
     * gate, not eligibility. TRUST LEVEL: like [closenessStep] and [stop],
     * this is a caller-asserted module-internal fact — the enforcement
     * boundary is the module's own UI, not this signature (red-team
     * finding, P19 session; see threat-model residual).
     */
    fun exit(
        sessionId: Long,
        closenessStep: Int = 0,
        stop: Boolean = false,
        adultEmulated: Boolean = false,
        now: Long = clock()
    ) {
        val session = store.session(variantId, sessionId) ?: error("no session $sessionId")
        // Exit-side lifecycle guard (completes P12's turn-level rejection):
        // an already-closed session is never closed again — no endedAt
        // overwrite, no duplicate outcome, no second digest.
        check(session.endedAt == null) { "session $sessionId has already ended" }
        store.closeSession(variantId, sessionId, now)

        val outcome = SessionOutcome(
            variantId = variantId,
            closenessStep = closenessStep,
            stop = stop,
            adultEmulated = adultEmulated,
            policy = OutboundBoundary(store.variant(variantId)?.outboundPolicy ?: OutboundBoundary.Policy.SEALED).policy,
            createdAt = now
        )
        store.addOutcome(variantId, outcome)

        val digest = foldDigest(store.getOutcomes(variantId))
        if (digest != null && shouldEmitDigest(now, digest)) {
            val serialized = contractJson.encodeToString(DigestV3.serializer(), digest)
            val parsed = LeakFilter.parse(serialized)
                ?: error("LeakFilter rejected our own digest; never emit a non-canonical byte")
            OutboundBoundary(store.variant(variantId)?.outboundPolicy ?: OutboundBoundary.Policy.SEALED).outbound(parsed)?.let { accepted ->
                if (port.applyDigest(accepted)) {
                    store.markOutcomesSent(variantId, now)
                    store.put(variantId, KEY_LAST_ACCEPTED, now.toString())
                }
            }
        }
    }

    /**
     * Emission rules (docs/digest-schema.md section 3; owner verdict
     * 2025-12-15 removed the stop-bypass — a stop is module-internal and
     * never accelerates or gates an emission):
     * - Every emission (INCLUDING the first-ever exit, which skips the
     *   cooldown but is still a crossing) requires [approver] to return true.
     *   Refusal keeps the backlog silently for a later close.
     */
    private fun shouldEmitDigest(now: Long, digest: DigestV3): Boolean {
        val lastAccepted = store.get(variantId, KEY_LAST_ACCEPTED)?.toLongOrNull()
        val cooldownMs = getCooldownMs()

        if (lastAccepted != null && now - lastAccepted < cooldownMs) {
            return false
        }

        return approver(digest)
    }

    internal fun getCooldownMs(): Long {
        val minutes = store.variant(variantId)?.cooldownMinutes ?: DEFAULT_COOLDOWN_MIN
        return minutes.coerceIn(MIN_COOLDOWN_MIN, MAX_COOLDOWN_MIN) * 60_000L
    }

    /**
     * Sets the digest cooldown for the variant this manager is BOUND to. There
     * is deliberately no variantId parameter: a manager must not mutate
     * another variant's settings. Cross-variant administration belongs on
     * [ModuleStore.setVariantCooldownMinutes], which is the only other path.
     */
    fun setDigestCooldownMinutes(minutes: Int) {
        store.setVariantCooldownMinutes(variantId, minutes)
    }

    fun spendUsd(): Double = store.get(variantId, KEY_SPEND)?.toDoubleOrNull() ?: 0.0

    /**
     * Spend levels against the soft limits and hard caps in [ModelPolicy]
     * (P17). A soft limit WARNS only — [SessionManager.turn] never blocks on
     * it; the hard caps still refuse as before. Surfacing is the module UI's
     * job (same responsibility split as [approver]): poll this and show the
     * owner a "nearing budget" notice. The reply text of [turn] is never
     * prefixed with spend warnings — it is stored verbatim as a turn.
     */
    fun spendStatus(sessionId: Long, now: Long = clock()): SpendStatus {
        val sessionSpend = sessionSpendUsd(sessionId)
        val monthlySpend = monthlySpendUsd(now)
        return SpendStatus(
            sessionSpendUsd = sessionSpend,
            monthSpendUsd = monthlySpend,
            // Boundary per channel mirrors the operative check in [turn]:
            // the per-session cap refuses at >=, the monthly cap at >=.
            sessionLevel = level(sessionSpend, policy.perSessionSoftLimitUsd, policy.perSessionCostCapUsd, hardInclusive = true),
            monthLevel = level(monthlySpend, policy.monthlySoftLimitUsd, policy.monthlyBudgetCapUsd, hardInclusive = true),
        )
    }

    private fun level(spend: Double, soft: Double, hard: Double, hardInclusive: Boolean): SpendLevel {
        val hardHit = if (hardInclusive) spend >= hard else spend > hard
        return when {
            hardHit -> SpendLevel.HARD_EXCEEDED
            spend >= soft -> SpendLevel.SOFT_EXCEEDED
            else -> SpendLevel.OK
        }
    }

    private fun sessionSpendUsd(sessionId: Long): Double =
        store.get(variantId, sessionSpendKey(sessionId))?.toDoubleOrNull() ?: 0.0

    private fun monthlySpendUsd(now: Long): Double =
        store.variants().sumOf { v ->
            val raw = store.get(v.variantId, monthKey(now))
            if (raw == null) 0.0 else raw.toDoubleOrNull() ?: error("unparseable monthly spend for variant ${v.variantId}")
        }

    private fun recordSpend(cost: Double, now: Long) {
        // Per-variant lifetime spend...
        store.put(variantId, KEY_SPEND, (spendUsd() + cost).toString())
        // ...and the per-variant month-to-date slice the budget cap reads.
        val month = monthKey(now)
        val current = store.get(variantId, month)?.toDoubleOrNull() ?: 0.0
        store.put(variantId, month, (current + cost).toString())
    }

    private fun monthKey(now: Long): String {
        // UTC for determinism; java.time desugaring is an integration-phase concern.
        // Takes the caller's timestamp so a turn is always booked in the month
        // it happened, not the month the process is running in.
        return Instant.ofEpochMilli(now)
            .atZone(ZoneId.of("UTC"))
            .format(DateTimeFormatter.ofPattern("yyyy-MM"))
    }

    private fun renderPersona(s: SessionSnapshot): String = buildString {
        appendLine("name: ${s.persona.name}")
        appendLine("you text with: ${s.persona.userName}")
        appendLine("relationship: ${s.persona.relationship} (${s.persona.stage})")
        if (s.persona.personality.isNotBlank()) appendLine("personality: ${s.persona.personality}")
        if (s.persona.values.isNotBlank()) appendLine("values: ${s.persona.values}")
        if (s.persona.interests.isNotBlank()) appendLine("interests: ${s.persona.interests}")
        if (s.persona.voiceNotes.isNotBlank()) appendLine("voice: ${s.persona.voiceNotes}")
    }.trim()

    private fun renderRelationship(s: SessionSnapshot): String = buildString {
        appendLine("warmth: ${s.relationship.warmth}")
        appendLine("trust: ${s.relationship.trust}")
        appendLine("stage: ${s.relationship.stage}")
        if (s.relationship.notes.isNotBlank()) appendLine("notes: ${s.relationship.notes}")
    }.trim()

    companion object {
        const val ROLE_USER = "user"
        const val ROLE_COMPANION = "companion"
        const val KEY_SPEND = "spend.totalUsd"
        const val KEY_LAST_ACCEPTED = "digest.lastAcceptedAt"
        const val MIN_COOLDOWN_MIN = 60
        const val MAX_COOLDOWN_MIN = 360
        const val DEFAULT_COOLDOWN_MIN = 360

        /** Persisted per-session spend; the per-session cap reads this back. */
        fun sessionSpendKey(sessionId: Long) = "spend.session.$sessionId"

        /** Set when a reply came back with an unknown cost; fails the session closed. */
        fun sessionUnknownKey(sessionId: Long) = "spend.session.$sessionId.unknown"
    }
}

@Serializable
data class ModuleConfig(
    val maxTokens: Int = 800,
    val temperature: Double = 0.9,
)

/** Soft limit = warning only; hard cap = [SessionManager.turn] refuses. */
enum class SpendLevel { OK, SOFT_EXCEEDED, HARD_EXCEEDED }

data class SpendStatus(
    val sessionSpendUsd: Double,
    val monthSpendUsd: Double,
    val sessionLevel: SpendLevel,
    val monthLevel: SpendLevel,
)