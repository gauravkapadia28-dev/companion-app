package com.companionapp.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * Round 3, Phase C: selective reply context. Deterministic local shortlisting first (topics, people,
 * recency, pending commitments, resolved corrections); a decision model may then narrow an ambiguous
 * shortlist by returning allowed ids only. Selection never rewrites facts: every fact is a sentence
 * taken from the card as written, or an authoritative user correction.
 */
data class ContextFact(
    val id: String,
    val field: String,
    val label: String,
    val sentence: String,
    val tokens: Set<String> = emptySet(),
    val score: Int = 0,
    val corrected: Boolean = false,
    /** True when the fact comes from a selected catalogue pick rather than the field's prose (F-03). */
    val fromPick: Boolean = false,
)

data class ContextSelection(
    val mode: String,
    val card: String,
    val reasons: List<String>,
    val candidates: List<ContextFact>,
    val included: List<String>,
    val excluded: List<String>,
    val ambiguous: Boolean,
    internal val name: String = "",
    internal val age: String = "",
    internal val pronouns: String = "",
    internal val city: String = "",
    internal val personality: String = "",
    internal val tagLine: String = "",
    internal val castLine: String = "",
    internal val correctionLines: List<String> = emptyList(),
    internal val shapingLines: List<String> = emptyList(),
    internal val topicHints: String = "",
    /** Compact allowed topic categories sent to the decision model instead of raw words (F-05). */
    internal val topicCategories: List<String> = emptyList(),
    /** The candidate ids actually offered to a decision model; facts outside it are never dropped by omission. */
    internal val offered: List<String> = emptyList(),
    /** Names/city/companion-user tokens that must never leave the phone in a decision payload or reason. */
    internal val blocked: Set<String> = emptySet(),
) {
    val selectedFacts: List<ContextFact> get() = candidates.filter { it.id in included }
}

/** A decision model's answer, validated locally before it can change anything. */
data class DecisionReply(val include: List<String>?, val exclude: List<String>, val reasons: List<String>)

object SelectiveContext {
    /** Fields whose sentences are shortlisted for a reply, in card-text order. */
    val FIELDS = listOf(
        "work" to "Work", "home" to "Home", "family" to "Family", "friends" to "Friends",
        "values" to "Values", "interests" to "Interests", "biography" to "Life so far", "appearance" to "How you look",
    )

    /** Most shortlisted facts kept for one reply; ranking stays bounded (repair F-03). */
    private const val MAX_SELECTED_FACTS = 24
    /** Most candidates offered to the decision model in one call. */
    const val MAX_DECISION_CANDIDATES = 8

    private val GREETING_WORDS = setOf(
        "hey", "hi", "hello", "yo", "morning", "evening", "night", "sup", "around", "there", "you", "up",
        "good", "how", "whats", "lol", "haha", "ok", "okay", "fine", "cool", "nice", "great", "thanks", "thank",
        "bye", "see", "later", "what", "s", "doing", "everything", "much", "nothin", "nothing",
    )

    private val CLUSTERS = listOf(
        setOf("exam", "test", "paper", "course", "college", "student", "university",
            "revision", "subject", "term", "degree", "assignment", "homework"),
        setOf("family", "brother", "sister", "mother", "father", "parent", "parents", "sibling", "cousin", "uncle",
            "aunt", "grandmother", "grandfather", "grandparent", "relative", "relation"),
        setOf("work", "job", "office", "shift", "tutoring", "tutor", "career", "boss", "colleague", "salary", "weekends"),
        setOf("home", "flat", "house", "room", "apartment", "neighbourhood", "neighbor", "housemate", "flatmate", "roommate"),
        setOf("interest", "interests", "hobby", "hobbies", "music", "guitar", "cricket", "cooking", "book", "books",
            "reading", "podcast", "sport"),
        setOf("look", "looks", "appearance", "hair", "eyes", "glasses", "style", "clothes", "wearing"),
        setOf("value", "values", "believe", "belief", "matter", "matters", "honesty", "kindness", "honest"),
    )

    /**
     * Compact, non-identifying topic categories sent to a decision model (repair F-05): read topics are
     * mapped onto these labels; arbitrary chat words, names, emails and cities are never forwarded.
     */
    private val TOPIC_CATEGORIES = linkedMapOf(
        "study" to setOf("exam", "test", "paper", "course", "college", "student", "university", "revision",
            "subject", "term", "degree", "assignment", "homework", "class", "school", "study", "studied",
            "biology", "history", "maths", "math", "science", "english"),
        "work" to setOf("work", "job", "office", "shift", "tutoring", "tutor", "career", "boss", "colleague",
            "salary", "interview", "project", "deadline", "meeting", "client", "business", "profession"),
        "family" to setOf("family", "brother", "sister", "mother", "father", "parent", "parents", "sibling",
            "cousin", "uncle", "aunt", "grandmother", "grandfather", "grandparent", "relative", "relation"),
        "home" to setOf("home", "flat", "house", "room", "apartment", "neighbourhood", "neighbor", "housemate",
            "flatmate", "roommate", "rent", "landlord"),
        "friends" to setOf("friend", "friends", "group", "buddy", "social"),
        "interests" to setOf("interest", "interests", "hobby", "hobbies", "music", "guitar", "cricket", "cooking",
            "book", "books", "reading", "podcast", "sport", "film", "movie", "art", "baking", "pottery", "trek",
            "running", "photography", "game", "games", "knitting", "welding"),
        "appearance" to setOf("look", "looks", "appearance", "hair", "eyes", "glasses", "style", "clothes",
            "wearing", "beard", "skin"),
        "values" to setOf("value", "values", "believe", "belief", "matter", "matters", "honesty", "kindness", "honest"),
        "health" to setOf("health", "sick", "ill", "doctor", "hospital", "pain", "sleep", "tired", "anxiety",
            "anxious", "therapy", "medicine", "diet", "gym", "exercise"),
        "money" to setOf("money", "budget", "bill", "loan", "savings", "spend", "cost", "expensive", "afford"),
        "plans" to setOf("plan", "plans", "weekend", "saturday", "sunday", "meet", "visit", "travel", "trip",
            "birthday", "party", "festival", "holiday", "tomorrow", "tonight"),
        "weather" to setOf("weather", "rain", "sun", "storm", "heat", "cold", "winter", "summer", "monsoon"),
        "feelings" to setOf("feel", "feeling", "feelings", "happy", "sad", "upset", "angry", "lonely", "mood",
            "stress", "stressed", "worried", "excited"),
    )

    /** Small domain slots used for deterministic correction supersession (repair R-09). */
    private val SLOTS = listOf(
        "study" to setOf("course", "studied", "study", "degree", "major", "subject", "class", "term", "college",
            "university", "school", "biology", "history", "maths", "math", "science", "english"),
        "work" to setOf("job", "work", "worked", "career", "role", "employer", "profession", "office", "shift", "salary"),
        "home" to setOf("live", "lived", "living", "flat", "house", "home", "room", "apartment", "city", "town",
            "neighbourhood", "rent"),
        "relationship" to setOf("partner", "boyfriend", "girlfriend", "spouse", "husband", "wife", "married",
            "dating", "relationship", "divorced"),
        "name" to setOf("name", "named", "called", "nickname"),
        "family" to setOf("sister", "brother", "mother", "father", "parent", "parents", "sibling", "cousin",
            "uncle", "aunt", "family"),
        "age" to setOf("age", "born", "birthday", "old"),
        "colour" to setOf("colour", "color", "favourite", "favorite"),
        "contact" to setOf("phone", "number", "email", "address"),
    )

    /** Splits a prose field into its sentences (and lines) without changing any words. */
    fun sentences(text: String): List<String> = text.split('\n')
        .flatMap { Regex("""(?<=[.!?])\s+""").split(it.trim()) }
        .map { it.trim() }.filter { it.isNotEmpty() }

    private fun expand(tokens: Set<String>): Set<String> {
        val out = tokens.toMutableSet()
        for (cluster in CLUSTERS) if (cluster.any { it in tokens }) out += cluster
        return out
    }

    /** Compact categories for [strings] (read topics/query), never raw words, names, contact or cities. */
    fun topicCategories(strings: List<String>, hide: Set<String>): List<String> {
        val tokens = strings.flatMap { Words.tokens(it) }.toSet() - hide
        val out = linkedSetOf<String>()
        for ((category, words) in TOPIC_CATEGORIES) {
            if (words.any { w -> tokens.any { t -> t == w || Words.stem(w) == t } }) out += category
        }
        return out.toList()
    }

    private fun slotIds(text: String): Set<String> {
        val tokens = Words.tokens(text).toSet()
        return SLOTS.filter { (_, words) -> words.any { w -> tokens.any { t -> t == w || Words.stem(w) == t } } }
            .map { it.first }.toSet()
    }

    /**
     * Deterministic supersession (repair R-09): a correction hides a fact when they name the same domain slot
     * (e.g. a course correction and a course sentence), or share at least two substantive tokens other than
     * the companion/user names. No change-word heuristic and no single shared word can delete an unrelated fact.
     */
    private fun isSuperseded(factText: String, corrections: List<String>, nameTokens: Set<String>): Boolean {
        val factTokens = Words.tokens(factText).toSet() - nameTokens
        val factSlots = slotIds(factText)
        for (c in corrections) {
            val corrTokens = Words.tokens(c).toSet() - nameTokens
            if (factSlots.isNotEmpty() && factSlots.intersect(slotIds(c)).isNotEmpty()) return true
            if (factTokens.intersect(corrTokens).size >= 2) return true
        }
        return false
    }

    private fun render(
        mode: String, name: String, age: String, pronouns: String, city: String, personality: String, tagLine: String,
        facts: List<ContextFact>, castLine: String, correctionLines: List<String>, shapingLines: List<String>,
        reasons: List<String>, candidates: List<ContextFact>, included: List<String>, excluded: List<String>,
        ambiguous: Boolean, topicHints: String, offered: List<String> = emptyList(), blocked: Set<String> = emptySet(),
        categories: List<String> = emptyList(),
    ): ContextSelection {
        val text = buildString {
            fun line(l: String, v: String) { if (v.isNotBlank()) appendLine("$l: ${v.trim()}") }
            line("Name", name); line("Age", age); line("Pronouns", pronouns); line("Lives in", city)
            fun fieldLine(field: String, label: String) {
                val s = facts.filter { it.field == field }.joinToString(" ") { it.sentence }
                line(label, s)
            }
            fieldLine("work", "Work")
            fieldLine("home", "Home")
            fieldLine("family", "Family")
            fieldLine("friends", "Friends")
            if (castLine.isNotBlank()) appendLine(castLine)
            line("Personality", personality)
            if (tagLine.isNotBlank()) appendLine(tagLine)
            fieldLine("values", "Values")
            fieldLine("interests", "Interests")
            fieldLine("biography", "Life so far")
            fieldLine("appearance", "How you look")
            for (c in correctionLines) appendLine("Correction: $c")
            if (shapingLines.isNotEmpty()) appendLine("What shaped you, as it shows now:\n" + shapingLines.joinToString("\n"))
        }.trim()
        return ContextSelection(mode, text, reasons, candidates, included, excluded, ambiguous, name, age, pronouns, city,
            personality, tagLine, castLine, correctionLines, shapingLines, topicHints,
            topicCategories = categories, offered = offered, blocked = blocked)
    }

    /**
     * Deterministic local selection. [memories] supplies user-confirmed corrections (typed in, pinned or
     * never-forget): they are authoritative and supersede an older card sentence before ranking. [tagLine] is
     * the already-formatted "How it shows" line; it is stable identity and always kept.
     */
    fun select(
        card: CharacterCard, read: ReadResult, incoming: List<Message>, history: List<Message>,
        cast: List<CastMember> = emptyList(), events: List<ShapingEvent> = emptyList(),
        loops: List<OpenLoop> = emptyList(), memories: List<Memory> = emptyList(), tagLine: String = "",
        options: Map<String, OptionFile> = emptyMap(),
    ): ContextSelection {
        val name = card.name; val age = card.age; val pronouns = card.pronouns; val city = card.city
        val personality = card.personality
        val userText = incoming.joinToString(" ") { it.text }
        val userTokens = Words.tokens(userText).toSet()
        val readTokens = (read.topics.flatMap { Words.tokens(it) } + Words.tokens(read.query)).toSet()
        val greeting = read.topics.isEmpty() && read.query.isBlank() && userTokens.all { it in GREETING_WORDS }

        if (read.crisis || read.tone in setOf("serious", "heavy") || read.situation in setOf("comfort", "distress")) {
            return render("sensitive", name, age, pronouns, city, personality, tagLine, emptyList(), "", emptyList(),
                emptyList(), listOf("Sensitive moment: kept only identity and voice."), emptyList(), emptyList(), emptyList(), false, "")
        }
        if (greeting) {
            return render("greeting", name, age, pronouns, city, personality, tagLine, emptyList(), "", emptyList(),
                emptyList(), listOf("Greeting: kept only identity and voice."), emptyList(), emptyList(), emptyList(), false, "")
        }
        if (read.picture) {
            val appearance = sentences(card.appearance).mapIndexed { i, s ->
                ContextFact("appearance:$i", "appearance", "How you look", s, Words.tokens(s).toSet(), 1)
            }
            return render("photo", name, age, pronouns, city, personality, tagLine, appearance, "", emptyList(),
                emptyList(), listOf("Photo request: kept appearance only."), appearance, appearance.map { it.id }, emptyList(), false,
                displayHint(read.topics + read.query, Words.tokens(card.userName).toSet()))
        }
        return selectByTopics(card, read, incoming, history, cast, events, loops, memories, tagLine, readTokens, userTokens, card, options)
    }

    private fun fieldValue(card: CharacterCard, field: String): String = when (field) {
        "work" -> card.work; "home" -> card.home; "family" -> card.family; "friends" -> card.friends
        "values" -> card.values; "interests" -> card.interests; "biography" -> card.biography
        "appearance" -> card.appearance; else -> ""
    }

    private fun selectByTopics(
        card: CharacterCard, read: ReadResult, incoming: List<Message>, history: List<Message>,
        cast: List<CastMember>, events: List<ShapingEvent>, loops: List<OpenLoop>, memories: List<Memory>,
        tagLine: String, readTokens: Set<String>, userTokens: Set<String>, sourceCard: CharacterCard,
        options: Map<String, OptionFile>,
    ): ContextSelection {
        val name = card.name; val age = card.age; val pronouns = card.pronouns; val city = card.city
        val personality = card.personality
        val noteTokens = if (read.note.contains("correct", ignoreCase = true)) Words.tokens(read.note) else emptyList()
        val priority = readTokens + noteTokens
        val userOnly = userTokens - priority
        val expanded = expand(priority)
        val expandedUser = expand(userOnly)
        val allQuery = priority + userTokens
        val recencyTokens = history.takeLast(2).flatMap { Words.tokens(it.text) }.toSet()
        val loopTokens = loops.flatMap { Words.tokens(it.what + " " + it.dueText) }.toSet()
        val castTokens = cast.flatMap { Words.tokens(it.name) }.toSet()
        val personTokens = castTokens.filter { it in allQuery || it in expanded || it in expandedUser || it in loopTokens }.toSet()
        val corrections = memories.filter { it.source == Memory.SOURCE_YOU || it.pinned || it.neverForget }
            .map { it.text.trim() }.filter { it.isNotEmpty() }
        val relevantCorrections = corrections.filter { c ->
            val ct = Words.tokens(c).toSet(); ct.any { it in allQuery || it in expanded || it in expandedUser || it in loopTokens }
        }
        val correctionLines = relevantCorrections.map { it.replace(Regex("\\s+"), " ").take(240) }

        val blockedNames = (listOf(card.name, card.userName, card.city) + cast.map { it.name })
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val blockedTokens = blockedNames.flatMap { Words.tokens(it) }.toSet()
        val hide = Words.tokens(card.userName).toSet() + blockedTokens
        val nameTokens = blockedTokens

        val allFacts = mutableListOf<ContextFact>()
        val supersededIds = mutableListOf<String>()
        for ((field, label) in FIELDS) {
            val prose = sentences(fieldValue(card, field))
            val seen = prose.map { it.trim().lowercase() }.toMutableSet()
            prose.forEachIndexed { i, s ->
                val toks = Words.tokens(s).toSet()
                val id = "$field:$i"
                if (isSuperseded(s, relevantCorrections, nameTokens)) supersededIds += id
                else allFacts += ContextFact(id, field, label, s, toks)
            }
            // F-03: selected picks resolve to facts by stable id, independent of the (possibly short) prose summary.
            val file = options[field] ?: continue
            val order = file.parts.map { it.id }
            val picked = card.picks[field].orEmpty().mapNotNull { file.byId(it) }.distinctBy { it.id }
                .sortedWith(compareBy({ o -> order.indexOf(o.part).let { i -> if (i < 0) Int.MAX_VALUE else i } },
                    { o -> file.options.indexOf(o) }))
            for (item in picked) {
                val text = item.text.trim()
                if (text.isBlank()) continue
                val norm = text.lowercase()
                val id = "$field:pick:${item.id}"
                if (isSuperseded(text, relevantCorrections, nameTokens)) {
                    if (seen.add(norm)) supersededIds += id
                    continue
                }
                if (!seen.add(norm)) continue
                allFacts += ContextFact(id, field, label, text, Words.tokens(text).toSet(), fromPick = true)
            }
        }
        val shapingAll = events.mapNotNull { e -> e.effectNow.trim().takeIf { it.isNotBlank() }?.let { "- $it" } }
        val shapingFacts = shapingAll.mapIndexed { i, line ->
            ContextFact("shaping:$i", "shaping", "Shaped", line.removePrefix("- "), Words.tokens(line).toSet())
        }
        val scored = allFacts.map { f ->
            val s = f.tokens.count { it in expanded } * 2 + f.tokens.count { it in expandedUser } +
                f.tokens.count { it in loopTokens } * 2 + f.tokens.count { it in recencyTokens } +
                f.tokens.count { it in personTokens } * 3
            f.copy(score = s)
        }
        // A single incidental word in the user's message is not enough on its own: topic, loop, person or
        // at least two smaller signals must support a fact (one priority word scores 2). Ranking is bounded.
        val qualified = scored.filter { it.score >= 2 }
        val kept = if (qualified.size <= MAX_SELECTED_FACTS) qualified else
            qualified.sortedWith(compareByDescending<ContextFact> { it.score }.thenBy { it.id }).take(MAX_SELECTED_FACTS)
        val selected = allFacts.mapNotNull { f -> kept.firstOrNull { it.id == f.id } } // original card order
        val shapingLines = shapingFacts.filter { f -> f.tokens.any { it in expanded || it in expandedUser || it in loopTokens } }.map { f -> "- ${f.sentence}" }

        val fieldsIncluded = selected.map { it.field }.distinct()
        val fieldsExcluded = FIELDS.map { it.first }.filter { it !in fieldsIncluded &&
            (fieldValue(card, it).isNotBlank() || card.picks[it].orEmpty().isNotEmpty()) }
        val people = cast.mapNotNull { m ->
            val n = m.name.trim()
            when { n.isEmpty() -> null; m.relation.isBlank() -> n; else -> "$n, ${m.relation.trim()}" }
        }
        val wantedPeople = if (personTokens.isNotEmpty()) {
            people.filter { p -> cast.any { c -> c.name.isNotBlank() && p.startsWith(c.name.trim()) && Words.tokens(c.name).any { it in personTokens } } }
        } else if (fieldsIncluded.any { it in setOf("family", "friends", "home") }) {
            people.filter { p -> selected.any { f -> Words.tokens(p).any { t -> t in f.tokens } } }
        } else emptyList()
        val castLine = if (wantedPeople.isEmpty()) "" else "Their people: " + wantedPeople.joinToString("; ")

        val topicWords = displayHint(read.topics + read.query, hide)
        val reasons = mutableListOf<String>()
        if (selected.isEmpty()) {
            reasons += if (topicWords.isBlank()) "Nothing else was relevant, so only identity and voice were kept."
                else "Nothing in the profile matched $topicWords, so only identity and voice were kept."
        } else {
            val labels = selected.map { it.label }.distinct()
            reasons += "Kept " + labels.joinToString(" and ") + " for " + topicWords.ifBlank { "the conversation" } + "."
            if (fieldsExcluded.isNotEmpty()) {
                val exLabels = fieldsExcluded.take(4).map { id -> FIELDS.first { it.first == id }.second }
                reasons += "Left out " + exLabels.joinToString(", ") + " because they weren't relevant."
            }
        }
        if (relevantCorrections.isNotEmpty()) reasons += "A corrected fact was used instead of an older card line."
        if (personTokens.isNotEmpty()) reasons += "Kept the person mentioned."
        val topScore = selected.maxOfOrNull { it.score } ?: 0
        val ambiguous = selected.size >= 2 && selected.count { it.score == topScore } >= 2
        val selectedIds = selected.map { it.id }.toSet()
        // R-03: record every fact left out, including score-1, superseded and unselected shaping facts.
        val excluded = (allFacts.filter { it.id !in selectedIds }.map { it.id } + supersededIds +
            shapingFacts.filter { f -> "- ${f.sentence}" !in shapingLines }.map { it.id }).distinct()
        return render("topics", name, age, pronouns, city, personality, tagLine, selected, castLine, correctionLines,
            shapingLines, reasons.distinct(), selected, selected.map { it.id }, excluded, ambiguous, topicWords,
            blocked = (blockedNames + Privacy.detectProperNames(selected.joinToString(" ") { it.sentence })).toSet(),
            categories = topicCategories(read.topics + listOf(read.query), hide))
    }

    /** Short, locally derived topic words for the Why view: no contact data, user name, city or names. */
    private fun displayHint(strings: List<String>, hide: Set<String>): String =
        Words.tokens(Privacy.scrubContact(strings.joinToString(" "))).distinct()
            .filter { it !in hide && it.none { ch -> ch.isDigit() } && !it.contains('@') }
            .take(8).joinToString(", ")

    /** Parse a decision model's JSON. Null when it isn't the expected shape (local selection stays). */
    fun parseDecision(raw: String): DecisionReply? {
        val o = extractJsonObject(raw) ?: return null
        val includeEl = o["include"] as? JsonArray ?: return null
        fun strings(arr: JsonArray?): List<String> = arr?.mapNotNull { el ->
            (el as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
        }.orEmpty()
        val include = strings(includeEl)
        val exclude = strings(o["exclude"] as? JsonArray)
        val reasons = strings(o["reasons"] as? JsonArray).map { it.replace(Regex("\\s+"), " ").take(140) }.take(4)
        return DecisionReply(include, exclude, reasons)
    }

    /**
     * Apply a validated decision reply to [sel]. Unknown ids are ignored; a reply with no recognised ids
     * falls back to the local selection; exclude never removes a corrected fact (corrections are not
     * candidates at all, they are authoritative lines that stay). Facts themselves are never rewritten.
     */
    fun applyDecision(sel: ContextSelection, reply: DecisionReply): ContextSelection {
        val allowed = sel.candidates.associateBy { it.id }
        val offered = sel.offered.toSet().ifEmpty { sel.candidates.map { it.id }.toSet() }
        val validInclude = reply.include.orEmpty().filter { it in allowed && it in offered }.distinct()
        if (reply.include == null || validInclude.isEmpty()) {
            return sel.copy(reasons = sel.reasons + "The decision model's answer wasn't usable, so the local choice stayed.")
        }
        val excluded = reply.exclude.filter { it in offered }.toSet()
        val chosenIds = validInclude.toSet() - excluded
        if (chosenIds.isEmpty()) {
            return sel.copy(reasons = sel.reasons + "The decision model's answer wasn't usable, so the local choice stayed.")
        }
        // Facts that were never offered are kept (the model cannot delete unseen facts by omission), and a
        // correction line stays authoritative through correctionLines. Facts themselves are never rewritten.
        val chosen = sel.candidates.filter { (it.id in chosenIds || it.id !in offered) && !it.corrected }
        if (chosen.none { it.id in chosenIds }) {
            return sel.copy(reasons = sel.reasons + "The decision model's answer wasn't usable, so the local choice stayed.")
        }
        // Never persist a provider's free-form explanation (it can echo arbitrary input).
        val fields = chosen.map { it.label }.distinct().joinToString(", ")
        val reasons = sel.reasons.filterNot { it.startsWith("Kept ") && " for " in it } +
            "Kept $fields for " + sel.topicHints.ifBlank { "the conversation" } + "."
        val chosenSet = chosen.map { it.id }.toSet()
        return render(sel.mode, sel.name, sel.age, sel.pronouns, sel.city, sel.personality, sel.tagLine, chosen, sel.castLine,
            sel.correctionLines, sel.shapingLines, reasons.distinct(), sel.candidates,
            chosen.map { it.id }, (sel.excluded + sel.candidates.filter { it.id !in chosenSet }.map { it.id }).distinct(), false, sel.topicHints,
            offered = sel.offered, blocked = sel.blocked, categories = sel.topicCategories)
    }

    /**
     * The decision model sees compact allowed topic categories, opaque local fact ids, field labels and
     * limited non-identifying attributes only (repair F-05): never raw chat, corrections, profile sentences,
     * names, contact details, memories, images or keys.
     */
    fun decisionMessages(sel: ContextSelection, userName: String): List<ChatMessage> {
        val system = "You help choose which profile facts a companion should keep in mind for one reply. " +
            "Reply with only a JSON object: {\"include\":[\"<id>\"],\"exclude\":[\"<id>\"]}. " +
            "Use only the ids listed. Never invent facts and never write the reply."
        val blocked = sel.blocked + listOf(userName).filter { it.isNotBlank() }
        val offered = sel.offered.mapNotNull { id -> sel.candidates.firstOrNull { it.id == id } }
        val user = buildString {
            appendLine("TOPIC CATEGORIES: " + sel.topicCategories.ifEmpty { listOf("general") }.joinToString(", "))
            appendLine("CANDIDATE PROFILE ITEMS:")
            offered.forEach { f ->
                val attrs = Privacy.safeAttributes(f.sentence, blocked)
                appendLine("- ${f.id} | ${f.label} | $attrs")
            }
            append("Choose which of these profile items to keep for the reply. Reply with JSON only.")
        }
        return listOf(ChatMessage("system", system), ChatMessage("user", user))
    }

    /**
     * The candidates that can be described safely for a decision call (non-blank attributes), up to
     * [MAX_DECISION_CANDIDATES]. Null/under two means the safe payload loses meaning: keep the local choice.
     */
    fun offeredCandidates(sel: ContextSelection, userName: String): List<ContextFact> {
        val blocked = sel.blocked + listOf(userName).filter { it.isNotBlank() }
        return sel.candidates
            .sortedWith(compareByDescending<ContextFact> { it.score }.thenBy { it.id })
            .filter { Privacy.safeAttributes(it.sentence, blocked).isNotBlank() }
            .take(MAX_DECISION_CANDIDATES)
    }
}

/** Deterministic local selection with this engine's tags, people, shaping events, loops and memories. */
fun CompanionEngine.selectiveContextLocal(
    card: CharacterCard, read: ReadResult, incoming: List<Message>, history: List<Message>,
): ContextSelection {
    val labels = tagVocab.parse(card.tags)
    val tagLine = if (labels.isEmpty()) "" else "How it shows: " + tagVocab.phrases(labels).joinToString(" ")
    return SelectiveContext.select(
        card, read, incoming, history,
        cast = runCatching { life.records.cast() }.getOrDefault(emptyList()),
        events = runCatching { shaping.all() }.getOrDefault(emptyList()),
        loops = runCatching { loops.open().take(8) }.getOrDefault(emptyList()),
        memories = store.memories(),
        tagLine = tagLine,
        options = runCatching { behaviour().options }.getOrDefault(emptyMap()),
    )
}

/**
 * Selective context for one exchange: local deterministic choice first; only when the shortlist is
 * ambiguous (several competing candidate facts) a decision model may narrow it within budget. Any timeout,
 * malformed reply or unknown ids fall back to the local selection.
 */
suspend fun CompanionEngine.selectiveContext(
    card: CharacterCard, read: ReadResult, incoming: List<Message>, history: List<Message>,
): ContextSelection {
    val local = selectiveContextLocal(card, read, incoming, history)
    if (!local.ambiguous || local.candidates.size < 2) return local
    val who = userName(card)
    // Only candidates with safe, non-identifying attributes are offered; if the safe payload loses meaning,
    // the local deterministic choice stays (repair F-05).
    val offered = SelectiveContext.offeredCandidates(local, who)
    if (offered.size < 2) {
        return local.copy(reasons = local.reasons + "The safe decision payload had too little to judge, so the local choice stayed.")
    }
    val prepared = local.copy(offered = offered.map { it.id })
    val messages = SelectiveContext.decisionMessages(prepared, who)
    val raw = try {
        router.callDecision(messages).text
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    val reply = raw?.let { SelectiveContext.parseDecision(it) }
        ?: return local.copy(reasons = local.reasons + "The decision model wasn't available, so the local choice stayed.")
    return SelectiveContext.applyDecision(prepared, reply)
}
