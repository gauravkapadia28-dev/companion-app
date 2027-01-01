package com.companionapp.core

/**
 * Round 4, A4: per-interest frequency replacing the 900 generated depth options.
 *
 * An interest is chosen once; its frequency is stored explicitly beside the picks
 * (`CharacterCard.interestFrequency`), never generated into the catalogue on startup. Old profiles carry
 * `interests_depth_auto_<slug>_sometimes|weekly|daily` ids: they resolve here to their original wording
 * ("often" for `sometimes`, never "occasionally") until the owner edits them.
 */
object OptionInterest {
    const val UNSPECIFIED = ""
    const val OCCASIONALLY = "occasionally"
    const val WEEKLY = "weekly"
    const val MOST_DAYS = "most_days"
    const val OFTEN_LEGACY = "often_legacy"

    data class Choice(val key: String, val label: String, val sentence: String)

    val CHOICES = listOf(
        Choice(UNSPECIFIED, "Unspecified", ""),
        Choice(OCCASIONALLY, "Occasionally", " They do it now and then."),
        Choice(WEEKLY, "Weekly", " They keep it up weekly."),
        Choice(MOST_DAYS, "Most days", " They do it most days."),
        Choice(OFTEN_LEGACY, "Often (legacy)", " They do it often."),
    )

    /** The values an owner can choose. [OFTEN_LEGACY] is only ever read from an old profile. */
    val SELECTABLE: List<Choice> = CHOICES.filter { it.key != OFTEN_LEGACY }

    fun label(key: String): String = CHOICES.firstOrNull { it.key == key }?.label.orEmpty()
    fun sentence(key: String): String = CHOICES.firstOrNull { it.key == key }?.sentence.orEmpty()

    const val LEGACY_PREFIX = "interests_depth_auto_"
    private val LEGACY_LEVELS = listOf(
        Triple("sometimes", OFTEN_LEGACY, " often" to " They do it often."),
        Triple("weekly", WEEKLY, " weekly" to " They keep it up weekly."),
        Triple("daily", MOST_DAYS, " daily" to " They do it most days."),
    )

    /** The slug the old generator used for a base interest id. */
    fun slugOf(baseId: String): String = baseId.removePrefix("interests_").replace(Regex("[^a-z0-9_]"), "_")

    fun legacyId(baseId: String, suffix: String): String = LEGACY_PREFIX + slugOf(baseId) + "_" + suffix

    fun legacyIds(baseId: String): List<String> = LEGACY_LEVELS.map { legacyId(baseId, it.first) }

    /** (base interest id, frequency key, base option) for an old generated depth id, or null. */
    fun parseLegacy(id: String, file: OptionFile): Triple<String, String, OptionItem>? {
        if (!id.startsWith(LEGACY_PREFIX) || file.field != "interests") return null
        val rest = id.removePrefix(LEGACY_PREFIX)
        val level = LEGACY_LEVELS.firstOrNull { rest.endsWith("_" + it.first) } ?: return null
        val slug = rest.removeSuffix("_" + level.first)
        val base = file.options.firstOrNull { it.part != "depth" && slugOf(it.id) == slug } ?: return null
        return Triple(base.id, level.second, base)
    }

    fun isLegacyAuto(id: String, file: OptionFile): Boolean = parseLegacy(id, file) != null

    /**
     * The option an old generated depth id used to be, word for word as the old generator produced it
     * (label capped at 40, text capped at 90). It is never added to the catalogue.
     */
    fun legacyItem(id: String, file: OptionFile): OptionItem? {
        val (_, _, base) = parseLegacy(id, file) ?: return null
        val rest = id.removePrefix(LEGACY_PREFIX)
        val level = LEGACY_LEVELS.firstOrNull { rest.endsWith("_" + it.first) } ?: return null
        val significant = base.label.trim().split(Regex("\\s+"))
            .map { it.trim(',', '.', '?', '!', '(', ')') }.filter { it.length > 2 }
            .ifEmpty { listOf(base.label.trim().take(12)) }
        val baseLabel = significant.take(2).joinToString(" ").take(22).trimEnd()
        val baseText = base.text.trim().trimEnd('.')
        var text = (baseText + level.third.second).trim()
        if (text.length > OptionValidator.TEXT_MAX) text = text.take(OptionValidator.TEXT_MAX - 1).trimEnd() + "."
        val label = (baseLabel + level.third.first).take(OptionValidator.LABEL_MAX)
        return OptionItem(id = id, part = "depth", label = label, text = text, legacy = true)
    }

    /** The frequency an old profile already carries for [interestId] in its picks, or [UNSPECIFIED]. */
    fun frequencyFromLegacy(picks: List<String>, interestId: String, file: OptionFile): String {
        for (id in picks) {
            val parsed = parseLegacy(id, file) ?: continue
            if (parsed.first == interestId) return parsed.second
        }
        return UNSPECIFIED
    }
}

/**
 * Round 4, A4: the approved selection rules, encoded centrally by stable identity and same-scope
 * semantics. A legacy `far` edge is only a ranking hint and an optional "Do both apply?" prompt; it never
 * removes, disables or hides a value. True exclusions (exclusive states), approved compatible pairs and
 * the one review pair live here and are applied the same way in browsing, search and imported picks.
 */
object OptionRules {
    enum class Verdict { COMPATIBLE, EXCLUSIVE, SOFT_TENSION, REVIEW, DEFAULT, NONE }

    private fun pair(a: String, b: String): Pair<String, String> = if (a <= b) a to b else b to a

    /** Approved compatible pairs: no warning, no ranking penalty, no blocking. */
    private val COMPATIBLE_PAIRS: Set<Pair<String, String>> = setOf(
        pair("family_big_joint", "home_lives_alone"),
        pair("friend_touch_voice_notes", "friend_touch_monthly"),
        pair("home_inside_spare", "home_inside_plants"),
        pair("home_pets_none", "home_pets_street_dogs"),
        pair("values_duty_elder", "values_matters_freedom"),
        pair("values_matters_adventure", "values_matters_peace"),
        pair("values_matters_honesty", "values_matters_status"),
        pair("work_setup_night_shifts", "home_with_young_kids"),
        pair("work_seniority_retired", "work_job_student"),
        pair("work_feel_love", "work_feel_leaving"),
        pair("work_feel_love", "work_feel_stuck"),
    )

    /** Ambiguous scope: check whether both refer to the same subject and period; never presume they do. */
    private val REVIEW_PAIRS: Set<Pair<String, String>> = setOf(
        pair("family_parents_nearby", "family_parents_died"),
    )

    /** Living alone, including the narrow form introduced by the A4 split. */
    val LIVES_ALONE: Set<String> = setOf("home_lives_alone", "home_lives_alone_only")

    /** No pets of their own. */
    val NO_PETS: Set<String> = setOf("home_pets_none")

    /** Only child, exclusive with any asserted sibling in the same family scope. */
    val SIBLINGS_ONLY: Set<String> = setOf("family_siblings_only")

    /** home.with ids that do not mean someone else shares the address. */
    private val NOT_CO_RESIDENT: Set<String> = setOf(
        "home_lives_alone", "home_lives_alone_only", "home_lives_alone_likes", "home_with_partner_apart",
    )

    /** home.pets ids that are not a pet owned in this household (feeding, hoping, elsewhere, none). */
    private val PET_NOT_OWNED: Set<String> = setOf(
        "home_pets_none", "home_pets_street_dogs", "home_pets_birds_window", "home_pets_neighbourhood_strays",
        "home_pets_dog_at_parents", "home_pets_asking_landlord", "home_pets_no_time", "home_pets_allergic",
        "home_pets_fostering", "home_pets_too_small_flat", "home_pets_building_rules", "home_pets_plants_only",
    )

    /**
     * Round 4, A4: hair colour allows one base colour; streaks, ends, roots and greying details coexist
     * with it. All other options in the appearance hair_colour part are base colours.
     */
    val HAIR_COLOUR_ACCENTS: Set<String> = setOf(
        "appearance_hair_colour_silver_streak", "appearance_hair_colour_bleached_ends",
        "appearance_hair_colour_henna_ends", "appearance_hair_grey", "appearance_hair_colour_grey_early",
    )

    private fun hairBase(id: String, part: Pair<String, String>?): Boolean =
        part != null && part.first == "appearance" && part.second == "hair_colour" && id !in HAIR_COLOUR_ACCENTS

    fun find(id: String, all: Map<String, OptionFile>): OptionItem? {
        all.values.firstNotNullOfOrNull { it.byId(id) }?.let { return it }
        val interests = all["interests"] ?: return null
        return OptionInterest.legacyItem(id, interests)
    }

    private fun partOf(id: String, all: Map<String, OptionFile>): Pair<String, String>? {
        val item = OptionRules.find(id, all) ?: return null
        val field = all.values.firstOrNull { f -> f.byId(item.id) != null || OptionInterest.legacyItem(item.id, f) != null }?.field
            ?: return null
        return field to item.part
    }

    private fun allOptionRules(all: Map<String, OptionFile>, crossRules: CrossOptionRules): List<OptionRule> =
        all.values.flatMap { it.rules } + crossRules.rules

    private fun selectorMatchesItem(selector: String, id: String, item: OptionItem?): Boolean = when {
        selector.startsWith("tag:") -> false
        selector.startsWith("id:") -> id == selector.removePrefix("id:")
        selector.startsWith("part:") -> item != null && item.part == selector.removePrefix("part:")
        else -> id == selector
    }

    private fun itemSatisfiesCondition(rule: OptionRule, id: String, item: OptionItem?): Boolean {
        if (rule.whenAll.isEmpty() && rule.whenAny.isEmpty()) return false
        val allOk = rule.whenAll.all { selectorMatchesItem(it, id, item) }
        val anyOk = rule.whenAny.isEmpty() || rule.whenAny.any { selectorMatchesItem(it, id, item) }
        return allOk && anyOk
    }

    private fun itemMatchesTargets(rule: OptionRule, id: String, item: OptionItem?): Boolean =
        rule.targets.any { selectorMatchesItem(it, id, item) }

    private fun ruleMatchesPair(rule: OptionRule, a: String, b: String, all: Map<String, OptionFile>): Boolean {
        val ia = find(a, all)
        val ib = find(b, all)
        return (itemSatisfiesCondition(rule, a, ia) && itemMatchesTargets(rule, b, ib)) ||
            (itemSatisfiesCondition(rule, b, ib) && itemMatchesTargets(rule, a, ia))
    }

    private fun matchingRule(
        a: String, b: String, type: String, all: Map<String, OptionFile>, crossRules: CrossOptionRules,
    ): OptionRule? {
        if (a == b) return null
        return allOptionRules(all, crossRules).firstOrNull { it.type == type && ruleMatchesPair(it, a, b, all) }
    }

    private fun mutexGroupOf(a: String, b: String, all: Map<String, OptionFile>): OptionGroup? {
        if (a == b) return null
        for (file in all.values) {
            val ia = file.byId(a) ?: continue
            val ib = file.byId(b) ?: continue
            if (ia.mutexGroups.isEmpty() || ib.mutexGroups.isEmpty()) continue
            val shared = ia.mutexGroups.filter { it in ib.mutexGroups }
            if (shared.isEmpty()) continue
            file.groups.firstOrNull { it.kind == "mutex" && it.id in shared }?.let { return it }
        }
        return null
    }

    private fun selectorSatisfiedByState(
        selector: String, picked: Set<String>, pickedTagIds: Set<String>, all: Map<String, OptionFile>,
    ): Boolean = when {
        selector.startsWith("tag:") -> selector.removePrefix("tag:") in pickedTagIds
        selector.startsWith("id:") -> selector.removePrefix("id:") in picked
        selector.startsWith("part:") -> {
            val part = selector.removePrefix("part:")
            picked.any { find(it, all)?.part == part }
        }
        else -> selector in picked
    }

    private fun conditionSatisfiedByState(
        rule: OptionRule, picked: Set<String>, pickedTagIds: Set<String>, all: Map<String, OptionFile>,
    ): Boolean {
        if (rule.whenAll.isEmpty() && rule.whenAny.isEmpty()) return false
        val allOk = rule.whenAll.all { selectorSatisfiedByState(it, picked, pickedTagIds, all) }
        val anyOk = rule.whenAny.isEmpty() || rule.whenAny.any { selectorSatisfiedByState(it, picked, pickedTagIds, all) }
        return allOk && anyOk
    }

    private fun selectorContributors(
        selector: String, picked: Set<String>, pickedTagIds: Set<String>, all: Map<String, OptionFile>,
    ): List<String> = when {
        selector.startsWith("tag:") ->
            selector.removePrefix("tag:").takeIf { it in pickedTagIds }?.let { listOf(it) }.orEmpty()
        selector.startsWith("id:") ->
            selector.removePrefix("id:").takeIf { it in picked }?.let { listOf(it) }.orEmpty()
        selector.startsWith("part:") -> {
            val part = selector.removePrefix("part:")
            picked.filter { find(it, all)?.part == part }
        }
        else -> if (selector in picked) listOf(selector) else emptyList()
    }

    private fun itemSatisfiesConditionWithTags(
        rule: OptionRule, id: String, item: OptionItem?, pickedTagIds: Set<String>,
    ): Boolean {
        if (rule.whenAll.isEmpty() && rule.whenAny.isEmpty()) return false
        fun matches(sel: String): Boolean = if (sel.startsWith("tag:")) {
            sel.removePrefix("tag:") in pickedTagIds
        } else selectorMatchesItem(sel, id, item)
        return rule.whenAll.all(::matches) && (rule.whenAny.isEmpty() || rule.whenAny.any(::matches))
    }

    /** Conservative superset of both sides of every rule in exclusive, in catalogue order. */
    internal fun possibleBlockers(
        items: List<OptionItem>,
        all: Map<String, OptionFile> = emptyMap(),
        crossRules: CrossOptionRules = CrossOptionRules(),
    ): List<OptionItem> {
        val selectors = (all.values.flatMap { it.rules } + crossRules.rules)
            .filter { it.type == "excludes" }
            .flatMap { it.whenAll + it.whenAny + it.targets }
        return items.filter { item ->
            val legacy = item.id in LIVES_ALONE || item.id in NO_PETS || item.id in SIBLINGS_ONLY ||
                item.part == "with" || item.part == "pets" || item.part == "siblings" || item.part == "hair_colour"
            legacy || item.mutexGroups.isNotEmpty() ||
                selectors.any { selectorMatchesItem(it, item.id, item) }
        }
    }

    /** Only linked pairs can have a far hint. Check both directions, including across fields.
     * Delegate the verdict so compatible, review-only and exclusive pairs keep their precedence. */
    internal class FarHints(
        picked: List<OptionItem>,
        private val all: Map<String, OptionFile>,
        private val crossRules: CrossOptionRules = CrossOptionRules(),
    ) {
        private val ids = picked.mapTo(hashSetOf()) { it.id }
        private val incoming = buildMap<String, MutableList<String>> {
            for (item in picked) for (target in item.far) getOrPut(target) { mutableListOf() }.add(item.id)
        }

        fun matches(option: OptionItem): Boolean =
            incoming[option.id].orEmpty().any { farHint(it, option.id, all, crossRules) } ||
                option.far.any { it in ids && farHint(it, option.id, all, crossRules) }
    }

    fun exclusive(
        a: String, b: String, all: Map<String, OptionFile>, crossRules: CrossOptionRules = CrossOptionRules(),
    ): Boolean {
        if (a == b) return false
        if (mutexGroupOf(a, b, all) != null) return true
        if (matchingRule(a, b, "excludes", all, crossRules) != null) return true
        val pa = partOf(a, all) ?: return false
        val pb = partOf(b, all) ?: return false
        fun coResident(id: String, p: Pair<String, String>) = p.first == "home" && p.second == "with" && id !in NOT_CO_RESIDENT
        fun ownedPet(id: String, p: Pair<String, String>) = p.first == "home" && p.second == "pets" && id !in PET_NOT_OWNED
        fun sibling(id: String, p: Pair<String, String>) =
            p.first == "family" && p.second == "siblings" && id !in SIBLINGS_ONLY
        return (a in LIVES_ALONE && coResident(b, pb)) || (b in LIVES_ALONE && coResident(a, pa)) ||
            (a in NO_PETS && ownedPet(b, pb)) || (b in NO_PETS && ownedPet(a, pa)) ||
            (a in SIBLINGS_ONLY && sibling(b, pb)) || (b in SIBLINGS_ONLY && sibling(a, pa)) ||
            (hairBase(a, pa) && hairBase(b, pb))
    }

    /** The reason from an explicit excludes rule linking [a] and [b], or null. */
    fun ruleReason(
        a: String, b: String, all: Map<String, OptionFile>, crossRules: CrossOptionRules = CrossOptionRules(),
    ): String? = matchingRule(a, b, "excludes", all, crossRules)?.reason

    /** The reason from an explicit softens rule linking [a] and [b], or null. */
    fun softTension(
        a: String, b: String, all: Map<String, OptionFile>, crossRules: CrossOptionRules = CrossOptionRules(),
    ): String? = matchingRule(a, b, "softens", all, crossRules)?.reason

    /** Picked ids (and triggering tag ids) that block [optionId] by a rule, each with its reason. */
    fun blockedByRule(
        optionId: String,
        picked: Set<String>,
        all: Map<String, OptionFile>,
        pickedTagIds: Set<String> = emptySet(),
        crossRules: CrossOptionRules = CrossOptionRules(),
    ): List<Pair<String, String>> {
        val out = linkedSetOf<Pair<String, String>>()
        val candidate = find(optionId, all)
        val others = picked.filter { it != optionId }.toSet()
        val otherItems = others.associateWith { find(it, all) }
        val candidateFile = all.values.firstOrNull { it.byId(optionId) != null }
        if (candidate != null && candidateFile != null && candidate.mutexGroups.isNotEmpty()) {
            for (pid in others) {
                val other = candidateFile.byId(pid) ?: continue
                val shared = candidate.mutexGroups.firstOrNull { it in other.mutexGroups } ?: continue
                val group = candidateFile.groups.firstOrNull { it.id == shared && it.kind == "mutex" } ?: continue
                out += pid to group.label
            }
        }
        val rules = (all.values.flatMap { it.rules } + crossRules.rules).filter { it.type == "excludes" }
        for (rule in rules) {
            if (itemMatchesTargets(rule, optionId, candidate) &&
                conditionSatisfiedByState(rule, others, pickedTagIds, all)
            ) {
                for (selector in rule.whenAll + rule.whenAny) {
                    for (contributor in selectorContributors(selector, others, pickedTagIds, all)) {
                        out += contributor to rule.reason
                    }
                }
            }
            if (itemSatisfiesConditionWithTags(rule, optionId, candidate, pickedTagIds)) {
                for (pid in others) {
                    if (itemMatchesTargets(rule, pid, otherItems[pid])) out += pid to rule.reason
                }
                for (tag in pickedTagIds) {
                    if ("tag:$tag" in rule.targets) out += tag to rule.reason
                }
            }
        }
        return out.toList()
    }

    /** Whether the catalogue itself still carries a legacy far edge between the two (either direction). */
    fun legacyFarEdge(a: String, b: String, all: Map<String, OptionFile>): Boolean {
        val ia = OptionRules.find(a, all) ?: return false
        val ib = OptionRules.find(b, all) ?: return false
        return b in ia.far || a in ib.far
    }

    fun verdict(
        a: String, b: String, all: Map<String, OptionFile>, crossRules: CrossOptionRules = CrossOptionRules(),
    ): Verdict {
        if (a == b) return Verdict.NONE
        if (exclusive(a, b, all, crossRules)) return Verdict.EXCLUSIVE
        val p = pair(a, b)
        if (p in COMPATIBLE_PAIRS) return Verdict.COMPATIBLE
        if (p in REVIEW_PAIRS) return Verdict.REVIEW
        if (matchingRule(a, b, "softens", all, crossRules) != null) return Verdict.SOFT_TENSION
        if (legacyFarEdge(a, b, all)) return Verdict.DEFAULT
        return Verdict.NONE
    }

    /** Whether the pair deserves an optional "Do both apply?" line in View chosen (never a forced change). */
    fun asksDoBothApply(
        a: String, b: String, all: Map<String, OptionFile>, crossRules: CrossOptionRules = CrossOptionRules(),
    ): Boolean = verdict(a, b, all, crossRules).let { it == Verdict.DEFAULT || it == Verdict.REVIEW }

    /** A ranking hint only: far from a current pick, never a reason to hide. */
    fun farHint(
        a: String, b: String, all: Map<String, OptionFile>, crossRules: CrossOptionRules = CrossOptionRules(),
    ): Boolean = verdict(a, b, all, crossRules) == Verdict.DEFAULT && legacyFarEdge(a, b, all)

    /**
     * Round 4, A4: the groups open without "Add a detail" / More details. A folded group is included only
     * when a saved optional detail already lives in it, so removing the last detail restores the compact
     * default on the next visit.
     */
    fun defaultParts(file: OptionFile, picked: Set<String>): List<OptionPart> =
        file.parts.filter { p -> !p.folded || file.options.any { it.part == p.id && it.id in picked } }
}
