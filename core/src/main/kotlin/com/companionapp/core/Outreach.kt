package com.companionapp.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** Something said in conversation that it may come back to, with the day it would naturally ask. */
@Serializable
data class ChatThread(
    val id: String,
    val topic: String,
    val about: String = "you",
    val openedOn: String,
    val followUpOn: String? = null,
    val open: Boolean = true,
    val updatedAt: Long = 0,
)

/** One thing it could bring up, from the idea pass, before code scores it. */
@Serializable
data class OutreachIdea(
    /** followup, its_news, share, callback, affection */
    val kind: String,
    val topic: String,
    val why: String,
    val matters: Int,
    val timely: Double,
    val bestAt: String,
    val staleAfter: String,
    val tone: String = "light",
    val thread: String? = null,
    val again: Boolean = false,
)

/** A message it means to send first: written ahead, delivered by alarm, dropped by code if it goes stale. */
@Serializable
data class Opening(
    val id: String,
    val date: String,
    val sendAt: Long,
    val staleAt: Long,
    val kind: String,
    val topic: String,
    val why: String,
    val bubbles: List<String>,
    val score: Double,
    val createdAt: Long,
    /** pending, sent or dropped */
    val status: String = "pending",
    val note: String = "",
    val sentAt: Long? = null,
    val messageIds: List<Long> = emptyList(),
    /** The loop id this opening came from, when it came from one. */
    val thread: String? = null,
    val followUpId: String? = null,
)

@Serializable
data class OutreachWeights(
    val matters: Double = 0.35,
    val timely: Double = 0.25,
    val fresh: Double = 0.15,
    val balance: Double = 0.15,
    val fit: Double = 0.10,
)

@Serializable
data class OutreachConfig(
    val perDay: Int = 3,
    val minGapMinutes: Int = 90,
    val pauseAfterUnanswered: Int = 2,
    /** Don't open a new conversation if you two texted within this many minutes. */
    val deferIfChattingMinutes: Int = 25,
    val deferMinutes: Int = 45,
    /** An alarm this late means the phone was off or asleep: send one catch-up at most. */
    val catchUpLateMinutes: Int = 30,
    val weights: OutreachWeights = OutreachWeights(),
    val minScore: Double = 0.42,
    /** A rarely card plans openings on about this share of days, drawn once per day. */
    val rareDayChance: Double = 0.4,
    /** A rarely card only plans things this much stronger than the usual bar. */
    val rarelyRaiseMinScore: Double = 0.15,
    /** An often card plans things this much weaker than the usual bar. */
    val oftenLowerMinScore: Double = 0.1,
    val ideasMax: Int = 8,
    val freshnessDays: Int = 3,
    val middayAt: String = "13:00",
    /** Bounds on the day, on top of your quiet hours and its own sleep. */
    val earliest: String = "08:00",
    val latest: String = "22:45",
    val slotMinutes: Int = 15,
    val jitterMinutes: Int = 7,
    /** Topic overlap with something said since a draft was written that makes it redundant. */
    val coveredOverlap: Double = 0.5,
    val memoriesInPrompt: Int = 14,
    val transcriptMessages: Int = 40,
    /** How long a reminder they asked for stays useful after its time, when nothing else says. */
    val reminderUsefulMinutes: Int = 60,
    val frictionMode: String = "pause_affectionate",
    val semanticCoveredThreshold: Double = 0.62,
    val kindsEnabled: Set<String> = setOf("followup", "its_news", "share", "callback", "affection", "picture"),
)

data class OutreachReport(val planned: Int, val note: String)
data class DeliveryReport(val sent: List<Message>, val dropped: List<Opening>, val nextAt: Long?)

internal fun expiredOpenings(openings: List<Opening>, now: Long, config: OutreachConfig,
                             pauseAfterUnanswered: Int? = null): List<Opening> {
    // The prompt can look further back than the normal retention window. The balance and
    // same-day quota rules are already inside that window.
    val cutoff = now - maxOf(60, config.freshnessDays) * 86_400_000L
    // The pause never expires on its own, and delivery also needs the latest send for its gap.
    val lastSentIds = openings.asSequence().filter { it.status == "sent" }
        .sortedByDescending { it.sentAt ?: 0L }
        .take((pauseAfterUnanswered ?: config.pauseAfterUnanswered).coerceAtLeast(1))
        .map { it.id }.toSet()
    return openings.filter {
        (it.status == "sent" || it.status == "dropped") && it.id !in lastSentIds &&
            (it.sentAt ?: maxOf(it.sendAt, it.createdAt)) < cutoff
    }
}

/**
 * Writing first, as in the design doc: a daily review keeps the thread tracker's follow-up dates,
 * an idea pass lists what it could bring up, code scores and places the best into its day, and
 * one call writes them ahead in its voice. Delivery is by alarm, and code drops anything stale.
 */
class Outreach(private val engine: CompanionEngine, private val rnd: Random = Random.Default) {
    private val store get() = engine.store
    private val clock get() = engine.clock
    private val life get() = engine.life
    private fun cfg() = engine.behaviour().outreach
    private fun kindsEnabled(): Set<String> = engine.settings().outreachKindsEnabled ?: cfg().kindsEnabled
    private fun kindAllowed(kind: String): Boolean {
        val enabled = kindsEnabled()
        if (kind in enabled) return true
        // Labels outside the configurable kind set (legacy records) stay allowed with default settings.
        return engine.settings().outreachKindsEnabled == null && kind !in STANDARD_KINDS && kind !in cfg().kindsEnabled
    }
    private val mutex = Mutex()

    // ---- records ----

    private fun <T> all(kind: String, s: KSerializer<T>): List<T> =
        store.records(kind).mapNotNull { runCatching { lenientJson.decodeFromString(s, it.second) }.getOrNull() }

    fun threads(): List<ChatThread> = all(K_THREAD, ChatThread.serializer())
    fun saveThread(t: ChatThread) = store.putRecord(K_THREAD, t.id, lenientJson.encodeToString(ChatThread.serializer(), t))

    /** One-time move of the old thread tracker into open loops; then the thread records are gone. */
    fun migrateThreads(now: Long) {
        if (store.get(KEY_MIGRATED) == "1") return
        threads().filter { it.open }.forEach { t ->
            engine.loops.add(if (t.about == "it") "companion" else "user", t.topic, "event", t.followUpOn ?: "", 3, emptyList(), now)
        }
        threads().forEach { store.putRecord(K_THREAD, it.id, null) }
        store.put(KEY_MIGRATED, "1")
    }
    fun openings(): List<Opening> = all(K_OPENING, Opening.serializer()).sortedBy { it.sendAt }
    fun saveOpening(o: Opening) = store.putRecord(K_OPENING, o.id, lenientJson.encodeToString(Opening.serializer(), o))
    fun pending() = openings().filter { it.status == "pending" }
    fun nextAt(): Long? = listOfNotNull(pending().minOfOrNull { it.sendAt }, engine.reminders.nextAt()).minOrNull()

    private fun toggleVersion(): Long = store.get(KEY_TOGGLE_VERSION)?.toLongOrNull() ?: 0L

    /** Saves the settings. Turning texting first off withdraws everything waiting (including mid-typing openings), and turning it on starts fresh. */
    fun saveSettings(s: UserSettings) = store.transaction {
        val now = clock.now()
        store.put(CompanionEngine.KEY_SETTINGS, lenientJson.encodeToString(UserSettings.serializer(), s))
        if (!s.outreach) {
            store.put(KEY_TOGGLE_VERSION, (toggleVersion() + 1).toString())
            pending().forEach { saveOpening(it.copy(status = "dropped", note = "writing first is off")) }
            store.messagesBetween(now, Long.MAX_VALUE)
                .filter { it.role == Role.COMPANION && it.kind == Message.KIND_OPENING && it.deliverAt > now && it.deletedAt == null }
                .forEach { store.deleteMessage(it.id, now) }
            engine.reminders.withdrawAll(now)
        }
    }

    private fun pruneOpenings(now: Long) {
        expiredOpenings(openings(), now, cfg(), engine.settings().outreachPauseAfterUnanswered)
            .forEach { store.putRecord(K_OPENING, it.id, null) }
    }

    /** Why it wrote first, for the long-press view. */
    fun whyFor(exchangeId: Long?): String? = exchangeId?.let { store.get("$KEY_WHY$it") }

    // ---- openings follow their loop (round 4, A6) ----

    /** Whole-word day replacement, keeping the original capitalisation ("Monday" -> "Tuesday", "mon" -> "tue"). */
    private fun retitleDay(text: String, from: LocalDate, to: LocalDate): String {
        if (from == to) return text
        val fromFull = from.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        val toFull = to.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        var out = text
        fun swap(src: String, dst: String) {
            out = Regex("\\b" + Regex.escape(src) + "\\b", RegexOption.IGNORE_CASE).replace(out) { m ->
                val v = m.value
                when {
                    v == v.uppercase(Locale.ROOT) -> dst.uppercase(Locale.ROOT)
                    v.first().isUpperCase() -> dst.replaceFirstChar { it.uppercaseChar() }
                    else -> dst.lowercase(Locale.ROOT)
                }
            }
        }
        swap(fromFull, toFull)
        swap(fromFull.take(3), toFull.take(3))
        return out
    }

    /**
     * Round 4, A6: a written-ahead opening that came from a loop follows that loop. When the loop's date
     * moves, the opening moves to the same local time on the new date, is retitled from the old weekday to
     * the new one, and points at the loop's rescheduled follow-up. When the loop is closed, cancelled or
     * muted, its pending opening is dropped so a reminder can never revive a closed loop. Returns what
     * happened to the linked pending openings; openings already sent are never touched.
     */
    fun onLoopChanged(before: OpenLoop, after: OpenLoop, now: Long = clock.now()): List<Opening> {
        val linked = pending().filter { it.thread == after.id }
        if (linked.isEmpty()) return emptyList()
        val out = mutableListOf<Opening>()
        fun drop(o: Opening): Opening = o.copy(status = "dropped", note = "the plan changed: ${after.what}")
            .also { saveOpening(it); out += it }
        if (after.state != "open") return linked.map(::drop)
        val oldDate = before.dueAt?.let { life.dateOf(it) }
        val dueDate = after.dueAt?.let { life.dateOf(it) } ?: return linked.map(::drop)
        for (o in linked) {
            // An evening opening stays after the event; a morning one stays before it.
            val afterEvent = before.dueAt?.let { o.sendAt >= it } ?: true
            val open = after.followUps.filter { !it.done }
            val follow = (if (afterEvent) open.filter { it.kind == "after" } else open).minByOrNull { it.at }
                ?: open.minByOrNull { it.at } ?: after.followUps.firstOrNull()
            val localAt = clock.at(dueDate, clock.zoned(o.sendAt).toLocalTime())
            val at = if (afterEvent && follow != null) maxOf(localAt, follow.at) else localAt
            val stale = at + (o.staleAt - o.sendAt).coerceAtLeast(30 * 60_000L)
            if (follow == null || at <= now || at >= stale) { drop(o); continue }
            val from = oldDate ?: dueDate
            val moved = o.copy(
                date = dueDate.toString(), sendAt = at, staleAt = stale,
                topic = retitleDay(o.topic, from, dueDate),
                why = retitleDay(o.why, from, dueDate),
                bubbles = o.bubbles.map { retitleDay(it, from, dueDate) },
                followUpId = follow.id,
                // Rewritten at the moment of the correction: only messages after it count as covering the new draft.
                createdAt = now + 1,
            )
            saveOpening(moved)
            out += moved
        }
        return out
    }

    // ---- rules shared by planning and delivery ----

    private fun hm(t: String): LocalTime? = runCatching { LocalTime.parse(t.trim().padStart(5, '0')) }.getOrNull()

    fun inQuietHours(at: Long): Boolean {
        val s = engine.settings()
        val start = hm(s.quietStart) ?: return false
        val end = hm(s.quietEnd) ?: return false
        val t = clock.zoned(at).toLocalTime()
        return if (start <= end) t >= start && t < end else t >= start || t < end
    }

    /** When your quiet hours end next, after [at]. */
    internal fun quietEndsAfter(at: Long): Long {
        val end = hm(engine.settings().quietEnd) ?: return at
        val d = clock.zoned(at).toLocalDate()
        val today = clock.at(d, end)
        return if (today > at) today else clock.at(d.plusDays(1), end)
    }

    internal fun dailyLimit() = perDay()
    private fun perDay() = engine.settings().openingsPerDay ?: cfg().perDay

    /** How often it texts first: rarely, sometimes or often. */
    private fun textsFirst() = engine.character().textsFirst.trim().lowercase()

    /** The bar a scored idea has to clear: rarely raises it, often lowers it, sometimes leaves it as it is. */
    private fun minScore(): Double {
        val c = cfg()
        return when (textsFirst()) {
            "rarely" -> c.minScore + c.rarelyRaiseMinScore
            "often" -> c.minScore - c.oftenLowerMinScore
            else -> c.minScore
        }
    }

    /**
     * Whether a rarely card plans anything today: about two days in five, drawn once and kept by date so a
     * midday replan gets the same answer.
     */
    private fun rarelyDayAllowed(d: LocalDate): Boolean {
        val key = d.toString()
        store.record(K_RARE_DAY, key)?.let { return it == "1" }
        val chance = (engine.settings().outreachRareDayChance ?: cfg().rareDayChance).coerceIn(0.0, 1.0)
        val ok = rnd.nextDouble() < chance
        store.putRecord(K_RARE_DAY, key, if (ok) "1" else "0")
        return ok
    }

    private fun sentOn(d: LocalDate) = openings().filter { it.status == "sent" && it.sentAt != null && life.dateOf(it.sentAt) == d }

    private fun remindersSent() = engine.reminders.all().mapNotNull { it.sentAt }

    /** Everything it sent first that day, reminders they asked for included. */
    internal fun sentFirstOn(d: LocalDate): Int = sentOn(d).size + remindersSent().count { life.dateOf(it) == d }

    /** Reminders still to come that day: their room in the daily limit isn't given to anything else. */
    private fun promisedOn(d: LocalDate): Int = engine.reminders.active().count { life.dateOf(it.at) == d }

    private fun lastUserMessageAt(since: Long): Long? = store.messagesBetween(since, Long.MAX_VALUE).asSequence()
        .filter { it.role == Role.USER }.maxOfOrNull { it.createdAt }

    /** Two openings in a row with no reply: it waits for you. */
    fun paused(): Boolean {
        val threshold = engine.settings().outreachPauseAfterUnanswered ?: cfg().pauseAfterUnanswered
        if (threshold <= 0) return true
        val cutoff = openings().asSequence().filter { it.status == "sent" }.map { it.sentAt ?: 0L }
            .sortedDescending().drop(threshold - 1).firstOrNull() ?: return false
        // A reply before the oldest opening in this streak cannot break it.
        return cutoff > (lastUserMessageAt(cutoff) ?: Long.MIN_VALUE)
    }

    private fun recentlyChatting(now: Long): Boolean {
        val window = cfg().deferIfChattingMinutes * 60_000L
        val recent = store.recentMessages(30).filter { it.kind != Message.KIND_NOTICE }
        val lastUser = recent.lastOrNull { it.role == Role.USER }?.createdAt
        val lastCompanion = recent.lastOrNull { it.role == Role.COMPANION && it.kind != Message.KIND_OPENING }?.deliverAt
        return (lastUser != null && now - lastUser < window) ||
            (lastCompanion != null && (lastCompanion > now || now - lastCompanion < window)) ||
            engine.dueAt() != null
    }

    private fun stateAllows(at: Long): Boolean {
        val s = runCatching { life.liveState(at) }.getOrNull() ?: return true
        return s.availability == Availability.FREE || s.availability == Availability.BUSY_NEARBY
    }

    // ---- planning ----

    fun plannedToday(now: Long = clock.now()) = store.get(KEY_PLANNED) == life.dateOf(now).toString()

    /** The nightly run plans the whole day; the midday run redoes what's left of it if you've talked since. */
    suspend fun plan(midday: Boolean = false): OutreachReport = mutex.withLock {
        val now = clock.now()
        val d = life.dateOf(now)
        val s = engine.settings()
        if (midday) {
            val since = store.get(KEY_PLANNED_AT)?.toLongOrNull() ?: 0L
            if (store.recentMessages(40).none { it.role == Role.USER && it.createdAt > since }) {
                pruneOpenings(now)
                return@withLock OutreachReport(0, "nothing new since the morning")
            }
        }
        // Keep the previous drafts until the replacement pass has succeeded.
        val (replaced, kept) = pending().partition { life.dateOf(it.sendAt) != d || (midday && it.sendAt > now + 30 * 60_000L) }
        fun complete(n: Int, note: String): OutreachReport {
            replaced.forEach {
                saveOpening(it.copy(status = "dropped", note = if (midday) "replanned at midday" else "not sent that day"))
            }
            pruneOpenings(now)
            store.put(KEY_PLANNED, d.toString())
            store.put(KEY_PLANNED_AT, now.toString())
            return OutreachReport(n, note)
        }
        if (!s.outreach) return@withLock complete(0, "writing first is off")
        if (!engine.hasCharacter()) return@withLock complete(0, "no character yet")
        if (paused()) return@withLock complete(0, "waiting for you to reply to its last two")
        val planned = sentOn(d).size + kept.size
        val left = perDay() - sentFirstOn(d) - kept.size - promisedOn(d)
        if (left <= 0) return@withLock complete(0, "already has today's planned")
        // A rarely card plans at most one opening, and only on about two days in five.
        val slots = if (textsFirst() == "rarely") {
            if (!rarelyDayAllowed(d)) return@withLock complete(0, "not a day it texts first")
            (1 - planned).coerceAtLeast(0)
        } else left
        if (slots <= 0) return@withLock complete(0, "already has today's planned")

        val toggleAtStart = toggleVersion()
        val (ideas, threads, checks) = collectIdeas(now, d)
        val chosen = capPictures(choose(ideas, now, d, slots, kept), pictureSlotsLeft(d))
        if (toggleVersion() != toggleAtStart || !engine.settings().outreach) {
            return@withLock OutreachReport(0, "writing first changed while planning")
        }
        if (chosen.isEmpty()) {
            applyThreads(threads, d, now)
            return@withLock complete(0, "nothing worth saying first today")
        }
        val drafts = write(chosen, now)
        if (toggleVersion() != toggleAtStart || !engine.settings().outreach) {
            return@withLock OutreachReport(0, "writing first changed while planning")
        }
        var n = 0
        chosen.forEachIndexed { i, (idea, at, stale, score) ->
            val bubbles = drafts.getOrNull(i).orEmpty()
            if (bubbles.isEmpty()) return@forEachIndexed
            saveOpening(Opening(life.records.newId("o"), d.toString(), at, stale, idea.kind, idea.topic, idea.why,
                bubbles, score, now, thread = idea.thread, followUpId = idea.thread?.let { checks[it]?.id }))
            n++
        }
        applyThreads(threads, d, now)
        complete(n, "planned $n")
    }

    private fun recentLines(now: Long): String {
        val msgs = store.messagesBetween(now - 36 * 3_600_000L, now + 1)
            .filter { it.kind != Message.KIND_NOTICE && it.kind != Message.KIND_CRISIS && it.visibleAt(now) }
            .takeLast(cfg().transcriptMessages)
        return engine.transcript(engine.character(), msgs.map { it.copy(text = it.text.take(220)) })
    }

    private fun memoryLines(now: Long, d: LocalDate): String {
        val from = clock.at(d.minusDays(1), LocalTime.MIDNIGHT)
        val to = clock.at(d.plusDays(4), LocalTime.MIDNIGHT)
        val recent = now - 4 * 86_400_000L
        val ms = store.memories().filter {
            (it.eventAt != null && it.eventAt in from until to) ||
                (it.kind in setOf(Memory.KIND_PLAN, Memory.KIND_PROMISE, Memory.KIND_EVENT) && it.updatedAt > recent) ||
                (it.kind == Memory.KIND_SHARED)
        }.sortedWith(compareByDescending<Memory> { it.eventAt != null && it.eventAt in from until to }.thenByDescending { it.importance })
            .take(cfg().memoriesInPrompt)
        val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
        return ms.joinToString("\n") { m ->
            "- (${m.kind}${if (m.isGuess) ", your guess" else ""}) ${m.text}" + (m.eventAt?.let { " [on ${clock.zoned(it).format(dayFmt)}]" } ?: "")
        }.ifBlank { "(nothing dated or pressing)" }
    }

    private fun recentOpeningsLines(now: Long): String {
        val since = now - cfg().freshnessDays * 86_400_000L
        val recent = openings().filter { it.status == "sent" && it.sentAt != null && it.sentAt > since }
        val first = recent.minOfOrNull { it.sentAt!! } ?: return "(none)"
        val lastUser = lastUserMessageAt(first) ?: Long.MIN_VALUE
        return recent.joinToString("\n") { o ->
            val sentAt = o.sentAt!!
            "- ${engine.formatTime(sentAt)}: ${o.topic} (${if (sentAt > lastUser) "no reply yet" else "they replied"})"
        }
    }

    suspend fun ideaPass(now: Long, d: LocalDate): List<OutreachIdea> {
        val (ideas, threads) = collectIdeas(now, d)
        applyThreads(threads, d, now)
        return ideas
    }

    private suspend fun collectIdeas(now: Long, d: LocalDate): Triple<List<OutreachIdea>, JsonArray, Map<String, FollowUp>> {
        migrateThreads(now)
        val card = engine.character()
        val name = engine.name(card); val user = engine.userName(card)
        val open = engine.loops.open().take(12)
        val checks = open.mapNotNull { l ->
            l.followUps.firstOrNull { !it.done && it.at in now..(now + 24 * 3_600_000L) }?.let { l.id to it }
        }.toMap()
        val sys = fill(engine.behaviour().prompt("outreach_plan_system"), mapOf("name" to name, "user" to user))
        val msg = buildString {
            appendLine("NOW: ${engine.formatTime(now)}. Planning ${d.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH))}.")
            appendLine("$user's quiet hours: ${engine.settings().quietStart} to ${engine.settings().quietEnd}.")
            appendLine()
            appendLine("WHO $name IS")
            appendLine(engine.suggestContext(card))
            appendLine()
            appendLine("$name'S DAY")
            appendLine(runCatching { life.context(max(now, clock.at(d, LocalTime.of(7, 0)))) }.getOrDefault("(no plan)"))
            appendLine()
            appendLine("THINGS $name CAME ACROSS ONLINE")
            appendLine(runCatching { engine.scout.promptLines(now) }.getOrDefault("").ifBlank { "(nothing)" })
            appendLine()
            if (engine.settings().evolution) {
                appendLine("WHAT'S YOURS TOGETHER (inside jokes, rituals)")
                appendLine(runCatching { engine.evolution.sharedLines(now) }.getOrDefault("").ifBlank { "(nothing yet)" })
                val missed = runCatching { engine.evolution.missedRituals(d) }.getOrDefault(emptyList())
                if (missed.isNotEmpty()) appendLine("Rituals that haven't happened lately (it may notice, lightly, never as a complaint): " +
                    missed.joinToString("; ") { it.text })
                appendLine()
            }
            appendLine("OPEN LOOPS (unfinished things in their life and yours)")
            appendLine(open.joinToString("\n") { l ->
                val due = l.dueText.ifBlank { "no date" }
                "- ${l.id}: ${l.owner} | ${l.what} | due $due" +
                    (checks[l.id]?.let { f -> " (check-in due ${clock.zoned(f.at).format(DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH))})" } ?: "")
            }.ifBlank { "(none)" })
            appendLine()
            appendLine("WHAT $name REMEMBERS THAT IS DATED OR RECENT")
            appendLine(memoryLines(now, d))
            appendLine()
            appendLine("THE LAST DAY AND A HALF OF CHAT")
            appendLine(recentLines(now).ifBlank { "(no messages)" })
            appendLine()
            appendLine("MESSAGES $name SENT FIRST RECENTLY")
            appendLine(recentOpeningsLines(now))
        }
        val text = engine.router.call("outreach_plan", listOf(ChatMessage("system", sys), ChatMessage("user", msg))).text
        val o = checkNotNull(extractJsonObject(text)) { "Couldn't read the outreach ideas" }
        val ideas = o.modelObjects("ideas") { str(it, "topic").isNotBlank() }
        val threads = if ("threads" in o) o.modelObjects("threads") {
            str(it, "id").isNotBlank() || str(it, "topic").isNotBlank()
        } else emptyList()
        return Triple(ideas.mapNotNull(::parseIdea).take(cfg().ideasMax), JsonArray(threads), checks)
    }

    private fun str(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()

    private fun applyThreads(arr: JsonArray?, d: LocalDate, now: Long) {
        arr?.forEach { el ->
            val t = el as? JsonObject ?: return@forEach
            val id = str(t, "id")
            val follow = str(t, "follow_up_on").takeIf { runCatching { LocalDate.parse(it) }.isSuccess }
            val close = (t["close"] as? JsonPrimitive)?.booleanOrNull == true
            if (id.isBlank()) {
                val topic = str(t, "topic")
                if (!close && topic.isNotBlank()) {
                    engine.loops.add(if (str(t, "about") == "it") "companion" else "user", topic.take(140), "event",
                        follow ?: "", 3, emptyList(), now)
                }
            } else {
                val loop = engine.loops.get(id) ?: return@forEach
                // Moving or closing the plan would take a promised reminder along, and only they can do that.
                if (engine.reminders.forPlan(loop.id).any { it.active }) return@forEach
                when {
                    close -> engine.loops.update(loop.id, "done", null, "", now)
                    follow != null -> engine.loops.update(loop.id, "moved", follow, null, now)
                }
            }
        }
    }

    fun parseIdea(o: JsonObject?): OutreachIdea? {
        if (o == null) return null
        val topic = str(o, "topic"); val why = str(o, "why")
        if (topic.isBlank()) return null
        return OutreachIdea(
            kind = str(o, "kind").lowercase().ifBlank { "followup" }, topic = topic.take(160), why = why.ifBlank { topic }.take(200),
            matters = ((o["matters"] as? JsonPrimitive)?.intOrNull ?: 3).coerceIn(0, 10),
            timely = ((o["timely"] as? JsonPrimitive)?.doubleOrNull ?: 0.5).coerceIn(0.0, 1.0),
            bestAt = str(o, "best_at"), staleAfter = str(o, "stale_after"), tone = str(o, "tone").lowercase().ifBlank { "light" },
            thread = str(o, "thread").ifBlank { null }, again = (o["again"] as? JsonPrimitive)?.booleanOrNull == true,
        )
    }

    private fun timeOn(d: LocalDate, s: String): Long? {
        val t = s.trim()
        runCatching { return clock.at(LocalDateTime.parse(t).toLocalDate(), LocalDateTime.parse(t).toLocalTime()) }
        return hm(t)?.let { clock.at(d, it) }
    }

    data class Choice(val idea: OutreachIdea, val at: Long, val staleAt: Long, val score: Double)

    /** Scores the ideas (35/25/15/15/10 by default), then places the best at moments its day allows. */
    fun choose(ideas: List<OutreachIdea>, now: Long, d: LocalDate, slots: Int): List<Choice> =
        choose(ideas, now, d, slots, pending())

    private fun choose(ideas: List<OutreachIdea>, now: Long, d: LocalDate, slots: Int, existing: List<Opening>): List<Choice> {
        val c = cfg(); val w = c.weights
        val companionRecent = store.recentMessages(300)
            .filter { it.role == Role.COMPANION && it.createdAt > now - c.freshnessDays * 86_400_000L }.map { it.text }
        val sentRecent = openings().filter { it.status == "sent" && (it.sentAt ?: 0) > now - 7 * 86_400_000L }
        val sentToday = sentOn(d)
        fun about(kind: String) = if (kind == "its_news" || kind == "share") "it" else "you"
        val earliest = engine.settings().outreachEarliest ?: c.earliest
        val latest = engine.settings().outreachLatest ?: c.latest
        val dayStart = max(now + 10 * 60_000L, clock.at(d, hm(earliest) ?: LocalTime.of(8, 0)))
        val dayEnd = clock.at(d, hm(latest) ?: LocalTime.of(22, 45))
        val taken = (sentToday.mapNotNull { it.sentAt } + existing.filter { life.dateOf(it.sendAt) == d }.map { it.sendAt }).toMutableList()
        val openLoops = engine.loops.open().take(12)
        val min = minScore()
        val chosen = mutableListOf<Choice>()
        val pool = ideas.filter { idea ->
            if (!kindAllowed(idea.kind)) return@filter false
            // Something already said first today comes back once at most, and only when it's meant as a lighter second try.
            val sameToday = sentToday.count { Words.overlap(it.topic, idea.topic) >= 0.5 }
            sameToday == 0 || (sameToday == 1 && idea.again)
        }.toMutableList()
        while (chosen.size < slots && pool.isNotEmpty()) {
            val scored = pool.map { idea ->
                val fresh = 1.0 - (companionRecent.maxOfOrNull { Words.overlap(idea.topic, it) } ?: 0.0).coerceIn(0.0, 1.0)
                val group = about(idea.kind)
                val recentSame = (sentRecent.map { about(it.kind) } + chosen.map { about(it.idea.kind) })
                val share = if (recentSame.isEmpty()) 0.0 else recentSame.count { it == group }.toDouble() / recentSame.size
                val balance = 1.0 - 0.8 * share
                val at = timeOn(d, idea.bestAt) ?: dayStart
                val f = runCatching { life.feelings(at).f }.getOrNull()
                val fit = when {
                    f == null -> 0.8
                    idea.tone == "light" && f.mood < 0.35 -> 0.4
                    idea.kind == "its_news" && f.energy < 0.3 -> 0.5
                    idea.tone == "serious" && f.stress > 0.7 -> 0.6
                    else -> 1.0
                }
                // Round 3, D6: initiative prefers a real source in code too — a find or shared link, a cast
                // member's life, or a due loop — so ties go to something with substance behind it.
                val sourceBoost = sourcePreference(idea, openLoops)
                idea to (w.matters * idea.matters / 10.0 + w.timely * idea.timely + w.fresh * fresh + w.balance * balance +
                    w.fit * fit + sourceBoost)
            }.sortedByDescending { it.second }
            val (best, score) = scored.first()
            pool.remove(best)
            if (score < min) break
            val stale = timeOn(d, best.staleAfter) ?: (dayEnd + 60 * 60_000L)
            if (stale <= now) continue
            val want = (timeOn(d, best.bestAt) ?: dayStart).coerceAtLeast(dayStart)
            val slot = findSlot(want, min(stale - 1, dayEnd), taken) ?: continue
            taken += slot
            chosen += Choice(best, slot, stale, score)
        }
        return chosen.sortedBy { it.at }
    }

    /**
     * Round 3, D6: a small code-side tie-breaker for initiative sources: a real link or find, a cast member,
     * or a due loop outranks a bare idea when everything else is equal. All delivery gates stay unchanged.
     */
    private fun sourcePreference(idea: OutreachIdea, open: List<OpenLoop>): Double {
        val raw = idea.topic + " " + idea.why
        val lowerText = raw.lowercase()
        val links = LinkPreviewer.urlsIn(raw).map(::normLink).toSet()
        val hasLink = links.isNotEmpty()
        val mentionsFind = engine.scout.finds().any { f ->
            val url = f.url.trim()
            // A blank URL never counts (F-12); links and names match as complete normalised entities.
            val urlHit = url.isNotEmpty() && (normLink(url) in links || containsEntity(lowerText, normLink(url)))
            urlHit || Words.overlap(f.topic.ifBlank { f.title }, idea.topic) >= 0.5
        }
        val cast = runCatching { life.records.people() }.getOrDefault(emptyList())
        val mentionsCast = cast.any { c ->
            val name = c.name.trim()
            name.length > 1 && containsEntity(raw, name)
        }
        val dueLoop = idea.kind == "followup" || open.any { l ->
            Words.overlap(l.what, idea.topic) >= 0.4 && l.followUps.any { !it.done }
        }
        // F-12: an idea drawn from the companion's (possibly evolved) interests has substance even without a link.
        val card = runCatching { engine.character() }.getOrNull()
        val interestEntries = card?.interestEntries.orEmpty().filter { it.searchable }
        val mentionsInterest = if (interestEntries.isNotEmpty()) {
            interestEntries.any { e ->
                val words = listOf(e.text, e.enjoys).filter { it.isNotBlank() }.joinToString(" ")
                Words.overlap(words, raw) >= 0.3
            }
        } else {
            val interests = card?.interests.orEmpty()
            interests.isNotBlank() && Words.overlap(interests, raw) >= 0.3
        }
        return when {
            hasLink || mentionsFind -> 0.16
            dueLoop || idea.kind == "followup" -> 0.14
            mentionsCast -> 0.12
            mentionsInterest -> 0.08
            else -> 0.0
        }
    }

    private fun normLink(url: String) = url.trim().trimEnd('/', '.', ',', ')').lowercase()

    /** Whole-entity match: [needle] must not sit inside a longer word ("Al" never matches "also"). */
    private fun containsEntity(haystack: String, needle: String): Boolean {
        val n = needle.trim()
        if (n.isEmpty()) return false
        return Regex("(?i)(?<![\\p{L}\\p{N}])" + Regex.escape(n) + "(?![\\p{L}\\p{N}])").containsMatchIn(haystack)
    }

    /**
     * How many picture openings may still be planned today (round 2, step B8): null when pictures are off,
     * stopped or the day's allowance is used up, so picture ideas are dropped entirely.
     */
    private fun pictureSlotsLeft(d: LocalDate): Int? {
        if (!PictureSettings.spontaneousEnabled(engine.settings(), engine.behaviour().models.images)) return null
        val maker = engine.imageMaker
        if (!maker.maySendUnasked()) return null
        val planned = openings().count {
            it.date == d.toString() && it.kind == Message.KIND_PICTURE && it.status != "dropped"
        }
        return (maker.allowanceToday() - planned).takeIf { it > 0 }
    }

    /** At most [limit] picture choices (the best scoring ones) stay; with no limit there are none at all. */
    private fun capPictures(chosen: List<Choice>, limit: Int?): List<Choice> {
        if (limit == null || limit <= 0) return chosen.filter { it.idea.kind != Message.KIND_PICTURE }
        val pictures = chosen.filter { it.idea.kind == Message.KIND_PICTURE }
        if (pictures.size <= limit) return chosen
        val keep = pictures.sortedByDescending { it.score }.take(limit).toSet()
        return chosen.filter { it.idea.kind != Message.KIND_PICTURE || it in keep }
    }

    private fun slotMillis(c: OutreachConfig): Long =
        (c.slotMinutes.takeIf { it > 0 } ?: OutreachConfig().slotMinutes) * 60_000L

    private fun findSlot(from: Long, until: Long, taken: List<Long>): Long? {
        val c = cfg()
        val gap = (engine.settings().outreachMinGapMinutes ?: c.minGapMinutes) * 60_000L
        val step = slotMillis(c)
        var t = from
        while (t <= until) {
            if (!inQuietHours(t) && stateAllows(t) && taken.none { kotlin.math.abs(it - t) < gap }) {
                val j = c.jitterMinutes * 60_000L
                val shifted = t + if (j > 0) rnd.nextLong(-j, j + 1) else 0L
                return if (shifted in from..until && !inQuietHours(shifted)) shifted else t
            }
            t += step
        }
        return null
    }

    /** One call writes every opening for the day in its voice. */
    suspend fun write(chosen: List<Choice>, now: Long): List<List<String>> {
        val card = engine.character()
        val sys = engine.voiceSystem(card)
        val list = chosen.mapIndexed { i, ch ->
            val st = runCatching { life.liveState(ch.at) }.getOrNull()
            val mood = runCatching { life.moodLine(ch.at, false) }.getOrDefault("")
            "${i + 1}. At ${engine.formatTime(ch.at)}, while ${st?.activity ?: "free"}. ${mood.ifBlank { "" }}\n" +
                "   What: ${ch.idea.topic}\n   Why now: ${ch.idea.why}\n   Tone: ${ch.idea.tone}" +
                if (ch.idea.again) "\n   This is a lighter second try at something they didn't answer earlier." else ""
        }.joinToString("\n")
        val user = fill(engine.behaviour().prompt("outreach_write"), mapOf(
            "name" to engine.name(card), "user" to engine.userName(card),
            "samples" to engine.samplesFor(card, "banter"),
            "transcript" to recentLines(now).ifBlank { "(no messages yet)" },
            "openings" to list,
            "finds" to runCatching { engine.scout.promptLines(now) }.getOrDefault("").ifBlank { "(none)" },
        ))
        val job = "outreach_write"
        val text = engine.router.call(job, listOf(ChatMessage("system", sys), ChatMessage("user", user)),
            modelOverride = engine.settings().jobModels[job] ?: engine.settings().replyModel).text
        val o = extractJsonObject(text)
        val drafts = checkNotNull((o?.get("drafts") as? JsonArray) ?: extractJsonArray(text)) {
            "Couldn't read the outreach drafts"
        }
        val byN = mutableMapOf<Int, List<String>>()
        drafts.forEachIndexed { i, el ->
            val draft = checkNotNull(el as? JsonObject) { "Invalid outreach draft" }
            val n = if ("n" in draft) checkNotNull((draft["n"] as? JsonPrimitive)?.intOrNull) { "Invalid draft number" } else i + 1
            check(n in 1..chosen.size && n !in byN) { "Unexpected outreach draft number: $n" }
            if ((draft["skip"] as? JsonPrimitive)?.booleanOrNull == true) {
                byN[n] = emptyList()
            } else {
                val bubbles = checkNotNull(draft["bubbles"] as? JsonArray) { "Missing bubbles for draft $n" }.map {
                    checkNotNull((it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim()?.takeIf { b -> b.isNotBlank() }) {
                        "Invalid bubble for draft $n"
                    }
                }
                val polished = engine.polishOpening(bubbles, card, chosen[n - 1].at)
                check(polished.isNotEmpty()) { "Blank outreach draft $n" }
                byN[n] = polished
            }
        }
        check(byN.size == chosen.size) { "Missing outreach drafts" }
        return chosen.indices.map { byN.getValue(it + 1) }
    }

    // ---- delivery ----

    /**
     * Called by the alarm. Sends at most one opening that is due and still right, drops the rest
     * that are past saving, and moves any that only need to wait. [background] sends the bubbles
     * close together, as if typed before the phone buzzed.
     */
    suspend fun deliverDue(
        background: Boolean,
        reminderId: String? = null,
        expectedRevision: Int? = null,
    ): DeliveryReport = mutex.withLock {
        val now = clock.now()
        val c = cfg()
        // What they asked for goes before anything it only wanted to say.
        val reminded = engine.reminderDesk.deliverForAlarm(reminderId, expectedRevision, now)
        val due = pending().filter { it.sendAt <= now }
        if (due.isEmpty()) {
            pruneOpenings(now)
            return@withLock DeliveryReport(reminded, emptyList(), nextAt())
        }
        val dropped = mutableListOf<Opening>()
        fun drop(o: Opening, why: String) { val x = o.copy(status = "dropped", note = why); saveOpening(x); dropped += x }

        // After the phone was off, only the newest still-good one goes, once.
        val late = now - due.last().sendAt > c.catchUpLateMinutes * 60_000L || due.size > 1
        val candidates = if (late) {
            val ok = due.filter { it.staleAt > now }
            due.filter { it !in ok.takeLast(1) }.forEach { drop(it, if (it.staleAt <= now) "went stale" else "missed while the phone was off") }
            // One message is enough after a silence, and a reminder was it.
            if (reminded.isNotEmpty()) { ok.takeLast(1).forEach { drop(it, "missed while the phone was off") }; emptyList() }
            else ok.takeLast(1)
        } else due
        var sent: List<Message> = emptyList()
        for (o in candidates) {
            val why = gate(o, now)
            if (why == null) {
                if (o.kind == Message.KIND_PICTURE) {
                    // A picture is made first; with no take to keep the opening is dropped and nothing is sent.
                    val (messages, reason) = deliverPicture(o, now, background)
                    if (messages.isNotEmpty()) sent = messages else drop(o, reason ?: "no picture could be made")
                } else sent = send(o, now, background)
                break
            }
            if (why.startsWith("wait:")) {
                val until = why.removePrefix("wait:").toLong()
                if (until < o.staleAt) saveOpening(o.copy(sendAt = until)) else drop(o, "couldn't find a moment before it went stale")
            } else drop(o, why)
        }
        pruneOpenings(now)
        DeliveryReport(reminded + sent, dropped, nextAt())
    }

    /** A message written ahead is checked against the limits in force when it goes. */
    private fun withinLimits(bubbles: List<String>): List<String> {
        val card = engine.character()
        return engine.sanitizeOutgoing(bubbles, card).filter { it.isNotBlank() }
    }

    /** Only the reminders, for when the app is opened: they are checked again, and nothing else is sent. */
    suspend fun deliverReminders(): List<Message> = mutex.withLock { engine.reminderDesk.deliverDue(clock.now()) }

    /** Paraphrased coverage from messages written after the draft, using text, tags and entities. */
    private fun coveredSemantically(o: Opening, now: Long, c: OutreachConfig): Boolean {
        val queryTokens = Words.tokens(o.topic).toSet()
        if (queryTokens.isEmpty()) return false
        val index = store.index()
        val ids = LinkedHashSet<Long>()
        runCatching { index.searchFts(o.topic, setOf(IndexItemType.MSG), 200) }.getOrDefault(emptyList())
            .forEach { ids += it.itemId }
        store.messagesBetween(o.createdAt, now + 1).forEach { ids += it.id }
        return ids.any { id ->
            val msg = store.message(id) ?: return@any false
            if (msg.createdAt < o.createdAt || !msg.visibleAt(now) || msg.kind == Message.KIND_NOTICE) return@any false
            val tags = runCatching {
                index.tagsForItem(IndexItemType.MSG, id).joinToString(" ") { it.tag.replace('_', ' ') }
            }.getOrDefault("")
            val entities = runCatching {
                index.entitiesForItem(IndexItemType.MSG, id).joinToString(" ") { it.entityId.replace('_', ' ') }
            }.getOrDefault("")
            val docTokens = Words.tokens(listOf(msg.text, tags, entities).joinToString(" ")).toSet()
            if (docTokens.isEmpty()) return@any false
            val score = queryTokens.intersect(docTokens).size.toDouble() / queryTokens.size
            score >= c.semanticCoveredThreshold
        }
    }

    /** Null when the opening can go now; "wait:<time>" when it only needs to wait; otherwise why it's dropped. */
    fun gate(o: Opening, now: Long): String? {
        val c = cfg(); val s = engine.settings()
        val d = life.dateOf(now)
        if (!s.outreach) return "writing first is off"
        if (!kindAllowed(o.kind)) return "that kind of outreach is turned off"
        if (now >= o.staleAt) return "went stale"
        if (o.kind != Message.KIND_PICTURE && o.bubbles.isNotEmpty() && withinLimits(o.bubbles).isEmpty()) return "it would break a word limit"
        if (engine.router.exclusions().states((listOf(o.topic, o.why) + o.bubbles).joinToString("\n"))) return DetailForgetting.FORGOTTEN_NOTE
        if (Interests.withdrawsOpening(engine.character(), o, engine.scout.finds())) return Interests.DROPPED_NOTE
        if (engine.life.frictionNow(now) != null) {
            val mode = engine.feelingsConfig().friction.outreachFrictionMode
            val affectionate = o.kind == "affection" || o.kind == Message.KIND_PICTURE
            when (mode) {
                "pause_all" -> return "things are still sore between you"
                "allow_gentle" -> Unit
                else -> if (affectionate) return "things are still sore between you" // default: "pause_affectionate" (Q1) — permits followup, its_news, share, callback
            }
        }
        if (paused()) return "waiting for you to reply to its last two"
        if (inQuietHours(now)) return "wait:${quietEndsAfter(now) + rnd.nextLong(5 * 60_000L)}"
        if (sentFirstOn(d) + promisedOn(d) >= perDay()) return "today's limit was reached"
        val last = (openings().filter { it.status == "sent" }.map { it.sentAt ?: 0 } + remindersSent()).maxOrNull() ?: 0L
        val minGapMinutes = s.outreachMinGapMinutes ?: c.minGapMinutes
        if (now - last < minGapMinutes * 60_000L) return "wait:${last + minGapMinutes * 60_000L}"
        // It came up anyway since the draft was written. Never from a message written before the draft.
        val since = store.messagesBetween(o.createdAt, now + 1)
            .filter { it.createdAt >= o.createdAt && it.visibleAt(now) && it.kind != Message.KIND_NOTICE }
        if (since.any { Words.overlap(o.topic, it.text) >= c.coveredOverlap }) return "it already came up"
        if (coveredSemantically(o, now, c)) return "it already came up"
        if (recentlyChatting(now)) return "wait:${now + c.deferMinutes * 60_000L}"
        if (!stateAllows(now)) {
            val step = slotMillis(c)
            val next = (1..24).map { now + it * step }.firstOrNull { stateAllows(it) && !inQuietHours(it) }
            return if (next != null) "wait:$next" else "its day got in the way"
        }
        return null
    }

    /**
     * Delivers a picture opening (round 2, step B8): makes the picture with no reference, and only when a take
     * survived adds one KIND_PICTURE message whose caption is the opening's first line, with the takes recorded
     * under the message id. Returns the messages sent and, when nothing was sent, the reason.
     */
    private suspend fun deliverPicture(opening: Opening, now: Long, background: Boolean): Pair<List<Message>, String?> {
        if (!PictureSettings.spontaneousEnabled(engine.settings(), engine.behaviour().models.images)) {
            return emptyList<Message>() to "spontaneous pictures are off"
        }
        val o = opening.copy(bubbles = withinLimits(engine.scout.guardLinks(opening.bubbles, now)))
        val madeId = "outreach_" + o.id
        val scene = engine.pictureMoments.sceneFor(now, runCatching { engine.life.liveState(now) }.getOrNull()?.activity)
        val picture = engine.pictureMoments.make(madeId, scene = scene, asked = false)
        if (picture.notTried != null || picture.usable.isEmpty()) {
            return emptyList<Message>() to (picture.notTried ?: "no picture could be made")
        }
        val takes = PictureTakes.load(store, madeId)
        if (takes.isEmpty()) return emptyList<Message>() to "no picture could be made"
        // Making it takes a while: they may have started talking or called it off since.
        val result = store.transaction {
            val stopped = if (!stillPending(o)) "called off while its picture was made" else gate(o, clock.now())
            if (stopped == null) sendPicture(o, takes, madeId, now, background) to null else {
                PictureTakes.dropMessage(store, madeId, engine.deleteImageFile)
                emptyList<Message>() to (if (stopped.startsWith("wait:")) "its moment passed while the picture was made" else stopped)
            }
        }
        result.first.forEach { engine.indexCommittedMessage(it) }
        return result
    }

    private fun stillPending(o: Opening) = pending().any { it.id == o.id }

    private fun sendPicture(o: Opening, takes: List<StoredTake>, madeId: String, now: Long, background: Boolean): List<Message> {
        val exchangeId = now
        store.put("$KEY_WHY$exchangeId", o.why)
        val caption = o.bubbles.firstOrNull() ?: ""
        val typing = if (background) 0L else engine.timing.typingMs(caption, engine.settings().wordsPerMinute)
        val deliver = if (background) now else now + typing
        val m = engine.stampMessage(Message(role = Role.COMPANION, text = caption, createdAt = now, deliverAt = deliver,
            typingMs = typing, kind = Message.KIND_PICTURE, exchangeId = exchangeId))
        val saved = m.copy(id = store.addMessage(m))
        PictureTakes.save(store, saved.id.toString(), takes)
        PictureTakes.clear(store, madeId)
        saveOpening(o.copy(status = "sent", sentAt = now, messageIds = listOf(saved.id)))
        o.bubbles.lastOrNull()?.let { life.noteMentions(o.bubbles, now) }
        if (o.thread != null && o.followUpId != null) {
            engine.loops.markDone(o.thread, o.followUpId, "opening", now)
        }
        return listOf(saved)
    }

    /** The messages and the opening's new state are saved together, so a failure can't send it twice. */
    private fun send(opening: Opening, now: Long, background: Boolean): List<Message> {
        val out = store.transaction {
            if (!stillPending(opening)) return@transaction emptyList<Message>()
            val o = opening.copy(bubbles = withinLimits(engine.scout.guardLinks(opening.bubbles, now)))
            val exchangeId = now
            store.put("$KEY_WHY$exchangeId", o.why)
            var t = now
            val sent = mutableListOf<Message>()
            o.bubbles.forEachIndexed { i, text ->
                val typing = if (background) 0L else engine.timing.typingMs(text, engine.settings().wordsPerMinute)
                val deliver = if (background) now + i * (1_500L + rnd.nextLong(2_500L)) else t + typing
                val m = engine.stampMessage(Message(role = Role.COMPANION, text = text, createdAt = now, deliverAt = deliver,
                    typingMs = typing, kind = Message.KIND_OPENING, exchangeId = exchangeId))
                sent += m.copy(id = store.addMessage(m))
                t = deliver + if (background) 0L else engine.timing.betweenBubblesMs()
            }
            saveOpening(o.copy(status = "sent", sentAt = now, messageIds = sent.map { it.id }))
            o.bubbles.lastOrNull()?.let { life.noteMentions(o.bubbles, now) }
            if (o.thread != null && o.followUpId != null) {
                engine.loops.markDone(o.thread, o.followUpId, "opening", now)
            }
            sent
        }
        out.forEach { engine.indexCommittedMessage(it) }
        return out
    }

    companion object {
        const val K_THREAD = "thread"
        const val K_OPENING = "opening"
        const val KEY_PLANNED = "outreach.planned"
        const val KEY_PLANNED_AT = "outreach.planned_at"
        const val KEY_WHY = "opening.why."
        const val KEY_LAST = "outreach.last"
        const val KEY_TOGGLE_VERSION = "outreach.toggle_version"
        const val K_RARE_DAY = "outreach.rare_day"
        const val KEY_MIGRATED = "loops.migrated"
        private val STANDARD_KINDS = setOf("followup", "its_news", "share", "callback", "affection", "picture")
    }
}
