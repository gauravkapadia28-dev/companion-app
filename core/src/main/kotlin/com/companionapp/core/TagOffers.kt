package com.companionapp.core

/** A setting change a picked tag suggests: the tag stays either way, the change waits to be accepted. */
data class TagOffer(val tag: String, val lines: List<String>)

object TagOffers {
    /** The accepted tags still picked, which is all that may be passed to [planTagPick] as added. */
    fun accepted(card: CharacterCard, accepted: Set<String>, vocab: TagVocab): List<String> =
        vocab.parse(card.tags).filter { t -> accepted.any { it.equals(t, true) } }
}

/** One offer for each picked tag that would change something and hasn't been accepted yet. */
fun CompanionEngine.tagOffers(card: CharacterCard, accepted: Set<String>, ledger: TagLedger = TagLedger()): List<TagOffer> {
    val applied = ledger.keys.values.flatMap { s -> s.applied.map { it.tag } } + ledger.routine.map { it.tag }
    val done = (accepted + applied).map { it.lowercase() }.toSet()
    return tagVocab.parse(card.tags).filter { it.lowercase() !in done }.mapNotNull { label ->
        val plan = planTagPick(card, card, listOf(label), emptyList(), ledger)
        val lines = (plan.effectLines + plan.lines + listOfNotNull(plan.clash)).distinct()
        if (lines.isEmpty()) null else TagOffer(label, lines)
    }
}
