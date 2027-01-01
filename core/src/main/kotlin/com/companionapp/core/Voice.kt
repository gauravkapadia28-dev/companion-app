package com.companionapp.core

import kotlin.random.Random

/** Code that holds its voice after the model has written: casing, never list, bubble pattern. */
class VoicePolisher(private val cfg: () -> VoiceConfig) {

    private val urlRegex = Regex("""https?://\S+|\[\[QUOTE:m\d+]]""", RegexOption.IGNORE_CASE)

    fun polish(bubbles: List<String>, card: CharacterCard, tired: Boolean): List<String> {
        val v = card.voice
        // Only the word list is filtered out of what it sends; neverDo is guidance for the prompt and never cuts words.
        val never = (cfg().neverPatterns + cfg().pressurePatterns +
            card.neverWords.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { Regex.escape(it) })
            .mapNotNull { runCatching { Regex(it, RegexOption.IGNORE_CASE) }.getOrNull() }

        var out = bubbles
            .flatMap { it.split("\n\n") }
            .map { WordLimits.apply(card, stripMarkdown(it)) }
            .map { removeSentencesMatching(it, never) }
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        // Keep to its usual number of bubbles; fold the rest into the last one.
        val maxB = v.maxBubbles.coerceAtLeast(1)
        if (out.size > maxB) out = out.take(maxB - 1) + out.drop(maxB - 1).joinToString(" ")

        out = out.map { b ->
            var t = b
            val lowercase = v.casing.equals("lowercase", true) || tired ||
                (v.casing.equals("mostly-lowercase", true) && Random.nextDouble() < 0.7)
            if (lowercase) t = lowercaseKeepingUrls(t)
            if (!v.endsWithFullStop && t.endsWith(".") && !t.endsWith("..")) t = t.dropLast(1)
            t
        }
        return out
    }

    fun sanitizeOutgoing(bubbles: List<String>, card: CharacterCard): List<String> {
        val never = (cfg().neverPatterns + cfg().pressurePatterns +
            card.neverWords.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { Regex.escape(it) })
            .mapNotNull { runCatching { Regex(it, RegexOption.IGNORE_CASE) }.getOrNull() }
        return bubbles.map { removeSentencesMatching(WordLimits.apply(card, it), never) }
    }

    fun stripMarkdown(s: String): String = s
        .replace(Regex("""\*\*(.+?)\*\*"""), "$1")
        .replace(Regex("""(?m)^\s*[-•*]\s+"""), "")
        .replace(Regex("""(?m)^\s*#+\s*"""), "")
        .lines().joinToString("\n") { it.trimEnd() }

    fun removeSentencesMatching(s: String, patterns: List<Regex>): String {
        if (patterns.isEmpty()) return s
        val sentences = splitSentences(s)
        return sentences.filterNot { sent -> patterns.any { it.containsMatchIn(sent) } }.joinToString(" ").trim()
    }

    private fun splitSentences(s: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            sb.append(s[i])
            if (s[i] in ".!?" && (i + 1 == s.length || s[i + 1] == ' ')) {
                while (i + 1 < s.length && s[i + 1] in ".!?") { i++; sb.append(s[i]) }
                out += sb.toString().trim(); sb.clear()
            }
            i++
        }
        if (sb.isNotBlank()) out += sb.toString().trim()
        return out
    }

    private fun lowercaseKeepingUrls(s: String): String {
        val sb = StringBuilder()
        var last = 0
        for (m in urlRegex.findAll(s)) {
            sb.append(s.substring(last, m.range.first).lowercase())
            sb.append(m.value)
            last = m.range.last + 1
        }
        sb.append(s.substring(last).lowercase())
        return sb.toString()
    }
}

/**
 * Counts what it has said lately and puts a cool-down on openers, emoji and pet phrases it has
 * leaned on, which goes to the next compose call as an "avoid for now" line. Counting, not calling.
 */
class VarietyTracker(private val cfg: () -> VarietyConfig) {
    private val emojiRegex = Regex("[\\x{1F300}-\\x{1FAFF}\\x{2600}-\\x{27BF}]")

    /** The same emoji check the avoid list uses for its emoji window. */
    fun hasEmoji(text: String): Boolean = emojiRegex.containsMatchIn(text)

    fun avoidList(recentCompanion: List<String>, card: CharacterCard): List<String> {
        val c = cfg()
        val avoid = mutableListOf<String>()
        val openers = recentCompanion.takeLast(c.openerWindow).mapNotNull { opener(it) }
        openers.groupingBy { it }.eachCount().filter { it.value >= c.openerMax }.keys.forEach { avoid += "starting with \"$it\"" }
        val emoji = recentCompanion.takeLast(c.emojiWindow).flatMap { m -> emojiRegex.findAll(m).map { it.value }.toList() }
        emoji.groupingBy { it }.eachCount().filter { it.value >= c.emojiMax }.keys.forEach { avoid += "the $it emoji" }
        val phrases = card.voice.petPhrases.split(',', '\n').map { it.trim() }.filter { it.length > 1 }
        val recent = recentCompanion.takeLast(c.phraseWindow).joinToString("\n").lowercase()
        for (p in phrases) {
            val n = Regex(Regex.escape(p.lowercase())).findAll(recent).count()
            if (n >= c.phraseMax) avoid += "\"$p\""
        }
        // Ending every message with a question is on the never list; watch for it in a row.
        if (recentCompanion.takeLast(4).size == 4 && recentCompanion.takeLast(4).all { it.trimEnd().endsWith("?") }) {
            avoid += "ending with a question"
        }
        return avoid.distinct()
    }

    fun opener(message: String): String? {
        val words = message.lowercase().replace(Regex("[^\\p{L}\\p{N}' ]"), " ").trim().split(Regex("\\s+"))
        if (words.isEmpty() || words[0].isEmpty()) return null
        return words[0]
    }
}

/**
 * The length check after the reply: the most a reply may run across its bubbles (twice the card's usual
 * length), and how it is brought back. Whole bubbles are dropped from the end; when that would cut a
 * thought (only one bubble, one bubble left, or a bubble that stops mid-sentence) the caller asks the
 * model once for a shorter reply instead.
 */
object ReplyLength {
    private val quoteToken = Regex("""\[\[QUOTE:m\d+]]""", RegexOption.IGNORE_CASE)

    fun words(bubble: String): Int = bubble.split(Regex("\\s+")).count { it.isNotBlank() }
    fun words(bubbles: List<String>): Int = bubbles.sumOf { words(it) }

    /**
     * [bubbles] cut to at most [maxWords], or null when they fit already or trimming would cut a thought.
     * [raw] is the reply as the model wrote it, before the polisher dropped final full stops, so a bubble
     * that ended a sentence there still counts as ending one here.
     */
    fun trim(bubbles: List<String>, maxWords: Int, raw: List<String> = emptyList()): List<String>? {
        if (words(bubbles) <= maxWords) return null
        if (bubbles.size <= 1) return null
        val kept = mutableListOf<String>()
        var used = 0
        for (b in bubbles) {
            val w = words(b)
            if (kept.isNotEmpty() && used + w > maxWords) break
            kept += b
            used += w
        }
        if (kept.size <= 1 || kept.size >= bubbles.size) return null
        val last = kept.last()
        val asWritten = raw.getOrNull(kept.size - 1) ?: last
        if (!endsSentence(last) && !endsSentence(asWritten)) return null
        return kept
    }

    /**
     * Deterministic last resort once the bounded re-ask budget is spent: whole bubbles while they fit, then
     * words of the next bubble up to [maxWords]. Never returns more than [maxWords] words.
     */
    fun cut(bubbles: List<String>, maxWords: Int): List<String> {
        if (maxWords <= 0 || words(bubbles) <= maxWords) return bubbles
        val out = mutableListOf<String>()
        var used = 0
        for (b in bubbles) {
            val w = words(b)
            if (used + w <= maxWords) {
                out += b
                used += w
            } else {
                val remain = maxWords - used
                if (remain > 0 && out.isEmpty()) {
                    val tokens = b.split(Regex("\\s+")).filter { it.isNotBlank() }
                    val kept = mutableListOf<String>()
                    for (tok in tokens) {
                        if (kept.size >= remain) break
                        // Quote tokens are atomic: keep a token whole, or omit it cleanly when there is no room.
                        if (quoteToken.containsMatchIn(tok)) {
                            if (kept.size < remain) kept += tok
                            continue
                        }
                        kept += tok
                    }
                    out += kept.joinToString(" ")
                }
                break
            }
        }
        return out.ifEmpty { bubbles }
    }

    /** True when the bubble closes a thought: a full stop, !, ? or an ellipsis, even before a closing quote or bracket. */
    fun endsSentence(bubble: String): Boolean {
        val t = bubble.trimEnd().trimEnd('"', '\'', '”', '’', ')', ']')
        val last = t.lastOrNull() ?: return false
        return last == '.' || last == '!' || last == '?' || last == '…'
    }
}
