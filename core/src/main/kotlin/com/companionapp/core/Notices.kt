package com.companionapp.core

/** The kinds of chat notice (a [Message.KIND_NOTICE] message) that a screen gives a button to. */
enum class NoticeKind { FAILED_REPLY, CAP_REACHED, OTHER }

/**
 * The two chat notices that carry an action (flow F9): a reply that failed and today's spending cap.
 * The engine writes one plain line for each; this reads it back so a screen can show the plain sentence
 * with the right button and keep the technical reason behind a tap. The engine's own lines are
 * protected code, so the reading lives here and nowhere else.
 */
object Notices {
    const val FAILED_PREFIX = "Couldn't get a reply"
    const val CAP_PREFIX = "Daily spending cap reached"
    const val TRY_AGAIN = "Try again"
    const val CHANGE_CAP = "Change cap"
    private val dollarAmount = Regex("""\(\s*(?:USD\s*)?\$?\s*(\d+(?:\.\d+)?)\s*\)""")

    fun kind(m: Message): NoticeKind {
        if (m.kind != Message.KIND_NOTICE) return NoticeKind.OTHER
        val t = m.text.trim()
        return when {
            t.startsWith(FAILED_PREFIX, ignoreCase = true) -> NoticeKind.FAILED_REPLY
            t.startsWith(CAP_PREFIX, ignoreCase = true) -> NoticeKind.CAP_REACHED
            else -> NoticeKind.OTHER
        }
    }

    /** The cap named in a cap notice, in dollars, or null when the line doesn't carry one. */
    fun capAmount(m: Message): Double? = dollarAmount.find(m.text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()

    /** The plain sentence shown for a notice: "Couldn't get a reply.", or today's cap in words. */
    fun title(m: Message): String = when (kind(m)) {
        NoticeKind.FAILED_REPLY -> "Couldn't get a reply."
        NoticeKind.CAP_REACHED -> capAmount(m)?.let {
            "Today's cap of " + '$' + "%.2f".format(it) + " is reached. Replies pause until midnight."
        } ?: m.text.trim()
        else -> m.text
    }

    /** The technical part, shown only when the line is tapped; blank when there is nothing more to show. */
    fun detail(m: Message): String = when (kind(m)) {
        NoticeKind.FAILED_REPLY -> m.text.trim().removePrefix(FAILED_PREFIX).trimStart(':', ' ').trim()
        else -> ""
    }

    /** The button label for a notice, or null when the notice has no action. */
    fun actionLabel(m: Message): String? = when (kind(m)) {
        NoticeKind.FAILED_REPLY -> TRY_AGAIN
        NoticeKind.CAP_REACHED -> CHANGE_CAP
        else -> null
    }
}

/**
 * True when a "Couldn't get a reply" notice is the newest of its kind and the messages it failed to answer
 * are still unanswered, so Try again has something to do. Once the reply lands (or another failure writes
 * a newer notice) it reads false and the button goes away.
 */
fun CompanionEngine.canTryAgain(m: Message): Boolean {
    if (Notices.kind(m) != NoticeKind.FAILED_REPLY) return false
    val lastAnswered = store.get(CompanionEngine.KEY_LAST_ANSWERED)?.toLongOrNull() ?: 0L
    if (!store.messagesAfter(lastAnswered).any { it.role == Role.USER }) return false
    val newest = store.recentMessages(50).lastOrNull { Notices.kind(it) == NoticeKind.FAILED_REPLY }
    return newest?.id == m.id
}

/**
 * After the cap is raised: an exchange the cap deferred goes out now, if the new cap covers what has been
 * spent today. Returns the new due time (now) when it woke the exchange, or null when nothing changed.
 */
fun CompanionEngine.wakeAfterCapRaise(capUsd: Double?): Long? {
    val now = clock.now()
    val due = dueAt() ?: return null
    if (due <= now) return null
    val latest = store.recentMessages(1).lastOrNull() ?: return null
    if (Notices.kind(latest) != NoticeKind.CAP_REACHED) return null
    val cap = capUsd?.takeIf { it.isFinite() && it > 0 } ?: return null
    if (router.spentToday() >= cap) return null
    store.put(CompanionEngine.KEY_DUE, now.toString())
    return now
}
