package com.companionapp.core

/**
 * Round 4, A7/A8: the frozen Companion Link 2.0 wire contract (local copy: docs/round-4/link-v2.md).
 * Both directions name their exact components, status names are copied exactly, and every parser
 * refusal is a plain status with no personal text.
 */
object LinkV2 {
    const val VERSION = 2
    const val AUTHORITY = "com.companionapp.link"
    const val URI_PREFIX = "content://$AUTHORITY/v2/"
    const val PEER_PACKAGE = "com.companion2.app"
    const val PEER_RECEIVE_SYNC = "com.companion2.app.share.ReceiveSyncV2Activity"
    const val RETURN_PACKAGE = "com.companionapp"
    const val RETURN_ACTIVITY = "com.companionapp.share.ReceiveChangesV2Activity"
    const val EXTRA_STATUS = "com.companion.link.STATUS"
    const val EXTRA_OMITTED = "com.companion.link.OMITTED"
    const val EXTRA_CHANGES = "com.companion.link.CHANGES"
    const val MAX_FORWARD_BYTES = 16 * 1024 * 1024
    const val MAX_RETURN_BYTES = 32 * 1024
    const val ATTEMPT_TTL_MS = 5 * 60_000L
    const val CODE_OK = -1
    const val CODE_CANCELED = 0

    enum class Status {
        APPLIED, UNCHANGED, PARTIAL,
        OFF, LOCKED, STALE, WRONG_PERSON, UNSUPPORTED, INVALID, TOO_LARGE, BUSY, STORAGE
    }

    val OK_STATUSES = setOf(Status.APPLIED, Status.UNCHANGED, Status.PARTIAL)
    val CANCELED_STATUSES = setOf(
        Status.OFF, Status.LOCKED, Status.STALE, Status.WRONG_PERSON, Status.UNSUPPORTED,
        Status.INVALID, Status.TOO_LARGE, Status.BUSY, Status.STORAGE,
    )

    /** Status text on the wire is exact and case-sensitive. Anything else is unknown delivery. */
    fun statusNamed(name: String?): Status? = Status.entries.firstOrNull { it.name == name }

    fun wireId(value: String): Boolean = Regex("[A-Za-z0-9_-]{1,64}").matches(value)

    /** Visible chat kinds shared in a forward snapshot: ordinary text, an opening, holding and correction. */
    val SHARED_MESSAGE_KINDS = setOf(
        Message.KIND_TEXT, Message.KIND_OPENING, Message.KIND_HOLDING, Message.KIND_CORRECTION,
    )

    // ---- result extras (both directions) ----

    sealed interface ParsedResult {
        data class Accepted(val status: Status, val omitted: Int?) : ParsedResult
        data class Refused(val status: Status) : ParsedResult
        /** Absent, malformed or contradictory: delivery is not confirmed and nothing may be assumed. */
        data object Unknown : ParsedResult
    }

    /**
     * Validates the Android result code and STATUS extra together. RESULT_OK only carries APPLIED,
     * UNCHANGED or (forward only) PARTIAL with an integer OMITTED. RESULT_CANCELED only carries a
     * refusal name. Every other pair, and any missing name, is unknown delivery.
     */
    fun parseResult(resultCode: Int?, status: String?, omitted: Int?, forward: Boolean): ParsedResult {
        val named = statusNamed(status)
        return when (resultCode) {
            CODE_OK -> when {
                named == Status.APPLIED -> ParsedResult.Accepted(Status.APPLIED, null)
                named == Status.UNCHANGED -> ParsedResult.Accepted(Status.UNCHANGED, null)
                forward && named == Status.PARTIAL -> {
                    if (omitted == null || omitted < 0) ParsedResult.Unknown
                    else ParsedResult.Accepted(Status.PARTIAL, omitted)
                }
                else -> ParsedResult.Unknown
            }
            CODE_CANCELED -> if (named != null && named in CANCELED_STATUSES) ParsedResult.Refused(named) else ParsedResult.Unknown
            else -> ParsedResult.Unknown
        }
    }

    // ---- return schema allowlist (link-v2.md return schema) ----

    /** Plain replacement fields and their UTF-16 unit limits. */
    val FREE_TEXT_LIMITS = linkedMapOf(
        "pronouns" to 80, "userName" to 80, "petPhrases" to 240, "voiceNotes" to 600,
        "personality" to 1200, "values" to 1200, "interests" to 1200, "appearance" to 1200,
        "biography" to 1200, "home" to 1200, "family" to 1200, "friends" to 1200, "work" to 1200,
    )

    val ENUM_VALUES = mapOf(
        "replyPace" to setOf("quick", "steady", "slow", "patchy"),
        "usualMood" to setOf("bright", "even", "low-key", "changeable"),
        "fixTypos" to setOf("on", "off"),
    )

    /** Append-only detail topics (change name add_&lt;topic&gt;, 240 UTF-16 units each). */
    val ADD_TOPICS = listOf("work", "personality", "values", "interests", "appearance", "biography", "home", "family", "friends")
    const val ADD_LIMIT = 240
    const val MEMORY_LIMIT = 280
    const val RELATIONSHIP_NOTE_LIMIT = 240
    val RELATIONSHIP_KINDS = setOf("friend", "close friend", "partner")

    data class ReturnChange(val field: String, val token: String, val value: String)

    sealed interface ReturnRelationship {
        data class Note(val text: String) : ReturnRelationship
        data class Kind(val kind: String, val token: String) : ReturnRelationship
    }

    data class ReturnPacket(
        val person: String,
        val grant: String,
        val transfer: String,
        val base: Long,
        val changes: List<ReturnChange>,
        val memory: String? = null,
        val relationship: ReturnRelationship? = null,
    )

    sealed interface ReturnParse {
        data class Ok(val packet: ReturnPacket) : ReturnParse
        data object Invalid : ReturnParse
        data object Unsupported : ReturnParse
        data object TooLarge : ReturnParse
    }

    fun parseReturn(text: String): ReturnParse {
        // Round 4, A8: a lone UTF-16 half in the raw Android String is rejected before any UTF-8
        // conversion — never silently substituted — and valid pairs pass through untouched.
        if (hasUnpairedSurrogate(text)) return ReturnParse.Invalid
        return parseReturn(text.toByteArray(Charsets.UTF_8))
    }

    /** True when [value] contains a high or low surrogate half without its partner. */
    fun hasUnpairedSurrogate(value: String): Boolean {
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= value.length || !Character.isLowSurrogate(value[i + 1])) return true
                i += 2
                continue
            }
            if (Character.isLowSurrogate(c)) return true
            i++
        }
        return false
    }

    fun parseReturn(bytes: ByteArray): ReturnParse {
        if (bytes.size > MAX_RETURN_BYTES) return ReturnParse.TooLarge
        val root = try {
            StrictJson.parse(bytes)
        } catch (_: StrictJsonException) {
            return ReturnParse.Invalid
        } as? SJson.Obj ?: return ReturnParse.Invalid
        // Unsupported major version is separate from an unknown optional property on v2.
        val version = root["v"]
        if (version !is SJson.Num) return ReturnParse.Invalid
        val major = StrictJson.nonNegativeLong(version) ?: return ReturnParse.Invalid
        if (major != VERSION.toLong()) return ReturnParse.Unsupported
        return validateReturn(root)?.let { ReturnParse.Ok(it) } ?: ReturnParse.Invalid
    }

    private fun validateReturn(root: SJson.Obj): ReturnPacket? {
        val allowed = setOf("v", "person", "grant", "transfer", "base", "changes", "memory", "relationship")
        if (root.values.keys.any { it !in allowed }) return null
        val person = (root["person"] as? SJson.Str)?.value?.takeIf(::wireId) ?: return null
        val grant = (root["grant"] as? SJson.Str)?.value?.takeIf(::wireId) ?: return null
        val transfer = (root["transfer"] as? SJson.Str)?.value?.takeIf(::wireId) ?: return null
        val base = StrictJson.nonNegativeLong(root["base"]) ?: return null
        val changeArray = root["changes"] as? SJson.Arr ?: return null
        if (root.values.containsKey("memory") && root["memory"] !is SJson.Str) return null
        if (root.values.containsKey("relationship") && root["relationship"] !is SJson.Obj) return null
        val changes = mutableListOf<ReturnChange>()
        val seenFields = mutableSetOf<String>()
        val seenTopics = mutableSetOf<String>()
        for (item in changeArray.items) {
            val o = item as? SJson.Obj ?: return null
            if (o.values.keys != setOf("field", "token", "value")) return null
            val field = (o["field"] as? SJson.Str)?.value ?: return null
            val token = (o["token"] as? SJson.Str)?.value?.takeIf(::wireId) ?: return null
            val value = (o["value"] as? SJson.Str)?.value ?: return null
            if (!seenFields.add(field)) return null
            val topic = if (field.startsWith("add_")) field.removePrefix("add_") else field
            if (!seenTopics.add(topic)) return null // replacement and add_ form of one topic arriving together
            val valid = when {
                field in FREE_TEXT_LIMITS -> validApprovedText(value, FREE_TEXT_LIMITS.getValue(field))
                field.startsWith("add_") -> topic in ADD_TOPICS && validApprovedText(value, ADD_LIMIT)
                field in ENUM_VALUES -> value in ENUM_VALUES.getValue(field)
                else -> false
            }
            if (!valid) return null
            changes += ReturnChange(field, token, value)
        }
        val memory = (root["memory"] as? SJson.Str)?.value?.also { if (!validApprovedText(it, MEMORY_LIMIT)) return null }
        val relationship = root["relationship"]?.let { rel ->
            val o = rel as? SJson.Obj ?: return null
            when {
                o.values.keys == setOf("note") -> {
                    val text = (o["note"] as? SJson.Str)?.value ?: return null
                    if (!validApprovedText(text, RELATIONSHIP_NOTE_LIMIT)) return null
                    ReturnRelationship.Note(text)
                }
                o.values.keys == setOf("kind", "token") -> {
                    val kind = (o["kind"] as? SJson.Str)?.value?.takeIf { it in RELATIONSHIP_KINDS } ?: return null
                    val token = (o["token"] as? SJson.Str)?.value?.takeIf(::wireId) ?: return null
                    ReturnRelationship.Kind(kind, token)
                }
                else -> return null
            }
        }
        if (changes.isEmpty() && memory == null && relationship == null) return null // empty bundle
        return ReturnPacket(person, grant, transfer, base, changes, memory, relationship)
    }

    /** A value already approved after trimming: nonblank, no edge whitespace, no NUL/controls, within limit. */
    fun validApprovedText(value: String, limit: Int): Boolean {
        if (value.isEmpty() || value.trim() != value) return false
        if (value.length > limit) return false
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= value.length || !Character.isLowSurrogate(value[i + 1])) return false
                i += 2
                continue
            }
            if (Character.isLowSurrogate(c)) return false
            if (c == '\u0000') return false
            if (c.code < 0x20 && c != '\n' && c != '\t') return false
            i++
        }
        return true
    }
}
