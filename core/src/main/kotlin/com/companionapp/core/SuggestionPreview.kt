package com.companionapp.core

/** Android text selections use UTF-16 offsets and may run backwards. */
object SuggestionPreview {
    fun preview(original: String, start: Int, end: Int, idea: String, current: String): String? {
        if (original != current || idea.isBlank() || start == end) return null
        fun boundary(i: Int) = i in 0..original.length &&
            !(i > 0 && i < original.length && original[i - 1].isHighSurrogate() && original[i].isLowSurrogate())
        if (!boundary(start) || !boundary(end)) return null
        return original.replaceRange(minOf(start, end), maxOf(start, end), idea)
    }
}
