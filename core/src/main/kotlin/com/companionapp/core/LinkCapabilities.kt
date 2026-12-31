package com.companionapp.core

/**
 * Round 4, A7.3: the edit capability map built from the same read view as the displayed profile.
 * A writable field has its own version bound to this person, grant and exact saved value plus its
 * dependencies; changing an unrelated memory never invalidates it, while changing the tags that own
 * an enum setting does. A field without a token is read-only.
 */
object LinkCapabilities {
    /** Every field whose local change bumps its own version. */
    val TRACKED_FIELDS: List<String> =
        LinkV2.FREE_TEXT_LIMITS.keys.toList() + LinkV2.ENUM_VALUES.keys.toList() +
            listOf("relationshipKind") + LinkV2.ADD_TOPICS.map { "add_$it" }

    /** Token order in the forward edit map: replacements, enums, kind, then additions. */
    val TOKEN_FIELDS: List<String> =
        LinkV2.FREE_TEXT_LIMITS.keys.toList() + listOf("replyPace", "usualMood", "fixTypos", "relationshipKind") +
            LinkV2.ADD_TOPICS.map { "add_$it" }

    val FORWARD_FIELDS = listOf(
        "age", "pronouns", "userName", "city", "relationship", "relationshipKind", "stage", "work", "home",
        "family", "friends", "personality", "tags", "values", "interests", "biography", "appearance",
        "voiceNotes", "petPhrases", "samples", "neverWords", "neverDo", "usualMood", "replyPace", "textsFirst", "fixTypos",
    )

    data class Capability(
        val field: String,
        val eligible: Boolean,
        val fingerprint: String,
        val version: Long,
        val token: String? = null,
    )

    data class Current(
        val capabilities: Map<String, Capability>,
        /** The sparse forward fields map (nonblank plain values). */
        val fields: Map<String, String>,
        /** The edit map emitted on the wire (only eligible fields, with their tokens). */
        val edit: Map<String, String>,
        /** Next global token number and the records to persist when the snapshot is captured. */
        val next: Long = 1,
        val records: Map<String, LinkFieldToken> = emptyMap(),
    )

    fun resolvedKind(card: CharacterCard): String =
        card.relationshipKind.trim().ifBlank { CardMigration.relationshipKind(card.relationship) }

    fun forwardFields(card: CharacterCard): Map<String, String> {
        val values = linkedMapOf(
            "age" to card.age, "pronouns" to card.pronouns, "userName" to card.userName, "city" to card.city,
            "relationship" to card.relationship, "relationshipKind" to (if (card.relationship.isBlank()) BondWords.kind(card) else resolvedKind(card)),
            "stage" to card.stage.ifBlank { "middle" }, "work" to card.work, "home" to card.home,
            "family" to card.family, "friends" to card.friends, "personality" to card.personality,
            "tags" to card.tags, "values" to card.values, "interests" to card.interests,
            "biography" to card.biography, "appearance" to card.appearance,
            "voiceNotes" to card.voice.notes, "petPhrases" to card.voice.petPhrases,
            "samples" to card.samples, "neverWords" to card.neverWords, "neverDo" to card.neverDo,
            "usualMood" to card.usualMood, "replyPace" to card.replyPace, "textsFirst" to card.textsFirst,
            "fixTypos" to card.fixTypos,
        )
        return FORWARD_FIELDS.mapNotNull { f -> values[f]?.takeIf { it.isNotBlank() }?.let { f to it } }.toMap(LinkedHashMap())
    }

    fun fieldText(card: CharacterCard, field: String): String = when (field) {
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
        "usualMood" -> card.usualMood
        "replyPace" -> card.replyPace
        "fixTypos" -> card.fixTypos
        "relationshipKind" -> resolvedKind(card)
        else -> ""
    }

    private fun detailsText(card: CharacterCard, topic: String): String =
        card.additionalDetails[topic].orEmpty().joinToString("\u001e") { "${it.id}\u001d${it.text}\u001d${it.version}" }

    /** Tags that currently set [key] and are selected on [card]. */
    private fun owningTags(card: CharacterCard, key: String, tags: List<Tag>): List<String> {
        val selected = card.tags.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        return tags.filter { it.label.trim().lowercase() in selected && it.sets.containsKey(key) }
            .map { it.label.trim().lowercase() }.sorted()
    }

    /** Pure local change signature used to detect whether a card save changed a field's value or dependencies. */
    fun changeSignature(card: CharacterCard, field: String, tags: List<Tag> = emptyList()): String {
        val topic = field.removePrefix("add_")
        return when {
            field.startsWith("add_") -> "add:$topic:" + detailsText(card, topic)
            field in LinkV2.ENUM_VALUES -> fieldText(card, field) + "|" + owningTags(card, field, tags).joinToString(",")
            field == "relationshipKind" -> resolvedKind(card) + "|" + card.relationship.trim()
            field == "work" -> card.work + "|" + card.picks["work"].orEmpty().joinToString(",") +
                "|" + (card.fieldDrafts["work"]?.let { it.sourceIds.joinToString(",") + ":" + it.revision } ?: "") +
                "|" + (card.week?.let { runCatching { lenientJson.encodeToString(WeekPlan.serializer(), it) }.getOrNull() } ?: "")
            field in LinkV2.FREE_TEXT_LIMITS -> fieldText(card, field) + "|" + card.picks[field].orEmpty().joinToString(",") +
                "|" + (card.fieldDrafts[field]?.let { it.sourceIds.joinToString(",") + ":" + it.revision } ?: "")
            else -> ""
        }
    }

    private fun conflictedFields(card: CharacterCard, options: Map<String, OptionFile>, weekContent: WeekContent): Set<String> {
        val out = mutableSetOf<String>()
        for (c in Facts.contradictions(card, options, weekContent)) {
            when (c.kind) {
                "exclusive_picks" -> {
                    val ids = setOf(c.a, c.b)
                    for ((field, picks) in card.picks) if (picks.any { it in ids }) out += field
                }
                "note_and_pick" -> {
                    val field = (c.field.takeIf { it in Facts.ALL_FIELDS }
                        ?: c.a.substringBefore(':').takeIf { it in Facts.ALL_FIELDS }) ?: "work"
                    out += field
                    for ((f, picks) in card.picks) if (picks.any { c.a.contains(it) }) out += f
                }
                "note_and_note" -> if (c.field in Facts.ALL_FIELDS) out += c.field
            }
        }
        return out
    }

    fun eligible(
        card: CharacterCard, field: String, options: Map<String, OptionFile> = emptyMap(),
        weekContent: WeekContent = WeekContent.EMPTY, tags: List<Tag> = emptyList(),
    ): Boolean {
        val topic = field.removePrefix("add_")
        if (field.startsWith("add_")) return topic in LinkV2.ADD_TOPICS
        if (field in LinkV2.ENUM_VALUES) {
            if (fieldText(card, field) !in LinkV2.ENUM_VALUES.getValue(field)) return false
            return owningTags(card, field, tags).isEmpty() // a tag that needs editing blocks the token
        }
        if (field == "relationshipKind") {
            val label = card.relationship.trim()
            val custom = label.isNotBlank() && label.lowercase() !in LinkV2.RELATIONSHIP_KINDS
            if (custom) return false // a custom relationship label may conflict with a new kind
            return resolvedKind(card) in LinkV2.RELATIONSHIP_KINDS
        }
        val limit = LinkV2.FREE_TEXT_LIMITS[field] ?: return false
        if (fieldText(card, field).length > limit) return false // incompatible current length
        if (field in Facts.ALL_FIELDS) {
            if (card.picks[field].orEmpty().any { it.isNotBlank() }) return false // replacement would discard picks
            if (card.fieldDrafts.containsKey(field)) return false // generated paragraph pending review
            if (field == "work" && card.week != null) return false // typed activities in work
            if (field in conflictedFields(card, options, weekContent)) return false // unreviewed conflict
        }
        if (field == "voiceNotes" && card.fieldDrafts.containsKey("voiceNotes")) return false
        return true
    }

    fun fingerprint(
        card: CharacterCard, field: String, options: Map<String, OptionFile> = emptyMap(),
        weekContent: WeekContent = WeekContent.EMPTY, tags: List<Tag> = emptyList(),
    ): String {
        val isEligible = eligible(card, field, options, weekContent, tags)
        val topic = field.removePrefix("add_")
        val meaning = if (!field.startsWith("add_") && field in Facts.ALL_FIELDS) {
            Facts.meaningRevision(card, field, options, weekContent)
        } else ""
        val draft = card.fieldDrafts[field]?.let { it.sourceIds.joinToString(",") + ":" + it.revision + ":" + it.edited } ?: ""
        val raw = listOf(
            field, isEligible.toString(), changeSignature(card, field, tags), meaning, draft,
            if (field.startsWith("add_")) detailsText(card, topic) else "",
        ).joinToString("\u001f")
        return LinkState.sha256Hex(raw)
    }

    /** Read-only capability view for the current card (no store writes). */
    fun current(
        card: CharacterCard, options: Map<String, OptionFile> = emptyMap(),
        weekContent: WeekContent = WeekContent.EMPTY, tags: List<Tag> = emptyList(),
    ): Map<String, Pair<Boolean, String>> = TOKEN_FIELDS.associateWith { f ->
        eligible(card, f, options, weekContent, tags) to fingerprint(card, f, options, weekContent, tags)
    }

    /**
     * Reads the active grant's capability map, rotating a token only when the person, grant, field
     * version or fingerprint changed. With [persist] true the new tokens are saved for the return check.
     * [minNext] floors the issued token numbers (A2: never reuse an ID already issued to a launched
     * attempt, even when that attempt was never acknowledged).
     */
    fun ensure(
        store: Store, card: CharacterCard, person: String, grant: LinkGrant,
        options: Map<String, OptionFile> = emptyMap(), weekContent: WeekContent = WeekContent.EMPTY,
        tags: List<Tag> = emptyList(), persist: Boolean = true, rotate: Boolean = false,
        minNext: Long = 0,
    ): Current {
        val state = LinkState.editState(store)
        var next = maxOf(state.next, minNext)
        val nextFields = LinkedHashMap<String, LinkFieldToken>()
        val caps = LinkedHashMap<String, Capability>()
        for (field in TOKEN_FIELDS) {
            val eligible = eligible(card, field, options, weekContent, tags)
            val fp = fingerprint(card, field, options, weekContent, tags)
            val ver = LinkState.fieldVersion(store, field)
            val existing = state.fields[field]
            if (!eligible) {
                caps[field] = Capability(field, false, fp, ver, null)
                continue
            }
            val reusable = !rotate && existing != null && existing.eligible && existing.person == person &&
                existing.grant == grant.id && existing.version == ver && existing.fingerprint == fp
            val record = if (reusable) existing!! else LinkFieldToken(
                person, grant.id, token = "e${next++}", fingerprint = fp, version = ver, eligible = true,
            )
            nextFields[field] = record
            caps[field] = Capability(field, true, fp, ver, record.token)
        }
        if (persist) LinkState.saveEditState(store, LinkEditState(next, nextFields))
        val edit = TOKEN_FIELDS.mapNotNull { f -> caps[f]?.takeIf { it.eligible }?.let { f to it.token!! } }.toMap(LinkedHashMap())
        // Round 4, A-D1 (D4): unresolved contradictions never travel to Sync as active fields either.
        val kept = runCatching { ConflictLedger.read(store) }.getOrDefault(emptySet())
        val fields = forwardFields(card).toMutableMap()
        for (c in Facts.contradictions(card, options, weekContent)) {
            if (Facts.conflictKey(c) in kept) continue
            val disputedFields = when (c.kind) {
                "exclusive_picks" -> {
                    val ids = setOf(c.a, c.b)
                    card.picks.filterValues { picks -> picks.any { it in ids } }.keys.toSet()
                }
                "note_and_pick", "note_and_note" ->
                    setOfNotNull(c.field.takeIf { it in Facts.ALL_FIELDS })
                else -> emptySet()
            }
            for (f in disputedFields) {
                val safe = Facts.publicText(card, f, options, weekContent, kept).trim()
                if (safe.isEmpty()) fields.remove(f) else fields[f] = safe
            }
        }
        return Current(caps, fields, edit, next, nextFields)
    }

    /** True when [field]'s token from the wire still matches the current saved value, revision and eligibility. */
    fun tokenMatches(
        store: Store, card: CharacterCard, person: String, grant: LinkGrant, field: String, token: String,
        options: Map<String, OptionFile> = emptyMap(), weekContent: WeekContent = WeekContent.EMPTY,
        tags: List<Tag> = emptyList(),
    ): Boolean {
        if (!eligible(card, field, options, weekContent, tags)) return false
        val existing = LinkState.editState(store).fields[field] ?: return false
        if (!existing.eligible || existing.person != person || existing.grant != grant.id) return false
        if (existing.token != token) return false
        if (existing.version != LinkState.fieldVersion(store, field)) return false
        return existing.fingerprint == fingerprint(card, field, options, weekContent, tags)
    }
}
