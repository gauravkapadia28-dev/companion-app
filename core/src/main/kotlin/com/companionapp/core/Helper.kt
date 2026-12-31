package com.companionapp.core

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

enum class HelpAction { IDEAS, FILL, ORGANISE, FIX }

/** The draft being edited. [hours] is null where hours can't be saved yet, as before the companion exists. */
data class HelpProfile(val card: CharacterCard, val hours: RoutineDraft? = null)

/** What the phone knows besides the draft. [people] holds the current names of linked people by ID. */
class HelpCatalogue(
    val options: Map<String, OptionFile> = emptyMap(),
    val week: WeekContent = WeekContent.EMPTY,
    val tags: List<Tag> = emptyList(),
    val people: Map<String, String> = emptyMap(),
    val keptConflicts: Set<String> = emptySet(),
)

enum class SpotKind { ANSWER, DETAIL, FIELD, ACTIVITIES, ACTIVITY, QUESTION, HOURS }

/**
 * One place a suggestion may go, by ID. [value] is what is there, [items] the separate things in it, and
 * [stamp] changes whenever a suggestion to replace it would be out of date. [parents] are the IDs above it.
 */
@Serializable
data class HelpSpot(
    val id: String,
    val kind: SpotKind,
    val topic: String,
    val label: String,
    val path: String,
    val value: String = "",
    val items: List<String> = emptyList(),
    val parents: List<String> = emptyList(),
    val stamp: String = value,
)

object HelpSpots {
    const val ACTIVITIES = "activities"
    const val NEW_HOURS = "hours:new"
    const val BIO = "answer:biography"

    /** Answers by topic. The Bio is listed once, under Life story. */
    private val ANSWERS: Map<Entry.Topic, List<String>> = mapOf(
        Entry.Topic.BASICS to listOf("name", "age", "pronouns"),
        Entry.Topic.RELATIONSHIP to listOf("relationship", "userName", "meeting"),
        Entry.Topic.LOOKS to listOf("appearance"),
        Entry.Topic.LIFE_SO_FAR to listOf("biography"),
        Entry.Topic.HOME to listOf("city", "home"),
        Entry.Topic.PERSONALITY to listOf("personality"),
        Entry.Topic.VALUES to listOf("values"),
        Entry.Topic.FRIENDS to listOf("friends"),
        Entry.Topic.FAMILY to listOf("family"),
        Entry.Topic.INTERESTS to listOf("interests"),
        Entry.Topic.WEEK to listOf("work"),
        Entry.Topic.HOW_THEY_TEXT to listOf("samples", "neverWords", "neverDo"),
    )

    /** Answers that hold one thing, so a second one replaces the first. */
    val SINGLE = setOf("name", "age", "pronouns", "userName", "city", "relationship")

    fun answerId(field: String) = "answer:$field"
    fun field(spotId: String) = spotId.removePrefix("answer:")

    fun answer(card: CharacterCard, field: String): String = when (field) {
        "samples" -> card.samples; "neverWords" -> card.neverWords; "neverDo" -> card.neverDo
        else -> SuggestFields.value(card, field)
    }

    fun setAnswer(card: CharacterCard, field: String, value: String): CharacterCard = when (field) {
        "samples" -> card.copy(samples = value); "neverWords" -> card.copy(neverWords = value)
        "neverDo" -> card.copy(neverDo = value)
        else -> SuggestFields.apply(card, field, value)
    }

    /** The week as saved, or the older setup under the IDs its first save would give it. */
    fun week(card: CharacterCard, catalogue: HelpCatalogue): WeekPlan =
        card.week ?: WeekLegacy.materialize(WeekLegacy.preview(card, catalogue.week, catalogue.options))

    fun title(a: WeekActivity) = if (a.label.isBlank()) a.title else "${a.title} · ${a.label}"

    fun all(profile: HelpProfile, catalogue: HelpCatalogue): List<HelpSpot> = buildList {
        val card = profile.card
        for ((topic, fields) in ANSWERS) for (field in fields) {
            val value = answer(card, field)
            val label = HistoryText.fieldLabel(field)
            add(HelpSpot(answerId(field), SpotKind.ANSWER, topic.name, label, "${topic.title} › $label", value,
                listOf(value).filter { it.isNotBlank() },
                stamp = listOf(value, card.picks[field].orEmpty().joinToString(","), field in card.preferNotToSay).joinToString("\u0001")))
        }
        for (f in card.profileFields) {
            val entries = ProfileDetails.contents(card, f.id).entries
            add(HelpSpot("field:${f.id}", SpotKind.FIELD, ProfileDetails.topicOf(card, f.id), f.label,
                ProfileDetails.location(card, f.id), entries.joinToString("; ") { it.text }, entries.map { it.text },
                ProfileDetails.path(card, f.id).map { it.id }.dropLast(1)))
        }
        for (e in card.profileEntries.filterNot { it.attributionPending }) {
            add(HelpSpot("detail:${e.id}", SpotKind.DETAIL, ProfileDetails.topicOf(card, e.fieldId), e.text,
                ProfileDetails.location(card, e.fieldId), e.text, listOf(e.text),
                ProfileDetails.path(card, e.fieldId).map { it.id }, "${e.version}\u0001${e.text}"))
        }
        val topic = Entry.Topic.WEEK
        val plan = week(card, catalogue)
        add(HelpSpot(ACTIVITIES, SpotKind.ACTIVITIES, topic.name, "What fills their week", "${topic.title} › What fills their week",
            plan.activities.joinToString("; ") { title(it) }, plan.activities.map { title(it) }))
        // Until the older setup is first saved its IDs aren't fixed, so any change to it makes them a new set.
        val origin = if (card.week == null) card.picks["work"].orEmpty().joinToString(",", "setup:") else ""
        for (a in plan.activities) {
            val name = title(a)
            val stamp = listOf(origin, a.kind, a.past).joinToString("\u0001")
            add(HelpSpot("activity:${a.id}", SpotKind.ACTIVITY, topic.name, name, "${topic.title} › $name", name, stamp = stamp))
            if (a.past) continue
            for (q in catalogue.week.questions.filter { it.kind == a.kind }) {
                val said = a.choices.filter { it.questionId == q.id }.map { it.meaning.ifBlank { it.label } } +
                    a.custom.filter { it.questionId == q.id }.map { it.text }
                add(HelpSpot("question:${a.id}:${q.id}", SpotKind.QUESTION, topic.name, "$name: ${q.label}",
                    "${topic.title} › $name › ${q.label}", said.joinToString("; "), said, listOf(a.id), stamp))
            }
            val blocks = profile.hours?.let { WeekRoutine.refs(a.id, it.routine, it.links).map { ref -> ref.label } }.orEmpty()
            add(HelpSpot("hours:${a.id}", SpotKind.HOURS, Entry.Topic.ROUTINE.name, "Hours for $name",
                "${Entry.Topic.ROUTINE.title} › $name", blocks.joinToString("; "), blocks, listOf(a.id),
                listOf(stamp, profile.hours?.links?.modeFor(a.id).orEmpty(), blocks.joinToString("; ")).joinToString("\u0001")))
        }
        add(HelpSpot(NEW_HOURS, SpotKind.HOURS, Entry.Topic.ROUTINE.name, "Hours for a new activity",
            "${Entry.Topic.ROUTINE.title} › New activity"))
    }
}

/**
 * What the person asked for. [topics] and [places] narrow where suggestions may go; [source] is the answer or
 * detail to read, or only [within] it. [rewrite] are filled answers they agreed may be changed.
 */
@Serializable
data class HelpAsk(
    val action: HelpAction,
    val topics: Set<String> = emptySet(),
    val places: Set<String> = emptySet(),
    val question: String = "",
    val source: String = "",
    val within: BioPassage? = null,
    val rewrite: Set<String> = emptySet(),
    /** Also bring back suggestions they dismissed before. */
    val evenDismissed: Boolean = false,
)

/** One titled piece of what is sent. */
@Serializable
data class HelpPart(val title: String, val text: String)

/** The whole request as data. "What will be shared" shows [parts], and [messages] sends those and nothing else. */
@Serializable
data class HelpRequest(
    val id: String, val ask: HelpAsk, val spots: List<HelpSpot>, val parts: List<HelpPart>,
    /** Written answers and details by place ID, to find where a quote comes from. All of it is in [parts]. */
    val sources: Map<String, String> = emptyMap(),
) {
    val messages: List<ChatMessage> get() = listOf(
        ChatMessage("system", parts.first().text),
        ChatMessage("user", parts.drop(1).joinToString("\n\n") { "${it.title.uppercase()}\n${it.text}" }),
    )

    /** The existing jobs carry the model, privacy and price settings, so an older behaviour release still works. */
    val job: String get() = if (ask.action == HelpAction.IDEAS) "field_suggest" else "fill_rest"
}

sealed interface HelpBuild {
    data class Ready(val request: HelpRequest) : HelpBuild
    /** Too much to read in one go. The text from [readTo] on would go unread, so nothing is sent. */
    data class TooLong(val words: Int, val limit: Int, val readTo: Int) : HelpBuild
    data class Nothing(val message: String) : HelpBuild
}

object HelpRequests {
    /** The Bio's own limit, so a Bio that can be saved can always be read whole. */
    val READ_WORDS = ProfileLimits.WORDS.getValue("biography")
    private const val CONTEXT_TOKENS = 6_000

    /**
     * Builds from the draft alone: there is nowhere here for chats, memories or summaries to come in.
     * [leaveAlone] are topics they asked to be left alone, and [offered] what was already suggested.
     */
    fun build(id: String, ask: HelpAsk, profile: HelpProfile, catalogue: HelpCatalogue, system: String,
              leaveAlone: Set<String> = emptySet(), offered: List<String> = emptyList()): HelpBuild {
        val card = profile.card
        val all = HelpSpots.all(profile, catalogue)
        val source = all.firstOrNull { it.id == ask.source }
        if (ask.source.isNotEmpty() && source == null) return HelpBuild.Nothing("That text isn't there any more.")
        var text = source?.value.orEmpty()
        if (ask.within != null) {
            val at = BioPassages.resolve(text, ask.within) as? PassageState.Found
                ?: return HelpBuild.Nothing("The words you selected have changed. Select them again.")
            text = text.substring(at.start, at.end)
        }
        if (ask.action == HelpAction.ORGANISE && text.isBlank()) return HelpBuild.Nothing("There's nothing written here to organise yet.")
        if (ask.action == HelpAction.FIX && ask.question.isBlank() && text.isBlank()) return HelpBuild.Nothing("Say what needs fixing.")
        for (t in listOf(text, ask.question)) {
            val words = ProfileLimits.count(t)
            if (words > READ_WORDS) return HelpBuild.TooLong(words, READ_WORDS, endOfWord(t, READ_WORDS))
        }

        val spots = all.filter { s ->
            val asked = s.id in ask.places
            val field = HelpSpots.field(s.id)
            when {
                s.topic in leaveAlone -> false
                s.kind == SpotKind.ANSWER && field in card.preferNotToSay -> false
                ask.places.isNotEmpty() && !asked -> false
                ask.topics.isNotEmpty() && s.topic !in ask.topics && !asked -> false
                asked || ask.action == HelpAction.FIX -> true
                ask.action == HelpAction.ORGANISE -> s.id != ask.source
                s.kind == SpotKind.ANSWER -> s.id in ask.rewrite || (s.value.isBlank() && card.picks[field].orEmpty().isEmpty())
                s.kind == SpotKind.DETAIL || s.kind == SpotKind.ACTIVITY -> s.id in ask.rewrite
                s.kind == SpotKind.QUESTION -> s.value.isBlank()
                else -> true
            }
        }
        if (spots.isEmpty()) {
            val left = ask.topics.isNotEmpty() && ask.topics.all { it in leaveAlone }
            return HelpBuild.Nothing(if (left) "You asked to leave this topic alone. Ask about it again to get suggestions."
                else "Everything here is filled in already.")
        }

        val contextCard = sanitizeForContext(card, leaveAlone)
        val parts = buildList {
            add(HelpPart("Instructions", system))
            add(HelpPart("Task", listOf(task(ask), ask.question.trim()).filter { it.isNotEmpty() }.joinToString("\n")))
            add(HelpPart("The profile so far", suggestContext(contextCard, catalogue.tags, emptyList(), emptyList(), catalogue.options,
                catalogue.week, keptConflicts = catalogue.keptConflicts, maxTokens = CONTEXT_TOKENS)))
            details(card, catalogue, leaveAlone)?.let { add(HelpPart("Saved details", it)) }
            if (text.isNotBlank()) add(HelpPart("Text to read: ${source?.label}", text))
            add(HelpPart("Places", spots.joinToString("\n") { s ->
                "${s.id} | ${s.path}" + if (s.value.isBlank()) " | empty" else " | now: ${s.value.replace(Regex("\\s+"), " ").take(300)}"
            }))
            if (offered.isNotEmpty()) add(HelpPart("Already suggested, don't repeat", offered.distinct().joinToString("\n") { "- $it" }))
        }
        return HelpBuild.Ready(HelpRequest(id, ask, spots, parts,
            all.filter { (it.kind == SpotKind.ANSWER || it.kind == SpotKind.DETAIL) && it.value.isNotBlank() }.associate { it.id to it.value }))
    }

    private fun task(ask: HelpAsk): String = when (ask.action) {
        HelpAction.IDEAS -> "Offer up to six different ideas for the places listed, each as its own row." +
            if (ask.within != null) " Replace only the words in the text to read." else ""
        HelpAction.FILL -> "Suggest one fitting answer for each place listed that applies. Reuse what the material says and quote it; anything else is an idea with an empty quote. Never contradict an answer that is already there."
        HelpAction.ORGANISE -> "Read all of the text, to its last sentence, and sort what it says into the places listed. Every row needs a quote from the text. Suggest nothing the text doesn't say, and nothing that is already there."
        HelpAction.FIX -> "Change only what is mistaken or has stopped being true, and whatever depends on it. Tell a mistake from a change over time."
    }

    private fun sanitizeForContext(card: CharacterCard, leaveAlone: Set<String>): CharacterCard {
        val blockedFields = buildSet {
            addAll(card.preferNotToSay)
            for (t in leaveAlone) {
                val topic = Entry.Topic.of(t) ?: continue
                when (topic) {
                    Entry.Topic.BASICS -> addAll(listOf("name", "age", "gender", "pronouns"))
                    Entry.Topic.RELATIONSHIP -> addAll(listOf("relationship", "userName", "meeting"))
                    Entry.Topic.LOOKS -> add("appearance")
                    Entry.Topic.LIFE_SO_FAR -> add("biography")
                    Entry.Topic.HOME -> addAll(listOf("city", "home"))
                    Entry.Topic.PERSONALITY -> add("personality")
                    Entry.Topic.VALUES -> add("values")
                    Entry.Topic.FRIENDS -> add("friends")
                    Entry.Topic.FAMILY -> add("family")
                    Entry.Topic.INTERESTS -> add("interests")
                    Entry.Topic.WEEK -> add("work")
                    Entry.Topic.HOW_THEY_TEXT -> addAll(listOf("samples", "neverWords", "neverDo"))
                    Entry.Topic.ROUTINE -> Unit
                }
            }
        }
        if (blockedFields.isEmpty()) return card
        var next = card
        for (f in blockedFields) {
            next = when (f) {
                "name" -> next.copy(name = "")
                "age" -> next.copy(age = "")
                "gender" -> next.copy(gender = "")
                "pronouns" -> next.copy(pronouns = "")
                "relationship" -> next.copy(relationship = "")
                "userName" -> next.copy(userName = "")
                "meeting" -> next.copy(meeting = "")
                "appearance" -> next.copy(appearance = "")
                "biography" -> next.copy(biography = "")
                "city" -> next.copy(city = "")
                "home" -> next.copy(home = "")
                "personality" -> next.copy(personality = "")
                "values" -> next.copy(values = "")
                "friends" -> next.copy(friends = "")
                "family" -> next.copy(family = "")
                "interests" -> next.copy(interests = "")
                "work" -> next.copy(work = "")
                "samples" -> next.copy(samples = "")
                "neverWords" -> next.copy(neverWords = "")
                "neverDo" -> next.copy(neverDo = "")
                else -> next
            }
        }
        next = next.copy(
            picks = next.picks.filterKeys { it !in blockedFields },
            additionalDetails = next.additionalDetails.filterKeys { it !in blockedFields },
            homes = if ("HOME" in leaveAlone) emptyList() else next.homes,
            interestEntries = if ("INTERESTS" in leaveAlone) emptyList() else next.interestEntries,
            tags = if ("PERSONALITY" in leaveAlone) "" else next.tags,
        )
        return next
    }

    private fun details(card: CharacterCard, catalogue: HelpCatalogue, leaveAlone: Set<String>): String? = card.profileEntries
        .filterNot { it.attributionPending || ProfileDetails.topicOf(card, it.fieldId) in leaveAlone }
        .joinToString("\n") { e ->
            buildString {
                append("- ${ProfileDetails.location(card, e.fieldId)}: ${e.text}")
                if (e.note.isNotBlank()) append(" Note: ${e.note}")
                e.links.filter { it.kind == LinkKind.PERSON }.mapNotNull { catalogue.people[it.targetId] }.takeIf { it.isNotEmpty() }
                    ?.let { append(" About ${it.joinToString(", ")}.") }
                e.earlier.forEach { append(if (it.change == WordingChange.PREVIOUSLY) " (Before: ${it.text})" else " (Never true: ${it.text})") }
            }
        }.ifBlank { null }

    private fun endOfWord(text: String, n: Int): Int = Regex("\\S+").findAll(text)
        .filter { w -> w.value.any { it.isLetterOrDigit() } }.elementAtOrNull(n - 1)?.range?.last?.plus(1) ?: text.length
}

sealed interface HelpOutcome {
    /** The draft changed after the preview. Nothing was sent; show [build] and let them ask again. */
    data class Changed(val build: HelpBuild) : HelpOutcome
    /** How many suggestions are ready to look at. */
    data class Ready(val rows: Int) : HelpOutcome
    /** The answer couldn't be used. */
    data object Unreadable : HelpOutcome
    /** Cancelled or replaced by a newer request; its answer was ignored. */
    data object Ignored : HelpOutcome
    /** The answer is here but couldn't be saved; [HelperReviews.saveAgain] needs no new request. */
    data object NotSaved : HelpOutcome
}

fun CompanionEngine.helpCatalogue(): HelpCatalogue = HelpCatalogue(
    runCatching { behaviour().options }.getOrDefault(emptyMap()),
    runCatching { behaviour().weekContent }.getOrDefault(WeekContent.EMPTY),
    behaviour().tags.tags,
    runCatching { life.records.people().flatMap { p -> p.allIds.map { it to p.name } }.toMap() }.getOrDefault(emptyMap()),
    runCatching { ConflictLedger.read(store) }.getOrDefault(emptySet()),
)

/** The request [ask] would send now, for the preview. Makes no call. */
fun CompanionEngine.helpRequest(reviews: HelperReviews, ask: HelpAsk, profile: HelpProfile): HelpBuild = HelpRequests.build(
    reviews.nextRequestId(), ask, profile, helpCatalogue(),
    fill(behaviour().prompt("helper_system"), mapOf("name" to profile.card.name.ifBlank { "the companion" })),
    reviews.leaveAlone, reviews.offered(ask.places),
)

/**
 * Sends exactly [request] to the In-app help service, and only if the draft still gives the same one.
 * A reached limit, a missing service or a failed call is thrown for the screen to show; the question is kept.
 */
suspend fun CompanionEngine.askHelper(reviews: HelperReviews, request: HelpRequest, profile: () -> HelpProfile): HelpOutcome {
    val before = profile()
    val again = helpRequest(reviews, request.ask, before)
    val sent = (again as? HelpBuild.Ready)?.request
    if (sent == null || sent.parts != request.parts || sent.spots != request.spots) return HelpOutcome.Changed(again)
    reviews.begin(sent, before)
    val answer = try {
        router.call(sent.job, sent.messages, maxTokensOverride = 1_800).text
    } catch (e: CancellationException) {
        reviews.cancel(sent.id)
        throw e
    } catch (e: Exception) {
        reviews.failed(sent.id)
        throw e
    }
    return reviews.receive(sent.id, answer, profile())
}
