package com.companion2.module

/**
 * The session's prompt text, supplied as files the module only loads. The module ships no prompt
 * text of its own: the character's private voice in this mode belongs to whoever configures it,
 * and nothing written here can leak into the companion app's behaviour releases. Every template
 * may use {{persona}}, {{relationship}}, {{memories}}, {{transcript}}, {{history}} and {{input}}.
 */
class PromptPack(private val read: (String) -> String?) {

    val sessionSystem: String by lazy {
        read("session_system.txt")
            ?: error("the prompt pack is missing session_system.txt; the module carries no prompt text of its own")
    }

    companion object {
        fun fill(template: String, values: Map<String, String>): String {
            var out = template
            for ((k, v) in values) out = out.replace("{{$k}}", v)
            return out
        }
    }
}
