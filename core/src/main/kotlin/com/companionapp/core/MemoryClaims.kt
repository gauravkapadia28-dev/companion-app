package com.companionapp.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** Worked out rather than told. Pinning, repeating or using one never settles it; only the person does. */
val Memory.isGuess: Boolean get() = source == Memory.SOURCE_CURATOR && (derivedFrom.isNotEmpty() || sourceIds.isEmpty())

/** What a memory used to say, and when that stopped being so. */
@Serializable
data class PastClaim(
    val text: String,
    val until: Long,
    /** Whether the person gave the date, rather than it being the day they mentioned it. */
    val dated: Boolean = false,
    /** The messages that said it changed, when it was learned from the chat. */
    internal val by: List<Long> = emptyList(),
)

/** One message behind a memory. [excerpt] is null when the message is gone. */
data class MemorySource(val messageId: Long, val role: Role?, val at: Long?, val excerpt: String?)

/** What saving a correction would leave behind. */
data class ClaimPreview(val now: String, val past: List<String>, val summariesToRewrite: Int, val guessesDropped: List<String>)

/** Telling guesses from what was said, and mistakes from things that changed. Works without a connection. */
class MemoryClaims(private val store: Store, private val clock: Clock, private val grow: (Memory, Long) -> Memory) {
    private fun guard() = Exclusions.guard(store)

    /** Where a memory came from, oldest first. Copies in a diary or a summary are never listed: they aren't sources. */
    fun sourcesOf(m: Memory): List<MemorySource> = m.sourceIds.distinct().map { id ->
        val at = { x: Message -> if (x.role == Role.COMPANION) x.deliverAt else x.createdAt }
        store.message(id)?.takeIf { it.deletedAt == null && it.visibleAt(clock.now()) }
            ?.let { MemorySource(id, it.role, at(it), it.text.take(160)) } ?: MemorySource(id, null, null, null)
    }.sortedBy { it.at ?: Long.MIN_VALUE }

    /** What it used to be, newest first, without anything forgotten since. */
    fun pastOf(id: Long): List<PastClaim> {
        val g = guard()
        return stored(id).mapNotNull { p -> g.usable(p.text)?.let { p.copy(text = it) } }.sortedByDescending { it.until }
    }

    internal fun stored(id: Long): List<PastClaim> = store.get(PAST + id)
        ?.let { runCatching { lenientJson.decodeFromString(ListSerializer(PastClaim.serializer()), it) }.getOrNull() }.orEmpty()

    private fun savePast(id: Long, past: List<PastClaim>) = store.put(PAST + id, past.takeIf { it.isNotEmpty() }
        ?.let { lenientJson.encodeToString(ListSerializer(PastClaim.serializer()), it) })

    /** The person says a guess is right. It is theirs from now on. */
    @Synchronized
    fun confirm(id: Long): Memory? = store.transaction {
        val m = store.memory(id) ?: return@transaction null
        if (!m.isGuess) return@transaction m
        store.updateMemory(grow(m, clock.now()).copy(source = Memory.SOURCE_YOU, derivedFrom = emptyList(),
            version = m.version + 1))
        LinkReturn.bumpMemoryVersion(store, id)
        store.memory(id)
    }

    private fun wrongly(m: Memory, text: String) = WrongRule(m.text, text) { false }

    /** Guesses that rest on [m] and repeat the part that was wrong. */
    private fun guessesOn(m: Memory, rule: WrongRule): List<Memory> {
        val out = linkedMapOf<Long, Memory>()
        do {
            val next = store.memories().filter { g ->
                g.id !in out && g.id != m.id && g.source != Memory.SOURCE_YOU && g.isGuess &&
                    (m.id in g.derivedFrom && rule.shares(g.text) || g.derivedFrom.any { it in out })
            }
            next.forEach { out[it.id] = it }
        } while (next.isNotEmpty())
        return out.values.toList()
    }

    fun preview(id: Long, text: String, wasWrong: Boolean): ClaimPreview? {
        val m = store.memory(id) ?: return null
        val now = text.trim().take(280)
        if (!wasWrong || now == m.text) return ClaimPreview(now, (if (now == m.text) emptyList() else listOf(m.text)) + pastOf(id).map { it.text }, 0, emptyList())
        val rule = wrongly(m, now)
        return ClaimPreview(now, pastOf(id).map { it.text }.filter { !rule.covers(it) },
            store.summaries().count { ExclusionGuard(0, listOf(rule), emptyList()).states(it.text) }, guessesOn(m, rule).map { it.text })
    }

    /** It was never so. The old claim goes from the memory, its past, the accounts written from it and guesses made on it. */
    @Synchronized
    fun wasWrong(id: Long, text: String): Memory? = store.transaction {
        val m = store.memory(id) ?: return@transaction null
        val now = text.trim().take(280).ifBlank { return@transaction null }
        if (now != m.text) retract(m, now, emptyList())
        store.updateMemory(byThem(m, now).copy(version = m.version + 1))
        LinkReturn.bumpMemoryVersion(store, id)
        store.memory(id)
    }

    /** It was so, and isn't now. The old claim is kept as the past, up to [since] when they know the date. */
    @Synchronized
    fun changed(id: Long, text: String, since: Long? = null): Memory? = store.transaction {
        val m = store.memory(id) ?: return@transaction null
        val now = text.trim().take(280).ifBlank { return@transaction null }
        if (now != m.text) keepPast(m, since ?: clock.now(), since != null, emptyList())
        store.updateMemory(byThem(m, now).copy(version = m.version + 1, validFrom = since ?: clock.now()))
        saidAgain(now)
        LinkReturn.bumpMemoryVersion(store, id)
        MemoryConsolidator(store, clock).onMemoryChangedOrForgotten(id)
        store.memory(id)
    }

    private fun byThem(m: Memory, text: String) = grow(m, clock.now()).copy(text = text, source = Memory.SOURCE_YOU,
        derivedFrom = if (m.isGuess) emptyList() else m.derivedFrom, embedding = null, embedModel = null)

    /** Takes [m]'s present wording back everywhere. [by] are the messages that corrected it, if it was put right in chat. */
    internal fun retract(m: Memory, new: String, by: List<Long>) {
        saidAgain(new)
        val rule = wrongly(m, new)
        // A longer version of the same thing corrects nothing.
        if (!rule.differs) return
        guessesOn(m, rule).let { g -> if (g.isNotEmpty()) store.deleteMemories(g.map { it.id }) }
        savePast(m.id, stored(m.id).filter { !rule.covers(it.text) })
        Exclusions.addWrong(store, WrongClaim(m.text, new, clock.now(), store.messagesAfter(0).maxOfOrNull { it.id } ?: 0L, by))
        Exclusions.bump(store)
        val g = ExclusionGuard(0, listOf(rule), emptyList())
        store.summaries().filter { m.id in it.sourceMemIds || (!it.needsRewrite && g.states(it.text)) }
            .forEach { store.updateSummary(it.copy(needsRewrite = true, embedding = null, embedModel = null)) }
        store.index().deleteFts(IndexItemType.MEMORY, m.id)
    }

    /** Something they say is so can't stay marked as wrong. */
    private fun saidAgain(text: String) {
        val back = Exclusions.wrongClaims(store).filter { (_, w) -> WrongRule(w.old, w.new) { false }.covers(text) }
        if (back.isEmpty()) return
        back.forEach { (key, _) -> Exclusions.removeWrong(store, key) }
        Exclusions.bump(store)
    }

    internal fun keepPast(m: Memory, until: Long, dated: Boolean, by: List<Long>) {
        // A guess was never established, so there is nothing it used to be.
        if (m.isGuess) return
        savePast(m.id, (stored(m.id) + PastClaim(m.text, until, dated, by)).takeLast(MAX_PAST))
    }

    /** A change learned from a message that has since gone, or says something else, no longer stands. */
    internal fun messageChanged(id: Long) {
        for (key in store.kvKeys(PAST)) {
            val memory = key.removePrefix(PAST).toLongOrNull() ?: continue
            val past = stored(memory)
            if (past.any { id in it.by }) savePast(memory, past.filter { id !in it.by })
        }
        val lifted = Exclusions.wrongClaims(store).filter { (_, w) -> id in w.by }
        if (lifted.isEmpty()) return
        lifted.forEach { (key, _) -> Exclusions.removeWrong(store, key) }
        Exclusions.bump(store)
    }

    companion object {
        private const val PAST = "memory.past."
        private const val MAX_PAST = 6
        private val TENTATIVE = Regex("""\b(might|maybe|perhaps|may|thinking (?:of|about)|considering|could try|not sure|if i)\b""", RegexOption.IGNORE_CASE)

        /** "I might try the train on Monday" changes nothing yet. */
        internal fun tentative(messages: List<Message>) = messages.isNotEmpty() && messages.all { TENTATIVE.containsMatchIn(it.text) }
    }
}
