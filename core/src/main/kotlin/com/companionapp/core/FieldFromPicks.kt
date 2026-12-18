package com.companionapp.core

import kotlinx.coroutines.CancellationException

/** At most this many picks go into one request; the rest wait until the person trims the list. */
private const val MAX_PICKS = 12

/** The longest reply that replaces the joined texts, in characters. */
private const val MAX_REPLY = 400

/** A reply wrapped in a markdown fence, unwrapped the way [ProfileDraft.clean] unwraps one. */
private val fence = Regex("""^```[ \t]*[\w+-]*[ \t]*\n([\s\S]*?)```$""")

private fun unwrapFence(raw: String): String {
    val trimmed = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
    return (fence.matchEntire(trimmed)?.groupValues?.get(1) ?: trimmed.removeSurrounding("```")).trim()
}

/** [text] cut to [max] characters, at a word where there is one. */
private fun capAt(text: String, max: Int): String {
    if (text.length <= max) return text
    val cut = text.take(max)
    return cut.substringBeforeLast(' ').trim().ifBlank { cut.trim() }
}

/**
 * One or two sentences for [field], written from the picked options, or the plain joined texts when no model is
 * available. Never throws.
 */
suspend fun CompanionEngine.writeFromPicks(draft: CharacterCard, field: String): String {
    val ids = draft.picks[field].orEmpty()
    val file = behaviour().options[field]
    if (ids.isEmpty() || file == null) return ""
    val order = file.parts.map { it.id }
    val picked = ids.mapNotNull { file.byId(it) }.distinctBy { it.id }
        .sortedBy { order.indexOf(it.part).let { i -> if (i < 0) Int.MAX_VALUE else i } }
        .take(MAX_PICKS)
    if (picked.isEmpty()) return ""
    val plain = OptionFit.text(file, picked.map { it.id })
    return try {
        val system = fill(behaviour().prompt("field_from_picks_system"),
            mapOf("name" to name(draft), "user" to userName(draft)))
        val user = buildString {
            append("THE CARD\n")
            append(suggestContext(draft))
            append("\n\nFIELD: $field")
            append("\nPICKED OPTIONS:\n")
            picked.forEach { appendLine("- " + it.text.trim()) }
            append("Write one or two sentences for the field in its usual style, saying what the picks say and nothing else.")
        }
        val reply = router.call("field_from_picks", listOf(ChatMessage("system", system), ChatMessage("user", user)))
        capAt(unwrapFence(reply.text), MAX_REPLY).ifBlank { plain }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        plain
    }
}
