package com.companionapp.core

import java.security.MessageDigest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Round 4, A7.1/A2: builds one coherent forward snapshot. Everything is captured at one visibility cutoff
 * inside one consistent store read; history is read in bounded pages; the capacity algorithm counts escaped
 * UTF-8 bytes of the final JSON, reserves the complete profile first, visits memories by importance/newest
 * and messages newest-first, skips a row that won't fit whole, and emits accepted messages in ascending
 * time order. Omissions count only eligible history left out.
 *
 * A2: body, counts, signature and candidate capabilities all come from that one collected view; the change
 * revision is checked after the final read and before the attempt is committed. [sourceSignature] is a
 * deterministic digest of the entire eligible source driving the packet (not a sample), so an exact retry
 * reuses the staged bytes only while the owner's chosen content and membership are unchanged. Build is pure
 * with respect to live tokens: rotated candidate tokens travel in [Built.candidateEdit] and become the
 * acknowledged record only when a matching accepted result arrives. Bounded source churn yields [BuildResult.Busy].
 */
object LinkSnapshot {
    /** Card fields that never go to Companion 2. */
    private val UNSHARED_CARD_FIELDS = setOf("profileFields", "profileEntries", "profileRemoved", "bondPeriods", "userNicknames", "homes", "interestEntries")

    data class Built(
        val bytes: ByteArray,
        val fingerprint: String,
        val omittedMemories: Int,
        val omittedMessages: Int,
        val seq: Long,
        val revision: Long,
        val sourceSignature: String = "",
        /** Tentative tokens for this attempt; promoted to the live record only by a matching accepted result. */
        val candidateEdit: LinkEditState = LinkEditState(),
    )

    sealed interface BuildResult {
        data class Ok(val built: Built) : BuildResult
        data object TooLarge : BuildResult
        /** The source kept changing during the bounded build: a recoverable busy state, never approximate equality. */
        data object Busy : BuildResult
    }

    private const val PAGE = 200

    /** One collected read of everything that drives the packet: body, counts, facts and the digest. */
    private class View(
        val memories: List<Memory>,
        val messages: List<Message>,
        /** What could be shared: forgotten rows aren't counted, so leaving them out isn't an omission. */
        val totalMem: Int,
        val totalMsg: Int,
        val guard: ExclusionGuard,
        val facts: List<Fact>,
        val fieldVersions: Map<String, Long>,
    )

    fun build(
        store: Store, reader: () -> CharacterCard, options: Map<String, OptionFile>,
        weekContent: WeekContent, tags: List<Tag>, person: String, grant: LinkGrant,
        transfer: String, seq: Long, now: Long, maxBytes: Int = LinkV2.MAX_FORWARD_BYTES,
        retries: Int = 4, tokenFloor: Long = 0,
    ): BuildResult {
        var attempts = 0
        while (attempts < retries) {
            attempts++
            val outcome = store.transaction {
                val rev0 = store.changeRevision()
                val card = reader()
                // A new snapshot sequence rotates every token, so previously checked proposals need a fresh
                // review. The rotation stays tentative: live tokens are untouched until an accepted result
                // promotes this attempt's candidate record. [tokenFloor] keeps IDs already issued to an
                // outstanding attempt from being minted again.
                val caps = LinkCapabilities.ensure(store, card, person, grant, options, weekContent, tags, persist = false, rotate = true, minNext = tokenFloor)
                val view = collectView(store, card, options, weekContent, now)
                val head = buildHead(card, caps, view, person, grant.id, transfer, seq, now)
                val result = pack(view, head, maxBytes, seq, store.changeRevision())
                val sig = digestSource(card, options, weekContent, tags, view)
                // Checked after the final read and before anything about this attempt is committed.
                if (store.changeRevision() != rev0) null else when (result) {
                    is BuildResult.Ok -> BuildResult.Ok(
                        result.built.copy(
                            sourceSignature = sig,
                            candidateEdit = LinkEditState(caps.next, caps.records),
                        ),
                    )
                    else -> result
                }
            }
            if (outcome != null) return outcome
        }
        return BuildResult.Busy
    }

    /**
     * A deterministic digest of the entire eligible source driving the packet (A2). Stable ordered,
     * length-delimited typed values with explicit nulls cover message identity, content, role, visibility,
     * delivery/edit state, relevant memories, active fact sources, field versions and eligibility. The
     * time-dependent membership at [now] is included; the incidental clock value, the transfer ID and
     * freshly minted tokens are not. A churning read yields an empty digest, which forces a fresh snapshot
     * (an unknown legacy signature does the same). No full history string and no raw logging.
     */
    fun sourceSignature(
        store: Store, card: CharacterCard, now: Long,
        options: Map<String, OptionFile> = emptyMap(),
        weekContent: WeekContent = WeekContent.EMPTY,
        tags: List<Tag> = emptyList(),
    ): String = store.transaction {
        val rev0 = store.changeRevision()
        val view = collectView(store, card, options, weekContent, now)
        val sig = digestSource(card, options, weekContent, tags, view)
        if (store.changeRevision() != rev0) "" else sig
    }

    // ---- one consistent view ----

    private fun collectView(
        store: Store, card: CharacterCard, options: Map<String, OptionFile>,
        weekContent: WeekContent, now: Long,
    ): View {
        val memories = store.memories()
        val messages = ArrayList<Message>()
        var cursorDeliver = Long.MAX_VALUE
        var cursorId = Long.MAX_VALUE
        while (true) {
            val page = store.sharedMessagesDescending(now, cursorDeliver, cursorId, PAGE)
            if (page.isEmpty()) break
            messages += page
            val last = page.last()
            cursorDeliver = last.deliverAt
            cursorId = last.id
            if (page.size < PAGE) break
        }
        // The other app sends what it is given to a service of its own, so forgotten things stay out of this too.
        val guard = Exclusions.guard(store)
        fun forgotten(text: String) = text.isNotBlank() && guard.usable(text) == null
        // Newest first, so the one before it in the chat comes next in the list.
        val left = messages.mapIndexed { i, m ->
            guard.usable(m.text, before = messages.getOrNull(i + 1)?.text.orEmpty(), after = messages.getOrNull(i - 1)?.text.orEmpty())
        }
        val versions = LinkCapabilities.TRACKED_FIELDS.associateWith { LinkState.fieldVersion(store, it) }
        return View(
            memories = memories.mapNotNull { m -> guard.usable(m.text)?.let { if (it == m.text) m else m.copy(text = it) } },
            messages = messages.zip(left).mapNotNull { (m, text) -> text?.let { if (it == m.text) m else m.copy(text = it) } },
            totalMem = memories.count { !forgotten(it.text) },
            totalMsg = store.countSharedMessages(now) - messages.zip(left).count { (m, text) -> m.text.isNotBlank() && text == null },
            guard = guard,
            facts = collectFacts(ProfileReplies.current(card), store, options, weekContent)
                .filterNot { it.field == "interests" && Interests.blocked(card, it.text) }.mapNotNull { f -> guard.usable(f.text)?.let { if (it == f.text) f else f.copy(text = it) } },
            fieldVersions = versions,
        )
    }

    // ---- deterministic source digest ----

    /** Stable ordered, length-delimited typed values with explicit nulls over one SHA-256 stream. */
    private class Digest {
        private val md = MessageDigest.getInstance("SHA-256")

        private fun label(name: String) {
            val b = name.toByteArray(Charsets.UTF_8)
            md.update((b.size shr 24).toByte()); md.update((b.size shr 16).toByte())
            md.update((b.size shr 8).toByte()); md.update(b.size.toByte())
            md.update(b)
        }

        private fun blob(value: String?) {
            if (value == null) {
                md.update(-1); md.update(-1); md.update(-1); md.update(-1)
                return
            }
            val b = value.toByteArray(Charsets.UTF_8)
            md.update((b.size shr 24).toByte()); md.update((b.size shr 16).toByte())
            md.update((b.size shr 8).toByte()); md.update(b.size.toByte())
            md.update(b)
        }

        fun str(name: String, value: String?) {
            md.update('s'.code.toByte()); label(name); blob(value)
        }

        fun num(name: String, value: Long?) {
            md.update('n'.code.toByte()); label(name)
            if (value == null) {
                md.update(-1); md.update(-1); md.update(-1); md.update(-1)
            } else {
                md.update(0); md.update(0); md.update(0); md.update(8)
                for (i in 7 downTo 0) md.update((value shr (i * 8)).toByte())
            }
        }

        fun bool(name: String, value: Boolean?) {
            md.update('b'.code.toByte()); label(name)
            when (value) {
                null -> md.update(-1)
                true -> md.update(1)
                false -> md.update(0)
            }
        }

        fun hex(): String = md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun digestSource(
        card: CharacterCard, options: Map<String, OptionFile>, weekContent: WeekContent,
        tags: List<Tag>, view: View,
    ): String {
        val d = Digest()
        // The card and every capability dependency (eligibility, content signatures and versions).
        // Details added after the first link format are never shared, or are left out while blank, so older cards
        // keep their digest and editing them doesn't call for a new snapshot.
        d.str("card", runCatching {
            val json = lenientJson.parseToJsonElement(lenientJson.encodeToString(CharacterCard.serializer(), card)).jsonObject
            JsonObject(json.filterKeys { it !in UNSHARED_CARD_FIELDS && (it != "meeting" || card.meeting.isNotEmpty()) }).toString()
        }.getOrDefault(""))
        val caps = LinkCapabilities.current(card, options, weekContent, tags)
        for (field in LinkCapabilities.TOKEN_FIELDS) {
            val (eligible, fingerprint) = caps.getValue(field)
            d.str("$field.eligible", eligible.toString())
            d.str("$field.fingerprint", fingerprint)
            d.num("$field.version", view.fieldVersions[field] ?: 0L)
        }
        val current = LinkCapabilities.forwardFields(ProfileReplies.current(card))
        for ((k, v) in LinkCapabilities.forwardFields(card)) {
            d.str("field:$k", v)
            // Forgetting or correcting something can change what is sent without changing the field.
            val left = current[k]?.let(view.guard::usable)
            if (left != v) d.str("left:$k", left)
        }
        view.guard.usable(card.name).let { if (it != card.name && card.name.isNotBlank()) d.str("left:name", it) }
        // Active fact sources as rendered into the packet.
        for (f in view.facts) {
            d.str("fact.field", f.field)
            d.str("fact.source", f.sourceId)
            d.str("fact.text", f.text)
        }
        // Relevant memories: identity, content and edit state (decay bookkeeping excluded).
        d.num("memories.count", view.totalMem.toLong())
        for (m in view.memories.sortedBy { it.id }) {
            d.num("mem.id", m.id)
            d.str("mem.kind", m.kind)
            d.str("mem.about", m.about)
            d.str("mem.text", m.text)
            d.num("mem.importance", m.importance.toLong())
            d.bool("mem.pinned", m.pinned)
            d.bool("mem.neverForget", m.neverForget)
            d.bool("mem.protected", m.protected)
            d.num("mem.eventAt", m.eventAt)
            d.num("mem.updatedAt", m.updatedAt)
        }
        // Eligible shared messages: identity, content, role and visibility/delivery/edit state. This is the
        // time-dependent membership at the cutoff in stable order; the cutoff value itself is excluded.
        d.num("messages.count", view.totalMsg.toLong())
        for (m in view.messages.sortedWith(compareBy<Message> { it.deliverAt }.thenBy { it.id })) {
            d.num("msg.id", m.id)
            d.str("msg.role", m.role.name)
            d.str("msg.kind", m.kind)
            d.str("msg.text", m.text)
            d.num("msg.deliverAt", m.deliverAt)
            d.num("msg.editedAt", m.editedAt)
            d.num("msg.deletedAt", m.deletedAt)
            d.str("msg.originalText", m.originalText)
        }
        return d.hex()
    }

    private fun jsonStr(s: String): String = buildString(s.length + 2) {
        append('"')
        for (c in s) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
            }
        }
        append('"')
    }

    private fun bytes(s: String): Int = s.toByteArray(Charsets.UTF_8).size

    private fun digits(n: Int): Int = n.toString().length

    private data class Fact(val id: String, val field: String, val text: String, val sourceId: String = "")

    private fun factId(seen: MutableSet<String>, field: String, sourceId: String, text: String): String {
        val hash = LinkState.sha256Hex("$field\u001f$sourceId\u001f$text").take(24)
        var id = "f_$hash"
        var n = 2
        while (!seen.add(id)) id = "f_${hash}_${n++}"
        return id
    }

    private fun buildHead(
        card: CharacterCard, caps: LinkCapabilities.Current, view: View,
        person: String, grant: String, transfer: String, seq: Long, now: Long,
    ): String {
        val current = LinkCapabilities.forwardFields(ProfileReplies.current(card))
        val shared = caps.fields.keys.mapNotNull { k ->
            current[k]?.let(view.guard::usable)?.let { k to it }
        }.toMap(LinkedHashMap())
        // A field sent only in part gets no token: a replacement would overwrite what Companion 2 never saw.
        val partial = caps.fields.keys.filter { shared[it] != caps.fields[it] }.toSet()
        val fields = buildString {
            append('{')
            shared.entries.forEachIndexed { i, (k, v) ->
                if (i > 0) append(',')
                append(jsonStr(k)); append(':'); append(jsonStr(v))
            }
            append('}')
        }
        val edit = buildString {
            append('{')
            caps.edit.filterKeys { it !in partial }.entries.forEachIndexed { i, (k, v) ->
                if (i > 0) append(',')
                append(jsonStr(k)); append(':'); append(jsonStr(v))
            }
            append('}')
        }
        val facts = view.facts
        val factsJson = buildString {
            append('[')
            facts.forEachIndexed { i, f ->
                if (i > 0) append(',')
                append("{\"id\":").append(jsonStr(f.id))
                append(",\"field\":").append(jsonStr(f.field))
                append(",\"text\":").append(jsonStr(f.text)).append('}')
            }
            append(']')
        }
        return buildString {
            append("{\"v\":2,\"person\":").append(jsonStr(person))
            append(",\"grant\":").append(jsonStr(grant))
            append(",\"transfer\":").append(jsonStr(transfer))
            append(",\"seq\":").append(seq)
            append(",\"at\":").append(now)
            append(",\"name\":").append(jsonStr(view.guard.usable(card.name).orEmpty()))
            append(",\"fields\":").append(fields)
            append(",\"facts\":").append(factsJson)
            append(",\"edit\":").append(edit)
            append(",\"memories\":[")
        }
    }

    private fun collectFacts(
        card: CharacterCard, store: Store, options: Map<String, OptionFile>, weekContent: WeekContent,
    ): List<Fact> {
        val out = mutableListOf<Fact>()
        val seen = mutableSetOf<String>()
        val add = { field: String, sourceId: String, text: String ->
            val t = text.trim()
            if (t.isNotEmpty()) out += Fact(factId(seen, field, sourceId, t), field, t, sourceId)
        }
        val structured = options.isNotEmpty() || weekContent.isUsable || card.week != null ||
            card.picks.values.any { list -> list.any { it.isNotBlank() } } || card.fieldDrafts.isNotEmpty()
        if (structured) {
            val week = runCatching { WeekFacts.activeWeek(card, weekContent, options) }.getOrNull()
            val titles = week?.activities?.associate { it.id to (if (it.label.isBlank()) it.title else "${it.title} (${it.label})") }.orEmpty()
            val kept = runCatching { ConflictLedger.read(store) }.getOrDefault(emptySet())
            for (f in Facts.resolveAll(card, options, weekContent, keptConflicts = kept).filter { it.active }) {
                var text = f.text
                val title = titles[f.owner]?.trim().orEmpty()
                if (title.isNotEmpty() && !text.contains(title, ignoreCase = true)) text = "$title: $text"
                add(f.field, f.sourceId, text)
            }
        }
        for (topic in LinkV2.ADD_TOPICS) {
            for (d in card.additionalDetails[topic].orEmpty()) {
                if (d.text.isNotBlank()) add(topic, "add:$topic:${d.id}", d.text)
            }
        }
        if (card.voice.notes.isNotBlank()) add("voiceNotes", "voice:notes", card.voice.notes)
        if (card.voice.petPhrases.isNotBlank()) add("petPhrases", "voice:petPhrases", card.voice.petPhrases)
        val life = LifeRecords(store)
        val routine = runCatching { life.routine() }.getOrNull()
        if (routine != null && routine.blocks.isNotEmpty()) {
            routine.blocks.forEachIndexed { i, b ->
                val place = listOf(b.where, b.with).filter { it.isNotBlank() }.joinToString(", ")
                val phone = if (b.phone.isBlank()) "" else " (phone ${b.phone})"
                val tail = if (place.isBlank()) "" else " at $place"
                add("routine", "routine:${b.id.ifBlank { "b$i" }}",
                    (if (Occurrences.isExtra(b)) b.firstDay else b.days) + (if (b.start.isBlank()) " until ${b.end}" else " ${b.start}-${b.end}") +
                        ": ${b.what.ifBlank { "regular commitment" }}$tail$phone." +
                        (if (b.check) " These hours have changed and the new ones aren't known yet." else "") +
                        (if (Occurrences.isExtra(b)) "" else
                            (if (b.firstDay.isBlank()) "" else " First day ${b.firstDay}.") + (if (b.lastDay.isBlank()) "" else " Last day ${b.lastDay}.")))
            }
        } else {
            val s = card.schedule
            if (s.wake.isNotBlank() || s.sleep.isNotBlank()) {
                add("routine", "routine:sleep", "Sleeps ${s.sleep} to ${s.wake}.")
            }
            if (s.workDays.isNotBlank() && s.workStart.isNotBlank() && s.workEnd.isNotBlank()) {
                add("routine", "routine:work", "${s.workDays} ${s.workStart}-${s.workEnd}: regular commitment.")
            }
        }
        runCatching { life.people() }.getOrDefault(emptyList()).forEach { m ->
            if (m.name.isNotBlank()) {
                val text = listOf(m.name, m.relation, m.traits).filter { it.isNotBlank() }.joinToString(", ")
                add("people", "people:${m.id}", text)
            }
        }
        runCatching {
            store.records(ShapingEvents.KIND).mapNotNull { (_, json) ->
                runCatching { lenientJson.decodeFromString(ShapingEvent.serializer(), json) }.getOrNull()
            }
        }.getOrDefault(emptyList()).forEach { e ->
            val text = e.effectNow.ifBlank { e.whatHappened }.ifBlank { e.title }
            if (text.isNotBlank()) add("events", "event:${e.id}", text)
        }
        UsNotes.all(store).forEach { n -> add("relationshipNote", "usnote:${n.id}", n.text) }
        return out
    }

    private fun hasUnpairedSurrogate(s: String): Boolean {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= s.length || !Character.isLowSurrogate(s[i + 1])) return true
                i += 2
                continue
            }
            if (Character.isLowSurrogate(c)) return true
            i++
        }
        return false
    }

    private fun memoryItem(m: Memory): String? {
        if (m.id <= 0 || m.text.isBlank() || m.createdAt < 0 || hasUnpairedSurrogate(m.text)) return null
        val id = "m${m.id}"
        if (!LinkV2.wireId(id)) return null
        return "{\"id\":${jsonStr(id)},\"text\":${jsonStr(m.text)},\"at\":${m.createdAt}}"
    }

    private fun messageItem(m: Message): String? {
        if (m.id <= 0 || m.deliverAt < 0 || m.text.isBlank() || hasUnpairedSurrogate(m.text)) return null
        val role = when (m.role) {
            Role.USER -> "user"
            Role.COMPANION -> "companion"
            else -> return null
        }
        val id = "t${m.id}"
        if (!LinkV2.wireId(id)) return null
        return "{\"id\":${jsonStr(id)},\"role\":${jsonStr(role)},\"text\":${jsonStr(m.text)},\"at\":${m.deliverAt}}"
    }

    private fun pack(view: View, head: String, maxBytes: Int, seq: Long, revision: Long): BuildResult {
        val mid = "],\"messages\":["
        val tailPrefix = "],\"moreMemories\":"
        val between = ",\"moreMessages\":"
        val headB = bytes(head)
        val midB = bytes(mid)
        val tailB = bytes(tailPrefix)
        val betweenB = bytes(between)
        fun totalSize(memBytes: Int, msgBytes: Int, omittedMem: Int, omittedMsg: Int): Int =
            headB + memBytes + midB + msgBytes + tailB + digits(omittedMem) + betweenB + digits(omittedMsg) + 1

        val memories = view.memories
            .sortedWith(compareByDescending<Memory> { it.importance }.thenByDescending { it.createdAt }.thenBy { it.id })
        val totalMem = view.totalMem
        val totalMsg = view.totalMsg
        if (totalSize(0, 0, 0, 0) > maxBytes) return BuildResult.TooLarge

        val acceptedMem = ArrayList<String>()
        var memBytes = 0
        for (m in memories) {
            val item = memoryItem(m) ?: continue // damaged optional row: skipped and counted once in omissions
            val itemB = bytes(item)
            val newBytes = memBytes + (if (acceptedMem.isNotEmpty()) 1 else 0) + itemB
            val newCount = acceptedMem.size + 1
            val fit = totalSize(newBytes, 0, (totalMem - newCount).coerceAtLeast(0), totalMsg)
            if (fit <= maxBytes) {
                acceptedMem += item
                memBytes = newBytes
            }
        }

        val acceptedMsg = ArrayList<Triple<Long, Long, String>>() // deliverAt, id, item
        var msgBytes = 0
        for (m in view.messages) {
            val item = messageItem(m) ?: continue // damaged optional row: skipped and counted once
            val itemB = bytes(item)
            val newBytes = msgBytes + (if (acceptedMsg.isNotEmpty()) 1 else 0) + itemB
            val newCount = acceptedMsg.size + 1
            val fit = totalSize(memBytes, newBytes, (totalMem - acceptedMem.size).coerceAtLeast(0), (totalMsg - newCount).coerceAtLeast(0))
            if (fit <= maxBytes) {
                acceptedMsg += Triple(m.deliverAt, m.id, item)
                msgBytes = newBytes
            }
        }

        val omittedMem = (totalMem - acceptedMem.size).coerceAtLeast(0)
        val omittedMsg = (totalMsg - acceptedMsg.size).coerceAtLeast(0)
        val orderedMsg = acceptedMsg.sortedWith(compareBy<Triple<Long, Long, String>> { it.first }.thenBy { it.second })
        val body = buildString {
            append(head)
            append(acceptedMem.joinToString(","))
            append(mid)
            append(orderedMsg.joinToString(",") { it.third })
            append(tailPrefix)
            append(omittedMem)
            append(between)
            append(omittedMsg)
            append('}')
        }
        val data = body.toByteArray(Charsets.UTF_8)
        if (data.size != totalSize(memBytes, msgBytes, omittedMem, omittedMsg) || data.size > maxBytes) return BuildResult.TooLarge
        return BuildResult.Ok(Built(data, LinkState.sha256Hex(data), omittedMem, omittedMsg, seq, revision))
    }
}
