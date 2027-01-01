package com.companionapp.core

import kotlinx.serialization.Serializable

@Serializable
data class ExchangeDecision(
    val exchangeId: Long,
    val at: Long,
    val availability: String,
    val forced: Boolean = false,
    val busy: Boolean = false,
    val held: Boolean = false,
    val crisis: Boolean = false,
    val aiQuestion: Boolean = false,
    val needsReply: Boolean = true,
    val quietAck: Boolean = false,
    val canReact: Boolean = false,
    val followUpLoopId: String? = null,
    val followUpIndex: Int? = null,
    val followUpLine: String = "",
    val frictionCause: String = "",
    val shapingIds: List<String> = emptyList(),
    val topics: List<String> = emptyList(),
    val move: String = "",
    val holding: Boolean = false,
    val replyTo: Int? = null,
    val reacted: Boolean = false,
    val stance: String = "",
    val feelings: FeelingWords = FeelingWords(),
    /** The last message already answered before this exchange ran, so retry can rewind exactly here. */
    val answeredAfter: Long? = null,
    /** This exchange re-answered messages after a retry; their side effects were already applied once. */
    val replay: Boolean = false,
    /** Selective context (round 3, Phase C): mode, plain reasons and ids kept/left out. Never raw prompts. */
    val contextMode: String = "",
    val contextReasons: List<String> = emptyList(),
    val contextIncluded: List<String> = emptyList(),
    val contextExcluded: List<String> = emptyList(),
    val provenanceExchangeId: Long? = null,
    val interactionPrefUsed: String = "",
    val feelingCause: String = "",
)

object DecisionText {
    private val approaches = mapOf(
        "comfort" to "being there",
        "celebrate" to "celebrating with you",
        "curious" to "asking about what you said",
        "banter" to "teasing back",
        "share_own" to "sharing something from its day",
        "plain_answer" to "answering directly",
        "warm_short" to "keeping it short and warm",
        "plan_together" to "getting concrete about the plan",
        "wind_down" to "winding down",
        "reassure" to "offering reassurance",
    )

    fun lines(d: ExchangeDecision): List<String> = buildList {
        if (d.forced && !d.quietAck) {
            add("You tapped Get Reply, so it answered at once.")
            if (d.availability == Availability.ASLEEP.name) add("It was asleep and woke up to answer.")
        }
        if (d.busy) add("It was busy.")
        if (d.holding) add("It sent a holding line first.")
        else if (d.held) add("It had sent a holding line earlier.")
        if (d.crisis) add("Safety mode: it answered with care and support resources.")
        if (d.aiQuestion) add("You asked if it's an AI, so it answered honestly.")
        if (d.stance.isNotBlank()) add("Its approach: ${approaches[d.stance] ?: d.stance.replace('_', ' ')}")
        if (d.feelings.emotions.isNotEmpty()) add("It felt ${d.feelings.emotions.joinToString(", ")}.")
        if (d.feelings.mood.isNotBlank()) add("Its underlying mood was ${d.feelings.mood}.")
        if (CompanionNeed.CONNECTION in d.feelings.needs) add("It was feeling sociable.")
        if (CompanionNeed.REST in d.feelings.needs) add("It was low on rest.")
        if (CompanionNeed.NOVELTY in d.feelings.needs) add("It felt ready for a change of pace.")
        if (CompanionNeed.AUTONOMY in d.feelings.needs) add("It wanted some quiet space.")
        if (d.feelings.energy < 0.30) add("It was low on energy.")
        if (d.feelings.stress > 0.65) add("It was feeling stretched.")
        d.feelings.triggeredLabels.forEach { add("Triggered: $it") }
        if (d.followUpLine.isNotBlank()) add("It followed up on an open loop: ${d.followUpLine}")
        if (d.frictionCause.isNotBlank()) add("Something still bothered it: ${d.frictionCause}")
        if (d.reacted) add("It reacted with an emoji.")
        else if (d.canReact) add("A reaction was allowed this time.")
        when (d.shapingIds.size) {
            0 -> Unit
            1 -> add("Its past came into it: one shaped event.")
            2 -> add("Its past came into it: two shaped events.")
            else -> add("Its past came into it: a few shaped events.")
        }
        if (d.quietAck) add("It didn't need to reply; seeing it was enough.")
        if (d.replyTo != null) add("It replied to a specific message.")
        for (r in d.contextReasons) if (r.isNotBlank()) add(r)
    }

    fun provenanceLines(p: ExchangeProvenance?, store: Store, guard: ExclusionGuard): List<String> {
        if (p == null) return emptyList()
        return buildList {
            for (ref in p.memoryRefs) {
                val m = store.memory(ref.id)
                val usable = if (ref.id < 0L || ref.recollection == "REDACTED" || m == null) null else guard.usable(m.text)
                if (ref.id < 0L || ref.recollection == "REDACTED" || m == null || usable == null) {
                    add("A remembered detail was hidden (forgotten on purpose).")
                } else if (m.version > ref.version) {
                    add("Remembered (updated since this reply): $usable")
                } else {
                    add("Remembered: $usable")
                }
            }
            for (qid in p.quotedMsgIds) add("Referenced quoted message #$qid and its follow-ups.")
        }
    }
}
