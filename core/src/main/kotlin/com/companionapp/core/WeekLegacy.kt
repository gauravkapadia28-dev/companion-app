package com.companionapp.core

/**
 * Round 4, A3.2: reading old work picks into a typed week without writing on launch.
 *
 * The preview is deterministic (repeatable local keys, never minted per recomposition). Only the first
 * accepted save allocates persistent ids once, and the original picks are archived as compatibility
 * evidence on that same week. Once a typed week exists the old picks are never projected again and never
 * double-render. Nothing here relies on an id prefix: classification uses the explicit mapping below and
 * the catalogue's own part.
 */
object WeekLegacy {
    const val JOB_STUDENT = "work_job_student"
    const val JOB_STUDENT_WEEKENDS = "work_job_student_weekends"
    const val JOB_COLLEGE_TUTOR = "work_job_college_tutor"
    const val JOB_WEEKEND_TUTOR = "work_job_weekend_tutor"
    const val JOB_GRADUATE_STUDENT = "work_job_graduate_student"
    const val JOB_CAREGIVER = "work_job_caregiver"
    const val JOB_LOOKING_FOR_WORK = "work_job_looking_for_work"
    const val JOB_BETWEEN_JOBS = "work_job_between_jobs"
    const val JOB_CAREER_BREAK = "work_job_career_break"
    const val JOB_FREELANCER = "work_job_freelancer"
    const val JOB_VOLUNTEER = "work_job_volunteer"
    const val SENIORITY_RETIRED = "work_seniority_retired"

    /** The eleven old combined or differently-kinded job picks with a fixed meaning (a3-week mapping table). */
    val MAPPED_JOB_IDS = linkedSetOf(
        JOB_STUDENT, JOB_STUDENT_WEEKENDS, JOB_COLLEGE_TUTOR, JOB_WEEKEND_TUTOR, JOB_GRADUATE_STUDENT,
        JOB_CAREGIVER, JOB_LOOKING_FOR_WORK, JOB_BETWEEN_JOBS, JOB_CAREER_BREAK, JOB_FREELANCER, JOB_VOLUNTEER,
    )

    /**
     * Round 4, A-D2: the distinct new job choices created by the reviewed SPLIT rows. The old combined ids
     * above keep their authored legacy wording and are never offered as new choices; these are the new
     * IDs old-reader paths and week projections must understand.
     */
    val SPLIT_JOB_IDS = linkedSetOf(
        "work_job_college_student", "work_job_weekend_work", "work_job_tutor_only", "work_job_postgraduate_only",
        "work_job_weekend_tutor_only", "work_job_care_only", "work_job_between_jobs_only", "work_job_volunteer_only",
    )

    const val LEGACY_QUESTION_ID = "from_earlier"
    const val LEGACY_QUESTION = "From earlier setup"

    /** Every paid-work occupation id in the working-tree catalogue. Used to project typed jobs back, never to classify. */
    val KNOWN_JOB_IDS = setOf(
        "work_baker", "work_nurse", "work_architect", "work_teacher", "work_job_pastry_cook", "work_job_accountant",
        "work_job_auto_driver", "work_job_software_dev", "work_job_family_doctor", "work_job_lawyer", "work_job_journalist",
        "work_job_chef", "work_job_tailor", "work_job_electrician", "work_job_plumber", "work_job_carpenter",
        "work_job_mechanic", "work_job_shopkeeper", "work_job_farmer", "work_job_school_counsellor", "work_job_librarian",
        "work_job_flight_attendant", "work_job_train_driver", "work_job_call_agent", "work_job_sales_exec",
        "work_job_hr_manager", "work_job_data_analyst", "work_job_graphic_designer", "work_job_physio",
        "work_job_pharmacist", "work_job_vet", "work_job_real_estate", "work_job_bank_clerk", "work_job_yoga_instructor",
        "work_job_wedding_photographer",
    ) + MAPPED_JOB_IDS + SPLIT_JOB_IDS

    private val FEELING_QUESTIONS = mapOf(
        WeekKinds.STUDY to "study_feeling", WeekKinds.JOB to "job_feeling", WeekKinds.INDEPENDENT to "ind_feeling",
        WeekKinds.CARE to "care_feeling", WeekKinds.SEARCH to "search_feeling", WeekKinds.HOME to "home_feel",
        WeekKinds.VOLUNTEER to "vol_feeling", WeekKinds.BREAK to "break_feeling",
    )

    /** Which question of [kind] can hold an old pick from catalogue part [part]; null when that kind can't. */
    fun compatibleQuestion(kind: String, part: String): String? = when (part) {
        "field" -> if (kind == WeekKinds.JOB) "job_field" else null
        "workplace" -> when (kind) {
            WeekKinds.JOB -> "job_where"
            WeekKinds.INDEPENDENT -> "ind_where"
            else -> null
        }
        "seniority" -> if (kind == WeekKinds.JOB) "job_seniority" else null
        "commute" -> if (kind == WeekKinds.JOB) "job_commute" else null
        "feeling" -> FEELING_QUESTIONS[kind]
        else -> null
    }

    /** Old setup stays narrative for these kinds, never hours. */
    private val NARRATIVE_KINDS = setOf(WeekKinds.JOB, WeekKinds.INDEPENDENT, WeekKinds.STUDY, WeekKinds.VOLUNTEER)

    /**
     * The week to show: the typed week when one is saved, else a read-only preview of the old work picks.
     * Never both, so there is no mixed double rendering.
     */
    fun preview(card: CharacterCard, content: WeekContent, all: Map<String, OptionFile> = emptyMap()): WeekPlan =
        card.week ?: project(card.picks["work"].orEmpty(), content, all)

    /** Projects old work picks into a read-only plan with repeatable local keys. */
    fun project(picks: List<String>, content: WeekContent, all: Map<String, OptionFile> = emptyMap()): WeekPlan {
        val work = all["work"]
        val activities = mutableListOf<WeekActivity>()
        val sides = mutableListOf<WeekSide>()
        val details = mutableListOf<Triple<String, String, OptionItem?>>() // pick id, part, catalogue item
        val unassigned = mutableListOf<WeekDetail>()
        val usedKeys = mutableSetOf<String>()
        fun key(base: String): String {
            var k = base
            var n = 2
            while (!usedKeys.add(k)) k = "${base}_${n++}"
            return k
        }
        for (raw in picks) {
            val id = raw.trim()
            if (id.isEmpty()) continue
            val item = work?.byId(id)
            val part = item?.part.orEmpty()
            when {
                part == "side" -> {
                    val def = content.sideDef(id)
                    sides += WeekSide(
                        instanceId = key("legacy_side_$id"), id = id,
                        label = def?.label ?: item?.label ?: id, meaning = def?.meaning ?: item?.text.orEmpty(),
                        group = def?.group ?: "Side", legacyFrom = listOf(id),
                    )
                }
                id == SENIORITY_RETIRED -> {
                    val actId = key("legacy_${id}_break")
                    activities += WeekActivity(
                        id = actId, kind = WeekKinds.BREAK, title = "Retired",
                        choices = listOf(typedChoice(content, "week_break_what_retired", "break_what", actId, 0)),
                        legacyFrom = listOf(id),
                    )
                    // Round 4, A-D2: the old seniority assertion stays a separate, removable legacy detail.
                    unassigned += WeekDetail(
                        id = key("legacy_detail_${id}"), text = item?.text?.ifBlank { null } ?: "They are retired and in no hurry.",
                        question = "Other week details", source = id,
                    )
                }
                id in MAPPED_JOB_IDS -> mappedActivities(id, content, work, ::key) { text, detailId ->
                    unassigned += WeekDetail(
                        id = key("legacy_detail_$detailId"), text = text, question = "Other week details", source = detailId,
                    )
                }.let { activities += it }
                id in SPLIT_JOB_IDS -> splitActivities(id, content, work, ::key).let { activities += it }
                item != null && part == "job" && id in KNOWN_JOB_IDS -> {
                    val actId = key("legacy_${id}_job")
                    activities += WeekActivity(
                        id = actId, kind = WeekKinds.JOB, title = item.label,
                        choices = listOf(WeekChoice(
                            instanceId = "${actId}_job_role",
                            id = item.id, questionId = "job_role", question = "What do they do?",
                            label = item.label, meaning = item.text,
                        )),
                        legacyFrom = listOf(id),
                    )
                }
                part in setOf("field", "workplace", "seniority", "feeling", "setup", "commute") -> details += Triple(id, part, item)
                else -> unassigned += WeekDetail(
                    id = key("legacy_detail_$id"), text = item?.text ?: id, question = "Other week details", source = id,
                )
            }
        }
        // Old details attach only when exactly one activity can own that detail kind.
        val attached = activities.toMutableList()
        for ((id, part, item) in details) {
            val label = item?.label ?: id
            val text = item?.text.orEmpty()
            val owners = attached.mapNotNull { a -> compatibleQuestion(a.kind, part)?.let { q -> a.id to q } }
            if (part == "setup") {
                val narr = attached.filter { it.kind in NARRATIVE_KINDS }
                if (narr.size == 1 && text.isNotBlank()) {
                    val i = attached.indexOfFirst { it.id == narr.single().id }
                    val old = attached[i]
                    attached[i] = old.copy(narrative = listOf(old.narrative, text).filter { it.isNotBlank() }.joinToString(" "))
                } else unassigned += WeekDetail(key("legacy_detail_$id"), text.ifBlank { id }, "Other week details", id)
                continue
            }
            if (owners.size == 1) {
                val (actId, qid) = owners.single()
                val i = attached.indexOfFirst { it.id == actId }
                val old = attached[i]
                attached[i] = old.copy(choices = old.choices + WeekChoice(
                    instanceId = "${actId}_${qid}_$id", id = id, questionId = qid,
                    question = questionLabel(content, qid), label = label, meaning = text,
                ))
            } else {
                unassigned += WeekDetail(key("legacy_detail_$id"), text.ifBlank { label }, "Other week details", id)
            }
        }
        return WeekPlan(activities = attached, also = sides, unassigned = unassigned)
    }

    private fun questionLabel(content: WeekContent, questionId: String): String =
        content.question(questionId)?.label ?: questionId.replaceFirstChar { it.uppercaseChar() }

    /** A bundled choice as a stored typed choice (meaning and question label snapshotted). */
    internal fun typedChoice(content: WeekContent, id: String, questionId: String, activityId: String, index: Int): WeekChoice {
        val def = content.choiceDef(id)
        val q = content.question(questionId)
        return WeekChoice(
            instanceId = "${activityId}_${questionId}_${index}",
            id = id, questionId = questionId, question = q?.label ?: questionId.replaceFirstChar { it.uppercaseChar() },
            label = def?.label ?: id, meaning = def?.meaning.orEmpty(),
        )
    }

    private fun legacyAssertion(instanceId: String, id: String, label: String, meaning: String): WeekChoice =
        WeekChoice(instanceId = instanceId, id = id, questionId = LEGACY_QUESTION_ID, question = LEGACY_QUESTION,
            label = label, meaning = meaning)

    /**
     * The fixed mapping for the old combined job picks (Round 4, A-D2 editorial SPLIT rows). Each activity
     * asserts only what its old text said: study is never duplicated in a job, new selections use the
     * split ids, and the old combined assertion stays a separately removable legacy detail (never active
     * facts, never re-synthesised into a new claim).
     */
    private fun mappedActivities(
        id: String, content: WeekContent, work: OptionFile?, key: (String) -> String,
        legacyDetail: (String, String) -> Unit,
    ): List<WeekActivity> {
        val text = work?.byId(id)?.text.orEmpty()
        val label = work?.byId(id)?.label ?: id
        fun study(actId: String, assertion: WeekChoice): WeekActivity =
            WeekActivity(actId, WeekKinds.STUDY, "Study", choices = listOf(assertion), legacyFrom = listOf(id))
        fun typedStudy(actId: String, choiceId: String): WeekActivity =
            WeekActivity(actId, WeekKinds.STUDY, "Study",
                choices = listOf(typedChoice(content, choiceId, "study_kind", actId, 0)), legacyFrom = listOf(id))
        fun job(actId: String, title: String, assertion: WeekChoice): WeekActivity =
            WeekActivity(actId, WeekKinds.JOB, title, choices = listOf(assertion), legacyFrom = listOf(id))
        fun typedJob(actId: String, choiceId: String): WeekActivity {
            val title = content.choiceDef(choiceId)?.label ?: choiceId
            return WeekActivity(actId, WeekKinds.JOB, title,
                choices = listOf(typedChoice(content, choiceId, "job_role", actId, 0)), legacyFrom = listOf(id))
        }
        fun oldDetail() { if (text.isNotBlank()) legacyDetail(text, "$id#combined") }
        return when (id) {
            // Still studying, never silently college: the old id keeps its authored legacy meaning.
            JOB_STUDENT -> listOf(study(key("legacy_${id}_study"),
                legacyAssertion("legacy_${id}_study_old", id, "Still studying", "They're still studying.")))
            JOB_STUDENT_WEEKENDS -> {
                val s = key("legacy_${id}_study"); val j = key("legacy_${id}_job")
                oldDetail()
                listOf(
                    study(s, legacyAssertion("${s}_study", "$id#study", "Study", "They study during the week.")),
                    typedJob(j, "work_job_weekend_work"),
                )
            }
            JOB_COLLEGE_TUTOR -> {
                val s = key("legacy_${id}_study"); val j = key("legacy_${id}_job")
                oldDetail()
                listOf(typedStudy(s, "week_study_kind_college"), typedJob(j, "work_job_tutor_only"))
            }
            JOB_WEEKEND_TUTOR -> {
                val s = key("legacy_${id}_study"); val j = key("legacy_${id}_job")
                oldDetail()
                listOf(
                    study(s, legacyAssertion("${s}_study", "$id#study", "Study", "They study through the week.")),
                    typedJob(j, "work_job_weekend_tutor_only"),
                )
            }
            JOB_GRADUATE_STUDENT -> {
                val s = key("legacy_${id}_study")
                legacyDetail("They teach a little alongside postgraduate study.", "$id#teaching")
                listOf(typedStudy(s, "work_job_postgraduate_only"))
            }
            JOB_CAREGIVER -> {
                val a = key("legacy_${id}_care")
                oldDetail()
                listOf(WeekActivity(a, WeekKinds.CARE, "Caring for a relative",
                    choices = listOf(typedChoice(content, "work_job_care_only", "care_who", a, 0)), legacyFrom = listOf(id)))
            }
            JOB_LOOKING_FOR_WORK -> {
                val a = key("legacy_${id}_search")
                listOf(WeekActivity(a, WeekKinds.SEARCH, "Looking for work",
                    choices = listOf(legacyAssertion("${a}_search", id, label, text)), legacyFrom = listOf(id)))
            }
            JOB_BETWEEN_JOBS -> {
                val a = key("legacy_${id}_break")
                oldDetail()
                listOf(WeekActivity(a, WeekKinds.BREAK, "Between jobs",
                    choices = listOf(typedChoice(content, "work_job_between_jobs_only", "break_what", a, 0)), legacyFrom = listOf(id)))
            }
            JOB_CAREER_BREAK -> {
                val a = key("legacy_${id}_break")
                listOf(WeekActivity(a, WeekKinds.BREAK, "Time off",
                    choices = listOf(legacyAssertion("${a}_break", id, label, text)), legacyFrom = listOf(id)))
            }
            JOB_FREELANCER -> {
                val a = key("legacy_${id}_independent")
                listOf(WeekActivity(a, WeekKinds.INDEPENDENT, "Freelance work",
                    choices = listOf(legacyAssertion("${a}_ind", id, label, text)), legacyFrom = listOf(id)))
            }
            JOB_VOLUNTEER -> {
                val v = key("legacy_${id}_volunteer"); val j = key("legacy_${id}_job")
                oldDetail()
                listOf(
                    WeekActivity(v, WeekKinds.VOLUNTEER, "Volunteering",
                        choices = listOf(typedChoice(content, "work_job_volunteer_only", "vol_do", v, 0)), legacyFrom = listOf(id)),
                    job(j, "Paid work", legacyAssertion("${j}_work", "$id#work", "Paid work", "Works the rest of the week.")),
                )
            }
            else -> emptyList()
        }
    }

    /** The new split job choices when they appear as an old pick (each keeps its own kind and question). */
    private fun splitActivities(id: String, content: WeekContent, work: OptionFile?, key: (String) -> String): List<WeekActivity> {
        val item = work?.byId(id)
        val label = content.choiceDef(id)?.label ?: item?.label ?: id
        fun activity(kind: String, title: String, questionId: String): WeekActivity {
            val actId = key("legacy_${id}_split")
            return WeekActivity(actId, kind, title,
                choices = listOf(typedChoice(content, id, questionId, actId, 0)), legacyFrom = listOf(id))
        }
        return when (id) {
            "work_job_college_student", "work_job_postgraduate_only" -> listOf(activity(WeekKinds.STUDY, "Study", "study_kind"))
            "work_job_weekend_work", "work_job_tutor_only", "work_job_weekend_tutor_only" ->
                listOf(activity(WeekKinds.JOB, label, "job_role"))
            "work_job_care_only" -> listOf(activity(WeekKinds.CARE, "Caring for a relative", "care_who"))
            "work_job_volunteer_only" -> listOf(activity(WeekKinds.VOLUNTEER, "Volunteering", "vol_do"))
            "work_job_between_jobs_only" -> listOf(activity(WeekKinds.BREAK, "Between jobs", "break_what"))
            else -> emptyList()
        }
    }

    // ---- first accepted save: stable persisted ids, allocated once ----

    private fun isPreview(plan: WeekPlan): Boolean =
        plan.activities.any { it.id.startsWith("legacy_") || it.id.startsWith("tmp_") } ||
            plan.also.any { it.instanceId.startsWith("legacy_side_") } ||
            plan.unassigned.any { it.id.startsWith("legacy_detail_") }

    /**
     * Allocates persistent local ids for a preview plan once: activities act_1..., choice instance ids
     * "<activity>_c<i>", custom ids "<activity>_w<i>", sides side_1..., unassigned details detail_1....
     * A plan that already holds persisted ids is returned unchanged, so a second save keeps the same ids.
     */
    fun materialize(plan: WeekPlan): WeekPlan {
        if (!isPreview(plan)) return plan
        val used = mutableSetOf<String>()
        fun id(prefix: String, n: Int): String {
            var k = "${prefix}_$n"
            var m = n
            while (!used.add(k)) k = "${prefix}_${++m}"
            return k
        }
        var actN = 0
        val activities = plan.activities.map { a ->
            val newId = id("act", ++actN)
            a.copy(
                id = newId,
                choices = a.choices.mapIndexed { i, c -> c.copy(instanceId = "${newId}_c${i + 1}") },
                custom = a.custom.mapIndexed { i, c -> c.copy(id = "${newId}_w${i + 1}") },
            )
        }
        val also = plan.also.mapIndexed { i, s -> s.copy(instanceId = "side_${i + 1}") }
        val unassigned = plan.unassigned.mapIndexed { i, d -> d.copy(id = "detail_${i + 1}") }
        return plan.copy(activities = activities, also = also, unassigned = unassigned)
    }

    /** Fills in blank meanings/labels from the bundle when it knows the choice; never drops an unknown choice. */
    fun syncMeanings(plan: WeekPlan, content: WeekContent, all: Map<String, OptionFile> = emptyMap()): WeekPlan {
        fun lookup(id: String, qid: String): Pair<String, String>? {
            content.choiceDef(id)?.let { return it.label to it.meaning }
            content.sideDef(id)?.let { return it.label to it.meaning }
            all.values.firstNotNullOfOrNull { it.byId(id) }?.let { return it.label to it.text }
            content.question(qid)?.let { q ->
                content.optionsFor(q.id, all).firstOrNull { it.id == id }?.let { return it.label to it.meaning }
            }
            return null
        }
        fun fixChoice(c: WeekChoice): WeekChoice {
            if (c.label.isNotBlank() && c.meaning.isNotBlank()) return c
            val found = lookup(c.id, c.questionId) ?: return c
            return c.copy(label = c.label.ifBlank { found.first }, meaning = c.meaning.ifBlank { found.second })
        }
        return plan.copy(activities = plan.activities.map { a -> a.copy(choices = a.choices.map(::fixChoice)) })
    }

    /**
     * The save preparation (A3 storage decision). A typed week stays the sole source: picks["work"] is
     * rewritten to only an accurate legacy projection. A legacy card's preview is materialized once, its
     * original picks archived on the week in the same step, and its accurate projection written back.
     */
    fun prepareForSave(card: CharacterCard, content: WeekContent, all: Map<String, OptionFile> = emptyMap()): CharacterCard {
        val existing = card.week
        if (existing != null) {
            val synced = syncMeanings(existing, content, all)
            val projection = exportProjection(synced)
            val picks = card.picks.toMutableMap()
            if (projection.isEmpty()) picks.remove("work") else picks["work"] = projection
            return card.copy(week = synced, picks = picks)
        }
        val workPicks = card.picks["work"].orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
        if (workPicks.isEmpty()) return card
        val preview = project(workPicks, content, all)
        if (preview.isEmpty) return card
        val materialized = syncMeanings(materialize(preview), content, all)
        val archive = workPicks.map { id -> WeekLegacyPick(id, all["work"]?.byId(id)?.text.orEmpty()) }
        val week = materialized.copy(legacy = archive)
        val projection = exportProjection(week)
        val picks = card.picks.toMutableMap()
        if (projection.isEmpty()) picks.remove("work") else picks["work"] = projection
        return card.copy(week = week, picks = picks)
    }

    /**
     * Only the accurate legacy projection of the typed week: a plain occupation with its catalogue id, a
     * plain college study, a between-jobs break, and kept sides. Combined picks are omitted whenever they
     * would add an assertion (a weekend, teaching, paid work for a volunteer), and the archive is never
     * republished.
     */
    fun exportProjection(week: WeekPlan): List<String> {
        val out = linkedSetOf<String>()
        for (a in week.activities) {
            if (a.past) continue
            if (a.choices.any { it.questionId == LEGACY_QUESTION_ID }) continue
            when (a.kind) {
                WeekKinds.JOB -> {
                    val roles = a.choices.filter { it.questionId == "job_role" }
                    if (roles.size == 1 && roles.single().id in KNOWN_JOB_IDS && roles.single().id !in MAPPED_JOB_IDS)
                        out += roles.single().id
                }
                WeekKinds.STUDY -> {
                    val kinds = a.choices.filter { it.questionId == "study_kind" }.map { it.id }
                    if (kinds == listOf("week_study_kind_college") || JOB_STUDENT in a.choices.map { it.id }) out += JOB_STUDENT
                    else kinds.firstOrNull { it in setOf("work_job_college_student", "work_job_postgraduate_only") }?.let { out += it }
                }
                WeekKinds.BREAK -> {
                    val picked = a.choices.filter { it.questionId == "break_what" }.map { it.id }
                    if (JOB_BETWEEN_JOBS in picked) out += JOB_BETWEEN_JOBS
                    else if ("work_job_between_jobs_only" in picked) out += "work_job_between_jobs_only"
                }
                WeekKinds.CARE -> {
                    if (a.choices.any { it.questionId == "care_who" && it.id == "work_job_care_only" }) out += "work_job_care_only"
                }
                WeekKinds.VOLUNTEER -> {
                    if (a.choices.any { it.questionId == "vol_do" && it.id == "work_job_volunteer_only" }) out += "work_job_volunteer_only"
                }
                else -> Unit
            }
        }
        for (s in week.also) if (s.id in SIDE_IDS) out += s.id
        return out.toList()
    }

    private val SIDE_IDS = linkedSetOf(
        "work_side_driving", "work_side_used_books", "work_side_photography", "work_side_tuition", "work_side_reselling",
        "work_side_business", "work_side_freelance_design", "work_side_freelance_coding", "work_side_freelance_editing",
        "work_side_translation", "work_side_repairs", "work_side_alterations", "work_side_gardening", "work_side_baking",
        "work_side_catering", "work_side_food_stall", "work_side_crafts", "work_side_scrap", "work_side_music",
        "work_side_wedding_singing", "work_side_henna", "work_side_coaching", "work_side_yoga_classes", "work_side_events",
        "work_side_partner_books", "work_side_rented_room", "work_side_car_rent", "work_side_land", "work_side_blog",
        "work_side_none",
    )

    /** The copy put into a portable export: no archive, and old work picks only as an accurate projection. */
    fun portable(card: CharacterCard): CharacterCard {
        val week = card.week ?: return card
        val projection = exportProjection(week)
        val picks = card.picks.toMutableMap()
        if (projection.isEmpty()) picks.remove("work") else picks["work"] = projection
        return card.copy(week = week.withoutArchive(), picks = picks)
    }
}