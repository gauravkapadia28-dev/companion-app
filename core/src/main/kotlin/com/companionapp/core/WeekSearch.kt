package com.companionapp.core

import java.text.Normalizer

/**
 * Round 4, A3: local search over the week content, the job catalogue and the kept sides. Nothing calls a
 * model and nothing changes what is selected: a hit is only offered, and free text is never turned into an
 * activity on its own ([Result.suggestCustom] only offers the "Add your own" row).
 */
object WeekSearch {
    data class Hit(val option: WeekOption, val path: String, val rank: Int, val mapped: Boolean = false)

    data class Result(val entrances: List<WeekEntrance>, val hits: List<Hit>, val suggestCustom: Boolean) {
        val first: Hit? get() = hits.firstOrNull()
    }

    /** Lowercase, accent-free, punctuation-free and single-spaced; display spelling is never rewritten. */
    fun normalise(text: String): String {
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        val noMarks = decomposed.replace(Regex("\\p{Mn}+"), "")
        return noMarks.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
    }

    private data class Entry(
        val option: WeekOption, val label: String, val aka: List<String>, val text: String,
        val path: String, val mapped: Boolean,
    )

    private val mappedPrimaryKind = mapOf(
        WeekLegacy.JOB_STUDENT to WeekKinds.STUDY, WeekLegacy.JOB_STUDENT_WEEKENDS to WeekKinds.STUDY,
        WeekLegacy.JOB_COLLEGE_TUTOR to WeekKinds.STUDY, WeekLegacy.JOB_WEEKEND_TUTOR to WeekKinds.JOB,
        WeekLegacy.JOB_GRADUATE_STUDENT to WeekKinds.STUDY, WeekLegacy.JOB_CAREGIVER to WeekKinds.CARE,
        WeekLegacy.JOB_LOOKING_FOR_WORK to WeekKinds.SEARCH, WeekLegacy.JOB_BETWEEN_JOBS to WeekKinds.BREAK,
        WeekLegacy.JOB_CAREER_BREAK to WeekKinds.BREAK, WeekLegacy.JOB_FREELANCER to WeekKinds.INDEPENDENT,
        WeekLegacy.JOB_VOLUNTEER to WeekKinds.VOLUNTEER,
    )

    /** A-D2 split ids take their predecessor's place in the stable search order (never appended last). */
    private val SPLIT_REPLACES = mapOf(
        "work_job_college_student" to WeekLegacy.JOB_STUDENT,
        "work_job_weekend_work" to WeekLegacy.JOB_STUDENT_WEEKENDS,
        "work_job_tutor_only" to WeekLegacy.JOB_COLLEGE_TUTOR,
        "work_job_postgraduate_only" to WeekLegacy.JOB_GRADUATE_STUDENT,
        "work_job_weekend_tutor_only" to WeekLegacy.JOB_WEEKEND_TUTOR,
        "work_job_care_only" to WeekLegacy.JOB_CAREGIVER,
        "work_job_between_jobs_only" to WeekLegacy.JOB_BETWEEN_JOBS,
        "work_job_volunteer_only" to WeekLegacy.JOB_VOLUNTEER,
    )

    /** Searchable entries in a stable order: job catalogue, bundled choices, kept sides. */
    private fun entries(content: WeekContent, all: Map<String, OptionFile>): List<Entry> {
        val out = mutableListOf<Entry>()
        val added = mutableSetOf<String>()
        fun norm(s: String) = normalise(s)
        val workJobs = all["work"]?.options.orEmpty().filter { it.part == "job" }
        val replacementOf = SPLIT_REPLACES.entries.associate { (split, old) -> old to split }
        for (item in workJobs) {
            // Round 4, A-D2: obsolete combined wordings stay resolvable for old profiles, never offered as
            // new choices or duplicate search results; the new split id takes the old id's place and order.
            val emitId = replacementOf[item.id] ?: item.id
            if (emitId in added) continue
            val emitted = workJobs.firstOrNull { it.id == emitId } ?: item
            if (emitted.legacy) continue
            val def = content.choiceDef(emitted.id)
            if (def != null) {
                val opt = WeekOption(def.id, def.question, def.kind, def.label, def.meaning, def.aka, existing = def.existing)
                out += Entry(opt, norm(def.label), def.aka.map(::norm), norm(def.meaning), content.path(opt), false)
            } else if (emitted.id in WeekLegacy.MAPPED_JOB_IDS) {
                val kind = mappedPrimaryKind[emitted.id] ?: WeekKinds.JOB
                val opt = WeekOption(emitted.id, "job_role", kind, emitted.label, emitted.text, emitted.aka)
                out += Entry(opt, norm(emitted.label), emitted.aka.map(::norm), norm(emitted.text),
                    "${WeekKinds.path(kind)} \u2192 ${emitted.label}", true)
            } else {
                val opt = WeekOption(emitted.id, "job_role", WeekKinds.JOB, emitted.label, emitted.text, emitted.aka)
                out += Entry(opt, norm(emitted.label), emitted.aka.map(::norm), norm(emitted.text), content.path(opt), false)
            }
            added += emitted.id
        }
        // Kept sides come before the in-activity detail choices, so "books" leads with the side slot item.
        for (s in content.sides) {
            if (s.id in added) continue
            val opt = WeekOption(s.id, "side", Weeks.SIDE_KIND, s.label, s.meaning, s.aka)
            out += Entry(opt, norm(s.label), s.aka.map(::norm), norm(s.meaning), content.path(opt), false)
            added += s.id
        }
        // Ties among bundled choices prefer paid work, care and searching before study, so "home" and
        // "WFH" lead with Works from home before online study (editorial search order).
        val kindOrder = listOf(WeekKinds.JOB, WeekKinds.INDEPENDENT, WeekKinds.CARE, WeekKinds.SEARCH,
            WeekKinds.HOME, WeekKinds.VOLUNTEER, WeekKinds.BREAK, WeekKinds.STUDY, WeekKinds.LOCATION)
        val orderedDefs = content.choiceDefs.sortedBy { d ->
            kindOrder.indexOf(d.kind).let { i -> if (i < 0) Int.MAX_VALUE else i }
        }
        for (d in orderedDefs) {
            if (d.id in added || d.kind == WeekKinds.LOCATION || d.legacy) continue
            val opt = WeekOption(d.id, d.question, d.kind, d.label, d.meaning, d.aka, d.appliesTo, d.existing)
            out += Entry(opt, norm(d.label), d.aka.map(::norm), norm(d.meaning), content.path(opt), false)
            added += d.id
        }
        return out
    }

    /**
     * 2 = exact word, 1 = word start or a close shared root (never a mere prefix far apart in length, so
     * "books" does not match "bookkeeping"), 0 = no match.
     */
    private fun wordMatch(word: String, token: String): Int {
        if (word == token) return 2
        if (token.isNotEmpty() && word.startsWith(token)) return 1
        if (word.length >= 3 && token.startsWith(word)) return 1
        if (token.length >= 4 && word.length >= 4 && word.take(4) == token.take(4) &&
            kotlin.math.abs(word.length - token.length) <= 4) return 1
        return 0
    }

    /** 0 exact whole field, 1 exact word, 2 word start, 3 anywhere; MAX when nothing matches. */
    private fun fieldRank(fieldNorm: String, qNorm: String, qTokens: List<String>): Int {
        if (fieldNorm.isEmpty()) return Int.MAX_VALUE
        if (fieldNorm == qNorm) return 0
        val words = fieldNorm.split(' ').filter { it.isNotEmpty() }
        var best = 0
        for (t in qTokens) {
            val m = words.maxOfOrNull { wordMatch(it, t) } ?: 0
            if (m > best) best = m
        }
        return when (best) {
            2 -> 1
            1 -> 2
            else -> if (fieldNorm.contains(qNorm)) 3 else Int.MAX_VALUE
        }
    }

    /**
     * Ranks: 1 label exact or exact word, 2 alias exact, 3 alias exact word, 4 label word start,
     * 5 alias word start, 6 label contains, 7 alias contains, 8-11 the meaning.
     */
    private fun rankOf(e: Entry, qNorm: String, qTokens: List<String>): Int? {
        val hay = (e.label + " " + e.aka.joinToString(" ") + " " + e.text)
        val words = hay.split(' ').filter { it.isNotEmpty() }
        for (t in qTokens) if (words.none { wordMatch(it, t) > 0 } && !hay.contains(t)) return null
        var best = Int.MAX_VALUE
        val rLabel = fieldRank(e.label, qNorm, qTokens)
        if (rLabel != Int.MAX_VALUE) best = minOf(best, when (rLabel) {
            0, 1 -> 1; 2 -> 4; else -> 6
        })
        for (a in e.aka) {
            val r = fieldRank(a, qNorm, qTokens)
            if (r != Int.MAX_VALUE) best = minOf(best, when (r) {
                0 -> 2; 1 -> 3; 2 -> 5; else -> 7
            })
        }
        val rText = fieldRank(e.text, qNorm, qTokens)
        if (rText != Int.MAX_VALUE) best = minOf(best, 8 + rText)
        return if (best == Int.MAX_VALUE) null else best
    }

    // Round 4, A-D2: parse the local content/index once and reuse it for every open, search and select.
    @Volatile private var cachedContent: WeekContent? = null
    @Volatile private var cachedOptions: Map<String, OptionFile>? = null
    @Volatile private var cachedEntries: List<Entry> = emptyList()

    @Synchronized
    private fun entriesCached(content: WeekContent, all: Map<String, OptionFile>): List<Entry> {
        if (cachedContent === content && cachedOptions === all) return cachedEntries
        val built = entries(content, all)
        cachedContent = content
        cachedOptions = all
        cachedEntries = built
        return built
    }

    /** Results for [query]: literal label and alias matches first, word starts outranking text anywhere. */
    fun search(content: WeekContent, all: Map<String, OptionFile>, query: String): Result {
        val qNorm = normalise(query)
        if (qNorm.isEmpty() || !content.isUsable) return Result(emptyList(), emptyList(), false)
        val qTokens = qNorm.split(' ').filter { it.isNotEmpty() }
        val entrances = content.entrances.filter { e ->
            val words = normalise(listOf(e.label, e.title).plus(e.aka).joinToString(" ")).split(' ').filter { it.isNotEmpty() }
            qTokens.all { t -> words.any { wordMatch(it, t) > 0 } }
        }
        val hits = entriesCached(content, all).mapIndexedNotNull { index, e ->
            rankOf(e, qNorm, qTokens)?.let { r -> Triple(Hit(e.option, e.path, r, e.mapped), r, index) }
        }.let { raw ->
            // A word that names an entrance (e.g. "break") puts that entrance's own choices first.
            val kinds = entrances.map { it.kind }.toSet()
            raw.sortedWith(compareBy<Triple<Hit, Int, Int>> {
                if (it.first.option.kind in kinds) it.second - 2 else it.second
            }.thenBy { if (it.first.option.kind in kinds) 0 else 1 }.thenBy { it.third })
        }.map { it.first }
        return Result(entrances, hits, suggestCustom = hits.none { it.rank <= 1 })
    }

    /**
     * Choosing a search hit: a specific role goes straight to its activity; an old combined job id projects
     * through the same mapping as the legacy preview; a side joins the "Anything else" list.
     */
    fun choose(plan: WeekPlan, option: WeekOption, content: WeekContent, all: Map<String, OptionFile>): WeekEdit.ChooseResult {
        if (option.kind == Weeks.SIDE_KIND) {
            val def = content.sideDef(option.id) ?: return WeekEdit.ChooseResult(plan, "")
            val next = WeekEdit.addSide(plan, def)
            return WeekEdit.ChooseResult(next, next.also.lastOrNull()?.instanceId.orEmpty(), created = next != plan)
        }
        if (option.id in WeekLegacy.MAPPED_JOB_IDS) {
            val preview = WeekLegacy.project(listOf(option.id), content, all)
            val (next, ids) = WeekEdit.adopt(plan, preview.activities)
            return WeekEdit.ChooseResult(next, ids.firstOrNull().orEmpty(), created = ids.isNotEmpty())
        }
        return WeekEdit.choose(plan, option, content)
    }
}