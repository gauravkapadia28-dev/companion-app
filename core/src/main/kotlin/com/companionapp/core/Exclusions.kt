package com.companionapp.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** The part of a memory that can be forgotten on its own. */
enum class DetailKind { TIME, PLACE, NAME }

/** One part of a memory someone could forget. [shown] is the wording in the memory; [value] is what is matched. */
data class MemoryDetail(val kind: DetailKind, val value: String, val shown: String)

/** A memory as it was before part of it was forgotten. Kept on the phone for Undo only. */
@Serializable
internal data class HeldMemory(
    val id: Long, val kind: String, val about: String, val text: String, val importance: Int, val strength: Double,
    val mentions: Int, val createdAt: Long, val updatedAt: Long, val lastUsedAt: Long, val eventAt: Long? = null,
    val sourceIds: List<Long> = emptyList(), val source: String = Memory.SOURCE_CHAT, val pinned: Boolean = false,
    val neverForget: Boolean = false, val protected: Boolean = false, val derivedFrom: List<Long> = emptyList(),
    /** What was left in its place; blank when the memory went altogether. */
    val left: String = "",
    /** What stops it being learned again, when it went because it depended on the detail. */
    val tombstoneId: Long? = null,
    val memoryType: MemoryType = MemoryType.SEMANTIC,
    val confidence: Confidence = if (source == Memory.SOURCE_YOU) Confidence.CONFIRMED else Confidence.ASSERTED,
    val validFrom: Long? = null,
    val validUntil: Long? = null,
    val supersededBy: Long? = null,
    val tags: List<String> = emptyList(),
    val entityRefs: List<EntityRef> = emptyList(),
    val episodeId: Long? = null,
    val version: Int = 1,
) {
    fun memory() = Memory(id, kind, about, text, importance, strength, mentions, createdAt, updatedAt, lastUsedAt, eventAt,
        sourceIds, source, pinned, neverForget, protected, derivedFrom, null, null, memoryType, confidence, validFrom,
        validUntil, supersededBy, tags, entityRefs, episodeId, version)

    companion object {
        fun of(m: Memory, left: String, tombstoneId: Long? = null) = HeldMemory(m.id, m.kind, m.about, m.text, m.importance,
            m.strength, m.mentions, m.createdAt, m.updatedAt, m.lastUsedAt, m.eventAt, m.sourceIds, m.source, m.pinned,
            m.neverForget, m.protected, m.derivedFrom, left, tombstoneId, m.memoryType, m.confidence, m.validFrom,
            m.validUntil, m.supersededBy, m.tags, m.entityRefs, m.episodeId, m.version)
    }
}

/** A detail someone asked to have forgotten: whose it is, what kind, and every value of it seen so far. */
@Serializable
@ConsistentCopyVisibility
data class Exclusion internal constructor(
    val id: Long,
    val kind: DetailKind,
    /** What it is a detail of, for the Forgotten on purpose list. */
    val about: String,
    internal val subject: Set<String>,
    /** Minutes on a twelve-hour face for a time; the words themselves for a place or a name. */
    internal val values: Set<String>,
    val at: Long,
    internal val held: List<HeldMemory> = emptyList(),
    /** Messages that gave the detail when it was forgotten. */
    internal val sources: List<Long> = emptyList(),
    internal val summariesFlagged: List<Long> = emptyList(),
    /** Set by Let them learn this again: only messages after this one can establish it anew. */
    val learnAfterMessage: Long? = null,
    /** Values a new message has given since then. */
    internal val relearned: Set<String> = emptySet(),
) {
    val canLearnAgain get() = learnAfterMessage != null
}

/** Something corrected as never having been so. */
@Serializable
internal data class WrongClaim(
    val old: String, val new: String, val at: Long,
    /** The newest message at the time. A later one can still say it was so after all. */
    val afterMessage: Long = 0,
    /** The messages that corrected it, when it was put right in chat. */
    val by: List<Long> = emptyList(),
)

/**
 * What the person asked to have forgotten, decided and enforced on the phone. Forgotten memories are the store's
 * tombstones; details and wrong claims are kept beside them. [guard] is the one place all three are read for a request.
 */
object Exclusions {
    private const val ITEM = "memory.exclusion."
    private const val WRONG = "memory.wrong_claim."
    private const val KEY_NEXT = "memory.next_exclusion"
    private const val KEY_REVISION = "memory.exclusions_revision"
    private const val LOOK_BACK = 400

    fun all(store: Store): List<Exclusion> = store.kvKeys(ITEM).mapNotNull { key -> store.get(key)?.let(::decode) }.sortedBy { it.id }

    fun get(store: Store, id: Long): Exclusion? = store.get(ITEM + id)?.let(::decode)

    /** An unreadable one stops requests rather than letting out what it was there to hold back. */
    private fun decode(json: String): Exclusion =
        runCatching { lenientJson.decodeFromString(Exclusion.serializer(), json) }.getOrNull() ?: throw unreadable()

    private fun unreadable() = LlmException("Something you asked them to forget couldn't be read, so nothing was sent")

    /** Moves whenever something is forgotten or allowed again, so work already under way can tell. */
    fun revision(store: Store): Long = store.get(KEY_REVISION)?.toLongOrNull() ?: 0L

    internal fun bump(store: Store) = store.put(KEY_REVISION, (revision(store) + 1).toString())

    internal fun nextId(store: Store): Long = store.nextId(KEY_NEXT)

    internal fun save(store: Store, e: Exclusion) = store.put(ITEM + e.id, lenientJson.encodeToString(Exclusion.serializer(), e))

    internal fun remove(store: Store, id: Long) = store.put(ITEM + id, null)

    internal fun addWrong(store: Store, claim: WrongClaim) =
        store.put(WRONG + nextId(store), lenientJson.encodeToString(WrongClaim.serializer(), claim))

    internal fun wrongClaims(store: Store): List<Pair<String, WrongClaim>> = store.kvKeys(WRONG).mapNotNull { key ->
        store.get(key)?.let { json ->
            key to (runCatching { lenientJson.decodeFromString(WrongClaim.serializer(), json) }.getOrNull() ?: throw unreadable())
        }
    }

    private val denial = Regex("""\b(not|never|no longer|used to|stopped)\b|n['’]t\b""", RegexOption.IGNORE_CASE)

    /** Drops a wrong claim once the person says, in a newer message, that it is so. */
    private fun stillWrong(store: Store): List<Pair<String, WrongClaim>> {
        val all = wrongClaims(store)
        if (all.isEmpty()) return all
        val recent = store.recentMessages(LOOK_BACK).filter { it.role == Role.USER && !denial.containsMatchIn(it.text) }
        return all.filter { (key, w) ->
            val rule = WrongRule(w.old, w.new) { false }
            val back = recent.any { it.id > w.afterMessage && rule.covers(it.text) }
            if (back) removeWrong(store, key)
            !back
        }
    }

    internal fun removeWrong(store: Store, key: String) = store.put(key, null)

    /** The exclusions a copy of the companion has to keep to. */
    internal fun copy(from: Store, to: Store) {
        (from.kvKeys(ITEM) + from.kvKeys(WRONG)).forEach { to.put(it, from.get(it)) }
        from.tombstones().forEach { to.addTombstone(it) }
    }

    /** Every saved record as it is stored, details first and then wrong claims. */
    internal fun raw(store: Store): Pair<List<String>, List<String>> =
        store.kvKeys(ITEM).mapNotNull(store::get) to store.kvKeys(WRONG).mapNotNull(store::get)

    /** Keeps a record nothing here can read, which [guard] then refuses to work around. */
    internal fun saveUnreadable(store: Store, json: String) = store.put(ITEM + nextId(store), json)

    /**
     * What has to stay forgotten when the memories are deleted but the chat they came from isn't. The copies kept
     * for Undo go, so taking a forget back later can't bring a deleted memory with it.
     */
    internal fun keepThrough(store: Store, wipe: () -> Unit) {
        val (details, wrong) = raw(store)
        val tombstones = store.tombstones()
        val revision = revision(store)
        wipe()
        for (json in details) {
            val e = runCatching { decode(json) }.getOrNull()
            if (e == null) saveUnreadable(store, json)
            else save(store, e.copy(id = nextId(store), held = emptyList(), sources = emptyList(), summariesFlagged = emptyList()))
        }
        wrong.forEach { store.put(WRONG + nextId(store), it) }
        tombstones.forEach { store.addTombstone(it) }
        store.put(KEY_REVISION, (revision + 1).toString())
    }

    /** Everything that applies now. [shipped] is the app's own prompt text. */
    fun guard(store: Store, shipped: Collection<String> = emptyList()): ExclusionGuard {
        val revision = revision(store)
        val details = all(store)
        val wrong = stillWrong(store)
        val tombs = store.tombstones()
        if (details.isEmpty() && tombs.isEmpty() && wrong.isEmpty()) return ExclusionGuard(revision, emptyList(), shipped)
        val card by lazy { cardStrings(store) }
        val names by lazy { card.names }
        val own = { passage: String -> card.has(passage) }
        val rules = mutableListOf<ExclusionRule>()
        for (e in if (details.isEmpty()) details else keepUp(store, details, names)) rule(e, names)?.let { rules += it }
        for (t in tombs) {
            rules += WholeRule(t.text, t.about, own)
            // "They take the 8:10 train" is also forgotten when only the time is said again.
            val times = SpokenTimes.find(t.text).filter { !it.bare }.map { it.minute }.toSet()
            val subject = ExclusionWords.subject(t.text)
            if (times.isNotEmpty() && subject.isNotEmpty()) rules += TimeRule(subject, times, names)
        }
        wrong.forEach { (_, w) -> rules += WrongRule(w.old, w.new, own) }
        return ExclusionGuard(revision, rules, shipped)
    }

    internal fun rule(e: Exclusion, names: Set<String>): ExclusionRule? {
        val values = e.values - e.relearned
        if (values.isEmpty()) return null
        return when (e.kind) {
            DetailKind.TIME -> TimeRule(e.subject, values.mapNotNull { it.toIntOrNull() }.toSet(), names)
            DetailKind.PLACE -> PlaceRule(e.subject, values, names)
            DetailKind.NAME -> NameRule(values)
        }
    }

    /** Values of the same detail in [text]. An event with its own time ("piano at five after the train") isn't one. */
    internal fun valuesIn(text: String, subject: Set<String>): Set<String> = text.split(Regex("""(?<=[.!?…\n])\s*"""))
        .filter { s -> ExclusionWords.of(s).any { it in subject } && !ExclusionWords.hasEvent(s) }
        .flatMap { s -> SpokenTimes.find(s).filter { !it.bare && !it.loose }.map { it.minute.toString() } }.toSet()

    /**
     * Adds what has been said since: a changed time is still the forgotten time, and once learning is allowed a new
     * message that gives a value sets that value free.
     */
    private fun keepUp(store: Store, details: List<Exclusion>, names: Set<String>): List<Exclusion> {
        val recent = store.recentMessages(LOOK_BACK).filter { it.role == Role.USER }
        return details.map { e ->
            val after = e.learnAfterMessage
            val before = if (after == null) recent else recent.filter { it.id <= after }
            val values = if (e.kind != DetailKind.TIME) e.values
                else e.values + before.flatMap { valuesIn(it.text, e.subject) } +
                    (if (after == null) store.memories().flatMap { valuesIn(it.text, e.subject) } else emptyList())
            val fresh = if (after == null) emptyList() else recent.filter { it.id > after }
            val relearned = e.relearned + (values - e.relearned).filter { v ->
                val alone = rule(e.copy(values = setOf(v), relearned = emptySet()), names)?.let { ExclusionGuard(0, listOf(it), emptyList()) }
                alone != null && fresh.any { alone.states(it.text) }
            }
            if (values == e.values && relearned == e.relearned) e
            else store.transaction {
                val now = get(store, e.id) ?: return@transaction e
                now.copy(values = now.values + values, relearned = now.relearned + relearned).also { save(store, it) }
            }
        }
    }

    private class CardStrings(val names: Set<String>, private val text: List<String>) {
        fun has(passage: String): Boolean {
            val p = passage.trim().trimEnd('.')
            val value = p.substringAfter(": ", p).trim()
            return value.length >= 4 && text.any { value in it }
        }
    }

    private fun cardStrings(store: Store): CardStrings {
        val card = store.get(CompanionEngine.KEY_CHARACTER)?.let { runCatching { lenientJson.parseToJsonElement(it) }.getOrNull() }
        val out = mutableListOf<String>()
        fun walk(e: JsonElement) {
            when (e) {
                is JsonObject -> e.values.forEach(::walk)
                is JsonArray -> e.forEach(::walk)
                is JsonPrimitive -> if (e.isString) e.contentOrNull?.takeIf { it.isNotBlank() }?.let { out += it }
            }
        }
        card?.let(::walk)
        val names = listOf("name", "userName").flatMap { k ->
            ExclusionWords.of(((card as? JsonObject)?.get(k) as? JsonPrimitive)?.contentOrNull.orEmpty())
        }.toSet()
        return CardStrings(names, out)
    }
}

/** A provider answer that was asked for before something was forgotten, and may depend on it. */
class ForgottenSinceException : LlmException("Something was forgotten while this was being written", 0)

/** Web lookups go to a service too, so they pass the same check as a model call. */
internal class GuardedWeb(private val web: WebSearch, private val guard: () -> ExclusionGuard) : WebSearch by web {
    override suspend fun search(query: String, count: Int): List<WebResult> =
        if (guard().states(query)) emptyList() else web.search(query, count)

    override suspend fun fetch(url: String): WebPage? {
        val words = runCatching { java.net.URLDecoder.decode(url, "UTF-8") }.getOrDefault(url).replace(Regex("""[-_/+?&=]"""), " ")
        return if (guard().states(words)) null else web.fetch(url)
    }
}
