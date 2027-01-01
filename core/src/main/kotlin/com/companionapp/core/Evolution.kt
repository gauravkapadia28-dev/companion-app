package com.companionapp.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.max
import kotlin.math.min

// ---- records ----

/** Four slow numbers about the two of you, 0..1. Never shown to the model; they only pick its register. */
@Serializable
data class Bond(
    val familiarity: Double,
    val trust: Double,
    val warmth: Double,
    val playfulness: Double,
    /** The studio stage these started from; changing the stage in the studio starts them again. */
    val fromStage: String,
    val updatedOn: String = "",
) {
    fun level() = (familiarity + trust + warmth + playfulness) / 4
}

/** Something that is yours together: an inside joke, a ritual, or a first. */
@Serializable
data class SharedThing(
    val id: String,
    /** joke, ritual or first */
    val type: String,
    val text: String,
    /** For a joke, the phrase that brings it back. */
    val cue: String = "",
    /** For a ritual, when it happens ("every night before sleep", "Sunday mornings"). */
    val whenText: String = "",
    val firstOn: String,
    val lastSeenOn: String,
    val times: Int = 1,
    val sourceMsgIds: List<Long> = emptyList(),
    val muted: Boolean = false,
)

@Serializable
data class PlaceChange(val place: String, val start: String, val end: String, val reason: String = "")

/** A change the evolution review suggests. Small ones apply at once (with undo); big ones wait for your yes. */
@Serializable
data class Proposal(
    val id: String,
    /** small or big */
    val size: String,
    val category: String,
    val title: String,
    val why: String,
    /** When a big change happens; it is proposed weeks ahead. */
    val startsOn: String? = null,
    /** Character card fields to change, by name. */
    val edits: Map<String, String> = emptyMap(),
    /** A storyline that leads up to and follows the change. */
    val story: String? = null,
    val place: PlaceChange? = null,
    /** pending, approved, review (their life changed and it no longer fits), declined, applied, undone */
    val status: String = "pending",
    val createdAt: Long,
    val decidedAt: Long? = null,
    val changeId: String? = null,
    /** What it was suggested for; see [ProposalCheck]. */
    val basis: ProposalBasis? = null,
    /** Why it needs review. */
    val reviewReason: String = "",
    /** The lead-up its approval started. */
    val storyId: String = "",
)

@Serializable
data class RecordSnap(val kind: String, val key: String, val json: String?)

@Serializable
data class MemorySnap(
    val id: Long, val kind: String, val about: String, val text: String, val importance: Int, val strength: Double,
    val createdAt: Long, val source: String, val pinned: Boolean = false,
    val neverForget: Boolean = false, val protected: Boolean = false, val eventAt: Long? = null, val mentions: Int = 1,
    /** Null on older snapshots. */
    val updatedAt: Long? = null,
    val sourceIds: List<Long> = emptyList(), val derivedFrom: List<Long> = emptyList(),
)

/** Only the changed properties, with their exact serialized values and After versions on either side of the edit. */
@Serializable
data class CardPatch(
    val before: JsonObject,
    val after: JsonObject,
    /** Version captured after this edit; empty on older records, which retain value-based Undo. */
    val afterVersions: Map<String, Long> = emptyMap(),
) {
    val fields: Set<String> get() = before.keys + after.keys

    internal fun captureAfterVersions(store: Store): CardPatch = copy(
        afterVersions = fields.associateWith { LinkState.fieldVersion(store, it) },
    )

    internal fun restore(
        current: JsonObject,
        currentVersion: (String) -> Long = { 0L },
        allowVersionDrift: Set<String> = emptySet(),
    ): Pair<JsonObject, Set<String>> {
        val restored = current.toMutableMap()
        val skipped = mutableSetOf<String>()
        for (field in fields) {
            // Saved details undo one at a time, so undoing one leaves newer changes to the others.
            if (field in ProfileDetails.ITEM_FIELDS) {
                val (items, kept) = ProfileDetails.undoItems(before[field], after[field], current[field])
                restored[field] = items
                if (kept) skipped += field
                continue
            }
            val versionChanged = afterVersions[field]?.let { it != currentVersion(field) } == true && field !in allowVersionDrift
            if (versionChanged || current[field] != after[field]) {
                skipped += field
            } else {
                val old = before[field]
                if (old == null) restored.remove(field) else restored[field] = old
            }
        }
        return JsonObject(restored) to skipped
    }

    companion object {
        internal fun between(before: JsonObject, after: JsonObject, fields: Set<String> = before.keys + after.keys): CardPatch {
            val changed = fields.filterTo(mutableSetOf()) { before[it] != after[it] }
            return CardPatch(JsonObject(before.filterKeys { it in changed }), JsonObject(after.filterKeys { it in changed }))
        }
    }
}

data class UndoResult(
    val undone: Boolean,
    val skippedFields: Set<String> = emptySet(),
    /** Round 4, A8.2: per-item reasons when a conditional link Undo leaves an edited or removed item alone. */
    val skippedItems: List<String> = emptyList(),
)

/** Round 4, A8.2: the approved after-state of one changed scalar so Undo is a conditional edit. */
@Serializable
data class LinkUndoField(val field: String, val before: String, val after: String, val afterVersion: Long = 0)

@Serializable
data class LinkUndoMemory(val id: Long, val afterSignature: String = "", val afterVersion: Long = 0)

@Serializable
data class LinkUndoNote(val id: String, val afterText: String, val afterVersion: Int)

@Serializable
data class LinkUndoDetail(val topic: String, val id: String, val afterText: String, val afterVersion: Int)

/** Everything a link return added or changed, for conditional Undo (never the generic blind-removal path). */
@Serializable
data class LinkUndo(
    val grant: String = "",
    val transfer: String = "",
    val fields: List<LinkUndoField> = emptyList(),
    val memories: List<LinkUndoMemory> = emptyList(),
    val notes: List<LinkUndoNote> = emptyList(),
    val details: List<LinkUndoDetail> = emptyList(),
)

/** Round 4, A5a: a saved path that changed since a draft was made, with the saved and proposed values. */
data class DraftConflict(val field: String, val saved: String, val proposed: String)

internal fun legacyCardPatch(before: JsonObject, current: JsonObject, lines: List<String>, edits: Map<String, String>?): CardPatch {
    // Linked proposals and drafts still have the values they wrote.
    if (edits != null) {
        val after = JsonObject(before + edits.filterKeys { it in before }.mapValues { JsonPrimitive(it.value) })
        return CardPatch.between(before, after)
    }
    // Studio logs only name fields. Old transaction logs also give the new value
    // unless the line hit the 200-character cap.
    val named = mutableSetOf<String>()
    val recordedAfter = mutableMapOf<String, JsonPrimitive>()
    for (line in lines) {
        val studioField = line.removeSuffix(" changed")
        if (studioField != line && studioField in before) {
            named += studioField
            continue
        }
        val separator = line.indexOf(": ")
        if (separator < 0) continue
        val field = line.substring(0, separator)
        if ((before[field] as? JsonPrimitive)?.isString != true || !named.add(field)) continue
        if (line.length < 200) recordedAfter[field] = JsonPrimitive(line.substring(separator + 2))
    }
    // For fields without a known after-value, fall back to the current value.
    // Only use the whole-card diff when there are no field hints at all.
    val after = JsonObject(current + recordedAfter)
    return CardPatch.between(before, after, named.ifEmpty { before.keys + current.keys })
}

internal fun Proposal.eligibleOn(day: LocalDate): Boolean {
    if (changeId != null || (size != "small" && size != "big")) return false
    return when (status) {
        "pending" -> size == "small"
        "approved" -> startsOn == null || runCatching { LocalDate.parse(startsOn) <= day }.getOrDefault(false)
        else -> false
    }
}

internal fun <T> tryProposal(apply: () -> T): T? = try {
    apply()
} catch (e: Exception) {
    e.rethrowIfCancellation()
    null
}

/** One applied change, with everything needed to undo it. */
@Serializable
data class ChangeSet(
    val id: String,
    val at: Long,
    val title: String,
    /** shaping, evolution or studio */
    val source: String,
    /** Legacy snapshot. New records use [cardPatch]. */
    val cardBefore: String? = null,
    val records: List<RecordSnap> = emptyList(),
    /** Memories as they were before (changed or deleted). */
    val memoriesBefore: List<MemorySnap> = emptyList(),
    /** Memories this change added, removed again on undo. */
    val memoriesAdded: List<Long> = emptyList(),
    val lines: List<String> = emptyList(),
    val undone: Boolean = false,
    val cardPatch: CardPatch? = null,
    /** Round 4, A8.2: a return from Companion 2 undoes conditionally per item, not by snapshot rewind. */
    val linkUndo: LinkUndo? = null,
    /** Round 4, A-D1: the tag provenance ledger before a change that wrote one (restored by Undo). */
    val tagLedgerBefore: String? = null,
    val tagLedgerChanged: Boolean = false,
    val linksBefore: WeekLinks? = null,
    val linksAfter: WeekLinks? = null,
    /** What this change left behind, so Undo keeps anything newer. Missing on older changes, which Undo restores as before. */
    val recordsAfter: List<RecordSnap> = emptyList(),
    /** Changed, deleted (blank signature) and added memories. */
    val memoriesAfter: List<LinkUndoMemory> = emptyList(),
    val tagLedgerAfter: String? = null,
    /** Activities, hours and one-off changes saved together, so Undo puts them back together or leaves them all. */
    val timetable: Boolean = false,
)

data class FieldValue(val value: String, val at: Long, val source: String)

@Serializable
data class EffectOption(
    val label: String,
    /** keep, replace, remove, own_mistake, always_true */
    val action: String,
    val newText: String = "",
    /** For a cast member: name, relation, traits or notes to change. */
    val fields: Map<String, String> = emptyMap(),
)

/** One knock-on effect of an edit, for you to confirm, change or clarify. */
@Serializable
data class Effect(
    val id: String,
    /** memory, diary, story, cast, place or message */
    val target: String,
    val targetId: String,
    val current: String,
    val what: String,
    val options: List<EffectOption>,
    val chosen: Int = 0,
    val clarification: String = "",
    /** You have looked at this one and confirmed what happens to it. Apply waits until every effect is confirmed. */
    val confirmed: Boolean = false,
)

@Serializable
data class ShapingDraft(
    val id: String,
    val request: String,
    val summary: String,
    val edits: Map<String, String>,
    val effects: List<Effect>,
    val createdAt: Long,
    /** open, applied, dropped */
    val status: String = "open",
    val changeId: String? = null,
    val before: Map<String, String> = emptyMap(),
    val skipped: Set<String> = emptySet(),
    val notes: List<String> = emptyList(),
    /**
     * The whole card to save with this draft when the save also changes fields outside the editable list
     * (the values a tag sets, the schedule seed). Blank for an ordinary draft, which applies [edits].
     */
    val cardAfter: String = "",
    /**
     * Round 4, A5a: the card revision (JSON) when this draft was made, so Apply compares the edited paths
     * against the latest committed state instead of writing a stale serialized whole card over it.
     */
    val baseCard: String = "",
    /** The routine record to write with this draft (a tag that moves the usual hours or the phone away), as JSON. */
    val routineAfter: String = "",
    /** Extra lines Check what this changes shows: the values a tag set and the usual-hours change. */
    val extraLines: List<String> = emptyList(),
    /** Round 4, A-D1: tag provenance ledger committed with the card and routine in the same transaction. */
    val tagLedgerAfter: String = "",
    /** Originating private editor visit, when this review was created by Who they are. */
    val editId: String = "",
    val editRevision: Long = 0L,
) {
    fun keptEdits(): Map<String, String> = edits.filterKeys { it !in skipped }
}

@Serializable
data class ConsistencyReport(
    val at: Long,
    /** 0..1: how much recent messages sound like it. */
    val voice: Double,
    /** 0..1: how much it has gone bland. */
    val flattened: Double,
    /** 0..1: how much it has drifted toward agreeing with you. */
    val agreeing: Double,
    val notes: String,
    val examples: List<String> = emptyList(),
) {
    fun worrying(c: EvolutionConfig) = voice < c.consistencyVoiceMin || flattened > c.consistencyFlatMax || agreeing > c.consistencyAgreeMax
}

@Serializable
data class EvolutionConfig(
    val startEarly: Double = 0.2,
    val startMiddle: Double = 0.55,
    val startClose: Double = 0.85,
    val earlyBelow: Double = 0.4,
    val closeFrom: Double = 0.75,
    /** Rise for a day you talked. */
    val dailyGain: Double = 0.004,
    /** Most any closeness dimension may rise in one day. */
    val maxDailyGain: Double = 0.012,
    /** Extra rise for a day something personal was shared. */
    val personalGain: Double = 0.008,
    /** Extra rise (playfulness, warmth) for a day a joke or ritual came back. */
    val sharedGain: Double = 0.006,
    val awayGraceDays: Int = 4,
    val decayPerDayAway: Double = 0.0015,
    /** Never drifts below this share of where it started. */
    val floorShare: Double = 0.7,
    val reviewEveryDays: Int = 7,
    val consistencyEveryDays: Int = 30,
    val consistencyMessages: Int = 120,
    val consistencyVoiceMin: Double = 0.6,
    val consistencyFlatMax: Double = 0.5,
    val consistencyAgreeMax: Double = 0.5,
    /** How far ahead a big change is proposed. */
    val bigLeadDays: Int = 21,
    val maxSmallPerReview: Int = 2,
    val maxBigPending: Int = 2,
    /**
     * How many big changes of its own life a year, roughly (a job change every few years, a move, a relationship
     * change, a family event). Each weekly review may propose one only when a draw at this rate says so.
     */
    val bigPerYear: Double = 1.0,
    val sharedInPrompt: Int = 3,
    val sharedTranscriptMessages: Int = 160,
    val impactMaxRecords: Int = 40,
    /** Card fields the shaping chat and the review may change. */
    val editableFields: List<String> = listOf("name", "age", "gender", "pronouns", "relationship", "stage", "userName", "city", "work",
        "home", "family", "friends", "personality", "tags", "values", "interests", "biography", "neverWords", "neverDo",
        "samples", "relationshipKind"),
    /** Categories that are off unless you turn them on in settings. */
    val breakupCategories: List<String> = listOf("breakup"),
    val moveCategories: List<String> = listOf("move"),
    val maxFieldsPerProposal: Int = 3,
)

data class DailyReport(val lines: List<String>)

/**
 * How it changes: closeness that grows from real conversation, shared history (jokes, rituals, firsts),
 * the weekly evolution review, the monthly consistency check, and the studio's shaping chat with its
 * list of knock-on effects, history and undo.
 */
class Evolution(private val engine: CompanionEngine) {
    private val store get() = engine.store
    private val clock get() = engine.clock
    private val life get() = engine.life
    private fun cfg() = engine.behaviour().evolution
    private val mutex = Mutex()

    private fun <T> get(kind: String, key: String, s: kotlinx.serialization.KSerializer<T>): T? =
        store.record(kind, key)?.let { runCatching { lenientJson.decodeFromString(s, it) }.getOrNull() }
    private fun <T> all(kind: String, s: kotlinx.serialization.KSerializer<T>): List<T> =
        store.records(kind).mapNotNull { runCatching { lenientJson.decodeFromString(s, it.second) }.getOrNull() }
    private fun <T> put(kind: String, key: String, s: kotlinx.serialization.KSerializer<T>, v: T?) =
        store.putRecord(kind, key, v?.let { lenientJson.encodeToString(s, it) })

    private fun today() = life.dateOf(clock.now())

    // ---- closeness ----

    fun startFor(stage: String): Double = when (stage.lowercase()) {
        "early" -> cfg().startEarly
        "close" -> cfg().startClose
        else -> cfg().startMiddle
    }

    fun bond(): Bond {
        val stage = engine.character().stage.ifBlank { "middle" }
        val b = get(K_STATE, "bond", Bond.serializer())
        if (b != null && b.fromStage == stage) return b
        val s = startFor(stage)
        return Bond(s, s, s, s, stage).also { saveBond(it) }
    }

    fun saveBond(b: Bond) = put(K_STATE, "bond", Bond.serializer(), b)

    /** early, middle or close, from the slow numbers. */
    fun stage(): String {
        val l = bond().level()
        return when {
            l < cfg().earlyBelow -> "early"
            l >= cfg().closeFrom -> "close"
            else -> "middle"
        }
    }

    fun registerText(): String = BondLedger(store, clock).dimensionRegister(bond())

    /** Moves the numbers for one day: up for a day you talked, more if something personal or shared came up; slowly down after days apart. */
    fun updateBond(d: LocalDate): String {
        val c = cfg()
        val b = bond()
        if (b.updatedOn >= d.toString()) return "bond already updated"
        val start = clock.at(d, java.time.LocalTime.MIDNIGHT)
        val end = clock.at(d.plusDays(1), java.time.LocalTime.MIDNIGHT)
        val msgs = store.messagesBetween(start, end).filter { it.kind != Message.KIND_NOTICE && it.kind != Message.KIND_CRISIS }
        val talked = msgs.any { it.role == Role.USER } && msgs.any { it.role == Role.COMPANION }
        val sourceMsgId = msgs.lastOrNull { it.role == Role.USER }?.id
        val ledger = BondLedger(store, clock)
        val cap = (engine.settings().maxDailyCloseness ?: c.maxDailyGain)
            .let { if (it.isFinite()) it.coerceIn(0.0, 0.05) else c.maxDailyGain.coerceIn(0.0, 0.05) }
        fun record(dimension: String, rawDelta: Double, reason: String) =
            ledger.record(localDate = d.toString(), dimension = dimension, rawDelta = rawDelta, reason = reason,
                sourceMsgId = sourceMsgId, maxDailyCap = cap)
        val floor = startFor(b.fromStage) * c.floorShare
        fun up(x: Double, by: Double) = min(1.0, x + by * (1.0 - x) * 1.5)
        val nb = if (talked) {
            val personal = store.memories().any { it.createdAt in start until end && it.source == Memory.SOURCE_CHAT && it.importance >= 4 }
            val shared = sharedThings().any { it.lastSeenOn == d.toString() && it.type != "first" }
            val g = c.dailyGain
            val familiarityDelta = up(b.familiarity, g * 1.5) - b.familiarity
            val trustDelta = up(b.trust, g + if (personal) c.personalGain else 0.0) - b.trust
            val warmthDelta = up(b.warmth, g + (if (personal) c.personalGain / 2 else 0.0) + (if (shared) c.sharedGain / 2 else 0.0)) - b.warmth
            val playfulnessDelta = up(b.playfulness, g + if (shared) c.sharedGain else 0.0) - b.playfulness
            val rise = maxOf(familiarityDelta, trustDelta, warmthDelta, playfulnessDelta)
            val scale = if (rise > cap) cap / rise else 1.0
            val af = record("familiarity", familiarityDelta * scale, "talked")
            val at = record("trust", trustDelta * scale, if (personal) "personal" else "talked")
            val aw = record("warmth", warmthDelta * scale, when { personal -> "personal"; shared -> "shared"; else -> "talked" })
            val ap = record("playfulness", playfulnessDelta * scale, if (shared) "shared" else "talked")
            b.copy(
                familiarity = b.familiarity + af,
                trust = b.trust + at,
                warmth = b.warmth + aw,
                playfulness = b.playfulness + ap,
            )
        } else {
            val lastUser = store.recentMessages(400).lastOrNull { it.role == Role.USER && it.createdAt < end }?.createdAt
            val daysApart = lastUser?.let { d.toEpochDay() - clock.zoned(it).toLocalDate().toEpochDay() } ?: 0L
            if (daysApart > c.awayGraceDays) {
                fun down(x: Double) = max(floor, x - c.decayPerDayAway)
                // Familiarity and trust hold; warmth and playfulness cool a little while you're apart.
                val aw = record("warmth", down(b.warmth) - b.warmth, "away")
                val ap = record("playfulness", down(b.playfulness) - b.playfulness, "away")
                b.copy(warmth = b.warmth + aw, playfulness = b.playfulness + ap)
            } else b
        }
        saveBond(nb.copy(updatedOn = d.toString()))
        return "closeness ${"%.2f".format(b.level())} → ${"%.2f".format(nb.level())} (${stage()})"
    }

    // ---- shared history ----

    fun sharedThings(): List<SharedThing> = all(K_SHARED, SharedThing.serializer()).sortedByDescending { it.lastSeenOn }
    fun saveShared(s: SharedThing) = put(K_SHARED, s.id, SharedThing.serializer(), s)
    fun deleteShared(id: String) = store.putRecord(K_SHARED, id, null)

    /** Looks at one day's conversation for jokes that came back, rituals and firsts. */
    suspend fun noticeShared(d: LocalDate): String {
        val start = clock.at(d, java.time.LocalTime.MIDNIGHT)
        val end = clock.at(d.plusDays(1), java.time.LocalTime.MIDNIGHT)
        val msgs = store.messagesBetween(start, end)
            .filter { it.kind != Message.KIND_NOTICE && it.kind != Message.KIND_CRISIS && it.role != Role.SYSTEM }
            .takeLast(cfg().sharedTranscriptMessages)
        if (msgs.none { it.role == Role.USER }) return "no conversation"
        val card = engine.character()
        val existing = sharedThings()
        val sys = fill(engine.behaviour().prompt("shared_history_system"), mapOf("name" to engine.name(card), "user" to engine.userName(card)))
        val user = buildString {
            appendLine("DATE: $d")
            appendLine("WHAT YOU ALREADY HAVE")
            appendLine(existing.joinToString("\n") { "- ${it.id} [${it.type}] ${it.text}" + (if (it.cue.isNotBlank()) " (cue: ${it.cue})" else "") +
                (if (it.whenText.isNotBlank()) " (when: ${it.whenText})" else "") + " last seen ${it.lastSeenOn}" }.ifBlank { "(nothing yet)" })
            appendLine()
            appendLine("THE DAY'S CHAT")
            appendLine(engine.transcript(card, msgs))
        }
        val text = engine.router.call("shared_history", listOf(ChatMessage("system", sys), ChatMessage("user", user))).text
        val o = extractJsonObject(text) ?: return "nothing read"
        var added = 0; var seen = 0
        (o["seen"] as? JsonArray)?.forEach { el ->
            val id = (el as? JsonPrimitive)?.content ?: return@forEach
            existing.firstOrNull { it.id == id }?.let { saveShared(it.copy(lastSeenOn = d.toString(), times = it.times + 1)); seen++ }
        }
        (o["new"] as? JsonArray)?.forEach { el ->
            val n = el as? JsonObject ?: return@forEach
            val type = n["type"].asText().lowercase().takeIf { it in TYPES } ?: return@forEach
            val t = n["text"].asText().trim().take(200)
            if (t.isBlank() || existing.any { Words.overlap(it.text, t) >= 0.6 }) return@forEach
            saveShared(SharedThing(life.records.newId("sh"), type, t, n["cue"].asText().take(80), n["when"].asText().take(80),
                d.toString(), d.toString()))
            added++
        }
        return "shared history: $added new, $seen came back"
    }

    /** A few shared things for the compose prompt, oldest-used first so the same one doesn't keep coming back. */
    fun sharedLines(now: Long = clock.now()): String {
        val d = life.dateOf(now)
        val items = sharedThings().filter { !it.muted && (it.type != "first" || it.times > 0) }
        if (items.isEmpty()) return ""
        return items.sortedBy { store.get(KEY_SHARED_USED + it.id) ?: "" }.take(cfg().sharedInPrompt).joinToString("\n") { s ->
            when (s.type) {
                "joke" -> "- an inside joke: ${s.text}" + if (s.cue.isNotBlank()) " (\"${s.cue}\")" else ""
                "ritual" -> "- a ritual of yours: ${s.text}" + (if (s.whenText.isNotBlank()) ", ${s.whenText}" else "") +
                    " (last ${ago(s.lastSeenOn, d)})"
                else -> "- a first: ${s.text} (${s.firstOn})"
            }
        }
    }

    /** Marks shared things that a reply used, so the variety rotation moves on. */
    fun noteSharedUse(bubbles: List<String>, now: Long) {
        val text = bubbles.joinToString(" ")
        sharedThings().filter { s -> (s.cue.isNotBlank() && text.contains(s.cue, true)) || Words.overlap(s.text, text) >= 0.5 }
            .forEach { store.put(KEY_SHARED_USED + it.id, life.dateOf(now).toString()) }
    }

    /** Rituals that were due and didn't happen, for the idea pass. */
    fun missedRituals(d: LocalDate): List<SharedThing> = sharedThings().filter {
        it.type == "ritual" && it.times >= 3 && runCatching { LocalDate.parse(it.lastSeenOn) }.getOrNull()?.let { last ->
            val gap = d.toEpochDay() - last.toEpochDay()
            gap in 2..4 && it.whenText.contains("night", true) || gap in 2..4 && it.whenText.contains("day", true) ||
                gap in 8..10 && it.whenText.contains("week", true)
        } == true
    }

    private fun ago(date: String, today: LocalDate): String {
        val d = runCatching { LocalDate.parse(date) }.getOrNull() ?: return date
        return when (val n = today.toEpochDay() - d.toEpochDay()) { 0L -> "today"; 1L -> "yesterday"; else -> "$n days ago" }
    }

    // ---- the evolution review ----

    fun proposals(): List<Proposal> = all(K_PROPOSAL, Proposal.serializer()).sortedByDescending { it.createdAt }
    fun saveProposal(p: Proposal) = put(K_PROPOSAL, p.id, Proposal.serializer(), p)
    fun pendingBig() = proposals().filter { it.size == "big" && it.status == "pending" }
    fun needingReview() = proposals().filter { it.status == ProposalCheck.REVIEW }

    /** The day to offer for a change nobody answered in time. [approve] needs a day still to come for it. */
    fun offeredStart(p: Proposal): LocalDate? = ProposalCheck.newStart(p, today(), cfg().bigLeadDays)

    private fun withBasis(p: Proposal): Proposal {
        val card = engine.character()
        return p.copy(basis = ProposalCheck.basis(p, life.timetable(), today()) { fieldOf(card, it) })
    }

    private fun problemWith(p: Proposal): String? {
        val card = engine.character()
        return ProposalCheck.problem(p, { life.timetable() }, today()) { fieldOf(card, it) }
    }

    /**
     * Holds waiting and approved changes that no longer fit their life, and stops what an approval had started.
     * [put] writes a record, so a change that causes this can take it back with its own Undo.
     */
    private fun holdStale(except: String? = null, put: (String, String, String?) -> Unit = store::putRecord) {
        for (p in proposals()) {
            if (p.id == except || p.basis == null || (p.status != "pending" && p.status != "approved")) continue
            val why = problemWith(p) ?: continue
            stopPreparing(p, put)
            put(K_PROPOSAL, p.id, lenientJson.encodeToString(Proposal.serializer(), p.copy(status = ProposalCheck.REVIEW, reviewReason = why)))
        }
    }

    /** Ends the lead-up an approval started, with its follow-ups and any unsent message about it. */
    private fun stopPreparing(p: Proposal, put: (String, String, String?) -> Unit = store::putRecord) {
        if (p.size != "big" || p.story == null) return
        val stories = life.records.storylines().filter {
            if (p.storyId.isNotBlank()) it.id == p.storyId else it.who == "self" && it.title == p.story && it.kind == p.category && it.stage == 0
        }
        val loops = engine.loops.all().filter { l -> stories.any { it.id == l.storyId } }
        stories.forEach { s ->
            put(LifeRecords.K_STORY, s.id, if (s.steps.isEmpty()) null else lenientJson.encodeToString(Storyline.serializer(), s.copy(active = false)))
        }
        loops.filter { it.state == "open" || it.state == "muted" }.forEach { l ->
            put(Loops.KIND, l.id, lenientJson.encodeToString(OpenLoop.serializer(), l.copy(state = "cancelled", closedAt = clock.now(), updatedAt = clock.now())))
        }
        if (p.status != "approved") return
        engine.outreach.pending().filter { o ->
            val words = "${o.topic} ${o.why} ${o.bubbles.joinToString(" ")}"
            loops.any { it.id == o.thread } || DayAccounts.mentions(words, p.title) || DayAccounts.mentions(words, p.story)
        }.forEach { engine.outreach.saveOpening(it.copy(status = "dropped", note = "the change it was about is on hold")) }
    }

    fun reviewDue(now: Long = clock.now()): Boolean {
        if (!engine.settings().evolution || !engine.hasCharacter()) return false
        val last = store.get(KEY_LAST_REVIEW)?.toLongOrNull() ?: return store.recentMessages(1).isNotEmpty()
        return now - last >= cfg().reviewEveryDays * 86_400_000L - 6 * 3_600_000L
    }

    /**
     * Big changes follow a base rate rather than the model's appetite: a draw seeded by the week says whether
     * this week's review may propose one. At the default rate that is about one week in fifty.
     */
    fun bigAllowedThisWeek(d: LocalDate): Boolean {
        val perYear = (engine.settings().bigChangesPerYear ?: cfg().bigPerYear).coerceIn(0.0, 365.0)
        if (perYear <= 0.0) return false
        val week = d.toEpochDay() / 7
        val p = (perYear * cfg().reviewEveryDays / 365.0).coerceAtMost(1.0)
        return kotlin.random.Random(week * 1_000_003L + 17).nextDouble() < p
    }

    private fun allowed(category: String): Boolean {
        val s = engine.settings()
        val c = category.lowercase()
        if (!s.allowBreakup && c in cfg().breakupCategories) return false
        if (!s.allowMove && c in cfg().moveCategories) return false
        return true
    }

    suspend fun review(): String = mutex.withLock {
        val now = clock.now()
        val d = today()
        val card = engine.character()
        val c = cfg()
        val s = engine.settings()
        val diaries = (1..7).mapNotNull { life.records.diary(d.minusDays(it.toLong()).toString()) }.reversed()
        val stories = life.records.storylines().filter { it.active }
        val recentChanges = proposals().filter { it.status in setOf("applied", "approved", "pending", ProposalCheck.REVIEW) }.take(12)
        val sys = fill(engine.behaviour().prompt("evolution_system"), mapOf("name" to engine.name(card), "user" to engine.userName(card)))
        val user = buildString {
            appendLine("TODAY: $d")
            appendLine("WHO ${engine.name(card).uppercase()} IS")
            appendLine(cardJson(card))
            appendLine()
            appendLine("HOW CLOSE THE TWO OF YOU ARE: ${stage()}")
            appendLine()
            appendLine("THE PAST WEEK'S DIARY")
            appendLine(diaries.joinToString("\n") { "${it.date}: ${it.told()}" }.ifBlank { "(no diary yet)" })
            appendLine()
            appendLine("ITS STORYLINES")
            appendLine(stories.joinToString("\n") { "- ${it.title} (${it.who}, ${Storyline.STAGES.getOrElse(it.stage) { "?" }})" }.ifBlank { "(none)" })
            appendLine()
            appendLine("CHANGES ALREADY MADE OR WAITING")
            appendLine(recentChanges.joinToString("\n") { "- [${it.status}] ${it.title}" + (it.startsOn?.let { d -> " on $d" } ?: "") }.ifBlank { "(none)" })
            appendLine()
            appendLine("OFF FOR NOW (never propose): " + listOfNotNull(
                if (!s.allowBreakup) "a breakup of its own relationship" else null,
                if (!s.allowMove) "moving permanently to another city" else null).joinToString("; ").ifBlank { "nothing" })
            if (bigAllowedThisWeek(d)) appendLine("Big changes start no earlier than ${d.plusDays(c.bigLeadDays.toLong())}.")
            else appendLine("No big change this week: propose none (\"big\": []). Long ordinary stretches are normal.")
            appendLine("Fields you may change: ${c.editableFields.filter { it != "stage" && it != "userName" }.joinToString(", ")}")
        }
        val text = engine.router.call("evolution", listOf(ChatMessage("system", sys), ChatMessage("user", user))).text
        val o = checkNotNull(extractJsonObject(text)) { "Couldn't read the review" }
        fun hasTitle(item: JsonObject) =
            (item["title"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.isNotBlank() == true
        val smallProposals = o.modelObjects("small", ::hasTitle)
        val bigProposals = o.modelObjects("big", ::hasTitle)
        val allowedSmall = s.allowedSmallCategories?.takeIf { it.isNotEmpty() }
        var small = 0; var big = 0; var applied = 0
        smallProposals.filter { el ->
            allowedSmall == null || el["category"].asText().lowercase().ifBlank { "other" }.take(30) in allowedSmall
        }.take(c.maxSmallPerReview).forEach { el ->
            tryProposal {
                val p = parseProposal(el, "small", now, d) ?: return@tryProposal
                if (!allowed(p.category)) return@tryProposal
                saveProposal(withBasis(p)); small++
                if (s.autoApplySmall && commitProposal(p.id) != null) applied++
            }
        }
        val room = if (bigAllowedThisWeek(d)) c.maxBigPending - pendingBig().size else 0
        bigProposals.take(max(0, room)).forEach { el ->
            tryProposal {
                val p = parseProposal(el, "big", now, d) ?: return@tryProposal
                if (!allowed(p.category)) return@tryProposal
                val earliest = d.plusDays(c.bigLeadDays.toLong())
                val starts = runCatching { LocalDate.parse(p.startsOn) }.getOrNull()?.let { if (it < earliest) earliest else it } ?: earliest
                saveProposal(withBasis(p.copy(startsOn = starts.toString()))); big++
            }
        }
        store.put(KEY_LAST_REVIEW, now.toString())
        if (applied > 0) life.replanFrom(today())
        "review: $small small ($applied applied), $big big waiting for your yes"
    }

    private fun parseProposal(o: JsonObject?, size: String, now: Long, d: LocalDate): Proposal? {
        o ?: return null
        val title = o["title"].asText().trim().take(160)
        if (title.isBlank()) return null
        val editable = cfg().editableFields.toSet() - setOf("stage", "userName")
        val proposed = (o["edits"] as? JsonObject)?.mapNotNull { (k, v) -> if (k in editable) k to v.asText().take(1500) else null }?.toMap().orEmpty()
        // The title names the one change in a weekly proposal; don't use its whole rationale as scope.
        val card = engine.character()
        val (edits, _) = EditGuard.guard(proposed.keys.associateWith { fieldOf(card, it) }, proposed,
            title, EditGuard.longFields, cfg().maxFieldsPerProposal)
        val place = (o["place"] as? JsonObject)?.let { p ->
            val pl = p["place"].asText().trim()
            val st = p["start"].asText(); val en = p["end"].asText()
            if (pl.isBlank() || runCatching { LocalDate.parse(st); LocalDate.parse(en) }.isFailure) null
            else PlaceChange(pl.take(80), st, en, p["reason"].asText().take(160))
        }
        return Proposal(life.records.newId("pr"), size, o["category"].asText().lowercase().ifBlank { "other" }.take(30), title,
            o["why"].asText().take(300), o["starts_on"].asText().takeIf { it.isNotBlank() }, edits,
            o["story"].asText().trim().takeIf { it.isNotBlank() }?.take(160), place, createdAt = now)
    }

    /**
     * Your yes to a big change: its lead-up starts now, and the change itself on its date, or on [startsOn]. False when it
     * wasn't approved: its date has passed and no other was chosen ([offeredStart] has one), or it no longer fits their life.
     */
    fun approve(id: String, startsOn: LocalDate? = null): Boolean {
        if (startsOn != null && startsOn < today()) return false
        val approved = store.transaction {
            val p = get(K_PROPOSAL, id, Proposal.serializer())
                ?.takeIf { it.status == "pending" && it.changeId == null && allowed(it.category) }
                ?: return@transaction false
            if (startsOn == null && offeredStart(p) != null) return@transaction false
            val dated = if (startsOn == null) p else ProposalCheck.startingOn(p, startsOn)
            if (problemWith(dated) != null) {
                holdStale()
                return@transaction false
            }
            val story = if (p.size == "big" && p.story != null) life.records.newId("s") else ""
            saveProposal(dated.copy(status = "approved", decidedAt = clock.now(), storyId = story))
            if (story.isNotBlank()) life.records.saveStory(Storyline(story, checkNotNull(p.story), "self", p.category, 0,
                nextStepOn = today().plusDays(3).toString()))
            true
        }
        if (approved) applyDue()
        return approved
    }

    fun decline(id: String) {
        store.transaction {
            val p = get(K_PROPOSAL, id, Proposal.serializer())
                ?.takeIf { it.status in setOf("pending", ProposalCheck.REVIEW) && it.changeId == null } ?: return@transaction
            saveProposal(p.copy(status = "declined", decidedAt = clock.now()))
        }
    }

    /**
     * Takes back a Yes or No while its message is up: the proposal waits for your answer again, the lead-up
     * story a Yes started goes, and a change it already applied is undone.
     */
    fun undoDecision(id: String): Boolean {
        val p = get(K_PROPOSAL, id, Proposal.serializer()) ?: return false
        if (p.status != "approved" && p.status != "declined" && p.status != "applied") return false
        p.changeId?.let { return undoWithResult(it).undone }
        if (p.status == "applied") return false
        val done = store.transaction {
            val cur = get(K_PROPOSAL, id, Proposal.serializer()) ?: return@transaction false
            if (cur.status != "approved" && cur.status != "declined") return@transaction false
            if (cur.status == "approved") stopPreparing(cur)
            saveProposal(cur.copy(status = if (cur.reviewReason.isBlank()) "pending" else ProposalCheck.REVIEW, decidedAt = null, storyId = ""))
            true
        }
        if (done) life.replanFrom(today())
        return done
    }

    /** Puts a change that needed review back to waiting once it fits their life again. An earlier yes doesn't carry over. */
    fun reconsider(id: String): Boolean = store.transaction {
        val p = get(K_PROPOSAL, id, Proposal.serializer())?.takeIf { it.status == ProposalCheck.REVIEW } ?: return@transaction false
        if (problemWith(p) != null) return@transaction false
        saveProposal(p.copy(status = "pending", reviewReason = "", decidedAt = null, storyId = ""))
        true
    }

    /** What the phone missed while it was off or background work wasn't allowed. Works on the phone alone, with no call. */
    fun catchUp(): Int = if (engine.settings().evolution && engine.hasCharacter()) applyDue() else 0

    /** Applies approved changes whose day has come, counting only committed changes. */
    fun applyDue(): Int {
        val day = today()
        store.transaction { holdStale() }
        val n = proposals().count { p ->
            p.status == "approved" && p.eligibleOn(day) && tryProposal { commitProposal(p.id) } != null
        }
        if (n > 0) life.replanFrom(today())
        return n
    }

    fun applyProposal(id: String): ChangeSet? {
        val cs = commitProposal(id)
        if (cs != null) life.replanFrom(today())
        return cs
    }

    private fun commitProposal(id: String): ChangeSet? = store.transaction {
        val day = today()
        val p = get(K_PROPOSAL, id, Proposal.serializer())
            ?.takeIf { it.eligibleOn(day) && allowed(it.category) } ?: return@transaction null
        if (problemWith(p) != null) {
            holdStale()
            return@transaction null
        }
        val tx = Tx("Change: ${p.title}", "evolution")
        if (p.edits.isNotEmpty()) tx.editCard(p.edits)
        p.place?.let { pl -> tx.putPlace(LocationPeriod(life.records.newId("p"), pl.place, pl.start, pl.end, pl.reason)) }
        if (p.size == "small" && p.story != null) {
            tx.putStory(Storyline(life.records.newId("s"), p.story, "self", p.category, 0, nextStepOn = day.plusDays(2).toString()))
        }
        tx.line(p.why)
        Occurrences.date(p.startsOn.orEmpty())?.takeIf { it < day }?.let { tx.line("Agreed for $it") }
        tx.commit(proposal = p.id).also { saveProposal(p.copy(status = "applied", changeId = it.id)) }
    }

    // ---- consistency ----

    fun consistencyDue(now: Long = clock.now()): Boolean {
        if (!engine.settings().evolution) return false
        val last = store.get(KEY_LAST_CONSISTENCY)?.toLongOrNull()
        val sent = store.recentMessages(cfg().consistencyMessages * 2).count { it.role == Role.COMPANION }
        if (sent < 40) return false
        return last == null || now - last >= cfg().consistencyEveryDays * 86_400_000L - 6 * 3_600_000L
    }

    fun lastConsistency(): ConsistencyReport? = get(K_STATE, "consistency", ConsistencyReport.serializer())

    suspend fun checkConsistency(): ConsistencyReport? {
        val now = clock.now()
        val card = engine.character()
        val msgs = store.recentMessages(cfg().consistencyMessages * 3)
            .filter { it.kind != Message.KIND_NOTICE && it.kind != Message.KIND_CRISIS && it.role != Role.SYSTEM && it.visibleAt(now) }
            .takeLast(cfg().consistencyMessages * 2)
        if (msgs.count { it.role == Role.COMPANION } < 10) return null
        val sys = fill(engine.behaviour().prompt("consistency_system"), mapOf("name" to engine.name(card), "user" to engine.userName(card)))
        val user = buildString {
            appendLine("WHO ${engine.name(card).uppercase()} IS")
            appendLine(cardJson(card))
            appendLine("HOW IT TEXTS")
            appendLine(engine.voiceSystem(card).substringAfter("HOW YOU TEXT").substringBefore("WHERE THE TWO").trim())
            appendLine("SAMPLE MESSAGES IN ITS VOICE")
            appendLine(card.samples.lines().filter { it.isNotBlank() }.take(20).joinToString("\n").ifBlank { "(none)" })
            appendLine()
            appendLine("RECENT CHAT")
            appendLine(engine.transcript(card, msgs))
        }
        val text = engine.router.call("consistency", listOf(ChatMessage("system", sys), ChatMessage("user", user))).text
        val o = checkNotNull(extractJsonObject(text)) { "Couldn't read the consistency report" }
        fun d(k: String) = checkNotNull((o[k] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }) {
            "Invalid $k in the consistency report"
        }.coerceIn(0.0, 1.0)
        val r = ConsistencyReport(now, d("voice"), d("flattened"), d("agreeing"), o["notes"].asText().take(600),
            (o["examples"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content?.take(200) }?.take(4).orEmpty())
        put(K_STATE, "consistency", ConsistencyReport.serializer(), r)
        store.put(KEY_LAST_CONSISTENCY, now.toString())
        return r
    }

    // ---- the daily pass ----

    /** Runs after its life each night: closeness for yesterday, shared history, due changes, and the weekly and monthly checks. */
    suspend fun daily(): DailyReport {
        val out = mutableListOf<String>()
        if (!engine.hasCharacter()) return DailyReport(listOf("no character"))
        val y = today().minusDays(1)
        suspend fun step(name: String, f: suspend () -> String) {
            try { out += f() } catch (e: CapReachedException) { throw e } catch (e: Exception) {
                e.rethrowIfCancellation()
                out += "$name failed: ${e.message}"
            }
        }
        step("shared") { if (store.get(KEY_SHARED_DONE) == y.toString()) "shared history already done" else noticeShared(y).also { store.put(KEY_SHARED_DONE, y.toString()) } }
        step("bond") { updateBond(y) }
        step("due") { "applied ${applyDue()} due change(s)" }
        if (reviewDue()) step("review") { review() }
        if (consistencyDue()) step("consistency") { checkConsistency()?.let { "consistency: voice ${"%.2f".format(it.voice)}, flat ${"%.2f".format(it.flattened)}, agreeing ${"%.2f".format(it.agreeing)}" } ?: "consistency: not enough messages" }
        store.put(KEY_LAST, "${clock.now()}|${out.joinToString("; ")}")
        return DailyReport(out)
    }

    // ---- the shaping chat ----

    fun drafts(): List<ShapingDraft> = all(K_DRAFT, ShapingDraft.serializer()).sortedByDescending { it.createdAt }
    fun draft(id: String) = get(K_DRAFT, id, ShapingDraft.serializer())
    fun saveDraft(d: ShapingDraft) = put(K_DRAFT, d.id, ShapingDraft.serializer(), d)

    /** Turns your request into exact edits, then finds and lists everything they touch. Nothing is changed yet. */
    suspend fun shape(request: String): ShapingDraft {
        val card = engine.character()
        val sys = fill(engine.behaviour().prompt("shaping_system"), mapOf("name" to engine.name(card), "user" to engine.userName(card)))
        val user = buildString {
            appendLine("THE CHARACTER NOW")
            appendLine(cardJson(card))
            appendLine("Fields you may change: ${cfg().editableFields.joinToString(", ")}")
            appendLine()
            appendLine("${engine.userName(card).uppercase()}'S REQUEST")
            appendLine(request.trim())
        }
        val text = engine.router.call("shaping", listOf(ChatMessage("system", sys), ChatMessage("user", user))).text
        val o = extractJsonObject(text) ?: throw IllegalStateException("couldn't read the proposed edit")
        val editable = cfg().editableFields.toSet()
        val proposed = (o["edits"] as? JsonObject)?.mapNotNull { (k, v) -> if (k in editable) k to v.asText().take(3000) else null }?.toMap().orEmpty()
        val before = proposed.keys.associateWith { fieldOf(card, it) }
        val (edits, notes) = EditGuard.guard(before, proposed, request, EditGuard.longFields, cfg().maxFieldsPerProposal)
        // A name can still appear elsewhere in a field after the fact it described changes.
        // Only use model hints from old sentences that the guarded edits actually changed.
        val changedSentences = edits.flatMap { (field, value) ->
            val remaining = EditGuard.sentences(value).toSet()
            EditGuard.sentences(before.getValue(field)).filterNot { it in remaining }.map { Words.tokens(it).toList() }
        }
        val extraTerms = (o["old_terms"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }
            ?.filter { term ->
                val tokens = Words.tokens(term).toList()
                tokens.isNotEmpty() && changedSentences.any { old -> old.asSequence().windowed(tokens.size).any { it == tokens } }
            }.orEmpty()
        val effects = if (edits.isEmpty()) emptyList() else impact(card, edits, extraTerms, request)
        val d = ShapingDraft(life.records.newId("sd"), request.trim(), o["summary"].asText().take(500), edits, effects, clock.now(),
            before = before.filterKeys { it in edits }, notes = notes, baseCard = undoCardJson(card).toString())
        saveDraft(d)
        return d
    }

    /**
     * The studio form's edits to its bible go through the same path as a shaping request: the records they
     * touch are found and listed as knock-on effects for you to confirm one by one. Returns an open draft
     * even when there are no effects, or null if no field changed. [whileCurrent] runs the save only while the
     * edit it was made from still stands, holding off newer edits meanwhile, and says whether it ran.
     */
    suspend fun draftFromEdits(edits: Map<String, String>, request: String = "Edited in the studio",
                               cardAfter: CharacterCard? = null, routineAfter: Routine? = null,
                               extraLines: List<String> = emptyList(), tagLedgerAfter: TagLedger? = null,
                               editId: String = "", editRevision: Long = 0L,
                               isCurrent: () -> Boolean = { true },
                               whileCurrent: (() -> Unit) -> Boolean = { save -> isCurrent().also { if (it) save() } }): ShapingDraft? {
        val card = engine.character()
        val editable = cfg().editableFields.toSet()
        val changed = edits.filter { (k, v) -> k in editable && fieldOf(card, k) != v }
        if (changed.isEmpty() && cardAfter == null && routineAfter == null && tagLedgerAfter == null) return null
        // Round 4, A-D1 (D3): a mechanical change (tags, samples, never-lists, or a structural-only save)
        // never calls the model; its consequences are the local review lines carried with the draft.
        val effects = if (changed.isEmpty() || StudioSave.isMechanical(changed.keys)) emptyList()
            else impact(card, changed, emptyList(), request)
        val d = ShapingDraft(life.records.newId("sd"), request, "", changed, effects, clock.now(),
            before = changed.keys.associateWith { fieldOf(card, it) },
            cardAfter = cardAfter?.let { lenientJson.encodeToString(CharacterCard.serializer(), it) }.orEmpty(),
            baseCard = undoCardJson(card).toString(),
            routineAfter = routineAfter?.let { lenientJson.encodeToString(Routine.serializer(), it) }.orEmpty(),
            extraLines = extraLines,
            tagLedgerAfter = tagLedgerAfter?.let { lenientJson.encodeToString(TagLedger.serializer(), it) }.orEmpty(),
            editId = editId, editRevision = editRevision)
        return d.takeIf { whileCurrent { saveDraft(d) } }
    }

    /**
     * Round 4, A-D1 (D3): compares the persisted before state with the final normalized draft (picks, notes,
     * appearance, week activities, schedule, provenance and the text fields) and returns one combined,
     * deduplicated consequence review. No-op saves skip review; mechanical edits require no model.
     */
    fun planStudioSave(
        before: CharacterCard, after: CharacterCard, options: Map<String, OptionFile> = emptyMap(),
        weekContent: WeekContent = WeekContent.EMPTY, routineChanged: Boolean = false,
        provenanceChanged: Boolean = false, tagLines: List<String> = emptyList(),
    ): StudioSavePlan = StudioSave.plan(before, after, cfg().editableFields, structuralChanges(before, after),
        options, weekContent, routineChanged, provenanceChanged, tagLines)

    fun setFieldDecision(draftId: String, field: String, accept: Boolean) {
        val d = draft(draftId)?.takeIf { it.status == "open" && field in it.edits } ?: return
        val skipped = if (accept) d.skipped - field else d.skipped + field
        if (skipped != d.skipped) saveDraft(d.copy(skipped = skipped))
    }

    suspend fun editDraftField(draftId: String, field: String, value: String): ShapingDraft? {
        val d = draft(draftId)?.takeIf { it.status == "open" && field in it.edits } ?: return null
        val updated = d.copy(edits = d.edits + (field to value), skipped = d.skipped - field)
        val effects = if (value == d.edits[field]) d.effects
        else impact(engine.character(), updated.edits, emptyList(), d.request)
        if (draft(draftId) != d) return null
        return updated.copy(effects = effects).also { saveDraft(it) }
    }

    /** Records whose words would no longer fit after [edits], found in code. */
    fun affected(card: CharacterCard, edits: Map<String, String>, extraTerms: List<String> = emptyList()): List<Triple<String, String, String>> {
        val before = lenientJson.parseToJsonElement(cardJson(card)).jsonObject
        // The words that the edit takes away: in the old value and not in the new one.
        val gone = edits.flatMap { (k, v) ->
            val old = before[k].asText()
            Words.tokens(old).toSet() - Words.tokens(v).toSet()
        }.toSet() + extraTerms.flatMap { Words.tokens(it) }
        val terms = gone.filter { it.length > 2 && it !in GENERIC }.toSet()
        if (terms.isEmpty()) return emptyList()
        fun hits(text: String) = Words.tokens(text).any { it in terms }
        val out = mutableListOf<Triple<String, String, String>>()
        store.memories().filter { hits(it.text) || hits(it.about) }.forEach { out += Triple("memory", it.id.toString(), "[${it.about}] ${it.text}") }
        life.records.diaryAll().filter { hits(it.text) }.forEach { out += Triple("diary", it.date, it.text) }
        life.records.storylines().filter { hits(it.title) || it.steps.any { s -> hits(s.text) } }
            .forEach { out += Triple("story", it.id, it.title + it.steps.takeLast(3).joinToString("") { s -> "; ${s.date}: ${s.text}" }) }
        life.records.cast().filter { hits("${it.name} ${it.relation} ${it.traits} ${it.notes}") }
            .forEach { out += Triple("cast", it.id, "${it.name} (${it.relation}): ${it.traits} ${it.notes}".trim()) }
        life.records.places().filter { hits("${it.place} ${it.reason}") }.forEach { out += Triple("place", it.id, "${it.place} ${it.start}..${it.end} ${it.reason}") }
        store.recentMessages(600).filter { it.role == Role.COMPANION && hits(it.text) }.takeLast(8)
            .forEach { out += Triple("message", it.id.toString(), "${engine.formatTime(it.deliverAt)}: ${it.text}") }
        // The routine: the blocks that name something the edit took away.
        life.records.routine()?.let { r ->
            val blocks = r.blocks.filter { hits("${it.what} ${it.where} ${it.with}") }
            if (blocks.isNotEmpty()) out += Triple("routine", "routine", "Routine blocks: " + blocks.joinToString("; ") { b ->
                "${b.days} ${b.start}-${b.end} ${b.what}" + (if (b.where.isBlank()) "" else " at ${b.where}") +
                    (if (b.with.isBlank()) "" else " with ${b.with}")
            })
        }
        // Past events: title, what happened and how it shows now.
        engine.shaping.all().filter { e ->
            hits("${e.title} ${e.whenText} ${e.whatHappened} ${e.effectNow} ${e.people.joinToString(" ")} ${e.triggers.joinToString(" ")}")
        }.forEach { e ->
            val shows = if (e.effectNow.isBlank()) "" else " (How it shows now: ${e.effectNow})"
            out += Triple("shaping", e.id, "${e.title}: ${e.whatHappened}$shows".trim())
        }
        // Sample messages: only the lines that name something the edit took away, never the whole set.
        card.samples.lines().map { it.trim() }.filter { it.isNotEmpty() && hits(it) }
            .forEach { line -> out += Triple("sample", line, line) }
        // Open loops.
        engine.loops.open().filter { hits("${it.what} ${it.dueText}") }.forEach { l ->
            out += Triple("loop", l.id, "${l.owner}: ${l.what} (${l.dueText.ifBlank { "no date" }})")
        }
        // The profile is never rewritten: an edit to a field it was drafted from marks it out of date.
        if (card.profileText.isNotBlank() && card.profileSource.isNotBlank() &&
            engine.profileOutOfDate(cardWith(edits, card))) {
            out += Triple("profile", "profile", "Profile: " + card.profileText.replace(Regex("\\s+"), " ").take(300))
        }
        return out.take(cfg().impactMaxRecords)
    }

    private suspend fun impact(card: CharacterCard, edits: Map<String, String>, extraTerms: List<String>, request: String): List<Effect> {
        val found = affected(card, edits, extraTerms)
        if (found.isEmpty()) return emptyList()
        val sys = fill(engine.behaviour().prompt("impact_system"), mapOf("name" to engine.name(card), "user" to engine.userName(card)))
        val user = buildString {
            appendLine("THE REQUEST: $request")
            appendLine("THE EDIT")
            edits.forEach { (k, v) -> appendLine("$k: was \"${lenientJson.parseToJsonElement(cardJson(card)).jsonObject[k].asText()}\", becomes \"$v\"") }
            appendLine()
            appendLine("RECORDS THAT MAY NO LONGER FIT")
            found.forEachIndexed { i, (t, _, text) -> appendLine("${i + 1}. [$t] ${text.take(400)}") }
        }
        val text = engine.router.call("impact", listOf(ChatMessage("system", sys), ChatMessage("user", user))).text
        val arr = extractJsonObject(text)?.get("effects") as? JsonArray ?: extractJsonArray(text) ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val n = (o["n"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            val (t, id, current) = found.getOrNull(n - 1) ?: return@mapNotNull null
            val opts = parseOptions(o["options"] as? JsonArray, t)
            if (opts.isEmpty()) return@mapNotNull null
            Effect(life.records.newId("ef"), t, id, current.take(400), o["what"].asText().take(300), opts)
        }
    }

    private fun parseOptions(arr: JsonArray?, target: String): List<EffectOption> {
        val okActions = when (target) {
            "message" -> setOf("own_mistake", "always_true")
            // The profile is never rewritten; it is only ever kept and marked out of date.
            "profile" -> setOf("keep")
            else -> setOf("keep", "replace", "remove")
        }
        return arr?.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val action = o["action"].asText().lowercase().takeIf { it in okActions } ?: return@mapNotNull null
            val fields = (o["fields"] as? JsonObject)?.mapNotNull { (k, v) -> if (k in CAST_FIELDS) k to v.asText().take(300) else null }?.toMap().orEmpty()
            val nt = o["new_text"].asText().take(4000)
            if (action == "replace" && nt.isBlank() && fields.isEmpty()) return@mapNotNull null
            EffectOption(o["label"].asText().ifBlank { action }.take(80), action, nt, fields)
        }?.take(4).orEmpty()
    }

    /** Sends your clarification for one effect back to the model, which offers new choices for it. */
    suspend fun clarify(draftId: String, effectId: String, clarification: String): ShapingDraft? {
        val d = draft(draftId)?.takeIf { it.status == "open" } ?: return null
        val e = d.effects.firstOrNull { it.id == effectId } ?: return null
        val card = engine.character()
        val sys = fill(engine.behaviour().prompt("impact_system"), mapOf("name" to engine.name(card), "user" to engine.userName(card)))
        val user = buildString {
            appendLine("THE REQUEST: ${d.request}")
            appendLine("THE EDIT"); d.edits.forEach { (k, v) -> appendLine("$k becomes \"$v\"") }
            appendLine()
            appendLine("RECORDS THAT MAY NO LONGER FIT")
            appendLine("1. [${e.target}] ${e.current}")
            appendLine()
            appendLine("${engine.userName(card).uppercase()} SAYS ABOUT THIS ONE: ${clarification.trim()}")
            appendLine("Offer options that follow what they said; put the one that does it exactly first.")
        }
        val text = engine.router.call("impact", listOf(ChatMessage("system", sys), ChatMessage("user", user))).text
        val arr = extractJsonObject(text)?.get("effects") as? JsonArray ?: extractJsonArray(text)
        val o = arr?.firstOrNull() as? JsonObject
        val opts = parseOptions(o?.get("options") as? JsonArray, e.target)
        val ne = if (opts.isEmpty()) e.copy(clarification = clarification) else
            e.copy(what = o?.get("what").asText().ifBlank { e.what }, options = opts, chosen = 0, clarification = clarification, confirmed = false)
        val latest = draft(draftId)?.takeIf { it.status == "open" } ?: return null
        if (latest.effects.firstOrNull { it.id == effectId } != e) return null
        val nd = latest.copy(effects = latest.effects.map { if (it.id == effectId) ne else it })
        saveDraft(nd)
        return nd
    }

    fun choose(draftId: String, effectId: String, option: Int): ShapingDraft? {
        val d = draft(draftId) ?: return null
        val nd = d.copy(effects = d.effects.map {
            if (it.id == effectId) it.copy(chosen = option.coerceIn(0, it.options.lastIndex), confirmed = true) else it
        })
        saveDraft(nd)
        return nd
    }

    /** Effects still waiting for you to confirm what happens to them. */
    fun unconfirmed(d: ShapingDraft): List<Effect> =
        if (d.keptEdits().isEmpty()) emptyList() else d.effects.filter { !it.confirmed }

    /** Drops an open draft and retires its private copy in the same transaction. */
    fun dropDraft(draftId: String, retire: (() -> Unit)? = null) {
        store.transaction {
            val d = draft(draftId) ?: return@transaction
            if (d.status == "open") {
                if (d.editId.isBlank()) saveDraft(d.copy(status = "dropped"))
                else dropEditReviews(d.editId)
                retire?.invoke()
            }
        }
    }

    /** Drops every open review belonging to one editor visit, without touching other visits. */
    fun dropEditReviews(editId: String): Int = store.transaction {
        val open = drafts().filter { it.status == "open" && it.editId == editId }
        open.forEach { saveDraft(it.copy(status = "dropped")) }
        open.size
    }

    /**
     * Applies the edit and every chosen resolution together, as one change you can undo.
     * [retire] is synchronous store work for the private editor copy; it commits or rolls back with
     * the History entry and the draft's applied status. The draft ID and its change ID make an exact
     * retry return the original change instead of publishing it again.
     */
    fun applyDraft(draftId: String, retire: (() -> Unit)? = null): ChangeSet? {
        val result = store.transaction { applyDraftInTransaction(draftId, retire) }
        if (result.published) life.replanFrom(today())
        return result.change
    }

    private data class DraftApplication(val change: ChangeSet?, val published: Boolean)

    private fun applyDraftInTransaction(draftId: String, retire: (() -> Unit)?): DraftApplication {
        val existing = draft(draftId) ?: return DraftApplication(null, false)
        if (existing.status == "applied") {
            val changeId = existing.changeId ?: return DraftApplication(null, false)
            val change = get(K_CHANGE, changeId, ChangeSet.serializer()) ?: return DraftApplication(null, false)
            // A replay only reads the committed outcome; it must not clear a newer editor visit.
            return DraftApplication(change, false)
        }
        val d = existing.takeIf { it.status == "open" } ?: return DraftApplication(null, false)
        val edits = d.keptEdits()
        if (edits.isEmpty() && d.cardAfter.isBlank()) {
            saveDraft(d.copy(status = "dropped"))
            if (d.editId.isNotBlank()) dropEditReviews(d.editId)
            retire?.invoke()
            return DraftApplication(null, false)
        }
        // Effects don't record their originating fields, so keep the existing confirmations.
        if (unconfirmed(d).isNotEmpty()) return DraftApplication(null, false)
        val card = engine.character()
        // Round 4, A5a: compare again against the latest committed state; a changed path needs review again.
        if (conflictsFor(d, card).isNotEmpty()) return DraftApplication(null, false)
        val tx = Tx("Studio: ${d.summary.ifBlank { d.request }.take(120)}", "shaping")
        // A draft from a tag pick carries the whole card and the routine it moves; an ordinary one applies its
        // edits. A whole-card draft writes only the paths that differ from its base revision onto the current
        // card, so unrelated manual edits survive and a stale serialized card is never applied.
        val whole = decodeCard(d.cardAfter)
        if (whole != null) {
            val base = decodeCard(d.baseCard)
            if (base != null) tx.setCard(applyProposedCard(card, base, whole, d)) else tx.setCard(whole)
        } else tx.editCard(edits)
        if (d.routineAfter.isNotBlank()) {
            runCatching { lenientJson.decodeFromString(Routine.serializer(), d.routineAfter) }.getOrNull()?.let { tx.putRoutine(it) }
        }
        if (d.tagLedgerAfter.isNotBlank()) {
            runCatching { lenientJson.decodeFromString(TagLedger.serializer(), d.tagLedgerAfter) }.getOrNull()?.let { tx.putTagLedger(it) }
        }
        d.extraLines.forEach { tx.line(it) }
        for (e in d.effects) {
            val opt = e.options.getOrNull(e.chosen) ?: continue
            when (opt.action) {
                "keep", "always_true" -> Unit
                "remove" -> when (e.target) {
                    "memory" -> e.targetId.toLongOrNull()?.let { tx.deleteMemory(it) }
                    "diary" -> tx.putRecord(LifeRecords.K_DIARY, e.targetId, null)
                    "story" -> tx.putRecord(LifeRecords.K_STORY, e.targetId, null)
                    "cast" -> life.records.peopleBook(engine.character()).let { b ->
                        if (b.cast.any { it.id == e.targetId }) tx.putPeople(b, People.removeOne(b, e.targetId, peopleIds()))
                    }
                    "place" -> tx.putRecord(LifeRecords.K_PLACE, e.targetId, null)
                    "routine" -> tx.putRoutine(null)
                    "shaping" -> tx.putRecord(ShapingEvents.KIND, e.targetId, null)
                    "sample" -> tx.editSamples { lines -> lines.filterNot { it == e.targetId } }
                    "loop" -> tx.cancelLoop(e.targetId)
                }
                "replace" -> when (e.target) {
                    "memory" -> e.targetId.toLongOrNull()?.let { tx.updateMemory(it, opt.newText) }
                    "diary" -> tx.putRecord(LifeRecords.K_DIARY, e.targetId,
                        lenientJson.encodeToString(DiaryEntry.serializer(), (life.records.diary(e.targetId) ?: DiaryEntry(e.targetId, "")).copy(text = opt.newText)))
                    "story" -> life.records.storylines().firstOrNull { it.id == e.targetId }?.let {
                        tx.putStory(it.copy(title = opt.newText.ifBlank { it.title }))
                    }
                    "cast" -> life.records.cast().firstOrNull { it.id == e.targetId }?.let { c ->
                        val f = opt.fields
                        tx.putRecord(LifeRecords.K_CAST, c.id, lenientJson.encodeToString(CastMember.serializer(), c.copy(
                            name = f["name"] ?: c.name, relation = f["relation"] ?: c.relation,
                            traits = f["traits"] ?: c.traits, notes = f["notes"] ?: opt.newText.ifBlank { c.notes })))
                    }
                    "place" -> life.records.places().firstOrNull { it.id == e.targetId }?.let {
                        tx.putPlace(it.copy(place = opt.newText.ifBlank { it.place }))
                    }
                    "routine" -> parseRoutine(opt.newText)?.let { tx.putRoutine(it) }
                    "shaping" -> tx.editShaping(e.targetId, opt.newText)
                    "sample" -> tx.editSamples { lines -> lines.map { if (it == e.targetId) opt.newText.trim() else it } }
                    "loop" -> tx.rewriteLoop(e.targetId, opt.newText)
                }
                "own_mistake" -> tx.addMemory(Memory(kind = Memory.KIND_FACT, about = engine.name(card),
                    text = "I once told ${engine.userName(card)} something that wasn't right: \"${e.current.substringAfter(": ").take(160)}\". " +
                        "The truth is what my life says now. If it comes up, I own the mix-up lightly.",
                    importance = 3, createdAt = clock.now(), source = Memory.SOURCE_YOU))
            }
            if (e.clarification.isNotBlank()) tx.line("You said about \"${e.what.take(60)}\": ${e.clarification}")
        }
        val cs = tx.commit()
        saveDraft(d.copy(status = "applied", changeId = cs.id))
        // The edit is settled: its other open reviews hold earlier versions of the same words.
        if (d.editId.isNotBlank()) dropEditReviews(d.editId)
        retire?.invoke()
        return DraftApplication(cs, true)
    }

    private fun decodeCard(json: String): CharacterCard? =
        json.takeIf { it.isNotBlank() }?.let {
            runCatching { lenientJson.decodeFromString(CharacterCard.serializer(), it) }.getOrNull()
        }

    /**
     * The fields one draft would write, as JSON values, honouring skipped and edited fields. For a whole-card
     * draft only the paths that differ from its base revision are included.
     */
    private fun proposedValues(d: ShapingDraft, base: CharacterCard, after: CharacterCard): Map<String, JsonElement> {
        val baseJson = undoCardJson(base)
        val afterJson = undoCardJson(after)
        val out = linkedMapOf<String, JsonElement>()
        for (k in baseJson.keys + afterJson.keys) {
            if (k in cfg().editableFields && k in d.edits) {
                if (k in d.skipped) continue
                val kept = d.keptEdits()[k]
                if (kept != null) {
                    if (kept != fieldOf(base, k)) out[k] = JsonPrimitive(kept)
                    continue
                }
            }
            val next = afterJson[k] ?: continue
            if (baseJson[k] != next) out[k] = next
        }
        return out
    }

    /** Round 4, A5a: paths that changed since this draft was made, with the saved and proposed values. */
    fun draftConflicts(draftId: String): List<DraftConflict> =
        draft(draftId)?.takeIf { it.status == "open" }?.let { conflictsFor(it, engine.character()) }.orEmpty()

    private fun conflictsFor(d: ShapingDraft, card: CharacterCard): List<DraftConflict> {
        val out = mutableListOf<DraftConflict>()
        val whole = decodeCard(d.cardAfter)
        if (whole != null) {
            val base = decodeCard(d.baseCard) ?: return emptyList()
            val curJson = undoCardJson(card)
            val baseJson = undoCardJson(base)
            for ((k, proposed) in proposedValues(d, base, whole)) {
                val saved = curJson[k].asText()
                val baseText = baseJson[k].asText()
                // A field already set to the proposed value is a true no-op: no invalidation, no conflict.
                if (saved != baseText && saved != proposed.asText()) out += DraftConflict(k, saved, proposed.asText())
            }
            return out
        }
        for ((field, proposed) in d.keptEdits()) {
            val base = d.before[field] ?: continue
            val saved = fieldOf(card, field)
            if (saved != base && saved != proposed) out += DraftConflict(field, saved, proposed)
        }
        return out
    }

    /** [current] with only the draft's proposed paths applied, so unrelated manual changes survive. */
    private fun applyProposedCard(current: CharacterCard, base: CharacterCard, after: CharacterCard, d: ShapingDraft): CharacterCard {
        val json = undoCardJson(current).toMutableMap()
        for ((k, v) in proposedValues(d, base, after)) json[k] = v
        return lenientJson.decodeFromString(CharacterCard.serializer(), JsonObject(json).toString())
    }

    private fun mutateCard(card: CharacterCard, change: (MutableMap<String, JsonElement>) -> Unit): CharacterCard {
        val m = undoCardJson(card).toMutableMap()
        change(m)
        return lenientJson.decodeFromString(CharacterCard.serializer(), JsonObject(m).toString())
    }

    /**
     * After a conflict, choose again on one path: keep the proposed value (rebase the draft's base to the
     * saved card so it can apply), or use the saved value (drop that path from the draft).
     */
    fun rebaseDraftField(draftId: String, field: String, keepProposed: Boolean): ShapingDraft? {
        val d = draft(draftId)?.takeIf { it.status == "open" } ?: return null
        val card = engine.character()
        val saved = fieldOf(card, field)
        val whole = decodeCard(d.cardAfter)
        val updated = if (whole != null) {
            val base = decodeCard(d.baseCard) ?: return null
            val curJson = undoCardJson(card)
            val newBase = mutateCard(base) { it[field] = curJson.getValue(field) }
            val newAfter = if (keepProposed) whole else mutateCard(whole) { it[field] = curJson.getValue(field) }
            d.copy(baseCard = undoCardJson(newBase).toString(), cardAfter = undoCardJson(newAfter).toString(),
                skipped = if (keepProposed) d.skipped - field else d.skipped + field)
        } else d.copy(
            before = d.before + (field to saved),
            edits = if (keepProposed) d.edits else d.edits - field,
            skipped = if (keepProposed) d.skipped - field else d.skipped + field,
        )
        saveDraft(updated)
        return updated
    }

    /** A routine rewritten by the model, as a JSON array of blocks; null when nothing usable came back. */
    private fun parseRoutine(text: String): Routine? {
        val arr = (runCatching { lenientJson.parseToJsonElement(text.trim()) }.getOrNull() as? JsonArray)
            ?: extractJsonArray(text) ?: return null
        val blocks = arr.mapNotNull { el ->
            val b = el as? JsonObject ?: return@mapNotNull null
            fun s(k: String) = (b[k] as? JsonPrimitive)?.content?.trim().orEmpty()
            val start = s("start"); val end = s("end"); val what = s("what")
            if (end.isBlank() || what.isBlank()) return@mapNotNull null
            RoutineBlock(days = s("days").ifBlank { "Mon,Tue,Wed,Thu,Fri,Sat,Sun" }, start = start, end = end, what = what,
                where = s("where"), with = s("with"), phone = s("phone").ifBlank { "nearby" }, kind = s("kind"),
                chance = ((b["chance"] as? JsonPrimitive)?.doubleOrNull ?: 1.0).coerceIn(0.05, 1.0))
        }
        return if (blocks.isEmpty()) null else Occurrences.carryOver(life.records.routine(), Routine(blocks), today())
    }

    /** The character as it would be with [edits], without saving it: what the sandbox writes as. */
    fun cardWith(edits: Map<String, String>, card: CharacterCard = engine.character()): CharacterCard {
        val full = lenientJson.parseToJsonElement(lenientJson.encodeToString(CharacterCard.serializer(), card)).jsonObject.toMutableMap()
        edits.forEach { (k, v) -> if (k in cfg().editableFields) full[k] = JsonPrimitive(v) }
        return lenientJson.decodeFromString(CharacterCard.serializer(), JsonObject(full).toString())
    }

    // ---- history and undo ----

    fun history(): List<ChangeSet> = all(K_CHANGE, ChangeSet.serializer()).sortedByDescending { it.at }

    fun fieldHistory(field: String, current: CharacterCard = engine.character(), limit: Int = 3): List<FieldValue> =
        collectFieldHistory(listOf(field), current, limit)[field].orEmpty()

    fun fieldHistoryAll(current: CharacterCard = engine.character(), limit: Int = 3): Map<String, List<FieldValue>> =
        collectFieldHistory(cfg().editableFields, current, limit)

    private fun collectFieldHistory(fields: List<String>, current: CharacterCard, limit: Int): Map<String, List<FieldValue>> {
        if (limit <= 0 || fields.isEmpty()) return emptyMap()
        val currentValues = fields.associateWith { fieldOf(current, it).trim() }
        val found = mutableMapOf<String, MutableList<FieldValue>>()
        var remaining = currentValues.size
        for (change in history()) {
            if (change.undone) continue
            val patch = change.cardPatch
            val before = if (patch == null) legacyCardBefore(change) ?: continue else null
            for ((field, currentValue) in currentValues) {
                val values = found[field]
                if (values != null && values.size >= limit) continue
                // Older changes to the never list show under Things they don't do.
                val value = if (patch != null) (patch.before[field] ?: (if (field == "neverDo") patch.before["neverList"] else null) ?: continue).asText()
                else fieldOf(checkNotNull(before), field)
                val trimmed = value.trim()
                if (trimmed.isEmpty() || trimmed == currentValue || values?.any { it.value.trim() == trimmed } == true) continue
                val versions = values ?: mutableListOf<FieldValue>().also { found[field] = it }
                versions += FieldValue(value, change.at, change.source)
                if (versions.size == limit) remaining--
            }
            if (remaining == 0) break
        }
        return found
    }

    fun undo(changeId: String): Boolean = undoWithResult(changeId).undone

    /**
     * Part of the version 2 data move: pending proposals and open shaping drafts that edit the old never list edit
     * Things they don't do instead, and edits to the removed "Use in replies" switch are dropped, because [cardWith]
     * ignores any field outside the editable list and the change would otherwise vanish on approval.
     */
    internal fun migrateEdits() {
        proposals().filter { it.status == "pending" || it.status == "approved" }.forEach { p ->
            val edits = CardMigration.migrateEdits(p.edits)
            if (edits != p.edits) saveProposal(p.copy(edits = edits))
        }
        drafts().filter { it.status == "open" }.forEach { d ->
            val edits = CardMigration.migrateEdits(d.edits)
            if (edits != d.edits) saveDraft(d.copy(edits = edits, before = CardMigration.migrateEdits(d.before),
                skipped = d.skipped.map { if (it == "neverList") "neverDo" else it }.filter { it != "profileInReplies" }.toSet()))
        }
    }

    /** Reports the card fields, records and memories left alone because they changed after this edit. */
    fun undoWithResult(changeId: String): UndoResult = undoWithResult(changeId, emptyMap())

    /** [assign] answers the loose facts of [separationForUndo]. */
    fun undoWithResult(changeId: String, assign: Map<String, String>): UndoResult {
        val result = store.transaction { undoInTransaction(changeId, assign) }
        if (result.undone) life.replanFrom(today())
        return result
    }

    /**
     * Later changes that undoing [changeId] would roll back too, because they wrote the same record or
     * memory and it still holds what [changeId] left. Anything changed again since is left alone by Undo
     * (reported in [UndoResult.skippedFields]).
     */
    fun undoAlsoUndoes(changeId: String): List<ChangeSet> {
        val all = history()
        val cs = all.firstOrNull { it.id == changeId && !it.undone } ?: return emptyList()
        if (joinsMadeBy(cs).isNotEmpty()) return emptyList()
        val records = cs.records.filter { stillAsLeft(cs, it) }.map { it.kind to it.key }.toSet()
        val memories = (cs.memoriesBefore.map { it.id } + cs.memoriesAdded).filter { memoryStillAsLeft(cs, it) }.toSet()
        if (records.isEmpty() && memories.isEmpty()) return emptyList()
        return all.filter { it.id != cs.id && !it.undone && it.at >= cs.at }
            .filter { later ->
                later.records.any { rec -> (rec.kind to rec.key) in records } ||
                    (later.memoriesBefore.map { it.id } + later.memoriesAdded).any { it in memories }
            }
    }

    private fun legacyCardBefore(cs: ChangeSet): CharacterCard? = cs.cardBefore?.let {
        runCatching { lenientJson.decodeFromString(CharacterCard.serializer(), it) }.getOrNull()
    }

    /** Round 4, A8: a change id for a link return and its one History entry. */
    fun nextChangeId(): String = life.records.newId("cs")

    /** Inside the return's own transaction: stores the one "From Companion 2" History entry. */
    fun recordLinkChange(change: ChangeSet) = store.transaction {
        put(K_CHANGE, change.id, ChangeSet.serializer(), change)
        holdStale()
    }

    /** Later recorded writes to one card field, ordered by their captured versions when available. */
    private fun laterCardChanges(all: List<ChangeSet>, cs: ChangeSet, field: String): List<ChangeSet> {
        val targetVersion = cs.cardPatch?.afterVersions?.get(field)
        return all.filter { later ->
            if (later.id == cs.id) return@filter false
            val laterPatch = later.cardPatch ?: return@filter false
            if (field !in laterPatch.fields) return@filter false
            val laterVersion = laterPatch.afterVersions[field]
            if (targetVersion != null && laterVersion != null) laterVersion > targetVersion
            else later.at >= cs.at
        }
    }

    private fun recordContent(kind: String, json: String?): JsonObject? = json
        ?.let { runCatching { lenientJson.parseToJsonElement(it).jsonObject }.getOrNull() }
        ?.let { o -> JsonObject(o.filterKeys { it !in RECORD_BOOKKEEPING.getValue(kind) }) }

    private fun sameRecord(kind: String, a: String?, b: String?): Boolean =
        a == b || (kind in RECORD_BOOKKEEPING && recordContent(kind, a).let { it != null && it == recordContent(kind, b) })

    /** True while the record still holds what [cs] wrote, or when an older change didn't keep that. */
    private fun stillAsLeft(cs: ChangeSet, snap: RecordSnap): Boolean {
        val after = cs.recordsAfter.firstOrNull { it.kind == snap.kind && it.key == snap.key } ?: return true
        return sameRecord(snap.kind, store.record(snap.kind, snap.key), after.json)
    }

    /** Puts a record back, keeping what the app itself noted on it since. */
    private fun restoreRecord(snap: RecordSnap) {
        val noted = RECORD_BOOKKEEPING[snap.kind]
        val current = store.record(snap.kind, snap.key)
        val kept = if (noted == null || current == null || snap.json == null) emptyMap() else runCatching {
            lenientJson.parseToJsonElement(current).jsonObject.filterKeys { it in noted }
        }.getOrDefault(emptyMap())
        val json = if (kept.isEmpty()) snap.json else runCatching {
            JsonObject(lenientJson.parseToJsonElement(checkNotNull(snap.json)).jsonObject + kept).toString()
        }.getOrDefault(snap.json)
        store.putRecord(snap.kind, snap.key, json)
    }

    /** The user's own edits plus being confirmed again; being recalled or fading doesn't count as a change. */
    private fun memoryState(id: Long): LinkUndoMemory = LinkUndoMemory(id,
        store.memory(id)?.let { LinkReturn.memorySignature(it) + "\u001f${it.mentions}\u001f${it.updatedAt}" }.orEmpty(),
        LinkReturn.memoryVersion(store, id))

    private fun memoryStillAsLeft(cs: ChangeSet, id: Long): Boolean =
        cs.memoriesAfter.firstOrNull { it.id == id }?.let { it == memoryState(id) } ?: true

    private fun restoreMemory(m: MemorySnap) {
        val existing = store.memory(m.id)
        if (existing != null) store.updateMemory(existing.copy(text = m.text, about = m.about, kind = m.kind, importance = m.importance,
            updatedAt = m.updatedAt ?: existing.updatedAt, embedding = null, embedModel = null))
        // The same id, so undoing an earlier change can still find it.
        else store.restoreMemory(Memory(id = m.id, kind = m.kind, about = m.about, text = m.text, importance = m.importance,
            strength = m.strength, mentions = m.mentions, createdAt = m.createdAt, updatedAt = m.updatedAt ?: m.createdAt,
            eventAt = m.eventAt, sourceIds = m.sourceIds, source = m.source, pinned = m.pinned, neverForget = m.neverForget,
            protected = m.protected, derivedFrom = m.derivedFrom))
    }

    private fun undoInTransaction(changeId: String, assign: Map<String, String>): UndoResult {
        val cs = get(K_CHANGE, changeId, ChangeSet.serializer())?.takeUnless { it.undone } ?: return UndoResult(false)
        if (cs.linkUndo != null) return undoLinkInTransaction(cs)
        // Undoing a join is separating again, so what was added since goes to whoever it is about.
        val madeJoins = joinsMadeBy(cs).map { it.id }
        if (madeJoins.isNotEmpty()) {
            // Joined on to someone else since, or already separated: there is nothing left that this alone would undo.
            if (life.records.joins().none { it.id == madeJoins.first() && it.active } || engine.storedCardUnreadable())
                return UndoResult(false, setOf(LifeRecords.K_JOIN))
            for (id in madeJoins) {
                val before = peopleBook()
                if (before.joins.none { it.id == id && it.active }) continue
                val members = before.joins.first { it.id == id }.members
                val after = People.separate(before, id, peopleIds(), assign.filterValues { it in members })
                peopleWrites(before, after).forEach { store.putRecord(it.kind, it.key, it.json) }
                val card = checkNotNull(mergedEntries(before, after, before.card))
                if (card != before.card) engine.saveCharacter(card)
                withdrawOpenings(before, listOf(id))
            }
        }
        val linkedProposals = proposals().filter { it.changeId == cs.id }
        val before = if (cs.cardPatch == null) legacyCardBefore(cs) else null
        var skipped = emptySet<String>()
        if ((cs.cardPatch != null || before != null) && engine.storedCardUnreadable()) {
            // The stored card can't be read, so character() is a blank: restoring onto it would write a near-blank
            // card over the real one. Leave the card alone (as saveCharacter does) and report its fields as skipped.
            skipped = cs.cardPatch?.fields ?: setOf("the companion")
        } else if (cs.cardPatch != null || before != null) {
            val currentCard = engine.character()
            val current = undoCardJson(currentCard)
            val patch = cs.cardPatch ?: legacyCardPatch(
                undoCardJson(checkNotNull(before)), current, cs.lines,
                linkedProposals.firstOrNull()?.edits ?: drafts().firstOrNull { it.changeId == cs.id }?.keptEdits(),
            )
            val all = history()
            val allowVersionDrift = patch.fields.filter { field ->
                if (!patch.afterVersions.containsKey(field)) return@filter false
                val later = laterCardChanges(all, cs, field)
                later.isNotEmpty() && later.all { it.undone }
            }.toSet()
            val (restored, conflicts) = patch.restore(current, { LinkState.fieldVersion(store, it) }, allowVersionDrift)
            skipped = conflicts
            if (restored != current) {
                WeekEdit.reserveIds(store, currentCard)
                ProfileDetails.reserveIds(store, currentCard)
                BondHistory.reserveIds(store, currentCard)
                Homes.reserveIds(store, currentCard)
                Interests.reserveIds(store, currentCard)
                var restoredCard = lenientJson.decodeFromString(CharacterCard.serializer(), restored.toString())
                // Without saved homes the city is the first home's again, even if a move has taken effect since.
                if (restoredCard.homes.isEmpty() && currentCard.homes.isNotEmpty() && "city" !in patch.fields)
                    restoredCard = restoredCard.copy(city = currentCard.homes.first().city)
                store.put(CompanionEngine.KEY_CHARACTER, if (restoredCard.city == restored["city"].asText()) restored.toString()
                    else JsonObject(restored + ("city" to JsonPrimitive(restoredCard.city))).toString())
                if (restoredCard.neverWords != currentCard.neverWords || restoredCard.neverCallMe != currentCard.neverCallMe) {
                    engine.reviseUnshown(restoredCard)
                }
                LinkState.onCardSaved(store, currentCard, restoredCard, engine.behaviour().tags.tags)
            }
        }
        val kept = mutableSetOf<String>()
        val timetable = if (cs.timetable) life.timetable() else null
        val planned = if (cs.records.none { it.kind == LifeRecords.K_PLACE }) emptyList()
            else store.records(LifeRecords.K_PLAN).mapNotNull { Occurrences.date(it.first) }.map { it to life.awayOn(it) }
        // Hours without their activity would make no sense, so a week changed since keeps the rest as well.
        val leaveTimetable = cs.timetable && "week" in skipped
        cs.records.reversed().filterNot { it.kind == LifeRecords.K_JOIN && it.key in madeJoins }.forEach {
            if (leaveTimetable) kept += it.kind
            else if (stillAsLeft(cs, it)) restoreRecord(it)
            else if (cs.timetable && it.kind == LifeRecords.K_ROUTINE) { if (!mergeRoutine(cs, it)) kept += it.kind }
            else if (!sameRecord(it.kind, store.record(it.kind, it.key), it.json)) kept += it.kind
        }
        if (cs.tagLedgerChanged) {
            val ledger = store.get(TagEffects.KEY_LEDGER)
            if (cs.tagLedgerAfter == null || ledger == cs.tagLedgerAfter) store.put(TagEffects.KEY_LEDGER, cs.tagLedgerBefore)
            else if (ledger != cs.tagLedgerBefore) kept += HistoryText.TAG_LEDGER
        }
        if (cs.linksBefore != null && "week" !in skipped) {
            val links = WeekLinks.read(store)
            if (links == cs.linksAfter) WeekLinks.write(store, cs.linksBefore)
            else if (cs.timetable && cs.linksAfter != null) WeekLinks.write(store, mergeLinks(cs.linksBefore, cs.linksAfter, links))
            else if (links != cs.linksBefore) kept += HistoryText.WEEK_LINKS
        }
        val (removable, changedSince) = cs.memoriesAdded.partition { memoryStillAsLeft(cs, it) }
        store.deleteMemories(removable)
        if (changedSince.any { store.memory(it) != null }) kept += HistoryText.MEMORY
        cs.memoriesBefore.forEach { if (memoryStillAsLeft(cs, it.id)) restoreMemory(it) else kept += HistoryText.MEMORY }
        planned.filter { (d, was) -> life.awayOn(d) != was }.forEach { store.putRecord(LifeRecords.K_PLAN, it.first.toString(), null) }
        if (timetable != null) changedDays(timetable, life.timetable()).forEach { store.putRecord(LifeRecords.K_PLAN, it.toString(), null) }
        put(K_CHANGE, cs.id, ChangeSet.serializer(), cs.copy(undone = true))
        linkedProposals.forEach { p ->
            stopPreparing(p)
            saveProposal(p.copy(status = "undone"))
        }
        holdStale()
        return UndoResult(true, skipped + kept)
    }

    /** Puts back only the blocks this change touched. False when one of them has changed again since. */
    private fun mergeRoutine(cs: ChangeSet, snap: RecordSnap): Boolean {
        fun read(json: String?) = json?.let { runCatching { lenientJson.decodeFromString(Routine.serializer(), it) }.getOrNull() }
        // A routine saved without IDs was given them, in order, when the change was made.
        val before = read(snap.json)?.let { WeekRoutine.ensureIds(it) } ?: return false
        val after = read(cs.recordsAfter.firstOrNull { it.kind == snap.kind && it.key == snap.key }?.json) ?: return false
        val now = life.records.routine() ?: return false
        fun Routine.by() = blocks.associateBy { it.id }
        val was = before.by(); val left = after.by(); val current = now.by()
        val touched = (was.keys + left.keys).filter { was[it] != left[it] }
        val mine = touched.filter { current[it] == left[it] }.toSet()
        val blocks = now.blocks.mapNotNull { if (it.id in mine) was[it.id] else it } +
            mine.filter { it !in current }.mapNotNull { was[it] }
        life.records.saveRoutine(now.copy(blocks = blocks))
        return mine.size == touched.size
    }

    private fun mergeLinks(before: WeekLinks, after: WeekLinks, now: WeekLinks): WeekLinks {
        val added = after.links - before.links.toSet()
        val removed = before.links - after.links.toSet()
        val links = now.links - added.toSet()
        val modes = now.modes.toMutableMap()
        (before.modes.keys + after.modes.keys).filter { before.modes[it] != after.modes[it] && now.modes[it] == after.modes[it] }
            .forEach { id -> before.modes[id]?.let { modes[id] = it } ?: modes.remove(id) }
        return WeekLinks(links + removed.filter { r -> links.none { it.blockKey == r.blockKey } }, modes)
    }

    /**
     * Round 4, A8.2: conditional Undo for a return from Companion 2. It is not a database rewind: each
     * scalar restores only while its leaf still holds the approved after-value and version; each added
     * memory, About us note and supplemental detail is removed only while it is still unchanged. A
     * later edit, pin, reassignment or deliberate removal survives and is reported by name and reason.
     */
    private fun undoLinkInTransaction(cs: ChangeSet): UndoResult {
        val undo = cs.linkUndo ?: return UndoResult(false)
        val skippedFields = mutableSetOf<String>()
        val skippedItems = mutableListOf<String>()
        val original = engine.character()
        val cardReadable = !engine.storedCardUnreadable()
        var card = original

        if (cardReadable) {
            for (f in undo.fields) {
                val current = LinkReturn.rawFieldValue(card, f.field)
                if (current != f.after) {
                    skippedFields += f.field
                    skippedItems += "${f.field}: already changed"
                } else if (LinkState.fieldVersion(store, f.field) != f.afterVersion) {
                    skippedFields += f.field
                    skippedItems += "${f.field}: changed since"
                } else {
                    card = LinkReturn.withRawField(card, f.field, f.before)
                }
            }
        } else {
            undo.fields.forEach { skippedFields += it.field }
            if (undo.fields.isNotEmpty()) skippedItems += "the companion: couldn't be read"
        }
        if (cardReadable) {
            for (d in undo.details) {
                val entryId = "supp_${d.topic}_${d.id}"
                val found = card.additionalDetails[d.topic].orEmpty().firstOrNull { it.id == d.id }
                val entry = if (found == null) card.profileEntries.firstOrNull { it.id == entryId } else null
                when {
                    found == null && entry == null ->
                        skippedItems += "Additional ${d.topic} detail: already removed"
                    found != null -> if (found.text != d.afterText || found.version != d.afterVersion) {
                        skippedItems += "Additional ${d.topic} detail: changed"
                    } else {
                        card = SupplementalDetails.remove(card, d.topic, d.id)
                    }
                    entry != null -> if (entry.text != d.afterText || entry.version != d.afterVersion) {
                        skippedItems += "Additional ${d.topic} detail: changed"
                    } else {
                        card = card.copy(profileEntries = card.profileEntries.filterNot { it.id == entryId })
                    }
                }
            }
        } else if (undo.details.isNotEmpty()) {
            skippedItems += "additional details: couldn't be read"
        }
        if (card != original) {
            if (!engine.saveCharacter(card)) return UndoResult(false)
        }

        for (rec in undo.memories) {
            val m = store.memory(rec.id)
            when {
                m == null -> skippedItems += "Memory: already removed"
                LinkReturn.memorySignature(m) != rec.afterSignature || LinkReturn.memoryVersion(store, rec.id) != rec.afterVersion ->
                    skippedItems += "Memory: changed"
                else -> store.deleteMemories(listOf(rec.id))
            }
        }
        for (rec in undo.notes) {
            val note = UsNotes.get(store, rec.id)
            when {
                note == null -> skippedItems += "About us note: already removed"
                note.text != rec.afterText || note.version != rec.afterVersion -> skippedItems += "About us note: changed"
                else -> UsNotes.remove(store, rec.id)
            }
        }
        put(K_CHANGE, cs.id, ChangeSet.serializer(), cs.copy(undone = true))
        return UndoResult(true, skippedFields, skippedItems)
    }

    /** A change to the studio made by hand, recorded so it can be undone like any other. */
    /** The fields of who it is (its bible) that differ between two cards, as edits. */
    fun bibleEdits(before: CharacterCard, after: CharacterCard): Map<String, String> {
        val a = lenientJson.parseToJsonElement(cardJson(before)).jsonObject
        val b = lenientJson.parseToJsonElement(cardJson(after)).jsonObject
        return cfg().editableFields.filter { it != "stage" && a[it].asText() != b[it].asText() }.associateWith { b[it].asText() }
    }

    /** [card] with its bible fields taken from [from]: everything else (voice, routine, stage) stays. */
    fun withBible(card: CharacterCard, from: CharacterCard): CharacterCard {
        val edits = bibleEdits(card, from)
        return if (edits.isEmpty()) card else cardWith(edits, card)
    }

    /**
     * Round 4, A5a: structural differences that are not configured text fields (picks, their frequency and
     * provenance, the typed week, the schedule seed, appearance and the profile). [bibleEdits] stays the
     * editable text fields only and can be empty while these changed; History/Undo still records one item.
     */
    fun structuralChanges(before: CharacterCard, after: CharacterCard): List<String> = buildList {
        if (before.picks != after.picks) add("picks changed")
        if (before.interestFrequency != after.interestFrequency) add("interest frequency changed")
        if (before.preferNotToSay != after.preferNotToSay) add("Prefer not to say changed")
        if (before.week != after.week) add("their week changed")
        if (before.fieldDrafts != after.fieldDrafts) add("draft sources changed")
        if (before.schedule != after.schedule) add("usual hours changed")
        if (before.appearance != after.appearance) add("appearance changed")
        if (before.meeting != after.meeting) add("meeting changed")
        if (before.bondPeriods != after.bondPeriods) add("how you got here changed")
        if (before.userNicknames != after.userNicknames) add("what else they call you changed")
        if (before.interestEntries != after.interestEntries) add("interests changed")
        if (before.profileText != after.profileText || before.profileSource != after.profileSource) add("profile changed")
    }

    /** Saves a shaping event as one change you can undo. A blank id gets a new one. */
    fun saveShapingEvent(e: ShapingEvent) {
        store.transaction {
            val now = clock.now()
            val id = e.id.ifBlank { engine.shaping.newId() }
            val saved = e.copy(
                id = id,
                createdAt = if (e.createdAt == 0L) now else e.createdAt,
                updatedAt = now,
            )
            val tx = Tx("Studio: what shaped them: ${saved.title}", "studio")
            tx.putRecord(ShapingEvents.KIND, id, lenientJson.encodeToString(ShapingEvent.serializer(), saved))
            tx.commit()
        }
    }

    /** Returns the History entry, so Undo brings the event back with the people who were in it. */
    fun deleteShapingEvent(id: String): String =
        store.transaction {
            val title = engine.shaping.get(id)?.title.orEmpty()
            val tx = Tx("Studio: what shaped them: ${title.ifBlank { "(deleted)" }}", "studio")
            tx.putRecord(ShapingEvents.KIND, id, null)
            life.records.personLinks().filter { it.kind == LinkKind.EVENT && it.targetId == id }
                .forEach { tx.putRecord(LifeRecords.K_PERSON_LINK, it.id, null) }
            tx.commit().id
        }

    fun peopleIds() = PeopleIds(life.records::newId) { ProfileDetails.nextEntryId(store, engine.character()) }

    fun peopleBook(): PeopleBook = life.records.peopleBook(engine.character())

    sealed interface PeopleSave {
        data class Saved(val changeId: String) : PeopleSave
        data object Unchanged : PeopleSave
        /** Something this would write has changed since [before] was read, so nothing was saved. */
        data object Stale : PeopleSave
    }

    /** Saves people, their joins and links and the details that moved with them as one History entry. */
    fun savePeople(before: PeopleBook, after: PeopleBook, title: String = "People"): PeopleSave {
        val saved = store.transaction {
            val writes = peopleWrites(before, after)
            val current = peopleBook()
            if (writes.isEmpty() && before.card.profileEntries == after.card.profileEntries) return@transaction PeopleSave.Unchanged
            val now = peopleRecords(current)
            val was = peopleRecords(before)
            if (writes.any { !sameRecord(it.kind, now[it.kind to it.key], was[it.kind to it.key]) } ||
                mergedEntries(before, after, current.card) == null) return@transaction PeopleSave.Stale
            val tx = Tx(title, "studio")
            tx.putPeople(before, after)
            // Messages written ahead may rest on who was who.
            val changed = writes.filter { it.kind == LifeRecords.K_JOIN || (it.kind == LifeRecords.K_CAST && it.json == null) }
            if (changed.isNotEmpty()) withdrawOpenings(before, changed.map { it.key })
            PeopleSave.Saved(tx.commit().id)
        }
        if (saved is PeopleSave.Saved) life.replanFrom(today())
        return saved
    }

    /** Runs one People change on what is saved now. */
    fun editPeople(title: String, change: (PeopleBook) -> PeopleBook): PeopleSave =
        store.transaction { peopleBook().let { savePeople(it, change(it), title) } }

    private fun withdrawOpenings(book: PeopleBook, ids: List<String>) {
        val members = ids + book.joins.filter { it.id in ids }.flatMap { it.members }
        val names = (book.cast.filter { it.id in members } + book.joins.filter { it.id in ids }.map { it.own })
            .flatMap(People::names).map { Regex("\\b${Regex.escape(it)}\\b", RegexOption.IGNORE_CASE) }
        engine.outreach.openings().filter { o ->
            val text = (o.bubbles + o.topic + o.why).joinToString("\n")
            o.status == "pending" && names.any { it.containsMatchIn(text) }
        }.forEach { engine.outreach.saveOpening(it.copy(status = "dropped", note = "Who this is about has changed.")) }
    }

    private fun peopleRecords(b: PeopleBook): Map<Pair<String, String>, String> = buildMap {
        b.cast.forEach { put(LifeRecords.K_CAST to it.id, lenientJson.encodeToString(CastMember.serializer(), it)) }
        b.joins.forEach { put(LifeRecords.K_JOIN to it.id, lenientJson.encodeToString(PersonJoin.serializer(), it)) }
        b.apart.forEach { put(LifeRecords.K_APART to it.key, lenientJson.encodeToString(ApartPair.serializer(), it)) }
        b.links.forEach { put(LifeRecords.K_PERSON_LINK to it.id, lenientJson.encodeToString(PersonLink.serializer(), it)) }
        b.stories.forEach { put(LifeRecords.K_STORY to it.id, lenientJson.encodeToString(Storyline.serializer(), it)) }
    }

    private fun peopleWrites(before: PeopleBook, after: PeopleBook): List<RecordSnap> {
        val a = peopleRecords(before); val b = peopleRecords(after)
        return (a.keys + b.keys).filter { a[it] != b[it] }.map { RecordSnap(it.first, it.second, b[it]) }
    }

    /** [current] with only the details that differ between the books changed, or null when one of those has moved on. */
    private fun mergedEntries(before: PeopleBook, after: PeopleBook, current: CharacterCard): CharacterCard? {
        val was = before.card.profileEntries.associateBy { it.id }
        val made = after.card.profileEntries.associateBy { it.id }
        val changed = (was.keys + made.keys).filter { was[it] != made[it] }
        if (changed.any { ProfileDetails.entry(current, it) != was[it] }) return null
        val kept = current.profileEntries.mapNotNull { if (it.id in changed) made[it.id] else it }
        return current.copy(profileEntries = kept + changed.filter { it !in was }.mapNotNull { made[it] })
    }

    /** What undoing [changeId] would separate, when that change joined two people who are still joined. */
    fun separationForUndo(changeId: String): Separation? =
        history().firstOrNull { it.id == changeId && !it.undone }?.let(::joinsMadeBy)
            ?.firstOrNull { it.active }?.let { People.separation(peopleBook(), it.id) }

    /** The joins the user made in [cs], the latest first. One left behind by separating a bigger group has no sides. */
    private fun joinsMadeBy(cs: ChangeSet): List<PersonJoin> {
        val made = cs.records.filter { it.kind == LifeRecords.K_JOIN && it.json == null }.map { it.key }
        return life.records.joins().filter { it.id in made && it.sides.isNotEmpty() }.sortedByDescending { it.members.size }
    }

    /** Records a studio edit as one History entry and returns its id for Undo, or null when nothing changed. */
    fun recordStudioEdit(before: CharacterCard, after: CharacterCard, linksBefore: WeekLinks? = null): String? {
        val patch = CardPatch.between(undoCardJson(before), undoCardJson(Homes.followCity(before, after, today()))).captureAfterVersions(store)
        if (patch.fields.isEmpty() && linksBefore == null) return null
        val id = life.records.newId("cs")
        val unlinked = if (linksBefore == null) emptyList() else listOf(UNLINKED_LINE)
        put(K_CHANGE, id, ChangeSet.serializer(), ChangeSet(id, clock.now(), "Studio edit", "studio",
            lines = patch.fields.map { "$it changed" } + unlinked, cardPatch = patch.takeIf { it.fields.isNotEmpty() },
            linksBefore = linksBefore, linksAfter = linksBefore?.let { WeekLinks.read(store) }))
        store.transaction { holdStale() }
        return id
    }

    /** What [importCard] did: whether the card was someone new, and the History entry (null when nothing changed or fresh start). */
    data class ImportedCard(val newPerson: Boolean, val changeId: String?)

    enum class ImportMode { UPDATE, FRESH_START }

    data class ImportDiff(
        val currentName: String,
        val incomingName: String,
        val replacedFields: List<String>,
        val removedDetails: Int,
    )

    /**
     * Compares the current companion against [incoming] for the Update / Start fresh decision preview.
     */
    fun previewImportDiff(incoming: CharacterCard): ImportDiff {
        val before = engine.character()
        val replaced = buildList {
            if (before.name != incoming.name) add("Name")
            if (before.age != incoming.age) add("Age")
            if (before.gender != incoming.gender) add("Gender")
            if (before.pronouns != incoming.pronouns) add("Pronouns")
            if (before.city != incoming.city) add("City")
            if (before.home != incoming.home) add("Home")
            if (before.work != incoming.work) add("Their week")
            if (before.relationship != incoming.relationship) add("Relationship")
            if (before.meeting != incoming.meeting) add("How you met")
            if (before.appearance != incoming.appearance) add("Appearance")
            if (before.personality != incoming.personality) add("Personality")
            if (before.values != incoming.values) add("Values")
            if (before.interests != incoming.interests || before.interestEntries != incoming.interestEntries) add("Interests")
            if (before.biography != incoming.biography) add("Life so far")
            if (before.family != incoming.family) add("Family")
            if (before.friends != incoming.friends) add("Friends")
        }
        val incomingIds = incoming.profileEntries.map { it.id }.toSet()
        val removedDetails = before.profileEntries.count { it.id !in incomingIds }
        return ImportDiff(before.name.trim(), incoming.name.trim(), replaced, removedDetails)
    }

    /**
     * Whether loading [imported] needs "Is this the same character?" first: Companion 2 knows them by an ID
     * this app keeps, and a different character of the same name mustn't take it over.
     */
    fun importAsksAboutLink(imported: CharacterCard): Boolean = LinkState.person(store) != null &&
        engine.character().let { it.name.trim() == imported.name.trim() && it != imported }

    /**
     * Replaces the card with an imported one using an explicit [mode] so identity never depends on name matching.
     * - [ImportMode.UPDATE]: keeps identity, grants, Chat/Memory/Life and valid associations even on rename.
     * - [ImportMode.FRESH_START]: issues a new identity, strips external/person/event links and WeekLinks, and
     *   omits the old companion's patch from History so Undo cannot mix identities.
     */
    fun importCard(imported: CharacterCard, mode: ImportMode): ImportedCard = store.transaction {
        val before = engine.character()
        val newPerson = mode == ImportMode.FRESH_START
        val validHomeIds = imported.homes.map { it.id }.toSet()
        val validActivityIds = imported.week?.activities?.map { it.id }?.toSet().orEmpty()
        val validEntryIds = imported.profileEntries.map { it.id }.toSet()
        // A card carries no local story records. Only retain an existing link on an update, and prune dangling intra-card targets.
        val after = imported.copy(
            profileEntries = imported.profileEntries.map { e ->
                e.copy(links = e.links.filterNot { link ->
                    when (link.kind) {
                        LinkKind.PERSON -> newPerson
                        LinkKind.EVENT -> newPerson || before.profileEntries.singleOrNull { it.id == e.id }
                            ?.links?.contains(link) != true
                        LinkKind.HOME -> link.targetId !in validHomeIds
                        LinkKind.ACTIVITY -> link.targetId !in validActivityIds
                        LinkKind.ENTRY -> link.targetId !in validEntryIds
                    }
                })
            },
            homes = if (!newPerson) imported.homes else imported.homes.map { h ->
                h.copy(people = h.people.map { it.copy(personId = "") }.filter { it.name.isNotBlank() })
            })
        check(engine.saveCharacter(after)) { "The saved companion couldn't be read, so it wasn't replaced." }
        val links = WeekLinks.read(store)
        val kept = if (newPerson) WeekLinks() else {
            val content = engine.behaviour().weekContent
            val options = engine.behaviour().options
            val was = WeekLegacy.preview(before, content, options)
            val now = WeekLegacy.preview(after, content, options)
            // The same ID with another kind is another activity.
            links.owners().filter { id -> now.activity(id).let { it == null || it.kind != was.activity(id)?.kind } }
                .fold(links) { left, id -> left.withoutActivity(id) }
        }
        if (kept != links) WeekLinks.write(store, kept)
        if (newPerson) {
            LinkState.replaceForNewPerson(store)
            ImportedCard(true, null)
        } else {
            ImportedCard(false, recordStudioEdit(before, after, links.takeIf { it != kept }))
        }
    }

    /**
     * Replaces the card with an imported one. Preserves backward compatibility with legacy callers.
     */
    fun importCard(imported: CharacterCard, sameCharacter: Boolean = !importAsksAboutLink(imported)): ImportedCard {
        val before = engine.character()
        val mode = if (before.name.trim() != imported.name.trim() || !sameCharacter) ImportMode.FRESH_START else ImportMode.UPDATE
        return importCard(imported, mode)
    }

    /**
     * Saves [after] when it differs from the current card and records it as one History entry, so a
     * Choices screen can save at once and offer Undo by that entry's id. Null when nothing changed or the save was refused.
     */
    fun saveStudioEdit(after: CharacterCard): String? = store.transaction {
        val before = engine.character()
        if (after == before || !engine.saveCharacter(after)) null else recordStudioEdit(before, after)
    }

    /**
     * The usual hours write: the routine record (when there is one) and the simple schedule seed as one
     * change, so History lists it and Undo restores both.
     */
    fun writeUsualHours(routine: Routine?, seed: SimpleSchedule, line: String) {
        store.transaction {
            val tx = Tx("Usual hours", "studio")
            if (routine != null) tx.putRoutine(routine)
            tx.editSchedule(seed)
            tx.line(line)
            tx.commit()
        }
    }

    /**
     * Saves a reviewed timetable: activities, hours, links and one-off changes together, as one History entry.
     * [before] is the timetable the change was made from; null when that is no longer what's saved, or nothing
     * changed. Days whose visits changed are worked out again, past ones included.
     */
    fun saveTimetable(before: Timetable, after: Timetable, title: String = "Routine and hours", lines: List<String> = emptyList(),
                      stay: LocationPeriod? = null): ChangeSet? {
        if (before == after) return null
        val cs = store.transaction {
            if (engine.storedCardUnreadable() || life.timetable() != before) return@transaction null
            val card = engine.character()
            val tx = Tx(title, "studio")
            val old = before.routine.blocks.associateBy { it.id }
            val gone = old.values.filter { b -> after.block(b.id).let { it == null || Occurrences.ended(it, today()) } && !Occurrences.ended(b, today()) }
            // The simple hours stand in when there is no routine, so an old job mustn't live on there.
            val seed = card.schedule
            val stale = gone.any { it.kind == "work" && it.start == seed.workStart && it.end == seed.workEnd }
            tx.setCard(card.copy(week = if (after.week == before.week) card.week else after.week,
                schedule = if (stale) seed.copy(workDays = "", workStart = "", workEnd = "") else seed))
            tx.putRoutine(after.routine)
            tx.putLinks(after.links)
            val now = after.changes.associateBy { it.key }
            before.changes.filter { it.key !in now }.forEach { tx.putRecord(LifeRecords.K_OCCURRENCE, it.key, null) }
            after.changes.filter { it !in before.changes }.forEach {
                tx.putRecord(LifeRecords.K_OCCURRENCE, it.key, lenientJson.encodeToString(OccurrenceChange.serializer(), it))
            }
            for (d in changedDays(before, after)) {
                val gone = before.startingOn(d) + before.startingOn(d.minusDays(1))
                val lost = (before.startingOn(d) + before.startingOn(d.minusDays(1))).filter { o ->
                    (after.startingOn(o.date)).none { it.key == o.key && it.block == o.block }
                }.mapNotNull { it.span() }
                val events = life.records.events(d.toString()).orEmpty()
                val kept = events.filterNot { e ->
                    val t = clock.zoned(e.at).toLocalDateTime()
                    (life.onlyAtWork(e) && lost.any { t >= it.first && t < it.second }) || gone.any { sharedOnly(e, t, it, after) }
                }
                if (kept != events) tx.putRecord(LifeRecords.K_EVENTS, d.toString(),
                    lenientJson.encodeToString(ListSerializer(LifeEvent.serializer()), kept))
                store.putRecord(LifeRecords.K_PLAN, d.toString(), null)
                if (d <= today()) markDiary(tx, d, visitCorrections(before, after, d) +
                    events.filter { it !in kept && it.at <= clock.now() }.map { DiaryCorrection(d.toString(), it.text) })
            }
            stay?.let { tx.putPlace(it); tx.line("${it.place}, ${it.start} to ${it.end}") }
            dropUnsentAbout(before, after)
            lines.forEach { tx.line(it) }
            tx.commit(timetable = true)
        }
        if (cs != null) life.replanFrom(today())
        return cs
    }

    /** Something that happened during a visit with someone, when that visit is no longer there or no longer with them. */
    private fun sharedOnly(e: LifeEvent, t: LocalDateTime, o: Occurrence, after: Timetable): Boolean {
        if (e.block != null || e.with.isBlank() || !o.block.with.contains(e.with, true)) return false
        fun covers(x: Occurrence) = x.span()?.let { t >= it.first && t < it.second } ?: false
        return covers(o) && after.startingOn(o.date).none { it.key == o.key && it.block.with.contains(e.with, true) && covers(it) }
    }

    /** What an entry about [d] may say about visits that have since been corrected. */
    private fun visitCorrections(before: Timetable, after: Timetable, d: LocalDate): List<DiaryCorrection> {
        fun told(o: Occurrence) = listOf(o.block.what, o.block.with.takeIf { it.isNotBlank() && !o.block.what.contains(it, true) }?.let { "with $it" },
            o.block.where.takeIf { it.isNotBlank() && !o.block.what.contains(it, true) }?.let { "at $it" }).filterNotNull().joinToString(" ") +
            (if (o.block.start.isBlank()) " until ${o.block.end}" else ", ${o.block.start} to ${o.block.end}") + (if (o.open) ", not settled" else "")
        val near = listOf(d) + (1L..7L).flatMap { listOf(d.minusDays(it), d.plusDays(it)) }
        return before.startingOn(d).filter { it.block.kind != "sleep" }.mapNotNull { o ->
            val now = near.firstNotNullOfOrNull { day -> after.startingOn(day).firstOrNull { it.key == o.key && it.key.isNotBlank() } }
            if (now != null && now.block == o.block && now.date == o.date && now.open == o.open) null
            else DiaryCorrection(d.toString(), told(o), now?.let { told(it) + if (it.date == o.date) "" else " on ${it.date}" }.orEmpty())
        }
    }

    private fun markDiary(tx: Tx, d: LocalDate, corrections: List<DiaryCorrection>) {
        val entry = life.records.diary(d.toString()) ?: return
        val marked = DayAccounts.mark(entry, corrections)
        if (marked != entry) tx.putRecord(LifeRecords.K_DIARY, entry.date, lenientJson.encodeToString(DiaryEntry.serializer(), marked))
    }

    /**
     * Corrects one thing that happened on [date]: [text] is what really happened, blank when it didn't. The rest of the
     * day stays. What depended on it follows: the saved plan, how it felt, what they remember of it and unsent messages.
     * Entries that told it keep their words and are marked. Null when it isn't there or hasn't happened yet.
     */
    fun correctEvent(date: LocalDate, eventId: String, text: String = ""): ChangeSet? = store.transaction {
        val key = date.toString()
        val events = life.records.events(key).orEmpty()
        val e = events.firstOrNull { it.id == eventId && it.at <= clock.now() } ?: return@transaction null
        val now = text.trim().take(200)
        if (now == e.text) return@transaction null
        val after = DayAccounts.correct(events, e, now)
        val gone = if (now.isBlank()) DayAccounts.goneWith(events, e) else listOf(e)
        val corrections = gone.filter { it.at <= clock.now() }.map { DiaryCorrection(key, it.text, if (it.id == e.id) now else "") }
        val tx = Tx("Something that happened", "studio")
        tx.putRecord(LifeRecords.K_EVENTS, key, lenientJson.encodeToString(ListSerializer(LifeEvent.serializer()), after))
        life.records.plan(key)?.let { p ->
            tx.putRecord(LifeRecords.K_PLAN, key, lenientJson.encodeToString(DayPlan.serializer(), DayAccounts.correct(p, events, after)))
        }
        fun told(words: String) = corrections.filter { DayAccounts.mentions(words, it.was) }
        // The entry for that day was written from it; later ones only when they come back to it.
        markDiary(tx, date, corrections)
        life.records.diaryAll().filter { it.date > key }.forEach { d ->
            Occurrences.date(d.date)?.let { on -> told(d.text).takeIf { it.isNotEmpty() }?.let { markDiary(tx, on, it) } }
        }
        val theirs = (listOf(engine.character().name) + gone.map { it.with }).filter { it.isNotBlank() }
        store.memories().filter { m -> !m.pinned && !m.neverForget && m.source != Memory.SOURCE_YOU && m.createdAt >= e.at &&
            theirs.any { it.equals(m.about, true) } }.forEach { m ->
            told(m.text).firstOrNull()?.let { if (it.now.isBlank()) tx.deleteMemory(m.id) else tx.updateMemory(m.id, it.now) }
        }
        engine.outreach.pending().filter { o -> told("${o.topic} ${o.why} ${o.bubbles.joinToString(" ")}").isNotEmpty() }
            .forEach { engine.outreach.saveOpening(it.copy(status = "dropped", note = "that part of the day was corrected")) }
        corrections.forEach { tx.line(if (it.now.isBlank()) "${it.was}: didn't happen" else "${it.was}: ${it.now}") }
        tx.commit()
    }

    /** Saves a reviewed change to their homes. Null when the card has changed since [before], or nothing did. */
    fun saveHomes(before: CharacterCard, result: HomesResult): ChangeSet? {
        val after = result.after ?: return null
        return store.transaction {
            if (engine.storedCardUnreadable() || engine.character() != before) null
            else saveCardAndRoutine(after, null, result.lines.joinToString(" "), title = "Homes")
        }
    }

    /**
     * Saves a change to their interests made with [Interests], and drops unsent messages that lean on what was
     * withdrawn. Null when the card has changed since [before], or nothing did.
     */
    fun saveInterests(before: CharacterCard, after: CharacterCard): ChangeSet? = store.transaction {
        if (before == after || engine.storedCardUnreadable() || engine.character() != before) null
        else saveCardAndRoutine(after, null, "Interests changed", title = "Interests").also {
            val finds = engine.scout.finds()
            engine.outreach.pending().filter { o -> Interests.withdrawsOpening(after, o, finds) }
                .forEach { o -> engine.outreach.saveOpening(o.copy(status = "dropped", note = Interests.DROPPED_NOTE)) }
        }
    }

    /**
     * Saves a stay, together with any commitments adjusted for it. Null with nothing written when the dates don't
     * work ([Homes.stayProblem] says why) or the timetable has changed since [before].
     */
    fun saveStay(stay: LocationPeriod, before: Timetable? = null, after: Timetable? = null): ChangeSet? {
        if (Homes.stayProblem(stay) != null) return null
        val p = stay.copy(id = stay.id.ifBlank { life.records.newId("p") }, place = stay.place.trim(), start = stay.start.trim(), end = stay.end.trim())
        val old = life.records.places().firstOrNull { it.id == p.id }
        val adjusted = before != null && after != null && before != after
        if (old == p && !adjusted) return null
        fun on(x: LocationPeriod?, d: LocalDate) = x != null && Occurrences.date(x.start)?.let { d >= it } == true && Occurrences.date(x.end)?.let { d <= it } == true
        val cs = if (adjusted) saveTimetable(checkNotNull(before), checkNotNull(after), "Places and trips", stay = p) else store.transaction {
            Tx("Places and trips", "studio").also { it.putPlace(p); it.line("${p.place}, ${p.start} to ${p.end}") }.commit()
        }
        if (cs != null) {
            store.records(LifeRecords.K_PLAN).mapNotNull { Occurrences.date(it.first) }.filter { on(old, it) != on(p, it) }
                .forEach { store.putRecord(LifeRecords.K_PLAN, it.toString(), null) }
            life.replanFrom(today())
        }
        return cs
    }

    /** Days with a saved plan whose visits, or the end of a visit from the night before, differ between the two. */
    private fun changedDays(a: Timetable, b: Timetable): List<LocalDate> {
        fun visits(t: Timetable, d: LocalDate) = t.startingOn(d).map { Triple(it.key, it.block, it.undecided) }.toSet()
        return store.records(LifeRecords.K_PLAN).mapNotNull { Occurrences.date(it.first) }
            .filter { d -> visits(a, d) != visits(b, d) || visits(a, d.minusDays(1)) != visits(b, d.minusDays(1)) }
    }

    /** Unsent messages that name a job or a visit that has gone, or that nobody is sure of any more. */
    private fun dropUnsentAbout(before: Timetable, after: Timetable) {
        val pending = engine.outreach.pending()
        if (pending.isEmpty()) return
        val first = today()
        val days = (0L..7L).map { first.plusDays(it) }
        fun visits(t: Timetable) = days.flatMap { t.startingOn(it) }.associateBy { it.key }
        val now = visits(after)
        val names = visits(before).values.filter { o -> now[o.key].let { it == null || it.date != o.date || it.block != o.block || (it.open && !o.open) } }
            .flatMap { listOf(it.block.what, it.block.where) } +
            before.week.activities.filter { a -> after.week.activity(a.id).let { it == null || (it.past && !a.past) } }.map { it.title }
        val words = names.flatMap { Words.tokens(it) }.filter { it.length > 2 && it !in GENERIC }.toSet()
        if (words.isEmpty()) return
        pending.filter { o -> Words.tokens("${o.topic} ${o.why} ${o.bubbles.joinToString(" ")}").any { it in words } }
            .forEach { engine.outreach.saveOpening(it.copy(status = "dropped", note = "the plan changed")) }
    }

    /**
     * Saves a whole card change together with an optional routine record as one History entry, so Undo puts
     * back the card and the routine together. Used by Who they are and How they text when a save sets
     * values outside the editable fields (a tag's values, the schedule seed, the hours a tag moves) and
     * there are no knock-on effects to confirm first.
     */
    fun saveCardAndRoutine(after: CharacterCard, routine: Routine?, line: String = "",
                           title: String = "Who they are", tagLedger: TagLedger? = null): ChangeSet? {
        val before = engine.character()
        if (after == before && routine == null && tagLedger == null) return null
        val cs = store.transaction {
            val tx = Tx(title, "studio")
            tx.setCard(after)
            if (routine != null) tx.putRoutine(routine)
            if (tagLedger != null) tx.putTagLedger(tagLedger)
            else {
                val held = TagEffects.read(store)
                val kept = TagEffects.stillHeld(after, held)
                if (kept != held) tx.putTagLedger(kept)
            }
            tx.line(line)
            tx.commit()
        }
        life.replanFrom(today())
        return cs
    }

    private fun undoCardJson(card: CharacterCard): JsonObject =
        undoJson.encodeToJsonElement(CharacterCard.serializer(), card).jsonObject

    /** Applies edits and collects their undo data within the caller's store transaction. */
    private inner class Tx(private val title: String, private val source: String) {
        private val id = life.records.newId("cs")
        private var cardBefore: JsonObject? = null
        private val snaps = mutableListOf<RecordSnap>()
        private val memBefore = mutableListOf<MemorySnap>()
        private val memAdded = mutableListOf<Long>()
        private val lines = mutableListOf<String>()
        private var ledgerBefore: String? = null
        private var ledgerTouched = false
        private var linksBefore: WeekLinks? = null

        fun line(s: String) { if (s.isNotBlank()) lines += s }

        /** Commits the tag provenance ledger inside the same transaction as the card and routine. */
        fun putTagLedger(ledger: TagLedger) {
            if (!ledgerTouched) {
                ledgerBefore = store.get(TagEffects.KEY_LEDGER)
                ledgerTouched = true
            }
            TagEffects.write(store, ledger)
        }

        fun editCard(edits: Map<String, String>) {
            val card = engine.character()
            val updated = cardWith(edits, card)
            if (updated == card) return
            val before = undoCardJson(card)
            if (cardBefore == null) cardBefore = before
            engine.saveCharacter(updated)
            val after = undoCardJson(engine.character())
            CardPatch.between(before, after).fields.forEach { k -> lines += "$k: ${after[k].asText()}".take(200) }
        }

        fun putRecord(kind: String, key: String, json: String?) {
            if (snaps.none { it.kind == kind && it.key == key }) snaps += RecordSnap(kind, key, store.record(kind, key))
            store.putRecord(kind, key, json)
        }

        fun putPeople(before: PeopleBook, after: PeopleBook) {
            peopleWrites(before, after).forEach { putRecord(it.kind, it.key, it.json) }
            val card = engine.character()
            val merged = checkNotNull(mergedEntries(before, after, card)) { "Those details changed meanwhile." }
            if (merged == card) return
            if (cardBefore == null) cardBefore = undoCardJson(card)
            check(engine.saveCharacter(merged)) { "The saved companion couldn't be read, so it wasn't changed." }
            line("profileEntries changed")
        }

        fun putStory(s: Storyline) = putRecord(LifeRecords.K_STORY, s.id, lenientJson.encodeToString(Storyline.serializer(), s))
        fun putPlace(p: LocationPeriod) = putRecord(LifeRecords.K_PLACE, p.id, lenientJson.encodeToString(LocationPeriod.serializer(), p))
        fun putRoutine(r: Routine?) {
            life.records.reserveBlockIds(r)
            putRecord(LifeRecords.K_ROUTINE, "routine", r?.let { lenientJson.encodeToString(Routine.serializer(), it) })
        }

        fun putLinks(next: WeekLinks) {
            val old = WeekLinks.read(store)
            if (old == next) return
            if (linksBefore == null) linksBefore = old
            WeekLinks.write(store, next)
        }

        /** The usual hours seed lives on the card, so it is patched like a card edit. */
        fun editSchedule(s: SimpleSchedule) {
            val card = engine.character()
            if (card.schedule == s) return
            val before = undoCardJson(card)
            if (cardBefore == null) cardBefore = before
            engine.saveCharacter(card.copy(schedule = s))
            val after = undoCardJson(engine.character())
            CardPatch.between(before, after).fields.forEach { k -> lines += "$k: ${after[k].asText()}".take(200) }
        }

        /** Saves the whole card as [after] and patches every field that differs, so Undo puts each back. */
        fun setCard(after: CharacterCard) {
            val card = engine.character()
            if (after == card) return
            if (card.week != after.week && after.week != null) {
                val old = WeekLinks.read(store)
                val next = old.owners().filter { after.week.activity(it) == null }
                    .fold(old) { links, id -> links.withoutActivity(id) }
                if (old != next) {
                    if (linksBefore == null) linksBefore = old
                    WeekLinks.write(store, next)
                    line(UNLINKED_LINE)
                }
            }
            val before = undoCardJson(card)
            if (cardBefore == null) cardBefore = before
            engine.saveCharacter(after)
            val newAfter = undoCardJson(engine.character())
            CardPatch.between(before, newAfter).fields.forEach { k -> lines += "$k: ${newAfter[k].asText()}".take(200) }
        }

        /** The sample lines live on the card, so they are patched like a card edit. */
        fun editSamples(change: (List<String>) -> List<String>) {
            val lines = engine.character().samples.lines().map { it.trim() }.filter { it.isNotEmpty() }
            editCard(mapOf("samples" to change(lines).joinToString("\n")))
        }

        fun editShaping(id: String, whatHappened: String) {
            val text = whatHappened.trim().take(1000)
            if (text.isEmpty()) return
            val ev = engine.shaping.get(id) ?: return
            putRecord(ShapingEvents.KIND, id, lenientJson.encodeToString(ShapingEvent.serializer(),
                ev.copy(whatHappened = text, updatedAt = clock.now())))
        }

        /** A loop is cancelled through the loop store's own update, with its old record snapshotted for Undo. */
        fun cancelLoop(id: String) {
            val before = store.record(Loops.KIND, id) ?: return
            putRecord(Loops.KIND, id, before)
            engine.loops.update(id, "cancelled", null, null, clock.now())
        }

        /** A loop's text is rewritten through the loop store's own save, with its old record snapshotted for Undo. */
        fun rewriteLoop(id: String, what: String) {
            val text = what.trim().take(200)
            if (text.isEmpty()) return
            val loop = engine.loops.get(id) ?: return
            val before = store.record(Loops.KIND, id) ?: return
            putRecord(Loops.KIND, id, before)
            engine.loops.save(loop.copy(what = text, updatedAt = clock.now()))
        }

        private fun snap(m: Memory) {
            if (memBefore.none { it.id == m.id } && m.id !in memAdded)
                memBefore += MemorySnap(m.id, m.kind, m.about, m.text, m.importance, m.strength, m.createdAt, m.source, m.pinned,
                    m.neverForget, m.protected, m.eventAt, m.mentions, m.updatedAt, m.sourceIds, m.derivedFrom)
        }

        fun updateMemory(id: Long, text: String) {
            val m = store.memory(id) ?: return
            snap(m)
            store.updateMemory(m.copy(text = text.take(280), updatedAt = clock.now(), embedding = null, embedModel = null))
        }

        fun deleteMemory(id: Long) {
            val m = store.memory(id) ?: return
            snap(m)
            store.deleteMemories(listOf(id))
        }

        fun addMemory(m: Memory) { memAdded += store.addMemory(m) }

        fun commit(timetable: Boolean = false, proposal: String? = null): ChangeSet {
            holdStale(proposal, ::putRecord)
            val patch = cardBefore?.let {
                CardPatch.between(it, undoCardJson(engine.character())).captureAfterVersions(store)
            }
            val cs = ChangeSet(id, clock.now(), title, source, records = snaps, memoriesBefore = memBefore,
                memoriesAdded = memAdded, lines = lines, cardPatch = patch?.takeIf { it.fields.isNotEmpty() },
                tagLedgerBefore = ledgerBefore, tagLedgerChanged = ledgerTouched,
                linksBefore = linksBefore, linksAfter = linksBefore?.let { WeekLinks.read(store) },
                recordsAfter = snaps.map { it.copy(json = store.record(it.kind, it.key)) },
                memoriesAfter = (memBefore.map { it.id } + memAdded).map { memoryState(it) },
                tagLedgerAfter = if (ledgerTouched) store.get(TagEffects.KEY_LEDGER) else null, timetable = timetable)
            put(K_CHANGE, cs.id, ChangeSet.serializer(), cs)
            return cs
        }
    }

    private fun cardJson(c: CharacterCard): String {
        val o = lenientJson.parseToJsonElement(lenientJson.encodeToString(CharacterCard.serializer(), c)).jsonObject
        // Every editable field, even ones still at their default, so the model sees the whole card.
        val full = cfg().editableFields.associateWith { k -> o[k] ?: JsonPrimitive(fieldOf(c, k)) }
        return JsonObject(full).toString()
    }

    private fun fieldOf(c: CharacterCard, k: String): String = when (k) {
        "name" -> c.name; "age" -> c.age; "gender" -> c.gender; "pronouns" -> c.pronouns; "relationship" -> c.relationship; "stage" -> c.stage
        "userName" -> c.userName; "city" -> c.city; "work" -> c.work; "home" -> c.home; "family" -> c.family
        "friends" -> c.friends; "personality" -> c.personality; "tags" -> c.tags; "values" -> c.values; "interests" -> c.interests
        "biography" -> c.biography; "samples" -> c.samples; "neverWords" -> c.neverWords; "neverCallMe" -> c.neverCallMe; "neverDo" -> c.neverDo
        "relationshipKind" -> c.relationshipKind; "appearance" -> c.appearance
        else -> ""
    }

    companion object {
        private val undoJson = Json(lenientJson) { encodeDefaults = true }
        const val K_STATE = LifeRecords.K_STATE
        const val K_SHARED = "shared"
        const val K_PROPOSAL = "proposal"
        const val K_CHANGE = "change"
        const val K_DRAFT = "shaping"
        const val KEY_LAST_REVIEW = "evolution.last_review"
        const val KEY_LAST_CONSISTENCY = "evolution.last_consistency"
        const val KEY_SHARED_DONE = "evolution.shared_done"
        const val KEY_SHARED_USED = "evolution.shared_used."
        const val KEY_LAST = "evolution.last"
        private const val UNLINKED_LINE = "Unlinked removed activities. Their time blocks were kept."
        /** Marks the app keeps on a record by itself; they aren't a change the user made. */
        private val RECORD_BOOKKEEPING = mapOf(LifeRecords.K_CAST to setOf("lastMentioned"),
            ShapingEvents.KIND to setOf("sharedWithUser", "updatedAt"))
        val TYPES = setOf("joke", "ritual", "first")
        val CAST_FIELDS = setOf("name", "relation", "traits", "notes")
        internal val GENERIC = setOf("year", "years", "old", "work", "works", "lives", "live", "like", "likes", "love", "loves",
            "she", "he", "they", "them", "her", "his", "their", "family", "friend", "friends", "city", "home", "job")
    }
}
