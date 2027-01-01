package com.companionapp.core

sealed interface SuggestResult<out T> {
    data class Ok<T>(val value: T) : SuggestResult<T>
    data class Empty(val reason: String) : SuggestResult<Nothing>
    data class Failed(val message: String, val code: String = "error") : SuggestResult<Nothing>
    data class CapReached(val capUsd: Double) : SuggestResult<Nothing>
    data class NoProvider(val message: String) : SuggestResult<Nothing>
}

object SuggestErrors {
    const val PARSE_MESSAGE = "Couldn't read those suggestions this time. Tap to try again."
    const val NETWORK_MESSAGE = "Couldn't reach the help service. Check your connection and try again."

    fun capMessage(capUsd: Double): String =
        "Today's cap of $" + String.format(java.util.Locale.US, "%.2f", capUsd) + " is reached. It resets at midnight."

    fun fromException(e: Exception): SuggestResult<Nothing> = when (e) {
        is CapReachedException -> SuggestResult.CapReached(e.cap)
        is NoProviderException -> SuggestResult.NoProvider(
            e.message?.trimEnd('.').orEmpty().ifBlank { "No help service is set up." } + "."
        )
        else -> SuggestResult.Failed(NETWORK_MESSAGE, e::class.simpleName ?: "error")
    }

    fun userMessage(result: SuggestResult<*>): String? = when (result) {
        is SuggestResult.Ok -> null
        is SuggestResult.Empty -> result.reason
        is SuggestResult.Failed -> result.message
        is SuggestResult.CapReached -> capMessage(result.capUsd)
        is SuggestResult.NoProvider -> result.message
    }
}
