package com.companionapp.core

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Someone who shares a home. The link is by person ID; [name] is what was written before anyone was linked. */
@Serializable
data class HomePerson(
    val personId: String = "",
    val name: String = "",
    val from: String = "",
    val until: String = "",
    /** They moved out, with or without a date. */
    val left: Boolean = false,
)

/** Something that belongs to a home, like a balcony or a pot of basil. */
@Serializable
data class HomeDetail(
    val id: String,
    val text: String,
    /** The home it moved on to. */
    val movedTo: String = "",
    /** They have moved and nobody has said whether this came along. */
    val unsure: Boolean = false,
)

/** One home. [start] and [end] are the first and last day they live there; blank is unknown or open. */
@Serializable
data class Home(
    val id: String,
    /** Their own description, such as "the flat above the market". */
    val label: String = "",
    val city: String = "",
    val people: List<HomePerson> = emptyList(),
    val details: List<HomeDetail> = emptyList(),
    val start: String = "",
    val end: String = "",
    /** A rough pattern in the user's words, such as "in the holidays". */
    val whenText: String = "",
    /** They no longer live there and the last day isn't known. */
    val former: Boolean = false,
    /** The highest number a detail here has used. */
    val retiredDetailNumber: Int = 0,
    val movedInYear: Int? = null,
    val movedInMonth: Int? = null,
) {
    val name: String get() = label.ifBlank { city.ifBlank { "Home" } }

    fun durationLabel(currentYear: Int): String? = movedInYear?.let { y ->
        val years = (currentYear - y).coerceAtLeast(0)
        when (years) {
            0 -> "Moved in $y"
            1 -> "Moved in $y (1 year)"
            else -> "Moved in $y ($years years)"
        }
    }
}

/** The card after a change to their homes, or why it can't be made. What was typed stays with the caller. */
data class HomesResult(val after: CharacterCard? = null, val lines: List<String> = emptyList(), val problem: String? = null) {
    val ok: Boolean get() = after != null
}

/**
 * Where they live and where they are staying. A card with no saved homes has the one its city names. While a home is
 * current the card's city follows it, so everything that reads the city agrees with the homes.
 */
object Homes {
    private const val PREFIX = "home_"
    private const val KEY_LAST = "homes.last_number"
    const val REVERSED = "It ends before it starts."
    const val BAD_DATE = "Dates look like 2026-12-20."

    fun of(card: CharacterCard): List<Home> = card.homes.ifEmpty {
        if (card.city.isBlank()) emptyList() else listOf(Home(PREFIX + "1", city = card.city.trim()))
    }

    private fun covers(h: Home, d: LocalDate): Boolean = !h.former &&
        (Occurrences.date(h.start)?.let { d >= it } ?: true) && (Occurrences.date(h.end)?.let { d <= it } ?: true)

    fun on(card: CharacterCard, d: LocalDate): List<Home> = of(card).filter { covers(it, d) }

    /** The home city on [d], or blank when the homes don't settle it. */
    fun cityOn(card: CharacterCard, d: LocalDate): String {
        if (card.homes.isEmpty()) return card.city.trim()
        val now = on(card, d)
        if (now.isNotEmpty()) return now.map { it.city.trim() }.distinctBy { it.lowercase() }.singleOrNull().orEmpty()
        // Nothing follows the last home yet, so the city written on the card is all there is.
        return if (card.homes.all { it.former || (Occurrences.date(it.end)?.let { e -> d > e } ?: false) }) card.city.trim() else ""
    }

    /** The card with its city brought in line with the home that is current on [d]. */
    fun today(card: CharacterCard, d: LocalDate): CharacterCard {
        if (card.homes.isEmpty()) return card
        val city = on(card, d).singleOrNull()?.city?.trim() ?: return card
        return if (city == card.city) card else card.copy(city = city)
    }

    /** A city changed on its own corrects the current home; it never invents a move. */
    fun followCity(before: CharacterCard, after: CharacterCard, d: LocalDate): CharacterCard {
        if (before.city == after.city || after.homes.isEmpty() || before.homes != after.homes) return after
        val current = on(after, d).singleOrNull() ?: return after
        return after.copy(homes = after.homes.map { if (it.id == current.id) it.copy(city = after.city.trim()) else it })
    }

    private fun highest(card: CharacterCard) = of(card).mapNotNull { it.id.removePrefix(PREFIX).toIntOrNull() }.maxOrNull() ?: 0

    /** Undo puts an older list back whole, so used numbers are kept outside the card. */
    fun reserveIds(store: Store, card: CharacterCard) {
        val high = if (card.homes.isEmpty()) 0 else highest(card)
        if (high > (store.get(KEY_LAST)?.toIntOrNull() ?: 0)) store.put(KEY_LAST, high.toString())
    }

    private fun nextId(store: Store, card: CharacterCard) = PREFIX + (maxOf(highest(card), store.get(KEY_LAST)?.toIntOrNull() ?: 0) + 1)

    /** Null when both dates are blank or readable and in order. */
    fun dateProblem(start: String, end: String): String? {
        val s = Occurrences.date(start); val e = Occurrences.date(end)
        return when {
            (start.isNotBlank() && s == null) || (end.isNotBlank() && e == null) -> BAD_DATE
            s != null && e != null && e < s -> REVERSED
            else -> null
        }
    }

    fun stayProblem(p: LocationPeriod): String? = when {
        p.place.isBlank() -> "Where are they going?"
        p.start.isBlank() || p.end.isBlank() -> BAD_DATE
        else -> dateProblem(p.start, p.end)
    }

    /** One more home beside the ones they have. */
    fun add(store: Store, card: CharacterCard, home: Home, d: LocalDate): HomesResult {
        dateProblem(home.start, home.end)?.let { return HomesResult(problem = it) }
        val next = numbered(home.copy(id = nextId(store, card)))
        return HomesResult(today(card.copy(homes = of(card) + next), d), listOf("${next.name} is added. Their other homes stay."))
    }

    /** Corrects one home in place: it was always so, and nobody moved. */
    fun correct(card: CharacterCard, homeId: String, d: LocalDate, change: (Home) -> Home): HomesResult {
        val old = of(card).firstOrNull { it.id == homeId } ?: return HomesResult(problem = "That home is no longer there.")
        val next = numbered(change(old).copy(id = old.id, retiredDetailNumber = old.retiredDetailNumber), old)
        dateProblem(next.start, next.end)?.let { return HomesResult(problem = it) }
        next.people.firstNotNullOfOrNull { dateProblem(it.from, it.until) }?.let { return HomesResult(problem = it) }
        return HomesResult(today(card.copy(homes = of(card).map { if (it.id == homeId) next else it }), d),
            listOf(if (old.city != next.city) "${old.city.ifBlank { "The city" }} was a mistake: this home is in ${next.city.ifBlank { "a place nobody has named" }}." else "${next.name} is corrected."))
    }

    /** Gives new details an ID that no earlier detail of this home had. */
    private fun numbered(h: Home, old: Home? = null): Home {
        fun n(x: HomeDetail) = x.id.removePrefix("${h.id}_d").toIntOrNull() ?: 0
        var high = maxOf(h.retiredDetailNumber, (h.details + old?.details.orEmpty()).maxOfOrNull(::n) ?: 0)
        val seen = mutableSetOf<String>()
        val details = h.details.map { x -> if (n(x) > 0 && seen.add(x.id)) x else x.copy(id = "${h.id}_d${++high}") }
        return h.copy(details = details, retiredDetailNumber = high)
    }

    /**
     * They moved from [fromId] on [date], the first day in [to]. [came] and [stayed] name the details the user settled;
     * the rest stay open. Whoever shared the old home keeps that time there and nothing is said about where they went.
     */
    fun move(
        store: Store, card: CharacterCard, fromId: String, date: LocalDate, to: Home, d: LocalDate,
        came: Set<String> = emptySet(), stayed: Set<String> = emptySet(),
    ): HomesResult {
        val from = of(card).firstOrNull { it.id == fromId } ?: return HomesResult(problem = "That home is no longer there.")
        val last = date.minusDays(1)
        if (Occurrences.date(from.start)?.let { last < it } == true) return HomesResult(problem = "That's before they moved in.")
        if (Occurrences.date(from.end)?.let { date > it.plusDays(1) } == true || from.former) return HomesResult(problem = "They had already left by then.")
        dateProblem(date.toString(), to.end)?.let { return HomesResult(problem = it) }
        val id = nextId(store, card)
        val open = from.details.filter { it.movedTo.isBlank() }
        val next = numbered(to.copy(id = id, start = date.toString(), former = false,
            details = to.details + open.filter { it.id in came }.map { HomeDetail("", it.text) }))
        val left = from.copy(end = last.toString(), details = from.details.map {
            when {
                it.movedTo.isNotBlank() -> it
                it.id in came -> it.copy(movedTo = id, unsure = false)
                else -> it.copy(unsure = it.id !in stayed)
            }
        })
        val unsure = left.details.filter { it.unsure }
        return HomesResult(today(card.copy(homes = of(card).map { if (it.id == fromId) left else it } + next), d), buildList {
            add("${from.name} becomes a former home after ${pretty(last)}. ${next.name} is home from ${pretty(date)}.")
            if (unsure.isNotEmpty()) add("Did these come along? " + unsure.joinToString("; ") { it.text })
            if (from.people.any { !it.left }) add("Where the people who shared it live now is left open.")
        })
    }

    /** Answers whether something came along after a move. */
    fun settle(card: CharacterCard, homeId: String, detailId: String, movedTo: String?): HomesResult {
        val homes = of(card)
        val detail = homes.firstOrNull { it.id == homeId }?.details?.firstOrNull { it.id == detailId }
            ?: return HomesResult(problem = "That detail is no longer there.")
        if (movedTo != null && homes.none { it.id == movedTo }) return HomesResult(problem = "That home is no longer there.")
        return HomesResult(card.copy(homes = homes.map { h ->
            when (h.id) {
                homeId -> h.copy(details = h.details.map { if (it.id == detailId) it.copy(unsure = false, movedTo = movedTo.orEmpty()) else it })
                movedTo -> numbered(h.copy(details = h.details + HomeDetail("", detail.text)))
                else -> h
            }
        }))
    }

    /** The commitments a stay would miss, for the user to skip or keep one by one. Those that work from anywhere aren't here. */
    fun missed(stay: LocationPeriod, t: Timetable): List<Occurrence> {
        val from = Occurrences.date(stay.start) ?: return emptyList()
        val to = Occurrences.date(stay.end) ?: return emptyList()
        return generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.take(60).flatMap { t.startingOn(it) }
            .filter { it.block.kind != "sleep" && !it.block.anywhere }.toList()
    }

    /** What to show beside each other: home, and a stay with its last day. */
    fun linesOn(card: CharacterCard, stay: LocationPeriod?, d: LocalDate): List<String> =
        on(card, d).map { "Home · ${it.name}" + if (it.whenText.isBlank()) "" else " · ${it.whenText}" } +
            listOfNotNull(stay?.let { s -> "Staying in ${s.place} until ${Occurrences.date(s.end)?.let(::pretty) ?: s.end}" })

    /** What a reply may know about their homes on [d], without guessing where anyone or anything went. */
    fun context(card: CharacterCard, cast: List<CastMember>, d: LocalDate): List<String> {
        if (card.homes.isEmpty()) return emptyList()
        fun who(p: HomePerson) = cast.firstOrNull { p.personId.isNotBlank() && p.personId in it.allIds }?.name ?: p.name
        fun here(p: HomePerson) = !p.left && (Occurrences.date(p.from)?.let { d >= it } ?: true) && (Occurrences.date(p.until)?.let { d <= it } ?: true)
        fun place(h: Home) = listOf(h.label, h.city).filter { it.isNotBlank() }.distinct().joinToString(", ").ifBlank { "a place you haven't named" }
        val now = on(card, d)
        val out = mutableListOf<String>()
        for (h in now) {
            val people = h.people.filter(::here).map(::who).filter { it.isNotBlank() }.distinct()
            val details = h.details.filter { it.movedTo.isBlank() && !it.unsure }.map { it.text }
            out += "Home: ${place(h)}" + (if (h.whenText.isBlank()) "" else " (${h.whenText})") +
                (if (people.isEmpty()) "" else ", shared with ${people.joinToString(", ")}") + (if (details.isEmpty()) "." else ". " + details.joinToString(" "))
        }
        if (now.map { it.city.trim().lowercase() }.distinct().size > 1) out += "Which of these homes you're at today isn't settled, so don't say."
        val past = card.homes.filter { it.former || (Occurrences.date(it.end)?.let { e -> d > e } ?: false) }
        for (h in past.sortedByDescending { it.end }.take(2)) {
            val people = h.people.filter { !it.left }.map(::who).filter { it.isNotBlank() }.distinct()
            out += "Former home: ${place(h)}" + (Occurrences.date(h.end)?.let { ", until ${pretty(it)}" } ?: "") + "." +
                (if (people.isEmpty()) "" else " You shared it with ${people.joinToString(", ")}. Where they live now isn't known.") +
                h.details.filter { it.unsure }.takeIf { it.isNotEmpty() }?.let { x -> " Whether these came with you isn't known: ${x.joinToString("; ") { it.text }}" }.orEmpty()
        }
        return out
    }

    private fun pretty(d: LocalDate) = d.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH))
}
