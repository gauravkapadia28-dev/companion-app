package com.companionapp.core

import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import okhttp3.RequestBody
import okio.BufferedSink
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * What a client saw of one paid attempt. The ledger puts it in the coroutine context, so a request that is
 * cancelled or whose reply can't be used still says whether it left the phone and what it cost.
 */
internal class CallAttempt : AbstractCoroutineContextElement(CallAttempt) {
    companion object Key : CoroutineContext.Key<CallAttempt>

    /** Null until a client that reports sending has built its request. */
    @Volatile var sent: Boolean? = null
        private set
    @Volatile var billedUsd: Double? = null
        private set
    @Volatile var generationId: String? = null
        private set

    /** Wraps the body so the attempt counts as sent once its bytes start to go out, not while connecting. */
    fun track(body: RequestBody): RequestBody {
        sent = false
        return object : RequestBody() {
            override fun contentType() = body.contentType()
            override fun contentLength() = body.contentLength()
            override fun writeTo(sink: BufferedSink) {
                sent = true
                body.writeTo(sink)
            }
        }
    }

    /** Notes the charge before the rest of the reply is checked, so an unusable reply is still counted. */
    fun answered(json: JsonObject) {
        generationId = json["id"].asText().ifEmpty { null }
        billedUsd = ((json["usage"] as? JsonObject)?.get("cost") as? JsonPrimitive)?.doubleOrNull
    }
}

internal fun RequestBody.trackedBy(attempt: CallAttempt?): RequestBody = attempt?.track(this) ?: this

/** A charge set aside before a request, kept while its real cost isn't known. [entry] carries the reserved amount. */
@Serializable
data class HeldCharge(
    val id: Long,
    val entry: CostEntry,
    /** The provider's own ID for the call, when it gave one; its bill can be looked up later. */
    val generationId: String? = null,
    /** A reply came back, but without its cost. */
    val answered: Boolean = false,
)

/** How an answered call is logged. [known] is false when the reply didn't say what it cost. */
class Charge(val entry: CostEntry, val known: Boolean = true, val generationId: String? = null)

/**
 * Every paid request passes through here. An amount is reserved in the store before the request leaves, then
 * settled exactly once. A request that was sent but never confirmed stays held, and counts against its own day,
 * until it is settled or the day ends. Reservations survive a restart.
 */
class SpendLedger(
    private val store: Store,
    private val cap: () -> Double,
    private val clock: Clock,
    /** When the current allowance began. A simulated week spends one allowance for all its days. */
    private val since: () -> Long = clock::startOfToday,
) {
    private val lock = Any()
    /** Requests this process is still waiting for. */
    private val live = ConcurrentHashMap<Long, HeldCharge>()
    /** Finished requests whose log write failed; counted at their real cost and written again later. */
    private val unrecorded = ConcurrentHashMap<Long, CostEntry>()

    /** Logged spending today, plus charges still being checked. */
    fun spentToday(): Double = committed(since())

    /** Today's requests that went out without a confirmed charge, newest first. Running requests aren't listed. */
    fun beingChecked(): List<HeldCharge> {
        val today = since()
        return waiting().filter { it.entry.at >= today }.sortedByDescending { it.id }
    }

    /**
     * Runs [request] against today's cap. [quote] describes the attempt, with the most it may cost as its cost.
     * Refuses with [CapReachedException], before any request, when the reservation doesn't fit.
     */
    suspend fun <T : Any> charge(quote: CostEntry, answer: (T) -> Charge, request: suspend () -> T): T {
        val id = reserve(quote)
        val attempt = CallAttempt()
        var result: T? = null
        try {
            withContext(attempt) { result = request() }
        } catch (e: Throwable) {
            // Cancelled just as the answer arrived: the answer's own cost still counts.
            result?.let { runCatching { finish(id, answer(it), attempt) } } ?: failed(id, quote, attempt, e)
            throw e
        }
        return checkNotNull(result).also { finish(id, answer(it), attempt) }
    }

    /** Settles a held charge once its real cost is known. False when it was already settled or its day has ended. */
    fun settle(heldId: Long, costUsd: Double): Boolean = synchronized(lock) {
        val held = waiting().firstOrNull { it.id == heldId } ?: return@synchronized false
        if (held.entry.at < since()) return@synchronized false
        write(held.id, held.entry.copy(costUsd = costUsd))
        true
    }

    /** Settles the held charge the provider knows as [generationId]. */
    fun settle(generationId: String, costUsd: Double): Boolean = synchronized(lock) {
        waiting().firstOrNull { it.generationId == generationId }?.let { settle(it.id, costUsd) } ?: false
    }

    /** Takes over a charge still being checked in another ledger, such as a simulated week's. */
    internal fun adopt(entry: CostEntry, generationId: String?, answered: Boolean) = synchronized(lock) {
        store.transaction { put(HeldCharge(store.nextId(KEY_NEXT), entry, generationId, answered)) }
    }

    private fun reserve(quote: CostEntry): Long = synchronized(lock) {
        val today = since()
        sweep(today)
        val limit = cap()
        if (limit > 0) {
            val committed = committed(today)
            val admitted = committed + live.values.sumOf { it.entry.costUsd }
            if (admitted >= limit || admitted + quote.costUsd > limit) throw CapReachedException(committed, limit)
        }
        val held = store.transaction { HeldCharge(store.nextId(KEY_NEXT), quote).also(::put) }
        live[held.id] = held
        held.id
    }

    private fun finish(id: Long, charge: Charge, attempt: CallAttempt) = synchronized(lock) {
        if (charge.known) record(id, charge.entry)
        else hold(id, HeldCharge(id, charge.entry, charge.generationId ?: attempt.generationId, answered = true))
    }

    private fun failed(id: Long, quote: CostEntry, attempt: CallAttempt, e: Throwable) = synchronized(lock) {
        val entry = quote.copy(costUsd = 0.0, latencyMs = clock.now() - quote.at, ok = false, error = safeReason(e))
        val billed = attempt.billedUsd
        val status = (e as? LlmException)?.status ?: (e as? WebException)?.status
        val refused = status != null && if (status == 0) attempt.sent != true else status !in 200..299
        // The caller needs the request's own problem, so a failed log write here is only kept for later.
        runCatching {
            when {
                billed != null -> record(id, entry.copy(costUsd = billed))
                refused -> record(id, entry)
                attempt.sent == false -> release(id)
                else -> hold(id, HeldCharge(id, entry.copy(costUsd = quote.costUsd, error = NO_ANSWER), attempt.generationId))
            }
        }
        Unit
    }

    private fun record(id: Long, entry: CostEntry) {
        unrecorded[id] = entry
        live.remove(id)
        write(id, entry)
    }

    private fun write(id: Long, entry: CostEntry) {
        store.transaction {
            store.addCost(entry)
            store.put(KEY_HELD + id, null)
        }
        unrecorded.remove(id)
    }

    private fun hold(id: Long, held: HeldCharge) {
        // If this write fails, the row from before the request is still there and still counts.
        try { put(held) } finally { live.remove(id) }
    }

    private fun release(id: Long) {
        try { store.put(KEY_HELD + id, null) } finally { live.remove(id) }
    }

    private fun put(held: HeldCharge) =
        store.put(KEY_HELD + held.id, lenientJson.encodeToString(HeldCharge.serializer(), held))

    private fun waiting(): List<HeldCharge> = store.kvKeys(KEY_HELD)
        .mapNotNull { key -> store.get(key)?.let { runCatching { lenientJson.decodeFromString(HeldCharge.serializer(), it) }.getOrNull() } }
        .filter { !live.containsKey(it.id) && !unrecorded.containsKey(it.id) }

    private fun committed(today: Long): Double = store.costSince(today) +
        unrecorded.values.filter { it.at >= today }.sumOf { it.costUsd } +
        waiting().filter { it.entry.at >= today }.sumOf { it.entry.costUsd }

    /** Writes logs that failed earlier, and closes earlier days' charges that nobody confirmed. */
    private fun sweep(today: Long) {
        unrecorded.toMap().forEach { (id, entry) -> runCatching { write(id, entry) } }
        waiting().filter { it.entry.at < today }.forEach { held ->
            // An answered call did cost something, so its limit stands. One that never answered may have cost nothing.
            val entry = if (held.answered) held.entry else held.entry.copy(costUsd = 0.0, error = NEVER_CONFIRMED)
            runCatching { write(held.id, entry) }
        }
    }

    companion object {
        const val KEY_HELD = "spend.held."
        const val KEY_NEXT = "spend.next_id"
        const val NO_ANSWER = "No answer came back, so the charge isn't known yet"
        const val NEVER_CONFIRMED = "No answer came back, and the charge was never confirmed"
        const val REFUSED = "Request was refused"
        const val FAILED = "Request failed"
        const val CANCELLED = "Request was cancelled"

        /** Maps an arbitrary exception to a short, credential-free reason safe to persist. */
        internal fun safeReason(e: Throwable): String = when (e) {
            is kotlinx.coroutines.CancellationException -> CANCELLED
            is LlmException -> when (e.status) {
                in 400..499 -> REFUSED
                else -> FAILED
            }
            is WebException -> when (e.status) {
                in 400..499 -> REFUSED
                else -> FAILED
            }
            else -> FAILED
        }
    }
}
