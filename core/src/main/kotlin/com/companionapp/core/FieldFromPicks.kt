package com.companionapp.core

import kotlinx.coroutines.CancellationException

/**
 * Picks per request (round 3, B2). This is a processing bound, not a stored or drafting limit: every selected
 * option is drafted, in as many bounded batches as it takes, then merged deterministically.
 */
private const val BATCH_PICKS = 12

/** The longest reply that replaces a batch's joined texts, in characters. */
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

data class FieldDraftResult(val text: String, val notice: String? = null, val usedFallback: Boolean = false)

/**
 * One or two sentences for [field], written from every picked option in bounded batches (grouped by part, at
 * most [BATCH_PICKS] per request) and merged deterministically. Every pick is preserved: a batch whose model
 * call fails, is capped or comes back blank falls back to that batch's plain joined texts, and the plain
 * fallback lists all of them. Never throws (except cancellation).
 */
suspend fun CompanionEngine.writeFromPicksResult(draft: CharacterCard, field: String): FieldDraftResult {
    val ids = draft.picks[field].orEmpty()
    val file = behaviour().options[field]
    if (ids.isEmpty() || file == null) return FieldDraftResult("")
    val order = file.parts.map { it.id }
    val picked = ids.mapNotNull { file.byId(it) ?: OptionInterest.legacyItem(it, file) }.distinctBy { it.id }
        .sortedBy { order.indexOf(it.part).let { i -> if (i < 0) Int.MAX_VALUE else i } }
    if (picked.isEmpty()) return FieldDraftResult("")
    val batches = picked.chunked(BATCH_PICKS)
    val system = fill(behaviour().prompt("field_from_picks_system"),
        mapOf("name" to name(draft), "user" to userName(draft)))
    val context = suggestContext(draft)
    var capped = false
    var notice: String? = null
    var usedFallback = false
    val all = behaviour().options
    val parts = batches.map { batch ->
        val plain = OptionFit.text(file, batch.map { it.id }, all = all, frequency = draft.interestFrequency)
        if (capped) return@map plain
        val user = buildString {
            append("THE CARD\n")
            append(context)
            append("\n\nFIELD: $field")
            append("\nPICKED OPTIONS:\n")
            batch.forEach { item ->
                val frequency = if (field == "interests" && item.part != "depth")
                    OptionInterest.sentence(OptionFit.frequencyOf(draft.picks, draft.interestFrequency, item.id, all)).trim()
                else ""
                appendLine("- " + listOf(item.text.trim(), frequency).filter { it.isNotEmpty() }.joinToString(" "))
            }
            append("Write one or two sentences for the field in its usual style, saying what the picks say and nothing else.")
        }
        try {
            val reply = router.call("field_from_picks", listOf(ChatMessage("system", system), ChatMessage("user", user)))
            capAt(unwrapFence(reply.text), MAX_REPLY).ifBlank { plain }
        } catch (e: CancellationException) {
            throw e
        } catch (e: CapReachedException) {
            capped = true
            notice = SuggestErrors.capMessage(e.cap)
            usedFallback = true
            plain
        } catch (e: NoProviderException) {
            notice = e.message
            usedFallback = true
            plain
        } catch (_: Exception) {
            notice = "Couldn't rewrite with AI; joined your choices directly instead."
            usedFallback = true
            plain
        }
    }
    val text = parts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
    return FieldDraftResult(text, notice, usedFallback)
}

suspend fun CompanionEngine.writeFromPicks(draft: CharacterCard, field: String): String =
    writeFromPicksResult(draft, field).text
