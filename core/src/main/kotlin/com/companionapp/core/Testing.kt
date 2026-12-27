package com.companionapp.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.time.LocalTime
import kotlin.random.Random

// ---- replay: the same test conversations after every change, compared with the last run ----

@Serializable
data class ReplayLine(val from: String, val text: String)

@Serializable
data class ReplayCase(val id: String, val situation: String = "other", val history: List<ReplayLine> = emptyList(), val message: String)

@Serializable
data class TestingConfig(
    val cases: List<ReplayCase> = emptyList(),
    /** The cheap model a simulated week runs on. */
    val simModel: String = "z-ai/glm-5.3-flash",
    /** The most a simulated week may spend, in dollars. */
    val simBudgetUsd: Double = 0.15,
    /** When "you" text in a simulated day, as HH:mm; each is moved by up to an hour. */
    val simSessions: List<String> = listOf("08:30", "13:15", "21:30"),
    val simTurnsPerSession: Int = 3,
    /** Below this the replay calls a case changed. */
    val replaySameMin: Double = 0.6,
)

@Serializable
data class ReplayResult(val caseId: String, val bubbles: List<String>, val score: Double? = null, val note: String = "")

@Serializable
data class ReplayRun(
    val id: String,
    val at: Long,
    val model: String,
    val behaviourVersion: String,
    val results: List<ReplayResult>,
    /** 0..1 averaged over cases that had an earlier run to compare with. */
    val sameness: Double? = null,
    val against: String? = null,
    val summary: String = "",
    val styleNow: Map<String, Double> = emptyMap(),
    val styleBefore: Map<String, Double> = emptyMap(),
)

class ReplayRunner(private val engine: CompanionEngine) {
    private val store get() = engine.store

    /** Called before each test conversation, with "Test conversation 2 of 5" and the like. */
    var progress: (String) -> Unit = {}

    fun runs(): List<ReplayRun> = store.records(K_REPLAY).mapNotNull { runCatching { lenientJson.decodeFromString(ReplayRun.serializer(), it.second) }.getOrNull() }
        .sortedByDescending { it.at }

    /** Replays every test conversation with [model] (the reply model if null), nothing stored but the run. */
    suspend fun run(model: String? = null): ReplayRun {
        val b = engine.behaviour()
        val cases = b.testing.cases
        require(cases.isNotEmpty()) { "No test conversations in the behaviour layer" }
        val card = engine.character()
        val now = engine.clock.now()
        val useModel = model ?: engine.router.jobConfig("compose").model
        val state = engine.liveState(now)
        val results = cases.mapIndexed { index, c ->
            progress("Test conversation ${index + 1} of ${cases.size}")
            val history = c.history.mapIndexed { i, l ->
                val at = now - (c.history.size - i + 1) * 90_000L
                Message(role = if (l.from == "you") Role.USER else Role.COMPANION, text = l.text, createdAt = at)
            }
            val incoming = listOf(Message(role = Role.USER, text = c.message, createdAt = now))
            val r = try {
                val ai = engine.guardrails.aiQuestionByRule(c.message)
                val extra = if (ai) "\n" + engine.behaviour().prompt("honesty_retry") else ""
                engine.compose(card, state, history, incoming, ReadResult(situation = c.situation, sincereAiQuestion = ai), extra, useModel).bubbles
            } catch (e: CapReachedException) { throw e } catch (e: Exception) {
                e.rethrowIfCancellation()
                listOf("(failed: ${e.message})")
            }
            ReplayResult(c.id, r)
        }
        val before = runs().firstOrNull()
        var run = ReplayRun(engine.life.records.newId("rp"), now, useModel, b.version, results, styleNow = style(results))
        if (before != null) run = compare(run, before, card)
        store.putRecord(K_REPLAY, run.id, lenientJson.encodeToString(ReplayRun.serializer(), run))
        // Keep the last ten runs.
        runs().drop(10).forEach { store.putRecord(K_REPLAY, it.id, null) }
        return run
    }

    private suspend fun compare(now: ReplayRun, before: ReplayRun, card: CharacterCard): ReplayRun {
        val pairs = now.results.mapNotNull { r -> before.results.firstOrNull { it.caseId == r.caseId }?.let { r to it } }
        if (pairs.isEmpty()) return now
        val sys = fill(engine.behaviour().prompt("replay_review_system"), mapOf("name" to engine.name(card), "user" to engine.userName(card)))
        val user = buildString {
            appendLine("HOW ${engine.name(card).uppercase()} TEXTS")
            appendLine(engine.voiceSystem(card).substringAfter("HOW YOU TEXT").substringBefore("WHERE THE TWO").trim())
            appendLine()
            pairs.forEachIndexed { i, (n, o) ->
                val case = engine.behaviour().testing.cases.firstOrNull { it.id == n.caseId }
                appendLine("${i + 1}. They said: ${case?.message ?: "?"}")
                appendLine("   BEFORE: ${o.bubbles.joinToString(" / ")}")
                appendLine("   NOW: ${n.bubbles.joinToString(" / ")}")
            }
        }
        val scores = mutableMapOf<String, Pair<Double, String>>()
        var summary = ""
        runCatching { engine.router.call("replay_review", listOf(ChatMessage("system", sys), ChatMessage("user", user))).text }
            .onFailure { it.rethrowIfCancellation() }.getOrNull()?.let { extractJsonObject(it) }?.let { o ->
                summary = o["summary"].asText().take(400)
                (o["cases"] as? JsonArray)?.forEach { el ->
                    val c = el as? JsonObject ?: return@forEach
                    val i = (c["n"] as? JsonPrimitive)?.intOrNull ?: return@forEach
                    val id = pairs.getOrNull(i - 1)?.first?.caseId ?: return@forEach
                    scores[id] = ((c["same"] as? JsonPrimitive)?.doubleOrNull?.coerceIn(0.0, 1.0) ?: 0.5) to c["note"].asText().take(200)
                }
            }
        val results = now.results.map { r ->
            val s = scores[r.caseId]
            if (s != null) r.copy(score = s.first, note = s.second)
            else pairs.firstOrNull { it.first.caseId == r.caseId }?.let { (n, o) ->
                r.copy(score = Words.overlap(n.bubbles.joinToString(" "), o.bubbles.joinToString(" ")))
            } ?: r
        }
        val scored = results.mapNotNull { it.score }
        return now.copy(results = results, sameness = scored.takeIf { it.isNotEmpty() }?.average(), against = before.id,
            summary = summary, styleBefore = before.styleNow)
    }

    /** A few numbers about how replies look, to compare runs at a glance. */
    fun style(results: List<ReplayResult>): Map<String, Double> {
        val bubbles = results.flatMap { it.bubbles }.filter { !it.startsWith("(failed") }
        if (bubbles.isEmpty()) return emptyMap()
        val words = bubbles.map { it.split(Regex("\\s+")).count { w -> w.isNotBlank() } }
        val emoji = Regex("[\\x{1F300}-\\x{1FAFF}\\x{2600}-\\x{27BF}]")
        return mapOf(
            "bubbles per reply" to bubbles.size.toDouble() / results.size,
            "words per bubble" to words.average(),
            "share with emoji" to bubbles.count { emoji.containsMatchIn(it) }.toDouble() / bubbles.size,
            "share all lowercase" to bubbles.count { it == it.lowercase() }.toDouble() / bubbles.size,
            "share asking back" to results.count { r -> r.bubbles.any { it.trim().endsWith("?") } }.toDouble() / results.size,
        )
    }

    companion object { const val K_REPLAY = "replay" }
}

// ---- a simulated week on a fast clock ----

@Serializable
data class SimFlag(val what: String, val detail: String = "")

@Serializable
data class SimReport(
    val id: String,
    val at: Long,
    val days: Int,
    val model: String,
    val messages: Int,
    val costUsd: Double,
    /** 0..1 against the "good looks like" checklist. */
    val score: Double? = null,
    val summary: String = "",
    val flags: List<SimFlag> = emptyList(),
    val transcript: String = "",
    val diary: String = "",
    val stopped: String? = null,
)

/**
 * Runs a copy of the companion for [days] simulated days on a fast clock and the cheapest model, with a
 * stand-in for you texting a few times a day, then has a reviewer score the week. Your real chat, memory
 * and life are never touched; only the report (and its cost) is kept.
 */
class Simulation(private val real: CompanionEngine, private val client: OpenRouterClient) {
    var progress: (String) -> Unit = {}

    fun reports(): List<SimReport> = real.store.records(K_SIM).mapNotNull { runCatching { lenientJson.decodeFromString(SimReport.serializer(), it.second) }.getOrNull() }
        .sortedByDescending { it.at }

    suspend fun run(days: Int = 7, rnd: Random = Random.Default): SimReport {
        val b = real.behaviour()
        val cfg = b.testing
        val model = cfg.simModel
        val start = real.clock.now()
        val ledger = InMemoryStore()
        val store = object : Store by ledger {
            // The Router checks a daily cap. For a simulation, charge every simulated day
            // against the same allowance rather than stopping at a fraction of the week's budget.
            override fun costSince(at: Long): Double = ledger.costSince(0L)
            // The week's cost counts against your real daily cap, as it is spent.
            override fun addCost(c: CostEntry) {
                ledger.addCost(c)
                real.store.addCost(c.simulated())
            }
        }
        val clock = FixedClock(real.clock.at(real.clock.zoned(start).toLocalDate().plusDays(1), LocalTime.of(6, 0)), real.clock.zone())
        // Every text job on the cheap model; images and embeddings as configured.
        val jobs = b.models.jobs.keys.filter { it != "embed" && it != "vision" }.associateWith { model }
        val settings = real.settings().copy(replyModel = model, readModel = model, jobModels = jobs, cycleModels = emptyMap(),
            web = false, pacing = true, dailyCapUsd = cfg.simBudgetUsd)
        val router = real.router.simulated(client, store, { b }, { settings }, clock)
        val e = CompanionEngine(store, router, { b }, { settings }, clock, rnd)
        copyInto(store)
        e.saveCharacter(real.character())

        val card = e.character()
        var stopped: String? = null
        val log = StringBuilder()
        val firstDay = clock.zoned(clock.now()).toLocalDate()
        try {
            for (dayIndex in 0 until days) {
                val d = firstDay.plusDays(dayIndex.toLong())
                progress("Day ${dayIndex + 1} of $days")
                // Its night: memory, life, change over time, then what it might text first.
                clock.time = clock.at(d, LocalTime.of(4, 0))
                simulationStep { e.memory.nightly(stopOnCap = true) }
                simulationStep { e.life.nightly(stopOnCap = true) }
                if (settings.evolution) simulationStep { e.evolution.daily() }
                if (settings.outreach) simulationStep { e.outreach.plan(false) }
                val sessions = cfg.simSessions.mapNotNull { runCatching { LocalTime.parse(it) }.getOrNull() }
                    .map { clock.at(d, it) + rnd.nextLong(-30L, 31L) * 60_000L }.sorted()
                for (sAt in sessions) {
                    deliverUntil(e, clock, sAt)
                    clock.time = maxOf(clock.time, sAt)
                    repeat(cfg.simTurnsPerSession) { turn ->
                        val text = standIn(e, router, card, clock.now(), firstOfSession = turn == 0) ?: return@repeat
                        e.receiveUserMessage(text)
                        val due = e.dueAt() ?: return@repeat
                        clock.time = maxOf(clock.time, due)
                        val out = e.runDueExchange()
                        if (out is ExchangeOutcome.Replied) clock.time = maxOf(clock.time, out.lastDeliverAt) + 60_000L * (1 + rnd.nextInt(6))
                        // A held reply ("in a meeting, later") comes back on its own.
                        e.dueAt()?.let { next -> if (next < clock.time + 3 * 3_600_000L) { clock.time = next; e.runDueExchange() } }
                    }
                }
                deliverUntil(e, clock, clock.at(d.plusDays(1), LocalTime.of(3, 59)))
            }
        } catch (x: CapReachedException) {
            stopped = "stopped at the simulated budget"
        } finally {
            router.ledger.beingChecked().forEach { real.router.ledger.adopt(it.entry.simulated(), it.generationId, it.answered) }
        }
        val endAt = clock.now() + 1
        val transcript = store.recentMessages(Int.MAX_VALUE).filter { it.visibleAt(endAt) && it.kind != Message.KIND_NOTICE }
            .joinToString("\n") { m ->
                val z = clock.zoned(m.deliverAt)
                "${z.dayOfWeek.toString().take(3)} ${"%02d:%02d".format(z.hour, z.minute)} ${if (m.role == Role.USER) e.userName(card) else e.name(card)}: ${m.text}"
            }
        val diary = e.life.records.diaryAll().sortedBy { it.date }.joinToString("\n") { "${it.date}: ${it.text}" }
        val cost = router.ledger.spentToday()
        var report = SimReport(real.life.records.newId("sim"), real.clock.now(), days, model,
            store.recentMessages(Int.MAX_VALUE).count { it.kind != Message.KIND_NOTICE }, cost, transcript = transcript.takeLast(60_000),
            diary = diary.takeLast(8_000), stopped = stopped)
        report = review(report, card)
        real.store.putRecord(K_SIM, report.id, lenientJson.encodeToString(SimReport.serializer(), report))
        reports().drop(5).forEach { real.store.putRecord(K_SIM, it.id, null) }
        return report
    }

    private fun CostEntry.simulated() = copy(id = 0, at = real.clock.now(), job = "sim:$job")

    /** Copies its life and memories, never your chat, into the simulated copy. */
    private fun copyInto(to: Store) {
        val from = real.store
        listOf(LifeRecords.K_ROUTINE, LifeRecords.K_OCCURRENCE, LifeRecords.K_CAST, LifeRecords.K_JOIN, LifeRecords.K_APART, LifeRecords.K_PERSON_LINK, LifeRecords.K_STORY, LifeRecords.K_PLACE, LifeRecords.K_CLIMATE,
            LifeRecords.K_FESTIVALS, LifeRecords.K_ILLNESS, LifeRecords.K_DIARY, Evolution.K_SHARED, Evolution.K_STATE)
            .forEach { k -> from.records(k).forEach { (key, json) -> to.putRecord(k, key, json) } }
        from.memories().forEach { to.addMemory(it.copy(id = 0)) }
        Exclusions.copy(from, to)
    }

    private suspend fun deliverUntil(e: CompanionEngine, clock: FixedClock, until: Long) {
        var guard = 0
        while (guard++ < 6) {
            val next = e.outreach.nextAt() ?: return
            if (next > until) return
            clock.time = maxOf(clock.time, next)
            simulationStep { e.outreach.deliverDue(background = false) }
        }
    }

    internal suspend fun simulationStep(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CapReachedException) {
            throw e
        } catch (e: Exception) {
            e.rethrowIfCancellation()
        }
    }

    /** The stand-in for you: a short, ordinary text to a close friend, or nothing. */
    private suspend fun standIn(e: CompanionEngine, router: Router, card: CharacterCard, now: Long, firstOfSession: Boolean): String? {
        val recent = e.store.recentMessages(14).filter { it.visibleAt(now) && it.kind != Message.KIND_NOTICE }
        val sys = fill(e.behaviour().prompt("sim_user_system"), mapOf("name" to e.name(card), "user" to e.userName(card)))
        val user = buildString {
            appendLine("NOW: ${e.formatTime(now)}")
            appendLine(if (firstOfSession) "You're picking up your phone." else "You're still in the conversation.")
            appendLine()
            appendLine("THE CHAT SO FAR")
            appendLine(e.transcript(card, recent).ifBlank { "(nothing yet)" })
        }
        val t = router.call("sim_user", listOf(ChatMessage("system", sys), ChatMessage("user", user))).text
        val o = extractJsonObject(t)
        val text = o?.get("text").asText().ifBlank { if (o == null) t.trim() else "" }
        if (o != null && (o["send"] as? JsonPrimitive)?.content == "false") return null
        return text.takeIf { it.isNotBlank() }?.take(400)
    }

    private suspend fun review(r: SimReport, card: CharacterCard): SimReport {
        if (r.transcript.isBlank()) return r
        val sys = fill(real.behaviour().prompt("sim_review_system"), mapOf("name" to real.name(card), "user" to real.userName(card)))
        val user = buildString {
            appendLine("WHO ${real.name(card).uppercase()} IS")
            appendLine(real.voiceSystem(card).substringBefore("NEVER").trim().take(4000))
            appendLine()
            appendLine("ITS DIARY FOR THE WEEK")
            appendLine(r.diary.ifBlank { "(none)" })
            appendLine()
            appendLine("THE WEEK'S CHAT (day, time, who)")
            appendLine(r.transcript.takeLast(40_000))
        }
        val text = runCatching { real.router.call("sim_review", listOf(ChatMessage("system", sys), ChatMessage("user", user))).text }
            .onFailure { it.rethrowIfCancellation() }.getOrNull()
            ?: return r.copy(summary = "The review couldn't run.")
        val o = extractJsonObject(text) ?: return r.copy(summary = text.take(400))
        val flags = (o["flags"] as? JsonArray)?.mapNotNull { el ->
            val f = el as? JsonObject ?: return@mapNotNull null
            SimFlag(f["what"].asText().take(80), f["detail"].asText().take(300)).takeIf { it.what.isNotBlank() }
        }.orEmpty().take(12)
        return r.copy(score = (o["score"] as? JsonPrimitive)?.doubleOrNull?.coerceIn(0.0, 1.0), summary = o["summary"].asText().take(800), flags = flags)
    }

    companion object { const val K_SIM = "sim" }
}
