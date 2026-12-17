package com.companionapp.core

/** Index pairs in one longest common subsequence, in order. */
private fun <T> matches(a: List<T>, b: List<T>): List<Pair<Int, Int>> {
    if (a == b) return a.indices.map { it to it }
    if (a.isEmpty() || b.isEmpty()) return emptyList()
    val lengths = Array(a.size + 1) { IntArray(b.size + 1) }
    for (i in a.lastIndex downTo 0) {
        for (j in b.lastIndex downTo 0) {
            lengths[i][j] = if (a[i] == b[j]) 1 + lengths[i + 1][j + 1]
            else maxOf(lengths[i + 1][j], lengths[i][j + 1])
        }
    }
    val out = mutableListOf<Pair<Int, Int>>()
    var i = 0
    var j = 0
    while (i < a.size && j < b.size) {
        when {
            a[i] == b[j] -> { out += i to j; i++; j++ }
            lengths[i + 1][j] >= lengths[i][j + 1] -> i++
            else -> j++
        }
    }
    return out
}

object TextDiff {
    private val word = Regex("""\S+""")

    fun words(a: String, b: String): List<Pair<Char, String>> {
        val old = word.findAll(a).map { it.value }.toList()
        val new = word.findAll(b).map { it.value }.toList()
        return buildList {
            var i = 0
            var j = 0
            for ((oi, nj) in matches(old, new) + (old.size to new.size)) {
                while (i < oi) add('-' to old[i++])
                while (j < nj) add('+' to new[j++])
                if (oi < old.size) {
                    add('=' to old[i++])
                    j++
                }
            }
        }
    }
}

object EditGuard {
    internal val longFields = setOf("personality", "values", "interests", "biography", "home", "family", "friends", "work", "tags")

    private val sentence = Regex("""[^.!?\r\n]+[.!?]*|[.!?]+""")
    private val space = Regex("""\s+""")
    private data class Piece(val text: String, val gap: String, val end: Int)

    private fun pieces(s: String): List<Piece> {
        var end = 0
        return sentence.findAll(s).mapNotNull { match ->
            val text = match.value.trim()
            if (text.isEmpty()) return@mapNotNull null
            val start = match.range.first + match.value.indexOf(text)
            Piece(text, s.substring(end, start), start + text.length).also { end = it.end }
        }.toList()
    }

    fun sentences(s: String): List<String> = pieces(s).map { it.text }

    private fun normal(s: String) = s.lowercase().replace(space, " ")
    private fun content(s: String) = Words.tokens(s).filter { it.length > 3 && it !in Evolution.GENERIC }.toSet()

    fun keepUntouched(old: String, new: String, request: String): String {
        if (old.isBlank() || old == new) return new
        val a = pieces(old)
        val b = pieces(new)
        val asked = content(request)
        val anchors = matches(a.map { normal(it.text) }, b.map { normal(it.text) })
        return buildString {
            fun emit(text: String, gap: String) {
                if (isNotEmpty() && gap.isEmpty()) append(' ') else append(gap)
                append(text)
            }

            var i = 0
            var j = 0
            for ((oi, nj) in anchors + (a.size to b.size)) {
                // Between unchanged sentences, pair replacements in order. A surplus new sentence is an addition.
                while (i < oi) {
                    val original = a[i++]
                    val replacement = if (j < nj) b[j++] else null
                    val subject = content(original.text)
                    val proposed = replacement?.let { content(it.text) }.orEmpty()
                    val allowed = subject.any { it in asked } ||
                        (subject.any { it in proposed } && (proposed - subject).any { it in asked })
                    if (!allowed) emit(original.text, original.gap)
                    else if (replacement != null) emit(replacement.text, original.gap)
                }
                while (j < nj) {
                    val added = b[j++]
                    emit(added.text, added.gap)
                }
                if (oi < a.size) {
                    val original = a[i++]
                    val proposed = b[j++]
                    emit(original.text, original.gap.ifEmpty { proposed.gap })
                }
            }
            if (isNotEmpty()) append(old.substring(a.last().end))
        }
    }

    fun guard(before: Map<String, String>, edits: Map<String, String>, request: String, longFields: Set<String>,
              maxFields: Int): Pair<Map<String, String>, List<String>> {
        val notes = mutableListOf<String>()
        val changed = mutableMapOf<String, String>()
        for ((field, value) in edits) {
            val old = before[field].orEmpty()
            val kept = if (field in longFields) keepUntouched(old, value, request) else value
            val label = field.replaceFirstChar { it.uppercaseChar() }
            if (kept != value) {
                notes += if (kept == old) "Left $label as it was: the request wasn't about it."
                else "Kept some of $label unchanged: the request wasn't about that text."
            }
            if (kept != old) changed[field] = kept
        }
        if (changed.size <= maxFields) return changed to notes

        val asked = content(request)
        val keep = changed.keys.sortedByDescending { field ->
            content("$field ${before[field].orEmpty()}").count { it in asked }
        }.take(maxFields.coerceAtLeast(0)).toSet()
        for (field in changed.keys - keep) {
            val label = field.replaceFirstChar { it.uppercaseChar() }
            notes += "Left $label as it was: the other edits were more relevant to this proposal."
        }
        return changed.filterKeys { it in keep } to notes
    }
}
