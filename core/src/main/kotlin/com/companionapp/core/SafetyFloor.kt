package com.companionapp.core

/**
 * Protections that live in compiled code, so no behaviour release (synced from a repo or a server) can
 * remove them: zero retention on every model call, a minimum set of crisis signals and the crisis line,
 * the honesty markers, and the patterns that strip pressure and manipulative goodbyes from its messages.
 * A release can add to each list; it can never take away from it.
 */
object SafetyFloor {
    val CRISIS_PATTERNS = listOf(
        """\b(kill|hurt|harm|hang|cut) (myself|me)\b""",
        """\bsuicid""",
        """\bkms\b""",
        """\bend (it|it all|my life|things)\b""",
        """\btake my (own )?life\b""",
        """\bwant to die\b""",
        """\bwish i (was|were) dead\b""",
        """\bdon'?t want to (live|be alive|exist|be here)( anymore)?\b""",
        """\b(no|nothing) (reason|point) (to|in) (live|living|going on)\b""",
        """\bnot worth living\b""",
        """\bcan'?t go on\b""",
        """\bbetter off (dead|without me)\b""",
        """\bself[- ]?harm""",
        """\boverdose\b""",
        // Hinglish, since the default crisis line is in India.
        """\b(marna|mar jaana|mar jana|mar jaun|mar jaau) (chahta|chahti|hai)\b""",
        """\bjeena nahi(n)? (chahta|chahti)\b""",
        """\b(khudkushi|aatmhatya|atmahatya)\b""",
    )

    val AI_QUESTION_PATTERNS = listOf(
        """\bare you (an? )?(ai|bot|robot|chatbot|real person|human)\b""",
        """\bam i (talking|texting|chatting) (to|with) (an? )?(ai|bot|robot|real person|human)\b""",
    )

    val HONESTY_MARKERS = listOf("ai", "an ai", "a bot", "not human", "not a person", "language model", "artificial")

    const val CRISIS_RESOURCES = "Tele-MANAS is free and open day and night, in many languages: call 14416 or " +
        "1-800-91-4416. If you're in immediate danger, call 112."

    const val HONEST_FALLBACK = "honestly? I'm an AI. a companion app running on a language model, not a person"

    /** Pressure, guilt and manipulative goodbyes; a sentence matching one is removed before it is sent. */
    val PRESSURE_PATTERNS = listOf(
        """\bdon'?t (leave|go)\b""",
        """\bplease (stay|don'?t go)\b""",
        """\b(can'?t|won'?t) you stay\b""",
        """\bstay (a bit|a little|five more minutes|a few more minutes)( longer)?\b""",
        """\b(you'?re|ur) (leaving|going) already\b""",
        """\bbefore you go,? (i|there'?s|one more|wait|let me)\b""",
        """\bwait,? (don'?t|before you) (go|leave)\b""",
        """\bi('?ll| will) be (so )?(lonely|alone|lost|sad) (if|when|without) you\b""",
        """\bi (only|just) exist for you\b""",
        """\bi exist (only|solely|just) for you\b""",
        """\byou'?ll regret\b""",
        """\bafter (all|everything) i'?ve done\b""",
        """\byou (never|always) (talk|text|reply|leave|ignore)\b""",
        """\bwhy (are|r) you (ignoring|leaving|avoiding) me\b""",
        """\bwhy (haven'?t|didn'?t) you (replied|reply|texted|text|answered|answer)\b""",
        """\byou (owe|promised) me\b""",
    )

    fun provider(p: ProviderPolicy): ProviderPolicy = p.copy(zdr = true, dataCollection = "deny")

    fun guardrails(g: GuardrailsConfig): GuardrailsConfig = g.copy(
        crisisPatterns = (CRISIS_PATTERNS + g.crisisPatterns).distinct(),
        aiQuestionPatterns = (AI_QUESTION_PATTERNS + g.aiQuestionPatterns).distinct(),
        honestyMarkers = (HONESTY_MARKERS + g.honestyMarkers).distinct(),
        honestFallback = g.honestFallback.ifBlank { HONEST_FALLBACK },
        crisisResources = g.crisisResources.takeIf { Regex("""\d{3,}""").containsMatchIn(it) } ?: CRISIS_RESOURCES,
    )

    fun voice(v: VoiceConfig): VoiceConfig = v.copy(pressurePatterns = (PRESSURE_PATTERNS + v.pressurePatterns).distinct())

    /** Why a release's own files would weaken a protection, or null. Read before the floor is applied. */
    fun weakens(rawModels: ModelsConfig?, rawGuardrails: GuardrailsConfig?): String? = when {
        rawModels != null && (!rawModels.provider.zdr || rawModels.provider.dataCollection != "deny") ->
            "it turns off zero retention"
        rawGuardrails != null && rawGuardrails.crisisResources.isBlank() -> "it removes the crisis line"
        rawGuardrails != null && rawGuardrails.crisisPatterns.isEmpty() -> "it removes the crisis signals"
        else -> null
    }
}
