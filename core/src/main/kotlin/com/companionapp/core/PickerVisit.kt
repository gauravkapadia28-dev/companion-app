package com.companionapp.core

import kotlin.random.Random

/**
 * Round 4, A2.1: the visible order belongs to one topic visit. A tap changes only the draft; it never
 * reshapes this list. Rows are rendered against the latest draft for their checkmark, so a checked item
 * stays under the finger and a second tap deselects in place.
 */
data class PickerVisit(
    /** Per question (part id): the stable ordered candidate ids for this visit. */
    val order: Map<String, List<String>>,
    /** Per part: how many ids of [order] are shown (starts at [PAGE_SIZE]). */
    val page: Map<String, Int> = emptyMap(),
) {
    fun visible(part: String): List<String> = order[part].orEmpty().take(page[part] ?: PAGE_SIZE)

    /** Show another [PAGE_SIZE] unseen ids for [part], appending without moving anything already shown. */
    fun showMore(part: String): PickerVisit {
        val total = order[part].orEmpty().size
        val shown = page[part] ?: PAGE_SIZE
        if (shown >= total) return this
        return copy(page = page + (part to minOf(total, shown + PAGE_SIZE)))
    }

    fun exhausted(part: String): Boolean = (page[part] ?: PAGE_SIZE) >= order[part].orEmpty().size

    /**
     * Refreshes unopened sections and appends newly eligible suggestions when inputs change, freezing
     * every id already visible. `Refresh ideas` rebuilds with a new seed instead.
     */
    fun withNewEligible(
        file: OptionFile,
        all: Map<String, OptionFile>,
        picks: Map<String, List<String>>,
        age: Int?,
        relationshipKind: String,
        prose: String = "",
        crossRules: CrossOptionRules = CrossOptionRules(),
    ): PickerVisit {
        val fresh = start(file, all, picks, age, relationshipKind, prose, crossRules = crossRules)
        val out = order.toMutableMap()
        for ((part, ids) in fresh.order) {
            val existing = out[part].orEmpty()
            // Every id already in the visit stays exactly where it is; only new eligible ids are appended.
            // A section that was never opened takes the refreshed order.
            out[part] = if (existing.isEmpty()) ids else (existing + ids.filter { it !in existing }).distinct()
        }
        return copy(order = out)
    }

    companion object {
        const val PAGE_SIZE = 8

        /**
         * Builds the order once per visit: direct matches to the current structured facts, then near
         * matches of the current picks, then authored order. Hard eligibility rules are never bypassed.
         * Selected ids are always in the order so they stay visible and can be unchecked in place.
         */
        fun start(
            file: OptionFile,
            all: Map<String, OptionFile>,
            picks: Map<String, List<String>>,
            age: Int?,
            relationshipKind: String,
            prose: String = "",
            seed: Long? = null,
            crossRules: CrossOptionRules = CrossOptionRules(),
        ): PickerVisit {
            val pickedIds = picks.values.flatten().toSet()
            val hidden = OptionCatalog.hiddenParts(file.field, file, picks[file.field].orEmpty().toSet(), prose)
                .toMutableSet()
            val picked = all.values.flatMap { f -> f.options.filter { it.id in pickedIds } }
            val nearOfPicks = picked.flatMap { it.near }.toSet()
            val blockers = OptionRules.possibleBlockers(picked, all, crossRules)
            val hints = OptionRules.FarHints(picked, all, crossRules)
            val kind = relationshipKind.trim().lowercase().ifBlank { "close friend" }
            val proseTokens = Words.tokens(prose).filter { it.length >= 3 }.toSet()
            val order = file.parts.filter { it.id !in hidden }.associate { part ->
                val inPart = file.options.filter { it.part == part.id }
                val eligible = inPart.filter { o ->
                    val selected = o.id in pickedIds
                    selected || (
                        // Legacy combined wordings and duplicate ids are kept for old profiles only.
                        !o.legacy &&
                            // Only a true exclusive state blocks; a legacy far edge is just a ranking hint.
                            blockers.none { p -> OptionRules.exclusive(p.id, o.id, all, crossRules) } &&
                            (age == null || ((o.whenRule.ageMin ?: 0) <= age && age <= (o.whenRule.ageMax ?: Int.MAX_VALUE))) &&
                            (o.whenRule.needsAny.isEmpty() || o.whenRule.needsAny.any { it in pickedIds }) &&
                            (o.whenRule.relationshipKinds.isEmpty() || o.whenRule.relationshipKinds.any { it.trim().lowercase() == kind })
                        )
                }
                val ranked = eligible.mapIndexed { index, o ->
                    val priority = when {
                        directMatch(o, proseTokens) -> 0
                        o.id in nearOfPicks || o.near.any { it in pickedIds } -> 1
                        hints.matches(o) -> 3
                        else -> 2
                    }
                    Triple(o, priority, index)
                }
                val sorted = if (seed == null) {
                    ranked.sortedWith(compareBy<Triple<OptionItem, Int, Int>> { it.second }.thenBy { it.third })
                } else {
                    val rnd = Random(seed)
                    ranked.groupBy { it.second }.toSortedMap().entries.flatMap { (_, group) ->
                        group.shuffled(rnd)
                    }
                }
                part.id to sorted.map { it.first.id }
            }
            return PickerVisit(order)
        }

        /** A direct match to the current facts: the option's label or an alias shares a meaningful word. */
        private fun directMatch(o: OptionItem, prose: Set<String>): Boolean {
            if (prose.isEmpty()) return false
            val labelWords = Words.tokens(o.label).toSet()
            val aliasWords = o.aka.flatMap { Words.tokens(it) }.toSet()
            return labelWords.any { it in prose && it.length >= 3 } || aliasWords.any { it in prose && it.length >= 3 }
        }
    }
}
