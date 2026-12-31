package com.companionapp.core

/** What replies may use from the saved details. Only current wording is offered as current. */
object ProfileReplies {
    /** The selective-context field for details that sit under no topic with its own line. */
    const val OTHER = "details"

    /** [field] is a selective-context field; [matchText] adds names and tags for relevance only. */
    data class Detail(val id: String, val field: String, val text: String, val matchText: String)

    private val FIELD_FOR_TOPIC = mapOf(
        "WEEK" to "work", "LOOKS" to "appearance", "VALUES" to "values", "INTERESTS" to "interests",
        "LIFE_SO_FAR" to "biography", "HOME" to "home", "FAMILY" to "family", "FRIENDS" to "friends",
    )

    private fun sentence(text: String): String {
        val t = text.trim().replace(Regex("\\s+"), " ")
        return if (t.isEmpty() || t.last() in ".!?…\"'”’") t else "$t."
    }

    /**
     * One fact per saved detail, plus one for its note. A wording that used to be true travels with the current one,
     * labelled as past; a mistaken wording is never offered.
     */
    fun facts(card: CharacterCard, people: Map<String, String> = emptyMap()): List<Detail> =
        card.profileEntries.filterNot { it.attributionPending }.flatMap { e ->
            val field = FIELD_FOR_TOPIC[ProfileDetails.topicOf(card, e.fieldId)] ?: OTHER
            val names = e.links.filter { it.kind == LinkKind.PERSON }.mapNotNull { people[it.targetId] }
            val match = (names + e.tags + ProfileDetails.path(card, e.fieldId).map { it.label }).joinToString(" ")
            val past = e.earlier.filter { it.change == WordingChange.PREVIOUSLY }
                .joinToString("") { " (Before, no longer true: ${sentence(it.text)})" }
            listOf("entry:${e.id}" to sentence(e.text) + past, "entry:${e.id}:note" to sentence(e.note))
                .filter { it.second.isNotEmpty() }
                .map { (id, text) -> Detail(id, field, text, "$text $match") }
        }

    /**
     * Sentences (normalised) that repeat a replaced or mistaken wording, including the Bio passage a changed detail
     * came from. They stay in the card but are not sent as current.
     */
    fun outdatedWording(card: CharacterCard): Set<String> {
        val current = card.profileEntries.flatMap { Facts.sentences(it.text) }.map { Facts.normalize(it) }.toSet()
        return card.profileEntries.filter { it.earlier.isNotEmpty() }.flatMap { e ->
            e.earlier.flatMap { Facts.sentences(it.text) } + Facts.sentences(e.passage?.text.orEmpty())
        }.map { Facts.normalize(it) }.filter { it !in current }.toSet()
    }

    /** [prose] unchanged unless it holds an outdated sentence. */
    fun withoutOutdated(prose: String, outdated: Set<String>): String {
        val sentences = Facts.sentences(prose)
        if (outdated.isEmpty() || sentences.none { Facts.normalize(it) in outdated }) return prose
        return sentences.filterNot { Facts.normalize(it) in outdated }.joinToString(" ")
    }

    private val PROSE = listOf("work", "home", "family", "friends", "personality", "values", "interests", "biography", "appearance")

    /** [card] with only what still holds in its written fields: nothing outdated, and no interest they have left behind. */
    fun current(card: CharacterCard): CharacterCard {
        val outdated = outdatedWording(card)
        val kept = PROSE.fold(card) { c, f ->
            val written = SuggestFields.value(c, f)
            withoutOutdated(written, outdated).let { if (it == written) c else SuggestFields.apply(c, f, it) }
        }
        return Interests.unwithdrawn(card, kept.interests).let { if (it == kept.interests) kept else kept.copy(interests = it) }
    }
}
