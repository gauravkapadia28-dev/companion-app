package com.companionapp.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A field the person made. [topic] is an [Entry.Topic] name; a field with a [parentId] sits where its parent does. */
@Serializable
data class ProfileField(
    val id: String,
    val label: String,
    val formerLabels: List<String> = emptyList(),
    val topic: String = "",
    val parentId: String = "",
    val version: Int = 0,
)

enum class LinkKind { PERSON, EVENT, HOME, ACTIVITY, ENTRY }

@Serializable
data class ProfileLink(val kind: LinkKind, val targetId: String)

/** A sentence of the Bio, kept as its exact words and some of the words either side. */
@Serializable
data class BioPassage(val text: String, val before: String = "", val after: String = "",
                      val pick: BioPick? = null)

/** Only used when the surrounding words cannot distinguish an explicit selection. */
@Serializable
data class BioPick(val start: Int, val revision: String)

/** PREVIOUSLY was true once; CORRECTED never was. */
enum class WordingChange { PREVIOUSLY, CORRECTED }

@Serializable
data class EarlierWording(val text: String, val change: WordingChange)

/**
 * One saved detail in the person's own words. A blank or missing [fieldId] means Unfiled.
 * [attributionPending] marks a detail nobody has yet said who it is about; it is never used in replies.
 */
@Serializable
data class ProfileEntry(
    val id: String,
    val text: String,
    val fieldId: String = "",
    val note: String = "",
    val tags: List<String> = emptyList(),
    val links: List<ProfileLink> = emptyList(),
    val passage: BioPassage? = null,
    val earlier: List<EarlierWording> = emptyList(),
    val attributionPending: Boolean = false,
    val version: Int = 0,
    val at: Long = 0,
)

/** A deleted detail, under its old ID: its words and the Bio passage it was linked to. */
@Serializable
data class RemovedDetail(val id: String, val text: String, val passage: String = "")

/** Where a saved passage is in the Bio as it reads now. */
sealed interface PassageState {
    data class Found(val start: Int, val end: Int) : PassageState
    data class Ambiguous(val choices: List<Found>) : PassageState
    data object Gone : PassageState
}

object BioPassages {
    private const val CONTEXT_WORDS = 6
    private val SPACE = Regex("\\s+")

    private fun words(text: String) = text.split(SPACE).filter { it.isNotEmpty() }

    /** The passage at [start] until [end], or null when that selects nothing. */
    fun capture(bio: String, start: Int, end: Int): BioPassage? {
        if (start < 0 || end > bio.length || start >= end) return null
        val selected = bio.substring(start, end)
        val text = selected.trim()
        if (text.isEmpty()) return null
        val from = start + selected.indexOf(text)
        return BioPassage(
            text,
            words(bio.substring(0, from)).takeLast(CONTEXT_WORDS).joinToString(" "),
            words(bio.substring(from + text.length)).take(CONTEXT_WORDS).joinToString(" "),
        )
    }

    fun selected(bio: String, start: Int, end: Int): BioPassage? {
        val source = capture(bio, start, end) ?: return null
        val offset = start + bio.substring(start, end).indexOf(source.text)
        if ((resolve(bio, source) as? PassageState.Found)?.start == offset) return source
        return source.copy(pick = BioPick(offset, LinkState.sha256Hex(bio)))
    }

    /** The only occurrence, or the only one with matching words on either side; otherwise the person chooses. */
    fun resolve(bio: String, passage: BioPassage): PassageState {
        if (passage.text.isEmpty()) return PassageState.Gone
        val found = generateSequence(bio.indexOf(passage.text).takeIf { it >= 0 }) { at ->
            bio.indexOf(passage.text, at + 1).takeIf { it >= 0 }
        }.map { PassageState.Found(it, it + passage.text.length) }.toList()
        if (found.isEmpty()) return PassageState.Gone
        passage.pick?.let { pick ->
            if (pick.revision == LinkState.sha256Hex(bio)) {
                found.firstOrNull { it.start == pick.start }?.let { return it }
            }
            // Even a single survivor might be the twin the user did not choose.
            return PassageState.Ambiguous(found)
        }
        if (found.size == 1) return found[0]
        val before = words(passage.before)
        val after = words(passage.after)
        val plausible = found.filter { f ->
            val left = words(bio.substring(0, f.start))
            val right = words(bio.substring(f.end))
            (before.isNotEmpty() && left.takeLast(before.size) == before) ||
                (after.isNotEmpty() && right.take(after.size) == after)
        }
        return plausible.singleOrNull() ?: PassageState.Ambiguous(plausible.ifEmpty { found })
    }
}

/** What Delete will take with it. [linkedFrom] are other details that lose their link to this one. */
data class EntryDeletion(val entry: ProfileEntry, val passage: PassageState?, val linkedFrom: List<ProfileEntry>)

/** What a field holds, for Move and Remove field. */
data class FieldContents(val entries: List<ProfileEntry>, val fields: List<ProfileField>)

/**
 * The person's own fields and saved details. Every change is a pure card-to-card step, so a screen can run it on
 * a draft. New IDs come from [nextFieldId] and [nextEntryId], whose store counters never go back.
 */
object ProfileDetails {
    private const val KEY_NEXT_FIELD = "profile.next_field"
    private const val KEY_NEXT_ENTRY = "profile.next_entry"
    private const val FIELD_PREFIX = "pf"
    private const val ENTRY_PREFIX = "pe"

    /** Card properties that Undo restores item by item. */
    internal val ITEM_FIELDS = setOf("profileFields", "profileEntries", "profileRemoved", "bondPeriods", "userNicknames", "interestEntries")

    private fun highest(ids: List<String>, prefix: String): Long =
        ids.mapNotNull { it.removePrefix(prefix).toLongOrNull() }.maxOrNull() ?: 0L

    internal fun allocate(store: Store, key: String, prefix: String, used: List<String>): String = store.transaction {
        val next = maxOf(store.get(key)?.toLongOrNull() ?: 1L, highest(used, prefix) + 1)
        store.put(key, (next + 1).toString())
        "$prefix$next"
    }

    fun nextFieldId(store: Store, card: CharacterCard): String =
        allocate(store, KEY_NEXT_FIELD, FIELD_PREFIX, card.profileFields.map { it.id })

    fun nextEntryId(store: Store, card: CharacterCard): String =
        allocate(store, KEY_NEXT_ENTRY, ENTRY_PREFIX, card.profileEntries.map { it.id })

    /** Moves the counters past every ID on [card], which may be imported or about to be rolled back. */
    fun reserveIds(store: Store, card: CharacterCard) {
        store.transaction {
            reserve(store, KEY_NEXT_FIELD, FIELD_PREFIX, card.profileFields.map { it.id })
            reserve(store, KEY_NEXT_ENTRY, ENTRY_PREFIX, card.profileEntries.map { it.id })
        }
    }

    internal fun reserve(store: Store, key: String, prefix: String, used: List<String>) {
        val to = highest(used, prefix) + 1
        if (to > (store.get(key)?.toLongOrNull() ?: 1L)) store.put(key, to.toString())
    }

    /** Blank or repeated IDs, which would make edits ambiguous. */
    fun duplicateIds(card: CharacterCard): List<String> =
        listOf(card.profileFields.map { it.id }, card.profileEntries.map { it.id }).flatMap(::repeated)

    internal fun repeated(ids: List<String>): List<String> =
        ids.groupingBy { it }.eachCount().filter { it.key.isBlank() || it.value > 1 }.keys.map { it.ifBlank { "(blank)" } }

    // ---- reading ----

    fun field(card: CharacterCard, id: String): ProfileField? = card.profileFields.firstOrNull { it.id == id }
    fun entry(card: CharacterCard, id: String): ProfileEntry? = card.profileEntries.firstOrNull { it.id == id }

    fun isUnfiled(card: CharacterCard, entry: ProfileEntry): Boolean = field(card, entry.fieldId) == null
    fun unfiled(card: CharacterCard): List<ProfileEntry> = card.profileEntries.filter { isUnfiled(card, it) }

    /** The field and its parents, outermost first. */
    fun path(card: CharacterCard, fieldId: String): List<ProfileField> {
        val out = mutableListOf<ProfileField>()
        var next = field(card, fieldId)
        while (next != null && out.none { it.id == next!!.id }) {
            out.add(0, next)
            next = field(card, next.parentId)
        }
        return out
    }

    /** The [Entry.Topic] name the field sits under, or blank. */
    fun topicOf(card: CharacterCard, fieldId: String): String = path(card, fieldId).firstOrNull()?.topic.orEmpty()

    /** For telling two fields with one name apart: "Life so far › Keepsakes". */
    fun location(card: CharacterCard, fieldId: String): String {
        val topic = Entry.Topic.entries.firstOrNull { it.name == topicOf(card, fieldId) }?.title
        val names = listOfNotNull(topic) + path(card, fieldId).map { it.label }
        return if (names.isEmpty()) "Unfiled" else names.joinToString(" › ")
    }

    /** Fields to offer while a name is typed, by current or former name. */
    fun matchingFields(card: CharacterCard, typed: String): List<ProfileField> {
        val wanted = Facts.normalize(typed)
        return card.profileFields.filter { f ->
            (listOf(f.label) + f.formerLabels).any { Facts.normalize(it).contains(wanted) }
        }
    }

    /** Existing spellings to offer while a tag is typed. The chosen label is saved exactly. */
    fun tagSuggestions(card: CharacterCard, typed: String): List<String> {
        val wanted = Facts.normalize(typed)
        return card.profileEntries.flatMap { it.tags }.distinct().filter { Facts.normalize(it).contains(wanted) }
    }

    fun linkedTo(card: CharacterCard, kind: LinkKind, targetId: String): List<ProfileEntry> =
        card.profileEntries.filter { ProfileLink(kind, targetId) in it.links }

    fun passageState(card: CharacterCard, entry: ProfileEntry): PassageState? =
        entry.passage?.let { BioPassages.resolve(card.biography, it) }

    // ---- fields ----

    fun addField(card: CharacterCard, id: String, label: String, topic: String = "", parentId: String = ""): CharacterCard {
        require(id.isNotBlank() && field(card, id) == null) { "A field needs a new ID." }
        require(label.isNotBlank()) { "A field needs a name." }
        require(parentId.isEmpty() || field(card, parentId) != null) { "That parent field isn't there." }
        return card.copy(profileFields = card.profileFields + ProfileField(id, label.trim(), topic = topic, parentId = parentId))
    }

    private fun updateField(card: CharacterCard, id: String, change: (ProfileField) -> ProfileField): CharacterCard =
        card.copy(profileFields = card.profileFields.map { f ->
            if (f.id != id) return@map f
            val next = change(f)
            if (next == f) f else next.copy(version = f.version + 1)
        })

    /** A real rename keeps the old name findable; [correctingTypo] doesn't. */
    fun renameField(card: CharacterCard, id: String, label: String, correctingTypo: Boolean = false): CharacterCard {
        require(label.isNotBlank()) { "A field needs a name." }
        val name = label.trim()
        return updateField(card, id) { f ->
            val former = if (correctingTypo || f.label == name) f.formerLabels
                else (f.formerLabels + f.label).distinct() - name
            f.copy(label = name, formerLabels = former)
        }
    }

    fun moveField(card: CharacterCard, id: String, topic: String, parentId: String = ""): CharacterCard {
        require(parentId.isEmpty() || field(card, parentId) != null) { "That parent field isn't there." }
        require(path(card, parentId).none { it.id == id }) { "A field can't go inside itself." }
        return updateField(card, id) { it.copy(topic = topic, parentId = parentId) }
    }

    fun contents(card: CharacterCard, fieldId: String): FieldContents = FieldContents(
        card.profileEntries.filter { it.fieldId == fieldId }, card.profileFields.filter { it.parentId == fieldId },
    )

    /** Removes the field only. Its details go to [moveTo], or Unfiled when that is blank; inner fields move up. */
    fun removeField(card: CharacterCard, id: String, moveTo: String = ""): CharacterCard {
        val removed = field(card, id) ?: return card
        require(moveTo.isEmpty() || (moveTo != id && field(card, moveTo) != null)) { "That field isn't there." }
        var out = card
        for (inner in contents(card, id).fields) {
            out = updateField(out, inner.id) {
                it.copy(parentId = removed.parentId, topic = if (removed.parentId.isEmpty()) removed.topic else it.topic)
            }
        }
        for (e in contents(card, id).entries) out = move(out, e.id, moveTo)
        return out.copy(profileFields = out.profileFields.filterNot { it.id == id })
    }

    // ---- details ----

    /** Build the entire addition before handing it back to the private draft owner. */
    fun addFromDraft(store: Store, card: CharacterCard, edit: DetailEdit, at: Long,
                     cast: List<CastMember> = emptyList()): CharacterCard {
        val filing = requireNotNull(edit.filing)
        require(edit.text.isNotBlank() && filing.resolved(card))
        val events = if (filing.links.any { it.kind == LinkKind.EVENT })
            ShapingEvents(store) { ShapingConfig() }.all() else emptyList()
        require(filing.links.all { available(card, cast, it, events) })
        val parent = if (filing.create) nextFieldId(store, card) else filing.fieldId
        val next = if (filing.create) addField(card, parent, filing.query, topic = filing.topic) else card
        val id = nextEntryId(store, next)
        var result = add(next, id, edit.text, at, parent, passage = filing.source)
        if (filing.note.isNotBlank()) result = setNote(result, id, filing.note)
        for (tag in edit.tags.split(',')) result = tag(result, id, tag)
        for (target in filing.links) result = link(result, id, target)
        return result
    }

    fun add(
        card: CharacterCard, id: String, text: String, at: Long = 0, fieldId: String = "", passage: BioPassage? = null,
    ): CharacterCard {
        require(id.isNotBlank() && entry(card, id) == null) { "A detail needs a new ID." }
        require(text.isNotBlank()) { "A detail needs some words." }
        require(fieldId.isEmpty() || field(card, fieldId) != null) { "That field isn't there." }
        return card.copy(
            profileEntries = card.profileEntries + ProfileEntry(id, text, fieldId, passage = passage, at = at),
            // Writing it again on purpose takes the deletion back.
            profileRemoved = card.profileRemoved.filterNot { Facts.normalize(it.text) == Facts.normalize(text) },
        )
    }

    private fun update(card: CharacterCard, id: String, change: (ProfileEntry) -> ProfileEntry): CharacterCard =
        card.copy(profileEntries = card.profileEntries.map { e ->
            if (e.id != id) return@map e
            val next = change(e)
            if (next == e) e else next.copy(version = e.version + 1)
        })

    /** With no [change] this fixes wording; otherwise the old words are kept, marked as previous or mistaken. */
    fun edit(card: CharacterCard, id: String, text: String, change: WordingChange? = null): CharacterCard {
        require(text.isNotBlank()) { "A detail needs some words." }
        return update(card, id) { e ->
            if (e.text == text) return@update e
            val kept = if (change == null) e.earlier else e.earlier + EarlierWording(e.text, change)
            e.copy(text = text, earlier = kept.filterNot { it.text == text })
        }
    }

    fun setNote(card: CharacterCard, id: String, note: String): CharacterCard = update(card, id) { it.copy(note = note) }

    fun move(card: CharacterCard, id: String, fieldId: String): CharacterCard {
        require(fieldId.isEmpty() || field(card, fieldId) != null) { "That field isn't there." }
        return update(card, id) { it.copy(fieldId = fieldId) }
    }

    /** Null leaves the detail unlinked from the Bio. */
    fun setPassage(card: CharacterCard, id: String, passage: BioPassage?): CharacterCard =
        update(card, id) { it.copy(passage = passage) }

    /** The person's pick from [PassageState.Ambiguous]. */
    fun choosePassage(card: CharacterCard, id: String, choice: PassageState.Found): CharacterCard {
        val entry = entry(card, id) ?: return card
        val pending = passageState(card, entry) as? PassageState.Ambiguous ?: return card
        if (choice !in pending.choices) return card
        return setPassage(card, id, BioPassages.selected(card.biography, choice.start, choice.end))
    }

    fun available(card: CharacterCard, cast: List<CastMember>, target: ProfileLink,
                  events: List<ShapingEvent> = emptyList()): Boolean =
        target.targetId.isNotBlank() && when (target.kind) {
            LinkKind.PERSON -> cast.count { target.targetId == it.id || target.targetId in it.allIds } == 1
            LinkKind.ENTRY -> card.profileEntries.count { it.id == target.targetId } == 1
            LinkKind.EVENT -> events.count { it.id == target.targetId } == 1
            else -> false
        }

    fun tag(card: CharacterCard, id: String, tag: String): CharacterCard =
        if (tag.isBlank()) card else update(card, id) { it.copy(tags = (it.tags + tag.trim()).distinct()) }

    fun untag(card: CharacterCard, id: String, tag: String): CharacterCard = update(card, id) { it.copy(tags = it.tags - tag) }

    fun link(card: CharacterCard, id: String, link: ProfileLink): CharacterCard =
        update(card, id) { it.copy(links = (it.links + link).distinct()) }

    fun unlink(card: CharacterCard, id: String, link: ProfileLink): CharacterCard =
        update(card, id) { it.copy(links = it.links - link) }

    /** Nobody has said who this is about, so it waits in Unfiled and stays out of replies. */
    internal fun leaveOpen(card: CharacterCard, id: String): CharacterCard =
        update(card, id) { it.copy(fieldId = "", attributionPending = true) }

    internal fun settle(card: CharacterCard, id: String): CharacterCard = update(card, id) { it.copy(attributionPending = false) }

    fun deletion(card: CharacterCard, id: String): EntryDeletion? {
        val e = entry(card, id) ?: return null
        return EntryDeletion(e, passageState(card, e), linkedTo(card, LinkKind.ENTRY, id).filterNot { it.id == id })
    }

    /** Removes the detail and links to it, never the Bio. [keepNoteAs] saves its note as a new Unfiled detail. */
    fun delete(card: CharacterCard, id: String, keepNoteAs: String? = null): CharacterCard {
        val doomed = entry(card, id) ?: return card
        var out = card
        for (other in linkedTo(card, LinkKind.ENTRY, id)) out = unlink(out, other.id, ProfileLink(LinkKind.ENTRY, id))
        out = out.copy(profileEntries = out.profileEntries.filterNot { it.id == id },
            profileRemoved = out.profileRemoved + RemovedDetail(id, doomed.text, doomed.passage?.text.orEmpty()))
        return if (keepNoteAs == null || doomed.note.isBlank()) out else add(out, keepNoteAs, doomed.note, doomed.at)
    }

    // ---- undo ----

    private fun itemId(item: JsonElement): String = ((item as? JsonObject)?.get("id") as? JsonPrimitive)?.content.orEmpty()

    /**
     * Undoes one change to a list of items by ID. An item changed again since is left as it is, and the
     * second result says so.
     */
    internal fun undoItems(before: JsonElement?, after: JsonElement?, current: JsonElement?): Pair<JsonArray, Boolean> {
        fun list(e: JsonElement?) = (e as? JsonArray).orEmpty()
        val was = list(before).associateBy(::itemId)
        val made = list(after).associateBy(::itemId)
        val out = list(current).toMutableList()
        var kept = false
        for (id in was.keys + made.keys) {
            if (was[id] == made[id]) continue
            val at = out.indexOfFirst { itemId(it) == id }
            val now = out.getOrNull(at)
            if (now == was[id]) continue
            if (now != made[id]) { kept = true; continue }
            val old = was[id]
            when {
                old == null -> out.removeAt(at)
                at >= 0 -> out[at] = old
                else -> out.add(list(before).indexOf(old).coerceAtMost(out.size), old)
            }
        }
        return JsonArray(out) to kept
    }
}
