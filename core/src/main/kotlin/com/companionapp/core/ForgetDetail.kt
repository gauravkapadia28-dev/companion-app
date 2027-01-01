package com.companionapp.core

/** What forgetting one detail would do, shown before anything changes. */
data class ForgetPreview(
    /** What they keep, as they will remember it. */
    val keep: List<String>,
    /** Memories that go altogether, because they only make sense with the detail. */
    val drop: List<String>,
    /** Things to follow up that would be cancelled. */
    val reminders: List<OpenLoop>,
    /** Messages they had planned to send first that would be dropped. */
    val plannedMessages: Int,
    /** Reminders they asked for that would be cancelled. */
    val requested: List<Reminder> = emptyList(),
)

sealed interface UndoForget {
    data class Restored(val memories: List<Memory>) : UndoForget
    /** The message it came from says something else now. Nothing is restored until the person agrees the wording. */
    data class Review(val messageId: Long, val text: String) : UndoForget
    /** Nothing that established it is left. The person can give the detail themselves. */
    data object SourceGone : UndoForget
    data object NotForgotten : UndoForget
}

/** Forgetting one part of a memory, and taking that back. All of it happens on the phone, in one save. */
class DetailForgetting(private val store: Store, private val clock: Clock) {
    private val names get() = runCatching {
        (lenientJson.parseToJsonElement(store.get(CompanionEngine.KEY_CHARACTER).orEmpty()) as? kotlinx.serialization.json.JsonObject)
            ?.let { card -> listOf("name", "userName").flatMap { ExclusionWords.of(card[it].asText()) } }
    }.getOrNull().orEmpty().toSet()

    /** The parts of [m] that can be forgotten without losing the rest. */
    fun detailsOf(m: Memory): List<MemoryDetail> {
        val out = mutableListOf<MemoryDetail>()
        SpokenTimes.find(m.text).filter { !it.loose || it.minute % 60 != 0 }.forEach {
            val digits = m.text.substring(it.range)
            out += MemoryDetail(DetailKind.TIME, it.minute.toString(), digits)
        }
        val taken = names
        NAMED.findAll(m.text).map { it.groupValues[1] }.forEach { out += MemoryDetail(DetailKind.NAME, it, it) }
        KIN.findAll(m.text).map { it.groupValues[1] }.forEach { out += MemoryDetail(DetailKind.NAME, it, it) }
        PLACE.findAll(m.text).map { it.groupValues[1] }.forEach { out += MemoryDetail(DetailKind.PLACE, it, it) }
        return out.filter { d -> d.kind == DetailKind.TIME || ExclusionWords.of(d.value).none { it in taken } }
            .distinctBy { it.value.lowercase() }
    }

    private class Plan(
        val exclusion: Exclusion, val rewritten: List<Pair<Memory, String>>, val gone: List<Memory>,
        val loops: List<OpenLoop>, val openings: List<Opening>, val summaries: List<Summary>, val waiting: List<Message>,
        val reminders: List<Reminder>,
    )

    private fun plan(memoryId: Long, detail: MemoryDetail): Plan? {
        val m = store.memory(memoryId) ?: return null
        val now = clock.now()
        val valueWords = if (detail.kind == DetailKind.TIME) emptySet() else ExclusionWords.of(detail.value)
        // Another detail in the same memory has its own sentence; the subject is what this one is about.
        val near = m.text.split(Regex("""(?<=[.!?;])\s+""")).firstOrNull { detail.shown in it } ?: m.text
        val subject = ExclusionWords.subject(near, valueWords)
            .ifEmpty { ExclusionWords.subject(m.text + " " + m.about, valueWords) }
        if (subject.isEmpty() && detail.kind != DetailKind.NAME) return null
        val messages = store.messagesAfter(0)
        val values = setOf(detail.value) + if (detail.kind != DetailKind.TIME) emptySet() else
            (messages.filter { it.role == Role.USER }.map { it.text } + store.memories().map { it.text } +
                MemoryClaims(store, clock) { x, _ -> x }.stored(memoryId).map { it.text })
                .flatMap { Exclusions.valuesIn(it, subject) }
        val draft = Exclusion(id = 0, kind = detail.kind, about = m.about.ifBlank { m.text }, subject = subject, values = values, at = now)
        return plan(draft, m)
    }

    /** What keeping to [draft] changes. [m] is the memory the person chose, when they chose one. */
    private fun plan(draft: Exclusion, m: Memory?): Plan? {
        val rule = Exclusions.rule(draft, names) ?: return null
        val now = clock.now()
        val kind = draft.kind
        val subject = draft.subject
        val values = draft.values - draft.relearned
        val messages = store.messagesAfter(0)
        val guard = ExclusionGuard(0, listOf(rule), emptyList())
        val memories = store.memories()
        val touched = memories.filter { guard.states(it.text) || it.id == m?.id }
        val rewritten = mutableListOf<Pair<Memory, String>>()
        val gone = mutableListOf<Memory>()
        for (t in touched) {
            val left = without(t.text, kind, values, guard)
            if (left == null) gone += t else rewritten += t to left
        }
        // A guess worked out from the detail falls with it, and so does anything worked out from that guess.
        // The person's own words stand by themselves.
        val roots = touched.map { it.id }.toMutableSet()
        do {
            val next = memories.filter { d ->
                d.id !in roots && d.source != Memory.SOURCE_YOU && d.derivedFrom.any { it in roots } && d.sourceIds.isEmpty() &&
                    (d.derivedFrom.any { p -> gone.any { it.id == p } } ||
                        if (kind == DetailKind.TIME) SpokenTimes.find(d.text).isNotEmpty() else guard.states(d.text))
            }
            gone += next
            roots += next.map { it.id }
        } while (next.isNotEmpty())
        val goneGuards = guardWith(rule, gone)
        val loops = store.records(Loops.KIND).mapNotNull { (_, json) ->
            runCatching { lenientJson.decodeFromString(OpenLoop.serializer(), json) }.getOrNull()
        }.filter { l ->
            // The time of a reminder about the subject gives the detail away, whatever its words are.
            l.state in setOf("open", "muted") && l.storyId.isBlank() && (goneGuards.states("${l.what} ${l.dueText}") ||
                kind == DetailKind.TIME && ExclusionWords.of(l.what).any { it in subject } && SpokenTimes.find(l.dueText).isNotEmpty())
        }
        val loopIds = loops.map { it.id }.toSet()
        val openings = store.records(Outreach.K_OPENING).mapNotNull { (_, json) ->
            runCatching { lenientJson.decodeFromString(Opening.serializer(), json) }.getOrNull()
        }.filter { o ->
            o.status == "pending" && (o.thread in loopIds || goneGuards.states((listOf(o.topic, o.why) + o.bubbles).joinToString("\n")))
        }
        val reminders = Reminders(store, clock).active().filter { r ->
            r.planId in loopIds || goneGuards.states("${r.about}\n${r.text}\n${r.about} ${r.timeWords}\n${r.condition}") ||
                kind == DetailKind.TIME && ExclusionWords.of("${r.about} ${r.text}").any { it in subject }
        }
        val waiting = messages.filter { it.role == Role.COMPANION && it.deliverAt > now && goneGuards.states(it.text) }
        return Plan(
            draft.copy(
                held = draft.held + rewritten.filter { (t, left) -> left != t.text }.map { (t, left) -> HeldMemory.of(t, left) } + gone.map { HeldMemory.of(it, "") },
                sources = (draft.sources + touched.flatMap { it.sourceIds } + messages.filter { it.role == Role.USER && guard.states(it.text) }.map { it.id })
                    .distinct().filter { id -> store.message(id)?.let { it.role == Role.USER && guard.states(it.text) } == true },
            ),
            rewritten, gone, loops, openings, store.summaries().filter { goneGuards.states(it.text) }, waiting, reminders,
        )
    }

    private fun guardWith(rule: ExclusionRule, gone: List<Memory>) =
        ExclusionGuard(0, listOf(rule) + gone.map { WholeRule(it.text, it.about) { false } }, emptyList())

    fun preview(memoryId: Long, detail: MemoryDetail): ForgetPreview? = plan(memoryId, detail)?.let { p ->
        ForgetPreview(p.rewritten.map { it.second }, p.gone.map { it.text }, p.loops, p.openings.size, p.reminders)
    }

    /**
     * Forgets [detail] of the memory, wherever it was said. Nothing is acknowledged unless all of it saved.
     * Returns the exclusion's ID, or null when there is nothing to forget.
     */
    @Synchronized
    fun forget(memoryId: Long, detail: MemoryDetail): Long? = store.transaction {
        val p = plan(memoryId, detail) ?: return@transaction null
        carryOut(p, Exclusions.nextId(store)).also { Exclusions.bump(store) }
    }

    /** Keeps to [e], forgotten somewhere else, here too. [e] has its own ID in this store. Call inside a transaction. */
    internal fun keepTo(e: Exclusion) {
        val p = plan(e, null)
        if (p == null) Exclusions.save(store, e) else carryOut(p, e.id)
    }

    private fun carryOut(p: Plan, id: Long): Long {
        val now = clock.now()
        val named = if (p.exclusion.kind == DetailKind.TIME) emptySet() else p.exclusion.values
        val tombstones = mutableMapOf<Long, Long>()
        for (m in p.gone) {
            // A memory that said the detail is covered by the exclusion; a guess that only leaned on it needs its own.
            if (m.derivedFrom.isNotEmpty() && m.source != Memory.SOURCE_YOU)
                tombstones[m.id] = store.addTombstone(Tombstone(text = m.text, about = m.about, deletedAt = now))
        }
        store.deleteMemories(p.gone.map { it.id })
        p.gone.forEach { store.index().purgeIndexFor(IndexItemType.MEMORY, it.id) }
        val reindexed = mutableListOf<Memory>()
        for ((m, left) in p.rewritten) if (left != m.text) {
            val about = if (named.any { it.lowercase() in m.about.lowercase() }) "" else m.about
            val rewritten = m.copy(text = left, about = about, updatedAt = now, embedding = null, embedModel = null,
                version = m.version + 1)
            store.updateMemory(rewritten)
            reindexed += rewritten
        } else reindexed += m
        p.summaries.forEach { s ->
            store.updateSummary(s.copy(needsRewrite = true, embedding = null, embedModel = null))
            store.index().purgeIndexFor(IndexItemType.SUMMARY, s.id)
        }
        p.loops.forEach { l ->
            store.putRecord(Loops.KIND, l.id, lenientJson.encodeToString(OpenLoop.serializer(),
                l.copy(state = "cancelled", closedAt = now, updatedAt = now, needsReread = false)))
        }
        Reminders(store, clock).let { all ->
            // Its time would give the detail away, so that goes too.
            p.reminders.forEach { all.close(it.copy(timeWords = ""), Reminder.CANCELLED, ReminderWhy.FORGOTTEN, now) }
        }
        p.openings.forEach { o ->
            store.putRecord(Outreach.K_OPENING, o.id, lenientJson.encodeToString(Opening.serializer(),
                o.copy(status = "dropped", note = FORGOTTEN_NOTE)))
        }
        p.waiting.forEach { store.updateMessage(it.copy(deletedAt = now)) }
        Exclusions.save(store, p.exclusion.copy(id = id, summariesFlagged = p.exclusion.summariesFlagged + p.summaries.filter { !it.needsRewrite }.map { it.id },
            held = p.exclusion.held.map { it.copy(tombstoneId = tombstones[it.id] ?: it.tombstoneId) }))
        val guard = Exclusions.guard(store)
        MemoryConsolidator(store, clock).let { consolidator ->
            reindexed.forEach { consolidator.indexMemory(it, guard) }
        }
        val bonds = BondLedger(store, clock)
        for (msgId in p.exclusion.sources) {
            val safe = store.message(msgId)?.let { guard.usable(it.text) }
            if (safe == null) store.index().purgeIndexFor(IndexItemType.MSG, msgId)
            else store.index().upsertFts(IndexItemType.MSG, msgId, "", safe, "")
            bonds.revertForMessage(msgId, now)
        }
        val goneIds = p.gone.map { it.id }.toSet()
        val droppedSummaries = p.summaries.map { it.id }.toSet()
        val provenances = linkedMapOf<Long, ExchangeProvenance>()
        for (goneId in goneIds) {
            for (prov in store.index().provenancesReferencingMemory(goneId)) {
                provenances[prov.exchangeId] = prov
            }
        }
        for (prov in provenances.values) {
            val updated = prov.copy(
                memoryRefs = prov.memoryRefs.map { ref ->
                    if (ref.id in goneIds) MemoryRefRecord(id = -1L, version = 0, recollection = "REDACTED", score = 0.0)
                    else ref
                },
                summaryIds = prov.summaryIds.filter { it !in droppedSummaries },
            )
            if (updated != prov) store.index().saveProvenance(updated)
        }
        return id
    }

    /** What the message a forgotten detail came from says now, if it no longer says what was forgotten. */
    private fun support(e: Exclusion): UndoForget? {
        val sourced = e.held.filter { it.source != Memory.SOURCE_YOU && it.tombstoneId == null }
        if (sourced.isEmpty() || e.sources.isEmpty() && sourced.all { it.sourceIds.isEmpty() }) return null
        val rule = Exclusions.rule(e.copy(relearned = emptySet()), names) ?: return null
        val guard = ExclusionGuard(0, listOf(rule), emptyList())
        val held = sourced.first()
        val heldValues = SpokenTimes.find(held.text).map { it.minute }.toSet()
        val live = e.sources.mapNotNull { store.message(it) }.filter { it.deletedAt == null }
        fun same(m: Message) = guard.states(m.text) &&
            (e.kind != DetailKind.TIME || SpokenTimes.find(m.text).any { it.minute in heldValues })
        if (live.any(::same)) return null
        val changed = live.filter { m -> ExclusionWords.of(m.text).any { it in e.subject } || guard.states(m.text) }.maxByOrNull { it.id }
        return changed?.let { UndoForget.Review(it.id, it.text) } ?: UndoForget.SourceGone
    }

    /**
     * Takes back one forget, once its sources still say it. Other things forgotten stay forgotten, cancelled
     * reminders stay cancelled, and a memory edited since keeps the edit.
     */
    @Synchronized
    fun undo(exclusionId: Long): UndoForget = store.transaction {
        val e = Exclusions.get(store, exclusionId) ?: return@transaction UndoForget.NotForgotten
        support(e)?.let { return@transaction it }
        Exclusions.remove(store, e.id)
        e.held.mapNotNull { it.tombstoneId }.forEach { store.deleteTombstone(it) }
        val others = Exclusions.guard(store)
        val restored = mutableListOf<Memory>()
        for (h in e.held) {
            // Something else forgotten in the same memory stays out of it.
            val text = restorable(h.text, others) ?: continue
            val current = store.memoriesIncludingPending().firstOrNull { it.id == h.id }
            if (current == null) {
                if (h.left.isNotBlank()) continue // Deleted since, on purpose.
                store.restoreMemory(h.memory().copy(text = text))
            } else if (current.text == h.left) {
                store.updateMemory(current.copy(text = text, about = h.about, updatedAt = h.updatedAt, embedding = null, embedModel = null))
            } else continue
            store.memory(h.id)?.let { restored += it }
        }
        Exclusions.bump(store)
        val guard = Exclusions.guard(store)
        MemoryConsolidator(store, clock).let { consolidator -> restored.forEach { consolidator.indexMemory(it, guard) } }
        clearFlags(store, e.summariesFlagged)
        UndoForget.Restored(restored)
    }

    private fun restorable(text: String, others: ExclusionGuard): String? {
        if (!others.states(text)) return text
        var out = text
        for (e in Exclusions.all(store)) {
            val rule = Exclusions.rule(e, names) ?: continue
            out = without(out, e.kind, e.values - e.relearned, ExclusionGuard(0, listOf(rule), emptyList())) ?: return null
        }
        return out.takeIf { !others.states(it) }
    }

    /**
     * The person settled what the detail is now, after [UndoForget.Review] or [UndoForget.SourceGone]. Their wording
     * replaces the memory. What it used to be stays forgotten.
     */
    @Synchronized
    fun settle(exclusionId: Long, text: String): Memory? = store.transaction {
        val e = Exclusions.get(store, exclusionId) ?: return@transaction null
        val h = e.held.firstOrNull { it.tombstoneId == null } ?: return@transaction null
        val wording = text.trim().take(280).ifBlank { return@transaction null }
        val now = clock.now()
        val given = when (e.kind) {
            DetailKind.TIME -> SpokenTimes.find(wording).map { it.minute.toString() }.toSet()
            else -> e.values.filter { it.lowercase() in wording.lowercase() }.toSet()
        }
        val old = Exclusions.valuesIn(h.text, e.subject)
        Exclusions.save(store, e.copy(values = e.values + old, relearned = e.relearned + given,
            learnAfterMessage = store.messagesAfter(0).maxOfOrNull { it.id } ?: 0L))
        val base = store.memoriesIncludingPending().firstOrNull { it.id == h.id }
        val next = (base ?: h.memory()).copy(text = wording, source = Memory.SOURCE_YOU, updatedAt = now, lastUsedAt = now,
            embedding = null, embedModel = null)
        if (base == null) store.restoreMemory(next) else store.updateMemory(next)
        Exclusions.bump(store)
        MemoryConsolidator(store, clock).indexMemory(next, Exclusions.guard(store))
        store.memory(h.id)
    }

    /** Lets a new message establish the detail again. What was said before now stays forgotten. */
    @Synchronized
    fun letLearnAgain(exclusionId: Long): Boolean = store.transaction {
        val e = Exclusions.get(store, exclusionId) ?: return@transaction false
        if (e.canLearnAgain) return@transaction true
        // Read once more first, so a value said while it was forgotten counts as said before now.
        Exclusions.guard(store)
        val kept = Exclusions.get(store, exclusionId) ?: e
        Exclusions.save(store, kept.copy(learnAfterMessage = store.messagesAfter(0).maxOfOrNull { it.id } ?: 0L))
        Exclusions.bump(store)
        true
    }

    /** [text] with the detail cut out, or null when what is left doesn't stand alone or still gives it away. */
    private fun without(text: String, kind: DetailKind, values: Set<String>, guard: ExclusionGuard): String? {
        if (!guard.states(text)) return text
        val cut = when (kind) {
            DetailKind.TIME -> {
                val minutes = values.mapNotNull { it.toIntOrNull() }.toSet()
                var out = text
                for (t in SpokenTimes.find(text).filter { it.minute in minutes }.sortedByDescending { it.range.first }) {
                    val before = out.substring(0, t.range.first).replace(LEADING, "")
                    out = before + out.substring(t.range.last + 1).replace(HALF_DAY, "")
                }
                out
            }
            else -> values.fold(text) { acc, v ->
                acc.replace(Regex("""\s*\b(?:(?:is|was)\s+)?(?:called|named|in|at|near|from|to|around|on|by|is)\s+(?:the\s+)?${Regex.escape(v)}\b""", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("""\b${Regex.escape(v)}\b""", RegexOption.IGNORE_CASE), "")
            }
        }.replace(Regex("""\s{2,}"""), " ").replace(Regex("""\s+([,.;!?])"""), "$1").trim().trimEnd(',', ';')
        return cut.takeIf { ExclusionWords.of(it).size >= 2 && !guard.states(it) }
    }

    companion object {
        const val FORGOTTEN_NOTE = "you asked them to forget what it was about"
        private val LEADING = Regex("""\s*\b(?:at|by|around|about|for|from|before|after|till|until)\s*$""", RegexOption.IGNORE_CASE)
        private val HALF_DAY = Regex("""^\s*(?:a\.?m\.?|p\.?m\.?)(?!\p{L})""", RegexOption.IGNORE_CASE)
        private val NAMED = Regex("""\b(?:called|named|name is)\s+(\p{Lu}[\p{L}'’-]+(?: \p{Lu}[\p{L}'’-]+)?)""")
        private val KIN = Regex("""\b(?:sister|brother|mother|mum|mom|father|dad|son|daughter|wife|husband|partner|boyfriend|girlfriend|friend|cousin|aunt|uncle|boss|colleague|ex|dog|cat)\s+(\p{Lu}[\p{L}'’-]+)""")
        private val PLACE = Regex("""\b(?:in|at|near|from|to)\s+(?:the\s+)?(\p{Lu}[\p{L}'’-]+(?: \p{Lu}[\p{L}'’-]+)*)""")

        /** Brings back flagged summaries unless something still forgotten is in them. */
        internal fun clearFlags(store: Store, ids: Collection<Long>) {
            if (ids.isEmpty()) return
            val guard = Exclusions.guard(store)
            store.summaries().filter { it.id in ids && it.needsRewrite && !guard.states(it.text) }
                .forEach { store.updateSummary(it.copy(needsRewrite = false)) }
        }
    }
}
