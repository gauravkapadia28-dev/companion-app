package com.companionapp.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.random.Random

/*
 * Option catalogues (round 2, items 2, 3 and 7): hundreds of short picks for Work, Personality, Values, Interests,
 * Life so far, Home, Family, Friends and How they look, so a card can be built by choosing rather than typing.
 * Each field has one file, behaviour/settings/options_<field>.json, so catalogues ship with behaviour releases
 * (the update server only carries json files under settings and txt files under prompts). A missing or unreadable file is simply an
 * empty catalogue: older releases and broken files never stop the behaviour from loading.
 */

@Serializable
data class OptionWhen(
    /** Only for a companion at least this old. */
    val ageMin: Int? = null,
    /** Only for a companion at most this old. */
    val ageMax: Int? = null,
    /** Only once one of these option ids (in any catalogue) is picked, e.g. a grandchild needs a grown child. */
    val needsAny: List<String> = emptyList(),
    /** Only for these relationship kinds (friend, close friend, partner); empty means any. */
    val relationshipKinds: List<String> = emptyList(),
)

@Serializable
data class OptionItem(
    val id: String,
    /** The part of the field it belongs to (see [OptionPart]). */
    val part: String,
    /** What the chip says: at most 40 characters. */
    val label: String,
    /** The sentence it adds to the field: at most 90 characters. */
    val text: String,
    /** Other words for it, for search. */
    val aka: List<String> = emptyList(),
    /** Option ids that go well with it; they are offered first once it is picked. */
    val near: List<String> = emptyList(),
    /** Option ids that contradict it; they are hidden once it is picked. */
    val far: List<String> = emptyList(),
    @SerialName("when") val whenRule: OptionWhen = OptionWhen(),
    /** Voice or behaviour settings it implies, as Tags do (keys are checked by the validator). */
    val sets: Map<String, String> = emptyMap(),
    /**
     * Round 4, A4: kept only for saved/imported profiles (the old combined wording of a split choice, or a
     * duplicate id). Never offered in browsing or search unless it is already selected.
     */
    val legacy: Boolean = false,
    /** Round 4, A4: its label hides part of the assertion (number, schedule, cause, relationship, judgement). */
    val qualify: Boolean = false,
    /** Optional sub-heading inside a part (e.g. stress responses under Regains balance, Reaches out, Withdraws, Gets reactive). */
    val group: String? = null,
    /** Option-group ids this option belongs to (e.g. mutually exclusive groups defined on the file). */
    val mutexGroups: List<String> = emptyList(),
)

@Serializable
data class OptionPart(
    val id: String,
    val label: String,
    /** Advisory guidance shown in the picker, never a hard gate (J10). */
    val min: Int = 0,
    /** How many may be picked at most. 0 (or less) means no limit: every compatible pick is kept. */
    val max: Int = 1,
    /**
     * Round 4, A4: starts folded (behind More details / kept out of the way) unless it already has a saved
     * pick or a search hit reveals it. Used for facial hair and Loss and setbacks.
     */
    val folded: Boolean = false,
)

@Serializable
data class OptionFile(
    val field: String,
    /** seed while it is being filled in; complete once it has its full size (the validator then checks counts). */
    val status: String = STATUS_SEED,
    val parts: List<OptionPart> = emptyList(),
    val options: List<OptionItem> = emptyList(),
    val groups: List<OptionGroup> = emptyList(),
    val rules: List<OptionRule> = emptyList(),
) {
    fun part(id: String): OptionPart? = parts.firstOrNull { it.id == id }

    private val optionIndex by lazy {
        val index = mutableMapOf<String, OptionItem>()
        for (option in options) if (option.id !in index) index[option.id] = option
        index
    }

    fun byId(id: String): OptionItem? = optionIndex[id]

    companion object {
        const val STATUS_SEED = "seed"
        const val STATUS_COMPLETE = "complete"
    }
}

object OptionCatalog {
    /** Fields with a catalogue, in screen order. Each is read from settings/options_<field>.json. */
    val FIELDS = listOf("work", "personality", "values", "interests", "biography", "home", "family", "friends", "appearance")

    fun path(field: String) = "settings/options_$field.json"

    /**
     * Parts of [field] that the picker leaves out because they live elsewhere: Work's hours moved into the
     * Life routine (the hours step / Routine and hours), so the profile does not ask a second time. Repair
     * F-11: once a role is picked or the free-text answer already covers their work, the optional industry
     * follow-up is not offered again as a duplicate Work question.
     */
    fun hiddenParts(
        field: String,
        file: OptionFile? = null,
        picked: Set<String> = emptySet(),
        prose: String = "",
    ): Set<String> = buildSet {
        if (field == "work") {
            add("setup")
            val jobChosen = file != null && file.options.any { it.part == "job" && it.id in picked }
            if (file != null && (jobChosen || prose.isNotBlank())) add("field")
        }
        if (field == "appearance") add("height")
    }

    /** The per-field search wording (round 3, B5): Work gets "Search work ideas", the rest "Search <field> ideas". */
    fun searchLabel(field: String): String = when (field) {
        "work" -> "Search work ideas"
        "appearance" -> "Search look ideas"
        "biography" -> "Search life ideas"
        else -> "Search $field ideas"
    }

    fun searchHint(field: String): String = when (field) {
        "work" -> "college, tutoring, night shifts, caregiving…"
        "appearance" -> "glasses, curls, freckles, tall…"
        "biography" -> "exam, move, first job, proud…"
        else -> "type a word or two"
    }

    /** The nine catalogue paths a behaviour release may carry. */
    val OPTION_PATHS: Set<String> = FIELDS.map { path(it) }.toSet()

    /** Every catalogue [read] can find and parse; the rest are left out. */
    fun load(read: (String) -> String?): Map<String, OptionFile> = FIELDS.mapNotNull { f ->
        val text = read(path(f)) ?: return@mapNotNull null
        val file = runCatching { lenientJson.decodeFromString(OptionFile.serializer(), text) }.getOrNull()
            ?.takeIf { it.field == f } ?: return@mapNotNull null
        f to file
    }.toMap()

    /**
     * Round 4, A4: the catalogue is loaded exactly as shipped. Interests no longer get three generated
     * depth options each; their frequency is stored per interest on the card. Old generated depth ids in
     * imported profiles still resolve through [OptionInterest].
     */
    fun resolve(id: String, all: Map<String, OptionFile>): OptionItem? = OptionRules.find(id, all)
}

/** Which options to offer next, given what is already picked. Pure, so it can be tested. */
object OptionFit {
    /** Resolve the owning field even when a conflict is being removed from a different editor. */
    fun togglePick(
        picks: Map<String, List<String>>, id: String, all: Map<String, OptionFile>,
    ): Map<String, List<String>> {
        val file = all.values.firstOrNull { it.byId(id) != null } ?: return picks
        val current = picks[file.field].orEmpty()
        val selected = file.byId(id) ?: return picks
        val legacyDependants = if (file.field == "interests" && selected.part != "depth")
            OptionInterest.legacyIds(id).toSet() else emptySet()
        val next = when {
            id in current -> current.filterNot { other ->
                // A frequency or detail for an interest no longer selected must not reach drafts or replies.
                other == id || other in legacyDependants || (file.field == "interests" && file.byId(other)?.let {
                    it.part == "depth" && it.whenRule.needsAny == listOf(id)
                } == true)
            }
            file.field == "interests" && selected.part == "depth" && selected.whenRule.needsAny.size == 1 ->
                current.filterNot { other -> file.byId(other)?.let {
                    it.part == "depth" && it.whenRule.needsAny == selected.whenRule.needsAny
                } == true } + id
            else -> current + id
        }
        return picks + (file.field to next)
    }

    /** Round 4, A4: the outcome of a per-interest frequency or removal edit. */
    data class InterestEdit(val picks: Map<String, List<String>>, val frequency: Map<String, String>)

    /** The frequency shown for [interestId]: explicit first, else an old generated depth id's meaning. */
    fun frequencyOf(picks: Map<String, List<String>>, frequency: Map<String, String>, interestId: String,
                    all: Map<String, OptionFile>): String {
        val file = all["interests"] ?: return frequency[interestId].orEmpty()
        frequency[interestId]?.takeIf { it.isNotBlank() }?.let { return it }
        return OptionInterest.frequencyFromLegacy(picks["interests"].orEmpty(), interestId, file)
    }

    /**
     * Round 4, A4: set one interest's frequency (or clear it with [OptionInterest.UNSPECIFIED]). Only this
     * interest changes; an old generated depth id for it is replaced, never kept alongside. Authored
     * specific details (birdwatching at dawn) stay: only frequency variants replace one another.
     */
    fun setFrequency(
        picks: Map<String, List<String>>, frequency: Map<String, String>, interestId: String, key: String,
        all: Map<String, OptionFile>,
    ): InterestEdit {
        val file = all["interests"] ?: return InterestEdit(picks, frequency)
        val auto = OptionInterest.legacyIds(interestId).toSet()
        val nextPicks = picks + ("interests" to picks["interests"].orEmpty().filterNot { it in auto })
        val nextFreq = if (key.isBlank()) frequency - interestId else frequency + (interestId to key)
        return InterestEdit(nextPicks, nextFreq)
    }

    /**
     * Round 4, A4: deselect one interest together with its frequency and any generated/legacy frequency
     * ids. Used with Undo so both the picks and the frequency are restored as one action.
     */
    fun removeInterest(
        picks: Map<String, List<String>>, frequency: Map<String, String>, interestId: String,
        all: Map<String, OptionFile>,
    ): InterestEdit {
        val file = all["interests"]
        if (file == null || file.byId(interestId) == null || file.byId(interestId)?.part == "depth")
            return InterestEdit(togglePick(picks, interestId, all), frequency)
        val auto = OptionInterest.legacyIds(interestId).toSet()
        val nextPicks = picks + ("interests" to picks["interests"].orEmpty()
            .filterNot { it == interestId || it in auto })
        return InterestEdit(nextPicks, frequency - interestId)
    }

    /** The sentence an interest's frequency adds to its prose, or blank for none. */
    fun frequencySentence(key: String): String = OptionInterest.sentence(key)

    /**
     * The options of [file] that fit: not already picked, not an exclusive state (only true exclusions
     * block; a legacy far edge is a ranking hint and never hides), inside the age window, with what they
     * need picked, and right for the relationship kind. Options near a pick come first, then the rest
     * shuffled by [seed], then legacy far-adjacent options last. [part] narrows to one part.
     */
    fun fitting(
        file: OptionFile,
        picked: Set<String>,
        age: Int? = null,
        relationshipKind: String = "",
        part: String? = null,
        seed: Long = 0,
        allOptions: Map<String, OptionFile> = mapOf(file.field to file),
        crossRules: CrossOptionRules = CrossOptionRules(),
    ): List<OptionItem> {
        val pickedItems = allOptions.values.flatMap { f -> f.options.filter { it.id in picked } }
        val nearOfPicks = pickedItems.flatMap { it.near }.toSet()
        val blockers = OptionRules.possibleBlockers(pickedItems, allOptions, crossRules)
        val hints = OptionRules.FarHints(pickedItems, allOptions, crossRules)
        val kind = relationshipKind.trim().lowercase().ifBlank { "close friend" }
        val ok = file.options.filter { o ->
            o.id !in picked && !o.legacy &&
                (part == null || o.part == part) &&
                blockers.none { p -> OptionRules.exclusive(p.id, o.id, allOptions, crossRules) } &&
                (age == null || ((o.whenRule.ageMin ?: 0) <= age && age <= (o.whenRule.ageMax ?: Int.MAX_VALUE))) &&
                (o.whenRule.needsAny.isEmpty() || o.whenRule.needsAny.any { it in picked }) &&
                (o.whenRule.relationshipKinds.isEmpty() || o.whenRule.relationshipKinds.any { it.trim().lowercase() == kind })
        }
        val rnd = Random(seed)
        val near = ok.filter { it.id in nearOfPicks || it.near.any { n -> n in picked } }
        val nearIds = near.map { it.id }.toSet()
        val farHint = ok.filter { it.id !in nearIds && hints.matches(it) }
        val farIds = farHint.map { it.id }.toSet()
        val rest = ok.filter { it.id !in nearIds && it.id !in farIds }
        return near.shuffled(rnd) + rest.shuffled(rnd) + farHint.shuffled(rnd)
    }

    /**
     * The field text for [ids], one sentence per pick, in the file's part order. An interest's explicit
     * frequency adds its sentence after the interest; an old generated depth id renders its old wording.
     * Unknown ids are skipped.
     */
    fun text(
        file: OptionFile,
        ids: List<String>,
        all: Map<String, OptionFile> = mapOf(file.field to file),
        frequency: Map<String, String> = emptyMap(),
    ): String {
        val order = file.parts.map { it.id }
        val interestFile = all["interests"]
        fun resolve(id: String): OptionItem? = file.byId(id) ?: interestFile?.let { OptionInterest.legacyItem(id, it) }
        return ids.mapNotNull { resolve(it) }.distinctBy { it.id }
            .sortedBy { order.indexOf(it.part).let { i -> if (i < 0) Int.MAX_VALUE else i } }
            .joinToString(" ") { item ->
                val base = item.text.trim()
                val freq = if (file.field == "interests" && item.part != "depth") {
                    val key = frequency[item.id].orEmpty().ifBlank {
                        OptionInterest.frequencyFromLegacy(ids, item.id, file)
                    }
                    OptionInterest.sentence(key).trim()
                } else ""
                listOf(base, freq).filter { it.isNotEmpty() }.joinToString(" ")
            }
    }

    /** Whether a part may take one more pick. A part with `max` of 0 has no limit. */
    fun roomIn(file: OptionFile, part: String, picked: Set<String>): Boolean {
        val p = file.part(part) ?: return false
        if (p.max <= 0) return true
        return file.options.count { it.part == part && it.id in picked } < p.max
    }

    /** One option that cannot be combined with the current picks, and the picks that block it (repair F-07). */
    data class OptionConflict(val option: OptionItem, val blocking: List<String>)

    /**
     * Options blocked by a true exclusive state (same or cross file), with the picks that block them.
     * A legacy far edge never appears here: it is only an optional "Do both apply?" in View chosen and a
     * ranking hint. The UI shows exact blockers, replacement and Cancel. Repair F-07 / round 4 A4.
     */
    fun conflicts(
        file: OptionFile,
        picked: Set<String>,
        age: Int? = null,
        relationshipKind: String = "",
        part: String? = null,
        allOptions: Map<String, OptionFile> = mapOf(file.field to file),
        crossRules: CrossOptionRules = CrossOptionRules(),
    ): List<OptionConflict> {
        val pickedItems = OptionRules.possibleBlockers(
            allOptions.values.flatMap { f -> f.options.filter { it.id in picked } }, allOptions, crossRules)
        val kind = relationshipKind.trim().lowercase().ifBlank { "close friend" }
        return file.options.mapNotNull { o ->
            if (o.legacy || o.id in picked || (part != null && o.part != part)) return@mapNotNull null
            val eligible = (age == null || ((o.whenRule.ageMin ?: 0) <= age && age <= (o.whenRule.ageMax ?: Int.MAX_VALUE))) &&
                (o.whenRule.needsAny.isEmpty() || o.whenRule.needsAny.any { it in picked }) &&
                (o.whenRule.relationshipKinds.isEmpty() || o.whenRule.relationshipKinds.any { it.trim().lowercase() == kind })
            if (!eligible) return@mapNotNull null
            val blocking = pickedItems.filter { p -> OptionRules.exclusive(p.id, o.id, allOptions, crossRules) }
                .map { it.id }.distinct()
            if (blocking.isEmpty()) null else OptionConflict(o, blocking)
        }
    }

    /** Pairs of already-picked options (same or cross file) in a true exclusive state, for stored cards. */
    fun pickedConflicts(
        picked: Set<String>,
        allOptions: Map<String, OptionFile>,
        crossRules: CrossOptionRules = CrossOptionRules(),
    ): List<Pair<String, String>> {
        val items = OptionRules.possibleBlockers(
            allOptions.values.flatMap { f -> f.options.filter { it.id in picked } }, allOptions, crossRules)
        val out = linkedSetOf<Pair<String, String>>()
        for (a in items) for (b in items) {
            if (a.id < b.id && OptionRules.exclusive(a.id, b.id, allOptions, crossRules)) out += a.id to b.id
        }
        return out.toList()
    }

    /**
     * Pairs of already-picked options that a legacy far edge links: an optional "Do both apply?" prompt in
     * View chosen, with Keep both. Never a forced replacement. Approved compatible pairs are absent.
     */
    fun reviewPairs(
        picked: Set<String>,
        allOptions: Map<String, OptionFile>,
        crossRules: CrossOptionRules = CrossOptionRules(),
    ): List<Pair<String, String>> {
        val ids = picked.toList()
        val out = linkedSetOf<Pair<String, String>>()
        for (i in ids.indices) for (j in i + 1 until ids.size) {
            val a = ids[i]; val b = ids[j]
            if (a < b) { if (OptionRules.asksDoBothApply(a, b, allOptions, crossRules)) out += a to b }
            else { if (OptionRules.asksDoBothApply(a, b, allOptions, crossRules)) out += b to a }
        }
        return out.toList()
    }

    /**
     * Picks from [ids] whose facts a short summary does not clearly carry, so a preview can say plainly that
     * saved details were left out (repair F-03). Deterministic word-overlap check, never a rewrite.
     */
    fun omittedPicks(file: OptionFile, ids: List<String>, summary: String): List<OptionItem> {
        val got = Words.tokens(summary).toSet()
        return ids.mapNotNull { file.byId(it) }.distinctBy { it.id }.filter { o ->
            val need = Words.tokens(o.text).toSet()
            need.isNotEmpty() && need.count { it in got } * 2 < need.size
        }
    }

    /** Search: a query's words may match the label, any "also known as" word, or the option's sentence in any order. */
    fun matches(option: OptionItem, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        val hay = Words.tokens(option.label + " " + option.aka.joinToString(" ") + " " + option.text).toSet()
        val wanted = Words.tokens(q)
        if (wanted.isEmpty()) {
            return option.label.contains(q, ignoreCase = true) ||
                option.aka.any { it.contains(q, ignoreCase = true) } || option.text.contains(q, ignoreCase = true)
        }
        return wanted.all { it in hay }
    }
}

/** Checks a catalogue before it ships; the tests run it over every file in the repo. */
object OptionValidator {
    const val LABEL_MAX = 40
    const val TEXT_MAX = 90
    /** A complete catalogue has at least this many options in each part. */
    const val COMPLETE_MIN_PER_PART = 20

    /** Words no option may use: companions are adults, and the catalogues stay non-explicit. */
    val BANNED = listOf("teen", "teenage", "schoolgirl", "schoolboy", "underage", "loli", "shota", "childlike", "child-like",
        "barely legal", "nude", "naked", "nsfw", "explicit")

    fun problems(file: OptionFile, expectedField: String? = null, otherIds: Set<String> = emptySet(),
                 allowedSets: Set<String>? = null): List<String> {
        val out = mutableListOf<String>()
        if (expectedField != null && file.field != expectedField) out += "field is '${file.field}', expected '$expectedField'"
        if (file.status != OptionFile.STATUS_SEED && file.status != OptionFile.STATUS_COMPLETE) out += "status '${file.status}' is neither seed nor complete"
        val partIds = file.parts.map { it.id }
        partIds.groupBy { it }.filter { it.value.size > 1 }.keys.forEach { out += "part '$it' appears twice" }
        file.parts.filter { it.min < 0 || (it.max != 0 && it.max < 1) || (it.max > 0 && it.min > it.max) }
            .forEach { out += "part '${it.id}' has bad min/max" }
        val ids = file.options.map { it.id }
        ids.groupBy { it }.filter { it.value.size > 1 }.keys.forEach { out += "id '$it' appears twice" }
        val known = ids.toSet() + otherIds
        val groupIds = file.groups.map { it.id }.toSet()
        for (o in file.options) {
            if (!Regex("[a-z0-9_]+").matches(o.id)) out += "id '${o.id}' should be lowercase letters, digits and _"
            if (o.part !in partIds) out += "${o.id}: unknown part '${o.part}'"
            if (o.label.isBlank() || o.label.length > LABEL_MAX) out += "${o.id}: label must be 1 to $LABEL_MAX characters"
            if (o.text.isBlank() || o.text.length > TEXT_MAX) out += "${o.id}: text must be 1 to $TEXT_MAX characters"
            (o.near + o.far + o.whenRule.needsAny).filter { it !in known }.forEach { out += "${o.id}: refers to unknown '$it'" }
            if (o.id in o.near || o.id in o.far) out += "${o.id}: refers to itself"
            o.near.filter { it in o.far }.forEach { out += "${o.id}: '$it' is both near and far" }
            val words = (o.label + " " + o.text + " " + o.aka.joinToString(" ")).lowercase()
            BANNED.filter { Regex("\\b" + Regex.escape(it) + "\\b").containsMatchIn(words) }.forEach { out += "${o.id}: uses '$it'" }
            if (allowedSets != null) o.sets.keys.filter { it !in allowedSets }.forEach { out += "${o.id}: sets unknown '$it'" }
            val w = o.whenRule
            if (w.ageMin != null && w.ageMin < 18) out += "${o.id}: ageMin is under 18"
            if (w.ageMin != null && w.ageMax != null && w.ageMin > w.ageMax) out += "${o.id}: ageMin is above ageMax"
            o.mutexGroups.filter { it !in groupIds }.forEach { out += "${o.id}: unknown mutex group '$it'" }
            if (file.part(o.part)?.max == 1) {
                w.needsAny.filter { file.byId(it)?.part == o.part }.forEach { need ->
                    out += "${o.id}: needs '$need' in the same part '${o.part}' with max 1"
                }
            }
        }
        val seenText = mutableMapOf<String, String>()
        for (o in file.options) {
            if (o.legacy) continue
            val normalized = o.text.trim().lowercase().trimEnd('.')
            val earlier = seenText[normalized]
            if (earlier == null) seenText[normalized] = o.id
            else out += "${o.id}: duplicate text in the same file as '$earlier'"
        }
        for (rule in file.rules) {
            if (rule.type != "excludes" && rule.type != "softens")
                out += "rule '${rule.id}': type '${rule.type}' is not excludes or softens"
            (rule.whenAll + rule.whenAny).filter { !it.startsWith("tag:") && it !in known }
                .forEach { out += "rule '${rule.id}': refers to unknown '$it'" }
            rule.targets.forEach { target ->
                when {
                    target.startsWith("id:") && target.removePrefix("id:") !in known ->
                        out += "rule '${rule.id}': refers to unknown '$target'"
                    target.startsWith("part:") && target.removePrefix("part:") !in partIds ->
                        out += "rule '${rule.id}': refers to unknown '$target'"
                }
            }
        }
        // Labels in one part that say nearly the same thing make the picker feel repetitive. A legacy
        // combined wording kept for old profiles is hidden unless selected, so it may repeat its narrow
        // form's label without counting as a second near-identical option.
        for ((part, items) in file.options.groupBy { it.part }) {
            for (i in items.indices) for (j in i + 1 until items.size) {
                val a = items[i]; val b = items[j]
                if (a.legacy || b.legacy) continue
                if (a.label.trim().equals(b.label.trim(), ignoreCase = true)) out += "$part: '${a.id}' and '${b.id}' share a label"
                else if (similarity(a.label, b.label) >= 0.7) out += "$part: '${a.label}' and '${b.label}' are too alike"
            }
        }
        if (file.status == OptionFile.STATUS_COMPLETE) {
            for (p in file.parts) {
                val n = file.options.count { it.part == p.id }
                if (n < COMPLETE_MIN_PER_PART) out += "part '${p.id}' has $n options; a complete catalogue needs $COMPLETE_MIN_PER_PART"
            }
        }
        return out
    }

    /** Far edges that are not mirrored: (a, b) where b is in a.far but a is not in b.far. */
    fun asymmetricFar(all: Map<String, OptionFile>): List<Pair<String, String>> {
        val index = mutableMapOf<String, OptionItem>()
        for (file in all.values) for (item in file.options) if (item.id !in index) index[item.id] = item
        val out = linkedSetOf<Pair<String, String>>()
        for (a in index.values) for (bId in a.far) {
            val b = index[bId] ?: continue
            if (a.id !in b.far) out += a.id to bId
        }
        return out.toList()
    }

    /** Word overlap of two labels (Jaccard), ignoring case and very short words. */
    fun similarity(a: String, b: String): Double {
        fun words(s: String) = s.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length > 2 }.toSet()
        val x = words(a); val y = words(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        return x.intersect(y).size.toDouble() / x.union(y).size
    }
}
