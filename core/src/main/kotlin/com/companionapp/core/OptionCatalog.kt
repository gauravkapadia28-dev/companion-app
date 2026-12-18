package com.companionapp.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.random.Random

/*
 * Option catalogues (round 2, items 2, 3 and 7): hundreds of short picks for Work, Personality, Values, Interests,
 * Life so far, Home, Family, Friends and How they look, so a card can be built by choosing rather than typing.
 * Each field has one file, behaviour/settings/options_<field>.json, so catalogues ship with behaviour releases
 * (the update server only carries json files under settings and txt files under prompts). A missing or unreadable file is simply an
 * empty catalogue: older releases and broken files never stop the behaviour from loading.
 */

@Serializable
data class OptionWhen(
    /** Only for a companion at least this old. */
    val ageMin: Int? = null,
    /** Only for a companion at most this old. */
    val ageMax: Int? = null,
    /** Only once one of these option ids (in any catalogue) is picked, e.g. a grandchild needs a grown child. */
    val needsAny: List<String> = emptyList(),
    /** Only for these relationship kinds (friend, close friend, partner); empty means any. */
    val relationshipKinds: List<String> = emptyList(),
)

@Serializable
data class OptionItem(
    val id: String,
    /** The part of the field it belongs to (see [OptionPart]). */
    val part: String,
    /** What the chip says: at most 40 characters. */
    val label: String,
    /** The sentence it adds to the field: at most 90 characters. */
    val text: String,
    /** Other words for it, for search. */
    val aka: List<String> = emptyList(),
    /** Option ids that go well with it; they are offered first once it is picked. */
    val near: List<String> = emptyList(),
    /** Option ids that contradict it; they are hidden once it is picked. */
    val far: List<String> = emptyList(),
    @SerialName("when") val whenRule: OptionWhen = OptionWhen(),
    /** Voice or behaviour settings it implies, as Tags do (keys are checked by the validator). */
    val sets: Map<String, String> = emptyMap(),
)

@Serializable
data class OptionPart(
    val id: String,
    val label: String,
    /** How many to pick at least (0 means the part is optional). */
    val min: Int = 0,
    /** How many may be picked at most. */
    val max: Int = 1,
)

@Serializable
data class OptionFile(
    val field: String,
    /** seed while it is being filled in; complete once it has its full size (the validator then checks counts). */
    val status: String = STATUS_SEED,
    val parts: List<OptionPart> = emptyList(),
    val options: List<OptionItem> = emptyList(),
) {
    fun part(id: String): OptionPart? = parts.firstOrNull { it.id == id }
    fun byId(id: String): OptionItem? = options.firstOrNull { it.id == id }

    companion object {
        const val STATUS_SEED = "seed"
        const val STATUS_COMPLETE = "complete"
    }
}

object OptionCatalog {
    /** Fields with a catalogue, in screen order. Each is read from settings/options_<field>.json. */
    val FIELDS = listOf("work", "personality", "values", "interests", "biography", "home", "family", "friends", "appearance")

    fun path(field: String) = "settings/options_$field.json"

    /** Every catalogue [read] can find and parse; the rest are left out. */
    fun load(read: (String) -> String?): Map<String, OptionFile> = FIELDS.mapNotNull { f ->
        val text = read(path(f)) ?: return@mapNotNull null
        runCatching { lenientJson.decodeFromString(OptionFile.serializer(), text) }.getOrNull()
            ?.takeIf { it.field == f }?.let { f to it }
    }.toMap()
}

/** Which options to offer next, given what is already picked. Pure, so it can be tested. */
object OptionFit {
    /**
     * The options of [file] that fit: not already picked, not contradicted by a pick (either way round), inside the
     * age window, with what they need picked, and right for the relationship kind. Options near a pick come first;
     * the rest are shuffled by [seed] so each visit shows a different spread. [part] narrows to one part.
     */
    fun fitting(
        file: OptionFile,
        picked: Set<String>,
        age: Int? = null,
        relationshipKind: String = "",
        part: String? = null,
        seed: Long = 0,
        allOptions: Map<String, OptionFile> = mapOf(file.field to file),
    ): List<OptionItem> {
        val pickedItems = allOptions.values.flatMap { f -> f.options.filter { it.id in picked } }
        val farOfPicks = pickedItems.flatMap { it.far }.toSet()
        val nearOfPicks = pickedItems.flatMap { it.near }.toSet()
        val kind = relationshipKind.trim().lowercase().ifBlank { "close friend" }
        val ok = file.options.filter { o ->
            o.id !in picked &&
                (part == null || o.part == part) &&
                o.id !in farOfPicks && o.far.none { it in picked } &&
                (age == null || ((o.whenRule.ageMin ?: 0) <= age && age <= (o.whenRule.ageMax ?: Int.MAX_VALUE))) &&
                (o.whenRule.needsAny.isEmpty() || o.whenRule.needsAny.any { it in picked }) &&
                (o.whenRule.relationshipKinds.isEmpty() || o.whenRule.relationshipKinds.any { it.trim().lowercase() == kind })
        }
        val rnd = Random(seed)
        val (near, rest) = ok.partition { it.id in nearOfPicks || it.near.any { n -> n in picked } }
        return near.shuffled(rnd) + rest.shuffled(rnd)
    }

    /** The field text for [ids], one sentence per pick, in the file's part order. Unknown ids are skipped. */
    fun text(file: OptionFile, ids: List<String>): String {
        val order = file.parts.map { it.id }
        return ids.mapNotNull { file.byId(it) }.distinctBy { it.id }
            .sortedBy { order.indexOf(it.part).let { i -> if (i < 0) Int.MAX_VALUE else i } }
            .joinToString(" ") { it.text.trim() }
    }

    /** Whether a part may take one more pick. */
    fun roomIn(file: OptionFile, part: String, picked: Set<String>): Boolean {
        val p = file.part(part) ?: return false
        return file.options.count { it.part == part && it.id in picked } < p.max.coerceAtLeast(1)
    }
}

/** Checks a catalogue before it ships; the tests run it over every file in the repo. */
object OptionValidator {
    const val LABEL_MAX = 40
    const val TEXT_MAX = 90
    /** A complete catalogue has at least this many options in each part. */
    const val COMPLETE_MIN_PER_PART = 20

    /** Words no option may use: companions are adults, and the catalogues stay non-explicit. */
    val BANNED = listOf("teen", "teenage", "schoolgirl", "schoolboy", "underage", "loli", "shota", "childlike", "child-like",
        "barely legal", "nude", "naked", "nsfw", "explicit")

    fun problems(file: OptionFile, expectedField: String? = null, otherIds: Set<String> = emptySet(),
                 allowedSets: Set<String>? = null): List<String> {
        val out = mutableListOf<String>()
        if (expectedField != null && file.field != expectedField) out += "field is '${file.field}', expected '$expectedField'"
        if (file.status != OptionFile.STATUS_SEED && file.status != OptionFile.STATUS_COMPLETE) out += "status '${file.status}' is neither seed nor complete"
        val partIds = file.parts.map { it.id }
        partIds.groupBy { it }.filter { it.value.size > 1 }.keys.forEach { out += "part '$it' appears twice" }
        file.parts.filter { it.max < 1 || it.min < 0 || it.min > it.max }.forEach { out += "part '${it.id}' has bad min/max" }
        val ids = file.options.map { it.id }
        ids.groupBy { it }.filter { it.value.size > 1 }.keys.forEach { out += "id '$it' appears twice" }
        val known = ids.toSet() + otherIds
        for (o in file.options) {
            if (!Regex("[a-z0-9_]+").matches(o.id)) out += "id '${o.id}' should be lowercase letters, digits and _"
            if (o.part !in partIds) out += "${o.id}: unknown part '${o.part}'"
            if (o.label.isBlank() || o.label.length > LABEL_MAX) out += "${o.id}: label must be 1 to $LABEL_MAX characters"
            if (o.text.isBlank() || o.text.length > TEXT_MAX) out += "${o.id}: text must be 1 to $TEXT_MAX characters"
            (o.near + o.far + o.whenRule.needsAny).filter { it !in known }.forEach { out += "${o.id}: refers to unknown '$it'" }
            if (o.id in o.near || o.id in o.far) out += "${o.id}: refers to itself"
            o.near.filter { it in o.far }.forEach { out += "${o.id}: '$it' is both near and far" }
            val words = (o.label + " " + o.text + " " + o.aka.joinToString(" ")).lowercase()
            BANNED.filter { Regex("\\b" + Regex.escape(it) + "\\b").containsMatchIn(words) }.forEach { out += "${o.id}: uses '$it'" }
            if (allowedSets != null) o.sets.keys.filter { it !in allowedSets }.forEach { out += "${o.id}: sets unknown '$it'" }
            val w = o.whenRule
            if (w.ageMin != null && w.ageMin < 18) out += "${o.id}: ageMin is under 18"
            if (w.ageMin != null && w.ageMax != null && w.ageMin > w.ageMax) out += "${o.id}: ageMin is above ageMax"
        }
        // Labels in one part that say nearly the same thing make the picker feel repetitive.
        for ((part, items) in file.options.groupBy { it.part }) {
            for (i in items.indices) for (j in i + 1 until items.size) {
                val a = items[i]; val b = items[j]
                if (a.label.trim().equals(b.label.trim(), ignoreCase = true)) out += "$part: '${a.id}' and '${b.id}' share a label"
                else if (similarity(a.label, b.label) >= 0.7) out += "$part: '${a.label}' and '${b.label}' are too alike"
            }
        }
        if (file.status == OptionFile.STATUS_COMPLETE) {
            for (p in file.parts) {
                val n = file.options.count { it.part == p.id }
                if (n < COMPLETE_MIN_PER_PART) out += "part '${p.id}' has $n options; a complete catalogue needs $COMPLETE_MIN_PER_PART"
            }
        }
        return out
    }

    /** Word overlap of two labels (Jaccard), ignoring case and very short words. */
    fun similarity(a: String, b: String): Double {
        fun words(s: String) = s.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length > 2 }.toSet()
        val x = words(a); val y = words(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        return x.intersect(y).size.toDouble() / x.union(y).size
    }
}
