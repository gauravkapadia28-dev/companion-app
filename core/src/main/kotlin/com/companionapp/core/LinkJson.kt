package com.companionapp.core

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Round 4, A7/A8: a strict JSON reader for the Companion Link wire format. It rejects invalid UTF-8,
 * a byte order mark, duplicate member names after unescaping (at every object level), nesting deeper
 * than twelve containers, unescaped control characters, unpaired surrogates, NUL and controls other
 * than newline and tab. Numbers keep their exact source text so callers can refuse fractions, strings
 * used as numbers and out-of-range values instead of coercing them.
 */
internal sealed interface SJson {
    data class Obj(val values: Map<String, SJson>) : SJson {
        operator fun get(key: String): SJson? = values[key]
    }

    data class Arr(val items: List<SJson>) : SJson
    data class Str(val value: String) : SJson
    data class Num(val raw: String) : SJson
    data class Bool(val value: Boolean) : SJson
    data object Nil : SJson
}

internal class StrictJsonException(message: String) : Exception(message)

internal object StrictJson {
    fun parse(bytes: ByteArray): SJson {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            throw StrictJsonException("byte order mark")
        }
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val text = try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            throw StrictJsonException("invalid UTF-8")
        }
        return parse(text)
    }

    fun parse(text: String): SJson = Reader(text).document()

    /** A nonnegative integer that fits a signed 64-bit JSON integer, or null. Never coerces. */
    fun nonNegativeLong(value: SJson?): Long? {
        val raw = (value as? SJson.Num)?.raw ?: return null
        if (!Regex("0|[1-9][0-9]*").matches(raw)) return null
        return raw.toLongOrNull()
    }

    /** A positive integer (for a sequence) within signed 64 bits, or null. */
    fun positiveLong(value: SJson?): Long? = nonNegativeLong(value)?.takeIf { it > 0 }

    private class Reader(private val s: String) {
        private var i = 0
        private var depth = 0

        fun document(): SJson {
            skipWs()
            val v = value()
            skipWs()
            if (i != s.length) fail("trailing characters")
            return v
        }

        private fun fail(reason: String): Nothing = throw StrictJsonException("$reason at $i")

        private fun skipWs() {
            while (i < s.length && s[i] in charArrayOf(' ', '\t', '\n', '\r')) i++
        }

        private fun value(): SJson {
            if (i >= s.length) fail("unexpected end")
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> SJson.Str(string())
                't' -> literal("true", SJson.Bool(true))
                'f' -> literal("false", SJson.Bool(false))
                'n' -> literal("null", SJson.Nil)
                '-', in '0'..'9' -> number()
                else -> fail("unexpected character '$c'")
            }
        }

        private fun literal(word: String, value: SJson): SJson {
            if (!s.startsWith(word, i)) fail("bad literal")
            i += word.length
            return value
        }

        private fun deeper() {
            depth++
            if (depth > 12) fail("nesting deeper than twelve")
        }

        private fun obj(): SJson.Obj {
            deeper()
            i++ // {
            val out = LinkedHashMap<String, SJson>()
            skipWs()
            if (i < s.length && s[i] == '}') {
                i++
                depth--
                return SJson.Obj(out)
            }
            while (true) {
                skipWs()
                if (i >= s.length || s[i] != '"') fail("expected member name")
                val key = string()
                if (out.containsKey(key)) fail("duplicate member name")
                skipWs()
                if (i >= s.length || s[i] != ':') fail("expected colon")
                i++
                skipWs()
                out[key] = value()
                skipWs()
                if (i >= s.length) fail("unterminated object")
                when (s[i]) {
                    ',' -> { i++; continue }
                    '}' -> { i++; depth--; return SJson.Obj(out) }
                    else -> fail("expected comma or closing brace")
                }
            }
        }

        private fun arr(): SJson.Arr {
            deeper()
            i++ // [
            val out = ArrayList<SJson>()
            skipWs()
            if (i < s.length && s[i] == ']') {
                i++
                depth--
                return SJson.Arr(out)
            }
            while (true) {
                skipWs()
                out += value()
                skipWs()
                if (i >= s.length) fail("unterminated array")
                when (s[i]) {
                    ',' -> { i++; continue }
                    ']' -> { i++; depth--; return SJson.Arr(out) }
                    else -> fail("expected comma or closing bracket")
                }
            }
        }

        private fun string(): String {
            if (i >= s.length || s[i] != '"') fail("expected string")
            i++
            val sb = StringBuilder()
            while (true) {
                if (i >= s.length) fail("unterminated string")
                val c = s[i++]
                when {
                    c == '"' -> break
                    c == '\\' -> {
                        if (i >= s.length) fail("unterminated escape")
                        when (val e = s[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) fail("short unicode escape")
                                val hex = s.substring(i, i + 4)
                                val code = hex.toIntOrNull(16) ?: fail("bad unicode escape")
                                sb.append(code.toChar())
                                i += 4
                            }
                            else -> fail("bad escape '\\$e'")
                        }
                    }
                    c.code < 0x20 -> fail("unescaped control character")
                    else -> sb.append(c)
                }
            }
            val text = sb.toString()
            var j = 0
            while (j < text.length) {
                val c = text[j]
                if (Character.isHighSurrogate(c)) {
                    if (j + 1 >= text.length || !Character.isLowSurrogate(text[j + 1])) fail("unpaired high surrogate")
                    j += 2
                    continue
                }
                if (Character.isLowSurrogate(c)) fail("unpaired low surrogate")
                if (c.code < 0x20 && c != '\n' && c != '\t') fail("control character")
                j++
            }
            return text
        }

        private fun number(): SJson.Num {
            val start = i
            if (s[i] == '-') i++
            if (i >= s.length) fail("bad number")
            if (s[i] == '0') {
                i++
            } else if (s[i] in '1'..'9') {
                while (i < s.length && s[i] in '0'..'9') i++
            } else fail("bad number")
            if (i < s.length && s[i] == '.') {
                i++
                if (i >= s.length || s[i] !in '0'..'9') fail("bad fraction")
                while (i < s.length && s[i] in '0'..'9') i++
            }
            if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
                i++
                if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
                if (i >= s.length || s[i] !in '0'..'9') fail("bad exponent")
                while (i < s.length && s[i] in '0'..'9') i++
            }
            return SJson.Num(s.substring(start, i))
        }
    }
}
