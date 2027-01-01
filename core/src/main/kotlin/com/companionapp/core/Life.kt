package com.companionapp.core

import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.builtins.ListSerializer
import java.time.DayOfWeek

/**
 * The records its life is made of (design doc, "What its days are made of"). Times of day are
 * "HH:mm" in its (your) time zone; dates are ISO "yyyy-MM-dd". Everything here is editable in the studio.
 */

/** Four numbers code keeps about its state, each from 0 to 1. Also used for an event's effect on them. */
@Serializable
data class Feelings(val mood: Double = 0.0, val energy: Double = 0.0, val stress: Double = 0.0, val social: Double = 0.0) {
    operator fun plus(o: Feelings) = Feelings(mood + o.mood, energy + o.energy, stress + o.stress, social + o.social)
    fun times(k: Double) = Feelings(mood * k, energy * k, stress * k, social * k)
    fun clamped() = Feelings(mood.coerceIn(0.0, 1.0), energy.coerceIn(0.0, 1.0), stress.coerceIn(0.0, 1.0), social.coerceIn(0.0, 1.0))
}

/**
 * One block of its weekly routine. [phone] is asleep, away, nearby, people or free, which is what
 * the timing model needs. [chance] below 1 makes a block happen only on some of its days (gym on
 * two or three evenings). A sleep block whose start is before noon starts after midnight.
 */
@Serializable
data class RoutineBlock(
    val days: String = "Mon,Tue,Wed,Thu,Fri,Sat,Sun",
    val start: String,
    val end: String,
    val what: String,
    val where: String = "",
    val with: String = "",
    val phone: String = "nearby",
    val kind: String = "",
    val feel: String = "",
    val chance: Double = 1.0,
    val jitterMinutes: Int = 10,
    /**
     * Round 4, A5b: the persistent block ID an activity's hours link to. Blank on legacy blocks, which keep
     * the old content-derived key; new blocks get "blk_n" once saved.
     */
    val id: String = "",
    /** The dates it applies to, both included; blank leaves that end open. A visit past midnight belongs to the day it starts. */
    val firstDay: String = "",
    val lastDay: String = "",
    /** These hours changed and nobody has said how. A blank [start] is simply unknown. */
    val check: Boolean = false,
    /** They can do this wherever they are, such as an online class, so a trip doesn't pause it. */
    val anywhere: Boolean = false,
)

@Serializable
data class Routine(
    val blocks: List<RoutineBlock> = emptyList(),
    /** The highest number a removed block used, so its ID is never given to another. */
    val retiredBlockNumber: Int = 0,
)

/**
 * The usual hours read from the routine itself: wake and sleep from its sleep blocks, work hours from its
 * work blocks, one group per set of days (weekday sleep and weekend sleep are two groups). Times are "HH:mm".
 */
data class UsualHours(
    /** Days these hours apply to, written like [RoutineBlock.days]. */
    val days: String = "Mon,Tue,Wed,Thu,Fri,Sat,Sun",
    val wake: String = "",
    val sleep: String = "",
    /** The days it works; blank when those days have no work block. */
    val workDays: String = "",
    val workStart: String = "",
    val workEnd: String = "",
    /** nearby or away: whether its phone is at hand while working. */
    val workPhone: String = "",
) {
    /** The same group with its sleep and wake moved [minutes] later (+ moves it later, - earlier). */
    fun shifted(minutes: Int): UsualHours = copy(wake = shiftClock(wake, minutes), sleep = shiftClock(sleep, minutes))
}

/** "HH:mm" moved by [minutes] around the clock; anything unreadable comes back as it was. */
internal fun shiftClock(hhmm: String, minutes: Int): String {
    val m = runCatching { java.time.LocalTime.parse(hhmm.trim().padStart(5, '0')) }.getOrNull()?.let { it.hour * 60 + it.minute }
        ?: return hhmm
    val t = (((m + minutes) % 1440) + 1440) % 1440
    return "%02d:%02d".format(t / 60, t % 60)
}

/** What happened when the usual hours were written: saved, or a clash with another block (nothing changed). */
sealed class HoursResult {
    data object Ok : HoursResult()
    /** [what] names the block the edit would run into. */
    data class Clash(val what: String) : HoursResult()
    /** Round 4, A5b: times that cannot be read or equal endpoints are rejected by name, changing nothing. */
    data class Invalid(val reason: String) : HoursResult()
}

/**
 * Round 4, A5b: the one local check every routine writer uses. Intervals include their start and exclude
 * their end, so adjacent blocks are valid; an overnight block is compared on both local dates; equal
 * endpoints and unreadable times are rejected with a plain reason instead of being stretched or ignored.
 */
object RoutineCheck {
    private fun minutes(s: String): Int? =
        runCatching { java.time.LocalTime.parse(s.trim().padStart(5, '0')) }.getOrNull()?.let { it.hour * 60 + it.minute }

    fun daysOf(spec: String): Set<DayOfWeek> = spec.split(',', ' ').mapNotNull { s ->
        val k = s.trim().take(3).lowercase(java.util.Locale.ROOT)
        if (k == "all" || k == "dai") null else DayOfWeek.entries.firstOrNull { it.name.take(3).lowercase(java.util.Locale.ROOT) == k }
    }.toSet().ifEmpty { DayOfWeek.entries.toSet() }

    /** Null when the times are readable and different, or only the end is known; otherwise a plain reason. */
    fun timeProblem(start: String, end: String): String? {
        if (start.isBlank()) return if (minutes(end) == null) "End time should look like 07:30." else null
        val s = minutes(start) ?: return "Start time should look like 07:30."
        val e = minutes(end) ?: return "End time should look like 07:30."
        if (s == e) return "Start and end can't be the same time."
        return null
    }

    private fun span(b: RoutineBlock): Pair<Int, Int>? {
        val s = minutes(b.start) ?: return null
        val e = minutes(b.end) ?: return null
        if (s == e) return null
        return s to (if (e < s) e + 1440 else e)
    }

    /**
     * The first other block [candidate] overlaps on a day they both run (compared across midnight too), or
     * null when it fits. [ignoredIndex] is the block being replaced in an edit.
     */
    fun clash(blocks: List<RoutineBlock>, candidate: RoutineBlock, ignoredIndex: Int = -1): String? {
        timeProblem(candidate.start, candidate.end)?.let { return it }
        // With only an end time there is nothing to compare.
        val a = span(candidate) ?: return null
        for ((i, other) in blocks.withIndex()) {
            if (i == ignoredIndex || other === candidate || Occurrences.isExtra(other)) continue
            val b = span(other) ?: continue
            // An overnight block runs into the next morning's blocks too: compare each shift with the day
            // labels aligned (0 = same day, +1440 = the other block on the next day, -1440 = the day before).
            for (shift in listOf(0, 1440, -1440)) {
                val aligned = Occurrences.datesMeet(candidate, other, shift / 1440L)
                if (aligned && a.first < b.second + shift && b.first + shift < a.second) return other.what
            }
        }
        return null
    }
}

/** The routine and seed after a tag pick moves the usual hours, and the lines Check what this changes shows. */
data class TagRoutinePlan(
    /** The routine record to write, or null when the routine stays as it is (no routine yet, or nothing moved). */
    val routine: Routine?,
    /** The schedule seed after the change; unchanged when a clash stopped it. */
    val seed: SimpleSchedule,
    val lines: List<String>,
    /** Named when a shift would run into another block; nothing about the hours changes then. */
    val clash: String? = null,
)

/** A block of one day's plan, in epoch ms. [note] is the texture the nightly plan or an event gives it. */
@Serializable
data class PlanBlock(
    val start: Long,
    val end: Long,
    val what: String,
    val where: String = "",
    val with: String = "",
    val phone: String = "free",
    val kind: String = "",
    val feel: String = "",
    val note: String = "",
    val eventId: String = "",
)

@Serializable
data class DayPlan(
    val date: String,
    val blocks: List<PlanBlock>,
    /** routine (worked out in code) or nightly (written by the nightly plan call) or you (edited). */
    val source: String = "routine",
    val place: String = "",
)

/** Something that happens inside a day, drawn in code from the event tables. */
@Serializable
data class LifeEvent(
    val id: String,
    val date: String,
    val at: Long,
    val category: String,
    val text: String,
    val effects: Feelings = Feelings(),
    val fadeHours: Double? = null,
    val with: String = "",
    /** For a social plan: the evening block it adds. */
    val block: PlanBlock? = null,
)

@Serializable
data class Illness(val id: String, val what: String, val start: String, val end: String)

@Serializable
data class CastMember(
    val id: String,
    val name: String,
    val relation: String = "",
    val traits: String = "",
    val notes: String = "",
    val lastMentioned: Long? = null,
    /** Names they used to go by, so old wording still finds them. */
    val formerNames: List<String> = emptyList(),
    /** Read with [People.roles]: [relation] is what the current ones say together. */
    val roles: List<PersonRole> = emptyList(),
    /** What the companion calls them, and what they call the companion. */
    val nickname: String = "",
    val nicknameForThem: String = "",
    /** On a joined person from [People.everyone], every ID they answer to; never saved. */
    @Transient val ids: List<String> = emptyList(),
) {
    val allIds: List<String> get() = ids.ifEmpty { listOf(id) }
}

@Serializable
data class StoryStep(val date: String, val stage: Int, val text: String)

@Serializable
data class Storyline(
    val id: String,
    val title: String,
    /** A cast member's name, or "self". */
    val who: String = "self",
    val kind: String = "other",
    /** 0 beginning, 1 developing, 2 turning point, 3 resolution, 4 aftermath. */
    val stage: Int = 0,
    val nextStepOn: String,
    val steps: List<StoryStep> = emptyList(),
    val active: Boolean = true,
    /** The person it is about, once that is known by more than the name in [who]. */
    val whoId: String = "",
) {
    companion object { val STAGES = listOf("beginning", "developing", "turning point", "resolution", "aftermath") }
}

/** Where it is, if not at home, from [start] to [end] inclusive. Its routine pauses meanwhile. */
@Serializable
data class LocationPeriod(val id: String, val place: String, val start: String, val end: String, val reason: String = "", val transitMode: String = "", val departureAt: String = "", val arrivalAt: String = "")

@Serializable
data class DiaryEntry(
    val date: String,
    val text: String,
    /** What has been corrected since it was written. The wording stays as it was. */
    val corrections: List<DiaryCorrection> = emptyList(),
) {
    /** The entry for anyone relying on it, with what no longer holds. */
    fun told(limit: Int = Int.MAX_VALUE): String = text.take(limit) + if (corrections.isEmpty()) "" else
        corrections.joinToString("; ", " (Corrected since: ", ")") { "\"${it.was}\" " + if (it.now.isBlank()) "didn't happen" else "was really \"${it.now}\"" }
}

@Serializable
data class MonthClimate(
    val lowC: Double,
    val highC: Double,
    /** Days with rain in a typical month. */
    val rainDays: Double,
    /** Typical dry-day conditions, like "clear", "hazy", "humid", "breezy". */
    val conditions: List<String> = listOf("clear"),
)

/** A short climate profile for one place, written once by a model and correctable by you. */
@Serializable
data class Climate(
    val place: String,
    val months: List<MonthClimate>,
    /** Months (1 to 12) when colds and flu go round there. */
    val illnessMonths: List<Int> = emptyList(),
    val note: String = "",
)

@Serializable
data class Weather(val date: String, val place: String, val lowC: Double, val highC: Double, val rain: Boolean, val conditions: String, val offset: Double = 0.0)

@Serializable
data class Festival(val date: String, val name: String, val note: String = "")

@Serializable
data class Friction(
    /** 1 mild (fades in hours), 2 real (stays until repaired). */
    val level: Int,
    val cause: String,
    val since: Long,
    val raisedAt: Long? = null,
    val sourceIds: List<Long> = emptyList(),
    /** How many partial repairs have shortened it. */
    val repairs: Int = 0,
    /** Hours removed from its life by partial repairs. */
    val shortenedBy: Double = 0.0,
    /** The latest it can last, fixed when it began or was softened, so a longer limit or an apology can't extend it. */
    val endsBy: Long? = null,
)

// ---- settings (behaviour/settings/life.json) ----

@Serializable
data class EventItem(
    val text: String,
    /** Block kinds it can happen during: commute, work, meal, home, evening, exercise, morning, any. */
    val during: List<String> = listOf("any"),
    val effects: Feelings = Feelings(),
    val fadeHours: Double? = null,
    val weight: Double = 1.0,
    /** Happens with one of its people; "{who}" in the text becomes their name. */
    val withCast: Boolean = false,
    /** Adds its own evening block ("dinner with {who}") with the phone among people. */
    val evening: Boolean = false,
)

@Serializable
data class EventTable(
    val category: String,
    val perDay: Double = 0.0,
    val perWeek: Double = 0.0,
    val max: Int = 2,
    val weekendOnly: Boolean = false,
    val items: List<EventItem> = emptyList(),
)

@Serializable
data class IllnessConfig(
    val perYear: Double = 2.5,
    val days: List<Int> = listOf(4, 8),
    val what: String = "a cold",
    val effects: Feelings = Feelings(mood = -0.1, energy = -0.3, stress = 0.05, social = -0.15),
    val seasonFactor: Double = 2.0,
    val workBlockLabel: String = "resting at home, unwell",
    val restPhone: String = "free",
)

@Serializable
data class FrictionConfig(
    val enabled: Boolean = true,
    val mildHours: Double = 12.0,
    /** A real friction it hasn't been able to raise is brought up lightly after this long. */
    val raiseAfterHours: Double = 20.0,
    /** After it has raised it, a friction left alone fades after this long. */
    val healAfterRaisedHours: Double = 48.0,
    /** Hard cap: no friction of any level lasts longer than this from its start, raised or not. */
    val maxHours: Double = 36.0,
    /** Share of the remaining life a partial repair takes off (divided by 1 + repairs). */
    val partialRepairShare: Double = 0.3,
    /** After a full repair clears friction, the state words carry a softer afterglow for this long (0 turns it off). */
    val afterglowHours: Double = 2.0,
)

@Serializable
data class LifeConfig(
    val baseline: Feelings = Feelings(mood = 0.6, energy = 0.6, stress = 0.3, social = 0.65),
    val fadeHours: Feelings = Feelings(mood = 6.0, energy = 10.0, stress = 8.0, social = 5.0),
    val sleepNeedHours: Double = 7.5,
    val energyPerSleepHour: Double = 0.07,
    val awakeHoursBeforeTiring: Double = 11.0,
    val energyDropPerHourAfter: Double = 0.03,
    val socialDrainPerHour: Double = 0.09,
    val socialRechargePerHour: Double = 0.04,
    /** Small shifts in mood by weekday, like a flat Monday. */
    val weekday: Map<String, Double> = emptyMap(),
    val events: List<EventTable> = emptyList(),
    val illness: IllnessConfig = IllnessConfig(),
    /** Days between story steps, by kind: [shortest, longest]. */
    val storyPace: Map<String, List<Int>> = emptyMap(),
    /** Kinds of storyline that would change its life a lot; these wait for your yes (a later build). */
    val bigStoryKinds: List<String> = emptyList(),
    /** Words that make any storyline big, whoever it's about (a death, a hospital stay). */
    val bigForAnyone: List<String> = emptyList(),
    val activeStoriesMin: Int = 2,
    val activeStoriesMax: Int = 4,
    val storyStepsPerNight: Int = 2,
    val friction: FrictionConfig = FrictionConfig(),
    /** off, life_claims (only when a draft talks about its own life) or always. */
    val continuityCheck: String = "life_claims",
    val diaryDaysInPrompt: Int = 2,
    /** How many days ahead a festival is mentioned. */
    val festivalsLookAheadDays: Int = 3,
    val eventCooldownDays: Int = 7,
    val askedDaysMaxLookback: Int = 90,
)

/** Typed access to the life records in the [Store]. */
class LifeRecords(private val store: Store) {
    private fun <T> get(kind: String, key: String, s: KSerializer<T>): T? =
        store.record(kind, key)?.let { runCatching { lenientJson.decodeFromString(s, it) }.getOrNull() }

    private fun <T> all(kind: String, s: KSerializer<T>): List<T> =
        store.records(kind).mapNotNull { runCatching { lenientJson.decodeFromString(s, it.second) }.getOrNull() }

    private fun <T> put(kind: String, key: String, s: KSerializer<T>, v: T?) =
        store.putRecord(kind, key, v?.let { lenientJson.encodeToString(s, it) })

    fun newId(prefix: String): String = "$prefix${store.nextId(KEY_NEXT_ID)}"

    fun routine(): Routine? = get(K_ROUTINE, "routine", Routine.serializer())
    /** [r] ready for new blocks. Undo can put back a routine from before a number was used. */
    fun withUsedBlockIds(r: Routine): Routine {
        val used = store.get(KEY_LAST_BLOCK)?.toIntOrNull() ?: 0
        return if (used > WeekRoutine.highestBlock(r)) r.copy(retiredBlockNumber = used) else r
    }
    fun saveRoutine(r: Routine?) = store.transaction {
        reserveBlockIds(r)
        put(K_ROUTINE, "routine", Routine.serializer(), r)
    }
    fun reserveBlockIds(r: Routine?) {
        val high = r?.let { WeekRoutine.highestBlock(it) } ?: return
        if (high > (store.get(KEY_LAST_BLOCK)?.toIntOrNull() ?: 0)) store.put(KEY_LAST_BLOCK, high.toString())
    }

    fun occurrences(): List<OccurrenceChange> = all(K_OCCURRENCE, OccurrenceChange.serializer())

    fun plan(date: String): DayPlan? = get(K_PLAN, date, DayPlan.serializer())
    fun savePlan(p: DayPlan) = put(K_PLAN, p.date, DayPlan.serializer(), p)

    private val EVENTS = ListSerializer(LifeEvent.serializer())
    fun events(date: String): List<LifeEvent>? = get(K_EVENTS, date, EVENTS)
    fun saveEvents(date: String, e: List<LifeEvent>) = put(K_EVENTS, date, EVENTS, e)

    fun illnesses(): List<Illness> = all(K_ILLNESS, Illness.serializer())
    fun saveIllness(i: Illness) = put(K_ILLNESS, i.start + ":" + i.id, Illness.serializer(), i)

    fun cast(): List<CastMember> = all(K_CAST, CastMember.serializer())
    /** A changed name keeps the old one findable. */
    fun saveCast(c: CastMember) {
        val was = get(K_CAST, c.id, CastMember.serializer())
        val former = if (was == null || was.name.isBlank() || was.name == c.name || was.formerNames != c.formerNames) c.formerNames
            else (c.formerNames + was.name).distinct() - c.name
        put(K_CAST, c.id, CastMember.serializer(), c.copy(formerNames = former))
    }
    fun deleteCast(id: String) = store.putRecord(K_CAST, id, null)

    fun joins(): List<PersonJoin> = all(K_JOIN, PersonJoin.serializer())
    fun apart(): List<ApartPair> = all(K_APART, ApartPair.serializer())
    fun personLinks(): List<PersonLink> = all(K_PERSON_LINK, PersonLink.serializer())

    /** The people in their life, joined ones once. [cast] has the separate records. */
    fun people(): List<CastMember> = People.everyone(cast(), joins())

    fun profileBook() = PeopleBook(cast = cast(), joins = joins())

    fun peopleBook(card: CharacterCard = CharacterCard()): PeopleBook =
        PeopleBook(card, cast(), joins(), apart(), personLinks(), storylines())

    /** Every name anyone goes by or went by, for keeping them out of what leaves the phone. */
    fun personNames(): List<String> = (cast() + joins().map { it.own }).flatMap(People::names).distinct()

    fun storylines(): List<Storyline> = all(K_STORY, Storyline.serializer())
    fun saveStory(s: Storyline) = put(K_STORY, s.id, Storyline.serializer(), s)
    fun deleteStory(id: String) = store.putRecord(K_STORY, id, null)

    fun places(): List<LocationPeriod> = all(K_PLACE, LocationPeriod.serializer())
    fun savePlace(p: LocationPeriod) = put(K_PLACE, p.id, LocationPeriod.serializer(), p)
    fun deletePlace(id: String) = store.putRecord(K_PLACE, id, null)

    fun diary(date: String): DiaryEntry? = get(K_DIARY, date, DiaryEntry.serializer())
    fun diaryAll(): List<DiaryEntry> = all(K_DIARY, DiaryEntry.serializer())
    fun saveDiary(d: DiaryEntry) = put(K_DIARY, d.date, DiaryEntry.serializer(), d)

    fun climate(place: String): Climate? = get(K_CLIMATE, place.trim().lowercase(), Climate.serializer())
    fun climates(): List<Climate> = all(K_CLIMATE, Climate.serializer())
    fun saveClimate(c: Climate) = put(K_CLIMATE, c.place.trim().lowercase(), Climate.serializer(), c)

    fun weather(date: String): Weather? = get(K_WEATHER, date, Weather.serializer())
    fun saveWeather(w: Weather) = put(K_WEATHER, w.date, Weather.serializer(), w)

    private val FESTIVALS = ListSerializer(Festival.serializer())
    /** Festivals are kept by city and year, so a move fetches the new city's list instead of reusing the old one. */
    fun festivals(city: String, year: Int): List<Festival>? = get(K_FESTIVALS, festivalKey(city, year), FESTIVALS)
    fun saveFestivals(city: String, year: Int, f: List<Festival>) =
        put(K_FESTIVALS, festivalKey(city, year), FESTIVALS, f.sortedBy { it.date })

    /** Copies lists kept by year alone (before version 2) to [city]'s key, without overwriting one already there. */
    fun migrateFestivals(city: String) {
        store.records(K_FESTIVALS).filter { (key, _) -> key.all { it.isDigit() } }.forEach { (key, json) ->
            val year = key.toIntOrNull() ?: return@forEach
            if (store.record(K_FESTIVALS, festivalKey(city, year)) == null) store.putRecord(K_FESTIVALS, festivalKey(city, year), json)
        }
    }

    fun innerState(): InnerState? = get(K_STATE, "feelings", InnerState.serializer())
    fun saveInnerState(state: InnerState) = put(K_STATE, "feelings", InnerState.serializer(), state)

    fun friction(): Friction? = get(K_STATE, "friction", Friction.serializer())
    fun saveFriction(f: Friction?) = put(K_STATE, "friction", Friction.serializer(), f)

    /** Messages whose apology has already been counted, newest last. */
    fun apologies(): List<Long> = get(K_STATE, "apologies", ListSerializer(Long.serializer())).orEmpty()
    fun saveApologies(ids: List<Long>) = put(K_STATE, "apologies", ListSerializer(Long.serializer()), ids.takeLast(50))

    fun frictionClearedAt(): Long? = store.record(K_STATE, "friction_cleared_at")?.toLongOrNull()
    fun saveFrictionClearedAt(at: Long?) = store.putRecord(K_STATE, "friction_cleared_at", at?.toString())

    companion object {
        const val KEY_NEXT_ID = "life.next_id"
        const val K_ROUTINE = "routine"
        const val K_OCCURRENCE = "occurrence"
        const val KEY_LAST_BLOCK = "life.last_block_number"
        const val K_PLAN = "plan"
        const val K_EVENTS = "events"
        const val K_ILLNESS = "illness"
        const val K_CAST = "cast"
        const val K_JOIN = "person_join"
        const val K_APART = "person_apart"
        const val K_PERSON_LINK = "person_link"
        const val K_STORY = "story"
        const val K_PLACE = "place"
        const val K_DIARY = "diary"
        const val K_CLIMATE = "climate"
        const val K_WEATHER = "weather"
        const val K_FESTIVALS = "festivals"
        fun festivalKey(city: String, year: Int) = "${city.trim().lowercase()}|$year"
        const val K_STATE = "state"
    }
}
