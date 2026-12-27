package com.companionapp.core

/** A clock time found in text. [minute] is on a twelve-hour face, because "8:10" rarely says which half of the day. */
internal data class SpokenTime(val range: IntRange, val minute: Int, val bare: Boolean = false, val loose: Boolean = false)

/** Finds clock times however they are written: 8:10, 08.10 am, ten past eight, eight ten, the 810. */
internal object SpokenTimes {
    private val ones = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
        "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen").withIndex().associate { it.value to it.index + 1 }
    private val tens = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50)
    private val hourWord = ones.filterValues { it <= 12 }.keys.sortedByDescending { it.length }.joinToString("|")
    private val oneWord = ones.keys.sortedByDescending { it.length }.joinToString("|")
    private val minuteWord = "(?:${tens.keys.joinToString("|")})(?:[- ](?:$oneWord))?|oh[- ](?:$oneWord)|$oneWord"
    private const val HOUR = """2[0-4]|[01]?\d"""
    private val i = RegexOption.IGNORE_CASE

    private val digital = Regex("""(?<![\d.,$₹€£:])($HOUR)\s?[:.h]\s?([0-5]\d)(?![\d:])""", i)
    private val past = Regex("""\b(?:(\d{1,2}|$minuteWord)(?:\s+(?:minutes?|mins?))?|(?:a\s+)?(quarter|half))\s+(past|after|to|before|till|til)\s+(\d{1,2}|$hourWord)\b""", i)
    private val halfHour = Regex("""\bhalf\s+($hourWord)\b""", i)
    private val spoken = Regex("""\b($hourWord)[- ]($minuteWord)\b""", i)
    private val spaced = Regex("""(?<![\d.,:])\b(\d{1,2}) ([0-5]\d)\b(?![.,:]?\d)""")
    private val compact = Regex("""(?<![\d.,$₹€£:#])\b(\d{1,2})([0-5]\d)\b(?![.,:]?\d)""")
    private val whole = Regex("""\b(\d{1,2}|$hourWord)\s*(?:a\.?m\b|p\.?m\b|o['’]?\s?clock\b)""", i)
    private val bareHour = Regex("""\b(?:at|by|around|about|before|after|till|until|from|past|for)\s+(\d{1,2}|$hourWord)\b(?![:.]\d)""", i)
    /** A quote cut short in the middle of a time still gives away the hour. */
    private val cut = Regex("""(?<![\d.,:])(\d{1,2})[:.]\d?(?=["”'’…)]|\s*$)""")

    private fun number(s: String): Int? = s.lowercase().trim().let { w ->
        w.toIntOrNull() ?: ones[w] ?: tens[w] ?: w.split('-', ' ').filter { it.isNotEmpty() }.let { p ->
            if (p.size == 2) ((tens[p[0]] ?: if (p[0] == "oh") 0 else null)?.let { t -> ones[p[1]]?.plus(t) }) else null
        }
    }

    private fun face(hour: Int, minute: Int): Int? = if (hour in 0..24 && minute in 0..59) (hour % 12) * 60 + minute else null

    fun find(text: String): List<SpokenTime> {
        val out = mutableListOf<SpokenTime>()
        fun add(m: MatchResult, minute: Int?, bare: Boolean = false, loose: Boolean = false) {
            if (minute != null && out.none { it.range.first <= m.range.last && m.range.first <= it.range.last }) {
                out += SpokenTime(m.range, minute, bare, loose)
            }
        }
        digital.findAll(text).forEach { add(it, face(it.groupValues[1].toInt(), it.groupValues[2].toInt())) }
        past.findAll(text).forEach { m ->
            val n = when (m.groupValues[2].lowercase()) { "quarter" -> 15; "half" -> 30; else -> number(m.groupValues[1]) }
            val h = number(m.groupValues[4])
            if (n != null && h != null && n in 1..59 && h in 1..24) {
                val back = m.groupValues[3].lowercase() in setOf("to", "before", "till", "til")
                add(m, Math.floorMod((h % 12) * 60 + if (back) -n else n, 720))
            }
        }
        halfHour.findAll(text).forEach { m -> add(m, number(m.groupValues[1])?.let { face(it, 30) }) }
        spoken.findAll(text).forEach { m ->
            val h = number(m.groupValues[1]); val n = number(m.groupValues[2])
            if (h != null && n != null && (n >= 10 || m.groupValues[2].startsWith("oh", true))) add(m, face(h, n), loose = true)
        }
        spaced.findAll(text).forEach { add(it, face(it.groupValues[1].toInt(), it.groupValues[2].toInt()), loose = true) }
        compact.findAll(text).forEach { add(it, face(it.groupValues[1].toInt(), it.groupValues[2].toInt()), loose = true) }
        whole.findAll(text).forEach { m -> add(m, number(m.groupValues[1])?.let { face(it, 0) }) }
        cut.findAll(text).forEach { m -> add(m, face(m.groupValues[1].toInt(), 0), bare = true) }
        bareHour.findAll(text).forEach { m -> add(m, number(m.groupValues[1])?.let { face(it, 0) }, bare = true) }
        return out.sortedBy { it.range.first }
    }
}

/** One thing a request may not say. [context] is the passages just before and after. */
internal interface ExclusionRule {
    /** Null when the passage may go as it is; otherwise what may go instead, blank for none of it. */
    fun allowed(passage: String, context: List<String>): String?
    fun concerns(label: String): Boolean = false
}

internal object ExclusionWords {
    /** Words that say nothing about whose time or place it is. */
    private val generic = ("leave left depart start begin run catch take took get arrive reach come go going gone went need must " +
        "usually usual always normally still every day daily morning evening night afternoon noon today tomorrow tonight yesterday " +
        "weekday week weekend monday tuesday wednesday thursday friday saturday sunday time sharp exactly around before after by " +
        "till until late early home house off work office same again now set think said say told tell remember minute min hour " +
        "past quarter half clock please one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen " +
        "sixteen seventeen eighteen nineteen twenty thirty forty fifty am pm there here only more most miss missed make made " +
        "back head heading out way sorry yeah yep nope hey hi know mean meant new old never ever fact detail user").split(' ')
        .flatMap { listOf(it, Words.stem(it)) }.toSet()

    /** Plain words for something with a time or place of its own. */
    private val events = ("lesson class lecture meeting call appointment dinner lunch breakfast brunch party gym workout yoga swim " +
        "practice practise rehearsal interview exam test game match film movie show concert play date birthday wedding shift " +
        "standup session doctor dentist haircut therapy church mass prayer webinar delivery pickup alarm walk dog piano guitar " +
        "football cricket tennis dance choir bed sleep nap wake coffee drinks").split(' ')
        .flatMap { listOf(it, Words.stem(it)) }.toSet()

    private val families = listOf(
        "train commute commuting journey rail railway railways station platform departure metro tube",
        "bus coach commute commuting journey stop departure",
        "flight plane airport boarding terminal departure",
        "doctor gp clinic surgery hospital appointment",
        "dentist clinic appointment",
    ).map { f -> f.split(' ').map(Words::stem).toSet() }

    fun of(text: String): Set<String> = Words.tokens(text).toSet()

    /** The words that name [text]'s subject, widened to words that mean the same thing. */
    fun subject(text: String, not: Set<String> = emptySet()): Set<String> {
        val own = of(text).filter { t -> t !in generic && t !in not && t.none(Char::isDigit) }.toSet()
        val family = families.filter { f -> f.first() in own || own.count { it in f } >= 2 }
        if (family.isNotEmpty()) return family.reduce { a, b -> a + b }
        val travel = own.filter { it == "commute" || it == "commut" || it == "journey" }
        if (travel.isNotEmpty()) return families[0] + families[1]
        return own.filter { it in events }.toSet().ifEmpty { own }
    }

    fun travels(subject: Set<String>) = "departure" in subject

    fun hasEvent(text: String) = of(text).any { it in events }

    /** Whether the passage plainly belongs to something other than the subject. */
    fun aboutSomethingElse(passage: String, names: Set<String>, near: Boolean): Boolean {
        if (hasEvent(passage)) return true
        if (near) return false
        // A name in the middle of a sentence ("from Pune") doesn't say what the time is for.
        val words = Regex("""[\p{L}\p{N}'’]+""").findAll(passage).toList()
        val ordinary = words.filterIndexed { i, w -> i == 0 || !w.value.first().isUpperCase() }.joinToString(" ") { it.value }
        return of(ordinary).any { it !in generic && it !in names && it.none(Char::isDigit) }
    }

    private val clauseBreak = Regex("""\s*[,;]\s+|\s+[-–—]\s+|\s+(?=(?:and|but)\s+(?:i|we|you|they|he|she|can|could|please|also|maybe|then)\b)""", RegexOption.IGNORE_CASE)
    private val leaning = Regex("""\b(same|also|too|as well|then|before|after|until|when|while|because|so|which|that|like|earlier|later|minutes?|mins?)\b""", RegexOption.IGNORE_CASE)

    /** Keeps the clauses that don't say it, or nothing when what is left could still lead back to it. */
    fun withoutClauses(passage: String, says: (String) -> Boolean, subject: (String) -> Boolean): String {
        val clauses = passage.split(clauseBreak).filter { it.isNotBlank() }
        if (clauses.size < 2) return ""
        val (said, rest) = clauses.partition(says)
        if (rest.isEmpty() || said.isEmpty() || said.any { !subject(it) }) return ""
        if (rest.any { leaning.containsMatchIn(it) || SpokenTimes.find(it).isNotEmpty() }) return ""
        return rest.joinToString(", ") { it.trim() }
    }
}

/** The clock time of one thing, wherever it is written. */
internal class TimeRule(val subject: Set<String>, val values: Set<Int>, private val names: Set<String>) : ExclusionRule {
    private fun about(text: String) = ExclusionWords.of(text).any { it in subject }
    override fun concerns(label: String) = about(label)

    private fun gives(t: SpokenTime, withSubject: Boolean): Boolean =
        if (t.bare) t.minute in values || (withSubject && values.any { it / 60 == t.minute / 60 }) else t.minute in values

    private fun says(clause: String) = SpokenTimes.find(clause).any { gives(it, true) }

    override fun allowed(passage: String, context: List<String>): String? {
        val hits = SpokenTimes.find(passage)
        if (hits.isEmpty()) return null
        if (about(passage)) {
            if (hits.none { gives(it, true) }) return null
            return ExclusionWords.withoutClauses(passage, ::says, ::about)
        }
        val exact = hits.filter { gives(it, false) }
        if (exact.isEmpty()) return null
        if (ExclusionWords.travels(subject) && exact.any { theOne(passage, it) }) return ""
        val near = context.any(::about)
        return if (ExclusionWords.aboutSomethingElse(passage, names, near)) null else ""
    }

    /** "the 8:10", "my usual 8:10": a time used as the name of a train. */
    private fun theOne(passage: String, t: SpokenTime): Boolean {
        val before = passage.substring(0, t.range.first)
        if (!Regex("""\b(the|my|your|their|usual)\s+(usual\s+|normal\s+|early\s+)?$""", RegexOption.IGNORE_CASE).containsMatchIn(before)) return false
        return !ExclusionWords.hasEvent(passage.substring(t.range.last + 1).trim().split(Regex("\\s+")).take(2).joinToString(" "))
    }
}

/** A place, for one subject only. */
internal class PlaceRule(val subject: Set<String>, values: Set<String>, private val names: Set<String>) : ExclusionRule {
    private val value = phrase(values)
    private fun about(text: String) = ExclusionWords.of(text).any { it in subject }
    override fun concerns(label: String) = about(label)

    override fun allowed(passage: String, context: List<String>): String? {
        if (!value.containsMatchIn(passage)) return null
        if (about(passage)) return ExclusionWords.withoutClauses(passage, value::containsMatchIn, ::about)
        val rest = value.replace(passage, " ")
        return if (ExclusionWords.aboutSomethingElse(rest, names, context.any(::about))) null else ""
    }
}

/** A name points at one person whatever is said about them, so any passage with it stays on the phone. */
internal class NameRule(values: Set<String>) : ExclusionRule {
    private val value = phrase(values)
    override fun concerns(label: String) = value.containsMatchIn(label)
    override fun allowed(passage: String, context: List<String>): String? =
        if (value.containsMatchIn(passage)) ExclusionWords.withoutClauses(passage, value::containsMatchIn) { true } else null
}

private fun phrase(values: Set<String>) = Regex(
    """(?<![\p{L}\p{N}])(?:""" + values.joinToString("|") { v -> v.trim().split(Regex("\\s+")).joinToString("""\s+""") { Regex.escape(it) } } +
        """)(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)

/** A whole memory. [own] says whether a passage is the companion's own profile, which forgetting a memory leaves alone. */
internal class WholeRule(text: String, about: String, private val own: (String) -> Boolean) : ExclusionRule {
    private val words = ExclusionWords.of(text)
    private val named = about.trim().takeIf { it.firstOrNull()?.isUpperCase() == true }?.let(ExclusionWords::of).orEmpty()

    fun covers(passage: String): Boolean {
        val said = ExclusionWords.of(passage)
        val shared = said.intersect(words)
        if (words.isEmpty() || shared.isEmpty()) return false
        if (words.size == 1) return said.size <= 2
        val share = shared.size.toDouble() / words.size
        return shared.size >= 2 && (share >= 0.6 || (share >= 0.5 && named.any { it in shared }))
    }

    override fun allowed(passage: String, context: List<String>): String? = if (covers(passage) && !own(passage)) "" else null
}

/** Something that was never so. What replaced it shares most of its words, so the words that differ have to be there. */
internal class WrongRule(old: String, new: String, private val own: (String) -> Boolean) : ExclusionRule {
    private val words = ExclusionWords.of(old)
    private val differ = words - ExclusionWords.of(new)
    val differs get() = differ.isNotEmpty()

    /** Whether [passage] repeats any of the words that turned out wrong. */
    fun shares(passage: String) = ExclusionWords.of(passage).any { it in differ }

    fun covers(passage: String): Boolean {
        val said = ExclusionWords.of(passage)
        if (differ.none { it in said }) return false
        val share = said.intersect(words).size.toDouble() / words.size
        return share >= 0.6 || (share >= 0.5 && said.containsAll(differ))
    }

    override fun allowed(passage: String, context: List<String>): String? = if (covers(passage) && !own(passage)) "" else null
}

/**
 * What may leave the phone right now. Text goes through [clean] a passage at a time: one that says something
 * forgotten is left out, or cut to the clauses that don't. The router runs it on every request, so no caller can skip it.
 */
class ExclusionGuard internal constructor(
    val revision: Long,
    private val rules: List<ExclusionRule>,
    /** The app's own prompts, which say nothing about anyone. */
    private val shipped: Collection<String>,
) {
    val active get() = rules.isNotEmpty()

    private class Passage(val line: Int, val prefix: String, val text: String)

    /** [text] without anything forgotten, or the same string when there was nothing to take out. */
    fun clean(text: String): String = clean(text, "", "")

    /** [before] and [after] are what was said around [text]: they can show what a bare answer is about. */
    private fun clean(text: String, before: String, after: String): String {
        if (rules.isEmpty() || text.isBlank()) return text
        val passages = text.split('\n').flatMapIndexed { n, line ->
            val prefix = LEAD.find(line)?.value.orEmpty().takeIf { p -> rules.none { it.concerns(p) } }.orEmpty()
            line.substring(prefix.length).split(SENTENCES).mapIndexed { i, s -> Passage(n, if (i == 0) prefix else "", s) }
        }
        val first = before.split('\n').last().split(SENTENCES).last().takeIf { it.isNotBlank() }
        val last = after.split('\n').first().split(SENTENCES).first().takeIf { it.isNotBlank() }
        var changed = false
        val kept = passages.mapIndexed { i, p ->
            var now = p.text
            for (rule in rules) {
                if (now.isBlank()) break
                val near = listOfNotNull(if (i == 0) first else passages[i - 1].text, if (i == passages.lastIndex) last else passages[i + 1].text)
                val allowed = rule.allowed(CLOCK_STAMP.replace(now) { " ".repeat(it.value.length) }, near) ?: continue
                if (isShipped(now)) break
                now = allowed
                changed = true
            }
            now
        }
        // Two short sentences can say together what neither says alone.
        val lines = passages.indices.groupBy { passages[it].line }.map { (_, at) ->
            val prefix = passages[at.first()].prefix
            var body = at.map { kept[it] }.filter { it.isNotBlank() }.joinToString(" ")
            val whole = at.all { kept[it] == passages[it].text }
            if (whole && at.size in 2..3 && rules.any { it is WholeRule && it.allowed(body, emptyList()) != null } && !isShipped(body)) {
                body = ""; changed = true
            }
            Triple(prefix, body, whole && body.isNotEmpty() || at.all { passages[it].text.isBlank() })
        }
        if (!changed) return text
        return text.split('\n').zip(lines).mapNotNull { (raw, line) ->
            val (prefix, body, same) = line
            when {
                same -> raw
                body.isNotBlank() -> prefix + body
                // Numbered lines are referred to by number, so the line stays and only its words go.
                NUMBERED.containsMatchIn(prefix) -> prefix + LEFT_OUT
                else -> null
            }
        }.joinToString("\n").ifBlank { LEFT_OUT }
    }

    /** Whether [text] says something forgotten. */
    fun states(text: String): Boolean = clean(text) != text

    /** What is left of a quote or a stored line, or null when none of it may be used. */
    fun usable(text: String): String? = clean(text).takeIf { it != LEFT_OUT && it.isNotBlank() }

    /** The same for one message of a chat, with the ones either side of it. */
    fun usable(text: String, before: String, after: String): String? =
        clean(text, before, after).takeIf { it != LEFT_OUT && it.isNotBlank() }

    fun messages(messages: List<ChatMessage>): List<ChatMessage> =
        if (rules.isEmpty()) messages else messages.map { m -> clean(m.content).let { if (it == m.content) m else m.copy(content = it) } }

    private fun isShipped(passage: String): Boolean = passage.trim().let { p -> p.length >= 24 && shipped.any { p in it } }

    companion object {
        const val LEFT_OUT = "(this part isn't available)"
        private const val DAYS = "(?:Mon|Tues|Wednes|Thurs|Fri|Satur|Sun)day"
        private const val STAMP = """$DAYS \d{1,2} \p{L}+(?: \d{4})?, \d\d:\d\d"""
        /** When a line was written, and who by. None of it is something they said. */
        private val LEAD = Regex("""^\s*(?:[-*•]\s+)?(?:\(\d{1,2} \p{L}{3}\)\s+)?(?:#\d+\*?\s+|\[#\d+\]\s+)?(?:\[$STAMP\]\s+)?""" +
            """(?:\d\d:\d\d\s+(?=[^:]{1,40}:\s))?(?:\p{Lu}[\p{L}'’. ]{0,39}:\s+)?""")
        private val CLOCK_STAMP = Regex("""(?<=^|^\[|^Time: |^Today is |^NOW: |^It is )$STAMP""")
        private val NUMBERED = Regex("""^\s*#\d+\s""")
        private val SENTENCES = Regex("""(?<=[.!?…])\s+""")
    }
}
