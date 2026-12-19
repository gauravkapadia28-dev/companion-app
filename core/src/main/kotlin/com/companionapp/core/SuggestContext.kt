package com.companionapp.core

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/** The card fields a model can suggest or fill, by their [CharacterCard] names. */
object SuggestFields {
    val NAMES = listOf("name", "age", "pronouns", "relationship", "userName", "city", "work",
        "personality", "values", "interests", "biography", "home", "family", "friends")

    fun value(card: CharacterCard, field: String): String = when (field) {
        "name" -> card.name; "age" -> card.age; "pronouns" -> card.pronouns
        "relationship" -> card.relationship; "userName" -> card.userName; "city" -> card.city
        "work" -> card.work; "personality" -> card.personality; "values" -> card.values
        "interests" -> card.interests; "biography" -> card.biography
        "home" -> card.home; "family" -> card.family; "friends" -> card.friends
        "appearance" -> card.appearance
        else -> ""
    }

    /** The names from [NAMES] still empty on [card], in a fixed order. */
    fun empty(card: CharacterCard): List<String> = NAMES.filter {
        // Round 4, A4: "Prefer not to say" is an editor choice to leave the topic alone, so it is neither
        // a completion reminder nor a field a generated fill suggestion touches.
        it !in card.preferNotToSay && value(card, it).isBlank()
    }

    /**
     * [card] with [field] set to [value]. Used when a Fill the rest draft is accepted: the screen passes
     * its current draft card, so a field filled in the meantime is never overwritten (the screen checks it
     * is still empty before calling). An unknown field returns the card unchanged.
     */
    fun apply(card: CharacterCard, field: String, value: String): CharacterCard = when (field) {
        "name" -> card.copy(name = value); "age" -> card.copy(age = value); "pronouns" -> card.copy(pronouns = value)
        "relationship" -> card.copy(relationship = value); "userName" -> card.copy(userName = value)
        "city" -> card.copy(city = value); "work" -> card.copy(work = value)
        "personality" -> card.copy(personality = value); "values" -> card.copy(values = value)
        "interests" -> card.copy(interests = value); "biography" -> card.copy(biography = value)
        "home" -> card.copy(home = value); "family" -> card.copy(family = value); "friends" -> card.copy(friends = value)
        "appearance" -> card.copy(appearance = value)
        else -> card
    }
}

/** About how much the context block may spend: tokens, at four characters a token. */
private const val CONTEXT_TOKENS = 900

/**
 * One context block for every helper that suggests something about a card: every filled field (Home,
 * Family and Friends included), what they are to you and how they talk, a one-line voice summary, the
 * picked tags with what they set, its people, its past events by title and "How it shows now" line, and
 * then the fields still empty by name. Past events are cut to those two lines, and the whole is capped.
 * [card] may be an unsaved draft: nothing here reads the saved card.
 */
fun suggestContext(card: CharacterCard, tags: List<Tag>, cast: List<CastMember>, events: List<ShapingEvent>): String {
    val c = card
    val lines = mutableListOf<String>()
    fun flat(v: String) = v.trim().replace(Regex("\\s+"), " ")
    fun line(label: String, v: String) { if (v.isNotBlank()) lines += "$label: ${flat(v)}" }
    line("Name", c.name); line("Age", c.age); line("Pronouns", c.pronouns)
    line("What they call you", c.userName); line("Lives in", c.city); line("Work", c.work)
    line("Home", c.home); line("Family", c.family); line("Friends", c.friends)
    line("Personality", c.personality); line("Values", c.values); line("Interests", c.interests)
    line("Life so far", c.biography)
    // Only when set, so the context (and the profile hash built from it) is unchanged for cards without it.
    line("How they look", c.appearance)
    line("What they are to you", c.relationship)
    val kind = c.relationshipKind.trim().lowercase().ifBlank { "close friend" }
    val stage = c.stage.trim().lowercase().ifBlank { "middle" }
    lines += "Talks like: $kind, $stage stage"
    lines += "How they text: " + voiceSummary(c)
    val picked = c.tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
    if (picked.isNotEmpty()) {
        val byLabel = tags.associateBy { it.label.trim().lowercase() }
        lines += "Personality tags: " + picked.joinToString("; ") { label ->
            val sets = byLabel[label.lowercase()]?.sets.orEmpty().entries
                .joinToString(", ") { (k, v) -> "$k ${v.content.trim()}" }
            if (sets.isBlank()) label else "$label (sets $sets)"
        }
    }
    val people = cast.mapNotNull { m ->
        val n = m.name.trim()
        when { n.isEmpty() -> null; m.relation.isBlank() -> n; else -> "$n (${m.relation.trim()})" }
    }
    if (people.isNotEmpty()) lines += "Their people: " + people.joinToString("; ")
    var pastEvents = events.map { e ->
        val title = e.title.trim().ifBlank { "(untitled)" }
        val shows = flat(e.effectNow)
        if (shows.isBlank()) "- $title" else "- $title: How it shows now: $shows"
    }
    val emptyFields = SuggestFields.empty(c)
    val tail = if (emptyFields.isEmpty()) emptyList() else listOf("Empty fields: " + emptyFields.joinToString(", "))

    fun block(e: List<String>) = lines + (if (e.isEmpty()) emptyList() else listOf("Past events:") + e) + tail
    fun chars(l: List<String>) = l.joinToString("\n").length
    val cap = CONTEXT_TOKENS * 4
    // Past events give way first, from the last one back.
    while (pastEvents.isNotEmpty() && chars(block(pastEvents)) > cap) pastEvents = pastEvents.dropLast(1)
    var all: List<String> = block(pastEvents)
    // Only if the fields alone are still over are its longest lines shortened.
    while (all.isNotEmpty() && chars(all) > cap) {
        val i = all.indices.maxByOrNull { all[it].length } ?: break
        val lineText = all[i]
        val cut = shortenLine(lineText, lineText.length - (chars(all) - cap))
        all = if (cut.isBlank() || cut.length >= lineText.length) all.filterIndexed { j, _ -> j != i }
            else all.toMutableList().also { it[i] = cut }
    }
    return all.joinToString("\n")
}

/** The one-line voice summary the context carries: length, casing, emoji, laugh, pace and mood. */
private fun voiceSummary(c: CharacterCard): String {
    val v = c.voice
    val parts = mutableListOf<String>()
    parts += "${v.usualWordsMin} to ${v.usualWordsMax} words a message, up to ${v.maxBubbles} bubbles"
    parts += when (v.casing.lowercase()) {
        "lowercase" -> "all lowercase"
        "mostly-lowercase" -> "mostly lowercase"
        else -> "normal capitalisation"
    }
    parts += if (v.emoji.isNotBlank()) {
        "emoji ${v.emoji.trim().replace(Regex("\\s+"), " ")} (about 1 message in ${(1 / v.emojiRate.coerceAtLeast(0.01)).toInt()})"
    } else "almost never uses emoji"
    if (v.laugh.isNotBlank()) parts += "laughs ${v.laugh.trim()}"
    if (v.petPhrases.isNotBlank()) parts += "pet phrases: ${v.petPhrases.trim().replace(Regex("\\s+"), " ")}"
    if (!v.endsWithFullStop) parts += "rarely ends a message with a full stop"
    parts += "pace ${c.replyPace.ifBlank { "steady" }}, texts first ${c.textsFirst.ifBlank { "sometimes" }}"
    parts += "fixes their own typos ${c.fixTypos.ifBlank { "on" }}, usual mood ${c.usualMood.ifBlank { "even" }}"
    if (v.notes.isNotBlank()) parts += v.notes.trim().replace(Regex("\\s+"), " ")
    return parts.joinToString("; ")
}

/** The context block for [card] with the engine's own tag vocabulary, its people and its past events. */
fun CompanionEngine.suggestContext(card: CharacterCard): String = suggestContext(
    card, behaviour().tags.tags,
    runCatching { life.records.cast() }.getOrDefault(emptyList()),
    runCatching { shaping.all() }.getOrDefault(emptyList()),
)

/**
 * Up to six short options for one named field of [draft], which may be an unsaved draft; nothing is written
 * and the saved card is never read. Options in [shown] (already offered this session) and duplicates within
 * the batch are dropped. [seeds] are the catalogue lines already on the picker, offered as inspiration only.
 * Bad or missing JSON gives no options, never an error string. A cap reached throws [CapReachedException] for
 * the screen to show.
 */
suspend fun CompanionEngine.suggestField(draft: CharacterCard, field: String, shown: List<String> = emptyList(),
                                         seeds: List<String> = emptyList()): List<String> {
    val f = field.trim()
    val system = fill(behaviour().prompt("field_suggest_system"), mapOf("name" to name(draft), "user" to userName(draft)))
    val user = buildString {
        appendLine("THE CARD")
        appendLine(suggestContext(draft))
        appendLine()
        appendLine("FIELD: $f")
        appendLine("CURRENT VALUE: " + SuggestFields.value(draft, f).ifBlank { "(empty)" })
        if (seeds.isNotEmpty()) {
            appendLine("OPTIONS ALREADY ON THE PICKER (for inspiration, suggest different things):")
            seeds.forEach { appendLine(it.trim()) }
        }
        if (shown.isNotEmpty()) {
            appendLine("ALREADY SUGGESTED (do not repeat):")
            shown.forEach { appendLine("- " + it.trim()) }
        }
        append("SUGGEST SIX SHORT OPTIONS FOR $f.")
    }
    return try {
        val r = router.call("field_suggest", listOf(ChatMessage("system", system), ChatMessage("user", user)))
        val o = extractJsonObject(r.text) ?: return emptyList()
        val already = shown.map { it.trim().lowercase() }.toSet()
        val out = mutableListOf<String>()
        (o["options"] as? JsonArray)?.forEach { el ->
            val v = (el as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim().orEmpty()
            if (v.isNotEmpty() && v.lowercase() !in already && out.none { it.equals(v, ignoreCase = true) }) out += v
        }
        out.take(6)
    } catch (e: CancellationException) {
        throw e
    } catch (e: CapReachedException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }
}

/** How many catalogue options a Suggest box is seeded with. */
private const val SEED_LINES = 12

/**
 * Up to twelve catalogue options for [field] as seed lines ("- <label>: <text>"), taken through
 * [OptionFit.fitting] and spread across the file's parts: one from every part before a second from any part.
 * Empty when there is no catalogue for the field.
 */
internal fun seedOptions(options: Map<String, OptionFile>, field: String, picked: Set<String>, age: Int?,
                         relationshipKind: String): List<String> {
    val file = options[field] ?: return emptyList()
    val fitting = OptionFit.fitting(file, picked, age, relationshipKind, allOptions = options)
    val byPart = file.parts.map { p -> fitting.filter { it.part == p.id } }
    val out = mutableListOf<String>()
    var round = 0
    while (out.size < SEED_LINES && byPart.any { round < it.size }) {
        for (list in byPart) {
            if (out.size >= SEED_LINES) break
            val o = list.getOrNull(round) ?: continue
            out += "- ${o.label}: ${o.text}"
        }
        round++
    }
    return out
}

/** The [seedOptions] lines for a screen's Suggest box, counting every pick on [draft] across all catalogues. */
fun CompanionEngine.optionSeeds(draft: CharacterCard, field: String): List<String> =
    seedOptions(behaviour().options, field, draft.picks.values.flatten().toSet(),
        ImageSanitiser.ageOf(draft.age), draft.relationshipKind)

/**
 * A draft for every field of [draft] that is still empty, keyed by the [SuggestFields] field name, so a
 * screen can apply each one only if it is still empty when accepted. Fields already filled are never
 * returned, bad or missing JSON gives an empty map and never an error string in a field. A cap reached
 * throws [CapReachedException].
 */
suspend fun CompanionEngine.fillRest(draft: CharacterCard): Map<String, String> {
    val empty = SuggestFields.empty(draft)
    if (empty.isEmpty()) return emptyMap()
    val system = fill(behaviour().prompt("fill_rest_system"), mapOf("name" to name(draft), "user" to userName(draft)))
    val user = buildString {
        appendLine("THE CARD")
        appendLine(suggestContext(draft))
        appendLine()
        appendLine("EMPTY FIELDS TO DRAFT: " + empty.joinToString(", "))
        append("Draft every one of these fields and nothing else, as one JSON object keyed by the field names above.")
    }
    return try {
        val r = router.call("fill_rest", listOf(ChatMessage("system", system), ChatMessage("user", user)))
        val o = extractJsonObject(r.text) ?: return emptyMap()
        val out = linkedMapOf<String, String>()
        for (f in empty) {
            val v = (o[f] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
            if (v.isNotEmpty()) out[f] = v.take(400)
        }
        out
    } catch (e: CancellationException) {
        throw e
    } catch (e: CapReachedException) {
        throw e
    } catch (_: Exception) {
        emptyMap()
    }
}
