package com.companionapp.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.time.DayOfWeek
import java.time.LocalTime
import java.util.UUID

/** REMOVE means it was never true; END means it was and has stopped. */
enum class HelpChange { ADD, REPLACE, REMOVE, END }

/** [days] as in a routine block. A blank start or end isn't known yet. */
@Serializable
data class HelpHours(val days: String = "", val start: String = "", val end: String = "") {
    val text: String get() = listOf(days.replace(",", ", "), when {
        start.isNotBlank() && end.isNotBlank() -> "$start to $end"
        end.isNotBlank() -> "until $end"
        start.isNotBlank() -> "from $start"
        else -> ""
    }).filter { it.isNotBlank() }.joinToString(" ")
}

/**
 * One suggestion waiting for a decision. [spot] is the place as it was when asked, so [old] is what it would
 * change. A blank [quote] makes it an idea; otherwise it is an exact passage of [source], or of the question
 * when that is blank.
 */
@Serializable
data class HelpRow(
    val id: String,
    val action: HelpAction,
    val spot: HelpSpot,
    val change: HelpChange,
    val value: String = "",
    val hours: HelpHours? = null,
    /** For a new activity, a [WeekKinds] kind. */
    val kind: String = "",
    /** For a saved detail, whether the old words were once true. */
    val was: WordingChange? = null,
    val quote: String = "",
    val source: String = "",
    /** Rows that have to be accepted first. */
    val needs: List<String> = emptyList(),
    /** Only these words of the answer are replaced. */
    val within: BioPassage? = null,
    val picked: Boolean = true,
    val edited: Boolean = false,
    /** Sentences that seemed to disagree and that they said don't. */
    val settled: List<String> = emptyList(),
) {
    val old: String get() = within?.text ?: spot.value
    val isIdea: Boolean get() = quote.isBlank()
    val shown: String get() = hours?.text ?: value
}

/** A suggestion that was set aside, remembered by its place and meaning so a rewording doesn't bring it back. */
@Serializable
data class Dismissal(val spotId: String, val parents: List<String>, val words: Set<String>)

/** A row that left the review by itself, and why. */
@Serializable
data class DroppedRow(val row: HelpRow, val reason: String)

/** A memory that may clash with a row. Worked out on the phone each time and never stored or sent. */
data class HelpClash(val memoryId: Long, val text: String)

/** One row as it stands now. [held] says what it waits for, or null when it can be accepted. */
data class HelpCheck(
    val row: HelpRow,
    /** Where it would go, under today's names. */
    val path: String,
    val held: String? = null,
    /** Rows that would have to come along. */
    val missing: List<String> = emptyList(),
    /** A sentence to show beside the row's own passage; [HelperReviews.settle] says both can stand. */
    val conflict: String? = null,
    val clashes: List<HelpClash> = emptyList(),
)

/** [left] gives a reason for each chosen row that wasn't applied. */
data class HelpAccepted(val profile: HelpProfile, val accepted: List<String>, val left: Map<String, String>)

/**
 * The suggestions waiting for one companion's draft, kept on the phone until each is accepted, dismissed or out
 * of date. Call [edited] with every draft change: a row whose place or passage changed goes at that moment, so
 * changing it back doesn't revive it.
 */
class HelperReviews(
    private val store: Store,
    private val personKey: String,
    private val catalogue: () -> HelpCatalogue,
    private val now: () -> Long,
) {
    @Serializable
    private data class Record(
        val rows: List<HelpRow> = emptyList(),
        val dropped: List<DroppedRow> = emptyList(),
        val dismissed: List<Dismissal> = emptyList(),
        val leaveAlone: Set<String> = emptySet(),
        /** The request being waited for, so its question survives a restart. */
        val waiting: HelpRequest? = null,
    )

    /** The request in progress: every state the draft passed through since it was sent. */
    private class Flight(val request: HelpRequest, first: HelpProfile) {
        val passed = mutableListOf(first)
        var answer: String? = null
    }

    private var record: Record = store.get(KEY_PREFIX + personKey)
        ?.let { runCatching { lenientJson.decodeFromString(Record.serializer(), it) }.getOrNull() } ?: Record()
    private var flight: Flight? = null

    /** What is in memory only moves on once the store has it. */
    private fun commit(next: Record) {
        if (next == record) return
        put(next)
        record = next
    }

    private fun put(next: Record) = store.put(KEY_PREFIX + personKey, lenientJson.encodeToString(Record.serializer(), next))

    @get:Synchronized val rows: List<HelpRow> get() = record.rows
    @get:Synchronized val dropped: List<DroppedRow> get() = record.dropped
    @get:Synchronized val leaveAlone: Set<String> get() = record.leaveAlone
    @get:Synchronized val working: Boolean get() = flight != null

    /** A question whose answer never arrived. It is only sent again when they ask. */
    @get:Synchronized val interrupted: HelpAsk? get() = record.waiting?.ask?.takeIf { flight == null }

    fun nextRequestId(): String = UUID.randomUUID().toString()

    /** Wording already offered for [places], so a new request can ask for something else. */
    @Synchronized fun offered(places: Set<String>): List<String> =
        record.rows.filter { it.spot.id in places }.map { it.shown }

    // ---- one request at a time ----

    /** Starts waiting for [request]. An earlier one still running is replaced, and its answer ignored. */
    @Synchronized fun begin(request: HelpRequest, profile: HelpProfile) {
        commit(record.copy(waiting = request))
        flight = Flight(request, profile)
    }

    /** Stops waiting. An answer that comes later changes nothing. */
    @Synchronized fun cancel(requestId: String) {
        if (flight?.request?.id != requestId) return
        flight = null
        commit(record.copy(waiting = null))
    }

    /** The call failed: nothing is being waited for, and the question stays for Try again. */
    @Synchronized fun failed(requestId: String) {
        if (flight?.request?.id == requestId) flight = null
    }

    @Synchronized fun receive(requestId: String, answer: String, profile: HelpProfile): HelpOutcome {
        val f = flight?.takeIf { it.request.id == requestId } ?: return HelpOutcome.Ignored
        f.answer = answer
        f.passed += profile
        return save(f, profile)
    }

    /** Tries again to keep an answer that arrived but couldn't be saved. */
    @Synchronized fun saveAgain(profile: HelpProfile): HelpOutcome {
        val f = flight?.takeIf { it.answer != null } ?: return HelpOutcome.Ignored
        f.passed += profile
        return save(f, profile)
    }

    private fun save(f: Flight, profile: HelpProfile): HelpOutcome {
        val arrived = HelpAnswer.rows(f.request, f.answer.orEmpty())
        if (arrived == null) {
            flight = null
            return HelpOutcome.Unreadable
        }
        val cat = catalogue()
        val spots = HelpSpots.all(profile, cat)
        var dismissed = record.dismissed
        if (f.request.ask.evenDismissed) dismissed = dismissed.filterNot { d -> arrived.any { matches(d, it) } }
        // An activity that is already there isn't added twice; what depends on it can use that one.
        val existing = mutableMapOf<String, String>()
        for (r in arrived.filter { it.spot.kind == SpotKind.ACTIVITIES }) {
            HelpSpots.week(profile.card, cat).activities.filter { !it.past && HelpText.alike(HelpSpots.title(it), r.value) }
                .singleOrNull()?.let { existing[r.id] = it.id }
        }
        val passed = f.passed.distinct().map { it to HelpSpots.all(it, cat) }
        val fresh = mutableListOf<HelpRow>()
        val gone = mutableListOf<DroppedRow>()
        for (r in arrived.map { row -> row.needs.firstNotNullOfOrNull { existing[it] }?.let { linked(row, it, spots) } ?: row }) {
            if (dismissed.any { matches(it, r) }) continue
            if ((record.rows + fresh).any { it.spot.id == r.spot.id && it.change == r.change && it.needs == r.needs && it.shown == r.shown }) continue
            val reason = passed.firstNotNullOfOrNull { (p, s) ->
                // What it was pointed at may have been added while waiting.
                if (s.none { it.id == r.spot.id } && spots.any { it.id == r.spot.id } && f.request.spots.none { it.id == r.spot.id }) null
                else outdated(r, p, s)
            }
            if (reason == null) fresh += r else gone += DroppedRow(r, reason)
        }
        try {
            commit(record.copy(rows = record.rows + fresh, dropped = gone, dismissed = dismissed, waiting = null))
        } catch (_: Exception) {
            return HelpOutcome.NotSaved
        }
        flight = null
        return HelpOutcome.Ready(fresh.size)
    }

    // ---- keeping up with the draft ----

    /** The draft changed, by typing or by anything else. */
    @Synchronized fun edited(profile: HelpProfile) {
        flight?.takeIf { it.passed.last() != profile }?.let { it.passed += profile }
        drop(profile)
    }

    private fun drop(profile: HelpProfile) {
        if (record.rows.isEmpty()) return
        val spots = HelpSpots.all(profile, catalogue())
        val gone = record.rows.mapNotNull { r -> outdated(r, profile, spots)?.let { DroppedRow(r, it) } }
        if (gone.isNotEmpty()) commit(record.copy(rows = record.rows - gone.map { it.row }.toSet(), dropped = record.dropped + gone))
    }

    /** Every waiting row against the draft and today's [memories]; pass none for "Use profile only". */
    @Synchronized fun check(profile: HelpProfile, memories: List<Memory> = emptyList()): List<HelpCheck> {
        drop(profile)
        val spots = HelpSpots.all(profile, catalogue())
        return record.rows.map { state(it, record.rows, profile, spots).copy(clashes = HelpText.clashes(it, memories)) }
    }

    /** Why [r] no longer applies at all, or null. */
    private fun outdated(r: HelpRow, profile: HelpProfile, spots: List<HelpSpot>): String? {
        val card = profile.card
        val spot = spots.firstOrNull { it.id == r.spot.id } ?: return "“${r.spot.label.take(60)}” isn't there any more."
        if (spot.topic in record.leaveAlone) return "You asked to leave this topic alone."
        if (spot.parents != r.spot.parents) return "“${spot.label}” has moved."
        val changed = "This has changed since."
        when {
            r.within != null -> if (BioPassages.resolve(spot.value, r.within) !is PassageState.Found) return "The words it would replace have changed."
            r.change != HelpChange.ADD -> if (spot.stamp != r.spot.stamp) return changed
            spot.kind == SpotKind.QUESTION -> if (spot.stamp != r.spot.stamp || spot.items != r.spot.items) return changed
            spot.kind == SpotKind.HOURS -> if (profile.hours != null && spot.stamp != r.spot.stamp) return "You changed these hours yourself."
            spot.kind == SpotKind.ANSWER && HelpSpots.field(spot.id) in card.preferNotToSay && r.spot.stamp != spot.stamp -> return changed
            r.spot.value.isBlank() && spot.kind == SpotKind.ANSWER -> if (spot.stamp != r.spot.stamp) return changed
            r.spot.items.isNotEmpty() && spot.items.isEmpty() -> return "You cleared this."
        }
        if (r.quote.isNotBlank() && r.source.isNotBlank()) {
            val text = spots.firstOrNull { it.id == r.source }?.value.orEmpty()
            if (r.quote !in text) return "The words it came from have changed."
        }
        if (r.change == HelpChange.ADD && spot.items.any { HelpText.alreadyIn(it, r) }) return "Already there."
        if (r.spot.kind in DETAIL_PLACES && card.profileRemoved.any { d ->
                HelpText.alike(d.text, r.value) || (r.spot.kind == SpotKind.FIELD && r.quote.isNotBlank() && d.passage.isNotBlank() && (r.quote in d.passage || d.passage in r.quote))
            }) return "You deleted this detail before."
        return null
    }

    private fun state(r: HelpRow, open: List<HelpRow>, profile: HelpProfile, spots: List<HelpSpot>): HelpCheck {
        val spot = spots.firstOrNull { it.id == r.spot.id } ?: r.spot
        fun held(why: String, missing: List<String> = emptyList(), conflict: String? = null) = HelpCheck(r, spot.path, why, missing, conflict)

        disagreement(r, open, spots)?.let { return held("Something else you wrote may say otherwise.", conflict = it) }
        val fixes = open.firstOrNull { o ->
            o.id != r.id && o.spot.kind == SpotKind.ACTIVITY && (o.change == HelpChange.REMOVE || o.change == HelpChange.END) &&
                o.spot.id.removePrefix("activity:") in r.spot.parents
        }
        if (fixes != null) return held("Decide about ${fixes.spot.label} first.")
        val missing = r.needs.filter { need -> open.any { it.id == need } }
        if (missing.isNotEmpty()) return held("Add ${open.filter { it.id in missing }.joinToString { "“${it.shown}”" }} first.", missing)
        if (r.needs.isNotEmpty() || r.spot.id == HelpSpots.NEW_HOURS) return held("Choose what this belongs to.")
        problem(r, profile)?.let { return held(it) }
        return HelpCheck(r, spot.path)
    }

    /** What has to be put right in the row itself. Nothing is ever shortened to fit. */
    private fun problem(r: HelpRow, profile: HelpProfile): String? {
        if (r.change == HelpChange.REMOVE || r.change == HelpChange.END) return null
        val hours = r.hours
        if (hours != null) {
            val draft = profile.hours ?: return "Hours can be added once they're set up."
            if (hours.days.isBlank()) return "Choose at least one day."
            if (hours.start.isBlank()) return "Add a start time."
            if (hours.end.isBlank()) return "Add an end time."
            return RoutinePlanner.addHours(HelpSpots.week(profile.card, catalogue()), draft, r.spot.parents.first(),
                hours.days, hours.start, hours.end, r.value).problem
        }
        if (r.value.isBlank()) return "Write something first."
        if (r.spot.kind != SpotKind.ANSWER) return null
        val field = HelpSpots.field(r.spot.id)
        if (field == "age" && (ImageSanitiser.ageOf(r.value) ?: 18) < 18) return "They have to be 18 or older."
        return ProfileLimits.excess(field, answerWith(r, HelpSpots.answer(profile.card, field)))
            .takeIf { it > 0 }?.let { "Cut ${if (it == 1) "1 word" else "$it words"} to add this." }
    }

    /** A sentence in the row's source that corrects it, or gives other days for the same work. */
    private fun disagreement(r: HelpRow, open: List<HelpRow>, spots: List<HelpSpot>): String? {
        if (r.quote.isBlank() || r.source.isBlank() || r.change == HelpChange.REMOVE || r.change == HelpChange.END) return null
        val text = spots.firstOrNull { it.id == r.source }?.value ?: return null
        val activities = spots.filter { it.kind == SpotKind.ACTIVITY && it.id.removePrefix("activity:") !in r.spot.parents }.map { it.label } +
            open.filter { it.spot.kind == SpotKind.ACTIVITIES && it.id != r.id && it.id !in r.needs }.map { it.value }
        val own = spots.filter { it.kind == SpotKind.ACTIVITY && it.id.removePrefix("activity:") in r.spot.parents }.map { it.label } +
            open.filter { it.id in r.needs }.map { it.value } + listOf(r.value).filter { r.spot.kind == SpotKind.ACTIVITIES }
        return Facts.sentences(text).firstOrNull { sentence ->
            sentence !in r.settled && HelpText.disagrees(sentence, r, own, activities)
        }
    }

    // ---- deciding ----

    private fun change(id: String, f: (HelpRow) -> HelpRow) = commit(record.copy(rows = record.rows.map { if (it.id == id) f(it) else it }))

    @Synchronized fun pick(id: String, picked: Boolean) = change(id) { it.copy(picked = picked) }

    /** Their own wording. It stays in the review, beside the original passage, until accepted. */
    @Synchronized fun edit(id: String, value: String, hours: HelpHours? = null) = change(id) { r ->
        val next = r.copy(value = value, hours = if (r.hours == null) null else hours ?: r.hours)
        if (next == r) r else next.copy(edited = true)
    }

    /** They looked at both passages and the row still stands. */
    @Synchronized fun settle(id: String, sentence: String) = change(id) { it.copy(settled = (it.settled + sentence).distinct()) }

    /** Points hours at an activity that already exists, instead of the one suggested with them. */
    @Synchronized fun link(id: String, activityId: String, profile: HelpProfile) =
        change(id) { linked(it, activityId, HelpSpots.all(profile, catalogue())) }

    private fun linked(r: HelpRow, activityId: String, spots: List<HelpSpot>): HelpRow =
        if (r.spot.id != HelpSpots.NEW_HOURS) r
        else spots.firstOrNull { it.id == "hours:$activityId" }?.let { r.copy(spot = it, needs = emptyList()) } ?: r

    /** Sets a suggestion aside. What the Bio says about it stays as it is. */
    @Synchronized fun dismiss(id: String) {
        val r = record.rows.firstOrNull { it.id == id } ?: return
        commit(record.copy(rows = record.rows - r, dismissed = record.dismissed + Dismissal(r.spot.id, r.spot.parents, HelpText.words(r))))
    }

    private fun matches(d: Dismissal, r: HelpRow) =
        d.spotId == r.spot.id && d.parents == r.spot.parents && HelpText.alike(d.words, HelpText.words(r), least = 1)

    /** No more suggestions for [topic] from anywhere, until [askAbout]. */
    @Synchronized fun leaveAlone(topic: Entry.Topic) {
        val gone = record.rows.filter { it.spot.topic == topic.name }
        commit(record.copy(leaveAlone = record.leaveAlone + topic.name, rows = record.rows - gone.toSet(),
            dropped = record.dropped + gone.map { DroppedRow(it, "You asked to leave this topic alone.") }))
        // Lifting it again before the answer arrives doesn't let that answer in.
        flight?.let { f -> flight = Flight(f.request.copy(spots = f.request.spots.filterNot { it.topic == topic.name }), f.passed.first())
            .also { next -> next.passed += f.passed.drop(1); next.answer = f.answer } }
    }

    @Synchronized fun askAbout(topic: Entry.Topic) = commit(record.copy(leaveAlone = record.leaveAlone - topic.name))

    /**
     * Applies the chosen rows to the latest draft, each checked again first. [save] keeps the new draft on the
     * phone, in the same transaction as the decisions, so a row is applied once however often this runs. If
     * anything fails the exception comes back and every choice is still here to try again.
     */
    @Synchronized fun accept(profile: HelpProfile, ids: Collection<String>, save: (HelpProfile) -> Unit): HelpAccepted {
        drop(profile)
        val cat = catalogue()
        val accepted = mutableListOf<String>()
        var next = profile
        var open = record.rows
        val after = store.transaction {
            while (true) {
                val spots = HelpSpots.all(next, cat)
                val r = open.firstOrNull { it.id in ids && outdated(it, next, spots) == null && state(it, open, next, spots).held == null } ?: break
                val card = next.card
                val (applied, made) = apply(r, next, cat)
                next = applied
                accepted += r.id
                val now = HelpSpots.all(next, cat)
                open = (open - r).map { o ->
                    when {
                        r.id in o.needs && made != null && o.spot.id == HelpSpots.NEW_HOURS -> linked(o, made, now)
                        r.id in o.needs -> o.copy(needs = o.needs - r.id)
                        // Accepting one row isn't an edit of the others that go to the same week.
                        o.spot.kind == SpotKind.HOURS && next.hours == null && card.week != null -> o
                        o.spot.kind in WEEK_PLACES -> now.firstOrNull { it.id == o.spot.id }?.let { o.copy(spot = it) } ?: o
                        else -> o
                    }
                }
            }
            val spots = HelpSpots.all(next, cat)
            val gone = open.mapNotNull { r -> outdated(r, next, spots)?.let { DroppedRow(r, it) } }
            val result = record.copy(rows = open - gone.map { it.row }.toSet(), dropped = record.dropped + gone)
            if (accepted.isNotEmpty()) {
                save(next)
                put(result)
            }
            result
        }
        if (accepted.isNotEmpty()) record = after
        val spots = HelpSpots.all(next, cat)
        val left = (ids.toSet() - accepted.toSet()).associateWith { id ->
            after.rows.firstOrNull { it.id == id }?.let { state(it, after.rows, next, spots).held }
                ?: after.dropped.lastOrNull { it.row.id == id }?.reason ?: "Already decided."
        }
        return HelpAccepted(next, accepted, left)
    }

    private fun answerWith(r: HelpRow, now: String): String {
        if (r.within != null) {
            val at = BioPassages.resolve(now, r.within) as? PassageState.Found ?: return now
            return now.replaceRange(at.start, at.end, r.value)
        }
        val old = now.trimEnd()
        return when {
            r.change == HelpChange.REPLACE || old.isEmpty() -> r.value
            HelpSpots.field(r.spot.id) in LINES -> "$old\n${r.value}"
            old.last() in ".!?" -> "$old ${r.value}"
            else -> "$old. ${r.value}"
        }
    }

    /** [r] on the draft, and the ID of an activity it made. */
    private fun apply(r: HelpRow, p: HelpProfile, cat: HelpCatalogue): Pair<HelpProfile, String?> {
        val card = p.card
        val key = r.spot.id.substringAfter(':')
        fun week(change: (WeekPlan) -> WeekPlan) = p.copy(card = card.copy(week = change(HelpSpots.week(card, cat))))
        return when (r.spot.kind) {
            SpotKind.ANSWER -> p.copy(card = HelpSpots.setAnswer(card, key,
                if (r.change == HelpChange.REMOVE) "" else answerWith(r, HelpSpots.answer(card, key)))) to null
            SpotKind.DETAIL -> p.copy(card = when (r.change) {
                HelpChange.REMOVE -> ProfileDetails.delete(card, key)
                else -> ProfileDetails.edit(card, key, r.value, r.was)
            }) to null
            SpotKind.FIELD -> {
                val at = card.biography.indexOf(r.quote).takeIf { r.source == HelpSpots.BIO && r.quote.isNotBlank() && it >= 0 }
                p.copy(card = ProfileDetails.add(card, ProfileDetails.nextEntryId(store, card), r.value, now(), key,
                    at?.let { BioPassages.capture(card.biography, it, it + r.quote.length) })) to null
            }
            SpotKind.ACTIVITIES -> {
                val (plan, id) = WeekEdit.addActivity(WeekEdit.withReservedIds(store, HelpSpots.week(card, cat)), r.kind, r.value.trim())
                p.copy(card = card.copy(week = plan)) to id
            }
            SpotKind.QUESTION -> week { WeekEdit.addCustom(it, key.substringBefore(':'), key.substringAfter(':'), r.value, cat.week) } to null
            SpotKind.ACTIVITY -> {
                val removal = WeekEdit.removalPreview(HelpSpots.week(card, cat), key, p.hours?.links ?: WeekLinks(), p.hours?.routine)
                val done = WeekEdit.applyRemoval(removal, p.hours?.links ?: WeekLinks(), p.hours?.routine, removeBlocks = true)
                val hours = p.hours?.let { RoutineDraft(done.routine ?: it.routine, done.links) }
                val plan = if (r.change == HelpChange.END) WeekEdit.markPast(HelpSpots.week(card, cat), key, r.quote) else done.week
                HelpProfile(card.copy(week = plan), hours) to null
            }
            SpotKind.HOURS -> {
                val h = checkNotNull(r.hours)
                val result = RoutinePlanner.addHours(HelpSpots.week(card, cat), checkNotNull(p.hours), key, h.days, h.start, h.end, r.value)
                p.copy(hours = checkNotNull(result.draft) { result.problem.orEmpty() }) to null
            }
        }
    }

    /** Ends the review of a discarded draft. What was dismissed or left alone still counts next time. */
    @Synchronized fun discard() {
        flight = null
        commit(record.copy(rows = emptyList(), dropped = emptyList(), waiting = null))
    }

    companion object {
        const val KEY_PREFIX = "helper.review."
        /** The person key while someone is being created. */
        const val CREATING = "creating"
        private val DETAIL_PLACES = setOf(SpotKind.FIELD, SpotKind.ANSWER)
        private val WEEK_PLACES = setOf(SpotKind.ACTIVITY, SpotKind.QUESTION, SpotKind.HOURS)
        private val LINES = setOf("samples", "neverWords", "neverDo")

        /** Suggestions still waiting when someone new is saved go with them. */
        fun moveTo(store: Store, personKey: String) = store.transaction {
            store.get(KEY_PREFIX + CREATING)?.let { store.put(KEY_PREFIX + personKey, it) }
            store.put(KEY_PREFIX + CREATING, null)
        }

        fun clearAll(store: Store) = store.deleteKvPrefix(KEY_PREFIX)
    }
}

/** Reads a helper's answer. A row that breaks a rule is left out whole; the others are still good. */
internal object HelpAnswer {
    private const val MOST_ROWS = 40
    private const val MOST_CHARS = 4_000

    /** Null when there is no answer to read. */
    fun rows(request: HelpRequest, answer: String): List<HelpRow>? {
        val items = (extractJsonObject(answer)?.get("rows") as? JsonArray)?.filterIsInstance<JsonObject>()?.take(MOST_ROWS) ?: return null
        fun ref(item: JsonObject, i: Int) = item["ref"].asText().trim().ifEmpty { "row${i + 1}" }
        val ids = items.mapIndexed { i, item -> ref(item, i) to "${request.id}.${i + 1}" }.toMap()
        val rows = items.mapIndexedNotNull { i, item -> row(request, item, "${request.id}.${i + 1}", ids) }.toMutableList()
        // A row that needs one that was left out can't stand on its own.
        while (rows.removeAll { r -> r.needs.any { need -> rows.none { it.id == need } } }) Unit
        return rows
    }

    private fun row(request: HelpRequest, item: JsonObject, id: String, ids: Map<String, String>): HelpRow? {
        fun text(key: String) = item[key].asText().trim()
        val ask = request.ask
        val spot = request.spots.firstOrNull { it.id == text("place") } ?: return null
        var change = HelpChange.entries.firstOrNull { it.name.equals(text("do"), ignoreCase = true) } ?: return null
        val value = text("text")
        val within = ask.within?.takeIf { spot.id == ask.source && ask.action != HelpAction.ORGANISE }
        val filled = spot.value.isNotBlank()
        val needs = (item["needs"] as? JsonArray).orEmpty().map { ids[it.asText().trim()] ?: return null }.distinct() - id
        when (spot.kind) {
            SpotKind.ANSWER -> {
                if (change == HelpChange.END) return null
                if (!filled && change != HelpChange.REMOVE) change = HelpChange.ADD
                if (filled && change == HelpChange.ADD && HelpSpots.field(spot.id) in HelpSpots.SINGLE) change = HelpChange.REPLACE
                if (within != null) change = HelpChange.REPLACE
            }
            SpotKind.DETAIL -> if (change != HelpChange.REPLACE && change != HelpChange.REMOVE) return null
            SpotKind.ACTIVITY -> if (change != HelpChange.REMOVE && change != HelpChange.END) return null
            SpotKind.FIELD, SpotKind.ACTIVITIES, SpotKind.QUESTION, SpotKind.HOURS -> if (change != HelpChange.ADD) return null
        }
        // Filling gaps never touches an answer they didn't offer up.
        if (ask.action == HelpAction.FILL && filled && (change != HelpChange.ADD || spot.kind == SpotKind.ANSWER) && spot.id !in ask.rewrite) return null
        val removing = change == HelpChange.REMOVE || change == HelpChange.END
        if (value.length > MOST_CHARS || (!removing && spot.kind != SpotKind.HOURS && value.isEmpty())) return null
        val kind = text("kind").lowercase()
        if (spot.kind == SpotKind.ACTIVITIES && kind !in WeekKinds.ALL) return null
        val hours = if (spot.kind != SpotKind.HOURS) null else HelpHours(
            HelpText.days(text("days")) ?: return null, time(text("start")) ?: return null, time(text("end")) ?: return null,
        ).takeIf { it != HelpHours() } ?: return null

        val (source, quote) = passage(request, text("quote"))
        if (quote.isEmpty() && (ask.action == HelpAction.ORGANISE || (text("quote").isNotEmpty() && ask.action == HelpAction.FIX))) return null
        if (HelpText.onlyVisits(quote) && (kind == WeekKinds.JOB || spot.id == HelpSpots.answerId("city") || spot.id == HelpSpots.answerId("home"))) return null
        return HelpRow(id, ask.action, spot, change, value, hours, kind.takeIf { spot.kind == SpotKind.ACTIVITIES }.orEmpty(),
            when (text("was").lowercase()) { "wrong" -> WordingChange.CORRECTED; "before" -> WordingChange.PREVIOUSLY; else -> null },
            quote, source, needs, within)
    }

    /** Where the quoted words really are, as they are written there. */
    private fun passage(request: HelpRequest, quoted: String): Pair<String, String> {
        val words = quoted.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return "" to ""
        val pattern = Regex(words.joinToString("\\s+") { Regex.escape(it) }, RegexOption.IGNORE_CASE)
        val ask = request.ask
        if (ask.source.isNotEmpty()) {
            val text = request.parts.firstOrNull { it.title.startsWith("Text to read") }?.text.orEmpty()
            pattern.find(text)?.let { return ask.source to it.value }
        }
        if (ask.action != HelpAction.ORGANISE) {
            request.sources.forEach { (id, text) -> pattern.find(text)?.let { return id to it.value } }
            pattern.find(ask.question)?.let { return "" to it.value }
        }
        return "" to ""
    }

    /** HH:mm, "" when none was given, or null when it can't be read. */
    private fun time(text: String): String? =
        if (text.isEmpty()) "" else runCatching { LocalTime.parse(text.padStart(5, '0')).toString() }.getOrNull()
}

/** Plain-word comparisons done on the phone. They only ever hold a row back to be looked at. */
internal object HelpText {
    private val CORRECTS = Regex("""\b(never|not|no longer|cannot|correction|wrong|mistake|instead|left|quit|stopped|used to|anymore)\b|n['’]t\b""", RegexOption.IGNORE_CASE)
    private val VISITS = Regex("""\b(visit(s|ed|ing)?|went to|goes to|shops? at|trips? to)\b""", RegexOption.IGNORE_CASE)
    private val BELONGS = Regex("""\b(work\w*|job|shifts?|employ\w*|hired|liv(e|es|ed|ing)|moved|home|flat|staff)\b""", RegexOption.IGNORE_CASE)
    private val FILLER = setOf("never", "correction", "wrong", "mistake", "instead", "left", "quit", "stopp", "used", "anymore", "now", "actually", "cannot", "last", "week")
    private val GENERAL = setOf("work", "job", "shift", "hour", "live", "study")
    private val NAME = Regex("""(?<=[\p{L}\p{N},;] )\p{Lu}[\p{L}\p{N}]+""")
    private val DAY_NAMES = DayOfWeek.entries.associate { it.name.lowercase() to it.name.take(3).lowercase().replaceFirstChar(Char::uppercaseChar) }

    fun onlyVisits(quote: String) = VISITS.containsMatchIn(quote) && !BELONGS.containsMatchIn(quote)

    fun words(r: HelpRow): Set<String> = r.hours?.let { setOf(it.text) } ?: Words.tokens(r.value).toSet().ifEmpty { setOf(r.change.name) }

    fun alreadyIn(item: String, r: HelpRow): Boolean = r.hours?.let { h ->
        item.startsWith(h.days.replace(",", " ")) && h.start in item && h.end in item
    } ?: alike(item, r.value)

    fun alike(a: String, b: String): Boolean = Facts.normalize(a) == Facts.normalize(b) || alike(Words.tokens(a).toSet(), Words.tokens(b).toSet(), least = 2)

    /** Most of the shorter one is in the other. */
    fun alike(a: Set<String>, b: Set<String>, least: Int): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        val shared = (a intersect b).size
        return a == b || (shared >= least && shared >= 0.6 * minOf(a.size, b.size))
    }

    /** "Mon,Thu" from names of days, "" for none, or null when something else is there. */
    fun days(text: String): String? {
        val asked = text.split(',', ' ').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val found = asked.map { d -> DAY_NAMES.entries.firstOrNull { d.length >= 3 && (it.key.startsWith(d) || d == it.key + "s") }?.value ?: return null }
        return DAY_NAMES.values.filter { it in found }.joinToString(",")
    }

    private fun daysIn(text: String): Set<String> =
        DAY_NAMES.filterKeys { Regex("\\b${it}s?\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) }.values.toSet()

    private fun subjects(text: String) = Words.tokens(text).toSet() - FILLER - DAY_NAMES.keys

    /**
     * Whether [sentence], from the same text as [r]'s passage, corrects it or gives other days for it. One that
     * names another of the [others] activities, and nothing of [own], is about that one instead.
     */
    fun disagrees(sentence: String, r: HelpRow, own: List<String>, others: List<String>): Boolean {
        val outside = if (r.quote in sentence) sentence.replace(r.quote, " ") else sentence
        val corrects = CORRECTS.containsMatchIn(outside)
        val otherDays = r.hours != null && !r.edited && r.quote !in sentence && sentence !in r.quote &&
            daysIn(sentence).let { d -> d.isNotEmpty() && d.none { it in r.hours.days } }
        if (!corrects && !otherDays) return false
        if (sentence in r.quote) return false
        val about = subjects(sentence)
        val mine = own.flatMap(::subjects).toSet()
        val shared = about intersect (subjects(r.quote) + subjects(r.value) + mine)
        if (shared.isEmpty()) return false
        // "Never worked at Oak Leaf" says nothing about work somewhere else.
        if (GENERAL.containsAll(shared) && (subjects(NAME.findAll(sentence).joinToString(" ") { it.value }) - GENERAL).isNotEmpty()) return false
        val theirs = others.flatMap(::subjects).toSet()
        return (about intersect (theirs - mine)).isEmpty() || (about intersect (mine - theirs)).isNotEmpty()
    }

    private val CLOCK = Regex("""\b(?:at|by|from|until|till)\s+(\d{1,2}|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|noon)(?::(\d{2}))?\s*(am|pm)?\b""", RegexOption.IGNORE_CASE)
    private val NUMBERS = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve")

    /** Memories that put something else inside [r]'s hours. A bare "nine" counts as morning or evening. */
    fun clashes(r: HelpRow, memories: List<Memory>): List<HelpClash> {
        val h = r.hours ?: return emptyList()
        fun minutes(t: String) = runCatching { LocalTime.parse(t) }.getOrNull()?.let { it.hour * 60 + it.minute }
        val start = minutes(h.start) ?: return emptyList()
        val end = minutes(h.end)?.let { if (it <= start) it + 1_440 else it } ?: return emptyList()
        return memories.filter { m ->
            val days = daysIn(m.text)
            (days.isEmpty() || days.any { it in h.days }) && CLOCK.findAll(m.text).any { c ->
                val word = c.groupValues[1].lowercase()
                val hour = if (word == "noon") 12 else word.toIntOrNull() ?: (NUMBERS.indexOf(word) + 1)
                val at = hour * 60 + (c.groupValues[2].toIntOrNull() ?: 0)
                val half = c.groupValues[3].lowercase()
                val times = when {
                    hour > 12 || word == "noon" -> listOf(at)
                    half == "am" -> listOf(at % 720)
                    half == "pm" -> listOf(at % 720 + 720)
                    else -> listOf(at % 720, at % 720 + 720)
                }
                times.any { it in start until end || it + 1_440 in start until end }
            }
        }.map { HelpClash(it.id, it.text) }
    }
}
