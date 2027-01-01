package com.companionapp.core

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.random.Random

@Serializable
data class ShapingEvent(
    val id: String,
    val title: String = "",
    val whenText: String = "",
    val whatHappened: String = "",
    val people: List<String> = emptyList(),
    /** raw | working through it | mostly at peace | resolved */
    val processed: String = "working through it",
    val processedNotes: String = "",
    val effectNow: String = "",
    val triggers: List<String> = emptyList(),
    /** rarely | sometimes | often */
    val showsUp: String = "sometimes",
    val sharedWithUser: Boolean = false,
    /** What the user says they already knew, in their words. [sharedWithUser] is only for telling it in Chat. */
    val knownToUser: String = "",
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    /**
     * Round 4, A4: the topic pick this event was explicitly linked to ("a relationship between two records").
     * Editing the pick's label never duplicates the event; removing the pick asks Keep historical event or
     * Remove linked event, defaulting to Keep, and never deletes a named person.
     */
    val sourcePick: String = "",
)

@Serializable
data class ShapingConfig(
    val enabled: Boolean = true,
    val rarely: Double = 0.15,
    val sometimes: Double = 0.4,
    val often: Double = 0.75,
    val maxPerExchange: Int = 1,
)

/** The experiences in the companion's past that shape how it behaves now. */
class ShapingEvents(private val store: Store, private val cfg: () -> ShapingConfig) {
    private fun decode(json: String): ShapingEvent? =
        runCatching { lenientJson.decodeFromString(ShapingEvent.serializer(), json) }.getOrNull()

    fun all(): List<ShapingEvent> =
        store.records(KIND).mapNotNull { decode(it.second) }.sortedBy { it.createdAt }

    fun get(id: String): ShapingEvent? = store.record(KIND, id)?.let { decode(it) }

    /** Round 4, A4: events explicitly linked to one topic pick, by stable pick id. */
    fun linkedTo(pickId: String): List<ShapingEvent> =
        all().filter { it.sourcePick.isNotBlank() && it.sourcePick == pickId }

    fun save(e: ShapingEvent) = store.putRecord(KIND, e.id, lenientJson.encodeToString(ShapingEvent.serializer(), e))

    /** Marks [e] as told in Chat, unless it was corrected or deleted while that reply was being written. */
    fun told(e: ShapingEvent, at: Long) {
        val now = get(e.id) ?: return
        fun story(x: ShapingEvent) = listOf(x.title, x.whenText, x.whatHappened, x.people)
        if (story(now) == story(e)) save(now.copy(sharedWithUser = true, updatedAt = at))
    }

    fun delete(id: String) = store.putRecord(KIND, id, null)

    fun newId(): String = "se${store.nextId(KEY_NEXT)}"

    /** What shaped it, as it shows now: one line per event, no story and no title. */
    fun effectLines(): List<String> =
        all().mapNotNull { e -> e.effectNow.trim().takeIf { it.isNotBlank() }?.let { "- $it" } }

    fun matches(e: ShapingEvent, topics: List<String>, text: String): Boolean {
        val topicTokens = topics.flatMap { Words.tokens(it) }.toSet()
        val textTokens = Words.tokens(text).toSet()
        val lowerText = text.lowercase()
        for (raw in e.triggers) {
            val trigger = raw.trim().lowercase()
            if (trigger.isBlank()) continue
            if (trigger.contains(' ') && lowerText.contains(trigger)) return true
            // Every real word of the trigger has to be there, so "old band" doesn't fire on "old" alone.
            val triggerTokens = Words.tokens(trigger).filter { it.length >= 3 }
            if (triggerTokens.isNotEmpty() && triggerTokens.all { it in topicTokens || it in textTokens }) return true
        }
        return false
    }

    private fun rate(e: ShapingEvent): Double {
        val c = cfg()
        return when (e.showsUp.trim().lowercase()) {
            "rarely" -> c.rarely
            "often" -> c.often
            else -> c.sometimes
        }
    }

    /** Deterministic gate: the same seed and event always give the same answer. */
    fun surfaces(e: ShapingEvent, seed: Long): Boolean =
        Random(seed xor e.id.hashCode().toLong()).nextDouble() < rate(e)

    fun pick(topics: List<String>, text: String, seed: Long): List<ShapingEvent> {
        val c = cfg()
        if (!c.enabled) return emptyList()
        return all()
            .filter { matches(it, topics, text) && surfaces(it, seed) }
            .sortedWith(compareByDescending<ShapingEvent> { rate(it) }.thenByDescending { it.updatedAt })
            .take(c.maxPerExchange.coerceAtLeast(0))
    }

    fun block(e: ShapingEvent, userName: String): String = buildString {
        append("SOMETHING FROM YOUR PAST THIS TOUCHES: ${e.title} (${e.whenText}). ${e.whatHappened}")
        val people = People.namesOn(LifeRecords(store).peopleBook(), LinkKind.EVENT, e.id, e.people)
        if (people.isNotEmpty()) append(" People: ${people.joinToString(", ")}.")
        append("\n")
        append(when (e.processed.trim().lowercase()) {
            "raw" -> "It's still raw: you shy away from it, change the subject or go quiet; you don't explain."
            "mostly at peace" -> "You're mostly at peace with it: you can mention it, briefly, without much weight."
            "resolved" -> "It's settled: you can talk about it plainly if it comes up."
            else -> "You're still working through it: it comes out in pieces, you may say a little then stop."
        })
        if (e.processedNotes.isNotBlank()) append(" ${e.processedNotes.trim()}")
        if (!e.sharedWithUser) {
            append(if (e.knownToUser.isBlank()) "\nYou have never told $userName this story."
                else "\nWhat $userName already knows about this, in their words: \"${e.knownToUser.trim()}\" Take that part for granted, " +
                    "but don't claim you told them. You haven't told them the rest.")
            append(" You may hint at it; telling it is your call. " +
                "If you do tell it in this reply, add \"told_story\": true to your JSON.")
        } else {
            append("\n$userName already knows this story.")
        }
        append("\nDon't force it in; only if it fits what's being said.")
    }

    companion object {
        const val KIND = "shaping_event"
        const val KEY_NEXT = "shaping.next_id"
    }
}

/** Helps write a shaping event: three options for one field, or a whole event from one sentence. */
class ShapingAssist(private val engine: CompanionEngine) {
    private fun systemPrompt(): String {
        val card = engine.character()
        return fill(engine.behaviour().prompt("shaping_event_assist_system"),
            mapOf("name" to engine.name(card), "user" to engine.userName(card)))
    }

    /** The one context block the past-event helpers read; they always work on the saved card. */
    private fun context(): String = engine.suggestContext(engine.character())

    private fun eventLines(e: ShapingEvent): String = buildString {
        fun line(k: String, v: String) { if (v.isNotBlank()) appendLine("$k: ${v.trim()}") }
        line("title", e.title)
        line("whenText", e.whenText)
        line("whatHappened", e.whatHappened)
        if (e.people.isNotEmpty()) line("people", e.people.joinToString(", "))
        line("processed", e.processed)
        line("processedNotes", e.processedNotes)
        line("effectNow", e.effectNow)
        if (e.triggers.isNotEmpty()) line("triggers", e.triggers.joinToString(", "))
        line("showsUp", e.showsUp)
    }.trim()

    suspend fun suggest(draft: ShapingEvent, field: String, shown: List<String> = emptyList()): List<String> =
        when (val res = suggestResult(draft, field, shown)) {
            is SuggestResult.Ok -> res.value
            is SuggestResult.CapReached ->
                throw CapReachedException(engine.router.spentToday(), res.capUsd)
            is SuggestResult.NoProvider ->
                throw NoProviderException(JobRoles.roleOf("shaping_event_assist"), res.message)
            is SuggestResult.Failed, is SuggestResult.Empty -> emptyList()
        }

    suspend fun suggestResult(draft: ShapingEvent, field: String,
                              shown: List<String> = emptyList()): SuggestResult<List<String>> {
        val user = buildString {
            appendLine("THE CARD")
            appendLine(context())
            appendLine()
            appendLine("THIS EVENT SO FAR")
            appendLine(eventLines(draft).ifBlank { "(nothing yet)" })
            appendLine()
            if (shown.isNotEmpty()) {
                appendLine("ALREADY SUGGESTED (do not repeat):")
                shown.forEach { appendLine("- " + it.trim()) }
            }
            append("SUGGEST: $field")
        }
        return try {
            val r = engine.router.call("shaping_event_assist", listOf(ChatMessage("system", systemPrompt()), ChatMessage("user", user)))
            val o = extractJsonObject(r.text) ?: return SuggestResult.Failed(SuggestErrors.PARSE_MESSAGE, "bad_json")
            val already = shown.map { it.trim().lowercase() }.toSet()
            val out = mutableListOf<String>()
            (o["options"] as? JsonArray)?.forEach { el ->
                val v = (el as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim().orEmpty()
                if (v.isNotEmpty() && v.lowercase() !in already && out.none { it.equals(v, ignoreCase = true) }) out += v
            }
            SuggestResult.Ok(out.take(3))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SuggestErrors.fromException(e)
        }
    }

    suspend fun draft(sentence: String): ShapingEvent? {
        val user = buildString {
            appendLine("THE CARD")
            appendLine(context())
            appendLine()
            append("DRAFT A WHOLE EVENT FROM: ${sentence.trim()}")
        }
        return try {
            val r = engine.router.call("shaping_event_assist", listOf(ChatMessage("system", systemPrompt()), ChatMessage("user", user)))
            val o = extractJsonObject(r.text) ?: return null
            val ev = o["event"] as? JsonObject ?: return null
            parseEvent(ev)
        } catch (e: CancellationException) {
            throw e
        } catch (e: CapReachedException) {
            throw e
        } catch (e: NoProviderException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    fun seeded(): Boolean = engine.store.get(KEY_SEEDED) == "1"

    suspend fun seedFromBiography(): List<ShapingEvent> {
        return try {
            val card = engine.character()
            if (card.biography.isBlank()) return emptyList()
            val titles = engine.shaping.all().map { it.title.trim() }.filter { it.isNotBlank() }
            val existingTitles = titles.map { it.lowercase() }.toSet()
            val system = fill(engine.behaviour().prompt("shaping_seed_system"),
                mapOf("name" to engine.name(card), "user" to engine.userName(card)))
            // Home, Family and Friends are part of the card text now.
            val user = "THE CARD\n" + engine.suggestContext(card) + "\n\nEVENTS ALREADY RECORDED\n" +
                titles.joinToString("\n").ifBlank { "(none)" } + "\n\nFIND THE FORMATIVE EVENTS IN THE BIOGRAPHY ABOVE."
            val reply = engine.router.call("shaping_seed", listOf(ChatMessage("system", system), ChatMessage("user", user)))
            val o = extractJsonObject(reply.text) ?: return emptyList()
            val drafts = o["events"] as? JsonArray ?: return emptyList()
            val validated = drafts.mapNotNull { draft ->
                (draft as? JsonObject)?.let(::parseEvent)
                    ?.takeIf { it.title.isNotBlank() && it.whatHappened.isNotBlank() }
            }
            // A valid empty list means there was nothing to seed; an all-invalid list is retryable.
            if (drafts.isNotEmpty() && validated.isEmpty()) return emptyList()
            val events = validated.filter { it.title.lowercase() !in existingTitles }.take(5)
            engine.store.put(KEY_SEEDED, "1")
            events
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoProviderException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseEvent(ev: JsonObject): ShapingEvent {
        fun s(k: String) = (ev[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
        fun list(k: String) = (ev[k] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content?.trim() }
            ?.filter { it.isNotBlank() } ?: emptyList()
        val processed = s("processed").lowercase().takeIf { it in PROCESSED } ?: "working through it"
        val showsUp = s("shows_up").lowercase().takeIf { it in SHOWS_UP } ?: "sometimes"
        return ShapingEvent(
            id = "",
            title = s("title"),
            whenText = s("when"),
            whatHappened = s("what_happened"),
            people = list("people"),
            processed = processed,
            effectNow = s("effect_now"),
            triggers = list("triggers"),
            showsUp = showsUp,
        )
    }

    companion object {
        private const val KEY_SEEDED = "shaping.seeded"
        val PROCESSED = setOf("raw", "working through it", "mostly at peace", "resolved")
        val SHOWS_UP = setOf("rarely", "sometimes", "often")
    }
}
