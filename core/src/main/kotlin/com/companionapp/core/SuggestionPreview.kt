package com.companionapp.core

/** Android text selections use UTF-16 offsets and may run backwards. */
object SuggestionPreview {
    private fun entries(value: String) = Regex("[^,]+").findAll(value).filter { it.value.isNotBlank() }

    fun listLabels(value: String) = entries(value).map { it.value.trim() }.toList()

    /** Use the same nonblank entry order as the event editor, including duplicate names. */
    fun listPreview(value: String, index: Int?, idea: String): String? {
        val item = idea.trim()
        if (item.isEmpty() || ',' in item) return null
        if (index == null) return when {
            value.isBlank() -> item
            value.trimEnd().endsWith(',') -> value.trimEnd() + " " + item
            else -> "$value, $item"
        }
        if (index < 0) return null
        val match = entries(value).elementAtOrNull(index) ?: return null
        val start = match.range.first + match.value.indexOfFirst { !it.isWhitespace() }
        return value.replaceRange(start, start + match.value.trim().length, item)
    }

    fun preview(original: String, start: Int, end: Int, idea: String, current: String): String? {
        if (start == end) return null
        return replace(original, start, end, idea, current)
    }

    fun insert(original: String, offset: Int, idea: String, current: String): String? =
        replace(original, offset, offset, idea, current)

    private fun replace(original: String, start: Int, end: Int, idea: String, current: String): String? {
        if (original != current || idea.isBlank()) return null
        fun boundary(i: Int) = i in 0..original.length &&
            !(i > 0 && i < original.length && original[i - 1].isHighSurrogate() && original[i].isLowSurrogate())
        if (!boundary(start) || !boundary(end)) return null
        return original.replaceRange(minOf(start, end), maxOf(start, end), idea)
    }
}
