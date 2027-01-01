package com.companionapp.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the reader thinks they asked for about a reminder. Nothing happens until [ReminderDesk.apply] has checked it. */
@Serializable
data class ReminderAsk(
    /** set, change, cancel, which, keep, met or not_met */
    val act: String,
    /** The M-number of one already agreed. */
    val ref: String = "",
    /** The L-number of the plan it is about. */
    val loop: String = "",
    val about: String = "",
    val words: String = "",
    val at: String = "",
    val condition: String = "",
    val line: String = "",
)

/** The reminders a reply has to be right about, as they stood when it was written. */
internal data class ReminderView(val touched: List<Reminder>, val others: List<Reminder>, val asked: Boolean, val notSaved: Boolean = false) {
    val state get() = touched.map { listOf(it.id, it.state, it.at, it.hold, it.conditionMetAt) }
}

/** One a retry would leave as it is, or, when [stops], cancel along with the messages it removes. */
data class RetryReminder(val reminder: Reminder, val stops: Boolean)

/** Agrees reminders in the chat, tells the reply what was agreed, and sends each one once. */
class ReminderDesk internal constructor(private val engine: CompanionEngine) {
    private val store get() = engine.store
    private val clock get() = engine.clock
    private val reminders get() = engine.loops.reminders

    /** Why nothing could go at [at], or null when it could. */
    fun clash(at: Long, now: Long = clock.now(), ignoring: String = ""): ReminderWhy? {
        val s = engine.settings()
        val day = engine.life.dateOf(at)
        return when {
            !s.outreach -> ReminderWhy.TEXTING_OFF
            !engine.reminderPhone().background -> ReminderWhy.BACKGROUND_OFF
            at <= now -> ReminderWhy.PASSED
            !s.reminderBypassQuietHours && engine.outreach.inQuietHours(at) -> ReminderWhy.QUIET_HOURS
            engine.outreach.sentFirstOn(day) + reminders.active().count { it.id != ignoring && engine.life.dateOf(it.at) == day } >=
                engine.outreach.dailyLimit() -> ReminderWhy.DAILY_LIMIT
            // Another day's plan isn't settled yet, so only today can clash with it.
            day == engine.life.dateOf(now) && !canText(at) -> ReminderWhy.BUSY
            else -> null
        }
    }

    private fun canText(at: Long): Boolean = runCatching { engine.life.liveState(at) }.getOrNull()
        ?.let { it.availability != Availability.ASLEEP && it.availability != Availability.BUSY_AWAY } ?: true

    /** A time the person picked for one that is set, or was never set. Says why it can't, leaving it as it was. */
    fun choose(id: String, at: Long, now: Long = clock.now()): ReminderWhy? = try {
        val r = reminders.get(id)
        when {
            r == null || !r.active && r.state != Reminder.NOT_SET -> ReminderWhy.NOT_SAVED
            r.active -> reminders.move(id, at, now)
            else -> clash(at, now) ?: prepare("", r.about).let { text ->
                if (text == null) ReminderWhy.NO_WORDS else store.transaction {
                    val plan = engine.loops.get(r.planId)?.takeIf { it.state == "open" || it.state == "muted" }
                        ?: engine.loops.add("user", r.about, "event", "", 4, r.sourceIds, now)
                    reminders.save(r.copy(planId = plan.id, text = text, at = at, usefulUntil = usefulUntil(at, plan),
                        approximate = !engine.reminderPhone().exact, zone = clock.zone().id, timeWords = "", state = Reminder.SET,
                        why = "", hold = "", checkAt = 0, closedAt = null, updatedAt = now, revision = r.revision + 1))
                    null
                }
            }
        }
    } catch (e: Exception) {
        e.rethrowIfCancellation()
        ReminderWhy.NOT_SAVED
    }

    // ---- reading a request ----

    /** The agreed ones by the number the reader sees. */
    fun refs(): Map<String, String> = reminders.active().take(8).mapIndexed { i, r -> "M${i + 1}" to r.id }.toMap()

    fun readerLines(refs: Map<String, String>, now: Long): String = refs.mapNotNull { (ref, id) ->
        reminders.get(id)?.let { r ->
            "$ref: ${r.about} | ${ReminderText.time(r.at, now, clock)}" +
                (if (r.condition.isBlank()) "" else " | only if they say ${r.condition}" + if (r.waitsForWord) "" else " (they have)") +
                if (r.hold.isBlank()) "" else " | on hold until they settle it"
        }
    }.joinToString("\n")

    /** What to add to a read, or null when neither the message nor anything agreed or asked lately has to do with one. */
    internal fun readNote(incoming: List<Message>, now: Long): String? = READ_NOTE.takeIf {
        incoming.any { ReminderWords.worthReading(it.text) } ||
            reminders.all().any { it.active || it.state == Reminder.NOT_SET && now - it.createdAt < DAY_MS }
    }

    fun parse(arr: JsonArray?): List<ReminderAsk> = arr.orEmpty().mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        fun s(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
        val act = s("do").lowercase().takeIf { it in ACTS } ?: return@mapNotNull null
        ReminderAsk(act, s("ref"), s("loop"), s("about").take(120), s("when").take(80), s("at"), s("if").take(80), s("line").take(200))
    }.take(4)

    /**
     * Carries out what they asked, each change in one save, before anything is written back to them.
     * [wereActive] are the ones agreed before this message, so one that its plan took along is answered too.
     * Returns false when something couldn't be saved.
     */
    fun apply(
        asks: List<ReminderAsk>, incoming: List<Message>, history: List<Message>, loopRefs: Map<String, String>,
        refs: Map<String, String>, wereActive: List<Reminder>, now: Long,
    ): Boolean {
        if (incoming.isEmpty()) return true
        val ids = incoming.map { it.id }
        var saved = true
        for (ask in asks) try {
            when (ask.act) {
                "set" -> set(ask, incoming, history, loopRefs, now)
                else -> settle(ask, incoming, history, refs, ids, now)
            }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            saved = false
        }
        for (before in wereActive) {
            val r = reminders.get(before.id) ?: continue
            if (r != before && ids.none { it in r.changeIds || it in r.sourceIds }) reminders.save(r.copy(changeIds = r.changeIds + ids))
        }
        return saved
    }

    private fun set(ask: ReminderAsk, incoming: List<Message>, history: List<Message>, loopRefs: Map<String, String>, now: Long) {
        val texts = incoming.map { it.text }
        val said = texts.joinToString("\n")
        if (ReminderWords.onlyTalksAbout(said)) return
        val ids = incoming.map { it.id }
        val named = loopRefs[ask.loop]?.let { engine.loops.get(it) }?.takeIf { it.state == "open" || it.state == "muted" }
        val about = ask.about.ifBlank { named?.what.orEmpty() }.trim()
        if (about.isBlank()) return
        val plan = named ?: engine.loops.open().filter { it.storyId.isBlank() }
            .maxByOrNull { Words.overlap(it.what, about) }?.takeIf { Words.overlap(it.what, about) >= 0.6 }
        val all = reminders.all()
        val refused = all.filter { it.state == Reminder.NOT_SET && now - it.createdAt < DAY_MS && Words.overlap(it.about, about) >= 0.6 }
        val sources = (refused.flatMap { it.sourceIds } + ids).distinct()
        val zone = clock.zone().id

        fun refuse(why: ReminderWhy, at: Long = 0) = store.transaction {
            refused.forEach { reminders.delete(it.id) }
            reminders.save(Reminder(reminders.newId(), plan?.id.orEmpty(), about, at = at, zone = zone, timeWords = ask.words,
                condition = ask.condition, state = Reminder.NOT_SET, why = why.name, sourceIds = sources, createdAt = now, updatedAt = now))
        }

        val answer = ReminderTime.resolve(ask.words, local(ask.at), texts, history.takeLast(4).map { it.text }, plan?.dueAt,
            incoming.last().createdAt, now, clock)
        val at = when (answer) {
            is ReminderTime.At -> answer.at
            ReminderTime.Passed -> return refuse(ReminderWhy.PASSED)
            ReminderTime.Unclear -> return refuse(ReminderWhy.TIME_UNCLEAR)
        }
        // Reading the same request twice, or repeating one already agreed, never makes a second.
        val same = all.filter { it.state != Reminder.NOT_SET && it.at == at }
        if (same.any { r -> r.sourceIds.any { it in ids } && Words.overlap(r.about, about) >= 0.6 }) return
        same.firstOrNull { it.active && (plan != null && it.planId == plan.id || Words.overlap(it.about, about) >= 0.6) }?.let {
            reminders.save(it.copy(changeIds = (it.changeIds + ids).distinct(), hold = "", updatedAt = now, revision = it.revision + 1))
            return
        }
        // One they called off only comes back if this message asks for it again.
        if (same.any { it.state == Reminder.CANCELLED && Words.overlap(it.about, about) >= 0.6 } &&
            !ReminderWords.asks(said) && ReminderTime.faces(said).isEmpty()) return
        clash(at, now)?.let { return refuse(it, at) }
        val loosely = ReminderTime.loosely.containsMatchIn(ask.words)
        val phone = engine.reminderPhone()
        if (!phone.exact && !loosely && store.get(Reminders.KEY_OFFERED) != at.toString()) {
            store.transaction { refuse(ReminderWhy.APPROXIMATE, at); store.put(Reminders.KEY_OFFERED, at.toString()) }
            return
        }
        val text = prepare(ask.line, about) ?: return refuse(ReminderWhy.NO_WORDS, at)
        store.transaction {
            refused.forEach { reminders.delete(it.id) }
            store.put(Reminders.KEY_OFFERED, null)
            val words = clock.zoned(at).format(DateTimeFormatter.ofPattern("d MMM ", Locale.ENGLISH)) + ReminderText.clock(clock.zoned(at))
            val kept = when {
                plan == null -> engine.loops.add("user", about, "event", words, 4, ids, now)
                // "Practise tonight" and "remind me at nine" is one plan, at nine.
                plan.kind == "plan_together" && !ReminderTime.hasClock(plan.dueText) &&
                    (plan.dueAt == null || engine.life.dateOf(plan.dueAt) == engine.life.dateOf(at)) ->
                    engine.loops.update(plan.id, "moved", words, null, now) ?: plan
                else -> plan
            }
            val face = clock.zoned(at).let { (it.hour % 12) * 60 + it.minute }
            val from = incoming.lastOrNull { face in ReminderTime.faces(it.text) || ReminderTime.relative(it.text) != null }
            reminders.save(Reminder(reminders.newId(), kept.id, about, text, at, usefulUntil(at, kept), zone, ask.words,
                approximate = !phone.exact || loosely, condition = ask.condition, sourceIds = sources, timeFrom = from?.id ?: 0L,
                createdAt = now, updatedAt = now))
        }
    }

    /** A reminder ahead of something is no use once that starts; otherwise it keeps for a while. */
    private fun usefulUntil(at: Long, plan: OpenLoop): Long {
        val due = plan.dueAt?.takeIf { ReminderTime.hasClock(plan.dueText) && it > at && it - at <= 3 * 3_600_000L }
        val mins = (engine.settings().reminderUsefulMinutes ?: engine.behaviour().outreach.reminderUsefulMinutes).coerceAtLeast(5)
        return due ?: (at + mins * 60_000L)
    }

    private fun settle(ask: ReminderAsk, incoming: List<Message>, history: List<Message>, refs: Map<String, String>, ids: List<Long>, now: Long) {
        val open = refs.values.mapNotNull { reminders.get(it) }.filter { it.active }
        val target = refs[ask.ref]?.let { id -> open.firstOrNull { it.id == id } } ?: open.singleOrNull()
        // With more than one they could mean, each waits for them to say which.
        val meant = target?.let(::listOf) ?: open
        when (ask.act) {
            "which" -> meant.forEach { reminders.hold(it, ReminderWhy.WHICH, now, ids) }
            "cancel" -> if (target == null) meant.forEach { reminders.hold(it, ReminderWhy.WHICH, now, ids) }
                else checkNotNull(reminders.cancel(target.id, now, ids)) { "Couldn't save the cancellation" }
            "keep" -> target?.let { reminders.keep(it.id, ids) }
            "met" -> target?.takeIf { it.waitsForWord }?.let { r ->
                // "Almost home" isn't home.
                incoming.lastOrNull { it.createdAt <= r.at && !ReminderWords.onlyNearly(it.text) }
                    ?.let { reminders.confirm(r.id, it.createdAt, ids) }
            }
            "not_met" -> target?.let { reminders.takeBackConfirm(it.id, ids) }
            "change" -> if (target == null) meant.forEach { reminders.hold(it, ReminderWhy.WHICH, now, ids) } else {
                val answer = ReminderTime.resolve(ask.words, local(ask.at), incoming.map { it.text }, history.takeLast(4).map { it.text },
                    engine.loops.get(target.planId)?.dueAt, incoming.last().createdAt, now, clock, moving = target.at)
                val why = when (answer) {
                    is ReminderTime.At -> reminders.move(target.id, answer.at, now, ids, ask.words)
                    ReminderTime.Passed -> ReminderWhy.PASSED
                    ReminderTime.Unclear -> ReminderWhy.TIME_UNCLEAR
                }
                // They don't want the old time, so it doesn't go then either.
                if (why != null) reminders.hold(target, why, now, ids)
            }
        }
    }

    private fun local(s: String): LocalDateTime? = runCatching { LocalDateTime.parse(s.trim().replace(' ', 'T')) }.getOrNull()

    // ---- the words ----

    /** One line that makes sense by itself, within their limits, or null when there is none. */
    private fun prepare(line: String, about: String): String? {
        val topic = Words.tokens(about).toSet()
        val muted = engine.loops.all().filter { it.state == "muted" }.flatMap { Words.tokens(it.what) }.toSet() - topic
        val own = line.trim().takeIf { l ->
            val said = Words.tokens(l)
            l.isNotBlank() && l.length <= 140 && '\n' !in l && l.trimEnd('.', '!', '?').none { it in ".!?" } &&
                said.any { it in topic } && said.none { it in muted } && ReminderTime.faces(l).isEmpty() && LinkPreviewer.urlsIn(l).isEmpty()
        }
        return allowed(own, about) ?: allowed("reminder: $about", about)
    }

    private fun allowed(text: String?, about: String): String? {
        val out = text?.let { engine.polishPrepared(it) }?.takeIf { it.isNotBlank() } ?: return null
        val topic = Words.tokens(about).toSet()
        if (topic.isNotEmpty() && Words.tokens(out).none { it in topic }) return null
        return out.takeIf { !engine.router.exclusions().states(it) }
    }

    /** The saved line, checked again against what they allow now; the plan's own words if it was corrected since. */
    private fun wording(r: Reminder): String? {
        val plan = engine.loops.get(r.planId)?.takeIf { !it.needsReread }?.what?.trim().orEmpty()
        val corrected = plan.isNotBlank() && Words.overlap(plan, r.about) == 0.0
        return if (corrected) allowed("reminder: $plan", plan) else allowed(r.text, r.about) ?: allowed("reminder: ${r.about}", r.about)
    }

    // ---- what the reply may say ----

    internal fun view(incoming: List<Message>, now: Long, saved: Boolean = true): ReminderView {
        val touched = reminders.forMessages(incoming.map { it.id }).distinctBy { it.id }
        val ids = touched.map { it.id }.toSet()
        return ReminderView(touched, reminders.active().filter { it.id !in ids }, incoming.any { ReminderWords.asks(it.text) }, !saved)
    }

    internal fun lines(v: ReminderView, replay: Boolean, now: Long): String = buildString {
        for (r in v.touched) append("\n" + line(r, now))
        if (v.notSaved) append("\nThe phone couldn't save what they asked about a reminder. Say it didn't work and don't promise it.")
        else if (v.asked && v.touched.isEmpty()) {
            append("\nNo reminder is saved on the phone. Don't say you'll remind them; if they asked you to, ask what time.")
        }
        if (v.touched.isNotEmpty() && replay) append("\nWording it differently changes nothing about a reminder: don't offer a new one or bring one back.")
        if (v.others.isNotEmpty()) append("\nReminders you've promised, only if they ask: " +
            v.others.take(5).joinToString("; ") { "${it.about}, ${ReminderText.time(it.at, now, clock, it.approximate)}" } + ".")
    }

    private fun line(r: Reminder, now: Long): String {
        val time = ReminderText.time(r.at, now, clock, r.approximate)
        val s = engine.settings()
        return when (r.state) {
            Reminder.SET -> when {
                r.held() == ReminderWhy.WHICH -> "It isn't clear whether they mean only the reminder about ${r.about} ($time) or the plan itself, " +
                    "so it's on hold. Ask which, in a few words."
                r.hold.isNotBlank() -> "The reminder about ${r.about} is on hold, because: ${ReminderText.because(r.held()!!, s)} Ask what time they want. Don't promise the old one."
                r.waitsForWord -> "Saved: you'll remind them about ${r.about} $time, but only if they tell you ${r.condition} by then. Make sure they know to tell you."
                else -> "Saved: you'll text them $time about ${r.about}. If you say so, name that time and no other."
            }
            Reminder.CANCELLED -> "The reminder about ${r.about} is cancelled" +
                (if (reminders.planOpen(r.planId)) ", but the plan itself still stands." else ", and so is the plan.") + " Don't promise it again."
            Reminder.SENT -> "You already sent the reminder about ${r.about}, ${ReminderText.time(r.sentAt ?: r.at, now, clock)}."
            Reminder.NOT_SET -> "They want a reminder about ${r.about}, but it is NOT set and you can't promise it yet. " + when (r.reason()) {
                ReminderWhy.TIME_UNCLEAR -> "The day or time isn't clear: ask which."
                ReminderWhy.APPROXIMATE -> "Your phone only manages roughly: ask if around ${ReminderText.clock(clock.zoned(r.at))} is all right."
                ReminderWhy.TEXTING_OFF -> "They've turned off you texting first. They'd need to turn it on under Settings, Messages they start."
                ReminderWhy.BACKGROUND_OFF -> "Background work is off in Settings, so nothing can reach them while the app is closed. They'd need to turn it on."
                null -> "Ask for another time."
                else -> "${ReminderText.because(r.reason()!!, s)} Tell them, and ask if another time works."
            }
            else -> "The reminder about ${r.about} (${ReminderText.time(r.at, now, clock)}) didn't go out in time. Don't say you sent it."
        }
    }

    /** What is wrong with a reply that promises something the phone hasn't agreed to, or another time; null when nothing is. */
    internal fun problem(bubbles: List<String>, v: ReminderView): String? {
        if (!v.asked && v.touched.isEmpty() && !v.notSaved) return null
        val set = v.touched.filter { it.active && it.hold.isBlank() }
        if (set.isEmpty()) {
            if (v.touched.any { it.state == Reminder.SENT }) return null
            val refused = v.notSaved || v.touched.isEmpty() || v.touched.any { it.state == Reminder.NOT_SET || it.hold.isNotBlank() }
            val agrees = refused && bubbles.any(ReminderWords::plainYes) && bubbles.none { '?' in it }
            return if (agrees || bubbles.any(ReminderWords::promises)) "it promises a reminder that isn't set" else null
        }
        val right = (set + v.others).map { clock.zoned(it.at).let { t -> (t.hour % 12) * 60 + t.minute } }.toSet()
        val named = bubbles.flatMap(ReminderWords::mentions).flatMap { b -> SpokenTimes.find(b).filter { !it.loose }.map { it.minute } }
        return if (named.any { it !in right }) "it names the wrong time for the reminder" else null
    }

    /** What is certainly true, for when a reply keeps getting it wrong. */
    internal fun plain(v: ReminderView, now: Long): String {
        val r = v.touched.lastOrNull()
        return when {
            v.notSaved -> "that didn't save, can you ask me again?"
            r == null -> "what time should i remind you?"
            r.active && r.held() == ReminderWhy.WHICH -> "just the reminder, or the plan too?"
            r.active && r.hold.isNotBlank() -> "what time should i remind you instead?"
            r.active -> "ok, ${ReminderText.time(r.at, now, clock, r.approximate)}"
            r.state == Reminder.CANCELLED -> "ok, no reminder"
            r.reason() == ReminderWhy.TIME_UNCLEAR -> "what time should i remind you?"
            r.reason() == ReminderWhy.APPROXIMATE -> "is around ${ReminderText.clock(clock.zoned(r.at))} ok?"
            r.reason() == ReminderWhy.TEXTING_OFF -> "i can't text you first right now, that's off in your settings"
            r.reason() == ReminderWhy.BACKGROUND_OFF -> "i can't reach you with the app closed, background work is off in your settings"
            else -> "i can't do that time, would another work?"
        }
    }

    /** Whether something settled or withdrew a reminder while the reply about it was being written. */
    internal fun overtaken(v: ReminderView, incoming: List<Message>, now: Long): Boolean {
        if (v.touched.isEmpty()) return false
        if (view(incoming, now).state != v.state) return true
        val last = incoming.maxOfOrNull { it.id } ?: return false
        return v.touched.any { it.active } && store.messagesAfter(last).any { it.role == Role.USER && ReminderWords.touches(it.text) }
    }

    // ---- sending ----

    private sealed interface Gate
    private data object Go : Gate
    private data class Wait(val until: Long, val why: ReminderWhy) : Gate
    private data class Stop(val state: String, val why: ReminderWhy?) : Gate

    private fun gate(r: Reminder, now: Long): Gate {
        fun minutes(n: Int) = now + n * 60_000L
        if (!reminders.planOpen(r.planId)) return Stop(Reminder.CANCELLED, ReminderWhy.PLAN_CLOSED)
        if (!engine.settings().outreach) return Stop(Reminder.CANCELLED, ReminderWhy.TEXTING_OFF)
        if (engine.router.exclusions().states("${r.about}\n${r.text}\n${r.about} ${r.timeWords}")) return Stop(Reminder.CANCELLED, ReminderWhy.FORGOTTEN)
        val lastAnswered = store.get(CompanionEngine.KEY_LAST_ANSWERED)?.toLongOrNull() ?: 0L
        val unread = store.messagesAfter(lastAnswered).filter { it.role == Role.USER && it.id !in r.sourceIds && it.id !in r.changeIds }
        val over = now >= r.usefulUntil
        // They may be taking back what it waited for.
        if (!over && r.condition.isNotBlank() && !r.waitsForWord && unread.isNotEmpty()) return Wait(minutes(2), ReminderWhy.LIVE_CHAT)
        if (r.waitsForWord) {
            return if (!over && unread.any { it.createdAt <= r.at }) Wait(minutes(2), ReminderWhy.LIVE_CHAT) else Stop(Reminder.LAPSED, null)
        }
        if (over) return Stop(Reminder.MISSED, r.held() ?: r.reason() ?: ReminderWhy.TOO_LATE)
        if (r.hold.isNotBlank()) return Wait(r.usefulUntil, r.held() ?: ReminderWhy.WHICH)
        if (reminders.couldNotSaveCancel(r.id)) return Wait(minutes(5), ReminderWhy.YOU_CANCELLED)
        // A message nobody has read yet may be calling it off.
        if (unread.any { ReminderWords.touches(it.text) }) return Wait(minutes(2), ReminderWhy.LIVE_CHAT)
        if (!engine.settings().reminderBypassQuietHours && engine.outreach.inQuietHours(now)) {
            return Wait(engine.outreach.quietEndsAfter(now), ReminderWhy.QUIET_HOURS)
        }
        if (engine.outreach.sentFirstOn(engine.life.dateOf(now)) >= engine.outreach.dailyLimit()) return Wait(r.usefulUntil, ReminderWhy.DAILY_LIMIT)
        if (engine.outreach.paused()) return Wait(minutes(10), ReminderWhy.NO_REPLY_YET)
        if (!canText(now)) return Wait(minutes(10), ReminderWhy.BUSY)
        val recent = store.recentMessages(30).filter { it.kind != Message.KIND_NOTICE }
        if (recent.any { it.kind == Message.KIND_CRISIS && now - it.createdAt < 3 * 3_600_000L }) return Wait(minutes(15), ReminderWhy.LIVE_CHAT)
        // It waits for a pause in the chat, but not until it is no use.
        val talked = recent.filter { it.kind != Message.KIND_OPENING }.maxOfOrNull { it.deliverAt }
        if (talked != null && now - talked < PAUSE_MS && r.usefulUntil - now > LAST_CHANCE_MS) {
            return Wait((maxOf(talked, now - PAUSE_MS) + PAUSE_MS).coerceAtMost(r.usefulUntil - LAST_CHANCE_MS), ReminderWhy.LIVE_CHAT)
        }
        return Go
    }

    /**
     * Alarm entry point: if [reminderId] + [expectedRevision] identify a reminder that has been
     * superseded or moved to a newer revision, skip ONLY that stale reminder — never block other
     * due reminders or openings!
     */
    internal fun deliverForAlarm(reminderId: String?, expectedRevision: Int?, now: Long): List<Message> {
        val skipIds = if (reminderId != null && expectedRevision != null) {
            val r = reminders.get(reminderId)
            if (r != null && (!r.active || r.revision != expectedRevision || r.supersededBy.isNotBlank())) {
                setOf(reminderId)
            } else emptySet()
        } else emptySet()
        return deliverDue(now, skipIds)
    }

    /**
     * Sends what is due, checking everything again in the same save that puts it in the chat, so a second wake finds
     * it done. After the phone was off at most one goes, the one that stops being useful first.
     */
    internal fun deliverDue(now: Long, skipIds: Set<String> = emptySet()): List<Message> {
        reminders.prune(now)
        val lateMs = engine.behaviour().outreach.catchUpLateMinutes * 60_000L
        val sent = mutableListOf<Message>()
        for (due in reminders.active().filter { it.id !in skipIds && reminders.wake(it) <= now }.sortedBy { it.usefulUntil }) {
            store.transaction {
                val r = reminders.get(due.id)?.takeIf { it.active } ?: return@transaction null
                when (val g = gate(r, now)) {
                    is Stop -> { reminders.close(r, g.state, g.why, now); null }
                    is Wait -> {
                        val until = g.until.coerceAtLeast(now + 60_000L).coerceAtMost(r.usefulUntil)
                        reminders.save(r.copy(checkAt = until, why = g.why.name, updatedAt = now)); null
                    }
                    Go -> if (sent.isNotEmpty() && r.checkAt == 0L && now - r.at > lateMs) {
                        reminders.close(r, Reminder.MISSED, ReminderWhy.TOO_LATE, now); null
                    } else send(r, now, now + sent.size)
                }
            }?.let {
                sent += it
                engine.indexCommittedMessage(it)
            }
        }
        return sent
    }

    private fun send(r: Reminder, now: Long, exchangeId: Long): Message? {
        val text = wording(r)?.let { engine.sanitizeOutgoing(listOf(it)).firstOrNull() } ?: run {
            reminders.save(r.copy(checkAt = r.usefulUntil, why = ReminderWhy.NO_WORDS.name, updatedAt = now,
                revision = r.revision + 1))
            return null
        }
        // No typing first: the message counts from the moment it can be read.
        val m = engine.stampMessage(Message(role = Role.COMPANION, text = text, createdAt = now, deliverAt = now, kind = Message.KIND_OPENING, exchangeId = exchangeId))
        val saved = m.copy(id = store.addMessage(m))
        store.put(Outreach.KEY_WHY + exchangeId, ReminderText.whyFirst(r))
        reminders.save(r.copy(state = Reminder.SENT, why = "", sentAt = now, closedAt = now, updatedAt = now, messageId = saved.id, revision = r.revision + 1))
        return saved
    }

    companion object {
        private const val DAY_MS = 86_400_000L
        private const val PAUSE_MS = 5 * 60_000L
        private const val LAST_CHANCE_MS = 2 * 60_000L
        private val ACTS = setOf("set", "change", "cancel", "which", "keep", "met", "not_met")

        /** Asks the reader for a list of [ReminderAsk]. */
        const val READ_NOTE = "Also include reminders: what they now ask about being texted or reminded at a time, usually an empty list. " +
            "Only their own request counts, or their yes to a question about one; not \"I'll remind you\", a quote, a maybe, or asking about an old one. " +
            "Each: {\"do\":\"set|change|cancel|which|keep|met|not_met\", \"ref\":\"M1\" for an agreed one, \"loop\":\"L2\" if it's about an open thing, " +
            "\"about\":\"a few words\", \"when\":\"the time in their exact words\", \"at\":\"YYYY-MM-DDTHH:MM\", \"if\":\"what they must say first, like you're home, or empty\", " +
            "\"line\":\"for set, one short text to send then, no time in it\"}. " +
            "cancel is for the reminder alone and leaves its plan open; calling off the plan itself goes in loop_updates. " +
            "which: you can't tell which of the two they mean, or which reminder. met: they say what an agreed one waits for has happened; on the way isn't met. not_met: they take that back."
    }
}
