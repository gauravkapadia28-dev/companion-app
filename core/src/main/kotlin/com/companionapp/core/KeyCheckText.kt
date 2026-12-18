package com.companionapp.core

/** What the key check (Router.checkKey) says on screen: first run's Your key step and Settings > Keys. */
object KeyCheckText {
    /** True when the key itself works, so first run can move on. */
    fun accepted(r: KeyCheck): Boolean = r is KeyCheck.KeyOk

    fun summary(r: KeyCheck): String = when (r) {
        is KeyCheck.KeyOk -> {
            val reply = r.reply
            if (reply != null) "Key saved. ${ModelNames.friendly(reply.model)} answered via ${reply.provider ?: "a provider that keeps no copy"}."
            else "Key saved, and OpenRouter accepted it. ${(r.modelProblem ?: "the reply model didn't answer just now").replaceFirstChar { it.uppercaseChar() }}, " +
                "so chats will try the other models."
        }
        KeyCheck.NoKey -> "No key is saved yet."
        is KeyCheck.BadKey -> r.message
        is KeyCheck.NoCredit -> r.message
        is KeyCheck.Offline -> r.message
        is KeyCheck.Unsure -> r.message
    }
}
