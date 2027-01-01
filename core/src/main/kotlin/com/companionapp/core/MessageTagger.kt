package com.companionapp.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

data class TurnTagResult(
    val tags: List<ItemTag>,
    val entities: List<ItemEntity>,
    val temporal: List<ItemTemporal>,
    val speechActs: Set<String>,
)

data class TurnTagPatch(
    val messageId: Long,
    val topicTags: List<String> = emptyList(),
    val eventKey: String = "",
    val episodeLabel: String = "",
    val speechActs: List<String> = emptyList(),
)

class MessageTagger(
    private val store: Store,
    private val clock: Clock,
) {
    fun tagAndIndex(msg: Message, card: CharacterCard, cast: List<CastMember>): TurnTagResult {
        val guard = Exclusions.guard(store)
        val safe = guard.usable(msg.text)
        if (safe == null) {
            store.index().purgeIndexFor(IndexItemType.MSG, msg.id)
            return TurnTagResult(emptyList(), emptyList(), emptyList(), emptySet())
        }
        val res = extract(msg, card, cast, guard)
        val idx = store.index()
        idx.replaceItemTags(IndexItemType.MSG, msg.id, res.tags)
        idx.replaceItemEntities(IndexItemType.MSG, msg.id, res.entities)
        idx.replaceItemTemporal(IndexItemType.MSG, msg.id, res.temporal)
        val tagsText = res.tags.joinToString(" ") { it.tag }
        idx.upsertFts(IndexItemType.MSG, msg.id, "", safe, tagsText)
        return res
    }

    fun extract(msg: Message, card: CharacterCard, cast: List<CastMember>, guard: ExclusionGuard): TurnTagResult {
        val safe = guard.usable(msg.text) ?: return TurnTagResult(emptyList(), emptyList(), emptyList(), emptySet())
        val lower = safe.lowercase()
        val tokens = Words.tokens(safe).toSet()

        val tagSet = linkedSetOf<String>()
        // 1. Topics from SelectiveContext.TOPIC_CATEGORIES + extra Phase 3 categories
        for ((cat, kws) in SelectiveContext.TOPIC_CATEGORIES) {
            if (kws.any { it in tokens || (it.contains(' ') && it in lower) }) {
                tagSet += "topic:${slug(cat)}"
            }
        }
        for ((cat, kws) in EXTRA_TOPIC_KEYWORDS) {
            if (kws.any { it in tokens || (it.contains(' ') && it in lower) }) {
                tagSet += "topic:$cat"
            }
        }
        // Active interest entries
        for (interest in card.interestEntries.filter { !it.removed && !it.past }) {
            val label = interest.text.trim()
            if (label.length >= 3 && Regex("""\b${Regex.escape(label.lowercase())}\b""").containsMatchIn(lower)) {
                tagSet += "topic:${slug(label)}"
            }
        }

        // 2. Speech acts
        val speechActs = linkedSetOf<String>()
        for ((act, regex) in SPEECH_ACT_PATTERNS) {
            if (regex.containsMatchIn(safe)) {
                speechActs += act
                tagSet += "act:$act"
            }
        }

        // 3. Entities
        val entities = mutableListOf<ItemEntity>()
        val seenEntities = HashSet<Pair<String, String>>()

        // People (CastMember name + formerNames; >=2 matching same name => ambiguous = true)
        val nameMatches = linkedMapOf<String, MutableList<CastMember>>()
        for (m in cast) {
            val names = (listOf(m.name) + m.formerNames).map { it.trim() }.filter { it.length >= 2 }
            for (n in names) {
                val pat = Regex("""\b${Regex.escape(n.lowercase())}\b""")
                if (pat.containsMatchIn(lower)) {
                    nameMatches.getOrPut(n.lowercase()) { mutableListOf() }.add(m)
                }
            }
        }
        for ((_, members) in nameMatches) {
            val distinct = members.distinctBy { it.id }
            val ambiguous = distinct.size >= 2
            for (m in distinct) {
                if (seenEntities.add("person" to m.id)) {
                    entities += ItemEntity(IndexItemType.MSG, msg.id, "person", m.id, ambiguous = ambiguous)
                }
            }
        }

        // Homes (cities)
        for (h in card.homes) {
            val city = h.city.trim()
            if (city.length >= 2 && Regex("""\b${Regex.escape(city.lowercase())}\b""").containsMatchIn(lower)) {
                if (seenEntities.add("home" to h.id)) {
                    entities += ItemEntity(IndexItemType.MSG, msg.id, "home", h.id)
                }
            }
        }

        // Week activities
        card.week?.activities.orEmpty().forEach { a ->
            val title = a.title.trim()
            if (title.length >= 3 && Regex("""\b${Regex.escape(title.lowercase())}\b""").containsMatchIn(lower)) {
                if (seenEntities.add("activity" to a.id)) {
                    entities += ItemEntity(IndexItemType.MSG, msg.id, "activity", a.id)
                }
            }
        }

        // Capitalised places after to|in|from|at
        for (m in PLACE_TEXT_REGEX.findAll(safe)) {
            val place = m.groupValues[1].trim()
            val plLower = place.lowercase()
            if (plLower in PLACE_STOPWORDS) continue
            if (cast.any { it.name.equals(place, ignoreCase = true) }) continue
            if (seenEntities.add("place_text" to plLower)) {
                entities += ItemEntity(IndexItemType.MSG, msg.id, "place_text", plLower)
            }
        }

        // 4. Temporal anchors
        val temporal = extractTemporal(safe, msg)

        val tags = tagSet.map { ItemTag(IndexItemType.MSG, msg.id, it, source = "auto", weight = 1.0) }
        return TurnTagResult(tags, entities, temporal, speechActs)
    }

    fun applyCaptureTurnTags(items: List<TurnTagPatch>, allowedMsgIds: Set<Long>, guard: ExclusionGuard): Int {
        var applied = 0
        val idx = store.index()
        for (patch in items) {
            if (patch.messageId !in allowedMsgIds) continue
            val msg = store.message(patch.messageId) ?: continue
            if (msg.deletedAt != null || guard.usable(msg.text) == null) continue

            val existing = idx.tagsForItem(IndexItemType.MSG, patch.messageId).toMutableList()
            val existingKeys = existing.map { it.tag.lowercase() }.toMutableSet()
            var changed = false

            for (raw in patch.topicTags) {
                val clean = raw.trim()
                if (clean.isBlank() || guard.states(clean)) continue
                val norm = if (clean.startsWith("topic:", ignoreCase = true)) clean.lowercase() else "topic:${slug(clean)}"
                if (existingKeys.add(norm)) {
                    existing += ItemTag(IndexItemType.MSG, patch.messageId, norm, source = "llm", weight = 1.0)
                    changed = true
                }
            }
            for (act in patch.speechActs) {
                val clean = act.trim().lowercase()
                if (clean.isBlank() || guard.states(clean)) continue
                val norm = if (clean.startsWith("act:")) clean else "act:$clean"
                if (existingKeys.add(norm)) {
                    existing += ItemTag(IndexItemType.MSG, patch.messageId, norm, source = "llm", weight = 1.0)
                    changed = true
                }
            }
            if (changed) {
                idx.replaceItemTags(IndexItemType.MSG, patch.messageId, existing)
                applied++
            }

            val epId = msg.episodeId
            if (epId != null) {
                val ep = idx.episode(epId)
                if (ep != null) {
                    val safeLabel = patch.episodeLabel.trim().takeIf { it.isNotBlank() && !guard.states(it) }
                    val safeKey = patch.eventKey.trim().takeIf { it.isNotBlank() && !guard.states(it) }
                    val nextEp = ep.copy(
                        label = safeLabel ?: ep.label,
                        eventKey = safeKey ?: ep.eventKey,
                    )
                    if (nextEp != ep) {
                        idx.saveEpisode(nextEp)
                        idx.upsertFts(IndexItemType.EPISODE, nextEp.id, nextEp.label, nextEp.summaryText, "")
                    }
                }
            }
        }
        return applied
    }

    fun extractTemporal(text: String, msg: Message): List<ItemTemporal> {
        if (text.isBlank()) return emptyList()
        val anchor = msg.localDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: clock.zoned(msg.createdAt).toLocalDate()
        val found = linkedMapOf<String, ItemTemporal>()

        fun add(date: LocalDate, precision: String, phrase: String) {
            val iso = date.toString()
            if (iso !in found) {
                found[iso] = ItemTemporal(IndexItemType.MSG, msg.id, iso, precision, phrase.trim())
            }
        }

        val lower = text.lowercase()

        // ISO dates YYYY-MM-DD
        for (m in ISO_DATE_REGEX.findAll(text)) {
            runCatching { LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }
                .getOrNull()?.let { add(it, "exact", m.value) }
        }

        // Relative keywords
        if (Regex("""\btoday\b|\btonight\b""").containsMatchIn(lower)) add(anchor, "day", "today")
        if (Regex("""\byesterday\b|\blast night\b""").containsMatchIn(lower)) add(anchor.minusDays(1), "day", "yesterday")
        if (Regex("""\btomorrow\b""").containsMatchIn(lower)) add(anchor.plusDays(1), "day", "tomorrow")
        if (Regex("""\bday before yesterday\b|\btwo days ago\b""").containsMatchIn(lower)) add(anchor.minusDays(2), "day", "two days ago")
        if (Regex("""\btwo weeks ago\b""").containsMatchIn(lower)) add(anchor.minusWeeks(2), "range", "two weeks ago")
        if (Regex("""\blast week\b""").containsMatchIn(lower)) add(anchor.minusWeeks(1), "range", "last week")

        // "last <weekday>"
        for (m in LAST_WEEKDAY_REGEX.findAll(lower)) {
            val dow = WEEKDAYS[m.groupValues[1]] ?: continue
            add(anchor.with(TemporalAdjusters.previous(dow)), "day", m.value)
        }

        // All standalone weekday names (next or same day, skipping ones already matched by "last <weekday>")
        for (m in WEEKDAY_REGEX.findAll(lower)) {
            val start = m.range.first
            val prefix = lower.substring((start - 6).coerceAtLeast(0), start)
            if (prefix.trimEnd().endsWith("last")) continue
            val dow = WEEKDAYS[m.groupValues[1]] ?: continue
            val resolved = if (anchor.dayOfWeek == dow) anchor else anchor.with(TemporalAdjusters.next(dow))
            add(resolved, "day", m.value)
        }

        // "16 Jan" / "28 Dec" and "Jan 16"
        for (m in DAY_MONTH_REGEX.findAll(lower)) {
            val day = m.groupValues[1].toIntOrNull() ?: continue
            val month = MONTHS[m.groupValues[2]] ?: continue
            runCatching { LocalDate.of(anchor.year, month, day) }.getOrNull()?.let { add(it, "exact", m.value) }
        }
        for (m in MONTH_DAY_REGEX.findAll(lower)) {
            val month = MONTHS[m.groupValues[1]] ?: continue
            val day = m.groupValues[2].toIntOrNull() ?: continue
            runCatching { LocalDate.of(anchor.year, month, day) }.getOrNull()?.let { add(it, "exact", m.value) }
        }

        // Also consult DueParser for any remaining phrase if nothing found yet
        if (found.isEmpty()) {
            DueParser.parse(text, anchor) { d, t -> clock.at(d, t) }.first?.let { ts ->
                add(clock.zoned(ts).toLocalDate(), "day", text.take(40))
            }
        }

        return found.values.toList()
    }

    private fun slug(s: String): String =
        s.trim().lowercase().replace(Regex("""[^a-z0-9]+"""), "_").trim('_')

    companion object {
        private val EXTRA_TOPIC_KEYWORDS: Map<String, Set<String>> = mapOf(
            "travel" to setOf("trip", "flight", "train", "bus", "ticket", "hotel", "travel", "airport", "vacation", "drive"),
            "food" to setOf("dinner", "lunch", "breakfast", "coffee", "tea", "cafe", "restaurant", "cook", "cooking", "pizza", "biryani"),
            "schedule" to setOf("schedule", "calendar", "meeting", "appointment", "reschedule", "postpone", "slot"),
            "commute" to setOf("commute", "traffic", "metro", "cab", "uber", "auto", "station"),
            "interview" to setOf("interview", "resume", "offer", "recruiter", "hiring", "salary"),
            "finance" to setOf("rent", "budget", "salary", "bill", "bills", "tax", "loan", "bank", "money"),
            "entertainment" to setOf("movie", "film", "show", "series", "concert", "book", "game", "music", "album"),
            "tech" to setOf("laptop", "phone", "code", "app", "server", "bug", "deploy", "update"),
            "pets" to setOf("dog", "cat", "puppy", "kitten", "vet", "pet"),
            "celebration" to setOf("birthday", "anniversary", "wedding", "party", "festival", "diwali", "christmas", "eid"),
            "repair" to setOf("sorry", "apologise", "apologize", "forgive", "hurt", "sore", "make up"),
        )

        private val SPEECH_ACT_PATTERNS: Map<String, Regex> = mapOf(
            "question" to Regex("""\?|\b(?:what|when|where|why|how|who|did you|do you|can you|are you)\b""", RegexOption.IGNORE_CASE),
            "invitation" to Regex("""\b(?:want to|wanna|come over|join me|grab coffee|grab dinner|free (?:on|this|tomorrow))\b""", RegexOption.IGNORE_CASE),
            "agreement" to Regex("""\b(?:sounds good|deal|booked|confirmed|see you then|let's do it|count me in|i'm in)\b""", RegexOption.IGNORE_CASE),
            "cancellation" to Regex("""\b(?:cancel|cancelled|canceled|call it off|called off|not going|can't make it|won't make it|raincheck|drop the plan)\b""", RegexOption.IGNORE_CASE),
            "moved" to Regex("""\b(?:moved|rescheduled|pushed to|shifted to|instead of|changed to)\b""", RegexOption.IGNORE_CASE),
            "correction" to Regex("""\b(?:actually|i meant|correction|not anymore|changed my mind|no longer)\b""", RegexOption.IGNORE_CASE),
            "quote_request" to Regex("""\b(?:exact words|word for word|what did i say|what did you say|quote|verbatim)\b""", RegexOption.IGNORE_CASE),
            "promise" to Regex("""\b(?:i promise|i'll definitely|i will send|i'll bring|i'll call)\b""", RegexOption.IGNORE_CASE),
            "reminder_ask" to Regex("""\b(?:remind me|don't let me forget|ping me|nudge me)\b""", RegexOption.IGNORE_CASE),
        )

        private val PLACE_TEXT_REGEX = Regex("""\b(?:to|in|from|at)\s+([A-Z][a-z]{2,}(?:\s+[A-Z][a-z]{2,})?)\b""")
        private val PLACE_STOPWORDS = setOf(
            "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
            "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december",
            "today", "tomorrow", "yesterday", "morning", "evening", "night", "work", "home", "school", "college",
        )

        private val ISO_DATE_REGEX = Regex("""\b(\d{4})-(\d{1,2})-(\d{1,2})\b""")
        private val LAST_WEEKDAY_REGEX = Regex("""\blast\s+(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\b""")
        private val WEEKDAY_REGEX = Regex("""\b(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\b""")
        private val DAY_MONTH_REGEX = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\s+(january|february|march|april|may|june|july|august|september|october|november|december|jan|feb|mar|apr|jun|jul|aug|sep|sept|oct|nov|dec)\b""")
        private val MONTH_DAY_REGEX = Regex("""\b(january|february|march|april|may|june|july|august|september|october|november|december|jan|feb|mar|apr|jun|jul|aug|sep|sept|oct|nov|dec)\s+(\d{1,2})(?:st|nd|rd|th)?\b""")

        private val WEEKDAYS = mapOf(
            "monday" to DayOfWeek.MONDAY,
            "tuesday" to DayOfWeek.TUESDAY,
            "wednesday" to DayOfWeek.WEDNESDAY,
            "thursday" to DayOfWeek.THURSDAY,
            "friday" to DayOfWeek.FRIDAY,
            "saturday" to DayOfWeek.SATURDAY,
            "sunday" to DayOfWeek.SUNDAY,
        )

        private val MONTHS = mapOf(
            "january" to 1, "february" to 2, "march" to 3, "april" to 4, "may" to 5, "june" to 6,
            "july" to 7, "august" to 8, "september" to 9, "october" to 10, "november" to 11, "december" to 12,
            "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "jun" to 6, "jul" to 7, "aug" to 8,
            "sep" to 9, "sept" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
        )
    }
}
