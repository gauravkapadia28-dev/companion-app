package com.companionapp.core

/** Round 4, A2.1/§4: search across the current topic only, stable, paged and grouped, with no hidden ceiling. */
object OptionSearch {
    enum class MatchKind(val rank: Int, val title: String) {
        LABEL(0, "In the name"),
        ALIAS(1, "Also called"),
        TEXT(2, "In the description"),
    }

    data class Hit(val option: OptionItem, val kind: MatchKind)

    /** Every matching option, labels before aliases before text; hard eligibility rules are never bypassed. */
    fun results(
        file: OptionFile,
        picks: Map<String, List<String>> = emptyMap(),
        age: Int? = null,
        relationshipKind: String = "",
        query: String,
    ): List<Hit> {
        val q = query.trim().lowercase().replace(Regex("\\s+"), " ")
        if (q.isEmpty()) return emptyList()
        val kind = relationshipKind.trim().lowercase().ifBlank { "close friend" }
        val pickedAll = picks.values.flatten()
        val hidden = OptionCatalog.hiddenParts(file.field, file, picks[file.field].orEmpty().toSet())
        return file.options.mapNotNull { o ->
            // Round 4, A4: legacy combined wordings and duplicate ids show only when already selected.
            if (o.legacy && o.id !in pickedAll) return@mapNotNull null
            if (o.part in hidden && o.id !in pickedAll) return@mapNotNull null
            val ageOk = age == null || ((o.whenRule.ageMin ?: 0) <= age && age <= (o.whenRule.ageMax ?: Int.MAX_VALUE))
            val needsOk = o.whenRule.needsAny.isEmpty() || o.whenRule.needsAny.any { it in pickedAll }
            val kindOk = o.whenRule.relationshipKinds.isEmpty() || o.whenRule.relationshipKinds.any { it.trim().lowercase() == kind }
            if (!(ageOk && needsOk && kindOk)) return@mapNotNull null
            val label = o.label.trim().lowercase()
            val aliases = o.aka.map { it.trim().lowercase() }
            val text = o.text.trim().lowercase()
            val match = when {
                label.startsWith(q) -> MatchKind.LABEL
                aliases.any { it.startsWith(q) } || aliases.any { it.contains(q) } -> MatchKind.ALIAS
                label.contains(q) -> MatchKind.LABEL
                text.contains(q) -> MatchKind.TEXT
                else -> null
            } ?: return@mapNotNull null
            Hit(o, match)
        }.sortedWith(compareBy<Hit> { it.kind.rank }.thenBy { file.options.indexOf(it.option) })
    }

    fun page(hits: List<Hit>, page: Int, pageSize: Int = PickerVisit.PAGE_SIZE): List<Hit> {
        if (pageSize <= 0 || page < 0) return emptyList()
        return hits.drop(page * pageSize).take(pageSize)
    }

    fun hasMore(hits: List<Hit>, page: Int, pageSize: Int = PickerVisit.PAGE_SIZE): Boolean =
        hits.size > (page + 1) * pageSize

    data class Group(val part: OptionPart, val hits: List<Hit>)

    /** Stable, grouped results in the file's part order. */
    fun grouped(file: OptionFile, hits: List<Hit>): List<Group> = file.parts.mapNotNull { part ->
        val inPart = hits.filter { it.option.part == part.id }
        if (inPart.isEmpty()) null else Group(part, inPart)
    }
}
