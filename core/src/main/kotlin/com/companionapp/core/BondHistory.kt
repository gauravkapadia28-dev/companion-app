package com.companionapp.core

import kotlinx.serialization.Serializable

/**
 * One stretch of what the two of them have been to each other, in the user's words. Dates are as rough as given and
 * a missing one stays missing. Several periods can be [current] at once. [kind] is the chosen "talks like", if any.
 */
@Serializable
data class BondPeriod(
    val id: String,
    val words: String,
    val from: String = "",
    val until: String = "",
    val current: Boolean = true,
    val kind: String = "",
    val version: Int = 0,
)

/** Something they may call the user besides their name. With a [periodId] it fits only while that period is current. */
@Serializable
data class UserNickname(
    val id: String,
    val name: String,
    val whenText: String = "",
    val periodId: String = "",
    val version: Int = 0,
)

/** What "that was never true" takes away. [leavesOpen] means nothing would say what they are to each other now. */
data class BondRemoval(val period: BondPeriod, val nicknames: List<UserNickname>, val leavesOpen: Boolean)

/**
 * How the bond got here. [CharacterCard.relationship] stays the current answer, and these steps keep it in line with
 * the periods. None of them touches closeness or [CharacterCard.stage]. Each is a pure card-to-card step.
 */
object BondHistory {
    private const val KEY_NEXT = "bond.next_id"
    private const val PREFIX = "b"

    private fun ids(card: CharacterCard) = card.bondPeriods.map { it.id } + card.userNicknames.map { it.id }

    fun nextId(store: Store, card: CharacterCard): String = ProfileDetails.allocate(store, KEY_NEXT, PREFIX, ids(card))

    fun reserveIds(store: Store, card: CharacterCard) = ProfileDetails.reserve(store, KEY_NEXT, PREFIX, ids(card))

    /** Blank or repeated IDs, which would make edits ambiguous. */
    fun duplicateIds(card: CharacterCard): List<String> = ProfileDetails.repeated(ids(card))

    private fun flat(text: String) = text.trim().replace(Regex("\\s+"), " ")

    private fun kindIn(words: String) = words.trim().lowercase().takeIf { it in BondWords.KINDS }.orEmpty()

    /** Several current answers as one: "friends, flatmates", or sentence by sentence. */
    private fun together(periods: List<BondPeriod>): String {
        val words = periods.filter { it.current }.map { it.words.trim() }
        return words.joinToString(if (words.none { w -> w.any { it in ".!?;\n" } }) ", " else " ") {
            if (words.size > 1 && words.any { w -> w.any { c -> c in ".!?;\n" } } && it.last() !in ".!?;") "$it." else it
        }
    }

    /** False when the current answer was typed over since, so the periods no longer say what holds now. */
    private fun inStep(card: CharacterCard) = flat(card.relationship) == flat(together(card.bondPeriods))

    private fun with(card: CharacterCard, periods: List<BondPeriod>): CharacterCard = card.copy(
        bondPeriods = periods, relationship = together(periods),
        relationshipKind = periods.lastOrNull { it.current && it.kind.isNotBlank() }?.kind.orEmpty(),
    )

    /** The periods with the current answer among them, so a change never loses what it replaces. */
    private fun recorded(card: CharacterCard, newId: () -> String): List<BondPeriod> = when {
        card.relationship.isBlank() -> card.bondPeriods.map { ended(it) }
        inStep(card) -> card.bondPeriods
        else -> card.bondPeriods.map { ended(it) } + BondPeriod(newId(), card.relationship.trim(), kind = BondWords.kind(card))
    }

    private fun ended(p: BondPeriod) = if (p.current) p.copy(current = false, version = p.version + 1) else p

    /** Whether replacing the current answer with [words] needs "Did this change, or was it wrong?" first. */
    fun needsAnswer(card: CharacterCard, words: String): Boolean =
        card.relationship.isNotBlank() && flat(words) != flat(card.relationship) &&
            card.bondPeriods.any { it.current || it.from.isNotBlank() || it.until.isNotBlank() }

    /** It changed: a new period starts. The others become the past unless this one is [alongside] them. */
    fun changed(
        card: CharacterCard, words: String, newId: () -> String, from: String = "", alongside: Boolean = false, kind: String? = null,
    ): CharacterCard {
        require(words.isNotBlank()) { "Say what changed." }
        val before = recorded(card, newId)
        val chosen = kind ?: kindIn(words)
        return with(card, (if (alongside) before else before.map(::ended)) + BondPeriod(newId(), words.trim(), from.trim(), kind = chosen))
    }

    /** It was wrong: the same period with better words or dates. Null leaves that part as it is. */
    fun correct(card: CharacterCard, id: String, words: String? = null, from: String? = null, until: String? = null): CharacterCard {
        require(words == null || words.isNotBlank()) { "Remove the period instead of leaving it empty." }
        val step = inStep(card)
        val periods = card.bondPeriods.map { p ->
            if (p.id != id) return@map p
            // A kind that was only the old wording follows the new one; one chosen by itself stays.
            val kind = if (words == null || !p.kind.equals(p.words, ignoreCase = true)) p.kind else kindIn(words)
            val next = p.copy(words = words?.trim() ?: p.words, kind = kind, from = from?.trim() ?: p.from, until = until?.trim() ?: p.until)
            if (next == p) p else next.copy(version = p.version + 1)
        }
        // Only the words change the current answer, and only one that came from the periods.
        return if (step && words != null && periods.any { it.id == id && it.current }) with(card, periods)
            else card.copy(bondPeriods = periods)
    }

    /** It ended, with nothing said about what came next. */
    fun end(card: CharacterCard, id: String, until: String = ""): CharacterCard {
        val step = inStep(card)
        val periods = card.bondPeriods.map { p ->
            if (p.id == id) p.copy(current = false, until = until.trim().ifEmpty { p.until }, version = p.version + 1) else p
        }
        return if (step) with(card, periods) else card.copy(bondPeriods = periods)
    }

    fun removal(card: CharacterCard, id: String): BondRemoval? {
        val period = card.bondPeriods.firstOrNull { it.id == id } ?: return null
        return BondRemoval(period, card.userNicknames.filter { it.periodId == id }, neverTrue(card, id).relationship.isBlank())
    }

    /** It never happened: the period and any nickname that belonged to it go. An earlier period isn't made current again. */
    fun neverTrue(card: CharacterCard, id: String): CharacterCard {
        val step = inStep(card)
        val periods = card.bondPeriods.filterNot { it.id == id }
        val out = card.copy(bondPeriods = periods, userNicknames = card.userNicknames.filterNot { it.periodId == id })
        return if (step && card.bondPeriods.any { it.id == id && it.current }) with(out, periods) else out
    }

    // ---- what they call the user ----

    fun addNickname(card: CharacterCard, id: String, name: String, whenText: String = "", periodId: String = ""): CharacterCard {
        require(id.isNotBlank() && id !in ids(card)) { "A nickname needs a new ID." }
        require(name.isNotBlank()) { "A nickname needs a name." }
        require(periodId.isEmpty() || card.bondPeriods.any { it.id == periodId }) { "That period isn't there." }
        return card.copy(userNicknames = card.userNicknames + UserNickname(id, name.trim(), whenText.trim(), periodId))
    }

    fun changeNickname(card: CharacterCard, id: String, change: (UserNickname) -> UserNickname): CharacterCard =
        card.copy(userNicknames = card.userNicknames.map { n ->
            if (n.id != id) return@map n
            val next = change(n)
            if (next == n) n else next.copy(id = n.id, version = n.version + 1)
        })

    fun removeNickname(card: CharacterCard, id: String): CharacterCard =
        card.copy(userNicknames = card.userNicknames.filterNot { it.id == id })

    /** Nicknames that fit now. One tied to a period waits while the periods and the current answer disagree. */
    fun nicknamesNow(card: CharacterCard): List<UserNickname> = card.userNicknames.filter { n ->
        n.periodId.isBlank() || (inStep(card) && card.bondPeriods.any { it.id == n.periodId && it.current })
    }

    // ---- replies ----

    /** The history in one line, or blank when the current answer already says it all. */
    fun line(card: CharacterCard): String {
        val step = inStep(card)
        val shown = card.bondPeriods.filter { !it.current || step }
        if (shown.none { !it.current || it.from.isNotBlank() }) return ""
        return shown.sortedBy { it.current }.joinToString("; ") { p ->
            val dates = listOfNotNull(p.from.takeIf { it.isNotBlank() }?.let { "from $it" }, p.until.takeIf { it.isNotBlank() }?.let { "until $it" })
            "${flat(p.words).trimEnd('.')} (${(listOf(if (p.current) "now" else "earlier, not now") + dates).joinToString(", ")})"
        }
    }

    /** What to add to how they talk: nicknames that fit now, and ones whose time has passed. */
    fun nicknameNote(card: CharacterCard, userName: String): String {
        val now = nicknamesNow(card)
        val past = card.userNicknames.map { it.name }.filter { n -> now.none { it.name.equals(n, ignoreCase = true) } }.distinct()
        return buildString {
            if (now.isNotEmpty()) append("\nBesides their name, you may call $userName " +
                now.joinToString(", ") { "\"${it.name}\"" + if (it.whenText.isBlank()) "" else " (${flat(it.whenText)})" } + ".")
            if (past.isNotEmpty()) append("\nDon't call $userName ${past.joinToString(" or ") { "\"$it\"" }}: that belonged to another time.")
        }
    }
}
