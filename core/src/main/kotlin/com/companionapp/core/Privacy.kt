package com.companionapp.core

/**
 * Round 3 repair (F-04, F-05, R-01, R-04, R-05): one local, pure scrubber shared by picture prompts,
 * decision payloads and stored decision reasons. It removes contact details, third-party names and
 * non-visual backstory rather than rewriting prose, so the same canaries are covered on every route.
 */
object Privacy {
    private val EMAIL = Regex("""(?i)[\w.+-]+@[\w-]+(?:\.[\w-]+)+""")
    private val AT_TOKEN = Regex("""\S*@\S*""")
    private val URL = Regex("""(?i)\b(?:https?://|www\.)\S+""")
    private val DOMAIN = Regex("""(?i)\b[\w-]+\.(?:com|net|org|in|co|io|edu|gov|info|biz|me|app|dev|xyz)\b""")
    private val PHONE = Regex("""(?:\+?\d[\d\s().-]{6,}\d)""")
    private val LONG_DIGITS = Regex("""\b\d{4,}\b""")
    private val STREET = Regex(
        """(?i)\b\d{1,4}\s+(?:[\p{L}\d.'-]+\s+){0,4}""" +
            """(?:road|rd|street|st|lane|ln|avenue|ave|boulevard|blvd|marg|nagar|colony|sector|block|house|flat|apartment|apt|floor|building|bldg)\b\.?(?:,\s*[A-Z][\p{L}]+)?"""
    )
    /** Phrases that mark a clause as identity/backstory/contact rather than appearance. */
    private val UNSAFE_CLAUSE = Regex(
        """(?i)\b(email|e-mail|phone|mobile|whatsapp|call me|works? at|works? as|worked at|lives? at|lives? in|lived at|""" +
            """grew up|childhood|born in|born on|years old|salary|income|password|account number|bank|""" +
            """sister|brother|mother|father|parents?|wife|husband|partner|boyfriend|girlfriend|daughter|son|cousin|uncle|aunt|""" +
            """niece|nephew|grandmother|grandfather|family|friend|college|university|school|degree|studied|interview|medical|diagnos)\b"""
    )
    private val VISUAL_WORDS = setOf(
        "hair", "haired", "eye", "eyes", "eyebrow", "eyelash", "skin", "complexion", "tall", "short", "height",
        "build", "built", "slim", "thin", "athletic", "stocky", "curvy", "lean", "muscular", "petite", "average",
        "face", "round", "oval", "square", "jaw", "cheek", "cheeks", "freckle", "freckles", "mole", "scar", "beard",
        "moustache", "mustache", "stubble", "glasses", "spectacles", "specs", "curly", "straight", "wavy", "long",
        "bob", "ponytail", "bun", "braid", "bald", "shaved", "brown", "black", "blonde", "blond", "red", "grey",
        "gray", "dark", "light", "fair", "tan", "olive", "wearing", "wears", "dressed", "dress", "dresses", "shirt",
        "t-shirt", "jacket", "hoodie", "sweater", "sari", "saree", "kurta", "jeans", "trousers", "skirt", "style",
        "casual", "formal", "smile", "smiling", "laugh", "tattoo", "piercing", "dimple", "dimples", "ordinary-looking",
        "colourful", "colorful", "patterned", "plain", "blue", "green", "hazel", "amber", "auburn",
        "silver", "brunette", "golden", "curls", "bobbed", "braids", "bangs", "fringe", "eyebrows",
        "lashes", "jawline", "cheekbones", "earrings", "rimmed", "wire",
        // Round 4, A6 (J8): colour and texture words that start an appearance option ("Copper hair that catches the
        // sun.") are not proper names; without these, a chosen hair colour was redacted to "the person" in pictures.
        "copper", "chestnut", "auburn", "ash-brown", "henna", "henna-red", "jet", "salt-and-pepper", "pepper",
        "golden-brown", "caramel-brown", "honey-toned", "white", "purple", "platinum", "almond", "angular", "broad",
        "bushy", "coily", "curls", "frizzy", "silky", "thick", "thin", "fine", "fluffy", "heavy", "lank", "rough",
        "wiry", "smooth", "soft", "softly", "warm", "pale", "dusky", "ruddy", "wheatish", "even-toned", "clean-shaven",
        "shaved", "sideburns", "dimples", "freckles", "close-set", "deep-set", "heavy-lidded", "kohl-lined", "neat",
        "tidy", "loose", "flowy", "large", "wide", "small", "sharp", "high", "low", "short", "longer", "shorter",
        "bare", "brows", "chin", "hands", "feet", "clothes", "dresses", "denim", "handloom", "jhumkas", "salwar",
        "saree", "sari", "shorts", "sneakers", "trackpants", "contacts", "sunglasses", "earphones", "teal", "navy",
        "emerald", "saffron", "maroon", "maroons", "mustard", "muted", "forest", "ink",
    )
    // Profile prose is not a picture prompt. Extract known traits rather than sending an
    // entire clause just because it mentions a colour or contains no known sensitive words.
    private val visualToken = Regex("""[\p{L}-]+""")
    fun descriptionTraits(text: String): String =
        visualToken.findAll(text).map { it.value.lowercase() }
            .filter { it in VISUAL_WORDS }.joinToString(" ")
    private val COMMON = setOf(
        "the", "a", "an", "and", "or", "but", "with", "without", "of", "in", "on", "at", "to", "for", "from", "by",
        "she", "he", "they", "her", "his", "their", "them", "it", "its", "this", "that", "these", "those", "you", "your",
        "is", "are", "was", "were", "be", "been", "has", "have", "had", "not", "no", "yes", "very", "really", "also",
        "looks", "look", "description", "scene", "style", "photo", "adult", "person", "one", "morning", "afternoon",
        "evening", "night", "tonight", "today", "sunday", "monday", "tuesday", "wednesday", "thursday",
        "friday", "saturday", "january", "february", "march", "april", "may", "june", "july", "august", "september",
        "october", "november", "december", "candid", "natural", "realistic", "phone", "home", "relaxed",
        "sundays", "mondays", "tuesdays", "wednesdays", "thursdays", "fridays", "saturdays",
        "mornings", "afternoons", "evenings", "nights", "weekends", "weekdays",
    )

    fun containsContact(text: String): Boolean =
        EMAIL.containsMatchIn(text) || URL.containsMatchIn(text) || PHONE.containsMatchIn(text) ||
            LONG_DIGITS.containsMatchIn(text) || STREET.containsMatchIn(text) || "@" in text

    /** Removes contact details and long numbers, keeping the rest of the words in place. */
    fun scrubContact(text: String): String {
        var s = text
        s = s.replace(EMAIL, " ")
        s = s.replace(AT_TOKEN, " ")
        s = s.replace(URL, " ")
        s = s.replace(DOMAIN, " ")
        s = s.replace(STREET, " ")
        s = s.replace(PHONE, " ")
        s = s.replace(LONG_DIGITS, " ")
        return tidy(s)
    }

    /** Capitalised words that are not common words or section labels: treated as possible names. */
    fun detectProperNames(text: String): List<String> =
        Regex("""\b[\p{Lu}][\p{L}'’-]{1,}\b""").findAll(text)
            .map { it.value.removeSuffix("'s").removeSuffix("’s").trimEnd('\'', '’', '-') }
            .filter { it.length >= 2 && it.lowercase() !in COMMON && it.lowercase() !in VISUAL_WORDS }
            .filter { Regex("""\p{Lu}\p{Ll}""").containsMatchIn(it) || it.length <= 4 }
            .distinct()
            .toList()

    /** Replaces whole-word [names] with "the person"; longer names first, case-insensitive. */
    fun redactNames(text: String, names: Collection<String>): String {
        var s = text
        val uniq = names.map { it.trim() }.filter { it.length >= 2 }.distinct().sortedByDescending { it.length }
        for (n in uniq) {
            s = s.replace(Regex("""(?i)(?<![\p{L}])${Regex.escape(n)}(?![\p{L}])"""), "the person")
        }
        return tidy(s)
    }

    /**
     * Keeps only safe, non-contact clauses of [text]: clauses with contact data or identity/backstory markers
     * (workplace, address, family, childhood, college, etc.) are dropped; simple visual or hobby sentences stay.
     * Blank when nothing safe remains, so the caller can omit the component.
     */
    fun visualOnly(text: String, extraNames: Collection<String> = emptyList()): String {
        val scrubbed = scrubContact(text)
        val clauses = scrubbed.split(Regex("""(?<=[.!?])\s+|\n+""")).map { it.trim() }.filter { it.isNotEmpty() }
        val kept = clauses.filter { c -> !containsContact(c) && !UNSAFE_CLAUSE.containsMatchIn(c) }
        val joined = tidy(kept.joinToString(" "))
        if (joined.isBlank()) return ""
        val names = (extraNames + detectProperNames(joined)).filter { it.isNotBlank() }
        return redactNames(joined, names)
    }

    /** A bounded, non-identifying attribute list for decision candidates (no names, contact or stray numbers). */
    fun safeAttributes(text: String, blockedNames: Collection<String>, limit: Int = 8): String {
        val scrubbed = scrubContact(text)
        val names = (blockedNames + detectProperNames(scrubbed)).map { Words.stem(it.lowercase()) }.toSet()
        return Words.tokens(scrubbed)
            .filter { it.length >= 3 && it !in names && it !in NON_IDENTIFYING }
            .distinct().take(limit).joinToString(" ")
    }

    private val NON_IDENTIFYING = setOf(
        "they", "them", "their", "she", "her", "he", "his", "the", "and", "for", "with", "from", "that", "this",
        "have", "has", "had", "are", "was", "were", "will", "would", "can", "could", "should", "who", "what",
        "when", "where", "why", "how", "about", "into", "over", "some", "any", "all", "not", "but", "very",
        "really", "also", "just", "then", "than", "too", "more", "most", "one", "two", "first", "now", "still",
        "there", "here", "own", "out", "off", "up", "down", "person",
    )

    fun tidy(text: String): String =
        text.replace(Regex("""\s+"""), " ")
            .replace(Regex("""\s+([.,;:!?])"""), "$1")
            .replace(Regex("""([,;:]){2,}"""), "$1")
            .replace(Regex("""\(\s*\)"""), "")
            .trim()
            .trim(',', ';', ':', '-')
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
}
