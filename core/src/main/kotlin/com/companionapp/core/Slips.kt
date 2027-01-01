package com.companionapp.core

import kotlin.random.Random

data class SlipResult(val bubbles: List<String>, val slipped: Boolean, val correction: String?)

/**
 * Typing slips that respect autocorrect: mostly real-but-wrong words, dropped words and doubled
 * letters, at a rate that rises when it is tired or rushed and falls when it is being careful.
 */
class Slips(private val cfg: () -> SlipConfig, private val rnd: Random) {
    private val protectedToken = Regex("""^(https?://\S+|\S*\d\S*|\*\S+\*|[A-Z]{2,}\S*|(?i:\[\[QUOTE:m\d+]]))$""")
    private val smallWords = setOf("the", "a", "to", "is", "it", "of", "and", "i", "in", "that", "for", "be")

    fun chance(oneIn: Double?, tired: Boolean, rushed: Boolean, serious: Boolean): Double {
        val c = cfg()
        val n = oneIn ?: c.oneInMessages
        if (n <= 0) return 0.0
        var p = 1.0 / n
        if (tired) p *= c.tiredFactor
        if (rushed) p *= c.rushedFactor
        if (serious) p *= c.seriousFactor
        return p.coerceIn(0.0, 0.9)
    }

    fun apply(bubbles: List<String>, chance: Double, corrections: Boolean = true): SlipResult {
        if (bubbles.isEmpty() || rnd.nextDouble() >= chance) return SlipResult(bubbles, false, null)
        val idx = rnd.nextInt(bubbles.size)
        val c = cfg()
        val roll = rnd.nextDouble() * (c.substitution + c.omission + c.insertion)
        val words = bubbles[idx].split(" ").toMutableList()
        val candidates = words.indices.filter { !protectedToken.matches(words[it]) && words[it].any(Char::isLetter) }
        if (candidates.isEmpty()) return SlipResult(bubbles, false, null)

        var correction: String? = null
        when {
            roll < c.substitution -> {
                // Prefer a known autocorrect confusion; otherwise a neighbouring key.
                val known = candidates.firstOrNull { core(words[it]).lowercase() in c.confusions }
                if (known != null) {
                    val w = words[known]
                    val intended = core(w)
                    val wrong = c.confusions.getValue(intended.lowercase()).let { matchCase(intended, it) }
                    words[known] = w.replace(intended, wrong)
                    if (corrections && rnd.nextDouble() < c.correctMeaningChangeChance) correction = "*$intended"
                } else {
                    val i = candidates.filter { core(words[it]).length >= 4 }.randomOrNull(rnd) ?: return SlipResult(bubbles, false, null)
                    words[i] = neighbourSwap(words[i])
                }
            }
            roll < c.substitution + c.omission -> {
                val small = candidates.filter { core(words[it]).lowercase() in smallWords }
                if (small.isNotEmpty() && words.size > 3) words.removeAt(small.random(rnd))
                else {
                    val i = candidates.filter { core(words[it]).length >= 5 }.randomOrNull(rnd) ?: return SlipResult(bubbles, false, null)
                    val w = words[i]
                    val word = core(w)
                    val pos = w.indexOf(word) + 1 + rnd.nextInt(word.length - 2)
                    words[i] = w.removeRange(pos, pos + 1)
                }
            }
            else -> {
                val i = candidates.filter { core(words[it]).length >= 3 }.randomOrNull(rnd) ?: return SlipResult(bubbles, false, null)
                val w = words[i]
                val word = core(w)
                val pos = w.indexOf(word) + rnd.nextInt(word.length)
                words[i] = w.substring(0, pos + 1) + w[pos] + w.substring(pos + 1)
            }
        }
        val out = bubbles.toMutableList()
        out[idx] = words.joinToString(" ")
        return SlipResult(out, true, correction)
    }

    private fun core(w: String) = w.trim { !it.isLetterOrDigit() && it != '\'' }

    private fun matchCase(model: String, s: String) =
        if (model.firstOrNull()?.isUpperCase() == true) s.replaceFirstChar { it.uppercase() } else s

    private val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")

    private fun neighbourSwap(w: String): String {
        val letters = w.indices.filter { w[it].isLetter() && it > 0 }
        if (letters.isEmpty()) return w
        val i = letters.random(rnd)
        val ch = w[i].lowercaseChar()
        val row = rows.firstOrNull { ch in it } ?: return w
        val p = row.indexOf(ch)
        val options = listOfNotNull(row.getOrNull(p - 1), row.getOrNull(p + 1))
        if (options.isEmpty()) return w
        val n = options.random(rnd)
        return w.substring(0, i) + (if (w[i].isUpperCase()) n.uppercaseChar() else n) + w.substring(i + 1)
    }
}
