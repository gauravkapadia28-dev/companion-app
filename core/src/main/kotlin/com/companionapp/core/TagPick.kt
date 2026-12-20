package com.companionapp.core

/**
 * The changes a tag pick implies on an existing companion, ready for Check what this changes: the card
 * with the tags' values applied and the seed their hours change, the routine record their hours move and
 * the lines the check screen shows. Built by [planTagPick]; never writes anything.
 */
data class TagPickPlan(
    /** The card after: the draft with the picked tags' values applied and the schedule seed a shift moved. */
    val card: CharacterCard,
    /** Which tag set each value, by its key in tags.json. */
    val setBy: Map<String, String>,
    /** The routine record the pick moves, or null when it leaves the routine as it is. */
    val routine: Routine?,
    /** Lines for Check what this changes: the values a tag set and the change to the usual hours. */
    val lines: List<String>,
    /** Named when a shift would run into another block; nothing about the hours changes then. */
    val clash: String? = null,
    /** Tag effect provenance after the pick (Round 4, A2.2), kept beside the card. */
    val ledger: TagLedger = TagLedger(),
    /** Concrete effect lines such as "Reply pace · steady → quick", shared by both editors. */
    val effectLines: List<String> = emptyList(),
    /** Why a removal restored or kept a value. */
    val note: String = "",
) {
    /** True when the pick sets values or moves the hours, so Check what this changes has something to show. */
    val hasImplied: Boolean get() = setBy.isNotEmpty() || routine != null || clash != null || effectLines.isNotEmpty()
}

/**
 * What adding and removing [added] and [removed] tags on [draftWithTags] implies for a companion whose saved
 * card is [before]: the tags' values (the last picked tag wins) and the usual-hours change they ask for,
 * with plain lines for Check what this changes. Nothing is written: the screen applies the plan through a
 * draft or saveCardAndRoutine.
 */
fun CompanionEngine.planTagPick(before: CharacterCard, draftWithTags: CharacterCard, added: List<String>,
                                removed: List<String>, ledger: TagLedger = TagLedger()): TagPickPlan {
    val tags = behaviour().tags.tags
    val changes = applyTagSets(draftWithTags, added, removed, tags, ledger)
    val routineBefore = life.records.routine()
    val seedBefore = character().schedule
    val hours = life.tagRoutinePlan(changes)
    var routineOut = hours?.routine
    var seedOut = hours?.seed ?: changes.card.schedule
    val lines = mutableListOf<String>()
    lines += TagText.valueLines(before, changes.card, changes.setBy)
    lines += hours?.lines.orEmpty()
    val notes = mutableListOf<String>()
    if (changes.note.isNotBlank()) notes += changes.note
    var nextLedger = changes.ledger.copy(routine = ledger.routine)

    if (hours != null && hours.clash == null && (hours.routine != null || hours.seed != seedBefore)) {
        // Record the before and after usual hours so removing the tag can restore them.
        val afterRoutine = hours.routine
        val effect = TagRoutineEffect(
            tag = changes.setBy["sleepShift"] ?: changes.setBy["phoneAway"] ?: "",
            beforeRoutine = encodeRoutine(routineBefore),
            beforeSeed = lenientJson.encodeToString(SimpleSchedule.serializer(), seedBefore),
            afterRoutine = encodeRoutine(afterRoutine),
            afterSeed = lenientJson.encodeToString(SimpleSchedule.serializer(), hours.seed),
        )
        if (effect.tag.isNotBlank()) nextLedger = nextLedger.copy(routine = nextLedger.routine + effect)
    }

    // Removing a tag that moved the usual hours restores the previous routine/seed unless a manual edit intervened.
    if (changes.sleepShift == null && changes.phoneAway == null && removed.isNotEmpty() && ledger.routine.isNotEmpty()) {
        var currentRoutine = routineBefore
        var currentSeed = seedBefore
        val remaining = ledger.routine.toMutableList()
        var restored = false
        for (label in removed) {
            val index = remaining.indexOfLast { it.tag.equals(label.trim(), ignoreCase = true) }
            if (index < 0) continue
            val effect = remaining.removeAt(index)
            val currentRoutineEnc = encodeRoutine(currentRoutine)
            if (currentRoutineEnc == effect.afterRoutine &&
                lenientJson.encodeToString(SimpleSchedule.serializer(), currentSeed) == effect.afterSeed) {
                currentRoutine = decodeRoutine(effect.beforeRoutine)
                currentSeed = decodeSeed(effect.beforeSeed, currentSeed)
                seedOut = currentSeed
                routineOut = currentRoutine ?: Routine(emptyList())
                lines += "Usual hours: back to how they were before ${effect.tag}."
                restored = true
            } else {
                notes += "Usual hours stay as they are: they were edited after ${effect.tag}."
            }
        }
        if (restored || notes.isNotEmpty()) nextLedger = nextLedger.copy(routine = remaining)
    }

    val after = changes.card.copy(schedule = seedOut)
    return TagPickPlan(
        card = after,
        setBy = changes.setBy,
        routine = routineOut,
        lines = lines,
        clash = hours?.clash,
        ledger = nextLedger,
        effectLines = changes.effectLines,
        note = notes.joinToString(" "),
    )
}

private fun encodeRoutine(r: Routine?): String? =
    r?.let { lenientJson.encodeToString(Routine.serializer(), it) }

private fun decodeRoutine(raw: String?): Routine? =
    raw?.let { runCatching { lenientJson.decodeFromString(Routine.serializer(), it) }.getOrNull() }

private fun decodeSeed(raw: String, fallback: SimpleSchedule): SimpleSchedule =
    runCatching { lenientJson.decodeFromString(SimpleSchedule.serializer(), raw) }.getOrDefault(fallback)