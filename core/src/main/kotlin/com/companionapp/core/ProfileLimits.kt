package com.companionapp.core

/** Word limits on answers written in full. Longer text stays in the draft; it only can't be saved for use. */
object ProfileLimits {
    val WORDS: Map<String, Int> = mapOf("biography" to 2_000, "relationship" to 50, "meeting" to 100)

    /** Where each limited field can be shortened, the usual place first. */
    private val TOPICS = mapOf(
        "biography" to listOf(Entry.Topic.LIFE_SO_FAR, Entry.Topic.BASICS),
        "relationship" to listOf(Entry.Topic.RELATIONSHIP),
        "meeting" to listOf(Entry.Topic.RELATIONSHIP),
    )
    private val NAMES = mapOf("biography" to "The Bio", "relationship" to "Who they are to you", "meeting" to "How you met")

    data class Over(val field: String, val excess: Int) {
        val topics: List<Entry.Topic> get() = TOPICS.getValue(this.field)
        val message: String get() =
            "${NAMES.getValue(this.field)} is ${words(excess)} over its limit of ${WORDS.getValue(this.field)}. Shorten it to save; everything you wrote is still here."
    }

    /** Count a whitespace-separated token once, at its first letter or digit. */
    fun count(text: String): Int {
        var total = 0
        var counted = false
        for (c in text) {
            if (c.isWhitespace()) counted = false
            else if (!counted && c.isLetterOrDigit()) {
                counted = true
                total++
            }
        }
        return total
    }

    fun excess(field: String, text: String): Int = WORDS[field]?.let { (count(text) - it).coerceAtLeast(0) } ?: 0

    /** The count shown beside [field] while writing, or null when it has no limit. */
    fun line(field: String, text: String): String? {
        val limit = WORDS[field] ?: return null
        val count = count(text)
        val over = count - limit
        return "$count of $limit words" + if (over <= 0) "" else ". Cut ${words(over)} to save."
    }

    /**
     * The first answer too long to save, or null. An answer that is unchanged since [before] never blocks,
     * so a long one saved earlier doesn't hold up an edit somewhere else.
     */
    fun over(after: CharacterCard, before: CharacterCard? = null): Over? = WORDS.keys.firstNotNullOfOrNull { field ->
        val text = SuggestFields.value(after, field)
        if (before != null && SuggestFields.value(before, field) == text) null
        else excess(field, text).takeIf { it > 0 }?.let { Over(field, it) }
    }

    private fun words(n: Int) = if (n == 1) "1 word" else "$n words"
}
