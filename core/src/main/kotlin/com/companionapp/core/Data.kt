package com.companionapp.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** The character as a V2 character card (chara_card_v2), which other companion apps can read. */
object CardExport {
    /**
     * Round 4, A3/A5a: a portable card carries no archive, and old work picks only as an accurate projection.
     * The public description uses the same resolved facts as every other consumer when a catalogue is
     * supplied ([options]); with no catalogue the authored prose stays exactly as before. The scenario uses
     * the actual relationship kind when the custom label is blank, and the extension keeps the full card.
     */
    fun toV2(
        c: CharacterCard, creator: String = "Companion app",
        options: Map<String, OptionFile> = emptyMap(), weekContent: WeekContent = WeekContent.EMPTY,
        keptConflicts: Set<String> = emptySet(),
    ): String {
        val safe = WeekLegacy.portable(c).copy(profileRemoved = emptyList())
        fun text(field: String): String = Facts.publicText(safe, field, options, weekContent, keptConflicts)
        val relationship = c.relationship.trim().ifBlank { BondWords.kind(c) }
        val description = buildString {
            fun line(label: String, v: String) { if (v.isNotBlank()) appendLine("$label: ${v.trim()}") }
            line("Age", c.age); line("Gender", c.gender); line("Pronouns", c.pronouns); line("City", c.city); line("Work", text("work"))
            line("Home", text("home")); line("Family", text("family")); line("Friends", text("friends"))
            line("Values", text("values")); line("Interests", text("interests")); line("Appearance", text("appearance"))
            val biography = text("biography").trim()
            if (biography.isNotBlank()) { appendLine(); appendLine(biography) }
        }.trim()
        val examples = c.samples.lines().map { it.trim() }.filter { it.isNotEmpty() }
            .joinToString("\n") { "<START>\n{{char}}: " + it.replace(Regex("""^\[[^\]]+]\s*"""), "") }
        val o = buildJsonObject {
            put("spec", "chara_card_v2")
            put("spec_version", "2.0")
            put("data", buildJsonObject {
                put("name", c.name)
                put("description", description)
                put("personality", c.personality)
                put("scenario", (if (relationship.isBlank()) "{{char}} and {{user}} text each other."
                    else "{{char}} is {{user}}'s $relationship, and the two of them text each other.") +
                    (if (c.meeting.isBlank()) "" else " How they met: ${c.meeting.trim()}"))
                put("first_mes", "")
                put("mes_example", examples)
                put("creator_notes", "Exported from the companion app. The extension holds the full card, including its voice and hours.")
                put("system_prompt", "")
                put("post_history_instructions", "")
                put("alternate_greetings", buildJsonArray { })
                put("tags", buildJsonArray { c.tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { add(JsonPrimitive(it)) } })
                put("creator", creator)
                put("character_version", "")
                put("extensions", buildJsonObject {
                    put("companion_app", lenientJson.parseToJsonElement(lenientJson.encodeToString(CharacterCard.serializer(), safe)))
                })
            })
        }
        return o.toString()
    }

    /** Reads a V2 card: our own extension when it's there, else the card's general fields. */
    fun fromV2(json: String, tags: List<Tag> = emptyList()): CharacterCard {
        val root = lenientJson.parseToJsonElement(json).jsonObject
        val data = (root["data"] as? JsonObject) ?: root
        (data["extensions"] as? JsonObject)?.get("companion_app")?.let {
            // A card exported before version 2 is moved to the new shape the same way a saved one is.
            val own = (it as? JsonObject)?.takeIf { o -> CardMigration.needs(o) }?.let { o -> CardMigration.migrate(o, tags).card } ?: it
            return CardMigration.withCurrentPickIds(lenientJson.decodeFromString(CharacterCard.serializer(), own.toString()))
        }
        val samples = data["mes_example"].asText().lines()
            .map { it.trim().removePrefix("{{char}}:").removePrefix("${data["name"].asText()}:").trim() }
            .filter { it.isNotEmpty() && it != "<START>" && !it.startsWith("{{user}}") }
            .joinToString("\n")
        return CharacterCard(
            name = data["name"].asText(),
            relationship = "",
            personality = data["personality"].asText(),
            biography = data["description"].asText(),
            samples = samples,
        )
    }
}

object ChatExport {
    /** The whole chat as plain text, oldest first. */
    fun text(store: Store, clock: Clock, card: CharacterCard, now: Long = clock.now()): String {
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        val me = card.userName.ifBlank { "You" }
        val it = card.name.ifBlank { "Them" }
        return store.recentMessages(Int.MAX_VALUE).filter { m -> m.visibleAt(now) && m.kind != Message.KIND_NOTICE && m.role != Role.SYSTEM }
            .joinToString("\n") { m ->
                val who = if (m.role == Role.USER) me else it
                val body = when (m.kind) {
                    Message.KIND_IMAGE -> "[photo] ${m.text}".trim()
                    Message.KIND_PICTURE -> "[picture] ${m.text}".trim()
                    else -> m.text
                }
                "${clock.zoned(m.deliverAt).format(fmt)}  $who: $body"
            }
    }
}

data class DaySummary(
    val date: LocalDate,
    val fromYou: Int,
    val fromIt: Int,
    /** Minutes spent in back-and-forth, counting gaps under the idle limit. */
    val minutes: Int,
    /** Your messages sent between midnight and 5 AM. */
    val lateNight: Int,
)

data class WeekSummary(val days: List<DaySummary>, val previousWeekMinutes: Int, val costUsd: Double) {
    val minutes get() = days.sumOf { it.minutes }
    val fromYou get() = days.sumOf { it.fromYou }
}

/** How much you talked, day by day, for the wellbeing screen. */
object Wellbeing {
    fun week(store: Store, clock: Clock, idleMinutes: Int = 10, now: Long = clock.now()): WeekSummary {
        val today = clock.zoned(now).toLocalDate()
        val start = clock.at(today.minusDays(13), java.time.LocalTime.MIDNIGHT)
        val msgs = store.messagesBetween(start, now + 1)
            .filter { it.visibleAt(now) && it.kind != Message.KIND_NOTICE && it.role != Role.SYSTEM }
        fun day(d: LocalDate): DaySummary {
            val s = clock.at(d, java.time.LocalTime.MIDNIGHT)
            val e = clock.at(d.plusDays(1), java.time.LocalTime.MIDNIGHT)
            val ms = msgs.filter { it.deliverAt in s until e }.sortedBy { it.deliverAt }
            var minutes = 0L
            ms.zipWithNext().forEach { (a, b) ->
                val gap = b.deliverAt - a.deliverAt
                if (gap <= idleMinutes * 60_000L) minutes += gap
            }
            if (ms.isNotEmpty()) minutes += 60_000L
            return DaySummary(d, ms.count { it.role == Role.USER }, ms.count { it.role == Role.COMPANION },
                (minutes / 60_000L).toInt(), ms.count { it.role == Role.USER && clock.zoned(it.deliverAt).hour < 5 })
        }
        val days = (6 downTo 0).map { day(today.minusDays(it.toLong())) }
        val prev = (13 downTo 7).sumOf { day(today.minusDays(it.toLong())).minutes }
        val cost = store.costSince(clock.at(today.minusDays(6), java.time.LocalTime.MIDNIGHT))
        return WeekSummary(days, prev, cost)
    }
}

/** Deletes parts of what's kept on the phone. */
object DataWiper {
    const val CHAT = "chat"
    const val MEMORY = "memory"
    const val LIFE = "life"
    const val COSTS = "costs"

    val LIFE_KINDS = listOf(LifeRecords.K_ROUTINE, LifeRecords.K_OCCURRENCE, LifeRecords.K_PLAN, LifeRecords.K_EVENTS, LifeRecords.K_ILLNESS, LifeRecords.K_CAST,
        LifeRecords.K_JOIN, LifeRecords.K_APART, LifeRecords.K_PERSON_LINK, LifeRecords.K_STORY, LifeRecords.K_PLACE, LifeRecords.K_DIARY, LifeRecords.K_CLIMATE, LifeRecords.K_WEATHER,
        LifeRecords.K_FESTIVALS, LifeRecords.K_STATE, Evolution.K_SHARED, Evolution.K_PROPOSAL, Evolution.K_CHANGE, Evolution.K_DRAFT,
        Scout.K_FIND, Outreach.K_THREAD, Outreach.K_OPENING, Outreach.K_RARE_DAY, IllnessDrawMarkers.K_DRAW, Simulation.K_SIM, ShapingEvents.KIND, UsNotes.KIND)

    fun wipe(store: Store, part: String, deleteFile: (String) -> Unit = {}, keepPaths: () -> Set<String> = { emptySet() }) {
        // Files can't be put back, so they go only once everything else has.
        val files = mutableListOf<String>()
        store.transaction { wipeStored(store, part, keepPaths) { files += it } }
        files.forEach(deleteFile)
    }

    private fun wipeStored(store: Store, part: String, keepPaths: () -> Set<String>, deleteFile: (String) -> Unit) {
        when (part) {
            CHAT -> {
                val keep = keepPaths()
                for (key in store.kvKeys(PictureTakes.KIND_PREFIX)) {
                    PictureTakes.dropMessage(store, key.removePrefix(PictureTakes.KIND_PREFIX)) { path ->
                        if (path !in keep) deleteFile(path)
                    }
                }
                for (key in store.kvKeys(CompanionEngine.KEY_IMAGE_PATH)) store.get(key)?.let { if (it !in keep) deleteFile(it) }
                store.wipe("messages")
                listOf("exchange.", "image.path.", "image.desc.", "image.request", "image.ask_pending", "link.", "recall.",
                    "picture_takes.", "picture_kept.", PictureMoments.KEY_UNSAVED, Outreach.KEY_WHY, EditStyleFeedback.PREFIX).forEach { store.deleteKvPrefix(it) }
                listOf(Reactions.K_REACTION, Reactions.K_REPLY, LinkPreviewer.K_PREVIEW).forEach { clear(store, it) }
                Reminders.chatDeleted(store)
            }
            MEMORY -> {
                MemoryKeeper.forgetAll(store)
                store.deleteKvPrefix("recall.")
                listOf(Simulation.K_SIM, Outreach.K_THREAD).forEach { clear(store, it) }
                val promised = Reminders(store, Clock()).active().map { it.planId }.toSet()
                plans(store).filter { it.storyId.isBlank() && it.id !in promised }.forEach { store.putRecord(Loops.KIND, it.id, null) }
                Reminders.dropOrphans(store)
                // A first message already written from what they remembered.
                store.records(Outreach.K_OPENING).forEach { (key, json) ->
                    val o = runCatching { lenientJson.decodeFromString(Opening.serializer(), json) }.getOrNull()
                    if (o?.status == "pending") store.putRecord(Outreach.K_OPENING, key, null)
                }
            }
            LIFE -> {
                // Saved details can still name a person, a block of hours or an event by ID, so the counters carry on.
                val counters = listOf(LifeRecords.KEY_NEXT_ID, LifeRecords.KEY_LAST_BLOCK, ShapingEvents.KEY_NEXT).associateWith(store::get)
                listOf("life.", "evolution.", "scout.", "outreach.", "shaping.", Outreach.KEY_WHY).forEach { store.deleteKvPrefix(it) }
                counters.forEach { (key, value) -> store.put(key, value) }
                // The hours they pointed at are gone; how each activity's hours work is part of the profile.
                WeekLinks.read(store).let { if (it.links.isNotEmpty()) WeekLinks.write(store, it.copy(links = emptyList())) }
                store.put(TagEffects.KEY_LEDGER, null)
                ConflictLedger.clear(store)
                store.put(Loops.KEY_STORIES, null)
                store.wipe("bond_events")
                // Story loops carry life text too; keep loops from chat.
                plans(store).filter { it.storyId.isNotBlank() }.forEach { store.putRecord(Loops.KIND, it.id, null) }
                // Its life's records only; behaviour releases and link previews stay.
                LIFE_KINDS.forEach { clear(store, it) }
                // A reminder belongs to the person's own plan, so it stays as long as that does.
                Reminders.dropOrphans(store)
            }
            COSTS -> { store.wipe("costs"); store.deleteKvPrefix(SpendLedger.KEY_HELD) }
        }
    }

    private fun clear(store: Store, kind: String) = store.records(kind).forEach { (key, _) -> store.putRecord(kind, key, null) }

    private fun plans(store: Store) = store.records(Loops.KIND).mapNotNull { (_, json) ->
        runCatching { lenientJson.decodeFromString(OpenLoop.serializer(), json) }.getOrNull()
    }
}

