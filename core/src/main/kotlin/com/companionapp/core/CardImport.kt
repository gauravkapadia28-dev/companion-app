package com.companionapp.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * Round 4, A1 (Import): decode a character card separately from saving it. The preview shows the name,
 * the sections found, unsupported fields and a missing name so the owner can decide before a draft opens
 * or an existing person is replaced. Embedded prompt text is only ever stored as text, never executed.
 */
object CardImport {
    data class Preview(
        val native: Boolean,
        val card: CharacterCard?,
        val sections: List<String>,
        val unsupported: List<String>,
        val notes: List<String>,
        val error: String? = null,
    ) {
        val name: String get() = card?.name.orEmpty().trim()
        val missingName: Boolean get() = card != null && name.isEmpty()
        val usable: Boolean get() = card != null && error == null
    }

    /**
     * Round 4, A-D3 (D17): native card fields are read strictly, never coerced. A numeric, boolean,
     * null, object or array value where the card expects text is a malformed card, not a name or note.
     */
    private val strictCardJson = Json { ignoreUnknownKeys = true }

    private val UNSUPPORTED_GENERIC = listOf(
        "first_mes" to "First message",
        "alternate_greetings" to "Alternate greetings",
        "scenario" to "Scenario",
        "system_prompt" to "System prompt",
        "post_history_instructions" to "Post-history instructions",
        "character_book" to "Lorebook",
        "lorebook" to "Lorebook",
    )

    fun preview(raw: String, tags: List<Tag> = emptyList()): Preview {
        val root = runCatching { lenientJson.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return Preview(false, null, emptyList(), emptyList(), emptyList(),
                error = "That file isn't a character card.")
        val data = (root["data"] as? JsonObject) ?: root
        val extensions = data["extensions"] as? JsonObject
        val own = extensions?.get("companion_app") as? JsonObject
        return if (own != null) nativePreview(own, root, data, tags)
        else genericPreview(data, root)
    }

    private fun nativePreview(own: JsonObject, root: JsonObject, data: JsonObject, tags: List<Tag>): Preview {
        // Round 4, A-D3 (D17): the native name must be a JSON string. Numeric, boolean, null, object
        // and array forms are refused before any preview or migration can coerce them into text.
        own["name"]?.let { rawName ->
            if (rawName !is JsonPrimitive || !rawName.isString) {
                return Preview(true, null, emptyList(), emptyList(), emptyList(),
                    error = "This Companion card's name isn't text, so it couldn't be read.")
            }
        }
        val migrated = if (CardMigration.needs(own)) CardMigration.migrate(own, tags).card else own
        // Strict decoding: a wrong nested type (a number where text belongs) is refused rather than
        // silently stringified by lenient parsing. Valid legacy cards still migrate and decode here.
        val card = runCatching {
            CardMigration.withCurrentPickIds(strictCardJson.decodeFromString(CharacterCard.serializer(), migrated.toString()))
        }.getOrNull()
            ?: return Preview(true, null, emptyList(), emptyList(), emptyList(),
                error = "This Companion card couldn't be read.")
        // Round 4, A-D3 (D12): duplicate detail IDs make edit/remove/Undo ambiguous; refuse them.
        val duplicates = SupplementalDetails.duplicateIds(card)
        if (duplicates.isNotEmpty()) {
            return Preview(true, null, emptyList(), emptyList(), emptyList(),
                error = "This Companion card has more than one detail with the same ID (" +
                    duplicates.joinToString(", ") + "), so it couldn't be read.")
        }
        val activityDuplicates = card.week?.let { WeekEdit.duplicateActivityIds(it) }.orEmpty()
        if (activityDuplicates.isNotEmpty()) {
            return Preview(true, null, emptyList(), emptyList(), emptyList(),
                error = "This Companion card has more than one activity with the same ID (" +
                    activityDuplicates.joinToString(", ") + "), so it couldn't be read.")
        }
        val detailDuplicates = ProfileDetails.duplicateIds(card) + BondHistory.duplicateIds(card) +
            card.interestEntries.groupingBy { it.id }.eachCount().filterValues { it > 1 }.keys
        if (detailDuplicates.isNotEmpty()) {
            return Preview(true, null, emptyList(), emptyList(), emptyList(),
                error = "This Companion card has more than one saved detail with the same ID (" +
                    detailDuplicates.joinToString(", ") + "), so it couldn't be read.")
        }
        val sections = buildList {
            if (card.name.isNotBlank()) add("Name")
            if (card.age.isNotBlank() || card.gender.isNotBlank() || card.pronouns.isNotBlank()) add("About them")
            if (BondWords.kind(card).isNotBlank() || card.relationship.isNotBlank() || card.userName.isNotBlank() || card.meeting.isNotBlank() ||
                card.bondPeriods.isNotEmpty() || card.userNicknames.isNotEmpty()) add("Relationship")
            if (card.city.isNotBlank() || card.work.isNotBlank()) add("Work and city")
            if (card.appearance.isNotBlank()) add("Looks")
            if (card.personality.isNotBlank() || card.tags.isNotBlank()) add("Personality and tags")
            if (card.values.isNotBlank()) add("Values")
            if (card.interests.isNotBlank() || card.interestEntries.any { !it.removed }) add("Interests")
            if (card.biography.isNotBlank()) add("Life so far")
            if (card.home.isNotBlank()) add("Home")
            if (card.family.isNotBlank()) add("Family")
            if (card.friends.isNotBlank()) add("Friends")
            if (card.samples.isNotBlank()) add("Example messages")
            if (card.neverWords.isNotBlank() || card.neverDo.isNotBlank() || card.neverCallMe.isNotBlank()) add("Things they don't do")
            if (card.voice != VoiceProfile()) add("How they text")
            if (card.schedule != SimpleSchedule()) add("Routine and hours")
            if (card.picks.isNotEmpty()) add("Option picks")
            if (card.profileEntries.isNotEmpty() || card.profileFields.isNotEmpty()) add("Saved details")
        }
        val unsupported = unsupportedFields(data, root, native = true)
        val notes = buildList {
            if (card.name.isBlank()) add("No name yet: add one before starting to chat.")
            add("This is a Companion card. Voice, example messages, picks and hours are kept. " +
                "The text stays data; nothing in the file is run as an instruction.")
            if (unsupported.isNotEmpty()) add("Left out: ${unsupported.joinToString(", ")}.")
        }
        return Preview(true, card, sections, unsupported, notes)
    }

    private fun genericPreview(data: JsonObject, root: JsonObject): Preview {
        val card = runCatching { CardExport.fromV2(root.toString()) }.getOrNull()
            ?: return Preview(false, null, emptyList(), emptyList(), emptyList(),
                error = "That file isn't a character card.")
        val sections = buildList {
            if (card.name.isNotBlank()) add("Name")
            if (card.personality.isNotBlank()) add("Personality")
            if (card.biography.isNotBlank()) add("Life so far")
            if (card.samples.isNotBlank()) add("Example messages")
        }
        val unsupported = unsupportedFields(data, root, native = false)
        val notes = buildList {
            if (card.name.isBlank()) add("No name yet: add one before starting to chat.")
            add("Only the name, personality, description (read as Life so far) and example messages were read. " +
                "Looks, voice, hours, home, family, friends, values, interests and tags are left empty and can be added in the topics.")
            if (unsupported.isNotEmpty()) add("Left out: ${unsupported.joinToString(", ")}.")
        }
        return Preview(false, card, sections, unsupported, notes)
    }

    /** Known fields this app does not import, only listed when the file actually carries them. */
    private fun unsupportedFields(data: JsonObject, root: JsonObject, native: Boolean): List<String> {
        val out = linkedSetOf<String>()
        for ((key, label) in UNSUPPORTED_GENERIC) {
            // Our own export derives scenario from the relationship; it is not a lost field.
            if (native && key == "scenario") continue
            if (present(data[key])) out += label
        }
        val extensions = data["extensions"] as? JsonObject ?: root["extensions"] as? JsonObject
        if (extensions != null && extensions.keys.any { it != "companion_app" }) out += "Other-app extensions"
        // Root-level prompt overrides from other formats are never read or run.
        for ((key, label) in listOf("system_prompt" to "System prompt", "post_history_instructions" to "Post-history instructions")) {
            if (present(root[key])) out += label
        }
        return out.toList()
    }

    private fun present(value: Any?): Boolean = when (value) {
        null -> false
        is JsonPrimitive -> value.content.isNotBlank() && value.content != "{}" && value.content != "null"
        is JsonObject -> value.isNotEmpty()
        is JsonArray -> value.isNotEmpty()
        else -> true
    }
}
