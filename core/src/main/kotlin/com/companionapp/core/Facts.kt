package com.companionapp.core

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import java.util.Locale

/**
 * Round 4, A5a: one deterministic read of the current draft or committed card. Nothing here calls a model,
 * writes the card or reads the saved character: the card being resolved, the active catalogue and known
 * user corrections are the only inputs. Every fact carries its field, a stable local source ID, its display
 * text and where it came from. Consumers (selective replies, suggestions, the profile hash, pictures, the
 * scout, export) decide how much of this to expose to their own audience.
 */
enum class FactOrigin { PICK, WEEK, NOTE, UNVERIFIED }

/** The state of one field's stored generated-draft provenance ([FieldDraft]). */
enum class DraftState { NONE, CURRENT, STALE }

/**
 * One resolved fact. [sourceId] is stable within its owner: "interests:pick:<id>" for a catalogue choice,
 * "interests:note:<n>" for an authored sentence, "week:<activityId>:choice:<instanceId>" for a typed or
 * projected week fact, "week:side:<instanceId>" for a side, and "interests:pick:<raw>" for an unknown
 * imported pick (kept as an editable unverified detail).
 */
data class EffectiveFact(
    val field: String,
    val sourceId: String,
    val text: String,
    val origin: FactOrigin,
    /** For week facts: the persistent activity (or side) id that owns the fact. */
    val owner: String = "",
    /** False for an unknown imported pick, kept as an editable unverified detail. */
    val verified: Boolean = true,
    /** True when a known user correction supersedes this fact. */
    val superseded: Boolean = false,
    /** True for generated prose excluded from active facts because its sources changed. */
    val stale: Boolean = false,
    /** True when an unresolved contradiction disputes this fact; both sides stay out of active use. */
    val conflicted: Boolean = false,
) {
    val active: Boolean get() = !superseded && !stale && !conflicted
}

object Facts {
    /** Every field with a catalogue or authored prose that carries facts (personality included first). */
    val ALL_FIELDS = listOf("work", "home", "family", "friends", "personality", "values", "interests", "biography", "appearance")

    /** Fields selective replies shortlist by topic; personality is always kept as a separate line. */
    val FIELDS = ALL_FIELDS.filter { it != "personality" }

    val LABELS = mapOf(
        "work" to "Work", "home" to "Home", "family" to "Family", "friends" to "Friends",
        "personality" to "Personality", "values" to "Values", "interests" to "Interests",
        "biography" to "Life so far", "appearance" to "How you look",
    )

    /** Small domain slots used for deterministic correction supersession (repair R-09). */
    private val SLOTS = listOf(
        "study" to setOf("course", "studied", "study", "degree", "major", "subject", "class", "term", "college",
            "university", "school", "biology", "history", "maths", "math", "science", "english"),
        "work" to setOf("job", "work", "worked", "career", "role", "employer", "profession", "office", "shift", "salary"),
        "home" to setOf("live", "lived", "living", "flat", "house", "home", "room", "apartment", "city", "town",
            "neighbourhood", "rent"),
        "relationship" to setOf("partner", "boyfriend", "girlfriend", "spouse", "husband", "wife", "married",
            "dating", "relationship", "divorced"),
        "name" to setOf("name", "named", "called", "nickname"),
        "family" to setOf("sister", "brother", "mother", "father", "parent", "parents", "sibling", "cousin",
            "uncle", "aunt", "family"),
        "age" to setOf("age", "born", "birthday", "old"),
        "colour" to setOf("colour", "color", "favourite", "favorite"),
        "contact" to setOf("phone", "number", "email", "address"),
    )

    /** Case, whitespace and harmless edge punctuation only: negation, quantities, names, tense and time words stay. */
    fun normalize(text: String): String =
        text.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT).trimEnd('.', ',', ';', ':', '!', '?').trim()

    /** The prose value of one of [ALL_FIELDS] on [card]. */
    fun fieldValue(card: CharacterCard, field: String): String = when (field) {
        "work" -> card.work; "home" -> card.home; "family" -> card.family; "friends" -> card.friends
        "personality" -> card.personality; "values" -> card.values; "interests" -> card.interests
        "biography" -> card.biography; "appearance" -> card.appearance; else -> ""
    }

    /** True when [field] carries structured input (picks, a generated draft, a typed week or returned details). */
    fun hasStructuredField(card: CharacterCard, field: String, weekContent: WeekContent = WeekContent.EMPTY): Boolean =
        card.picks[field].orEmpty().any { it.isNotBlank() } || card.fieldDrafts.containsKey(field) ||
            (field == "work" && card.week != null) || card.additionalDetails[field].orEmpty().isNotEmpty()

    /** True when the card carries any structured facts, so the prose-only legacy profile hash no longer applies. */
    fun hasStructured(card: CharacterCard): Boolean =
        card.picks.values.any { list -> list.any { it.isNotBlank() } } || card.week != null || card.fieldDrafts.isNotEmpty() ||
            card.additionalDetails.values.any { it.isNotEmpty() }

    /** The text of a local custom pick ("custom:<field>:<text>"). */
    private fun customText(id: String): String =
        id.removePrefix("custom:").substringAfter(':', id).trim().ifBlank { id }

    /** One pick's resolved assertion and origin. An unknown imported id keeps its raw label as unverified. */
    private fun pickAssertion(card: CharacterCard, field: String, id: String, options: Map<String, OptionFile>): Pair<String, FactOrigin> {
        if (id.startsWith("custom:")) return customText(id) to FactOrigin.PICK
        val item = OptionRules.find(id, options) ?: return id to FactOrigin.UNVERIFIED
        var text = item.text.trim()
        if (field == "interests" && item.part != "depth") {
            val key = OptionFit.frequencyOf(card.picks, card.interestFrequency, item.id, options)
            val extra = OptionInterest.sentence(key).trim()
            if (extra.isNotEmpty()) text = (text + " " + extra).trim()
        }
        return text to FactOrigin.PICK
    }

    /**
     * Week facts grouped by persistent owner id: one fact per choice, custom answer, narrative, past note
     * and side. Unattached details and the legacy archive never appear (through [WeekFacts.activeWeek]).
     */
    fun weekFacts(card: CharacterCard, content: WeekContent, options: Map<String, OptionFile>): List<EffectiveFact> {
        val week = WeekFacts.activeWeek(card, content, options) ?: return emptyList()
        val out = mutableListOf<EffectiveFact>()
        val seen = mutableSetOf<String>()
        fun add(owner: String, sourceId: String, text: String, origin: FactOrigin) {
            val t = text.trim()
            if (t.isEmpty()) return
            if (!seen.add(owner + "\u0001" + normalize(t))) return
            out += EffectiveFact("work", sourceId, t, origin, owner = owner)
        }
        for (a in week.activities) {
            a.choices.forEachIndexed { i, c ->
                val key = c.instanceId.ifBlank { c.id.ifBlank { "c$i" } }
                add(a.id, "week:${a.id}:choice:$key", c.meaning.ifBlank { c.label }, FactOrigin.WEEK)
            }
            a.custom.forEach { c -> add(a.id, "week:${a.id}:custom:${c.id.ifBlank { c.text.take(24) }}", c.text, FactOrigin.WEEK) }
            if (a.narrative.isNotBlank()) add(a.id, "week:${a.id}:note", a.narrative, FactOrigin.NOTE)
            if (a.past) {
                if (a.pastNote.isNotBlank()) add(a.id, "week:${a.id}:past", "Past: ${a.pastNote}", FactOrigin.NOTE)
                add(a.id, "week:${a.id}:past-note", "This describes an earlier period and does not set current availability.",
                    FactOrigin.NOTE)
            }
            WeekFacts.lastDayLine(a)?.let { add(a.id, "week:${a.id}:last-day", it, FactOrigin.WEEK) }
        }
        week.also.forEach { s ->
            add(s.instanceId, "week:side:${s.instanceId}", s.meaning.ifBlank { s.label }, FactOrigin.WEEK)
        }
        return out
    }

    /** True when the work field reads its structured facts from a week (typed, or a usable legacy projection). */
    private fun workFromWeek(card: CharacterCard, options: Map<String, OptionFile>, weekContent: WeekContent): Boolean =
        card.week != null ||
            (weekContent.isUsable && options.isNotEmpty() && card.picks["work"].orEmpty().any { it.isNotBlank() })

    /**
     * The meaning revision of [field]'s current structured input: ordered pick ids plus their resolved
     * assertions (never labels), or the week's assertions when a typed week is present. Deterministic and
     * locale-independent, so a label correction with unchanged meaning leaves it the same.
     */
    fun meaningRevision(
        card: CharacterCard, field: String, options: Map<String, OptionFile> = emptyMap(),
        weekContent: WeekContent = WeekContent.EMPTY,
    ): String {
        val parts = mutableListOf<String>()
        if (field == "work" && card.week != null) {
            for (f in weekFacts(card, weekContent, options)) parts += normalize(f.text)
        } else {
            for (id in card.picks[field].orEmpty()) {
                val (text, origin) = pickAssertion(card, field, id, options)
                parts += id.trim() + "\u0001" + origin.name + "\u0001" + normalize(text)
            }
        }
        return UpdateSignature.sha256Hex(parts.joinToString("\u001f").toByteArray(Charsets.UTF_8))
    }

    /** Whether the stored generated draft for [field] is absent, current, or stale (its sources/meaning changed). */
    fun draftState(
        card: CharacterCard, field: String, options: Map<String, OptionFile> = emptyMap(),
        weekContent: WeekContent = WeekContent.EMPTY,
    ): DraftState {
        val d = card.fieldDrafts[field] ?: return DraftState.NONE
        val recorded = d.sourceIds.map { it.trim() }.filter { it.isNotEmpty() }
        val current = card.picks[field].orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
        if (recorded != current) return DraftState.STALE
        return if (d.revision == meaningRevision(card, field, options, weekContent)) DraftState.CURRENT else DraftState.STALE
    }

    /**
     * Accepts a "Write from choices" draft: writes [text] to [field] and records the accepted draft's source
     * ids and meaning revision on the card. Nothing is deselected and no other field changes.
     */
    fun acceptDraft(
        card: CharacterCard, field: String, text: String, sourceIds: List<String>,
        options: Map<String, OptionFile> = emptyMap(), weekContent: WeekContent = WeekContent.EMPTY,
        edited: Boolean = false,
    ): CharacterCard {
        val updated = SuggestFields.apply(card, field, text)
        val revision = meaningRevision(updated, field, options, weekContent)
        return updated.copy(fieldDrafts = card.fieldDrafts + (field to FieldDraft(sourceIds, revision, edited)))
    }

    /** "Keep as my words": the field's text becomes an independent authored note again. */
    fun keepAsOwnWords(card: CharacterCard, field: String): CharacterCard =
        if (card.fieldDrafts.containsKey(field)) card.copy(fieldDrafts = card.fieldDrafts - field) else card

    /**
     * Authored notes in [field], sentence by sentence. Round 4, A-D1 (D14): a generated draft (current or
     * stale) is never presented as the owner's own words; only the owner's authored prose is returned.
     */
    fun notes(card: CharacterCard, field: String, options: Map<String, OptionFile> = emptyMap(),
              weekContent: WeekContent = WeekContent.EMPTY): List<String> {
        if (draftState(card, field, options, weekContent) != DraftState.NONE) return emptyList()
        return sentences(fieldValue(card, field))
    }

    /**
     * Round 4, A-D1 (D14): the stored generated draft text for [field], kept separately from authored notes
     * so it stays recoverable and visible in history/review without being treated as an authored note.
     * Null when the field has no generated draft.
     */
    fun generatedDraft(card: CharacterCard, field: String, options: Map<String, OptionFile> = emptyMap(),
                       weekContent: WeekContent = WeekContent.EMPTY): String? {
        if (draftState(card, field, options, weekContent) == DraftState.NONE) return null
        return fieldValue(card, field).trim().ifBlank { null }
    }

    /** Split prose into sentences and lines without changing any words (same rule as selective replies). */
    fun sentences(text: String): List<String> = text.split('\n')
        .flatMap { Regex("""(?<=[.!?])\s+""").split(it.trim()) }
        .map { it.trim() }.filter { it.isNotEmpty() }

    /**
     * Every active fact for [card], in fixed field order: for each field its active local choices, custom
     * answers, independent notes and (for work) the week grouped by activity id. Duplicate normalized
     * assertions within one owner are one fact; a stale generated draft is left out of active use; known
     * user corrections supersede older facts without deleting any text.
     */
    fun resolve(
        card: CharacterCard, options: Map<String, OptionFile> = emptyMap(),
        weekContent: WeekContent = WeekContent.EMPTY, corrections: List<String> = emptyList(),
        nameTokens: Set<String> = emptySet(), keptConflicts: Set<String> = emptySet(),
    ): List<EffectiveFact> =
        FIELDS.flatMap { fieldFacts(card, it, options, weekContent, corrections, nameTokens, keptConflicts) }

    /** Every field's facts (personality included), for suggestions, the profile source and export. */
    fun resolveAll(
        card: CharacterCard, options: Map<String, OptionFile> = emptyMap(),
        weekContent: WeekContent = WeekContent.EMPTY, corrections: List<String> = emptyList(),
        nameTokens: Set<String> = emptySet(), keptConflicts: Set<String> = emptySet(),
    ): List<EffectiveFact> =
        ALL_FIELDS.flatMap { fieldFacts(card, it, options, weekContent, corrections, nameTokens, keptConflicts) }

    /**
     * One field's facts with the conflict block applied: both sides of every unresolved contradiction are
     * flagged [EffectiveFact.conflicted] (and so are not [EffectiveFact.active]), while their text stays in
     * the card and editor. A kept conflict ([ConflictLedger]) or a resolution that removes one side clears it.
     */
    fun fieldFacts(
        card: CharacterCard, field: String, options: Map<String, OptionFile> = emptyMap(),
        weekContent: WeekContent = WeekContent.EMPTY, corrections: List<String> = emptyList(),
        nameTokens: Set<String> = emptySet(), keptConflicts: Set<String> = emptySet(),
    ): List<EffectiveFact> {
        val raw = rawFieldFacts(card, field, options, weekContent, corrections, nameTokens)
        if (raw.isEmpty()) return raw
        val blocked = blockedByContradictions(card, field, options, weekContent, keptConflicts)
        if (blocked.ids.isEmpty() && blocked.notes.isEmpty()) return raw
        return raw.map { f ->
            if (f.sourceId in blocked.ids || normalize(f.text) in blocked.notes) f.copy(conflicted = true) else f
        }
    }

    /** Facts before conflict blocking; contradictions are computed from this same read. */
    private fun rawFieldFacts(
        card: CharacterCard, field: String, options: Map<String, OptionFile> = emptyMap(),
        weekContent: WeekContent = WeekContent.EMPTY, corrections: List<String> = emptyList(),
        nameTokens: Set<String> = emptySet(),
    ): List<EffectiveFact> {
        val out = mutableListOf<EffectiveFact>()
        val seen = mutableSetOf<String>()
        fun add(sourceId: String, text: String, origin: FactOrigin, verified: Boolean = true) {
            val t = text.trim()
            if (t.isEmpty()) return
            if (!seen.add(normalize(t))) return
            out += EffectiveFact(field, sourceId, t, origin, verified = verified)
        }
        val state = draftState(card, field, options, weekContent)
        fun notes() {
            if (state == DraftState.CURRENT) return // generated prose is a presentation of the picks, not a vote
            if (state == DraftState.STALE) return // stale generated prose stays in history, out of active facts
            sentences(fieldValue(card, field)).forEachIndexed { i, s -> add("$field:note:$i", s, FactOrigin.NOTE) }
        }
        if (options.isEmpty()) {
            // No catalogue input: keep the prose-only read exactly as older callers expect.
            notes()
        } else if (field == "work" && workFromWeek(card, options, weekContent)) {
            notes()
            for (f in weekFacts(card, weekContent, options)) {
                if (seen.add(normalize(f.text))) out += f
            }
        } else {
            notes()
            val ids = card.picks[field].orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            for (id in ids) {
                val (text, origin) = pickAssertion(card, field, id, options)
                add("$field:pick:$id", text, origin, verified = origin != FactOrigin.UNVERIFIED)
            }
        }
        // Round 4, A8: approved supplemental details are stand-alone authored facts under their topic.
        for (d in card.additionalDetails[field].orEmpty()) {
            if (d.text.isNotBlank()) add("$field:add:${d.id}", d.text, FactOrigin.NOTE)
        }
        return out.map { f -> if (isSuperseded(f.text, corrections, nameTokens)) f.copy(superseded = true) else f }
    }

    private data class Blocked(val ids: Set<String> = emptySet(), val notes: Set<String> = emptySet())

    /** Source ids and normalized note texts in [field] disputed by an unkept contradiction. */
    private fun blockedByContradictions(
        card: CharacterCard, field: String, options: Map<String, OptionFile>, weekContent: WeekContent,
        keptConflicts: Set<String>,
    ): Blocked {
        val ids = mutableSetOf<String>()
        val notes = mutableSetOf<String>()
        for (c in contradictions(card, options, weekContent)) {
            if (conflictKey(c) in keptConflicts) continue
            when (c.kind) {
                "exclusive_picks" -> {
                    // Each pick is blocked under the field that owns it (a pair can span fields).
                    val fa = card.picks.entries.firstOrNull { c.a in it.value }?.key
                    val fb = card.picks.entries.firstOrNull { c.b in it.value }?.key
                    if (fa == field) ids += "$field:pick:${c.a}"
                    if (fb == field) ids += "$field:pick:${c.b}"
                }
                "note_and_pick" -> if (c.field == field) {
                    ids += c.a
                    notes += normalize(c.b)
                }
                "note_and_note" -> if (c.field == field) {
                    notes += normalize(c.a)
                    notes += normalize(c.b)
                }
            }
        }
        return Blocked(ids, notes)
    }

    private fun slotIds(text: String): Set<String> {
        val tokens = Words.tokens(text).toSet()
        return SLOTS.filter { (_, words) -> words.any { w -> tokens.any { t -> t == w || Words.stem(w) == t } } }
            .map { it.first }.toSet()
    }

    /**
     * Deterministic supersession (repair R-09): a correction hides a fact when they name the same domain slot
     * or share at least two substantive tokens other than the companion/user names. No single shared word can
     * delete an unrelated fact, and no free text is ever deleted: the fact is only flagged superseded.
     */
    fun isSuperseded(text: String, corrections: List<String>, nameTokens: Set<String>): Boolean {
        if (corrections.isEmpty()) return false
        val tokens = Words.tokens(text).toSet() - nameTokens
        val slots = slotIds(text)
        for (c in corrections) {
            val corrTokens = Words.tokens(c).toSet() - nameTokens
            if (slots.isNotEmpty() && slots.intersect(slotIds(c)).isNotEmpty()) return true
            if (tokens.intersect(corrTokens).size >= 2) return true
        }
        return false
    }

    /**
     * Conservative deterministic contradiction flags (never deletions): true exclusive pick pairs from the
     * central rules, and an authored note that uses an explicit replacement cue while sharing at least two
     * substantive words with a pick's assertion. Unrelated facts are never touched, and statements about
     * different explicit times (morning vs evening, one weekday vs another) are not treated as disputes.
     * [field] names the field the dispute belongs to; [a] and [b] are pick source ids, pick ids or note text.
     */
    data class Contradiction(val kind: String, val a: String, val b: String, val reason: String,
                             val field: String = "")

    /** Stable key for an explicitly kept conflict (the owner chose "Keep as written"). */
    fun conflictKey(c: Contradiction): String = "${c.kind}|${c.a}|${c.b}"

    private val REPLACEMENT_CUES = Regex(
        """\b(no longer|not anymore|used to|stopped|quit|rather than|instead of|actually)\b""", RegexOption.IGNORE_CASE)

    /** Explicit time or weekday qualifiers; two statements naming different ones are about different times. */
    private val TIME_WORDS = setOf(
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
        "mon", "tue", "tues", "wed", "thu", "thur", "thurs", "fri", "sat", "sun",
        "morning", "mornings", "evening", "evenings", "afternoon", "afternoons", "night", "nights",
        "early", "late", "weekday", "weekdays", "weekend", "weekends", "daily", "weekly",
    )

    private val TIME_WORDS_CANON = TIME_WORDS.map { it.removeSuffix("s") }.toSet()

    private fun timeQualifiers(text: String): Set<String> =
        Regex("""[\p{L}]+""").findAll(text.lowercase(Locale.ROOT)).map { it.value.removeSuffix("s") }
            .filter { it in TIME_WORDS_CANON }.toSet()

    /** True when both statements name an explicit time and none of those times agree. */
    private fun differentTimes(a: String, b: String): Boolean {
        val ta = timeQualifiers(a)
        val tb = timeQualifiers(b)
        return ta.isNotEmpty() && tb.isNotEmpty() && ta.intersect(tb).isEmpty()
    }

    fun contradictions(
        card: CharacterCard,
        options: Map<String, OptionFile> = emptyMap(),
        weekContent: WeekContent = WeekContent.EMPTY,
        crossRules: CrossOptionRules = CrossOptionRules(),
    ): List<Contradiction> {
        val out = mutableListOf<Contradiction>()
        val picked = card.picks.values.flatten().filter { it.isNotBlank() }.toSet()
        for ((a, b) in OptionFit.pickedConflicts(picked, options, crossRules)) {
            val fieldA = card.picks.entries.firstOrNull { a in it.value }?.key.orEmpty()
            val fieldB = card.picks.entries.firstOrNull { b in it.value }?.key.orEmpty()
            val reason = OptionRules.ruleReason(a, b, options, crossRules) ?: "These two picks are exclusive states."
            out += Contradiction("exclusive_picks", a, b, reason,
                field = if (fieldA == fieldB && fieldA.isNotEmpty()) fieldA else fieldA.ifEmpty { fieldB })
        }
        for (field in ALL_FIELDS) {
            val state = draftState(card, field, options, weekContent)
            // Round 4, A-D1 (D14): only authored prose is a note; generated draft prose (current or stale) is
            // a presentation of the picks, never an independent statement.
            if (state != DraftState.NONE) continue
            val picks = rawFieldFacts(card, field, options, weekContent)
                .filter { it.origin == FactOrigin.PICK || it.origin == FactOrigin.WEEK }
            val allNotes = sentences(fieldValue(card, field))
            val cueNotes = allNotes.filter { REPLACEMENT_CUES.containsMatchIn(it) }
            for (note in cueNotes) {
                val noteTokens = Words.tokens(note).toSet()
                for (pick in picks) {
                    if (differentTimes(note, pick.text)) continue
                    if (noteTokens.intersect(Words.tokens(pick.text).toSet()).size >= 2) {
                        out += Contradiction("note_and_pick", pick.sourceId, note,
                            "The note reads like a replacement of this pick.", field)
                        break
                    }
                }
            }
            // Conservative note-vs-note check: a replacement-cue note sharing two content words with another note.
            for (note in cueNotes) {
                val tokens = Words.tokens(note).toSet()
                for (other in allNotes) {
                    if (other == note) continue
                    if (differentTimes(note, other)) continue
                    if (tokens.intersect(Words.tokens(other).toSet()).size >= 2) {
                        out += Contradiction("note_and_note", note, other,
                            "Two notes read like replacements of one another.", field)
                        break
                    }
                }
            }
        }
        return out
    }

    /** Round 4, A5a: removes exactly one conflicting sentence from an authored note, leaving the rest. */
    fun archiveNote(card: CharacterCard, field: String, sentence: String): CharacterCard {
        val text = fieldValue(card, field)
        val target = sentence.trim()
        if (target.isEmpty()) return card
        val updated = if (text.contains(target)) {
            val idx = text.indexOf(target)
            val before = text.substring(0, idx).trimEnd()
            val after = text.substring(idx + target.length).trimStart()
            listOf(before, after).filter { it.isNotEmpty() }.joinToString(" ")
        } else {
            sentences(text).filterNot { it.trim() == target }.joinToString(" ")
        }
        return SuggestFields.apply(card, field, updated.trim())
    }

    /** Round 4, A5a: edits one conflicting note in place, keeping the field's other notes. */
    fun replaceNote(card: CharacterCard, field: String, oldSentence: String, newSentence: String): CharacterCard {
        val text = fieldValue(card, field)
        val old = oldSentence.trim()
        val replacement = newSentence.trim()
        if (replacement.isEmpty()) return archiveNote(card, field, old)
        val updated = if (old.isNotEmpty() && text.contains(old)) text.replaceFirst(old, replacement) else
            listOf(text.trim(), replacement).filter { it.isNotEmpty() }.joinToString(" ")
        return SuggestFields.apply(card, field, updated.trim())
    }

    /** Round 4, A5a: "Use my words" removes the conflicting pick (and its frequency) and keeps the note. */
    fun removePick(card: CharacterCard, field: String, id: String): CharacterCard {
        val next = card.picks + (field to card.picks[field].orEmpty().filterNot { it == id })
        val freq = if (field == "interests") card.interestFrequency - id else card.interestFrequency
        return card.copy(picks = next, interestFrequency = freq)
    }

    /**
     * The profile's structured source: pick ids, resolved text, active notes and the week grouped by
     * activity, in a deterministic order independent of map serialization, device locale and temporary draft
     * ids. Week groups are ordered by their content rather than by a draft-only activity id.
     */
    fun profileSource(
        card: CharacterCard, options: Map<String, OptionFile> = emptyMap(), weekContent: WeekContent = WeekContent.EMPTY,
        keptConflicts: Set<String> = emptySet(),
    ): String {
        val lines = mutableListOf<String>()
        for (field in ALL_FIELDS) {
            val facts = fieldFacts(card, field, options, weekContent, keptConflicts = keptConflicts).filter { it.active }
            if (facts.isEmpty()) continue
            if (field == "work" && workFromWeek(card, options, weekContent)) {
                val groups = facts.groupBy { it.owner }.values
                    .map { g -> g.joinToString("\n") { f -> "${f.origin.name}|${normalize(f.text)}" } }
                    .sorted()
                groups.forEach { lines += "week|$it" }
            } else {
                facts.forEach { f -> lines += "$field|${f.origin.name}|${f.sourceId}|${normalize(f.text)}" }
            }
        }
        return lines.joinToString("\n")
    }

    /**
     * Resolved public text for one field, used by export. When the card carries no structured input for the
     * field (or no catalogue was supplied), the authored prose stays exactly as it was.
     */
    fun publicText(
        card: CharacterCard, field: String, options: Map<String, OptionFile> = emptyMap(),
        weekContent: WeekContent = WeekContent.EMPTY, keptConflicts: Set<String> = emptySet(),
    ): String {
        val raw = fieldValue(card, field)
        val details = card.additionalDetails[field].orEmpty().map { it.text.trim() }.filter { it.isNotEmpty() }
        if (options.isEmpty()) {
            return if (details.isEmpty()) raw else (listOf(raw.trim()).filter { it.isNotEmpty() } + details).joinToString(" ")
        }
        if (!hasStructuredField(card, field, weekContent)) return raw
        val active = fieldFacts(card, field, options, weekContent, keptConflicts = keptConflicts).filter { it.active }
        if (active.isEmpty()) return ""
        return active.map { it.text }.distinctBy { normalize(it) }.joinToString(" ")
    }
}

/**
 * Round 4, A-D1 (D4): explicit "Keep as written" resolutions for disputed facts, kept beside the card like
 * the tag ledger. A kept conflict stops blocking both sides without deleting or rewriting any text; the
 * other resolutions (Use my words, archive/edit) remove one side, so no record is needed. A different-person
 * import or a life wipe clears it.
 */
object ConflictLedger {
    const val KEY = "draft.kept_conflicts"
    private val listSerializer = ListSerializer(String.serializer())

    fun read(store: Store): Set<String> = store.get(KEY)
        ?.let { runCatching { lenientJson.decodeFromString(listSerializer, it) }.getOrNull() }
        ?.toSet() ?: emptySet()

    fun write(store: Store, keys: Set<String>) =
        store.put(KEY, if (keys.isEmpty()) null else lenientJson.encodeToString(listSerializer, keys.sorted()))

    fun keep(store: Store, key: String): Set<String> =
        (read(store) + key).also { write(store, it) }

    fun clear(store: Store) = store.put(KEY, null)
}
