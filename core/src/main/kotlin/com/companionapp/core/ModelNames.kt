package com.companionapp.core

/** Friendly names for the models the app shows, so an id is never shown alone. */
object ModelNames {
    private val known = listOf(
        "deepseek/deepseek-v4.1-flash" to "DeepSeek V4.1 Flash",
        "deepseek/deepseek-v4-pro" to "DeepSeek V4 Pro",
        "deepseek/deepseek-v4-flash-vision" to "DeepSeek V4 Flash Vision",
        "deepseek/deepseek-v4-flash" to "DeepSeek V4 Flash",
        "minimax/minimax-m3.1-flash" to "MiniMax M3.1 Flash",
        "thinkingmachines/inkling-2-small" to "Inkling 2 Small",
        "nvidia/nemotron-3.5-super-vl" to "Nemotron 3.5 Super VL",
        "deepseek/deepseek-v3" to "DeepSeek V3",
        "z-ai/glm-5.3-flash" to "GLM 5.3 Flash",
        "z-ai/glm-5.3" to "GLM 5.3",
        "tencent/hy4-flash" to "HY4 Flash",
        "qwen/qwen3-embedding" to "Qwen3 Embedding",
    )

    /** "DeepSeek V4.1 Flash" from "deepseek/deepseek-v4.1-flash-1214"; unknown ids get their short name. */
    fun friendly(id: String): String {
        val trimmed = id.trim()
        if (trimmed.isEmpty()) return ""
        val name = trimmed.substringAfter('/')
        val family = trimmed.substringBefore('/')
        known.firstOrNull { (prefix, _) -> trimmed.startsWith(prefix) || name.startsWith(prefix.substringAfter('/')) }
            ?.let { return it.second }
        // A trailing release date (-1214, -0813) is not part of the name.
        val bare = name.replace(Regex("-\\d{4,8}$"), "")
        val words = bare.split('-').filter { it.isNotBlank() }.joinToString(" ") { w ->
            when {
                w.equals("glm", true) -> "GLM"
                w.equals("deepseek", true) -> "DeepSeek"
                w.equals("qwen", true) || Regex("qwen\\d.*").matches(w) -> w.replaceFirstChar { it.uppercaseChar() }
                else -> w.replaceFirstChar { it.uppercaseChar() }
            }
        }
        return words.ifBlank { if (family.isNotBlank()) family.replaceFirstChar { it.uppercaseChar() } else name }
    }
}
