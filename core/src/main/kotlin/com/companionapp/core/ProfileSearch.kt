package com.companionapp.core

/**
 * B05: offline search over one character by wording, tag and person. Every entry keeps its own reference, so
 * two entries with the same label or words stay apart, a moved entry is found again and a removed one says so.
 * Nothing here calls a model or the web.
 */
object ProfileSearch {
    enum class Kind { FIELD, DETAIL, PERSON, TAG, CUSTOM_FIELD, SAVED_ENTRY, INTEREST }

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

    data class PassageHit(val ref: Ref, val title: String, val snippet: String, val tags: List<String> = emptyList(),
                          val badges: List<String> = emptyList())

    /** A result opened: the whole text holding it, where the passage is, and the field to edit it in. */
    data class Opened(val title: String, val full: String, val start: Int, val end: Int, val field: String?)

    private val textFields = listOf("name", "relationship", "meeting", "userName", "city", "age", "gender", "pronouns", "work",
        "appearance", "personality", "values", "interests", "biography", "home", "family", "friends")

    private fun splitTags(typed: String): List<String> =
        typed.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

    fun label(field: String): String = when (field) {
        "work" -> "Work & study"
        "relationship" -> "What they are to you"
        "meeting" -> "How you met"
        else -> EditorFields.byId(field)?.label ?: field.replaceFirstChar { it.uppercase() }
    }

    /** The values a field holds as written. The default relationship is not something the person wrote. */
    private fun written(card: CharacterCard, field: String): String {
        val value = SuggestFields.value(card, field)
        return if (field == "relationship" && value == CharacterCard().relationship) "" else value
    }

    /** Every tag on the character, each spelling once: personality tags and the ones typed on details. */
    fun tags(card: CharacterCard): List<String> =
        (splitTags(card.tags) + card.additionalDetails.values.flatten().flatMap { it.tags } +
            card.profileEntries.flatMap { it.tags }).distinctBy { it.lowercase() }

    fun index(card: CharacterCard, cast: List<CastMember> = emptyList()): List<PassageHit> = buildList {
        for (field in textFields) {
            val seen = mutableMapOf<String, Int>()
            for (sentence in Facts.sentences(written(card, field))) {
                val nth = seen.getOrElse(sentence) { 0 }
                seen[sentence] = nth + 1
                add(PassageHit(Ref(Kind.FIELD, field, sentence, nth), label(field), sentence))
            }
        }
        for ((topic, details) in card.additionalDetails) {
            for (detail in details) {
                add(PassageHit(Ref(Kind.DETAIL, detail.id), "${label(topic)} \u00b7 detail", detail.text, detail.tags))
            }
        }
        for (person in cast) {
            val about = listOf(person.relation, person.traits, person.notes).filter { it.isNotBlank() }
            add(PassageHit(Ref(Kind.PERSON, person.id), person.name, about.joinToString(" \u00b7 ").ifEmpty { "Person" }))
        }
        for (tag in splitTags(card.tags)) add(PassageHit(Ref(Kind.TAG, tag), "Personality tag", tag, listOf(tag)))
        for (interest in Interests.of(card)) {
            val snippet = listOf(interest.text, interest.enjoys, interest.often)
                .filter { it.isNotBlank() }
                .joinToString(" \u00b7 ")
            add(PassageHit(Ref(Kind.INTEREST, interest.id), label("interests"), snippet))
        }
    }

    private fun mentions(text: String, name: String): Boolean =
        name.isNotBlank() && Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(name.trim()) + "(?![\\p{L}\\p{N}])",
            RegexOption.IGNORE_CASE).containsMatchIn(text)

    /**
     * Entries matching every filter that is set. With nothing typed and no filter there is nothing to list.
     * [person] is a cast ID; passages that name them match, as does their own entry.
     */
    fun search(card: CharacterCard, cast: List<CastMember>, query: String,
               tag: String? = null, person: String? = null, unfiledOnly: Boolean = false,
               topic: String? = null): List<PassageHit> {
        val wanted = query.trim()
        if (wanted.isEmpty() && tag == null && person == null && !unfiledOnly && topic == null) return emptyList()
        // A restored filter can outlive its join. Pending links must not revive that filter.
        val who = person?.let { id -> cast.singleOrNull { it.id == id } ?: return emptyList() }
        val passages = if (unfiledOnly) emptyList() else index(card, cast).filter { hit ->
            val words = listOf(hit.title, hit.snippet) + hit.tags
            (wanted.isEmpty() || words.any { it.contains(wanted, ignoreCase = true) }) &&
                (tag == null || tag in hit.tags || mentions(hit.snippet, tag)) &&
                (person == null || (hit.ref.kind == Kind.PERSON && hit.ref.key == person) ||
                    (who != null && hit.ref.kind != Kind.PERSON && mentions(hit.snippet, who.name))) &&
                (topic == null || when (hit.ref.kind) {
                    Kind.FIELD -> EditorFields.topicFor(hit.ref.key)?.name == topic
                    Kind.INTEREST -> topic == Entry.Topic.INTERESTS.name
                    Kind.TAG -> topic == Entry.Topic.PERSONALITY.name
                    Kind.PERSON -> topic == Entry.Topic.FRIENDS.name || topic == Entry.Topic.FAMILY.name
                    Kind.DETAIL -> EditorFields.topicFor(SupplementalDetails.find(card, hit.ref.key)?.first.orEmpty())?.name == topic
                    else -> true
                })
        }
        if (card.profileFields.isEmpty() && card.profileEntries.isEmpty()) return passages
        val filter = Filter(topic = topic.orEmpty(), tag = tag.orEmpty(), personId = person.orEmpty(),
            unfiledOnly = unfiledOnly, alsoPersonIds = who?.allIds.orEmpty())
        val names = cast.flatMap { p -> (p.allIds + p.id).map { it to p.name } }.toMap()
        val saved = search(card, wanted, filter, names).mapNotNull { hit ->
            when (hit) {
                is Hit.Words -> null // Already indexed above with exact passage references.
                is Hit.Field -> PassageHit(Ref(Kind.CUSTOM_FIELD, hit.fieldId), hit.location,
                    hit.formerly?.let { "Formerly $it" } ?: "Empty field")
                is Hit.Detail -> PassageHit(Ref(Kind.SAVED_ENTRY, hit.entryId), hit.location,
                    (listOf(hit.snippet) + hit.reasons).joinToString(" · "),
                    badges = listOfNotNull(hit.earlier?.change?.let {
                        if (it == WordingChange.PREVIOUSLY) "Previously" else "Corrected"
                    }))
            }
        }
        // Number visually identical rows only. Navigation always uses the stored ID.
        val counts = saved.groupingBy { it.title to it.snippet }.eachCount()
        val seen = mutableMapOf<Pair<String, String>, Int>()
        return passages + saved.map { row ->
            val key = row.title to row.snippet
            val total = counts.getValue(key)
            if (total == 1) row else {
                val position = seen.getOrDefault(key, 0) + 1
                seen[key] = position
                row.copy(title = "${row.title} ($position of $total)")
            }
        }
    }

    /** Finds [ref] again in the current character, or null when its source is gone. */
    fun open(card: CharacterCard, cast: List<CastMember>, ref: Ref): Opened? = when (ref.kind) {
        Kind.FIELD -> {
            if (ref.nth < 0 || ref.passage.isEmpty()) null else {
                val full = written(card, ref.key)
                var at = -1
                var from = 0
                var occurrence = 0
                // Exact sentence matches only; fall back to the last surviving copy up to the nth.
                for (sentence in Facts.sentences(full)) {
                    val start = full.indexOf(sentence, from)
                    if (start < 0) break
                    val end = start + sentence.length
                    if (sentence == ref.passage) {
                        at = start
                        if (occurrence == ref.nth) break
                        occurrence++
                    }
                    from = end
                }
                if (at < 0) null else Opened(label(ref.key), full, at, at + ref.passage.length, ref.key)
            }
        }
        Kind.CUSTOM_FIELD -> ProfileDetails.field(card, ref.key)?.let { field ->
            val full = (listOf(field.label) + card.profileEntries.filter { it.fieldId == field.id }
                .map { it.text }).joinToString("\n")
            Opened(ProfileDetails.location(card, field.id), full, 0, field.label.length, null)
        }
        Kind.SAVED_ENTRY -> ProfileDetails.entry(card, ref.key)?.let { entry ->
            val source = (ProfileDetails.passageState(card, entry) as? PassageState.Found)?.let {
                "Bio: " + card.biography.substring(it.start, it.end)
            }
            val full = (listOfNotNull(entry.text, entry.note, entry.tags.joinToString(", "), source) +
                entry.earlier.map { if (it.change == WordingChange.PREVIOUSLY) "Previously: ${it.text}" else "Corrected: ${it.text}" }).filter { it.isNotBlank() }.joinToString("\n")
            Opened(ProfileDetails.location(card, entry.fieldId), full, 0, entry.text.length.coerceAtMost(full.length), null)
        }
        Kind.DETAIL -> SupplementalDetails.find(card, ref.key)?.let { (topic, detail) ->
            Opened("${label(topic)} \u00b7 detail", detail.text, 0, detail.text.length, topic)
        }
        Kind.PERSON -> cast.firstOrNull { it.id == ref.key }?.let { p ->
            val full = listOf(p.name, p.relation, p.traits, p.notes).filter { it.isNotBlank() }.joinToString("\n")
            Opened(p.name, full, 0, p.name.length.coerceAtMost(full.length), null)
        }
        Kind.TAG -> ref.key.takeIf { it in splitTags(card.tags) }?.let {
            Opened("Personality tag", it, 0, it.length, "personality")
        }
        Kind.INTEREST -> Interests.of(card).singleOrNull { it.id == ref.key }?.let { interest ->
            val full = listOf(interest.text, interest.enjoys, interest.often)
                .filter { it.isNotBlank() }
                .joinToString("\n")
            Opened(label("interests"), full, 0, interest.text.length.coerceAtMost(full.length), null)
        }
    }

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
