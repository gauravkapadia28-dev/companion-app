package com.companionapp.core

/** One consequence line in Check what this changes, keyed so duplicate affected facts collapse into one. */
data class StudioConsequence(val key: String, val text: String)

/**
 * Round 4, A-D1 (D3): the combined review decision for a Who they are save. [textEdits] is the configured
 * text-field diff (`bibleEdits`), [structural] names the non-text changes (picks, week, appearance, schedule,
 * provenance, profile), and [consequences] is the one deduplicated list shown in the review. A no-op save
 * skips review; a mechanical change (tags, samples, never-lists, structural picks/week only) requires no
 * model call.
 */
data class StudioSavePlan(
    val noOp: Boolean,
    val textEdits: Map<String, String>,
    val structural: List<String>,
    val consequences: List<StudioConsequence>,
    val requiresReview: Boolean,
    val requiresModel: Boolean,
) {
    val lines: List<String> get() = consequences.map { it.text }
}

object StudioSave {
    /** Fields whose edit may affect stored records, so the model's impact pass is consulted. */
    val MODEL_FIELDS: Set<String> = (Facts.ALL_FIELDS + listOf(
        "name", "age", "gender", "pronouns", "relationship", "userName", "city",
    )).toSet()

    fun isMechanical(editFields: Collection<String>): Boolean = editFields.none { it in MODEL_FIELDS }

    private fun fieldOf(c: CharacterCard, k: String): String = when (k) {
        "name" -> c.name; "age" -> c.age; "gender" -> c.gender; "pronouns" -> c.pronouns; "relationship" -> c.relationship
        "stage" -> c.stage; "userName" -> c.userName; "city" -> c.city; "work" -> c.work
        "home" -> c.home; "family" -> c.family; "friends" -> c.friends; "personality" -> c.personality
        "tags" -> c.tags; "values" -> c.values; "interests" -> c.interests; "biography" -> c.biography
        "samples" -> c.samples; "neverWords" -> c.neverWords; "neverCallMe" -> c.neverCallMe; "neverDo" -> c.neverDo
        "relationshipKind" -> c.relationshipKind; "appearance" -> c.appearance
        else -> ""
    }

    fun plan(
        before: CharacterCard, after: CharacterCard, editableFields: List<String>,
        structuralChanges: List<String>, options: Map<String, OptionFile> = emptyMap(),
        weekContent: WeekContent = WeekContent.EMPTY, routineChanged: Boolean = false,
        provenanceChanged: Boolean = false, tagLines: List<String> = emptyList(),
    ): StudioSavePlan {
        val textEdits = editableFields.filter { it != "stage" && fieldOf(before, it) != fieldOf(after, it) }
            .associateWith { fieldOf(after, it) }
        val out = LinkedHashMap<String, String>()
        fun add(key: String, text: String) {
            val t = text.trim()
            if (t.isNotEmpty()) out.putIfAbsent(key, t)
        }
        // 1. Text-field edits and the structural summary lines, in one ordered review.
        for (field in editableFields) if (field in textEdits) {
            add("edit:$field", "${HistoryText.fieldLabel(field)} changes")
        }
        for (line in structuralChanges) add("structural:$line", line)
        if (routineChanged) add("structural:routine", "Their routine changed")
        if (before.profileFields != after.profileFields || before.profileEntries != after.profileEntries) {
            add("structural:details", "Saved details changed")
        }
        if (before.homes != after.homes) add("structural:homes", "Their homes changed")
        if (provenanceChanged) add("structural:provenance", "Tag provenance changed")
        for (line in tagLines) add("tag:${Facts.normalize(line)}", line)

        // 2. Changed commitments: the concrete difference for picks, week, appearance and schedule.
        if (before.schedule != after.schedule) {
            val parts = buildList {
                val b = before.schedule; val a = after.schedule
                if (b.wake != a.wake) add("wake ${b.wake} → ${a.wake}")
                if (b.sleep != a.sleep) add("sleep ${b.sleep} → ${a.sleep}")
                if (b.workDays != a.workDays) add("work days ${b.workDays} → ${a.workDays}")
                if (b.workStart != a.workStart) add("work starts ${b.workStart} → ${a.workStart}")
                if (b.workEnd != a.workEnd) add("work ends ${b.workEnd} → ${a.workEnd}")
                if (b.workPhone != a.workPhone) add("phone at work ${b.workPhone} → ${a.workPhone}")
            }
            if (parts.isNotEmpty()) add("commitment:schedule", "Usual hours: " + parts.joinToString("; "))
        }
        if (before.appearance != after.appearance || before.picks["appearance"] != after.picks["appearance"]) {
            val b = Facts.publicText(before, "appearance", options, weekContent).trim()
            val a = Facts.publicText(after, "appearance", options, weekContent).trim()
            if (b != a) add("commitment:appearance", "How they look: ${b.ifBlank { "(not set)" }} → ${a.ifBlank { "(not set)" }}")
        }
        if (before.week != after.week) {
            val b = Facts.weekFacts(before, weekContent, options).map { Facts.normalize(it.text) }.toSet()
            val a = Facts.weekFacts(after, weekContent, options).map { Facts.normalize(it.text) }.toSet()
            val added = a - b; val removed = b - a
            if (added.isNotEmpty() || removed.isNotEmpty()) {
                val parts = buildList {
                    if (removed.isNotEmpty()) add("removed " + removed.joinToString(", "))
                    if (added.isNotEmpty()) add("added " + added.joinToString(", "))
                }
                add("commitment:week", "Their week: " + parts.joinToString("; "))
            }
        }

        // 3. Affected facts, deduplicated by field + normalized assertion (never by a temporary source id).
        val beforeFacts = Facts.resolveAll(before, options, weekContent).filter { it.active }
        val afterFacts = Facts.resolveAll(after, options, weekContent).filter { it.active }
        val beforeByText = beforeFacts.associateBy { it.field + "\u0001" + Facts.normalize(it.text) }
        val afterByText = afterFacts.associateBy { it.field + "\u0001" + Facts.normalize(it.text) }
        fun labelOf(field: String) = Facts.LABELS[field] ?: HistoryText.fieldLabel(field)
        for (f in beforeFacts) {
            val key = f.field + "\u0001" + Facts.normalize(f.text)
            if (key in afterByText) continue
            add("fact:$key", "${labelOf(f.field)}: ${f.text} removed")
        }
        for (f in afterFacts) {
            val key = f.field + "\u0001" + Facts.normalize(f.text)
            if (key in beforeByText) continue
            add("fact:$key", "${labelOf(f.field)}: ${f.text} added")
        }

        val noOp = before == after && !routineChanged && !provenanceChanged && tagLines.isEmpty()
        return StudioSavePlan(
            noOp = noOp,
            textEdits = textEdits,
            structural = structuralChanges,
            consequences = out.map { (k, v) -> StudioConsequence(k, v) },
            requiresReview = !noOp,
            requiresModel = textEdits.keys.any { it in MODEL_FIELDS },
        )
    }
}
