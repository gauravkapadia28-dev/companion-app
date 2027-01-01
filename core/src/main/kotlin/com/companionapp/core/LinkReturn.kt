package com.companionapp.core

import kotlinx.serialization.Serializable

/** Round 4, A8: one returned bundle's outcome; [applied] is true only for a new commit. */
data class LinkApplyResult(val status: LinkV2.Status, val applied: Boolean = false, val changeId: String? = null)

/**
 * Round 4, A8: a "supplemental detail" under a topic ("Additional details"), stand-alone and editable.
 * Adding, editing and removing bump its own version so conditional Undo leaves later changes alone.
 */
object SupplementalDetails {
    const val ID_PREFIX = "ad"
    private val NUMERIC_ID = Regex("^ad(\\d+)$")

    fun all(card: CharacterCard, topic: String): List<SupplementalDetail> = card.additionalDetails[topic].orEmpty()

    /**
     * Round 4, A-D3 (D12): IDs that appear more than once anywhere in the card (or a blank ID).
     * An ambiguous identity is reported and refused, never guessed past or silently merged.
     */
    fun duplicateIds(card: CharacterCard): List<String> {
        val seen = mutableSetOf<String>()
        val duplicate = linkedSetOf<String>()
        for (list in card.additionalDetails.values) {
            for (detail in list) {
                if (detail.id.isBlank()) { duplicate += "(blank)"; continue }
                if (!seen.add(detail.id)) duplicate += detail.id
            }
        }
        return duplicate.toList()
    }

    /** The highest numeric suffix of an `ad<N>` ID already in [card], or 0 when there is none. */
    fun highestSuffix(card: CharacterCard): Long =
        card.additionalDetails.values.flatten()
            .mapNotNull { NUMERIC_ID.matchEntire(it.id)?.groupValues?.get(1)?.toLongOrNull() }
            .maxOrNull() ?: 0L

    /** True when any topic in [card] already carries [id]. */
    fun hasId(card: CharacterCard, id: String): Boolean =
        card.additionalDetails.values.any { list -> list.any { it.id == id } }

    /** Finds an entry by its stable ID without relying on its current topic or wording. */
    fun find(card: CharacterCard, id: String): Pair<String, SupplementalDetail>? {
        for ((topic, list) in card.additionalDetails) {
            val detail = list.firstOrNull { it.id == id } ?: continue
            return topic to detail
        }
        return null
    }

    /** Moves one entry to another topic, preserving its ID and wording and advancing only its revision. */
    fun move(card: CharacterCard, fromTopic: String, toTopic: String, id: String): CharacterCard {
        require(fromTopic != toTopic) { "The source and destination topics must differ." }
        require(toTopic.isNotBlank()) { "A detail needs a destination topic." }
        val source = all(card, fromTopic)
        val detail = source.firstOrNull { it.id == id }
            ?: throw IllegalArgumentException("Detail $id is not in $fromTopic.")
        require(all(card, toTopic).none { it.id == id }) { "Duplicate detail ID: $id" }
        val remaining = source.filterNot { it.id == id }
        val map = card.additionalDetails.toMutableMap()
        if (remaining.isEmpty()) map.remove(fromTopic) else map[fromTopic] = remaining
        map[toTopic] = all(card, toTopic) + detail.copy(version = detail.version + 1)
        return card.copy(additionalDetails = map)
    }

    /** Renames a field without changing any entry ID, revision, text or link. Existing destinations are never merged. */
    fun renameTopic(card: CharacterCard, fromTopic: String, toTopic: String): CharacterCard {
        require(fromTopic != toTopic) { "The source and destination topics must differ." }
        require(toTopic.isNotBlank()) { "A field needs a name." }
        require(card.additionalDetails.containsKey(fromTopic)) { "Field $fromTopic does not exist." }
        require(!card.additionalDetails.containsKey(toTopic)) { "Field $toTopic already exists; refusing to merge fields." }
        val map = card.additionalDetails.toMutableMap()
        val entries = map.remove(fromTopic) ?: emptyList()
        map[toTopic] = entries
        return card.copy(additionalDetails = map)
    }

    /**
     * Round 4, A-D3 (D12): reserves every imported detail ID in [store] so a later local add or
     * approved return can never allocate the same ID. Joins an outer store transaction; the counter
     * only ever moves forward.
     */
    fun reserveIds(store: Store, card: CharacterCard) {
        store.transaction {
            val need = highestSuffix(card) + 1
            val current = store.get(LinkReturn.DETAIL_NEXT)?.toLongOrNull() ?: 1L
            if (need > current) store.put(LinkReturn.DETAIL_NEXT, need.toString())
        }
    }

    /**
     * Round 4, A-D3 (D12): the next collision-free `ad<N>` ID across the store counter, every detail
     * already on the card (existing and incoming records) and any ID taken by another topic.
     */
    fun nextDetailId(store: Store, card: CharacterCard): String = store.transaction {
        var next = store.get(LinkReturn.DETAIL_NEXT)?.toLongOrNull() ?: 1L
        next = maxOf(next, highestSuffix(card) + 1)
        var candidate = "$ID_PREFIX$next"
        while (hasId(card, candidate)) { next += 1; candidate = "$ID_PREFIX$next" }
        store.put(LinkReturn.DETAIL_NEXT, (next + 1).toString())
        candidate
    }

    /** Idempotently converts all legacy SupplementalDetails to ProfileEntries under deterministic topic fields and clears additionalDetails. */
    fun convertToProfileEntries(card: CharacterCard): CharacterCard {
        if (card.additionalDetails.values.all { it.isEmpty() }) return card
        var nextFields = card.profileFields
        var nextEntries = card.profileEntries
        for ((topic, list) in card.additionalDetails) {
            val mappedTopic = when (topic) {
                "work" -> Entry.Topic.WEEK.name
                "family" -> Entry.Topic.FAMILY.name
                "friends" -> Entry.Topic.FRIENDS.name
                "home" -> Entry.Topic.HOME.name
                "interests" -> Entry.Topic.INTERESTS.name
                "values" -> Entry.Topic.VALUES.name
                "personality" -> Entry.Topic.PERSONALITY.name
                "biography" -> Entry.Topic.LIFE_SO_FAR.name
                "appearance" -> Entry.Topic.LOOKS.name
                "relationship" -> Entry.Topic.RELATIONSHIP.name
                else -> EditorFields.topicFor(topic)?.name.orEmpty()
            }
            val fieldId = if (topic.isNotBlank()) "pf_supp_$topic" else ""
            if (topic.isNotBlank() && nextFields.none { it.id == fieldId }) {
                nextFields = nextFields + ProfileField(id = fieldId, label = "Additional details", topic = mappedTopic)
            }
            for (detail in list) {
                val entryId = "supp_${topic}_${detail.id}"
                if (nextEntries.any { it.id == entryId }) continue
                nextEntries = nextEntries + ProfileEntry(
                    id = entryId,
                    text = detail.text,
                    fieldId = fieldId,
                    note = if (detail.source.isNotBlank()) "Imported from $topic (${detail.source})" else "Moved from $topic",
                    tags = detail.tags,
                    version = detail.version,
                    at = detail.at,
                )
            }
        }
        return card.copy(profileFields = nextFields, profileEntries = nextEntries, additionalDetails = emptyMap())
    }

    fun add(
        card: CharacterCard, topic: String, id: String, text: String, at: Long,
        source: String = "", allowLegacyImport: Boolean = false,
    ): CharacterCard {
        require(allowLegacyImport) { "New supplemental details are disabled; add a ProfileEntry instead." }
        require(id.isNotBlank()) { "A detail needs an ID." }
        require(!hasId(card, id)) { "Duplicate detail ID: $id" }
        return card.copy(additionalDetails = card.additionalDetails + (topic to (all(card, topic) + SupplementalDetail(id, text, at, 0, source))))
    }

    /** Edits exactly one detail: its own version bumps; any other topic or item is untouched. */
    fun edit(card: CharacterCard, topic: String, id: String, text: String): CharacterCard {
        val list = all(card, topic)
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return card
        val updated = list.toMutableList()
        updated[index] = updated[index].copy(text = text, version = updated[index].version + 1)
        return card.copy(additionalDetails = card.additionalDetails + (topic to updated))
    }

    /** Sets one entry's own tags from comma-separated words. Its wording and revision stay as they were. */
    fun tag(card: CharacterCard, topic: String, id: String, typed: String): CharacterCard {
        val tags = typed.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        val list = all(card, topic)
        if (list.none { it.id == id && it.tags != tags }) return card
        return card.copy(additionalDetails = card.additionalDetails +
            (topic to list.map { if (it.id == id) it.copy(tags = tags) else it }))
    }

    /** Removes exactly one detail by its exact ID; a duplicate (if one ever existed) is never touched. */
    fun remove(card: CharacterCard, topic: String, id: String): CharacterCard {
        val list = all(card, topic)
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return card
        val remaining = list.toMutableList().also { it.removeAt(index) }
        val map = card.additionalDetails.toMutableMap()
        if (remaining.isEmpty()) map.remove(topic) else map[topic] = remaining
        return card.copy(additionalDetails = map)
    }
}

/**
 * Round 4, A8: the main-app half of the approved return path. It verifies the caller outside this
 * layer, checks local access, ceiling, strict JSON, shape, identity, receipt, busy state, acknowledged
 * base and every field token, then commits all changes, the receipt and one History entry in one
 * synchronous store transaction. A failed write rolls everything back; an exact replay is UNCHANGED.
 */
object LinkReturn {
    const val MEMVER_PREFIX = "companionlink.memver."
    const val DETAIL_NEXT = "detail.next_id"
    const val HISTORY_TITLE = "From Companion 2"
    const val HISTORY_SOURCE = "companion2"

    fun memoryVersion(store: Store, id: Long): Long = store.get(MEMVER_PREFIX + id)?.toLongOrNull() ?: 0L

    fun bumpMemoryVersion(store: Store, id: Long): Long {
        val next = memoryVersion(store, id) + 1
        store.put(MEMVER_PREFIX + id, next.toString())
        return next
    }

    /** The user-editable identity of a memory; strength decay, mentions and read counts are excluded. */
    fun memorySignature(m: Memory): String = listOf(
        m.kind, m.about, m.text, m.importance.toString(), m.pinned.toString(),
        m.neverForget.toString(), m.protected.toString(), m.eventAt?.toString() ?: "",
    ).joinToString("\u001f")

    /** Raw stored leaf of a writable field, before card-level resolution (used for exact Undo restore). */
    fun rawFieldValue(card: CharacterCard, field: String): String = when (field) {
        "pronouns" -> card.pronouns
        "userName" -> card.userName
        "voiceNotes" -> card.voice.notes
        "petPhrases" -> card.voice.petPhrases
        "personality" -> card.personality
        "values" -> card.values
        "interests" -> card.interests
        "appearance" -> card.appearance
        "biography" -> card.biography
        "home" -> card.home
        "family" -> card.family
        "friends" -> card.friends
        "work" -> card.work
        "replyPace" -> card.replyPace
        "usualMood" -> card.usualMood
        "fixTypos" -> card.fixTypos
        "relationshipKind" -> card.relationshipKind
        "relationship" -> card.relationship
        else -> ""
    }

    fun withRawField(card: CharacterCard, field: String, value: String): CharacterCard = when (field) {
        "pronouns" -> card.copy(pronouns = value)
        "userName" -> card.copy(userName = value)
        "voiceNotes" -> card.copy(voice = card.voice.copy(notes = value))
        "petPhrases" -> card.copy(voice = card.voice.copy(petPhrases = value))
        "personality" -> card.copy(personality = value)
        "values" -> card.copy(values = value)
        "interests" -> card.copy(interests = value)
        "appearance" -> card.copy(appearance = value)
        "biography" -> card.copy(biography = value)
        "home" -> card.copy(home = value)
        "family" -> card.copy(family = value)
        "friends" -> card.copy(friends = value)
        "work" -> card.copy(work = value)
        "replyPace" -> card.copy(replyPace = value)
        "usualMood" -> card.copy(usualMood = value)
        "fixTypos" -> card.copy(fixTypos = value)
        "relationshipKind" -> card.copy(relationshipKind = value)
        "relationship" -> card.copy(relationship = value)
        else -> card
    }

    /**
     * Applies one approved return after the Android caller check. A concurrent return or an unresolved
     * forward attempt returns BUSY. Round 4, A8: exact bytes, strict members and operation exclusivity are
     * verified before any store access, then identity and active grant, receipt and exact fingerprint,
     * unresolved/freshness rules and every eligibility check run again under the one serialized store
     * transaction that also commits effects, revisions, receipt and conditional Undo state together.
     * A failed member leaves zero partial effects.
     */
    fun apply(
        engine: CompanionEngine, generation: Long, raw: ByteArray, now: Long = engine.clock.now(),
        postCommit: (() -> Unit)? = null,
    ): LinkApplyResult {
        if (!LinkState.lock.tryLock()) return LinkApplyResult(LinkV2.Status.BUSY)
        try {
            val store = engine.store
            // L1 order is fixed: local access and readiness, then byte ceiling, strict JSON (actual bytes,
            // strict members and operation exclusivity), structure, identity, replay, then freshness.
            val grant = LinkState.activeGrant(store, generation) ?: return LinkApplyResult(LinkV2.Status.OFF)
            if (raw.size > LinkV2.MAX_RETURN_BYTES) return LinkApplyResult(LinkV2.Status.TOO_LARGE)
            val packet = when (val parsed = LinkV2.parseReturn(raw)) {
                is LinkV2.ReturnParse.Ok -> parsed.packet
                LinkV2.ReturnParse.TooLarge -> return LinkApplyResult(LinkV2.Status.TOO_LARGE)
                LinkV2.ReturnParse.Unsupported -> return LinkApplyResult(LinkV2.Status.UNSUPPORTED)
                LinkV2.ReturnParse.Invalid -> return LinkApplyResult(LinkV2.Status.INVALID)
            }
            val fingerprint = LinkState.sha256Hex(raw)
            val person = LinkState.person(store) ?: grant.person
            if (packet.person != person || packet.person != grant.person) return LinkApplyResult(LinkV2.Status.WRONG_PERSON)
            if (packet.grant != grant.id) return LinkApplyResult(LinkV2.Status.OFF)

            var applied = false
            var changeId: String? = null
            val status = try {
                store.transaction {
                    // One serialized transaction: every mutable gate is rechecked before any write, and
                    // effects, revisions, the receipt and the conditional Undo state commit together.
                    val liveGrant = LinkState.activeGrant(store, generation)
                    if (liveGrant == null || liveGrant.id != grant.id || liveGrant.person != grant.person) {
                        return@transaction LinkV2.Status.OFF
                    }
                    val livePerson = LinkState.person(store) ?: grant.person
                    if (packet.person != livePerson || packet.person != liveGrant.person) {
                        return@transaction LinkV2.Status.WRONG_PERSON
                    }
                    // Receipts come before freshness: an exact applied retry stays UNCHANGED even after
                    // Undo or a new base, and the fingerprint is over the exact received bytes.
                    LinkState.receipt(store, liveGrant.id, packet.transfer)?.let { rec ->
                        return@transaction if (rec.fingerprint == fingerprint) LinkV2.Status.UNCHANGED else LinkV2.Status.INVALID
                    }
                    if (LinkSender.unresolved(store)) return@transaction LinkV2.Status.BUSY
                    val ack = LinkState.acknowledgedBase(store, livePerson, liveGrant.id) ?: return@transaction LinkV2.Status.STALE
                    if (packet.base != ack) return@transaction LinkV2.Status.STALE
                    val card = engine.character()
                    // LinkCapabilities stays the final authority for the current token, a custom relationship
                    // label, protected selections and their linked consequences.
                    for (change in packet.changes) {
                        if (!LinkCapabilities.tokenMatches(store, card, livePerson, liveGrant, change.field, change.token, engine.behaviour().options, engine.behaviour().weekContent, engine.behaviour().tags.tags)) {
                            return@transaction LinkV2.Status.STALE
                        }
                    }
                    val rel = packet.relationship
                    if (rel is LinkV2.ReturnRelationship.Kind &&
                        !LinkCapabilities.tokenMatches(store, card, livePerson, liveGrant, "relationshipKind", rel.token, engine.behaviour().options, engine.behaviour().weekContent, engine.behaviour().tags.tags)
                    ) return@transaction LinkV2.Status.STALE
                    val id = commit(store, engine, card, packet, liveGrant, livePerson, fingerprint, now)
                    applied = true
                    changeId = id
                    LinkV2.Status.APPLIED
                }
            } catch (_: Throwable) {
                // The store transaction rolled back: zero partial effects and no receipt.
                LinkV2.Status.STORAGE
            }
            if (applied) runCatching { postCommit?.invoke() }
            return LinkApplyResult(status, applied, changeId)
        } finally {
            LinkState.lock.unlock()
        }
    }

    /**
     * The single write inside a store transaction: scalars, supplemental details, added memory and the
     * relationship note (after the memory, so a failure before the note exercises the whole rollback),
     * then one History entry and the durable receipt. No suspension and no logging of raw content.
     */
    private fun commit(
        store: Store, engine: CompanionEngine, card: CharacterCard, packet: LinkV2.ReturnPacket,
        grant: LinkGrant, person: String, fingerprint: String, now: Long,
    ): String {
        var updated = card
        val undoFields = mutableListOf<LinkUndoField>()
        val undoDetails = mutableListOf<LinkUndoDetail>()
        val undoNotes = mutableListOf<LinkUndoNote>()
        val undoMemories = mutableListOf<LinkUndoMemory>()
        val lines = mutableListOf<String>()

        for (change in packet.changes) {
            if (change.field.startsWith("add_")) {
                val topic = change.field.removePrefix("add_")
                // Round 4, A-D3 (D12): collision-free with imported/local detail IDs, never reusing one.
                val detailId = SupplementalDetails.nextDetailId(store, updated)
                updated = SupplementalDetails.add(updated, topic, detailId, change.value, now, "companion2", allowLegacyImport = true)
                undoDetails += LinkUndoDetail(topic, detailId, change.value, 0)
                lines += "Additional $topic detail added"
            } else {
                val before = rawFieldValue(card, change.field)
                updated = withRawField(updated, change.field, change.value)
                undoFields += LinkUndoField(change.field, before, change.value)
                lines += "${change.field} changed"
            }
        }
        val relationship = packet.relationship
        if (relationship is LinkV2.ReturnRelationship.Kind) {
            val before = rawFieldValue(card, "relationshipKind")
            updated = withRawField(updated, "relationshipKind", relationship.kind)
            undoFields += LinkUndoField("relationshipKind", before, relationship.kind)
            lines += "relationshipKind changed"
            // Only a one-word label reaches here (a custom one gets no token), and the old one would contradict the kind.
            val label = card.relationship.trim()
            if (label.isNotBlank() && !label.equals(relationship.kind, ignoreCase = true)) {
                updated = withRawField(updated, "relationship", relationship.kind)
                undoFields += LinkUndoField("relationship", card.relationship, relationship.kind)
            }
        }
        if (updated != card) {
            // A refused Boolean save is an error, never an empty successful change.
            if (!engine.saveCharacter(updated)) error("The saved companion couldn't be read.")
        }
        val fieldsWithVersions = undoFields.map { it.copy(afterVersion = LinkState.fieldVersion(store, it.field)) }

        packet.memory?.let { text ->
            val memId = engine.memory.addByYou(text, Memory.KIND_FACT, "Us together", 6)
            val saved = store.memory(memId) ?: error("Memory missing after insert.")
            undoMemories += LinkUndoMemory(memId, memorySignature(saved), memoryVersion(store, memId))
            lines += "Memory added"
        }
        if (relationship is LinkV2.ReturnRelationship.Note) {
            val note = UsNotes.add(store, relationship.text, now, "companion2") ?: error("Note refused.")
            undoNotes += LinkUndoNote(note.id, note.text, note.version)
            lines += "About us note added"
        }

        val id = engine.evolution.nextChangeId()
        val change = ChangeSet(
            id = id, at = now, title = HISTORY_TITLE, source = HISTORY_SOURCE,
            lines = lines.distinct(),
            linkUndo = LinkUndo(grant.id, packet.transfer, fieldsWithVersions, undoMemories, undoNotes, undoDetails),
        )
        engine.evolution.recordLinkChange(change)
        LinkState.saveReceipt(
            store,
            LinkReceipt(person = person, grant = grant.id, direction = "return", transfer = packet.transfer,
                fingerprint = fingerprint, base = packet.base, appliedAt = now),
        )
        return id
    }
}
