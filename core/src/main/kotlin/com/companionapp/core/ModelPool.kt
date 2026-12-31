package com.companionapp.core

import kotlinx.serialization.Serializable
import kotlin.random.Random

/*
 * The rotating model pool (round 2, item 5). Any model about as smart as DeepSeek V4 Flash or better, served with
 * zero retention, open-weight and near DeepSeek's own off-peak Flash price can answer, and the router rotates
 * through them. The list of candidates and their quality scores ship in models.json ("pool"); whether each one is
 * actually available, zero-retention and under the price ceiling today is checked by the app itself every day
 * ([PoolKeeper]) and by every real call, so nobody has to recheck it by hand.
 *
 * Zero retention never depends on this file: every chat call forces it (OpenRouterClient.chat).
 */

@Serializable
data class PoolModel(
    val id: String,
    /** Quality on one shared scale (Artificial Analysis Intelligence Index at the time of writing); higher is better. */
    val score: Double = 0.0,
    /** main, close (a little below the bar, used less often) or vision (only for jobs that read pictures). */
    val tier: String = TIER_MAIN,
    /** Reads pictures, so it can serve the vision jobs too. */
    val vision: Boolean = false,
) {
    companion object {
        const val TIER_MAIN = "main"
        const val TIER_CLOSE = "close"
        const val TIER_VISION = "vision"
    }
}

@Serializable
data class ModelPool(
    val enabled: Boolean = false,
    /** The price ceiling, US dollars per million tokens: DeepSeek's own off-peak V4 Flash price. Sent as max_price. */
    val maxInputUsdPerM: Double = 0.15,
    val maxOutputUsdPerM: Double = 0.60,
    /** How often the keeper rechecks each model. */
    val recheckHours: Int = 24,
    /** How many pool models one call tries before the job's own model and fallbacks. */
    val tries: Int = 3,
    /** Jobs that never use the pool (embeddings are not chat models). */
    val excludeJobs: List<String> = listOf("embed"),
    /** Jobs that send pictures: only models with [PoolModel.vision] serve them. */
    val visionJobs: List<String> = emptyList(),
    /** How much less often a close-tier model is picked than a main one. */
    val closeWeight: Double = 0.5,
    val models: List<PoolModel> = emptyList(),
) {
    fun maxPrice() = MaxPrice(maxInputUsdPerM, maxOutputUsdPerM)

    fun appliesTo(job: String): Boolean = enabled && models.isNotEmpty() && job !in excludeJobs

    /** The models that may serve [job], before today's health is considered. */
    fun candidates(job: String): List<PoolModel> {
        if (!appliesTo(job)) return emptyList()
        val wantsVision = job in visionJobs
        return models.filter { m -> m.id.isNotBlank() && if (wantsVision) m.vision else m.tier != PoolModel.TIER_VISION }
            .distinctBy { it.id }
    }
}

/** What the keeper last found for one pool model. Prices are the serving zero-retention provider's, per million tokens. */
@Serializable
data class PoolState(
    val id: String,
    val checkedAt: Long,
    val ok: Boolean,
    /** Why it is out, in plain words, when [ok] is false. */
    val reason: String = "",
    val provider: String? = null,
    val inUsdPerM: Double? = null,
    val outUsdPerM: Double? = null,
)

/** One listed endpoint of a model, from OpenRouter's public endpoints list. Prices per million tokens. */
data class EndpointInfo(
    val provider: String,
    val inUsdPerM: Double?,
    val outUsdPerM: Double?,
    /** 0 is up; negative values are OpenRouter's degraded or down states. */
    val status: Int?,
    val uptime1d: Double?,
    /** For picture models: the listed price of one generated image, in US dollars, when the list gives one. */
    val perImageUsd: Double? = null,
)

/** The order the pool's models are tried in. Pure, so the rotation can be tested without a network. */
object PoolPick {
    /**
     * Healthy candidates for [job], in a weighted rotating order: higher quality and lower price come up more often,
     * close-tier models half as often. [seed] moves the rotation on (a call counter, or the day). [blocked] is the
     * set of models known to be out right now. Never more than [ModelPool.tries] models.
     */
    fun order(pool: ModelPool, job: String, states: Map<String, PoolState>, blocked: Set<String>, seed: Long): List<String> {
        val ceiling = blend(pool.maxInputUsdPerM, pool.maxOutputUsdPerM)
        val live = pool.candidates(job).filter { it.id !in blocked && states[it.id]?.ok != false }
        if (live.isEmpty()) return emptyList()
        val weighted = live.map { m ->
            val st = states[m.id]
            val price = if (st?.inUsdPerM != null && st.outUsdPerM != null) blend(st.inUsdPerM, st.outUsdPerM) else ceiling
            // Cheaper than the ceiling helps, up to five times; dearer (it can't be by much: max_price stops it) hurts.
            val cheapness = (ceiling / price.coerceAtLeast(ceiling / 5)).coerceIn(0.2, 5.0)
            val tier = if (m.tier == PoolModel.TIER_CLOSE) pool.closeWeight.coerceIn(0.0, 1.0) else 1.0
            m.id to (m.score.coerceAtLeast(1.0) * cheapness * tier).coerceAtLeast(0.0001)
        }
        // A weighted shuffle: each key is u^(1/w), highest first (Efraimidis and Spirakis).
        val rnd = Random(seed)
        return weighted.map { (id, w) -> id to Math.pow(rnd.nextDouble().coerceAtLeast(1e-12), 1.0 / w) }
            .sortedByDescending { it.second }
            .map { it.first }
            .take(pool.tries.coerceAtLeast(1))
    }

    /** Three parts input to one part output, about the shape of the app's calls. */
    fun blend(input: Double, output: Double): Double = (input * 3 + output) / 4
}

/**
 * Checks every pool model once a day: its listed providers and prices, then one tiny zero-retention call under the
 * price ceiling, which proves a zero-retention provider serves it at an acceptable price right now. The results
 * steer [PoolPick]. A model that fails is left out until its next check; real calls that fail mark it out sooner
 * (the router's no-private and over-price marks).
 */
class PoolKeeper(
    private val store: Store,
    private val clock: Clock,
    private val pool: () -> ModelPool,
    /** OpenRouter's endpoint list for a model; throws when it can't be read. */
    private val endpoints: suspend (String) -> List<EndpointInfo>,
    /** One tiny zero-retention call to the model under the pool's price ceiling. */
    private val probe: suspend (String) -> LlmResult,
) {
    fun state(id: String): PoolState? = store.get(KEY_STATE + id)
        ?.let { runCatching { lenientJson.decodeFromString(PoolState.serializer(), it) }.getOrNull() }

    fun states(): Map<String, PoolState> = pool().models.mapNotNull { m -> state(m.id)?.let { m.id to it } }.toMap()

    fun lastRun(): Long = store.get(KEY_LAST)?.toLongOrNull() ?: 0L

    fun due(now: Long = clock.now()): Boolean {
        val p = pool()
        return p.enabled && p.models.isNotEmpty() && now - lastRun() >= p.recheckHours.coerceAtLeast(1) * 3_600_000L
    }

    /** Checks every model if a check is due (or [force]); returns what it found, one state per model. */
    suspend fun refresh(force: Boolean = false): List<PoolState> {
        val now = clock.now()
        if (!force && !due(now)) return pool().models.mapNotNull { state(it.id) }
        val p = pool()
        val out = mutableListOf<PoolState>()
        for (m in p.models.distinctBy { it.id }) {
            val st = check(m.id, p)
            store.put(KEY_STATE + m.id, lenientJson.encodeToString(PoolState.serializer(), st))
            out += st
        }
        store.put(KEY_LAST, now.toString())
        return out
    }

    private suspend fun check(id: String, p: ModelPool): PoolState {
        val now = clock.now()
        val listed = try {
            endpoints(id)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: NoProviderException) {
            throw e
        } catch (e: LlmException) {
            if (e.status == 404) return PoolState(id, now, false, "OpenRouter no longer lists it")
            null // couldn't read the list; the probe below still decides
        } catch (_: Exception) {
            null
        }
        if (listed != null) {
            val up = listed.filter { (it.status ?: 0) >= 0 }
            if (up.isEmpty()) return PoolState(id, now, false, "No provider is serving it")
            // An unknown price doesn't rule an endpoint out: the probe, sent with max_price, settles it.
            val fits = up.any { (it.inUsdPerM ?: 0.0) <= p.maxInputUsdPerM + 1e-9 && (it.outUsdPerM ?: 0.0) <= p.maxOutputUsdPerM + 1e-9 }
            if (!fits) return PoolState(id, now, false, "Every provider charges more than the ceiling")
        }
        return try {
            val r = probe(id)
            val served = listed?.firstOrNull { e -> r.provider != null && e.provider.equals(r.provider, ignoreCase = true) }
            PoolState(id, now, true, provider = r.provider, inUsdPerM = served?.inUsdPerM, outUsdPerM = served?.outUsdPerM)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: CapReachedException) {
            // Not the model's fault: keep what was known and try again next time.
            state(id) ?: PoolState(id, now, true, reason = "Not checked: today's cap was reached")
        } catch (e: NoProviderException) {
            throw e
        } catch (e: LlmException) {
            // A key or credit problem says nothing about the model either.
            if (e.status == 401 || e.status == 402) state(id) ?: PoolState(id, now, true, reason = "Not checked: " + safePoolReason(e))
            else PoolState(id, now, false, reasonFor(e))
        } catch (e: Exception) {
            PoolState(id, now, false, reasonFor(e))
        }
    }

    private fun safePoolReason(e: Exception): String = when {
        (e as? LlmException)?.status == 401 -> "The key wasn't accepted (401)"
        (e as? LlmException)?.status == 402 -> "The account is out of credit (402)"
        e is LlmException -> "HTTP ${e.status}"
        else -> "Connection failed"
    }

    private fun reasonFor(e: Exception): String {
        val b = ((e as? LlmException)?.body ?: "").lowercase() + " " + (e.message ?: "").lowercase()
        return when {
            (e as? LlmException)?.status == 401 -> "The key wasn't accepted"
            (e as? LlmException)?.status == 402 -> "The account is out of credit"
            "price" in b -> "No zero-retention provider under the price ceiling"
            "zdr" in b || "data policy" in b || "no endpoints" in b -> "No zero-retention provider is serving it"
            else -> "Didn't answer the check: " + safePoolReason(e)
        }
    }

    companion object {
        const val KEY_STATE = "pool.state."
        const val KEY_LAST = "pool.last_check"
        const val KEY_TURN = "pool.turn."
    }
}
