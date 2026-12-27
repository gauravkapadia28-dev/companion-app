package com.companionapp.core

import kotlinx.serialization.Serializable

/** One thing they enjoy or are curious about, in the user's words. */
@Serializable
data class Interest(
    val id: String,
    val text: String,
    /** What they enjoy about it. */
    val enjoys: String = "",
    /** How often, in whatever words the user likes. */
    val often: String = "",
    val past: Boolean = false,
    val excluded: Boolean = false,
    /** Deleted. Kept so that nothing looks it up or brings it back. */
    val removed: Boolean = false,
    /** Wording that was corrected away. */
    val former: List<String> = emptyList(),
    /** Goes up whenever whether it may be looked up changes, so a lookup already under way can tell. */
    val version: Int = 1,
    /** When something about it was last withdrawn; a message written before then may still mention it. */
    val withdrawnAt: Long = 0,
) {
    val current: Boolean get() = !past && !removed
    val searchable: Boolean get() = current && !excluded
}

/**
 * Their interests, one entry each. Lookups and written-ahead messages are tied to an entry by the words they
 * share with it, so a paraphrase that uses none of them isn't recognised.
 */
object Interests {
    private const val PREFIX = "in"
    private const val KEY_NEXT = "interests.next"
    const val DROPPED_NOTE = "that interest is no longer followed"

    /** The entries to show: current ones, or the ones under Past interests. */
    fun of(card: CharacterCard, past: Boolean = false): List<Interest> =
        card.interestEntries.filter { !it.removed && it.past == past }

    fun add(store: Store, card: CharacterCard, text: String, enjoys: String = "", often: String = ""): CharacterCard? {
        if (text.isBlank()) return null
        val id = ProfileDetails.allocate(store, KEY_NEXT, PREFIX, card.interestEntries.map { it.id })
        return card.copy(interestEntries = card.interestEntries + Interest(id, text.trim(), enjoys.trim(), often.trim()))
    }

    fun reserveIds(store: Store, card: CharacterCard) {
        val high = card.interestEntries.mapNotNull { it.id.removePrefix(PREFIX).toLongOrNull() }.maxOrNull() ?: return
        store.transaction { if (high >= (store.get(KEY_NEXT)?.toLongOrNull() ?: 1L)) store.put(KEY_NEXT, (high + 1).toString()) }
    }

    fun describe(card: CharacterCard, id: String, enjoys: String, often: String): CharacterCard? =
        change(card, id) { it.copy(enjoys = enjoys.trim(), often = often.trim()) }

    /** New wording for an entry. What the old wording covered and the new one doesn't is withdrawn. */
    fun correct(card: CharacterCard, id: String, text: String, now: Long): CharacterCard? {
        if (text.isBlank()) return null
        return change(card, id) {
            val next = text.trim()
            when {
                next == it.text -> it
                stems(next).containsAll(stems(it.text)) -> it.copy(text = next)
                else -> it.copy(text = next, former = (it.former + it.text).distinct(), version = it.version + 1, withdrawnAt = now)
            }
        }
    }

    fun setPast(card: CharacterCard, id: String, past: Boolean, now: Long): CharacterCard? =
        change(card, id) { if (it.past == past) it else it.copy(past = past).moved(past, now) }

    fun setExcluded(card: CharacterCard, id: String, excluded: Boolean, now: Long): CharacterCard? =
        change(card, id) { if (it.excluded == excluded) it else it.copy(excluded = excluded).moved(excluded, now) }

    fun remove(card: CharacterCard, id: String, now: Long): CharacterCard? =
        change(card, id) { it.copy(removed = true).moved(true, now) }

    private fun Interest.moved(withdrawn: Boolean, now: Long) =
        copy(version = version + 1, withdrawnAt = if (withdrawn) now else withdrawnAt)

    private fun change(card: CharacterCard, id: String, edit: (Interest) -> Interest): CharacterCard? {
        if (card.interestEntries.none { it.id == id && !it.removed }) return null
        return card.copy(interestEntries = card.interestEntries.map { if (it.id == id) edit(it) else it })
    }

    // ---- matching ----

    private val word = Regex("""[\p{L}\p{M}\p{N}]+""")
    private val filler = setOf(
        "the", "and", "or", "an", "of", "in", "on", "to", "at", "by", "for", "with", "from", "about", "into", "their", "her", "his",
        "they", "she", "he", "it", "is", "are", "was", "be", "some", "any", "all", "old", "new", "thing", "things", "stuff",
        "watching", "making", "reading", "playing", "going", "collecting", "learning", "doing", "looking",
    )

    private fun stem(w: String): String {
        var s = when {
            w.length > 5 && w.endsWith("ing") -> w.dropLast(3)
            w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
            w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
            else -> w
        }
        if (s.length > 3 && s.endsWith("e")) s = s.dropLast(1)
        return s
    }

    private fun stems(text: String): Set<String> {
        val all = word.findAll(text.lowercase()).map { it.value }.filter { it.length > 1 }.toList()
        return (all.filterNot { it in filler }.ifEmpty { all }).map(::stem).toSet()
    }

    /** Whether [text] is about [phrase] and not better explained by one of the [others] still followed. */
    private fun about(text: Set<String>, phrase: String, others: List<Set<String>>): Boolean {
        val shared = stems(phrase).intersect(text)
        if (shared.isEmpty()) return false
        if (shared.any { s -> others.none { s in it } }) return true
        return others.none { it.intersect(text).size > shared.size }
    }

    private fun withdrawn(card: CharacterCard, text: String, since: Long?): Boolean {
        val words = stems(text)
        val followed = card.interestEntries.filter { it.searchable }
        // Deleted or corrected wording that a followed entry says again in full is no longer withdrawn.
        fun gone(phrase: String, others: List<Set<String>>) =
            others.none { it.containsAll(stems(phrase)) } && about(words, phrase, others)
        return card.interestEntries.any { e ->
            if (since != null && e.withdrawnAt < since) return@any false
            val others = followed.filter { it.id != e.id }.map { stems(it.text) }
            val old = e.former.any { gone(it, if (e.searchable) others + listOf(stems(e.text)) else others) }
            old || when {
                e.removed -> gone(e.text, others)
                // Judging a written message, an entry withdrawn and since allowed again still counts.
                !e.searchable || since != null && e.former.isEmpty() -> about(words, e.text, others)
                else -> false
            }
        }
    }

    /** Whether something to look up, or something found, is on an interest they no longer follow. */
    fun blocked(card: CharacterCard, text: String): Boolean = withdrawn(card, text, null)

    /** Every entry [text] shares a word with, and its version. */
    fun touching(card: CharacterCard, text: String): Map<String, Int> {
        val words = stems(text)
        return card.interestEntries.filter { e -> (e.former + e.text).any { p -> stems(p).any { it in words } } }
            .associate { it.id to it.version }
    }

    fun withdrawnFind(card: CharacterCard, f: Find): Boolean =
        card.interestEntries.any { it.id in f.interests && !it.searchable } || blocked(card, "${f.query} ${f.topic} ${f.title}")

    /** Whether a message written ahead leans on something withdrawn: said before the change, or linking a find from it. */
    fun withdrawsOpening(card: CharacterCard, o: Opening, finds: List<Find>): Boolean {
        if (card.interestEntries.isEmpty()) return false
        val said = (listOf(o.topic, o.why) + o.bubbles).joinToString("\n")
        if (withdrawn(card, said, o.createdAt)) return true
        return finds.any { f -> (f.url in said || f.image != null && f.image in said) && withdrawnFind(card, f) }
    }

    /**
     * What a lookup may be planned from: the followed entries, then the written interests without any part
     * on something withdrawn.
     */
    fun searchSignal(card: CharacterCard, written: String): String {
        if (card.interestEntries.isEmpty()) return written
        val entries = card.interestEntries.filter { it.searchable }
            .map { it.text + if (it.enjoys.isBlank()) "" else " (${it.enjoys})" }
        val rest = unwithdrawn(card, written)
        return (entries + rest).filter { it.isNotBlank() }.joinToString("; ")
    }

    /** Written interests without any part on something past, excluded or corrected away. Unchanged when none is. */
    fun unwithdrawn(card: CharacterCard, written: String): String {
        if (card.interestEntries.isEmpty()) return written
        val parts = written.split(Regex("""(?<=[.!?;,])\s+|\n+"""))
        val kept = parts.filterNot { blocked(card, it) }
        return if (kept.size == parts.size) written else kept.joinToString(" ").trim().trimEnd(',', ';')
    }

    /** One entry as edited on its page. Null when the wording is blank or the entry has gone. */
    fun edit(
        card: CharacterCard, id: String, text: String, enjoys: String, often: String, past: Boolean, excluded: Boolean, now: Long,
    ): CharacterCard? = correct(card, id, text, now)
        ?.let { describe(it, id, enjoys, often) }
        ?.let { setPast(it, id, past, now) }
        ?.let { setExcluded(it, id, excluded, now) }

    /** What a reply may know about their interests. */
    fun context(card: CharacterCard): List<String> = card.interestEntries.filterNot { it.removed }.map { e ->
        if (e.past) "You used to enjoy ${e.text}, not any more." else "You're into ${e.text}." +
            (if (e.enjoys.isBlank()) "" else " What you enjoy about it: ${e.enjoys}.") +
            (if (e.often.isBlank()) "" else " How often: ${e.often}.")
    }
}
