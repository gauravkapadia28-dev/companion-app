package com.companionapp.core

import kotlinx.serialization.Serializable

/** One entrance on "What fills their week?". */
@Serializable
data class WeekEntrance(
    val id: String,
    val kind: String,
    val label: String,
    val title: String = "",
    val aka: List<String> = emptyList(),
    val questions: List<String> = emptyList(),
    val description: String = "",
    /** An existing catalogue id this entrance asserts, when it has one (e.g. Looking for work). */
    val choiceId: String = "",
)

/** One question inside an activity, answered by bundled choices and/or an existing catalogue part. */
@Serializable
data class WeekQuestion(
    val id: String,
    val kind: String,
    val label: String,
    /** When set, options come from the existing catalogue: behaviour/settings/options_<field>.json, part. */
    val catalogueField: String = "",
    val cataloguePart: String = "",
    /** For groups shared across kinds: read bundled choices from this kind/question instead. */
    val choiceKind: String = "",
    val choiceQuestion: String = "",
    /** "Add detail" style questions are optional extras; every question is optional anyway. */
    val optional: Boolean = false,
)

/** A bundled choice with a stable namespaced id and its smallest safe assertion. */
@Serializable
data class WeekChoiceDef(
    val id: String,
    val kind: String,
    val question: String,
    val label: String,
    val meaning: String,
    val aka: List<String> = emptyList(),
    /** Context markers (e.g. "architecture", "cafe") used only to rank this option first; never a saved fact. */
    val appliesTo: List<String> = emptyList(),
    /** Reuses an existing catalogue id and keeps that id's stored meaning. */
    val existing: Boolean = false,
    /**
     * Round 4, A-D2: an obsolete choice wording kept only so old saved weeks still resolve. Never offered
     * as a new choice in browsing or search.
     */
    val legacy: Boolean = false,
    val far: List<String> = emptyList(),
    val mutexGroup: String? = null,
)

@Serializable
data class WeekStarterChoice(val question: String, val id: String)

/** One "Start with a detail" row: a short label and the full pictured sentence, creating exactly its facts. */
@Serializable
data class WeekStarter(
    val id: String,
    val label: String,
    val row: String,
    val kind: String,
    val title: String,
    val choices: List<WeekStarterChoice> = emptyList(),
    val detail: String = "",
)

/** One of the 30 kept side mappings under "Anything else they do regularly?". */
@Serializable
data class WeekSideDef(
    val id: String,
    val group: String,
    val label: String,
    val meaning: String,
    val aka: List<String> = emptyList(),
    /** Round 4, A-D2: show the full stored assertion before a tap commits. */
    val qualify: Boolean = false,
    val collapsed: Boolean = false,
)

@Serializable
data class WeekContentFile(
    val version: Int = 1,
    val entrances: List<WeekEntrance> = emptyList(),
    val questions: List<WeekQuestion> = emptyList(),
    val choices: List<WeekChoiceDef> = emptyList(),
    val starters: List<WeekStarter> = emptyList(),
    val sides: List<WeekSideDef> = emptyList(),
)

/**
 * Round 4, A3: bundled week content (behaviour/settings/week_content.json). A missing or broken file leaves
 * the old week flow in place, so older behaviour releases still load. All search is local; nothing calls a model.
 */
class WeekContent(private val file: WeekContentFile = WeekContentFile()) {
    val version: Int get() = file.version
    val entrances: List<WeekEntrance> get() = file.entrances
    val questions: List<WeekQuestion> get() = file.questions
    val choiceDefs: List<WeekChoiceDef> get() = file.choices
    val starters: List<WeekStarter> get() = file.starters
    val sides: List<WeekSideDef> get() = file.sides

    val isUsable: Boolean get() = entrances.isNotEmpty()

    fun entrance(kind: String): WeekEntrance? = entrances.firstOrNull { it.kind == kind }
    fun entranceById(id: String): WeekEntrance? = entrances.firstOrNull { it.id == id }
    fun question(id: String): WeekQuestion? = questions.firstOrNull { it.id == id }
    fun choiceDef(id: String): WeekChoiceDef? = file.choices.firstOrNull { it.id == id }
    fun sideDef(id: String): WeekSideDef? = file.sides.firstOrNull { it.id == id }
    fun starter(id: String): WeekStarter? = file.starters.firstOrNull { it.id == id }
    fun starterForChoice(choiceId: String): WeekStarter? = file.starters.firstOrNull { s -> s.choices.any { it.id == choiceId } }

    /** Questions for one activity kind, in the sheet's order. */
    fun questionsFor(kind: String): List<WeekQuestion> =
        entrance(kind)?.questions.orEmpty().mapNotNull { question(it) }

    /** Every option for [questionId] from bundled content, then the existing catalogue when the question names a part. */
    fun optionsFor(questionId: String, all: Map<String, OptionFile> = emptyMap()): List<WeekOption> {
        val q = question(questionId) ?: return emptyList()
        val wantKind = q.choiceKind.ifBlank { q.kind }
        val wantQuestion = q.choiceQuestion.ifBlank { q.id }
        val bundled = file.choices.filter { it.kind == wantKind && it.question == wantQuestion && !it.legacy }.map { d ->
            WeekOption(d.id, q.id, q.kind, d.label, d.meaning, d.aka, d.appliesTo, d.existing)
        }
        if (q.catalogueField.isBlank() || q.cataloguePart.isBlank()) return bundled
        val cat = all[q.catalogueField]
        val fromCatalogue = cat?.options.orEmpty().filter { it.part == q.cataloguePart }.map { o ->
            WeekOption(o.id, q.id, q.kind, o.label, o.text, o.aka, existing = true)
        }
        val seen = bundled.map { it.id }.toSet()
        // Old combined picks (student who works weekends, caregiver, between jobs, ...) belong to their own
        // entrances, never to "What do they do?" for paid work.
        val hidden = if (q.id == "job_role") WeekLegacy.MAPPED_JOB_IDS + WeekLegacy.SPLIT_JOB_IDS else emptySet()
        return bundled + fromCatalogue.filter { it.id !in seen && it.id !in hidden }
    }

    /**
     * Options for one question ordered for [activity]: direct matches to the activity's own chosen facts
     * come first (never preselected, never removed), everything else keeps its authored order.
     */
    fun orderedOptionsFor(questionId: String, all: Map<String, OptionFile>, activity: WeekActivity?): List<WeekOption> {
        val options = optionsFor(questionId, all)
        if (activity == null || options.isEmpty()) return options
        val markers = markers(activity)
        if (markers.isEmpty()) return options
        val ranked = options.mapIndexed { index, o ->
            Triple(o, if (o.appliesTo.any { it in markers }) 0 else 2, index)
        }
        return ranked.sortedWith(compareBy<Triple<WeekOption, Int, Int>> { it.second }.thenBy { it.third }).map { it.first }
    }

    /** Context markers of one activity, derived from its own choices (never from a sister activity). */
    fun markers(activity: WeekActivity): Set<String> = buildSet {
        val labels = activity.choices.joinToString(" ") { "${it.id} ${it.label} ${it.meaning}" }.lowercase()
        if (activity.kind == WeekKinds.STUDY) {
            if ("architecture" in labels) add("architecture")
            if ("design" in labels) add("design")
            if ("nursing" in labels) add("nursing")
            if ("entrance exam" in labels) add("entrance exams")
        }
        if (activity.kind == WeekKinds.JOB) {
            var any = false
            if ("café" in labels || "cafe" in labels) { add("cafe"); add("customer"); any = true }
            if ("clinic" in labels) { add("clinic"); add("customer"); any = true }
            if ("teacher" in labels) { add("school"); any = true }
            if (listOf("shop", "sales", "call", "bank", "reception", "restaurant", "hotel", "showroom", "delivery", "customer")
                    .any { it in labels }) { add("customer"); any = true }
            if (!any && activity.choices.isNotEmpty()) add("other")
        }
        if (activity.kind == WeekKinds.VOLUNTEER) {
            if ("library" in labels) add("library")
            if ("kitchen" in labels) add("kitchen")
        }
    }

    fun isGroupCollapsed(group: String): Boolean = file.sides.any { it.group == group && it.collapsed }

    fun disciplineMismatch(activity: WeekActivity, option: WeekOption): Boolean {
        if (option.appliesTo.isEmpty()) return false
        val ctx = markers(activity)
        return ctx.isNotEmpty() && option.appliesTo.none { it in ctx }
    }

    /** Side choices grouped in content order: Paid work, Skills, Food and markets, Events and people, Other income, Exclusive. */
    fun sideGroups(): List<Pair<String, List<WeekSideDef>>> {
        val out = linkedMapOf<String, MutableList<WeekSideDef>>()
        for (s in file.sides) out.getOrPut(s.group) { mutableListOf() } += s
        return out.map { it.key to it.value.toList() }
    }

    /** Side choices as options (for search and the side picker). */
    fun sideOptions(): List<WeekOption> = file.sides.map {
        WeekOption(it.id, "side", "side", it.label, it.meaning, it.aka)
    }

    /** "Study → Architecture" and the like. */
    fun path(option: WeekOption): String {
        val prefix = if (option.kind == "side") "Anything else" else WeekKinds.path(option.kind)
        return "$prefix \u2192 ${option.label}"
    }

    companion object {
        const val PATH = "settings/week_content.json"
        val EMPTY = WeekContent()

        fun load(read: (String) -> String?): WeekContent {
            val text = read(PATH) ?: return EMPTY
            return runCatching { lenientJson.decodeFromString(WeekContentFile.serializer(), text) }
                .getOrNull()?.takeIf { it.entrances.isNotEmpty() }?.let { WeekContent(it) } ?: EMPTY
        }
    }
}

/** Validation of a week content file as data (the tests run it over the repo's file). */
object WeekContentValidator {
    fun problems(content: WeekContent, all: Map<String, OptionFile> = emptyMap()): List<String> {
        val out = mutableListOf<String>()
        val entrancesInOrder = WeekKinds.ALL.filter { it != WeekKinds.OTHER }
        if (content.entrances.map { it.kind } != entrancesInOrder) out += "entrances must be the eight kinds in order"
        val questionIds = content.questions.map { it.id }
        questionIds.groupBy { it }.filter { it.value.size > 1 }.keys.forEach { out += "question '$it' appears twice" }
        for (e in content.entrances) {
            e.questions.filter { it !in questionIds }.forEach { out += "entrance ${e.id}: unknown question '$it'" }
            if (e.label.length > OptionValidator.LABEL_MAX) out += "entrance ${e.id}: label too long"
        }
        val ids = content.choiceDefs.map { it.id }
        ids.groupBy { it }.filter { it.value.size > 1 }.keys.forEach { out += "choice '$it' appears twice" }
        for (c in content.choiceDefs) {
            if (c.question !in questionIds) out += "choice ${c.id}: unknown question '${c.question}'"
            if (c.label.isBlank() || c.label.length > OptionValidator.LABEL_MAX) out += "choice ${c.id}: label must be 1 to ${OptionValidator.LABEL_MAX} characters"
            if (c.meaning.isBlank() || c.meaning.length > OptionValidator.TEXT_MAX) out += "choice ${c.id}: meaning must be 1 to ${OptionValidator.TEXT_MAX} characters"
            if ("..." in c.label || "\u2026" in c.label) out += "choice ${c.id}: literal ellipsis in label"
            if (c.existing) {
                val cat = all.values.firstOrNull { f -> f.byId(c.id) != null }
                val o = cat?.byId(c.id)
                if (o == null) out += "choice ${c.id}: marked existing but not in any catalogue"
                else if (o.text != c.meaning) out += "choice ${c.id}: existing meaning must stay '${o.text}'"
            }
            val words = (c.label + " " + c.meaning + " " + c.aka.joinToString(" ")).lowercase()
            OptionValidator.BANNED.filter { Regex("\\b" + Regex.escape(it) + "\\b").containsMatchIn(words) }
                .forEach { out += "choice ${c.id}: uses '$it'" }
        }
        for ((q, items) in content.choiceDefs.groupBy { it.question }) {
            for (i in items.indices) for (j in i + 1 until items.size) {
                if (items[i].legacy || items[j].legacy) continue
                if (items[i].label.trim().equals(items[j].label.trim(), ignoreCase = true))
                    out += "question $q: '${items[i].id}' and '${items[j].id}' share a label"
            }
        }
        if (content.starters.size != 8) out += "expected 8 starters, got ${content.starters.size}"
        for (s in content.starters) {
            if (s.label.length > OptionValidator.LABEL_MAX) out += "starter ${s.id}: label too long"
            if (s.choices.isEmpty()) out += "starter ${s.id}: selects nothing"
            val qs = content.questionsFor(s.kind).map { it.id }
            for (c in s.choices) {
                if (c.question !in qs) out += "starter ${s.id}: question '${c.question}' is not in ${s.kind}"
                if (content.choiceDef(c.id) == null) out += "starter ${s.id}: unknown choice '${c.id}'"
            }
        }
        if (content.sides.size != 30) out += "expected 30 sides, got ${content.sides.size}"
        val sideIds = content.sides.map { it.id }
        sideIds.groupBy { it }.filter { it.value.size > 1 }.keys.forEach { out += "side '$it' appears twice" }
        for (s in content.sides) {
            if (s.label.length > OptionValidator.LABEL_MAX) out += "side ${s.id}: label too long"
            if (s.meaning.length > OptionValidator.TEXT_MAX) out += "side ${s.id}: meaning too long"
            if ("..." in s.label || "\u2026" in s.label) out += "side ${s.id}: literal ellipsis in label"
        }
        val sideCat = all["work"]?.options.orEmpty().filter { it.part == "side" }
        if (sideCat.isNotEmpty()) {
            sideCat.filter { it.id !in sideIds }.forEach { out += "side catalogue id ${it.id} has no mapping" }
            sideCat.filter { it.id in sideIds }.filter { o -> content.sides.first { it.id == o.id }.meaning != o.text }
                .forEach { out += "side ${it.id}: stored meaning must stay '${it.text}'" }
        }
        return out
    }
}
