package com.companionapp.core

import kotlinx.serialization.Serializable
import kotlin.random.Random

@Serializable
data class StanceRule(
    val id: String,
    val stance: String,
    val weight: Double = 1.0,
    val situation: List<String> = emptyList(),
    val tone: List<String> = emptyList(),
    val mattersMin: Int = 0,
    val mattersMax: Int = 5,
    val stage: List<String> = emptyList(),
    /** Relationship kind filter (friend, close friend, partner); empty means any. */
    val relationshipKinds: List<String> = emptyList(),
    val availability: List<String> = emptyList(),
    /** Inclusive local hour bounds. A descending window crosses midnight. */
    val hourFrom: Int? = null,
    val hourTo: Int? = null,
    val needsFollowUp: Boolean? = null,
    val friction: Boolean? = null,
    val mood: List<String> = emptyList(),
    val needs: Set<CompanionNeed> = emptySet(),
    val enabled: Boolean = true,
    val energyBand: List<String> = emptyList(),
    val stressHigh: Boolean? = null,
)

@Serializable
data class StanceDef(val id: String, val card: String)

@Serializable
data class StanceConfig(
    val enabled: Boolean = true,
    val stances: List<StanceDef> = emptyList(),
    val rules: List<StanceRule> = emptyList(),
    val topN: Int = 2,
    val repeatPenalty: Double = 0.5,
    /** How it talks to them, by relationship kind (friend, close friend, partner) and stage (early, middle, close). */
    val registers: Map<String, Map<String, String>> = emptyMap(),
)

data class StanceFacts(
    val situation: String,
    val tone: String,
    val matters: Int,
    val stage: String,
    val availability: String,
    val hour: Int,
    val followUp: Boolean,
    val friction: Boolean,
    val mood: String = "",
    val needs: Set<CompanionNeed> = emptySet(),
    /** friend, close friend or partner (blank reads as close friend). */
    val relationshipKind: String = "",
    val energyBand: String = "mid",
    val stressHigh: Boolean = false,
    val familiarity: Double = 0.5,
    val trust: Double = 0.5,
    val warmth: Double = 0.5,
    val playfulness: Double = 0.5,
)

object StancePicker {
    fun pick(
        cfg: StanceConfig,
        facts: StanceFacts,
        recent: List<String>,
        seed: Long,
        stanceWeights: Map<String, Double> = emptyMap(),
        repeatPenaltyOverride: Double? = null,
    ): String? {
        if (!cfg.enabled || cfg.topN <= 0) return null
        val repeated = recent.takeLast(2)
        val repeatPenalty = (repeatPenaltyOverride ?: cfg.repeatPenalty).coerceIn(0.0, 1.0)
        val scores = linkedMapOf<String, Double>()
        for (rule in cfg.rules) {
            if (!rule.enabled || !rule.matches(facts)) continue
            val cardWeight = (stanceWeights[rule.stance] ?: 1.0).coerceIn(0.1, 3.0)
            val bondBoost = bondBoost(rule.stance, facts)
            val score = rule.weight * cardWeight * bondBoost * (if (rule.stance in repeated) repeatPenalty else 1.0)
            if (score.isFinite() && score > 0.0) {
                scores[rule.stance] = maxOf(scores[rule.stance] ?: 0.0, score)
            }
        }
        // The stable sort preserves the first matching rule's order on ties.
        val top = scores.entries.sortedByDescending { it.value }.take(cfg.topN)
        val maxScore = top.firstOrNull()?.value ?: return null
        var draw = Random(seed).nextDouble(top.sumOf { it.value / maxScore })
        for ((stance, score) in top) {
            draw -= score / maxScore
            if (draw < 0.0) return stance
        }
        return top.last().key
    }

    private fun bondBoost(stance: String, facts: StanceFacts): Double {
        val s = stance.lowercase()
        return when {
            "playful" in s || "tease" in s -> 0.85 + 0.3 * facts.playfulness.coerceIn(0.0, 1.0)
            "warm" in s || "comfort" in s -> 0.85 + 0.3 * facts.warmth.coerceIn(0.0, 1.0)
            else -> 1.0
        }
    }

    private fun StanceRule.matches(f: StanceFacts): Boolean {
        val from = hourFrom ?: 0
        val to = hourTo ?: 23
        val inWindow = if (from <= to) f.hour in from..to else f.hour >= from || f.hour <= to
        val kind = f.relationshipKind.trim().lowercase().ifBlank { "close friend" }
        return enabled &&
            (energyBand.isEmpty() || f.energyBand in energyBand) &&
            (stressHigh == null || stressHigh == f.stressHigh) &&
            (relationshipKinds.isEmpty() || relationshipKinds.any { it.trim().lowercase() == kind }) &&
            (situation.isEmpty() || f.situation in situation) &&
            (tone.isEmpty() || f.tone in tone) &&
            f.matters in mattersMin..mattersMax &&
            (stage.isEmpty() || f.stage in stage) &&
            (availability.isEmpty() || f.availability in availability) &&
            inWindow &&
            (needsFollowUp == null || needsFollowUp == f.followUp) &&
            (friction == null || friction == f.friction) &&
            (mood.isEmpty() || f.mood in mood) &&
            f.needs.containsAll(needs)
    }
}
