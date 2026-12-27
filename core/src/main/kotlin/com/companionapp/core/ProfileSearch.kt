package com.companionapp.core

/**
 * B05: offline search over one character by wording, tag and person. Every entry keeps its own reference, so
 * two entries with the same label or words stay apart, a moved entry is found again and a removed one says so.
 * Nothing here calls a model or the web.
 */
object ProfileSearch {
    enum class Kind { FIELD, DETAIL, PERSON, TAG }

    /**
     * [key] is the field, detail ID, person ID or tag. For a field, [passage] is the sentence and [nth] tells
     * two identical sentences apart.
     */
    data class Ref(val kind: Kind, val key: String, val passage: String = "", val nth: Int = 0) {
        fun encode(): String = listOf(kind.name, key, nth.toString(), passage).joinToString(SEPARATOR)

        companion object {
            private const val SEPARATOR = "\u001f"

            fun decode(raw: String): Ref? {
                val parts = raw.split(SEPARATOR, limit = 4)
                if (parts.size != 4) return null
                val kind = Kind.entries.firstOrNull { it.name == parts[0] } ?: return null
                return Ref(kind, parts[1], parts[3], parts[2].toIntOrNull() ?: 0)
            }
        }
    }

    data class Hit(val ref: Ref, val title: String, val snippet: String, val tags: List<String> = emptyList())

    /** A result opened: the whole text holding it, where the passage is, and the field to edit it in. */
    data class Opened(val title: String, val full: String, val start: Int, val end: Int, val field: String?)

    private val textFields = listOf("name", "relationship", "userName", "city", "age", "pronouns", "work",
        "appearance", "personality", "values", "interests", "biography", "home", "family", "friends")

    private fun splitTags(typed: String): List<String> =
        typed.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

    fun label(field: String): String = when (field) {
        "work" -> "Their week"
        "relationship" -> "What they are to you"
        else -> EditorFields.byId(field)?.label ?: field.replaceFirstChar { it.uppercase() }
    }

    /** The values a field holds as written. The default relationship is not something the person wrote. */
    private fun written(card: CharacterCard, field: String): String {
        val value = SuggestFields.value(card, field)
        return if (field == "relationship" && value == CharacterCard().relationship) "" else value
    }

    /** Every tag on the character, each spelling once: personality tags and the ones typed on details. */
    fun tags(card: CharacterCard): List<String> =
        (splitTags(card.tags) + card.additionalDetails.values.flatten().flatMap { it.tags }).distinct()

    fun index(card: CharacterCard, cast: List<CastMember> = emptyList()): List<Hit> = buildList {
        for (field in textFields) {
            val seen = mutableMapOf<String, Int>()
            for (sentence in Facts.sentences(written(card, field))) {
                val nth = seen.getOrElse(sentence) { 0 }
                seen[sentence] = nth + 1
                add(Hit(Ref(Kind.FIELD, field, sentence, nth), label(field), sentence))
            }
        }
        for ((topic, details) in card.additionalDetails) {
            for (detail in details) {
                add(Hit(Ref(Kind.DETAIL, detail.id), "${label(topic)} \u00b7 detail", detail.text, detail.tags))
            }
        }
        for (person in cast) {
            val about = listOf(person.relation, person.traits, person.notes).filter { it.isNotBlank() }
            add(Hit(Ref(Kind.PERSON, person.id), person.name, about.joinToString(" \u00b7 ").ifEmpty { "Person" }))
        }
        for (tag in splitTags(card.tags)) add(Hit(Ref(Kind.TAG, tag), "Personality tag", tag, listOf(tag)))
    }

    private fun mentions(text: String, name: String): Boolean =
        name.isNotBlank() && Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(name.trim()) + "(?![\\p{L}\\p{N}])",
            RegexOption.IGNORE_CASE).containsMatchIn(text)

    /**
     * Entries matching every filter that is set. With nothing typed and no filter there is nothing to list.
     * [person] is a cast ID; passages that name them match, as does their own entry.
     */
    fun search(card: CharacterCard, cast: List<CastMember>, query: String,
               tag: String? = null, person: String? = null): List<Hit> {
        val wanted = query.trim()
        if (wanted.isEmpty() && tag == null && person == null) return emptyList()
        val who = person?.let { id -> cast.firstOrNull { it.id == id } }
        return index(card, cast).filter { hit ->
            val words = listOf(hit.title, hit.snippet) + hit.tags
            (wanted.isEmpty() || words.any { it.contains(wanted, ignoreCase = true) }) &&
                (tag == null || tag in hit.tags || mentions(hit.snippet, tag)) &&
                (person == null || (hit.ref.kind == Kind.PERSON && hit.ref.key == person) ||
                    (who != null && hit.ref.kind != Kind.PERSON && mentions(hit.snippet, who.name)))
        }
    }

    /** Finds [ref] again in the current character, or null when its source is gone. */
    fun open(card: CharacterCard, cast: List<CastMember>, ref: Ref): Opened? = when (ref.kind) {
        Kind.FIELD -> {
            val full = written(card, ref.key)
            var at = -1
            var from = 0
            // The nth copy of the sentence; when one of two copies has gone, the remaining one.
            for (i in 0..ref.nth) {
                val next = if (ref.passage.isEmpty()) -1 else full.indexOf(ref.passage, from)
                if (next < 0) break
                at = next
                from = next + ref.passage.length
            }
            if (at < 0) null else Opened(label(ref.key), full, at, at + ref.passage.length, ref.key)
        }
        Kind.DETAIL -> SupplementalDetails.find(card, ref.key)?.let { (topic, detail) ->
            Opened("${label(topic)} \u00b7 detail", detail.text, 0, detail.text.length, topic)
        }
        Kind.PERSON -> cast.firstOrNull { it.id == ref.key }?.let { p ->
            val full = listOf(p.name, p.relation, p.traits, p.notes).filter { it.isNotBlank() }.joinToString("\n")
            Opened(p.name, full, 0, p.name.length.coerceAtMost(full.length), null)
        }
        Kind.TAG -> ref.key.takeIf { it in tags(card) }?.let {
            Opened("Personality tag", it, 0, it.length, "personality")
        }
    }
}
