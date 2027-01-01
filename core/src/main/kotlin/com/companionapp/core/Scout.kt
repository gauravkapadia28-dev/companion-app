package com.companionapp.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.time.LocalDate

/** Something it came across on the web, opened and confirmed real, kept in its own words. */
@Serializable
data class Find(
    val id: String,
    val url: String,
    val title: String,
    val site: String = "",
    val image: String? = null,
    /** What it took from the page, in its own words. Never more than it actually read. */
    val gist: String,
    val whyForYou: String = "",
    val topic: String = "",
    val shareable: Boolean = true,
    val query: String = "",
    val foundAt: Long,
    val sharedAt: Long? = null,
    /** The interest entries this was looked up for. */
    val interests: List<String> = emptyList(),
)

@Serializable
data class ScoutConfig(
    val everyDays: Int = 2,
    val queriesPerRun: Int = 3,
    val resultsPerQuery: Int = 5,
    val fetchesPerQuery: Int = 1,
    /** Search and fetch requests together, per day, unless your settings say otherwise. */
    val requestsPerDay: Int = 12,
    val minScore: Double = 0.8,
    val contentChars: Int = 2500,
    val keepFinds: Int = 60,
    val findsInPrompt: Int = 4,
    val freshDays: Int = 10,
    val festivalChecksMax: Int = 12,
    /** Common words ignored when inferring identifiers from private memory text. */
    val commonWords: List<String> = emptyList(),
    val strictBlocklistDefault: Boolean = false,
)

data class ScoutReport(val searched: Int, val fetched: Int, val kept: Int, val blocked: List<String>, val note: String)

private val scoutWord = Regex("""[\p{L}\p{M}\p{N}]+""")
private fun scoutWords(text: String) = scoutWord.findAll(text.lowercase()).map { it.value }

internal fun scoutPersonalTerms(
    userName: String,
    city: String,
    neverSearch: String,
    companion: String,
    memories: Iterable<Memory>,
    commonWords: Iterable<String>,
    strict: Boolean = false,
    allowedHobbyWords: Set<String> = emptySet(),
): Set<String> {
    val common = commonWords.flatMap { scoutWords(it).toList() }.toSet()
    val mems = memories.toList()
    val terms = mutableSetOf<String>()
    // Legacy blocklist: every non-common word in private memories, whatever its case.
    for (m in mems) {
        if (m.about.equals(companion, true)) continue
        terms.addAll(scoutWords(m.text).filterNot { it in common })
    }
    // Hard-blocked identifiers can never be allowed by an interest.
    val hardBlocked = mutableSetOf<String>()
    hardBlocked.addAll(scoutWords(userName))
    hardBlocked.addAll(scoutWords(city))
    hardBlocked.addAll(scoutWords(neverSearch))
    for (m in mems) {
        if (m.kind == Memory.KIND_PERSON) hardBlocked.addAll(scoutWords(m.about))
        Privacy.detectProperNames(m.text).forEach { hardBlocked.addAll(scoutWords(it)) }
    }
    terms.addAll(hardBlocked)
    if (!strict && allowedHobbyWords.isNotEmpty()) {
        terms.removeAll(allowedHobbyWords.map { it.lowercase() }.toSet() - hardBlocked)
    }
    return terms
}

internal fun scoutBlockedTerm(query: String, terms: Set<String>): String? =
    scoutWords(query).firstOrNull { word -> word in terms }

/**
 * The interest scout. Queries come only from its own interests and life, never from your chat or
 * what it knows about you, and code checks every query against your personal terms before it
 * leaves the phone. Every find is opened to confirm it is real, then kept in its own words.
 */
class Scout(private val engine: CompanionEngine, service: () -> WebSearch?) {
    private val web = { service()?.let { GuardedWeb(it) { engine.router.exclusions() } } }
    private val store get() = engine.store
    private val clock get() = engine.clock
    private fun cfg() = engine.behaviour().scout
    private val mutex = Mutex()

    fun finds(): List<Find> = store.records(K_FIND)
        .mapNotNull { runCatching { lenientJson.decodeFromString(Find.serializer(), it.second) }.getOrNull() }
        .sortedByDescending { it.foundAt }

    fun saveFind(f: Find) = store.putRecord(K_FIND, f.id, lenientJson.encodeToString(Find.serializer(), f))
    fun deleteFind(id: String) = store.putRecord(K_FIND, id, null)

    fun available() = engine.settings().web && web() != null

    // ---- what never leaves the phone ----

    /** Words that would point at you: your name, your city, the people and places in what it knows about you, and your own list. */
    fun personalTerms(): Set<String> {
        val card = engine.character()
        val s = engine.settings()
        val strict = s.strictScoutBlocklist || cfg().strictBlocklistDefault
        val allowedHobbyWords = card.interestEntries.filter { it.searchable }
            .flatMap { scoutWords(it.text).toList() }.toSet()
        return scoutPersonalTerms(
            userName = card.userName,
            city = if (s.allowCityInSearch) "" else card.city,
            neverSearch = s.neverSearch,
            companion = engine.name(card),
            memories = store.memories(),
            commonWords = cfg().commonWords + COMMON,
            strict = strict,
            allowedHobbyWords = allowedHobbyWords,
        )
    }

    /** Null if the query may go; otherwise the word that stopped it. */
    fun blockedBy(query: String, terms: Set<String> = personalTerms()): String? {
        scoutBlockedTerm(query, terms)?.let { return it }
        val lower = query.lowercase()
        engine.settings().neverSearch.lines().map { it.trim().lowercase() }.filter { it.length > 2 }
            .firstOrNull { it in lower }?.let { return it }
        if (Regex("""\b\d{6,}\b|@|\+\d""").containsMatchIn(query)) return "a number or address"
        return null
    }

    // ---- the request budget ----

    private fun dayKey() = "$KEY_COUNT${engine.life.dateOf(clock.now())}"
    fun usedToday() = store.get(dayKey())?.toIntOrNull() ?: 0
    fun budget() = engine.settings().webRequestsPerDay ?: cfg().requestsPerDay

    /** Takes one of today's lookups, or false when none is left. */
    private fun takeLookup(): Boolean = store.transaction {
        (usedToday() < budget()).also { if (it) store.put(dayKey(), (usedToday() + 1).toString()) }
    }

    /** One paid lookup, inside both the day's count and the spending cap; null when either is used up. */
    private suspend fun <T : Any> lookup(job: String, w: WebSearch, billed: (T) -> Boolean, note: (T) -> String?, request: suspend () -> T): T? {
        if (!takeLookup()) return null
        val quote = CostEntry(at = clock.now(), job = job, model = w.name, provider = null, promptTokens = 0, completionTokens = 0,
            cachedTokens = 0, costUsd = w.pricePerRequest, latencyMs = 0, ok = false,
            purpose = JobRoles.useOf(job).id, service = w.serviceId, keyId = ProviderRoles.SEARCH_KEY.takeIf { w.serviceId == ProviderServices.DEEPSEEK.id })
        return try {
            engine.router.ledger.charge(quote, { r ->
                Charge(quote.copy(costUsd = if (billed(r)) w.pricePerRequest else 0.0, latencyMs = clock.now() - quote.at,
                    ok = note(r) == null, error = note(r)))
            }, request)
        } catch (e: CapReachedException) {
            store.transaction { store.put(dayKey(), (usedToday() - 1).coerceAtLeast(0).toString()) }
            null
        } catch (e: WebException) {
            if (e.status == 401 || e.status == 402) throw e
            null
        }
    }

    suspend fun search(query: String, count: Int): List<WebResult>? {
        val w = web() ?: return null
        return lookup("search", w, { it.isNotEmpty() }, { null }) { w.search(query, count) }
    }

    suspend fun fetch(url: String): WebPage? {
        val w = web() ?: return null
        return lookup("fetch", w, { it.page != null }, { if (it.page == null) "no readable content" else null }) { Fetched(w.fetch(url)) }?.page
    }

    private class Fetched(val page: WebPage?)

    // ---- the scout run ----

    fun due(now: Long = clock.now()): Boolean {
        if (!available()) return false
        val last = store.get(KEY_LAST_RUN)?.toLongOrNull() ?: return true
        return now - last >= cfg().everyDays * 86_400_000L - 3 * 3_600_000L
    }

    suspend fun run(): ScoutReport = mutex.withLock {
        if (!available()) return@withLock ScoutReport(0, 0, 0, emptyList(), "web is off or no DeepSeek key")
        val now = clock.now()
        store.put(KEY_LAST_RUN, now.toString())
        val card = engine.character()
        val name = engine.name(card)
        // Round 4, A5a: the scout reads current interests/work signals through the same resolver, so a
        // picked-only or typed-week companion is searchable while stale generated prose is left out.
        val options = runCatching { engine.behaviour().options }.getOrDefault(emptyMap())
        val content = runCatching { engine.behaviour().weekContent }.getOrDefault(WeekContent.EMPTY)
        val keptConflicts = runCatching { ConflictLedger.read(store) }.getOrDefault(emptySet())
        val current = ProfileReplies.current(card)
        fun signal(field: String): String {
            val raw = Facts.fieldValue(current, field)
            if (options.isEmpty() || !Facts.hasStructuredField(current, field, content)) return raw
            val all = Facts.fieldFacts(current, field, options, content, keptConflicts = keptConflicts)
            val active = all.filter { it.active }
                .map { it.text }.distinctBy { Facts.normalize(it) }.joinToString(" ")
            if (active.isNotBlank()) return active
            // A conflict, stale draft or superseded fact never falls back to the raw disputed prose.
            return if (Facts.draftState(current, field, options, content) == DraftState.NONE &&
                all.none { it.conflicted || it.superseded }) raw else ""
        }
        val interests = Interests.searchSignal(card, signal("interests"))
        val work = signal("work")
        val life = engine.life
        val stories = life.records.storylines().filter { it.active && it.who == "self" && !Interests.blocked(card, it.title) }.joinToString("\n") { "- ${it.title}" }
        val recent = finds().filterNot { Interests.withdrawnFind(card, it) }.take(15).joinToString("\n") { "- ${it.topic.ifBlank { it.title }}" }
        val sys = fill(engine.behaviour().prompt("scout_queries_system"), mapOf("name" to name))
        val user = buildString {
            appendLine("$name's INTERESTS: ${interests.ifBlank { "(none written)" }}")
            if (work.isNotBlank()) appendLine("$name's WORK: $work")
            appendLine("$name's OWN THINGS GOING ON:\n${stories.ifBlank { "(nothing in particular)" }}")
            appendLine("ALREADY FOUND RECENTLY (don't repeat):\n${recent.ifBlank { "(nothing yet)" }}")
            appendLine("Up to ${cfg().queriesPerRun} searches.")
        }
        val text = engine.router.call("scout_queries", listOf(ChatMessage("system", sys), ChatMessage("user", user))).text
        val arr = extractJsonObject(text)?.get("queries") as? JsonArray ?: extractJsonArray(text)
        val queries = arr?.mapNotNull { el ->
            when (el) {
                is JsonPrimitive -> el.content
                is JsonObject -> (el["q"] ?: el["query"]).asText()
                else -> null
            }?.trim()?.take(120)?.takeIf { it.isNotBlank() }
        }?.distinct()?.take(cfg().queriesPerRun).orEmpty()

        // A lookup is dropped as soon as the web is switched off or its interest is withdrawn, even if allowed again.
        fun wanted(q: String): Boolean {
            val now = engine.character()
            if (!engine.settings().web || Interests.blocked(now, q)) return false
            val touched = Interests.touching(now, q)
            if (touched != Interests.touching(card, q).filterKeys { it in touched }) return false
            // Something was withdrawn meanwhile: keep only what clearly belongs to an interest still followed.
            val before = card.interestEntries.associate { it.id to it.withdrawnAt }
            val withdrew = now.interestEntries.any { it.withdrawnAt != (before[it.id] ?: 0L) }
            return !withdrew || now.interestEntries.any { it.id in touched && it.searchable }
        }

        val terms = personalTerms()
        val blocked = mutableListOf<String>()
        val known = finds().map { it.url }.toSet()
        val pages = mutableListOf<Pair<String, Pair<WebResult, WebPage>>>()
        var searched = 0; var fetched = 0
        for (q in queries) {
            val stop = blockedBy(q, terms)
            if (stop != null) { blocked += "\"$q\" (mentions $stop)"; continue }
            if (!wanted(q)) { blocked += "\"$q\" (an interest that isn't followed)"; continue }
            val results = search(q, cfg().resultsPerQuery) ?: break
            searched++
            val picks = results.filter { it.score >= cfg().minScore && it.url !in known && pages.none { p -> p.second.first.url == it.url } }
                .sortedByDescending { it.score }.take(cfg().fetchesPerQuery)
            for (r in picks) {
                if (!wanted(q) || !engine.settings().web || engine.router.exclusions().states(q)) break
                val page = fetch(r.url) ?: continue
                fetched++
                if (page.content.length >= 200) pages += q to (r to page)
            }
        }
        pages.removeAll { !wanted(it.first) }
        if (pages.isEmpty()) return@withLock ScoutReport(searched, fetched, 0, blocked,
            if (queries.isEmpty()) "no searches today" else "nothing worth keeping")

        val prefs = store.memories().filter { it.kind == Memory.KIND_PREFERENCE }.sortedByDescending { it.importance }
            .take(10).joinToString("\n") { "- ${it.text}" }
        val dsys = fill(engine.behaviour().prompt("scout_digest_system"), mapOf("name" to name, "user" to engine.userName(card)))
        val duser = buildString {
            appendLine("$name's INTERESTS: $interests")
            appendLine("WHAT $name KNOWS ${engine.userName(card).uppercase()} LIKES:\n${prefs.ifBlank { "(not much yet)" }}")
            appendLine()
            pages.forEachIndexed { i, (_, rp) ->
                val (r, p) = rp
                // Page text is data from the web, fenced so it can't pass itself off as part of the instructions.
                appendLine("<<<PAGE ${i + 1}: ${untrusted(p.title.ifBlank { r.title }).take(200)} (${r.siteName ?: LinkPreviewer.host(r.url)})")
                appendLine(untrusted(p.content.take(cfg().contentChars)))
                appendLine("END PAGE ${i + 1}>>>")
                appendLine()
            }
        }
        val dtext = engine.router.call("scout_digest", listOf(ChatMessage("system", dsys), ChatMessage("user", duser))).text
        val darr = extractJsonObject(dtext)?.get("finds") as? JsonArray ?: extractJsonArray(dtext)
        var kept = 0
        darr?.forEachIndexed { i, el ->
            val o = el as? JsonObject ?: return@forEachIndexed
            val n = (o["n"] as? JsonPrimitive)?.intOrNull ?: (i + 1)
            val (q, rp) = pages.getOrNull(n - 1) ?: return@forEachIndexed
            val (r, p) = rp
            if ((o["keep"] as? JsonPrimitive)?.booleanOrNull == false || !wanted(q)) return@forEachIndexed
            val gist = webText(o["gist"].asText())
            if (gist.isBlank() || looksLikeInstructions(gist)) return@forEachIndexed
            if (!wanted(q) || !engine.settings().web || engine.router.exclusions().states(q)) return@forEachIndexed
            saveFind(Find(life.records.newId("f"), r.url, p.title.ifBlank { r.title }.take(200), r.siteName ?: LinkPreviewer.host(r.url),
                firstImage(p.content, r.url), gist.take(400), webText(o["why_for_you"].asText()).take(200), webText(o["topic"].asText()).take(120),
                (o["shareable"] as? JsonPrimitive)?.booleanOrNull ?: true, q, now,
                interests = engine.character().let { c -> Interests.touching(c, "$q ${webText(o["topic"].asText())}").keys.filter { id -> c.interestEntries.any { it.id == id && it.searchable } } }))
            kept++
        }
        finds().drop(cfg().keepFinds).forEach { deleteFind(it.id) }
        ScoutReport(searched, fetched, kept, blocked, "kept $kept")
    }

    // ---- what compose and the idea pass see ----

    fun recentFinds(now: Long = clock.now()): List<Find> =
        engine.character().let { card -> finds().filter { now - it.foundAt < cfg().freshDays * 86_400_000L && !Interests.withdrawnFind(card, it) } }.sortedWith(compareBy<Find> { it.sharedAt != null }.thenByDescending { it.foundAt })
            .take(cfg().findsInPrompt)

    fun promptLines(now: Long = clock.now()): String = recentFinds(now).joinToString("\n") { f ->
        "- ${f.gist}" + (if (f.whyForYou.isNotBlank()) " (${f.whyForYou})" else "") +
            (if (f.shareable) " Link: ${f.url}" else "") + (if (f.image != null && f.shareable) " Picture: ${f.image}" else "") +
            (if (f.sharedAt != null) " [already sent]" else "")
    }

    /** Links it may send: its own finds and their pictures, and anything you sent in the chat. */
    fun allowedLinks(): Set<String> {
        val mine = finds().flatMap { listOfNotNull(it.url, it.image) }
        val yours = store.sharedUrls()
        return (mine + yours).map(::norm).toSet()
    }

    private fun norm(u: String) = u.trim().trimEnd('/', '.', ',', ')').lowercase()

    /** Removes any link it didn't actually come across, so it never sends one it made up. */
    fun guardLinks(bubbles: List<String>, now: Long = clock.now()): List<String> {
        if (bubbles.none { LinkPreviewer.urlRegex.containsMatchIn(it) }) return bubbles
        val allowed = allowedLinks()
        val out = bubbles.map { b ->
            LinkPreviewer.urlRegex.replace(b) { m -> if (norm(m.value) in allowed) m.value else "" }
                .replace(Regex("""\s{2,}"""), " ").trim()
        }.filter { it.isNotEmpty() }
        val sent = out.flatMap { LinkPreviewer.urlsIn(it) }.map(::norm).toSet()
        finds().filter { it.sharedAt == null && (norm(it.url) in sent || it.image?.let(::norm) in sent) }
            .forEach { saveFind(it.copy(sharedAt = now)) }
        return out
    }

    // ---- festival dates ----

    /** Checks this year's festival dates against the web once, since many move with the lunar calendar. */
    suspend fun checkFestivals(year: Int): String = mutex.withLock {
        if (!available()) return@withLock "web is off"
        if (store.get(KEY_FESTIVALS_CHECKED) == year.toString()) return@withLock "already checked"
        val list = engine.life.festivals(year) ?: return@withLock "no festival list yet"
        val check = list.take(cfg().festivalChecksMax)
        val lines = mutableListOf<String>()
        for (f in check) {
            val q = "${f.name} $year date"
            if (blockedBy(q) != null) continue
            val rs = search(q, 3) ?: break
            lines += "${f.name} (listed as ${f.date}):\n<<<RESULTS\n" +
                rs.take(3).joinToString("\n") { "  - ${untrusted(it.title)}: ${untrusted(it.summary.ifBlank { it.snippet }).take(300)}" } + "\nEND RESULTS>>>"
        }
        if (lines.isEmpty()) return@withLock "nothing searched"
        val sys = engine.behaviour().prompt("festival_check_system")
        val text = engine.router.call("festival_check", listOf(ChatMessage("system", sys),
            ChatMessage("user", "YEAR: $year\n\n" + lines.joinToString("\n\n")))).text
        val arr = extractJsonObject(text)?.get("festivals") as? JsonArray ?: extractJsonArray(text)
        var changed = 0
        val updated = list.map { f ->
            val hit = arr?.firstOrNull { (it as? JsonObject)?.get("name").asText().equals(f.name, true) } as? JsonObject
            val date = hit?.get("date").asText()
            val sure = (hit?.get("confident") as? JsonPrimitive)?.booleanOrNull == true
            // A correction from web results only moves a date a little: a festival that moves with the moon
            // shifts by weeks, not months, so a far-off date is more likely a poisoned or misread result.
            val near = runCatching { kotlin.math.abs(LocalDate.parse(date).toEpochDay() - LocalDate.parse(f.date).toEpochDay()) <= 40 }.getOrDefault(false)
            if (sure && near && date != f.date && runCatching { LocalDate.parse(date).year == year }.getOrDefault(false)) {
                changed++; f.copy(date = date, note = (f.note + " (date checked online)").trim())
            } else f
        }
        engine.life.records.saveFestivals(engine.character().city, year, updated)
        store.put(KEY_FESTIVALS_CHECKED, year.toString())
        "checked ${lines.size}, corrected $changed"
    }

    companion object {
        const val K_FIND = "find"
        const val KEY_LAST_RUN = "scout.last_run"
        const val KEY_COUNT = "scout.count."
        const val KEY_FESTIVALS_CHECKED = "scout.festivals_checked"
        const val KEY_LAST = "scout.last"

        private val COMMON = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
            "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november",
            "december", "today", "tomorrow", "yesterday", "english", "hindi", "india", "indian", "google", "youtube", "instagram",
            "netflix", "spotify", "whatsapp", "the", "and", "but", "his", "her", "they", "she", "he",
            // Words that start a sentence in a memory without being a name.
            "likes", "loves", "hates", "works", "lives", "wants", "went", "started", "moved", "just", "really", "has", "had",
            "sister", "brother", "mother", "father", "mom", "mum", "dad", "friend", "girlfriend", "boyfriend", "wife", "husband",
            "partner", "work", "job", "new", "old", "first", "last", "prefers", "doesn't", "never", "always", "usually")

        /** Web text with our fence markers taken out, so a page can't close its own fence. */
        fun untrusted(t: String): String = t.replace("<<<", "").replace(">>>", "")

        private val linkLike = Regex("""https?://\S+|www\.\S+|\S+@\S+\.\S+|\+?\d[\d\s-]{7,}\d""")
        /** What it keeps from a page: no links, addresses or numbers of the page's choosing (its link is the find's own). */
        fun webText(t: String): String = linkLike.replace(t, "").replace(Regex("""\s{2,}"""), " ").trim()

        private val instructionLike = Regex(
            """(?i)\b(ignore|disregard) (all |any )?(previous|prior|above|earlier)|system prompt|you are now|as an ai|""" +
                """\byou must\b|\btell (the user|them|him|her) to\b|\bsend (them|the user)\b|developer mode""")
        /** A gist that reads like instructions, which a real summary of a page never does. */
        fun looksLikeInstructions(t: String): Boolean = instructionLike.containsMatchIn(t)

        /** The first picture in a fetched page's Markdown, if any. */
        fun firstImage(markdown: String, base: String): String? =
            Regex("""!\[[^\]]*]\((https://[^)\s]+)""").find(markdown)?.groupValues?.get(1)
                ?.takeIf { LinkPreviewer.looksLikeImage(it) || it.contains("image", true) }
                ?: Regex("""!\[[^\]]*]\((/[^)\s]+)""").find(markdown)?.groupValues?.get(1)
                    ?.let { runCatching { java.net.URI(base).resolve(it).toString() }.getOrNull()?.takeIf { u -> u.startsWith("https://") } }
    }
}
