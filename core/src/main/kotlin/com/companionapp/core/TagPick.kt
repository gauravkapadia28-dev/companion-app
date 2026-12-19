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
    val hours = life.tagRoutinePlan(changes)
    val after = hours?.let { changes.card.copy(schedule = it.seed) } ?: changes.card
    return TagPickPlan(
        card = after,
        setBy = changes.setBy,
        routine = hours?.routine,
        lines = TagText.valueLines(before, changes.card, changes.setBy) + hours?.lines.orEmpty(),
        clash = hours?.clash,
        ledger = changes.ledger,
        effectLines = changes.effectLines,
        note = changes.note,
    )
}