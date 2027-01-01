package com.companionapp.core

import kotlinx.serialization.Serializable

@Serializable
data class ContextSlotBudgets(
    val totalBudget: Int = 5000,
    val quoteBudget: Int = 600,
    val loopBudget: Int = 350,
    val recentBudget: Int = 1100,
    val recentMinTurns: Int = 4,
    val recentMaxTurns: Int = 30,
    val retrievedBudget: Int = 900,
    val memoryBudget: Int = 650,
    val profileBudget: Int = 450,
    val lifeBudget: Int = 450,
    val fillBudget: Int = 350,
    val readBudget: Int = 1800,
)

@Serializable
data class ContextConfig(
    val presets: Map<String, ContextSlotBudgets> = emptyMap(),
    val episodeGapMinutes: Int = 90,
    val topicShiftThreshold: Double = 0.12,
    val quoteSurroundTurns: Int = 2,
    val decisionTriggerRatio: Double = 1.6,
    val decisionMaxCandidates: Int = 8,
    val maxFeelingPulsesInPrompt: Int = 3,
) {
    fun forPreset(name: String): ContextSlotBudgets =
        presets[name.lowercase()] ?: presets["balanced"] ?: ContextSlotBudgets()
}

object TokenEstimator {
    fun estimate(text: String): Int = if (text.isEmpty()) 0 else ((text.length / 3.6) + 4).toInt()
}

data class BudgetBlock(
    val id: String,
    val slot: String,
    val priority: Int, // 0=hard, 1=high, 2=medium, 3=soft, 4=fill
    val text: String,
    val atomic: Boolean = false,
    val tokens: Int = TokenEstimator.estimate(text),
)

data class PackedBudget(
    val blocks: List<BudgetBlock>,
    val tokensUsed: Int,
    val budget: Int,
    val droppedIds: List<String>,
    val overflowHard: Boolean,
)

object BudgetPacker {
    private const val MIN_CLIP_TOKENS = 24
    private val whitespace = Regex("\\s+")

    fun pack(candidates: List<BudgetBlock>, hardUsedTokens: Int, budgets: ContextSlotBudgets): PackedBudget {
        var used = hardUsedTokens
        val slotUsed = mutableMapOf<String, Int>()
        val packed = mutableListOf<BudgetBlock>()
        val droppedIds = mutableListOf<String>()
        var overflowHard = false

        val protectedRecent = candidates.indices
            .filter { index ->
                val block = candidates[index]
                block.priority <= 1 && block.slot == "recent"
            }
            .take(budgets.recentMinTurns.coerceAtLeast(0))
            .toMutableSet()
        var reservedRecent = protectedRecent.sumOf { candidates[it].tokens.toLong() }

        for (priority in 0..4) {
            for ((index, block) in candidates.withIndex()) {
                if (block.priority != priority) continue

                if (index in protectedRecent) {
                    protectedRecent.remove(index)
                    reservedRecent -= block.tokens.toLong()
                }

                val cap = slotCap(block.slot, budgets).toLong()
                val slotCurrent = (slotUsed[block.slot] ?: 0).toLong()
                val slotRemaining = (cap - slotCurrent).coerceAtLeast(0L)

                if (block.priority == 0 && block.atomic) {
                    used += block.tokens
                    slotUsed[block.slot] = ((slotUsed[block.slot] ?: 0) + block.tokens)
                    packed.add(block)
                    if (used.toLong() > budgets.totalBudget.toLong()) overflowHard = true
                    continue
                }

                val reserved = if (block.priority == 0) 0L else reservedRecent.coerceAtLeast(0L)
                val totalRemaining = (budgets.totalBudget.toLong() - used.toLong() - reserved).coerceAtLeast(0L)
                val available = minOf(totalRemaining, slotRemaining)

                if (block.tokens.toLong() <= available) {
                    used += block.tokens
                    slotUsed[block.slot] = ((slotUsed[block.slot] ?: 0) + block.tokens)
                    packed.add(block)
                    continue
                }

                if (block.atomic) {
                    droppedIds.add(block.id)
                    continue
                }

                if (available < MIN_CLIP_TOKENS) {
                    droppedIds.add(block.id)
                    continue
                }

                val clipped = clipToFit(block.text, available.toInt())
                if (clipped.isNullOrEmpty()) {
                    droppedIds.add(block.id)
                    continue
                }

                val clippedTokens = TokenEstimator.estimate(clipped)
                val clippedBlock = block.copy(text = clipped, tokens = clippedTokens)
                used += clippedTokens
                slotUsed[block.slot] = ((slotUsed[block.slot] ?: 0) + clippedTokens)
                packed.add(clippedBlock)
            }
        }

        if (used.toLong() > budgets.totalBudget.toLong()) overflowHard = true

        return PackedBudget(
            blocks = packed,
            tokensUsed = used,
            budget = budgets.totalBudget,
            droppedIds = droppedIds,
            overflowHard = overflowHard,
        )
    }

    private fun slotCap(slot: String, budgets: ContextSlotBudgets): Int = when (slot) {
        "quote" -> budgets.quoteBudget
        "loop" -> budgets.loopBudget
        "recent" -> budgets.recentBudget
        "retrieved" -> budgets.retrievedBudget
        "memory" -> budgets.memoryBudget
        "profile" -> budgets.profileBudget
        "life" -> budgets.lifeBudget
        "fill" -> budgets.fillBudget
        else -> Int.MAX_VALUE
    }

    private fun clipToFit(text: String, maxTokens: Int): String? {
        if (TokenEstimator.estimate(text) <= maxTokens) return text
        val words = text.trim().split(whitespace).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null

        var best: String? = null
        var current = ""
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (TokenEstimator.estimate(candidate) <= maxTokens) {
                current = candidate
                best = candidate
            } else {
                break
            }
        }
        return best
    }
}
