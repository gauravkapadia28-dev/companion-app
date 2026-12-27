package com.companionapp.core

/** One group on Routine and hours: Sleep first, then one card per activity, then unlinked blocks. */
data class RoutineGroup(
    /** The stable activity id for an activity group; "" for Sleep and the unlinked legacy group. */
    val activityId: String,
    val title: String,
    /** "sleep", "activity" or "unlinked". */
    val kind: String,
    /** "" / regular / varies / no_fixed for an activity group. */
    val mode: String = "",
    val blocks: List<BlockRef> = emptyList(),
    val past: Boolean = false,
) {
    val isSleep: Boolean get() = kind == "sleep"
    val isUnlinked: Boolean get() = kind == "unlinked"
}

data class RoutineEditResult(val draft: RoutineDraft? = null, val problem: String? = null) {
    val ok: Boolean get() = draft != null
}

/** What changing an activity to No fixed hours would affect, shown before anything is committed. */
data class NoFixedPreview(
    val activityId: String,
    val title: String,
    val affected: List<BlockRef>,
    val lines: List<String>,
)

/**
 * Round 4, A5b/A-D2: Routine and hours as a draft. Every change is pure and draft-only until the reviewed
 * Save writes the routine and its activity links together. Nothing is keyed by label or list position:
 * activities and blocks keep persistent ids, a block has at most one owning activity, and clearing a link
 * detaches the block without deleting it.
 */
data class RoutineDraft(val routine: Routine, val links: WeekLinks)

object RoutinePlanner {
    private fun isSleep(b: RoutineBlock) = b.kind == "sleep" || (b.kind.isBlank() && b.phone == "asleep")

    /**
     * Loads the draft from the stored routine and links. Every block gets a persistent id; a legacy block's
     * old content-derived link key is remapped in the same step so old links never break.
     */
    fun start(routine: Routine?, links: WeekLinks): RoutineDraft {
        val base = routine ?: Routine()
        var out = links
        val blocks = base.blocks.toMutableList()
        for (i in blocks.indices) {
            val b = blocks[i]
            if (b.id.isNotBlank()) continue
            val oldKey = WeekRoutine.key(b)
            val nb = b.copy(id = WeekRoutine.nextBlockId(base.copy(blocks = blocks)))
            out = out.remapKey(oldKey, WeekRoutine.key(nb))
            blocks[i] = nb
        }
        return RoutineDraft(base.copy(blocks = blocks), out)
    }

    /** The same draft with any missing persistent block ids filled in (used right before Save). */
    fun normalized(draft: RoutineDraft): RoutineDraft {
        val ensured = WeekRoutine.ensureIds(draft.routine)
        if (ensured == draft.routine) return draft
        var links = draft.links
        draft.routine.blocks.forEachIndexed { i, old ->
            val new = ensured.blocks[i]
            if (old.id.isBlank() && new.id.isNotBlank()) links = links.remapKey(WeekRoutine.key(old), WeekRoutine.key(new))
        }
        return draft.copy(routine = ensured, links = links)
    }

    /** Sleep first, then each activity in its visit order, then blocks not linked to any activity. */
    fun groups(plan: WeekPlan, draft: RoutineDraft): List<RoutineGroup> {
        val routine = draft.routine
        val sleep = routine.blocks.mapIndexedNotNull { i, b -> if (isSleep(b)) BlockRef(i, WeekRoutine.key(b), b) else null }
        val linked = draft.links.links.map { it.blockKey }.toSet()
        val activities = plan.activities.map { a ->
            RoutineGroup(
                activityId = a.id, title = if (a.label.isBlank()) a.title else "${a.title} · ${a.label}",
                kind = "activity", mode = draft.links.modeFor(a.id),
                blocks = WeekRoutine.refs(a.id, routine, draft.links), past = a.past,
            )
        }
        val unlinked = routine.blocks.mapIndexedNotNull { i, b ->
            val key = WeekRoutine.key(b)
            if (isSleep(b) || key in linked) null else BlockRef(i, key, b)
        }
        val out = mutableListOf<RoutineGroup>()
        out += RoutineGroup("", "Sleep", "sleep", blocks = sleep)
        out += activities
        if (unlinked.isNotEmpty()) out += RoutineGroup("", "Regular commitment", "unlinked", blocks = unlinked)
        return out
    }

    /** Blocks not attached to any activity (legacy or cleared): still editable, with Assign or Clear. */
    fun unlinked(draft: RoutineDraft): List<BlockRef> {
        val linked = draft.links.links.map { it.blockKey }.toSet()
        return draft.routine.blocks.mapIndexedNotNull { i, b ->
            val key = WeekRoutine.key(b)
            if (isSleep(b) || key in linked) null else BlockRef(i, key, b)
        }
    }

    /** Adds one named block for an activity (Add hours). Exact commitments get zero jitter. */
    fun addHours(
        plan: WeekPlan, draft: RoutineDraft, activityId: String, days: String,
        start: String, end: String, what: String, where: String = "",
        phone: String = "nearby", kind: String = "",
    ): RoutineEditResult {
        val activity = plan.activity(activityId) ?: return RoutineEditResult(problem = "Choose an activity first.")
        RoutineCheck.timeProblem(start, end)?.let { return RoutineEditResult(problem = it) }
        if (days.isBlank()) return RoutineEditResult(problem = "Choose at least one day.")
        val name = what.trim().ifBlank { activity.title.ifBlank { "Regular commitment" } }
        val id = WeekRoutine.nextBlockId(draft.routine)
        val block = RoutineBlock(
            days = days.trim(), start = WeekRoutine.normTime(start), end = WeekRoutine.normTime(end), what = name,
            where = where.trim(), phone = if (phone.trim().lowercase() in LifeEngine.PHONES) phone.trim().lowercase() else "nearby",
            kind = kind.trim().lowercase(), jitterMinutes = 0, id = id,
        )
        RoutineCheck.clash(draft.routine.blocks, block)?.let {
            return RoutineEditResult(problem = "These times clash with \"$it\". Nothing was changed.")
        }
        val nextRoutine = draft.routine.copy(blocks = draft.routine.blocks + block)
        val nextLinks = draft.links.link(activityId, WeekRoutine.key(block)).setMode(activityId, WeekKindsHours.REGULAR)
        return RoutineEditResult(RoutineDraft(nextRoutine, nextLinks))
    }

    /** Edits one block in place; its persistent id and any links stay. */
    fun editBlock(draft: RoutineDraft, blockKey: String, updated: RoutineBlock): RoutineEditResult {
        val index = draft.routine.blocks.indexOfFirst { WeekRoutine.key(it) == blockKey }
        if (index < 0) return RoutineEditResult(problem = "That block is no longer there.")
        val old = draft.routine.blocks[index]
        RoutineCheck.timeProblem(updated.start, updated.end)?.let { return RoutineEditResult(problem = it) }
        if (updated.what.isBlank()) return RoutineEditResult(problem = "Say what they're doing.")
        if (updated.days.isBlank()) return RoutineEditResult(problem = "Choose at least one day.")
        val clean = updated.copy(
            id = old.id.ifBlank { WeekRoutine.nextBlockId(draft.routine) },
            firstDay = updated.firstDay.ifBlank { old.firstDay }, lastDay = updated.lastDay.ifBlank { old.lastDay },
            // The block editor doesn't show this; [TimetableEdit.setAnywhere] changes it.
            anywhere = old.anywhere,
            // New days or times answer the question; anything else leaves it open.
            check = old.check && RoutineCheck.daysOf(updated.days) == RoutineCheck.daysOf(old.days) &&
                WeekRoutine.normTime(updated.start) == WeekRoutine.normTime(old.start) &&
                WeekRoutine.normTime(updated.end) == WeekRoutine.normTime(old.end),
            what = updated.what.trim(), days = updated.days.trim(),
            start = WeekRoutine.normTime(updated.start), end = WeekRoutine.normTime(updated.end),
            phone = if (updated.phone.trim().lowercase() in LifeEngine.PHONES) updated.phone.trim().lowercase() else "nearby",
            jitterMinutes = 0,
        )
        RoutineCheck.clash(draft.routine.blocks, clean, ignoredIndex = index)?.let {
            return RoutineEditResult(problem = "These times clash with \"$it\". Nothing was changed.")
        }
        val blocks = draft.routine.blocks.toMutableList()
        blocks[index] = clean
        var links = draft.links
        val oldKey = WeekRoutine.key(old); val newKey = WeekRoutine.key(clean)
        if (oldKey != newKey) links = links.remapKey(oldKey, newKey)
        val routine = draft.routine.copy(blocks = blocks)
        return RoutineEditResult(RoutineDraft(routine, TimetableEdit.settled(links, routine, clean.id)))
    }

    /** Explicitly removes one block and any link pointing at it. */
    fun removeBlock(draft: RoutineDraft, blockKey: String): RoutineDraft {
        return RoutineDraft(WeekRoutine.without(draft.routine) { WeekRoutine.key(it) == blockKey }, draft.links.withoutBlock(blockKey))
    }

    /** Assigns a block to an activity (Regular commitment). The block moves, never duplicates. */
    fun assign(draft: RoutineDraft, blockKey: String, activityId: String): RoutineDraft {
        if (draft.routine.blocks.none { WeekRoutine.key(it) == blockKey }) return draft
        return draft.copy(links = draft.links.link(activityId, blockKey).setMode(activityId, WeekKindsHours.REGULAR))
    }

    /** Clear: detaches the link without deleting the block (it stays an unlinked Regular commitment). */
    fun clearLink(draft: RoutineDraft, blockKey: String): RoutineDraft {
        if (draft.links.ownerOf(blockKey) == null) return draft
        return draft.copy(links = draft.links.withoutBlock(blockKey))
    }

    /** Varies adds no fabricated timetable: only the activity's own hours choice changes. */
    fun setVaries(draft: RoutineDraft, activityId: String): RoutineDraft =
        draft.copy(links = draft.links.setMode(activityId, WeekKindsHours.VARIES))

    /** What switching an activity to No fixed hours would touch, before anything is committed. */
    fun noFixedPreview(plan: WeekPlan, draft: RoutineDraft, activityId: String): NoFixedPreview {
        val act = plan.activity(activityId)
        val title = act?.let { if (it.label.isBlank()) it.title else "${it.title} · ${it.label}" } ?: "This activity"
        val affected = WeekRoutine.refs(activityId, draft.routine, draft.links)
        val lines = buildList {
            add("$title: No fixed hours.")
            if (affected.isNotEmpty()) add("Recurring blocks affected: " + affected.joinToString(", ") { it.label })
            add("Keep them unlinked as Regular commitments, or remove them explicitly. Nothing changes until you choose.")
        }
        return NoFixedPreview(activityId, title, affected, lines)
    }

    /**
     * Confirms No fixed hours. [keepBlocks] keeps the affected recurring blocks detached as Regular
     * commitments; false removes them explicitly. Cancel never calls this, so nothing changes.
     */
    fun applyNoFixed(draft: RoutineDraft, activityId: String, keepBlocks: Boolean): RoutineDraft {
        val refs = WeekRoutine.refs(activityId, draft.routine, draft.links)
        val routine = if (keepBlocks) draft.routine else WeekRoutine.removeBlocks(draft.routine, refs)
        return RoutineDraft(routine, draft.links.withoutActivity(activityId).setMode(activityId, WeekKindsHours.NO_FIXED))
    }

    /** Removing an activity: WeekEdit.removalPreview explains orphan choices; blocks go with it or stay
     *  detached; restoring the previous draft is the whole-group Undo. */
    fun removalPreview(plan: WeekPlan, draft: RoutineDraft, activityId: String): WeekEdit.Removal =
        WeekEdit.removalPreview(plan, activityId, draft.links, draft.routine)

    fun applyRemoval(removal: WeekEdit.Removal, draft: RoutineDraft, removeBlocks: Boolean, neutralLabel: String = "Busy"): Pair<WeekPlan, RoutineDraft> {
        val applied = WeekEdit.applyRemoval(removal, draft.links, draft.routine, removeBlocks, neutralLabel)
        return applied.week to RoutineDraft(applied.routine ?: draft.routine, applied.links)
    }

    /** One line per group for the top summary (Sleep followed by each activity). */
    fun summaryLines(plan: WeekPlan, draft: RoutineDraft): List<String> = groups(plan, draft)
        .filter { it.blocks.isNotEmpty() || it.mode.isNotBlank() }
        .map { g ->
            val head = when {
                g.isSleep -> "Sleep"
                g.mode == WeekKindsHours.VARIES -> "${g.title} · Varies"
                g.mode == WeekKindsHours.NO_FIXED -> "${g.title} · No fixed hours"
                g.mode == WeekKindsHours.CHECK -> "${g.title} · Hours to check"
                else -> g.title
            }
            if (g.blocks.isEmpty()) head else head + ": " + g.blocks.joinToString(", ") { it.label }
        }

    fun changed(a: RoutineDraft, b: RoutineDraft): Boolean = a.routine != b.routine || a.links != b.links
}