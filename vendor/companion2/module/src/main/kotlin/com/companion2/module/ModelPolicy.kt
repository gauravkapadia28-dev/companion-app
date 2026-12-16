package com.companion2.module

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class ModelPolicy(
    val pinnedModel: String,
    val openRouterBaseUrl: String = "https://openrouter.ai/api/v1",
    val allowlist: Set<String>,
    val perSessionCostCapUsd: Double,
    val monthlyBudgetCapUsd: Double,
    /** Soft per-session limit: [SessionManager.spendStatus] reports SOFT_EXCEEDED past it; nothing is blocked. */
    val perSessionSoftLimitUsd: Double = perSessionCostCapUsd / 2,
    /** Soft monthly limit: reported past it; nothing is blocked. */
    val monthlySoftLimitUsd: Double = monthlyBudgetCapUsd / 2,
) {
    init {
        require(pinnedModel in allowlist) { "the pinned model must be on the allowlist" }
        require(perSessionSoftLimitUsd <= perSessionCostCapUsd) { "the per-session soft limit must not exceed the hard cap" }
        require(monthlySoftLimitUsd <= monthlyBudgetCapUsd) { "the monthly soft limit must not exceed the hard cap" }
    }

    companion object {
        val DEFAULT = ModelPolicy(
            pinnedModel = "deepseek-flash",
            allowlist = setOf("deepseek-flash"),
            perSessionCostCapUsd = 0.10,
            monthlyBudgetCapUsd = 5.00,
        )
    }
}

data class ModelPricing(val id: String, val usdPerMillionPrompt: Double, val usdPerMillionCompletion: Double)

/**
 * Result of parsing an OpenRouter /models listing. A structurally broken or
 * unparseable response is [ParseResult.Malformed] (with a short, body-free
 * reason); anything that parses — including an empty or all-junk listing —
 * is [ParseResult.Parsed], possibly with zero models.
 */
sealed class ParseResult {
    data class Parsed(val models: List<ModelPricing>) : ParseResult()
    data class Malformed(val reason: String) : ParseResult()
}

fun parseOpenRouterModels(json: String): ParseResult {
    return try {
        val data = Json.parseToJsonElement(json).jsonObject["data"]?.jsonArray
            ?: return ParseResult.Malformed("no \"data\" array in the model listing")
        val models = data.mapNotNull { entry ->
            // Junk entries are skipped; only structural failure of the whole
            // response is Malformed (per-entry errors are caught here).
            runCatching {
                val obj = entry.jsonObject
                val id = obj["id"]?.jsonPrimitive?.contentOrNull
                val pricing = obj["pricing"]?.jsonObject
                // OpenRouter prices are USD PER TOKEN; x1e6 -> USD per million
                // so the ModelPricing fields mean what they say.
                val prompt = pricing?.get("prompt")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.times(1e6)
                val completion = pricing?.get("completion")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.times(1e6)
                if (id != null && prompt != null && completion != null) {
                    ModelPricing(id, prompt, completion)
                } else {
                    null
                }
            }.getOrNull()
        }
        ParseResult.Parsed(models)
    } catch (e: Exception) {
        val detail = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
        ParseResult.Malformed("unparseable model listing: $detail".take(140))
    }
}

class ModelPolicyRefresher(private val fetchJson: suspend (String) -> String) {
    suspend fun weeklyRefreshReport(policy: ModelPolicy): String {
        val json = fetchJson("${policy.openRouterBaseUrl}/models")
        val result = parseOpenRouterModels(json)

        return buildString {
            appendLine("Pinned model: ${policy.pinnedModel}")
            when (result) {
                is ParseResult.Malformed -> {
                    // A failed refresh must say so, not quietly omit pricing.
                    appendLine("REFRESH FAILED: could not read the OpenRouter model list (${result.reason})")
                }
                is ParseResult.Parsed -> {
                    val models = result.models
                    val pinned = models.find { it.id == policy.pinnedModel }
                    val cheapest = models.minByOrNull { it.usdPerMillionPrompt }

                    if (pinned != null) {
                        appendLine("Current pricing: $${pinned.usdPerMillionPrompt}/M prompt, $${pinned.usdPerMillionCompletion}/M completion")
                    } else {
                        appendLine("WARNING: pinned model not found in OpenRouter listing")
                    }
                    if (cheapest != null) {
                        appendLine("Cheapest listed model: ${cheapest.id} at $${cheapest.usdPerMillionPrompt}/M prompt")
                    }
                }
            }
            appendLine("Auto-rotation is OFF; this report is manual review only")
            appendLine("TODO: quality threshold, ZDR verification, ToS-reviewed allowlist growth, fallback chain")
        }
    }
}