package com.companionapp.core

import kotlinx.coroutines.CancellationException

enum class ProfileLength(val label: String, val paragraphs: Int, val words: String) {
    SHORT("Short", 1, "40 to 70"),
    ONE("One paragraph", 1, "90 to 140"),
    THREE("Three paragraphs", 3, "220 to 320"),
}

enum class ProfileVoice(val label: String) {
    THIRD("About them"),
    FIRST("In their words"),
}

class ProfileDraft(private val engine: CompanionEngine) {
    suspend fun draft(card: CharacterCard, length: ProfileLength, voice: ProfileVoice): String? = try {
        val name = engine.name(card)
        val system = fill(engine.behaviour().prompt("profile_draft_system"),
            mapOf("name" to name, "user" to engine.userName(card)))
        val voiceLine = when (voice) {
            ProfileVoice.THIRD -> "third person, about $name"
            ProfileVoice.FIRST -> "first person, as $name describing themselves"
        }
        val user = cardBody(card) +
            "\n\nLENGTH: ${length.paragraphs} paragraph(s), ${length.words} words in all\nVOICE: $voiceLine" +
            "\n\nWrite the profile."
        val result = engine.router.call("profile_draft", listOf(ChatMessage("system", system), ChatMessage("user", user)))
        clean(result.text, length).ifBlank { null }
    } catch (e: CancellationException) {
        throw e
    } catch (e: NoProviderException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /**
     * The card part of the profile prompt: what the draft reads, and what [sourceOf] hashes. Canonical
     * order keeps the hash stable when only week activities were reordered (profile lists every fact).
     */
    private fun cardBody(card: CharacterCard): String = "THE CARD\n" + engine.suggestContext(card, canonicalOrder = true)

    /**
     * Every field the profile prompt reads (the card text, the tags, the two names) as one string.
     * Round 4, A5a: when the card carries structured facts (picks, active notes, grouped week, draft
     * provenance) their IDs, resolved assertions and grouped week are included in a deterministic order
     * that ignores map order, device locale and temporary activity IDs. A card with no structured facts
     * keeps exactly the old prose-only source, so untouched legacy cards stay clean.
     */
    fun sourceOf(card: CharacterCard): String {
        val legacy = cardBody(card) + "\n\nNAME: ${engine.name(card)}\nUSER: ${engine.userName(card)}"
        if (!Facts.hasStructured(card)) return legacy
        val options = runCatching { engine.behaviour().options }.getOrDefault(emptyMap())
        val content = runCatching { engine.behaviour().weekContent }.getOrDefault(WeekContent.EMPTY)
        val kept = runCatching { ConflictLedger.read(engine.store) }.getOrDefault(emptySet())
        return legacy + "\n\nFACTS:\n" + Facts.profileSource(card, options, content, kept)
    }

    /** What a card's `profileSource` holds after its profile was drafted: a hash of [sourceOf]. */
    fun sourceHash(card: CharacterCard): String =
        UpdateSignature.sha256Hex(sourceOf(card).toByteArray(Charsets.UTF_8))

    /** True when a field the profile was drafted from has changed since. A blank hash reads as up to date. */
    fun outOfDate(card: CharacterCard): Boolean =
        card.profileSource.isNotBlank() && card.profileSource != sourceHash(card)

    companion object {
        private val fence = Regex("""^```[ \t]*[\w+-]*[ \t]*\n([\s\S]*?)```$""")
        private val heading = Regex("""(?:Profile:|\*\*Profile\*\*:?)""", RegexOption.IGNORE_CASE)
        private val blankLines = Regex("""\n(?:[ \t]*\n)+""")

        private fun unquote(text: String): String {
            val close = when (text.firstOrNull()) {
                '"' -> '"'
                '\'' -> '\''
                '“' -> '”'
                '‘' -> '’'
                else -> return text
            }
            if (text.length < 2 || text.last() != close) return text
            val single = close == '\'' || close == '’'
            for (i in 1 until text.lastIndex) {
                if (text[i] != close) continue
                // An earlier closing quote belongs to the prose, unless it is an apostrophe within a word.
                if (!single || !text[i - 1].isLetterOrDigit() || !text[i + 1].isLetterOrDigit()) return text
            }
            return text.substring(1, text.lastIndex).trim()
        }

        internal fun clean(raw: String, length: ProfileLength): String {
            val trimmed = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
            val unquoted = unquote(trimmed)
            var text = (fence.matchEntire(unquoted)?.groupValues?.get(1) ?: unquoted.removeSurrounding("```")).trim()
            if (heading.matches(text.substringBefore('\n').trim())) {
                text = text.substringAfter('\n', "").trim()
            }
            if (unquoted == trimmed) text = unquote(text)
            return text.split(blankLines).map { it.trim() }.filter { it.isNotEmpty() }
                .take(length.paragraphs).joinToString("\n\n")
        }
    }
}
