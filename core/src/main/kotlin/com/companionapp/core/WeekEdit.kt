package com.companionapp.core

import kotlinx.serialization.Serializable

/** A routine block linked to one activity. Hours live in RoutineBlock; this only holds the reference. */
@Serializable
data class WeekRoutineLink(val activityId: String, val blockKey: String)

/**
 * The links between activities and routine blocks, kept beside the card (A3: hours are outside the week).
 * Round 4, A-D2: [modes] records each activity's own hours choice ("regular", "varies" or "no_fixed") so
 * Varies and No fixed hours add no fabricated timetable. A block has at most one owning activity.
 */
@Serializable
data class WeekLinks(
    val links: List<WeekRoutineLink> = emptyList(),
    val modes: Map<String, String> = emptyMap(),
) {
    fun keysFor(activityId: String): List<String> = links.filter { it.activityId == activityId }.map { it.blockKey }
    /** Every activity with a link or an hours choice. */
    fun owners(): Set<String> = links.map { it.activityId }.toSet() + modes.keys
    fun ownerOf(blockKey: String): String? = links.firstOrNull { it.blockKey == blockKey }?.activityId
    fun withoutActivity(activityId: String): WeekLinks = WeekLinks(
        links.filterNot { it.activityId == activityId }, modes - activityId,
    )
    fun withoutBlock(blockKey: String): WeekLinks = WeekLinks(links.filterNot { it.blockKey == blockKey }, modes)
    fun link(activityId: String, blockKey: String): WeekLinks {
        val cleaned = links.filterNot { it.blockKey == blockKey }
        return if (cleaned.any { it.activityId == activityId && it.blockKey == blockKey }) this
        else WeekLinks(cleaned + WeekRoutineLink(activityId, blockKey), modes)
    }
    /** Detaches a block from its activity without deleting the block. */
    fun unlink(blockKey: String): WeekLinks = withoutBlock(blockKey)
    fun modeFor(activityId: String): String = modes[activityId].orEmpty()
    fun setMode(activityId: String, mode: String): WeekLinks =
        WeekLinks(links, if (mode.isBlank()) modes - activityId else modes + (activityId to mode))
    fun remapKey(oldKey: String, newKey: String): WeekLinks =
        if (oldKey == newKey) this else WeekLinks(links.map { if (it.blockKey == oldKey) it.copy(blockKey = newKey) else it }, modes)

    companion object {
        const val KEY = "week.routine_links"
        fun read(store: Store): WeekLinks = store.get(KEY)
            ?.let { runCatching { lenientJson.decodeFromString(WeekLinks.serializer(), it) }.getOrNull() } ?: WeekLinks()
        fun write(store: Store, links: WeekLinks) =
            store.put(KEY, lenientJson.encodeToString(WeekLinks.serializer(), links))
    }
}

/** One routine block an activity points at. */
data class BlockRef(val index: Int, val key: String, val block: RoutineBlock) {
    val label: String get() = WeekRoutine.label(block)
}

object WeekRoutine {
    /** A persistent block ID when it has one; legacy blocks keep the content-derived key so old links still match. */
    fun key(b: RoutineBlock) = if (b.id.isNotBlank()) "id:${b.id}" else "${b.days}|${b.start}-${b.end}|${b.what}"
    fun normTime(t: String): String = if (t.isBlank()) "" else t.trim().padStart(5, '0')
    fun label(b: RoutineBlock): String {
        val days = if (Occurrences.isExtra(b)) "${b.days} ${b.firstDay}" else b.days.replace(",", " ")
        val hours = if (b.start.isBlank()) "until ${b.end}" else "${b.start}\u2013${b.end}"
        val dates = if (Occurrences.isExtra(b)) "" else
            (if (b.firstDay.isBlank()) "" else ", from ${b.firstDay}") + (if (b.lastDay.isBlank()) "" else ", last day ${b.lastDay}")
        return "$days $hours ${b.what}".trim() + dates + if (b.check) ", hours to check" else ""
    }

    private fun number(b: RoutineBlock) = b.id.removePrefix("blk_").toIntOrNull() ?: 0
    fun highestBlock(r: Routine): Int = maxOf(r.retiredBlockNumber, r.blocks.maxOfOrNull(::number) ?: 0)

    /** The routine without those blocks; their IDs stay used. */
    fun without(r: Routine, drop: (RoutineBlock) -> Boolean): Routine {
        val gone = r.blocks.filter(drop)
        return if (gone.isEmpty()) r
        else r.copy(blocks = r.blocks.filterNot(drop), retiredBlockNumber = maxOf(r.retiredBlockNumber, gone.maxOf(::number)))
    }

    fun nextBlockId(r: Routine): String = "blk_" + (highestBlock(r) + 1)

    /** Gives every block without an ID a persistent "blk_n" one, keeping existing IDs and order. */
    fun ensureIds(routine: Routine): Routine {
        if (routine.blocks.all { it.id.isNotBlank() }) return routine
        var max = highestBlock(routine)
        return routine.copy(blocks = routine.blocks.map { b ->
            if (b.id.isNotBlank()) b else b.copy(id = "blk_" + (++max))
        })
    }

    /** The next persistent "blk_n" id for a new block, never reusing an existing one. */
    fun nextBlockId(blocks: List<RoutineBlock>): String {
        var max = blocks.mapNotNull { it.id.removePrefix("blk_").toIntOrNull() }.maxOrNull() ?: 0
        var id = "blk_" + (++max)
        val used = blocks.map { it.id }.toSet()
        while (id in used) id = "blk_" + (++max)
        return id
    }

    /** The routine blocks linked to [activityId]. */
    fun refs(activityId: String, routine: Routine?, links: WeekLinks): List<BlockRef> {
        val keys = links.keysFor(activityId).toSet()
        if (keys.isEmpty() || routine == null) return emptyList()
        return routine.blocks.mapIndexedNotNull { i, b -> if (key(b) in keys) BlockRef(i, key(b), b) else null }
    }

    /** Confirmed removal: the attached blocks go with the activity. */
    fun removeBlocks(routine: Routine, refs: List<BlockRef>): Routine {
        val drop = refs.map { it.index }.toSet()
        val gone = routine.blocks.filterIndexed { i, _ -> i in drop }
        return routine.copy(blocks = routine.blocks.filterIndexed { i, _ -> i !in drop },
            retiredBlockNumber = maxOf(routine.retiredBlockNumber, gone.maxOfOrNull(::number) ?: 0))
    }

    /** Confirmed removal, keeping the time: the block stays with an edited neutral label and no link. */
    fun detachBlocks(routine: Routine, refs: List<BlockRef>, neutralLabel: String = "Busy"): Routine {
        val byIndex = refs.associateBy { it.index }
        return routine.copy(blocks = routine.blocks.mapIndexed { i, b ->
            if (i !in byIndex) b else b.copy(what = neutralLabel, kind = "", where = "", with = "")
        })
    }
}

/**
 * Round 4, A3.1: every change is draft-only until Save and reversible as a whole group. Nothing is keyed by
 * role, title, array index or number of activities: operations take persistent activity ids.
 */
object WeekEdit {
    /** Duplicate or blank activity identities make ID-based edit and Undo ambiguous. */
    fun duplicateActivityIds(plan: WeekPlan): List<String> {
        val seen = mutableSetOf<String>()
        val duplicates = linkedSetOf<String>()
        for (activity in plan.activities) {
            if (activity.id.isBlank()) duplicates += "(blank)"
            else if (!seen.add(activity.id)) duplicates += activity.id
        }
        return duplicates.toList()
    }

    private const val KEY_LAST_ACTIVITY = "week.last_activity_number"
    private const val KEY_LAST_SIDE = "week.last_side_number"

    private fun highest(ids: Iterable<String>, prefix: String): Int =
        ids.mapNotNull { it.removePrefix(prefix).toIntOrNull() }.filter { it >= 0 }.maxOrNull() ?: 0

    /**
     * Notes the highest activity and side numbers [card] has used outside the week, because Undo puts an older
     * week back whole. The counters only move forward.
     */
    fun reserveIds(store: Store, card: CharacterCard) {
        val week = card.week ?: return
        fun raise(key: String, to: Int) {
            if (to > (store.get(key)?.toIntOrNull() ?: 0)) store.put(key, to.toString())
        }
        store.transaction {
            raise(KEY_LAST_ACTIVITY, maxOf(week.retiredActivityNumber, highest(week.activities.map { it.id }, "act_")))
            raise(KEY_LAST_SIDE, maxOf(week.retiredSideNumber, highest(week.also.map { it.instanceId }, "side_")))
        }
    }

    /** [plan] ready for new activities and sides: their IDs won't repeat one an undone week used or a link still names. */
    fun withReservedIds(store: Store, plan: WeekPlan): WeekPlan = plan.copy(
        retiredActivityNumber = maxOf(plan.retiredActivityNumber, store.get(KEY_LAST_ACTIVITY)?.toIntOrNull() ?: 0,
            highest(WeekLinks.read(store).owners(), "act_")),
        retiredSideNumber = maxOf(plan.retiredSideNumber, store.get(KEY_LAST_SIDE)?.toIntOrNull() ?: 0),
    )

    /** A new persistent activity id, never reusing an existing one. */
    fun nextActivityId(plan: WeekPlan): String {
        val used = plan.activities.map { it.id }.toSet()
        val highest = plan.activities.mapNotNull { it.id.removePrefix("act_").toIntOrNull() }
            .filter { it >= 0 }.maxOrNull() ?: 0
        var n = maxOf(highest, plan.retiredActivityNumber.coerceIn(0, Int.MAX_VALUE - 1)) + 1
        while ("act_$n" in used) n++
        return "act_$n"
    }

    /** Adds an empty activity of [kind] (an entrance tap or "Something else") and returns its new id. */
    fun addActivity(plan: WeekPlan, kind: String, title: String, label: String = ""): Pair<WeekPlan, String> {
        val id = nextActivityId(plan)
        return plan.copy(activities = plan.activities + WeekActivity(id, kind, title, label)) to id
    }

    private fun nextCustomId(activity: WeekActivity): String {
        val used = activity.custom.map { it.id }.toSet()
        val prefix = "${activity.id}_w"
        val highest = activity.custom.mapNotNull { it.id.removePrefix(prefix).toIntOrNull() }
            .filter { it >= 0 }.maxOrNull() ?: 0
        var n = maxOf(highest, activity.retiredCustomNumber) + 1
        while ("$prefix$n" in used) n++
        return "$prefix$n"
    }

    fun titleFor(kind: String, option: WeekOption): String = when (kind) {
        WeekKinds.STUDY -> if (option.questionId == "study_subject") option.label.replaceFirstChar { it.uppercaseChar() } else "Study"
        WeekKinds.CARE -> if (option.id == "work_job_care_only") "Caring for a relative"
        else "Caring for " + option.label.replaceFirstChar { it.lowercaseChar() }
        WeekKinds.SEARCH -> "Looking for work"
        WeekKinds.HOME -> "Running a household"
        WeekKinds.VOLUNTEER -> "Volunteering"
        WeekKinds.BREAK -> "Taking time out"
        WeekKinds.OTHER -> "Something else"
        else -> option.label.replaceFirstChar { it.uppercaseChar() }
    }

    private fun choiceFor(activityId: String, option: WeekOption, content: WeekContent): WeekChoice =
        WeekChoice(
            instanceId = "${activityId}_${option.questionId}_${option.id}",
            id = option.id, questionId = option.questionId,
            question = content.question(option.questionId)?.label ?: option.questionId.replaceFirstChar { it.uppercaseChar() },
            label = option.label, meaning = option.meaning,
        )

    // ---- choosing from search or an entrance ----

    data class ChooseResult(val plan: WeekPlan, val activityId: String, val offerExisting: Boolean = false, val created: Boolean = false)

    /** An activity of the same kind that already holds this exact choice (never merged silently). */
    fun matchingActivity(plan: WeekPlan, option: WeekOption): WeekActivity? =
        plan.activities.firstOrNull { it.kind == option.kind && it.choices.any { c -> c.id == option.id } }

    /** True when the plan already holds this choice in an activity of its kind. */
    fun hasChoice(plan: WeekPlan, kind: String, optionId: String): Boolean =
        plan.activities.any { it.kind == kind && it.choices.any { c -> c.id == optionId } }

    /**
     * Choosing one option from search or an entrance. If a matching activity exists the plan is not changed
     * and [ChooseResult.offerExisting] is true, so the UI can offer "Add to <activity> or add a separate one".
     */
    fun choose(plan: WeekPlan, option: WeekOption, content: WeekContent): ChooseResult {
        matchingActivity(plan, option)?.let { return ChooseResult(plan, it.id, offerExisting = true) }
        return chooseSeparate(plan, option, content)
    }

    /** "Add separate activity" for an option another activity already holds. */
    fun chooseSeparate(plan: WeekPlan, option: WeekOption, content: WeekContent): ChooseResult {
        val id = nextActivityId(plan)
        val activity = WeekActivity(
            id = id, kind = option.kind, title = titleFor(option.kind, option),
            choices = listOf(choiceFor(id, option, content)),
        )
        return ChooseResult(plan.copy(activities = plan.activities + activity), id, created = true)
    }
    fun addChoice(plan: WeekPlan, activityId: String, option: WeekOption, content: WeekContent): WeekPlan =
        update(plan, activityId) { a ->
            if (a.choices.any { it.id == option.id }) a
            else a.copy(choices = a.choices + choiceFor(a.id, option, content))
        }

    fun removeChoice(plan: WeekPlan, activityId: String, instanceId: String): WeekPlan =
        update(plan, activityId) { a -> a.copy(choices = a.choices.filterNot { it.instanceId == instanceId }) }

    fun removeChoiceById(plan: WeekPlan, activityId: String, choiceId: String): WeekPlan =
        update(plan, activityId) { a -> a.copy(choices = a.choices.filterNot { it.id == choiceId }) }

    /** "In my own words": every custom detail gets its own id. */
    fun addCustom(plan: WeekPlan, activityId: String, questionId: String, text: String, content: WeekContent? = null): WeekPlan {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return plan
        return update(plan, activityId) { a ->
            val id = nextCustomId(a)
            val q = content?.question(questionId)?.label ?: questionId
            a.copy(custom = a.custom + WeekCustom(id = id, questionId = questionId, question = q, text = trimmed))
        }
    }

    fun removeCustom(plan: WeekPlan, activityId: String, customId: String): WeekPlan =
        update(plan, activityId) { a ->
            val removed = a.custom.firstOrNull { it.id == customId }
            val retired = removed?.id?.removePrefix("${a.id}_w")?.toIntOrNull() ?: 0
            a.copy(
                custom = a.custom.filterNot { it.id == customId },
                retiredCustomNumber = maxOf(a.retiredCustomNumber, retired),
            )
        }

    fun setCustom(plan: WeekPlan, activityId: String, customId: String, text: String): WeekPlan =
        update(plan, activityId) { a ->
            val next = text.trim()
            a.copy(custom = a.custom.map {
                if (it.id == customId && it.text != next) it.copy(text = next, version = it.version + 1) else it
            })
        }

    fun rename(plan: WeekPlan, activityId: String, title: String, label: String? = null): WeekPlan =
        update(plan, activityId) { a ->
            a.copy(title = title.trim().ifBlank { a.title }, label = if (label == null) a.label else label.trim())
        }

    fun setNarrative(plan: WeekPlan, activityId: String, text: String): WeekPlan =
        update(plan, activityId) { a -> a.copy(narrative = text.trim()) }

    /** "These describe different periods": moves an older activity into an editable past note on confirmation. */
    fun markPast(plan: WeekPlan, activityId: String, note: String): WeekPlan =
        update(plan, activityId, revise = false) { a -> a.copy(past = true, pastNote = note.trim()) }

    fun unmarkPast(plan: WeekPlan, activityId: String): WeekPlan =
        update(plan, activityId, revise = false) { a -> a.copy(past = false, pastNote = "") }

    /** Move up: order changes, never ids or facts ("Changing the order on screen is not a new job"). */
    fun moveUp(plan: WeekPlan, activityId: String): WeekPlan {
        val i = plan.activities.indexOfFirst { it.id == activityId }
        if (i <= 0) return plan
        val list = plan.activities.toMutableList()
        val tmp = list[i - 1]; list[i - 1] = list[i]; list[i] = tmp
        return plan.copy(activities = list)
    }

    private fun update(plan: WeekPlan, activityId: String, revise: Boolean = true,
                       f: (WeekActivity) -> WeekActivity): WeekPlan =
        plan.copy(activities = plan.activities.map { current ->
            if (current.id != activityId) current
            else {
                val next = f(current)
                when {
                    next == current -> current
                    revise -> next.copy(version = current.version + 1)
                    else -> next
                }
            }
        })

    /** Undo restores the whole group exactly as it was. */
    fun undo(previous: WeekPlan): WeekPlan = previous

    /** Appends [incoming] activities (e.g. a mapped old pick chosen from search) under fresh persistent ids. */
    fun adopt(plan: WeekPlan, incoming: List<WeekActivity>): Pair<WeekPlan, List<String>> {
        var work = plan
        val ids = mutableListOf<String>()
        for (inc in incoming) {
            val id = nextActivityId(work)
            val a = inc.copy(
                id = id,
                choices = inc.choices.mapIndexed { i, c -> c.copy(instanceId = "${id}_c${i + 1}") },
                custom = inc.custom.mapIndexed { i, c -> c.copy(id = "${id}_w${i + 1}") },
            )
            work = work.copy(activities = work.activities + a)
            ids += id
        }
        return work to ids
    }
    // ---- starters ("Start with a detail") ----

    data class StarterResult(
        val plan: WeekPlan, val activityId: String, val offerExisting: Boolean = false,
        val created: Boolean = false, val added: List<String> = emptyList(),
    )

    /** The existing activity this starter would add its details to, when there already is a matching one. */
    fun matchingActivity(plan: WeekPlan, starter: WeekStarter): WeekActivity? =
        plan.activities.firstOrNull { a ->
            a.kind == starter.kind && starter.choices.any { sc -> a.choices.any { it.id == sc.id } }
        }

    /** The row stays checked when returning: an activity of its kind already holds every starter choice. */
    fun starterChecked(plan: WeekPlan, starter: WeekStarter): Boolean =
        plan.activities.any { a -> a.kind == starter.kind && starter.choices.all { sc -> a.choices.any { it.id == sc.id } } }

    /** Choosing a starter row: never creates a duplicate automatically when a matching activity exists. */
    fun useStarter(plan: WeekPlan, starter: WeekStarter, content: WeekContent): StarterResult {
        matchingActivity(plan, starter)?.let { return StarterResult(plan, it.id, offerExisting = true) }
        return addStarterSeparate(plan, starter, content)
    }

    /** "Add the detail there": bind the starter's facts to the existing activity, adding only what's missing. */
    fun addStarterTo(plan: WeekPlan, activityId: String, starter: WeekStarter, content: WeekContent): WeekPlan =
        update(plan, activityId) { a ->
            val missing = starter.choices.filter { sc -> a.choices.none { it.id == sc.id } }
            val start = a.choices.size
            a.copy(choices = a.choices + missing.mapIndexed { i, sc ->
                WeekLegacy.typedChoice(content, sc.id, sc.question, a.id, start + i)
            })
        }

    /** "Add separate activity" for a starter whose matching activity already exists. */
    fun addStarterSeparate(plan: WeekPlan, starter: WeekStarter, content: WeekContent): StarterResult {
        val id = nextActivityId(plan)
        val activity = WeekActivity(
            id = id, kind = starter.kind, title = starter.title,
            choices = starter.choices.mapIndexed { i, sc -> WeekLegacy.typedChoice(content, sc.id, sc.question, id, i) },
        )
        return StarterResult(plan.copy(activities = plan.activities + activity), id, created = true,
            added = starter.choices.map { it.id })
    }

    // ---- "Anything else they do regularly?" ----

    /** Adding a side; "Nothing else regularly" is exclusive and other choices clear it. */
    fun addSide(plan: WeekPlan, def: WeekSideDef): WeekPlan {
        if (sideRepresented(plan, def)) return plan
        val cleaned = if (def.id == Weeks.SIDE_NONE) emptyList() else plan.also.filterNot { it.id == Weeks.SIDE_NONE }
        val used = (plan.also + plan.activities.flatMap { a -> a.choices.map { WeekSide(it.instanceId, it.id, it.label, it.meaning) } })
            .map { it.instanceId }.toSet()
        val highest = plan.also.mapNotNull { it.instanceId.removePrefix("side_").toIntOrNull() }
            .filter { it >= 0 }.maxOrNull() ?: 0
        var n = maxOf(highest, plan.retiredSideNumber) + 1
        while ("side_$n" in used) n++
        val next = WeekSide("side_$n", def.id, def.label, def.meaning, def.group)
        return plan.copy(also = cleaned + next)
    }

    fun removeSide(plan: WeekPlan, instanceId: String): WeekPlan {
        val side = plan.also.firstOrNull { it.instanceId == instanceId } ?: return plan
        val retired = side.instanceId.removePrefix("side_").toIntOrNull() ?: 0
        return plan.copy(
            also = plan.also.filterNot { it.instanceId == instanceId },
            retiredSideNumber = maxOf(plan.retiredSideNumber, retired),
        )
    }

    /** A side that is already in the list or already promoted to an activity is not suggested again. */
    fun sideRepresented(plan: WeekPlan, def: WeekSideDef): Boolean =
        plan.also.any { it.id == def.id } || plan.activities.any { a -> a.choices.any { it.id == def.id } }

    /**
     * Promote a side item into its own activity, keeping the same detail identity and original wording.
     * The item leaves the list, so there are never two assertions about the same thing.
     */
    fun promoteSide(plan: WeekPlan, instanceId: String, kind: String, content: WeekContent): WeekPlan {
        val side = plan.side(instanceId) ?: return plan
        val id = nextActivityId(plan)
        val qid = Weeks.promotionQuestion(kind)
        val q = content.question(qid)
        val choice = WeekChoice(
            instanceId = "${id}_${qid}_${side.id}", id = side.id, questionId = qid,
            question = q?.label ?: WeekLegacy.LEGACY_QUESTION, label = side.label, meaning = side.meaning,
        )
        val activity = WeekActivity(id = id, kind = kind, title = side.label, choices = listOf(choice),
            legacyFrom = side.legacyFrom)
        val withoutSide = removeSide(plan, instanceId)
        return withoutSide.copy(activities = withoutSide.activities + activity)
    }

    // ---- "Other week details" ----

    fun assignDetail(plan: WeekPlan, detailId: String, activityId: String, questionId: String, content: WeekContent): WeekPlan {
        val detail = plan.unassigned.firstOrNull { it.id == detailId } ?: return plan
        if (plan.activity(activityId) == null) return plan
        val choice = WeekChoice(
            instanceId = "${activityId}_${questionId}_${detail.id}", id = detail.source.ifBlank { detail.id },
            questionId = questionId, question = content.question(questionId)?.label ?: detail.question,
            label = detail.text.take(OptionValidator.LABEL_MAX), meaning = detail.text, version = detail.version,
        )
        val withChoice = update(plan, activityId) { it.copy(choices = it.choices + choice) }
        return withChoice.copy(unassigned = withChoice.unassigned.filterNot { it.id == detailId })
    }

    fun removeDetail(plan: WeekPlan, detailId: String): WeekPlan =
        plan.copy(unassigned = plan.unassigned.filterNot { it.id == detailId })
    // ---- changing type ----

    data class TypeChange(
        val plan: WeekPlan, val activityId: String, val fromKind: String, val toKind: String,
        val stays: List<WeekChoice>, val reassign: List<WeekChoice>,
        val linkedHours: List<BlockRef>, val proseNote: String?, val lines: List<String>,
    )

    /**
     * Changing one activity's type, shown before anything is committed: what stays, what moves to "Other week
     * details" to reassign, and any linked hours. The id is kept on confirmation; free text stays unless the
     * owner removes it; contradictory prose is shown beside the change and never rewritten. Dismissing the
     * preview is Cancel (the caller keeps the old plan).
     */
    fun changeType(
        plan: WeekPlan, activityId: String, newKind: String, content: WeekContent,
        links: WeekLinks = WeekLinks(), routine: Routine? = null, prose: String = "",
    ): TypeChange {
        val old = plan.activity(activityId)
            ?: return TypeChange(plan, activityId, "", newKind, emptyList(), emptyList(), emptyList(), null, emptyList())
        val linked = WeekRoutine.refs(activityId, routine, links)
        if (newKind == old.kind) return TypeChange(plan, activityId, old.kind, newKind, old.choices, emptyList(), linked, null,
            listOf("Type stays ${WeekKinds.path(old.kind)}."))
        val newQuestions = content.questionsFor(newKind).map { it.id }.toSet()
        fun carry(c: WeekChoice): WeekChoice? {
            if (c.questionId in newQuestions) return c
            val target = carryQuestion(c.questionId, newKind) ?: return null
            if (target !in newQuestions && target != WeekLegacy.LEGACY_QUESTION_ID) return null
            return c.copy(questionId = target, question = content.question(target)?.label ?: c.question)
        }
        val carried = old.choices.map { it to carry(it) }
        val stays = carried.mapNotNull { it.second }
        val reassign = carried.filter { it.second == null }.map { it.first }
        val moved = reassign.map { c ->
            WeekDetail(id = "detail_${old.id}_${c.instanceId}", text = c.meaning.ifBlank { c.label }, question = "Other week details", source = c.id)
        }
        val newActivity = old.copy(kind = newKind, choices = stays, version = old.version + 1)
        val next = plan.copy(
            activities = plan.activities.map { if (it.id == activityId) newActivity else it },
            unassigned = plan.unassigned + moved.filter { d -> plan.unassigned.none { it.id == d.id } },
        )
        val proseTokens = Words.tokens(prose).toSet()
        val oldWords = (listOf(old.title) + old.choices.map { it.label }).flatMap { Words.tokens(it) }.filter { it.length >= 3 }.toSet()
        val matched = oldWords.filter { it in proseTokens }
        val proseNote = if (prose.isNotBlank() && matched.isNotEmpty())
            "Your own words mention ${matched.take(3).joinToString(", ")}. They stay exactly as you wrote them; prose is never rewritten."
        else null
        val lines = buildList {
            add("${old.title}: ${WeekKinds.path(old.kind)} \u2192 ${WeekKinds.path(newKind)} (same activity, same id)")
            add("Stays: " + (if (stays.isEmpty()) "nothing beyond your own words" else stays.joinToString(", ") { it.label }))
            add("To reassign: " + (if (reassign.isEmpty()) "nothing" else reassign.joinToString(", ") { it.label }))
            if (linked.isNotEmpty()) add("Linked hours: " + linked.joinToString(", ") { it.label })
            if (old.custom.isNotEmpty()) add("Kept in your own words: " + old.custom.joinToString(", ") { it.text })
            if (old.narrative.isNotBlank()) add("Saved narrative stays: ${old.narrative}")
            proseNote?.let { add(it) }
        }
        return TypeChange(next, activityId, old.kind, newKind, stays, reassign, linked, proseNote, lines)
    }
    /** The question of [newKind] that can keep a fact chosen under [questionId], if any. */
    fun carryQuestion(questionId: String, newKind: String): String? {
        val feelings = listOfNotNull(
            "study_feeling", "job_feeling", "ind_feeling", "care_feeling", "search_feeling", "home_feel", "vol_feeling", "break_feeling",
        )
        val places = listOf("job_where", "ind_where", "study_where", "vol_where", "location")
        if (questionId in feelings) return Weeks.feelingQuestion(newKind)
        if (questionId in places) return when (newKind) {
            WeekKinds.JOB -> "job_where"
            WeekKinds.INDEPENDENT -> "ind_where"
            WeekKinds.STUDY -> "study_where"
            WeekKinds.VOLUNTEER -> "vol_where"
            else -> null
        }
        return null
    }

    // ---- removing one activity ----

    data class Removal(val plan: WeekPlan, val activity: WeekActivity?, val blocks: List<BlockRef>, val lines: List<String>)

    /** What removing one card would touch: its own details and any routine blocks linked to it. */
    fun removalPreview(plan: WeekPlan, activityId: String, links: WeekLinks = WeekLinks(), routine: Routine? = null): Removal {
        val act = plan.activity(activityId) ?: return Removal(plan, null, emptyList(), emptyList())
        val blocks = WeekRoutine.refs(activityId, routine, links)
        val next = plan.copy(activities = plan.activities.filterNot { it.id == activityId },
            retiredActivityNumber = maxOf(plan.retiredActivityNumber, activityId.removePrefix("act_").toIntOrNull() ?: 0))
        val lines = buildList {
            add("Removing ${act.title} removes ${act.choices.size} chosen detail(s) and ${act.custom.size} own-words detail(s).")
            if (blocks.isNotEmpty()) add("Routine blocks attached: " + blocks.joinToString(", ") { it.label })
            add("Other activities, notes and your own words stay. Nothing is removed until you choose Remove.")
        }
        return Removal(next, act, blocks, lines)
    }

    data class RemovalApplied(val week: WeekPlan, val routine: Routine?, val links: WeekLinks)

    /**
     * Explicit removal. [removeBlocks] takes the attached blocks with the activity; false keeps them as
     * detached blocks under a neutral label. The link is dropped either way.
     */
    fun applyRemoval(removal: Removal, links: WeekLinks, routine: Routine?, removeBlocks: Boolean, neutralLabel: String = "Busy"): RemovalApplied {
        val act = removal.activity ?: return RemovalApplied(removal.plan, routine, links)
        val nextRoutine = when {
            routine == null -> null
            removeBlocks -> WeekRoutine.removeBlocks(routine, removal.blocks)
            else -> WeekRoutine.detachBlocks(routine, removal.blocks, neutralLabel)
        }
        return RemovalApplied(removal.plan, nextRoutine, links.withoutActivity(act.id))
    }

    // ---- summaries ----

    /** One line of chosen details for an activity card, e.g. "Architecture · Rebuilding models before reviews". */
    fun activityLine(activity: WeekActivity): String {
        val parts = (listOf(activity.title) +
            activity.choices.map { it.label } +
            activity.custom.map { it.text }).filter { it.isNotBlank() }
        return parts.distinct().take(4).joinToString(" \u00b7 ")
    }

    /** The lead is the first activity, and only for summaries. Never a mandatory primary job. */
    fun leadSummary(plan: WeekPlan): String = plan.lead?.let { activityLine(it) } ?: ""
}

/** Round 4, A-D2: an activity's own hours choice on Routine and hours. */
object WeekKindsHours {
    const val REGULAR = "regular"
    const val VARIES = "varies"
    const val NO_FIXED = "no_fixed"
    /** The hours changed and nobody has said how; see [TimetableEdit.hold]. */
    const val CHECK = "check"
    val ALL = listOf(REGULAR, VARIES, NO_FIXED, CHECK)
}

/** Small shared helpers for the week editor. */
object Weeks {
    const val SIDE_KIND = "side"
    const val SIDE_NONE = "work_side_none"

    /** Which question of [kind] a promoted side item joins ("Ask which group it belongs under"). */
    fun promotionQuestion(kind: String): String = when (kind) {
        WeekKinds.JOB -> "job_role"
        WeekKinds.INDEPENDENT -> "ind_offer"
        WeekKinds.VOLUNTEER -> "vol_do"
        WeekKinds.HOME -> "home_falls"
        WeekKinds.CARE -> "care_help"
        WeekKinds.STUDY -> "study_takes"
        WeekKinds.SEARCH -> "search_how"
        WeekKinds.BREAK -> "break_now"
        else -> WeekLegacy.LEGACY_QUESTION_ID
    }

    /** The feeling question of [kind], when it has one. */
    fun feelingQuestion(kind: String): String? = when (kind) {
        WeekKinds.STUDY -> "study_feeling"
        WeekKinds.JOB -> "job_feeling"
        WeekKinds.INDEPENDENT -> "ind_feeling"
        WeekKinds.CARE -> "care_feeling"
        WeekKinds.SEARCH -> "search_feeling"
        WeekKinds.HOME -> "home_feel"
        WeekKinds.VOLUNTEER -> "vol_feeling"
        WeekKinds.BREAK -> "break_feeling"
        else -> null
    }
}
