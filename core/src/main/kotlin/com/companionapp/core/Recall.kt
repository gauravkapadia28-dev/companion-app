package com.companionapp.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/** Word-level helpers for keyword search and duplicate checks. */
object Words {
    private val stop = setOf(
        "a", "an", "the", "and", "or", "but", "if", "of", "to", "in", "on", "at", "for", "with", "from", "by",
        "is", "are", "was", "were", "be", "been", "am", "it", "its", "it's", "this", "that", "these", "those",
        "i", "me", "my", "you", "your", "he", "she", "they", "them", "their", "his", "her", "we", "our", "us",
        "so", "as", "do", "did", "does", "have", "has", "had", "not", "no", "yes", "just", "about", "up", "out",
        "what", "when", "where", "who", "how", "why", "will", "would", "can", "could", "should", "there", "then",
        "than", "too", "very", "really", "also", "into", "over", "some", "any", "all", "get", "got", "like",
        "user", "them", "lol", "haha", "ok", "okay",
    )

    fun tokens(text: String): List<String> =
        Regex("""[\p{L}\p{N}'’]+""").findAll(text.lowercase()).map { it.value.replace('’', '\'').removeSuffix("'s").replace("'", "") }
            .filter { it.length > 1 && it !in stop }.map(::stem).toList()

    /** A very light stemmer: enough that "interviews" finds "interview". */
    fun stem(w: String): String = when {
        w.length > 5 && w.endsWith("ing") -> w.dropLast(3)
        w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
        w.length > 4 && w.endsWith("ed") -> w.dropLast(2)
        w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
        else -> w
    }

    /** Share of the smaller text's distinct words that also appear in the other. */
    fun overlap(a: String, b: String): Double {
        val x = tokens(a).toSet()
        val y = tokens(b).toSet()
        if (x.isEmpty() || y.isEmpty()) return 0.0
        return x.intersect(y).size.toDouble() / minOf(x.size, y.size)
    }
}

/** BM25 over a small set of documents, rebuilt per search; fine for a few thousand memories. */
class KeywordIndex(docs: List<Pair<Long, String>>) {
    private val k1 = 1.2
    private val b = 0.75
    private val tokens = docs.map { it.first to Words.tokens(it.second) }
    private val avgLen = tokens.map { it.second.size }.average().takeIf { !it.isNaN() && it > 0 } ?: 1.0
    private val df: Map<String, Int> = tokens.flatMap { it.second.toSet() }.groupingBy { it }.eachCount()

    fun search(query: String): Map<Long, Double> {
        val q = Words.tokens(query).toSet()
        if (q.isEmpty()) return emptyMap()
        val n = tokens.size
        val out = mutableMapOf<Long, Double>()
        for ((id, toks) in tokens) {
            if (toks.isEmpty()) continue
            val tf = toks.groupingBy { it }.eachCount()
            var score = 0.0
            for (term in q) {
                val f = tf[term] ?: continue
                val idf = ln(1 + (n - (df[term] ?: 0) + 0.5) / ((df[term] ?: 0) + 0.5))
                score += idf * f * (k1 + 1) / (f + k1 * (1 - b + b * toks.size / avgLen))
            }
            if (score > 0) out[id] = score
        }
        return out
    }
}

object Vectors {
    fun cosine(a: FloatArray, b: FloatArray): Double {
        if (a.size != b.size || a.isEmpty()) return 0.0
        var dot = 0.0; var na = 0.0; var nb = 0.0
        for (i in a.indices) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
        return if (na == 0.0 || nb == 0.0) 0.0 else dot / (sqrt(na) * sqrt(nb))
    }

    fun toBytes(v: FloatArray): ByteArray {
        val buf = java.nio.ByteBuffer.allocate(v.size * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        v.forEach { buf.putFloat(it) }
        return buf.array()
    }

    fun fromBytes(b: ByteArray): FloatArray {
        val buf = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        return FloatArray(b.size / 4) { buf.getFloat() }
    }
}

/**
 * The forgetting curve. A memory's retrievability falls as exp(-days since last use / strength);
 * importance sets a floor under it, and a small daily slip chance lets even big things go now and then.
 */
class Forgetting(private val cfg: () -> MemoryConfig, private val settings: () -> UserSettings) {
    fun initialStrength(importance: Int): Double {
        val c = cfg()
        return c.baseStrengthDays * (1 + importance.coerceIn(0, 10) * c.strengthPerImportance)
    }

    fun grow(m: Memory, factor: Double, at: Long): Memory =
        m.copy(strength = (m.strength * factor).coerceAtMost(cfg().maxStrengthDays), lastUsedAt = at, updatedAt = at)

    fun retrievability(m: Memory, now: Long): Double {
        val days = (now - m.lastUsedAt).coerceAtLeast(0) / 86_400_000.0
        val r = exp(-days / m.strength.coerceAtLeast(0.1))
        val floor = (m.importance * cfg().floorPerImportance).coerceAtMost(0.95)
        return maxOf(r, floor)
    }

    fun exempt(m: Memory): Boolean =
        m.pinned || m.neverForget || (m.protected && settings().protectSensitiveMemories)

    /** The chance, today, that a memory it reaches for just isn't there. */
    fun slipChance(m: Memory): Double {
        if (exempt(m)) return 0.0
        val c = cfg()
        val s = settings()
        val minor = ((11 - m.importance.coerceIn(1, 10)) / 10.0).pow(2)
        val floor = if (s.forgetBigThings) c.slipFloor else 0.0
        return (c.slipBase * minor * s.reaskScale + floor).coerceIn(0.0, 0.9)
    }

    /** Decided once per memory per day, so it doesn't forget and remember within an evening. */
    fun slippedToday(m: Memory, now: Long, zone: ZoneId): Boolean {
        val day = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay()
        val h = ((m.id * 1_000_003L) xor (day * 7_919L)).let { abs(it.hashCode().toLong() * 2_654_435_761L) % 1_000_000L }
        return h / 1_000_000.0 < slipChance(m)
    }

    fun recollection(m: Memory, now: Long, zone: ZoneId): Recollection {
        if (exempt(m)) return Recollection.SURE
        if (slippedToday(m, now, zone)) return Recollection.ASK_AGAIN
        val r = retrievability(m, now)
        val c = cfg()
        val scale = settings().reaskScale.coerceIn(0.25, 4.0)
        // A higher re-ask scale makes it a little less sure of the same memory.
        val sure = (c.sureAt * scale.pow(0.25)).coerceAtMost(0.95)
        val hedge = (c.hedgeAt * scale.pow(0.25)).coerceAtMost(sure)
        return when {
            r >= sure -> Recollection.SURE
            r >= hedge -> Recollection.HEDGE
            else -> Recollection.ASK_AGAIN
        }
    }
}

data class Recalled(val memory: Memory?, val summary: Summary?, val recollection: Recollection, val score: Double, val line: String)

/** Hybrid recall: keyword and meaning scores blended with importance and recency, capped and dated. */
class Recall(
    private val store: Store,
    private val cfg: () -> MemoryConfig,
    private val forgetting: Forgetting,
    private val clock: Clock,
) {
    private val dateFmt = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

    fun dateLabel(at: Long): String = clock.zoned(at).format(dateFmt)

    /**
     * [query] is the read step's search phrase plus the new message. [queryVector] is its embedding
     * from [queryModel], if one could be made. Memories that came only from messages at or after
     * [windowStartId] are left out: they are already in the chat the reply can see.
     */
    fun recall(query: String, queryVector: FloatArray?, queryModel: String?, windowStartId: Long, now: Long): List<Recalled> {
        val c = cfg()
        val tombs = store.tombstones()
        val guard = Exclusions.guard(store)
        // Part of these was forgotten on purpose, so a lapse must not turn into asking for it again.
        val claims = MemoryClaims(store, clock) { m, _ -> m }
        val partly = Exclusions.all(store).flatMap { e -> e.held.map { it.id } }.toSet()
        val mems = store.memories().filter { m ->
            !(m.sourceIds.isNotEmpty() && m.sourceIds.all { it >= windowStartId } && m.source == Memory.SOURCE_CHAT) &&
                !matchesTombstone(m.text, m.embedding, m.embedModel, tombs) && !guard.states("${m.about}: ${m.text}")
        }
        val sums = store.summaries().filter { !it.needsRewrite && !guard.states(it.text) }
        // Summary ids are offset so they share one index with memories.
        val offset = 1L shl 40
        val docs = mems.map { it.id to (it.about + " " + it.text) } + sums.map { (it.id + offset) to it.text }
        val kw = KeywordIndex(docs).search(query)
        val kwMax = kw.values.maxOrNull() ?: 1.0

        fun meaning(v: FloatArray?, model: String?): Double =
            if (queryVector != null && v != null && model == queryModel) Vectors.cosine(queryVector, v).coerceAtLeast(0.0) else 0.0

        fun recency(at: Long): Double = exp(-((now - at).coerceAtLeast(0) / 86_400_000.0) / 30.0)

        val scored = mutableListOf<Recalled>()
        for (m in mems) {
            val k = (kw[m.id] ?: 0.0) / kwMax
            val v = meaning(m.embedding, m.embedModel)
            // Meaning scores sit high even for loose matches; count only what is above a floor.
            val vAdj = ((v - 0.3) / 0.7).coerceAtLeast(0.0)
            val relevance = c.keywordWeight * k + c.meaningWeight * vAdj
            if (relevance <= 0.0 && !m.pinned) continue
            val score = relevance + c.importanceWeight * m.importance / 10.0 + c.recencyWeight * recency(m.lastUsedAt)
            if (relevance <= 0.0 || score < c.recallMinScore) continue
            val r = forgetting.recollection(m, now, clock.zone())
            if (r == Recollection.ASK_AGAIN && m.id in partly) continue
            scored += Recalled(m, null, r, score, line(m, r, claims.pastOf(m.id)))
        }
        for (s in sums) {
            val k = (kw[s.id + offset] ?: 0.0) / kwMax
            val v = meaning(s.embedding, s.embedModel)
            val vAdj = ((v - 0.3) / 0.7).coerceAtLeast(0.0)
            val relevance = c.keywordWeight * k + c.meaningWeight * vAdj
            if (relevance <= 0.0) continue
            val score = relevance * 0.8 + c.recencyWeight * recency(s.end)
            if (score < c.recallMinScore) continue
            scored += Recalled(null, s, Recollection.SURE, score, summaryLine(s))
        }
        val pinned = mems.filter { it.pinned }.sortedByDescending { it.importance }
            .filter { p -> scored.none { it.memory?.id == p.id } }
            .take(c.pinnedAlways)
            .map { Recalled(it, null, Recollection.SURE, 0.0, line(it, Recollection.SURE, claims.pastOf(it.id))) }
        return (pinned + scored.sortedByDescending { it.score }).take(c.recallMax)
    }

    fun line(m: Memory, r: Recollection, past: List<PastClaim> = emptyList()): String {
        val date = dateLabel(m.updatedAt)
        val event = m.eventAt?.let { " [on ${dateLabel(it)}]" } ?: ""
        val guess = if (m.isGuess) ", your own guess; they haven't said so" else ""
        val before = past.firstOrNull()?.let { " [until ${dateLabel(it.until)}: ${it.text}]" }.orEmpty()
        return when (r) {
            Recollection.SURE -> "- ($date$guess) ${m.text}$event$before"
            Recollection.HEDGE -> "- ($date$guess, you're not fully sure of this; check lightly if you use it) ${m.text}$event$before"
            Recollection.ASK_AGAIN -> {
                val topic = m.about.ifBlank { Words.tokens(m.text).take(3).joinToString(" ") }
                "- You know they told you something about $topic, but the detail has slipped your mind; ask again if it comes up" +
                    if (m.importance >= 6) ", and if they remind you, own it with a little embarrassment" else ""
            }
        }
    }

    private fun summaryLine(s: Summary): String {
        val span = when (s.period) {
            "day" -> dateLabel(s.start)
            else -> "${dateLabel(s.start)} to ${dateLabel(s.end - 1)}"
        }
        return "- (what you talked about, $span) ${s.text}"
    }

    companion object {
        fun matchesTombstone(text: String, vec: FloatArray?, model: String?, tombs: List<Tombstone>, overlap: Double = 0.6, similarity: Double = 0.86): Boolean =
            tombs.any { t ->
                Words.overlap(text, t.text) >= overlap ||
                    (vec != null && t.embedding != null && model == t.embedModel && Vectors.cosine(vec, t.embedding) >= similarity)
            }
    }
}
