package com.companionapp.core

import kotlinx.coroutines.CancellationException

/**
 * Round 3 repair (F-06): the optional non-zero-retention decision fallback stays inactive until a free
 * model has been independently verified. No model is in [ALLOWED] today; a release naming any other model
 * is refused at load ([SafetyFloor.weakens] / BehaviourSync.validate) and at use (Router.callDecision).
 */
object NonZdrDecision {
    /** Compiled allowlist of verified free non-ZDR decision models. Deliberately empty. */
    val ALLOWED: Set<String> = emptySet()

    fun allowed(model: String): Boolean = model.trim() in ALLOWED

    /** Zero-price check at use: every listed per-token price must be zero (and an endpoint must exist). */
    suspend fun zeroPrice(client: OpenRouterClient, model: String): Boolean = try {
        val eps = client.endpoints(model)
        eps.isNotEmpty() && eps.any { e ->
            (e.inUsdPerM ?: Double.MAX_VALUE) <= 0.0 && (e.outUsdPerM ?: Double.MAX_VALUE) <= 0.0 &&
                (e.perImageUsd == null || e.perImageUsd <= 0.0)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    /** Why a models block cannot use its configured fallback, or null. */
    fun problem(models: ModelsConfig): String? {
        val bad = models.jobs.entries.firstOrNull { (job, cfg) ->
            val fb = cfg.nonZdrFallback?.trim().orEmpty()
            fb.isNotEmpty() && (job != "decide" || !allowed(fb))
        } ?: return null
        val fb = bad.value.nonZdrFallback?.trim().orEmpty()
        return if (bad.key != "decide") "it configures a non-zero-retention fallback on '${bad.key}'"
        else "it names an unverified non-zero-retention decision fallback '$fb'"
    }
}
