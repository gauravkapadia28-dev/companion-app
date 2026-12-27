package com.companionapp.core

/** Offline search over saved details, field names, topic text and the Bio. */
object ProfileSearch {
    /** Blank values don't filter. [topic] is an [Entry.Topic] name; only exact tags and confirmed links count. */
    data class Filter(
        val topic: String = "",
        val tag: String = "",
        val personId: String = "",
        val unfiledOnly: Boolean = false,
        /** The other IDs of a joined person; see [CastMember.allIds]. */
        val alsoPersonIds: List<String> = emptyList(),
    ) {
        val active: Boolean get() = this != Filter()
    }

    sealed interface Hit {
        /**
         * One saved detail. [formerly] is set when an old field name matched; [earlier] when replaced wording did,
         * to be shown as Previously or Corrected beside the current text. [alsoInBio] groups its Bio passage here.
         */
        data class Detail(
            val entryId: String,
            val fieldId: String,
            val heading: String,
            val location: String,
            val snippet: String,
            val reasons: List<String>,
            val formerly: String? = null,
            val earlier: EarlierWording? = null,
            val alsoInBio: PassageState? = null,
        ) : Hit

        /** A field found by name that has no details yet. */
        data class Field(val fieldId: String, val heading: String, val location: String, val formerly: String?) : Hit

        /** Profile text outside saved details; [start] and [end] index into that topic's text, or the Bio. */
        data class Words(val topic: String, val snippet: String, val start: Int, val end: Int) : Hit
    }

    private val WORD = Regex("""[\p{L}\p{N}]+""")

    private fun words(text: String) = WORD.findAll(text.lowercase()).map { it.value }.toList()

    /** Every query word starts some word of the texts taken together. */
    private fun matches(query: List<String>, texts: List<String>): Boolean {
        val found = texts.flatMap(::words)
        return query.all { q -> found.any { it.startsWith(q) } }
    }

    private fun touches(query: List<String>, text: String): Boolean =
        words(text).let { w -> query.any { q -> w.any { it.startsWith(q) } } }

    /** [people] maps person IDs to their current names. */
    fun search(card: CharacterCard, query: String, filter: Filter = Filter(), people: Map<String, String> = emptyMap()): List<Hit> {
        val q = words(query)
        if (q.isEmpty() && !filter.active) return emptyList()
        val hits = mutableListOf<Hit>()
        val grouped = mutableListOf<IntRange>()

        for (e in card.profileEntries) {
            val field = ProfileDetails.field(card, e.fieldId)
            if (filter.unfiledOnly && field != null) continue
            if (filter.topic.isNotEmpty() && ProfileDetails.topicOf(card, e.fieldId) != filter.topic) continue
            if (filter.tag.isNotEmpty() && filter.tag !in e.tags) continue
            if (filter.personId.isNotEmpty() && (filter.alsoPersonIds + filter.personId).none { ProfileLink(LinkKind.PERSON, it) in e.links }) continue

            val names = e.links.filter { it.kind == LinkKind.PERSON }.mapNotNull { people[it.targetId] }
            val path = ProfileDetails.path(card, e.fieldId)
            val labels = path.map { it.label }
            val former = path.flatMap { it.formerLabels }
            val state = ProfileDetails.passageState(card, e)
            val passage = if (state is PassageState.Found) card.biography.substring(state.start, state.end) else ""
            val all = listOf(e.text, e.note, passage) + e.tags + labels + former + names + e.earlier.map { it.text }
            if (!matches(q, all)) continue

            fun hit(text: String) = q.isNotEmpty() && touches(q, text)
            val formerly = former.firstOrNull(::hit)
            val earlier = e.earlier.lastOrNull { hit(it.text) && !matches(q, listOf(e.text)) }
            val reasons = buildList {
                if (hit(e.text)) add("Wording")
                if (hit(e.note)) add("Note")
                e.tags.filter { hit(it) || it == filter.tag }.forEach { add("Tag: $it") }
                if (labels.any(::hit)) add("Field name")
                if (formerly != null) add("Formerly $formerly")
                names.filter(::hit).forEach { add("Linked to $it") }
                if (filter.personId.isNotEmpty()) people[filter.personId]?.let { add("Linked to $it") }
                if (earlier != null) add(if (earlier.change == WordingChange.PREVIOUSLY) "Previously" else "Corrected")
                if (!hit(e.text) && hit(passage)) add("In its Bio passage")
            }.distinct()
            val inBio = state.takeIf { it is PassageState.Found }
            if (state is PassageState.Found) grouped += state.start until state.end
            hits += Hit.Detail(
                e.id, field?.id.orEmpty(), field?.label ?: "Unfiled", ProfileDetails.location(card, e.fieldId),
                if (!hit(e.text) && hit(e.note)) e.note else e.text,
                reasons, formerly, earlier, inBio,
            )
        }

        if (q.isEmpty() || filter.tag.isNotEmpty() || filter.personId.isNotEmpty() || filter.unfiledOnly) return hits

        for (f in card.profileFields) {
            if (card.profileEntries.any { it.fieldId == f.id }) continue
            if (filter.topic.isNotEmpty() && ProfileDetails.topicOf(card, f.id) != filter.topic) continue
            if (!matches(q, listOf(f.label) + f.formerLabels)) continue
            hits += Hit.Field(f.id, f.label, ProfileDetails.location(card, f.id), f.formerLabels.firstOrNull { touches(q, it) })
        }

        for ((topic, field) in TOPIC_TEXT) {
            if (filter.topic.isNotEmpty() && topic != filter.topic) continue
            val prose = Facts.fieldValue(card, field)
            for ((start, end) in sentenceSpans(prose)) {
                val sentence = prose.substring(start, end)
                if (!matches(q, listOf(sentence))) continue
                if (field == "biography" && grouped.any { start <= it.last && end > it.first }) continue
                hits += Hit.Words(topic, sentence, start, end)
            }
            for (d in card.additionalDetails[field].orEmpty()) {
                if (matches(q, listOf(d.text))) hits += Hit.Words(topic, d.text, 0, 0)
            }
        }
        return hits
    }

    private val TOPIC_TEXT = listOf(
        "LIFE_SO_FAR" to "biography", "WEEK" to "work", "LOOKS" to "appearance", "PERSONALITY" to "personality",
        "VALUES" to "values", "INTERESTS" to "interests", "HOME" to "home", "FAMILY" to "family", "FRIENDS" to "friends",
    )

    private val SENTENCE = Regex("""[^\s][^\n]*?(?:[.!?](?=\s|$)|(?=\n)|$)""")

    private fun sentenceSpans(text: String): List<Pair<Int, Int>> =
        SENTENCE.findAll(text).map { it.range.first to it.range.last + 1 }.toList()
}
