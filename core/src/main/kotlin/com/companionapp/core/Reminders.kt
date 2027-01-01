package com.companionapp.core

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Why a reminder is where it is: what cancelled it, what holds it, or what stops it being set. */
enum class ReminderWhy {
    YOU_CANCELLED, PLAN_CLOSED, PLAN_DELETED, MESSAGE_DELETED, FORGOTTEN, TEXTING_OFF,
    /** Held until the person says which. */
    WHICH, MESSAGE_CHANGED, PLAN_MOVED, TIME_UNCLEAR,
    PASSED, BACKGROUND_OFF, QUIET_HOURS, DAILY_LIMIT, BUSY, APPROXIMATE, NO_WORDS, NOT_SAVED,
    TOO_LATE, LIVE_CHAT, NO_REPLY_YET,
}

/** A text the person asked for at a time. Its plan stays a separate [OpenLoop]; [state] only says what became of the text. */
@Serializable
data class Reminder(
    val id: String,
    val planId: String = "",
    /** What it reminds them of, in a few words. */
    val about: String = "",
    /** The line to send, written when it was agreed so sending needs no call. */
    val text: String = "",
    val at: Long = 0,
    /** From this moment it is no use any more. */
    val usefulUntil: Long = 0,
    /** The zone the time was agreed in. */
    val zone: String = "",
    val timeWords: String = "",
    val approximate: Boolean = false,
    /** What they have to say first, such as "you're home"; blank for an ordinary reminder. */
    val condition: String = "",
    val conditionMetAt: Long? = null,
    val state: String = SET,
    /** A [ReminderWhy] name, or blank. */
    val why: String = "",
    /** A [ReminderWhy] name while it waits for the person to settle something. */
    val hold: String = "",
    /** When to look again, after it had to wait. */
    val checkAt: Long = 0,
    /** The messages that asked for it, and later ones that changed it. */
    val sourceIds: List<Long> = emptyList(),
    val changeIds: List<Long> = emptyList(),
    /** The message its time came from. */
    val timeFrom: Long = 0,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val closedAt: Long? = null,
    val sentAt: Long? = null,
    /** Its message in the chat, once sent. */
    val messageId: Long? = null,
    val revision: Int = 1,
    val supersededBy: String = "",
) {
    val active get() = state == SET
    val waitsForWord get() = condition.isNotBlank() && conditionMetAt == null
    fun reason(): ReminderWhy? = name(why)
    fun held(): ReminderWhy? = name(hold)
    private fun name(s: String) = ReminderWhy.entries.firstOrNull { it.name == s }

    companion object {
        const val KIND = "reminder"
        const val SET = "set"
        const val SENT = "sent"
        const val CANCELLED = "cancelled"
        const val MISSED = "missed"
        /** They never said what it was waiting for. */
        const val LAPSED = "lapsed"
        const val NOT_SET = "not_set"
    }
}

/** What the phone can do for a reminder right now. Alerts only decide whether it makes a sound. */
data class ReminderPhone(val background: Boolean = true, val exact: Boolean = true, val alerts: Boolean = true)

/** The saved reminders and every change to one. Nothing here makes a call, so all of it works offline. */
class Reminders(private val store: Store, private val clock: Clock) {
    /** Why a reminder couldn't go at a time, given the settings; the ID is a reminder to leave out of the count. */
    internal var clash: (at: Long, ignoring: String) -> ReminderWhy? = { _, _ -> null }
    /** Ones whose cancellation couldn't be saved. They wait here until it is, or until the app restarts. */
    private val unsaved = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun all(): List<Reminder> = store.records(Reminder.KIND).mapNotNull { decode(it.second) }
        .sortedWith(compareBy({ it.at }, { it.createdAt }))
    fun get(id: String): Reminder? = store.record(Reminder.KIND, id)?.let(::decode)
    fun active(): List<Reminder> = all().filter { it.active }
    fun forPlan(planId: String): List<Reminder> = all().filter { it.planId == planId && planId.isNotBlank() }
    /** The ones a message asked for or changed, to show beside it. */
    fun forMessages(ids: Collection<Long>): List<Reminder> =
        all().filter { r -> r.sourceIds.any { it in ids } || r.changeIds.any { it in ids } }
    /** The reminder that a message in the chat was. */
    fun sentAs(messageId: Long): Reminder? = all().firstOrNull { it.messageId == messageId }

    private fun decode(json: String): Reminder? =
        runCatching { lenientJson.decodeFromString(Reminder.serializer(), json) }.getOrNull()

    internal fun save(r: Reminder) =
        store.putRecord(Reminder.KIND, r.id, lenientJson.encodeToString(Reminder.serializer(), r))
    internal fun delete(id: String) = store.putRecord(Reminder.KIND, id, null)
    internal fun newId() = "rem${store.nextId("reminders.next_id")}"

    fun couldNotSaveCancel(id: String): Boolean = id in unsaved

    /** When [r] next needs looking at. */
    fun wake(r: Reminder): Long = when {
        r.hold.isNotBlank() -> r.usefulUntil
        else -> maxOf(r.at, r.checkAt).coerceAtMost(maxOf(r.usefulUntil, r.at))
    }
    fun next(): Reminder? = active().minByOrNull(::wake)
    fun nextAt(): Long? = next()?.let(::wake)

    internal fun close(r: Reminder, state: String, why: ReminderWhy?, now: Long, by: Collection<Long> = emptyList()): Reminder =
        r.copy(state = state, why = why?.name.orEmpty(), hold = "", closedAt = now, updatedAt = now,
            changeIds = (r.changeIds + by).distinct(), revision = r.revision + 1).also(::save)

    private fun edit(id: String, change: (Reminder) -> Reminder?): Reminder? = store.transaction {
        get(id)?.takeIf { it.active }?.let(change)?.also(::save)
    }

    internal fun hold(r: Reminder, why: ReminderWhy, now: Long, by: Collection<Long> = emptyList()): Reminder =
        r.copy(hold = why.name, updatedAt = now, changeIds = (r.changeIds + by).distinct(), revision = r.revision + 1).also(::save)

    /**
     * Cancels the text and keeps its plan. Returns what is saved now, which says so when it had already gone, or null
     * when the phone couldn't save it: the text is then held, and calling this again retries.
     */
    fun cancel(id: String, now: Long = clock.now(), by: Collection<Long> = emptyList()): Reminder? = try {
        val r = store.transaction { get(id)?.let { if (it.active) close(it, Reminder.CANCELLED, ReminderWhy.YOU_CANCELLED, now, by) else it } }
        unsaved -= id
        r
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        unsaved += id
        null
    }

    /** Undo for a cancellation just made. It only comes back if it could still be set as it was. */
    fun undoCancel(before: Reminder, now: Long = clock.now()): Boolean = store.transaction {
        val r = get(before.id) ?: return@transaction false
        val byHand = r.reason() == ReminderWhy.YOU_CANCELLED || r.reason() == ReminderWhy.PLAN_CLOSED
        if (r.state != Reminder.CANCELLED || !byHand || !before.active || before.at <= now || !planOpen(before.planId) ||
            clash(before.at, before.id) != null) return@transaction false
        save(before.copy(updatedAt = now, revision = r.revision + 1))
        true
    }

    /** They said what it was waiting for ("I'm home"), at [said]. After its time that is too late. */
    fun confirm(id: String, said: Long = clock.now(), by: Collection<Long> = emptyList()): Reminder? =
        edit(id) { r -> if (!r.waitsForWord || said > r.at) null else
            r.copy(conditionMetAt = said, checkAt = 0, updatedAt = clock.now(), changeIds = (r.changeIds + by).distinct(), revision = r.revision + 1) }

    fun takeBackConfirm(id: String, by: Collection<Long> = emptyList()): Reminder? =
        edit(id) { it.copy(conditionMetAt = null, updatedAt = clock.now(), changeIds = (it.changeIds + by).distinct(), revision = it.revision + 1) }

    /** Lets a held one go ahead as it was. */
    fun keep(id: String, by: Collection<Long> = emptyList()): Reminder? =
        edit(id) { it.copy(hold = "", updatedAt = clock.now(), changeIds = (it.changeIds + by).distinct(), revision = it.revision + 1) }

    /** Moves it to [at], or says why that time doesn't work and leaves it alone. */
    fun move(id: String, at: Long, now: Long = clock.now(), by: Collection<Long> = emptyList(), words: String = ""): ReminderWhy? {
        if (at <= now) return ReminderWhy.PASSED
        clash(at, id)?.let { return it }
        edit(id) { r -> r.copy(at = at, usefulUntil = at + (r.usefulUntil - r.at), checkAt = 0, hold = "", timeWords = words,
            zone = clock.zone().id, conditionMetAt = null, updatedAt = now, timeFrom = by.maxOrNull() ?: 0L,
            changeIds = (r.changeIds + by).distinct(), revision = r.revision + 1) }
        return null
    }

    /** Puts away one that was never set, keeping its plan. */
    fun dismiss(id: String) = store.transaction { if (get(id)?.state == Reminder.NOT_SET) delete(id) }

    internal fun planOpen(planId: String): Boolean {
        val json = store.record(Loops.KIND, planId) ?: return false
        val loop = runCatching { lenientJson.decodeFromString(OpenLoop.serializer(), json) }.getOrNull() ?: return false
        // Letting a plan lapse is housekeeping; only finishing it or calling it off stops what was promised.
        return loop.state != "done" && loop.state != "cancelled"
    }

    internal fun planClosed(planId: String, why: ReminderWhy, now: Long) =
        forPlan(planId).filter { it.active }.forEach { close(it, Reminder.CANCELLED, why, now) }

    /** A plan's new date takes its reminders with it, the same distance from it as before. */
    internal fun planMoved(before: OpenLoop, after: OpenLoop, now: Long) {
        val old = before.dueAt?.let { clock.zoned(it) } ?: return
        for (r in forPlan(after.id).filter { it.active }) {
            val new = after.dueAt?.let { clock.zoned(it) }
            if (new == null) { hold(r, ReminderWhy.PLAN_MOVED, now); continue }
            var to = clock.zoned(r.at).toLocalDateTime().plusDays(ChronoUnit.DAYS.between(old.toLocalDate(), new.toLocalDate()))
            if (ReminderTime.hasClock(before.dueText) && ReminderTime.hasClock(after.dueText)) {
                to = to.plusMinutes(ChronoUnit.MINUTES.between(old.toLocalTime(), new.toLocalTime()))
            }
            val at = clock.at(to.toLocalDate(), to.toLocalTime())
            if (at == r.at) continue
            if (at <= now) { hold(r, ReminderWhy.PLAN_MOVED, now); continue }
            save(r.copy(at = at, usefulUntil = at + (r.usefulUntil - r.at), checkAt = 0, timeWords = "", conditionMetAt = null,
                hold = clash(at, r.id)?.name.orEmpty(), updatedAt = now, revision = r.revision + 1))
        }
    }

    /** A request that was deleted is withdrawn; one that no longer says the time waits to be settled. */
    internal fun messageChanged(id: Long, deleted: Boolean, now: Long) {
        for (r in all().filter { it.active && (id in it.sourceIds || id == it.timeFrom) }) {
            if (deleted) {
                if (id in r.sourceIds) close(r, Reminder.CANCELLED, ReminderWhy.MESSAGE_DELETED, now)
                continue
            }
            if (id != r.timeFrom) continue
            val text = store.message(id)?.text.orEmpty()
            val face = clock.zoned(r.at).let { (it.hour % 12) * 60 + it.minute }
            val same = if (ReminderTime.relative(r.timeWords) != null) ReminderTime.relative(text) == ReminderTime.relative(r.timeWords)
                else face in ReminderTime.faces(text)
            val sentOn = store.message(id)?.let { clock.zoned(it.createdAt).toLocalDate() }
            val otherDay = sentOn?.let { ReminderTime.day(text, it) }?.let { it != clock.zoned(r.at).toLocalDate() } == true
            if (!same || otherDay || ReminderWords.touches(text)) hold(r, ReminderWhy.MESSAGE_CHANGED, now)
        }
    }

    /** Texting first was turned off. Turning it on again brings none of these back. */
    internal fun withdrawAll(now: Long) =
        active().forEach { close(it, Reminder.CANCELLED, ReminderWhy.TEXTING_OFF, now) }

    internal fun prune(now: Long) = all().filter { r ->
        !r.active && now - (r.closedAt ?: r.updatedAt) > (if (r.state == Reminder.NOT_SET) 7 else 60) * 86_400_000L
    }.forEach { delete(it.id) }

    companion object {
        /** The time she offered roughly, waiting for a yes. */
        internal const val KEY_OFFERED = "reminder.offered"

        /** The chat is gone, so what has finished goes too. One still to come stays with its plan, without its messages. */
        internal fun chatDeleted(store: Store) {
            store.put(KEY_OFFERED, null)
            val reminders = Reminders(store, Clock())
            reminders.all().forEach { r ->
                if (r.active) reminders.save(r.copy(sourceIds = emptyList(), changeIds = emptyList(), timeFrom = 0))
                else reminders.delete(r.id)
            }
        }

        /** Removes the ones whose plan has gone. */
        internal fun dropOrphans(store: Store) {
            val reminders = Reminders(store, Clock())
            reminders.all().filter { store.record(Loops.KIND, it.planId) == null }.forEach { reminders.delete(it.id) }
        }
    }
}

/** Local readings of what a message says about reminders. They only ever hold something back; none of them sets one. */
internal object ReminderWords {
    private val i = RegexOption.IGNORE_CASE
    private val asks = Regex("""\b(remind me|reminder|(?:ping|nudge|buzz|poke|text|message|wake) me (?:at|in|by|when|around|tomorrow|tonight|on)|don['’]?t let me forget)\b""", i)
    private val notAsking = Regex("""\bi(?:['’]ll| will| can| could)? remind you\b|\b(?:did|didn['’]?t|have|has) (?:you|u) (?:ever )?(?:remind|set)|\bmight need\b|\byou(?:['’]ve)? reminded\b|\breminds? me of\b""", i)
    private val touch = Regex("""\b(?:cancel|call(?:ed|ing)? (?:it |that )?off|never ?mind|nvm|forget (?:it|that|about)|no need|skip (?:it|that)|stop|instead|make (?:it|that)|leave it|did it|done|(?:don['’]?t|do not) (?:need|remind|bother|text|worry))\b""", i)
    private val nearly = Regex("""\b(?:almost|nearly|on my way|omw|soon|about to|heading|not (?:yet|home)|leaving|when i|if i|once i|till i|until i)\b""", i)
    private val promise = Regex("""\b(?:i['’]?ll|i will|i can|gonna|going to|i['’]?m on it|consider it)\b""", i)
    private val reminding = Regex("""\b(?:remind|reminder|nudge|ping|poke|buzz)\b""", i)
    private val refusing = Regex("""\b(?:can['’]?t|cannot|won['’]?t|not|couldn['’]?t|didn['’]?t)\b""", i)
    private val yes = Regex("""^\W*(?:sure|ok|okay|k|yep|yeah|yes|will do|of course|done|got it|you got it|deal|absolutely|consider it done)(?:\W+(?:sure|thing|will do|love|got it))*\W*$""", i)
    private val sentence = Regex("""(?<=[.!?…\n])\s*""")

    /** Broad on purpose, and not only English: anything with a time or a word for reminding is worth reading for one. */
    private val worthReading = Regex("""\d|remind|forget|yaad|nudge|\bping\b|\b(?:tonight|tomorrow|morning|noon|midday|afternoon|evening|hours?|minutes?|mins?|baje|kal|o['’]?clock)\b""", i)

    fun worthReading(text: String) = worthReading.containsMatchIn(text) || asks(text) || ReminderTime.faces(text).isNotEmpty()
    fun asks(text: String) = text.split(sentence).any { asks.containsMatchIn(it) && !notAsking.containsMatchIn(it) }
    /** Every mention of reminding in [text] is something other than a request. */
    fun onlyTalksAbout(text: String): Boolean {
        val said = text.split(sentence).filter { it.contains("remind", ignoreCase = true) }
        return said.isNotEmpty() && said.all { notAsking.containsMatchIn(it) }
    }
    /** It may cancel or change something already agreed. */
    fun touches(text: String) = touch.containsMatchIn(text)
    fun onlyNearly(text: String) = nearly.containsMatchIn(text)

    fun promises(bubble: String) = bubble.split(sentence).any {
        reminding.containsMatchIn(it) && promise.containsMatchIn(it) && !refusing.containsMatchIn(it) && !it.trim().endsWith("?")
    }
    fun mentions(bubble: String): List<String> = bubble.split(sentence).filter { reminding.containsMatchIn(it) }
    fun plainYes(bubble: String) = yes.matches(bubble)
}

/** Works out when "at nine" is from the person's words. An unclear one is asked about, never guessed. */
internal object ReminderTime {
    sealed interface Answer
    data class At(val at: Long) : Answer
    data object Unclear : Answer
    data object Passed : Answer

    private val hours = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve")
    private val i = RegexOption.IGNORE_CASE
    private val hour = "(?:\\d{1,2}|${hours.joinToString("|")})"
    private val alone = Regex("""^\W*(?:at\s+)?($hour)(?:\s*-?ish)?\W*$""", i)
    private val beside = Regex("""\b(?:tonight|tomorrow|today|day|make (?:it|that))\s+($hour)\b(?![:.]?\d)|\b($hour)\s+(?:tonight|tomorrow|today|in the|sharp|ish)\b""", i)
    private val span = Regex("""\bin\s+(?:about\s+|like\s+)?(\d{1,3}|an?|half an|${(hours + listOf("fifteen", "twenty", "thirty", "forty", "fifty")).joinToString("|")})\s*(m|mins?|minutes?|h|hrs?|hours?)\b(\s+and a half)?""", i)
    private val morning = Regex("""\d\s*a\.?m\b|\bmorning\b""", i)
    private val later = Regex("""\d\s*p\.?m\b|\b(?:tonight|evening|afternoon|night|noon|midday)\b""", i)
    private val fullDay = Regex("""\b(1[3-9]|2[0-3])[:.]?[0-5]\d\b""")
    private val vague = Regex("""\bweek(?:end)?\b""", i)
    val loosely = Regex("""\b(?:around|about|roughly)\b|ish\b""", i)

    private fun number(s: String): Int? = s.lowercase().let { w ->
        w.toIntOrNull() ?: (hours.indexOf(w) + 1).takeIf { it > 0 } ?: mapOf("fifteen" to 15, "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50)[w]
    }

    /** "in 20 minutes", as milliseconds. */
    fun relative(text: String): Long? {
        val m = span.find(text) ?: return null
        val hoursUnit = m.groupValues[2].lowercase().startsWith("h")
        val n = when (val w = m.groupValues[1].lowercase()) { "a", "an" -> 1.0; "half an" -> 0.5; else -> number(w)?.toDouble() ?: return null }
        val minutes = (n + if (m.groupValues[3].isNotBlank()) 0.5 else 0.0) * if (hoursUnit) 60 else 1
        return (minutes * 60_000).toLong()
    }

    /** The clock times in [text], in minutes on a twelve-hour face. */
    fun faces(text: String): Set<Int> {
        val out = SpokenTimes.find(text).filter { !it.loose }.map { it.minute }.toMutableSet()
        if (Regex("""\b(?:noon|midday)\b""", i).containsMatchIn(text)) out += 0
        (alone.findAll(text) + beside.findAll(text)).forEach { m ->
            val n = m.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.let(::number)
            if (n != null && n in 1..12) out += (n % 12) * 60
        }
        return out
    }

    /** Whether [text] gives a clock time; "tonight" alone doesn't. */
    fun hasClock(text: String) = faces(text).isNotEmpty()

    /** The day [text] names, if it names one. */
    fun day(text: String, today: LocalDate): LocalDate? {
        var found: LocalDate? = null
        val (_, how) = DueParser.parse(text, today) { d, _ -> found = d; 0L }
        return found?.takeIf { how == "fixed" }
    }

    /**
     * [words] is how they put the time and [said] what the reader made of it, which may settle morning or evening but
     * never replace their words. [incoming] and [before] are the messages those words have to be in.
     */
    fun resolve(
        words: String, said: LocalDateTime?, incoming: List<String>, before: List<String>, planDue: Long?,
        sentAt: Long, now: Long, clock: Clock, moving: Long? = null,
    ): Answer {
        if (vague.containsMatchIn(words)) return Unclear
        relative(words)?.let { ms ->
            if (incoming.none { relative(it) == ms }) return Unclear
            return if (sentAt + ms <= now) Passed else At(sentAt + ms)
        }
        val face = faces(words).singleOrNull() ?: return Unclear
        if ((incoming + before).none { face in faces(it) }) return Unclear
        val half = when {
            morning.containsMatchIn(words) && later.containsMatchIn(words) -> return Unclear
            morning.containsMatchIn(words) -> 0
            later.containsMatchIn(words) || fullDay.containsMatchIn(words) -> 12
            else -> null
        }
        if (face < 60 && words.contains("night", ignoreCase = true)) return Unclear
        val from = clock.zoned(sentAt).toLocalDateTime()
        val today = from.toLocalDate()
        fun options(d: LocalDate) = listOf(0, 12).filter { half == null || it == half }
            .map { d.atTime(LocalTime.of(face / 60 + it, face % 60)) }.filter { it > from }
        val plan = planDue?.let { clock.zoned(it).toLocalDateTime() }
        val named = day(words, today)
        val picked: LocalDateTime = when {
            named != null -> {
                val options = options(named)
                if (options.isEmpty()) return Passed
                val one = options.singleOrNull() ?: options.firstOrNull { it == said } ?: options.firstOrNull { it == plan } ?:
                    moving?.let { m -> options.firstOrNull { it.hour / 12 == clock.zoned(m).hour / 12 } } ?: return Unclear
                // "Wednesday" said on a Wednesday could be either.
                if (said != null && said != one || said == null && named == today.plusDays(7)) return Unclear
                one
            }
            moving != null -> {
                val old = clock.zoned(moving).toLocalDateTime()
                options(old.toLocalDate()).minByOrNull { kotlin.math.abs(ChronoUnit.MINUTES.between(old, it)) } ?: return Passed
            }
            else -> {
                val next = (options(today) + options(today.plusDays(1))).minOrNull() ?: return Unclear
                val days = incoming.mapNotNull { day(it, today) }
                when {
                    said != null && said != next -> {
                        val fits = said > from && (said.hour % 12) * 60 + said.minute == face && (half == null || said.hour / 12 * 12 == half)
                        if (fits && (said.toLocalDate() in days || said.toLocalDate() == plan?.toLocalDate())) said else return Unclear
                    }
                    said == null && (days.any { it != next.toLocalDate() } || half == null && next.toLocalDate() != today) -> return Unclear
                    else -> next
                }
            }
        }
        // An hour the clocks skip or repeat isn't one time.
        if (clock.zone().rules.getValidOffsets(picked).size != 1) return Unclear
        val at = clock.at(picked.toLocalDate(), picked.toLocalTime())
        return if (at <= now) Passed else At(at)
    }
}

/** Where a person can put right what stops a reminder. */
enum class ReminderFix { MESSAGES_THEY_START, BACKGROUND_WORK, CHOOSE_TIME, TRY_AGAIN, OPEN_PLAN }

/** The words for a reminder's row, its explanation and what to know before agreeing one. */
object ReminderText {
    const val CHOOSE_TIME = "Choose another time"
    const val KEEP_PLAN = "Keep plan without reminder"
    const val CANCEL = "Cancel reminder"
    const val CANCEL_NOT_SAVED = "Couldn’t save cancellation"
    const val CANCEL_NOT_SAVED_NOTE = "It's held for now. If the app restarts before this is saved, the reminder may still go out."

    fun clock(at: ZonedDateTime): String =
        at.format(DateTimeFormatter.ofPattern(if (at.minute == 0) "h a" else "h:mm a", Locale.ENGLISH)).lowercase()

    /** "tonight at 9 pm", "tomorrow at 7:30 am" or "Thursday 21 January at 10 am". */
    fun time(at: Long, now: Long, clock: Clock, approximate: Boolean = false): String {
        val t = clock.zoned(at)
        val today = clock.zoned(now).toLocalDate()
        val day = when (t.toLocalDate()) {
            today -> if (t.hour >= 18) "tonight" else "today"
            today.plusDays(1) -> "tomorrow"
            today.minusDays(1) -> "yesterday"
            else -> t.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH))
        }
        return "$day ${if (approximate) "around" else "at"} ${clock(t)}"
    }

    private fun up(s: String) = s.replaceFirstChar { it.uppercaseChar() }

    fun row(r: Reminder, now: Long, clock: Clock): String = when (r.state) {
        Reminder.SET -> when {
            r.hold.isNotBlank() -> "Reminder on hold"
            r.waitsForWord -> "Waiting for you to say ${r.condition} · Until ${clock(clock.zoned(r.at))}"
            else -> "Reminder set · ${up(time(r.at, now, clock, r.approximate))}"
        }
        Reminder.SENT -> "Reminder sent · ${up(time(r.sentAt ?: r.at, now, clock))}"
        Reminder.CANCELLED -> "Reminder cancelled"
        Reminder.MISSED -> "Missed"
        Reminder.LAPSED -> "Reminder let go"
        else -> "Reminder wasn’t set"
    }

    /** A sentence on why, or null when the row says it all. */
    fun note(r: Reminder, settings: UserSettings): String? = when {
        r.active -> r.held()?.let { because(it, settings) }
        r.state == Reminder.LAPSED -> "You didn't say ${r.condition} in time. The plan is still here."
        else -> r.reason()?.let { because(it, settings) }
    }

    fun because(why: ReminderWhy, s: UserSettings): String = when (why) {
        ReminderWhy.YOU_CANCELLED -> "You cancelled it. The plan is still here."
        ReminderWhy.PLAN_CLOSED -> "The plan was closed."
        ReminderWhy.PLAN_DELETED -> "The plan was deleted."
        ReminderWhy.MESSAGE_DELETED -> "The message that asked for it was deleted."
        ReminderWhy.FORGOTTEN -> "You asked them to forget what it was about."
        ReminderWhy.TEXTING_OFF -> "Letting them text you first is off, and that includes reminders."
        ReminderWhy.WHICH -> "Just the reminder, or the plan too?"
        ReminderWhy.MESSAGE_CHANGED -> "You changed the message that asked for it. Keep the reminder, or choose another time?"
        ReminderWhy.PLAN_MOVED -> "The plan moved. When should they remind you now?"
        ReminderWhy.TIME_UNCLEAR -> "The day or time wasn't clear."
        ReminderWhy.PASSED -> "That time had already gone."
        ReminderWhy.BACKGROUND_OFF -> "Background work is off, so they can't text you while the app is closed."
        ReminderWhy.QUIET_HOURS -> "Quiet hours are ${s.quietStart.trim()} to ${s.quietEnd.trim()}, and nothing they send first arrives then."
        ReminderWhy.DAILY_LIMIT -> "That day already has as many messages from them as you allow."
        ReminderWhy.BUSY -> "They can't get to their phone then."
        ReminderWhy.APPROXIMATE -> "This phone can only deliver it at around that time."
        ReminderWhy.NO_WORDS -> "They couldn't word it within your limits."
        ReminderWhy.NOT_SAVED -> "The phone couldn't save it."
        ReminderWhy.TOO_LATE -> "The phone was off or asleep until it was no use any more."
        ReminderWhy.LIVE_CHAT -> "You two were talking until it was no use any more."
        ReminderWhy.NO_REPLY_YET -> "They were waiting for you to answer their last messages."
    }

    fun fix(why: ReminderWhy): ReminderFix? = when (why) {
        ReminderWhy.TEXTING_OFF, ReminderWhy.DAILY_LIMIT -> ReminderFix.MESSAGES_THEY_START
        ReminderWhy.BACKGROUND_OFF -> ReminderFix.BACKGROUND_WORK
        ReminderWhy.QUIET_HOURS, ReminderWhy.TIME_UNCLEAR, ReminderWhy.PASSED, ReminderWhy.BUSY, ReminderWhy.APPROXIMATE,
        ReminderWhy.PLAN_MOVED, ReminderWhy.MESSAGE_CHANGED -> ReminderFix.CHOOSE_TIME
        ReminderWhy.NOT_SAVED -> ReminderFix.TRY_AGAIN
        ReminderWhy.WHICH -> ReminderFix.OPEN_PLAN
        else -> null
    }

    /** What to know before setting one, whatever its time. */
    fun upFront(s: UserSettings, phone: ReminderPhone): List<String> = buildList {
        if (!s.outreach) add(because(ReminderWhy.TEXTING_OFF, s))
        if (!phone.background) add(because(ReminderWhy.BACKGROUND_OFF, s))
        if (s.reminderBypassQuietHours) add("Quiet hours are ${s.quietStart.trim()} to ${s.quietEnd.trim()}. " +
            "Explicitly requested reminders may arrive during quiet hours.")
        else add("Quiet hours are ${s.quietStart.trim()} to ${s.quietEnd.trim()}. A reminder can't arrive between them.")
        if (!phone.exact) add("This phone can only deliver at around the time you choose.")
        if (!phone.alerts) add("Notifications are off, so it will wait in the chat without an alert.")
    }

    /** Why they wrote first, for a sent reminder. */
    fun whyFirst(r: Reminder) = "You asked them to remind you: ${r.about}"
}
