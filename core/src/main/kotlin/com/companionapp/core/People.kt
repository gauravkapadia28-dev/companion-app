package com.companionapp.core

import kotlinx.serialization.Serializable

/**
 * What someone is to them, in the person's words, with rough dates if given. [topic] is the [Entry.Topic] name it
 * was entered under. An ended role stays as part of the past.
 */
@Serializable
data class PersonRole(
    val id: String,
    val label: String,
    val topic: String = "",
    val from: String = "",
    val until: String = "",
    val ended: Boolean = false,
)

/**
 * Two or more [CastMember]s the user said are one person. The members keep their own records. [own] holds what was
 * added to the joined person as a whole, starting with the name to show. An inactive join is kept because details
 * may still point at it: they belong to one of its members, and nobody has said which.
 */
@Serializable
data class PersonJoin(
    val id: String,
    val members: List<String>,
    /** The members on each side when the user joined them; empty when this is who stayed together after a separation. */
    val sides: List<List<String>> = emptyList(),
    val own: CastMember = CastMember("", ""),
    val active: Boolean = true,
)

/**
 * One place for a person on an event, home or activity. A blank [personId] means the person there was taken off;
 * [label] is the name written there before it was linked, which the link replaces wherever it is shown.
 */
@Serializable
data class PersonLink(
    val id: String,
    val kind: LinkKind,
    val targetId: String,
    val personId: String,
    val label: String = "",
)

/** The user's "Keep separate" for two people, by their original IDs. */
@Serializable
data class ApartPair(val a: String, val b: String) {
    val key: String get() = "$a|$b"

    companion object {
        fun of(x: String, y: String) = if (x < y) ApartPair(x, y) else ApartPair(y, x)
    }
}

/** Everything the people operations read and change. Each operation returns a new book, so a screen can run it on a draft. */
data class PeopleBook(
    val card: CharacterCard = CharacterCard(),
    val cast: List<CastMember> = emptyList(),
    val joins: List<PersonJoin> = emptyList(),
    val apart: List<ApartPair> = emptyList(),
    val links: List<PersonLink> = emptyList(),
    val stories: List<Storyline> = emptyList(),
)

/** Where new IDs come from. Neither counter ever goes back. */
class PeopleIds(val record: (prefix: String) -> String, val entry: () -> String)

/** One thing known about a person and the record it was entered against: a person's ID, or a join's for the joined person. */
data class PersonFact(val key: String, val text: String, val source: String)

/** What Separate again would do. [kept] matches [parts]; [loose] facts fit neither part until the user chooses. */
data class Separation(val parts: List<List<String>>, val kept: List<List<PersonFact>>, val loose: List<PersonFact>)

sealed interface JoinResult {
    data class Joined(val book: PeopleBook, val id: String) : JoinResult
    /** Earlier "Keep separate" answers that this join would go against. */
    data class KeptApart(val pairs: List<ApartPair>) : JoinResult
}

object People {
    // ---- one person's record ----

    /** Every name someone has gone by, the current one first. */
    fun names(m: CastMember): List<String> =
        (listOf(m.name) + m.formerNames + m.nickname).map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

    private fun currentLabel(roles: List<PersonRole>) = roles.filterNot { it.ended }.joinToString(", ") { it.label.trim() }

    /** Their roles. [CastMember.relation] wins over the current ones when it was edited by itself. */
    fun roles(m: CastMember): List<PersonRole> {
        val relation = m.relation.trim()
        if (relation == currentLabel(m.roles)) return m.roles
        return m.roles.filter { it.ended } + listOfNotNull(
            relation.takeIf { it.isNotEmpty() }?.let { PersonRole("${m.id}:relation", it) })
    }

    private fun withRoles(m: CastMember, roles: List<PersonRole>) = m.copy(roles = roles, relation = currentLabel(roles))

    private fun dates(r: PersonRole) = listOfNotNull(
        r.from.trim().takeIf { it.isNotEmpty() }?.let { "from $it" }, r.until.trim().takeIf { it.isNotEmpty() }?.let { "until $it" },
    ).joinToString(" ")

    private fun roleText(r: PersonRole): String {
        val when_ = dates(r)
        val label = if (r.ended) "used to be ${r.label.trim()}" else r.label.trim()
        return if (when_.isEmpty()) label else "$label ($when_)"
    }

    private fun renamed(m: CastMember, name: String, correctingTypo: Boolean): CastMember {
        val next = name.trim()
        if (next == m.name) return m
        val former = if (correctingTypo || m.name.isBlank()) m.formerNames else m.formerNames + m.name
        return m.copy(name = next, formerNames = former.distinct() - next)
    }

    /**
     * True when a suggested person is probably [m] mentioned again: a shared name, and nothing in the relation that
     * sets them apart.
     */
    fun soundsLike(m: CastMember, name: String, relation: String): Boolean {
        if (names(m).none { it.equals(name.trim(), ignoreCase = true) }) return false
        val theirs = roles(m).flatMap { Words.tokens(it.label) }.toSet()
        val given = Words.tokens(relation).toSet()
        return theirs.isEmpty() || given.isEmpty() || given.any { it in theirs }
    }

    // ---- who is who ----

    private fun activeJoin(joins: List<PersonJoin>, id: String) = joins.firstOrNull { it.active && (it.id == id || id in it.members) }

    /** The original IDs that [target], a person's or a join's ID, stands for. */
    private fun membersOf(book: PeopleBook, target: String): Set<String> =
        book.joins.firstOrNull { it.id == target }?.members?.toSet()
            ?: book.cast.filter { it.id == target }.map { it.id }.toSet()

    /** The original IDs of the person [id] is now part of. */
    private fun group(book: PeopleBook, id: String): List<String> =
        activeJoin(book.joins, id)?.members ?: membersOf(book, id).toList()

    /** One [CastMember] per person as the user sees them. Joined records are combined and list every ID they answer to. */
    fun everyone(cast: List<CastMember>, joins: List<PersonJoin>): List<CastMember> {
        val active = joins.filter { it.active }
        if (active.isEmpty()) return cast
        val done = mutableSetOf<String>()
        return cast.mapNotNull { m ->
            val join = active.firstOrNull { m.id in it.members } ?: return@mapNotNull m
            if (!done.add(join.id)) return@mapNotNull null
            val within = joins.filter { join.members.containsAll(it.members) }
            val parts = cast.filter { it.id in join.members } + within.map { it.own }
            fun joined(separator: String, value: (CastMember) -> String) =
                parts.map { value(it).trim() }.filter { it.isNotEmpty() }.distinct().joinToString(separator)
            val name = join.own.name
            withRoles(m, parts.flatMap(::roles).distinctBy { it.copy(id = "") }).copy(
                name = name,
                traits = joined("; ") { it.traits }, notes = joined("; ") { it.notes },
                nickname = joined(" or ") { it.nickname }, nicknameForThem = joined(" or ") { it.nicknameForThem },
                formerNames = parts.flatMap { listOf(it.name) + it.formerNames }.filter { it.isNotBlank() && it != name }.distinct(),
                lastMentioned = parts.mapNotNull { it.lastMentioned }.maxOrNull(),
                ids = (listOf(join.id) + join.members + within.map { it.id }).distinct(),
            )
        }
    }

    fun everyone(book: PeopleBook): List<CastMember> = everyone(book.cast, book.joins)

    /** New links use the active join ID. Earlier links still match via allIds. */
    fun profileChoices(book: PeopleBook): List<CastMember> = everyone(book).map { person ->
        if (person.ids.isEmpty()) person else person.copy(id = person.allIds.first())
    }.sortedBy { it.name }

    /** Only offer original people who can be assigned without guessing within another join. */
    fun pendingChoices(book: PeopleBook, entry: ProfileEntry): List<CastMember> {
        if (!entry.attributionPending) return emptyList()
        val people = everyone(book)
        val waiting = entry.links.filter { it.kind == LinkKind.PERSON && find(people, it.targetId) == null }
            .flatMap { membersOf(book, it.targetId) }.toSet()
        return people.filter { it.ids.isEmpty() && it.id in waiting }
    }

    /** The person [target] means now, or null when it has gone or could be either of two people. */
    fun find(people: List<CastMember>, target: String): CastMember? =
        if (target.isBlank()) null else people.firstOrNull { target in it.allIds }

    /** Who a target could mean: one person normally, or everyone an old join left to choose between. */
    fun candidates(book: PeopleBook, target: String): List<CastMember> {
        val people = everyone(book)
        find(people, target)?.let { return listOf(it) }
        return membersOf(book, target).mapNotNull { find(people, it) }.distinctBy { it.id }
    }

    /** People to offer while a name is typed, by any name they have gone by. */
    fun matching(people: List<CastMember>, typed: String): List<CastMember> {
        val wanted = Facts.normalize(typed)
        return if (wanted.isEmpty()) emptyList() else people.filter { p -> names(p).any { Facts.normalize(it).startsWith(wanted) } }
    }

    /** The one person who has gone by [name], or null when nobody or several have. */
    fun onlyOneNamed(people: List<CastMember>, name: String): CastMember? =
        people.filter { p -> names(p).any { it.equals(name.trim(), ignoreCase = true) } }.singleOrNull()

    private fun number(id: String) = id.dropWhile { !it.isDigit() }.toLongOrNull()

    /**
     * Who a storyline is about. One without a link is matched by name only to a single person who was there before
     * it, because people and storylines share a counter: someone added later never inherits it.
     */
    fun inStory(people: List<CastMember>, s: Storyline): CastMember? {
        if (s.whoId.isNotBlank()) return find(people, s.whoId)?.takeIf { p -> names(p).any { it.equals(s.who.trim(), true) } }
        val p = onlyOneNamed(people, s.who) ?: return null
        val story = number(s.id) ?: return p
        return p.takeIf { it.allIds.mapNotNull(::number).minOrNull().let { n -> n == null || n < story } }
    }

    /** Names as replies may use them: the current role first, then what is past and what they call each other. */
    fun forReplies(people: List<CastMember>): List<CastMember> = people.map { m ->
        val all = roles(m)
        val past = all.filter { it.ended }.map(::roleText)
        val dated = all.filterNot { it.ended }.joinToString(", ", transform = ::roleText)
        val calls = listOfNotNull(
            m.nickname.trim().takeIf { it.isNotEmpty() }?.let { "you call them \"$it\"" },
            m.nicknameForThem.trim().takeIf { it.isNotEmpty() }?.let { "they call you \"$it\"" })
        m.copy(relation = (listOf(dated) + past + calls).filter { it.isNotEmpty() }.joinToString("; "))
    }

    /** The names to show on something: those still only written there, then whoever is linked. */
    fun namesOn(book: PeopleBook, kind: LinkKind, targetId: String, written: List<String>): List<String> {
        val here = book.links.filter { it.kind == kind && it.targetId == targetId }
        if (here.isEmpty()) return written
        val people = everyone(book)
        val linked = here.filter { it.personId.isNotBlank() }.mapNotNull { l ->
            find(people, l.personId)?.name ?: l.label.takeIf { it.isNotBlank() }
        }
        return (written.filterNot { w -> here.any { it.label.equals(w.trim(), ignoreCase = true) } } + linked).distinct()
    }

    // ---- facts ----

    private fun ownFacts(source: String, m: CastMember, knownNames: Set<String>?): List<PersonFact> = buildList {
        fun add(part: String, text: String) { if (text.isNotBlank()) add(PersonFact("$source/$part", text.trim(), source)) }
        // A join's own name is a fact only when it isn't simply one of its members' names.
        if (knownNames != null) {
            if (m.name !in knownNames) add("name", "Goes by ${m.name}")
            m.formerNames.filter { it !in knownNames }.forEach { add("former:$it", "Used to go by $it") }
        }
        roles(m).forEach { add("role:${it.id}", roleText(it)) }
        add("traits", m.traits); add("notes", m.notes)
        if (m.nickname.isNotBlank()) add("nickname", "They call them \"${m.nickname.trim()}\"")
        if (m.nicknameForThem.isNotBlank()) add("nicknameForThem", "Calls them \"${m.nicknameForThem.trim()}\"")
    }

    /** What is known about the person [id] is part of, each with where it came from. Also the preview before removing them. */
    fun facts(book: PeopleBook, id: String): List<PersonFact> {
        val members = group(book, id)
        val within = book.joins.filter { members.containsAll(it.members) }
        val sources = (members + within.map { it.id }).toSet()
        val known = book.cast.filter { it.id in members }.flatMap { listOf(it.name) + it.formerNames }.toSet()
        return book.cast.filter { it.id in members }.flatMap { ownFacts(it.id, it, null) } +
            within.flatMap { ownFacts(it.id, it.own, known) } +
            book.card.profileEntries.flatMap { e ->
                e.links.filter { it.kind == LinkKind.PERSON && it.targetId in sources }
                    .map { PersonFact("entry:${e.id}:${it.targetId}", e.text, it.targetId) }
            } +
            book.links.filter { it.personId in sources }.map { PersonFact("link:${it.id}", it.label.ifBlank { it.kind.name.lowercase() }, it.personId) } +
            book.stories.filter { it.whoId in sources }.map { PersonFact("story:${it.id}", it.title, it.whoId) }
    }

    // ---- editing ----

    /** Changes the record [id] exactly: one original person, or what the joined person has of their own. */
    fun edit(book: PeopleBook, id: String, change: (CastMember) -> CastMember): PeopleBook = book.copy(
        cast = book.cast.map { if (it.id == id) change(it).copy(id = id) else it },
        joins = book.joins.map { if (it.id == id) it.copy(own = change(it.own).copy(id = it.own.id)) else it },
    )

    fun add(book: PeopleBook, person: CastMember): PeopleBook {
        require(person.id.isNotBlank() && membersOf(book, person.id).isEmpty()) { "A person needs a new ID." }
        return book.copy(cast = book.cast + person)
    }

    /** A new name on the same person. The old one still finds them unless it was a typo. */
    fun rename(book: PeopleBook, id: String, name: String, correctingTypo: Boolean = false): PeopleBook {
        require(name.isNotBlank()) { "A person needs a name." }
        val was = book.cast.firstOrNull { it.id == id }?.name ?: book.joins.firstOrNull { it.id == id }?.own?.name
        val out = edit(book, id) { renamed(it, name, correctingTypo) }
        // Renaming the member whose name the joined person shows renames what is shown too.
        return out.copy(stories = if (!correctingTypo) out.stories else out.stories.map {
            if (it.whoId == id && it.who == was) it.copy(who = name.trim()) else it
        }, joins = out.joins.map { j ->
            if (was != null && id in j.members && j.own.name == was) j.copy(own = j.own.copy(name = name.trim())) else j
        })
    }

    fun addRole(book: PeopleBook, id: String, role: PersonRole): PeopleBook {
        require(role.id.isNotBlank() && role.label.isNotBlank()) { "A role needs some words." }
        return edit(book, id) { withRoles(it, roles(it) + role) }
    }

    /** Fixes a role, or ends it with [PersonRole.ended]. Null removes a mistake; the person's other ties stay. */
    fun changeRole(book: PeopleBook, id: String, roleId: String, change: (PersonRole) -> PersonRole?): PeopleBook =
        edit(book, id) { m -> withRoles(m, roles(m).mapNotNull { if (it.id == roleId) change(it) else it }) }

    fun link(book: PeopleBook, link: PersonLink): PeopleBook {
        require(link.id.isNotBlank() && book.links.none { it.id == link.id }) { "A link needs a new ID." }
        return book.copy(links = book.links + link)
    }

    /** Corrects who was in one place. Blank takes them off it and changes nothing else about them. */
    fun relink(book: PeopleBook, linkId: String, personId: String): PeopleBook =
        book.copy(links = book.links.map { if (it.id == linkId) it.copy(personId = personId) else it })

    // ---- same person? ----

    private fun crossing(a: Collection<String>, b: Collection<String>) = a.flatMap { x -> b.map { y -> ApartPair.of(x, y) } }

    /** People who share a name and haven't been joined or kept separate. A shared name decides nothing by itself. */
    fun sameNamePairs(book: PeopleBook): List<Pair<CastMember, CastMember>> {
        val people = everyone(book)
        return people.flatMapIndexed { i, p ->
            people.drop(i + 1).filter { q ->
                names(p).any { n -> names(q).any { it.equals(n, ignoreCase = true) } } &&
                    crossing(group(book, p.allIds.first()), group(book, q.allIds.first())).none { it in book.apart }
            }.map { p to it }
        }
    }

    fun keepSeparate(book: PeopleBook, x: String, y: String): PeopleBook {
        val a = group(book, x); val b = group(book, y)
        require(a.isNotEmpty() && b.isNotEmpty() && a.none { it in b }) { "Those aren't two people." }
        return book.copy(apart = (book.apart + crossing(a, b)).distinct())
    }

    /** Joins two people under [name]. An earlier Keep separate for any two of them stops it unless [evenIfKeptApart]. */
    fun join(book: PeopleBook, x: String, y: String, name: String, ids: PeopleIds, evenIfKeptApart: Boolean = false): JoinResult {
        val a = group(book, x); val b = group(book, y)
        require(a.isNotEmpty() && b.isNotEmpty() && a.none { it in b }) { "Those aren't two people." }
        require(name.isNotBlank()) { "A person needs a name." }
        val refused = crossing(a, b).filter { it in book.apart }
        if (refused.isNotEmpty() && !evenIfKeptApart) return JoinResult.KeptApart(refused)
        val id = ids.record("j")
        val join = PersonJoin(id, a + b, listOf(a, b), CastMember("", name.trim()))
        val out = book.copy(
            joins = book.joins.map { if (it.active && (it.members == a || it.members == b)) it.copy(active = false) else it } + join,
            apart = book.apart - refused.toSet(),
        )
        // A detail left open between two people who turn out to be one no longer needs an answer.
        val people = everyone(out)
        val entries = out.card.profileEntries.map { e ->
            val targets = e.links.filter { it.kind == LinkKind.PERSON }.map { it.targetId }
            if (e.attributionPending && targets.any { it in book.joins.map { j -> j.id } } && targets.all { find(people, it) != null })
                e.copy(attributionPending = false, version = e.version + 1) else e
        }
        return JoinResult.Joined(out.copy(card = out.card.copy(profileEntries = entries)), id)
    }

    /** The two groups Separate again would make: [leaving] and everyone else. By default the sides that were joined. */
    fun separation(book: PeopleBook, id: String, leaving: Set<String> = emptySet()): Separation {
        val join = requireNotNull(activeJoin(book.joins, id)) { "They aren't joined." }
        val out = leaving.ifEmpty { join.sides.lastOrNull()?.toSet() ?: setOf(join.members.last()) }
        val parts = listOf(join.members.filterNot { it in out }, join.members.filter { it in out })
        require(parts.all { it.isNotEmpty() }) { "Both people need someone in them." }
        val facts = facts(book, id)
        val kept = parts.map { p -> facts.filter { p.containsAll(membersOf(book, it.source)) } }
        return Separation(parts, kept, facts - kept.flatten().toSet())
    }

    /**
     * Undoes a join. Every fact goes back to the person it was entered against. A loose one goes to the person
     * [assign] names by its key. Otherwise a detail waits once in Unfiled, out of replies, and an event or storyline
     * keeps its wording with the person left open.
     */
    fun separate(
        book: PeopleBook, id: String, ids: PeopleIds, assign: Map<String, String> = emptyMap(), leaving: Set<String> = emptySet(),
    ): PeopleBook {
        val plan = separation(book, id, leaving)
        val join = activeJoin(book.joins, id)!!
        require(assign.values.all { it in join.members }) { "Choose one of the people being separated." }
        val shown = join.own.name
        var out = book
        for (fact in plan.loose) out = settle(out, fact, assign[fact.key], ids)

        var joins = out.joins.map { if (it.id == join.id) it.copy(active = false) else it }
        for (part in plan.parts.filter { it.size > 1 }) {
            val before = joins.lastOrNull { it.members.toSet() == part.toSet() }
            joins = if (before != null) joins.map { if (it.id == before.id) it.copy(active = true) else it } else {
                val names = out.cast.filter { it.id in part }.map { it.name }
                joins + PersonJoin(ids.record("j"), part, own = CastMember("", if (shown in names) shown else names.firstOrNull() ?: shown))
            }
        }
        return out.copy(joins = joins, apart = (out.apart + crossing(plan.parts[0], plan.parts[1])).distinct())
    }

    private fun settle(book: PeopleBook, fact: PersonFact, person: String?, ids: PeopleIds): PeopleBook {
        val waiting = ProfileLink(LinkKind.PERSON, fact.source)
        book.card.profileEntries.firstOrNull { fact.key == "entry:${it.id}:${fact.source}" }?.let { e ->
            return book.copy(card = if (person != null) point(book.card, e.id, fact.source, person)
                else ProfileDetails.leaveOpen(book.card, e.id))
        }
        if (book.links.any { "link:${it.id}" == fact.key } || book.stories.any { "story:${it.id}" == fact.key }) {
            return if (person == null) book else book.copy(
                links = book.links.map { if ("link:${it.id}" == fact.key) it.copy(personId = person) else it },
                stories = book.stories.map { if ("story:${it.id}" == fact.key) it.copy(whoId = person) else it },
            )
        }
        val own = book.joins.first { it.id == fact.source }.own
        val part = fact.key.removePrefix("${fact.source}/")
        val role = roles(own).firstOrNull { part == "role:${it.id}" }
        val former = part.removePrefix("former:").takeIf { it != part }
        val emptied = edit(book, fact.source) { m ->
            when {
                role != null -> withRoles(m, roles(m) - role)
                former != null -> m.copy(formerNames = m.formerNames - former)
                part == "traits" -> m.copy(traits = "")
                part == "notes" -> m.copy(notes = "")
                part == "nickname" -> m.copy(nickname = "")
                part == "nicknameForThem" -> m.copy(nicknameForThem = "")
                else -> m.copy(name = book.cast.firstOrNull { it.id in membersOf(book, fact.source) }?.name ?: own.name)
            }
        }
        if (person == null) {
            val entry = ids.entry()
            val card = ProfileDetails.link(ProfileDetails.add(emptied.card, entry, fact.text), entry, waiting)
            return emptied.copy(card = ProfileDetails.leaveOpen(card, entry))
        }
        fun and(a: String, b: String) = listOf(a.trim(), b.trim()).filter { it.isNotEmpty() }.distinct().joinToString("; ")
        return edit(emptied, person) { m ->
            when {
                role != null -> withRoles(m, roles(m) + role)
                former != null -> m.copy(formerNames = (m.formerNames + former).distinct())
                part == "traits" -> m.copy(traits = and(m.traits, own.traits))
                part == "notes" -> m.copy(notes = and(m.notes, own.notes))
                part == "nickname" -> m.copy(nickname = own.nickname)
                part == "nicknameForThem" -> m.copy(nicknameForThem = own.nicknameForThem)
                else -> renamed(m, own.name, false)
            }
        }
    }

    private fun point(card: CharacterCard, entryId: String, from: String, to: String): CharacterCard =
        ProfileDetails.link(ProfileDetails.unlink(card, entryId, ProfileLink(LinkKind.PERSON, from)),
            entryId, ProfileLink(LinkKind.PERSON, to))

    /** Says who a detail left open by a separation is about. It stays where it is filed. */
    fun assign(book: PeopleBook, entryId: String, personId: String): PeopleBook {
        val people = everyone(book)
        val open = ProfileDetails.entry(book.card, entryId)?.links.orEmpty()
            .filter { it.kind == LinkKind.PERSON && find(people, it.targetId) == null && personId in membersOf(book, it.targetId) }
        require(open.isNotEmpty() && find(people, personId) != null) { "That detail isn't waiting for this person." }
        val card = open.fold(book.card) { c, l -> point(c, entryId, l.targetId, personId) }
        val settled = ProfileDetails.entry(card, entryId)!!.links.all { it.kind != LinkKind.PERSON || find(people, it.targetId) != null }
        return book.copy(card = if (settled) ProfileDetails.settle(card, entryId) else card)
    }

    // ---- removing ----

    /** Takes one original record away, out of any join first, so whoever it was joined with stays. */
    fun removeOne(book: PeopleBook, memberId: String, ids: PeopleIds): PeopleBook {
        val apart = if (activeJoin(book.joins, memberId) == null) book else separate(book, memberId, ids, leaving = setOf(memberId))
        return remove(apart, memberId)
    }

    /** Removes the person and detaches everything from them. Details, events and storylines stay, in their own words. */
    fun remove(book: PeopleBook, id: String): PeopleBook {
        val members = group(book, id).toSet()
        val joins = book.joins.filter { members.containsAll(it.members) }.map { it.id }.toSet()
        val gone = members + joins
        val card = book.card.profileEntries.fold(book.card) { c, e ->
            e.links.filter { it.kind == LinkKind.PERSON && it.targetId in gone }.fold(c) { cc, l -> ProfileDetails.unlink(cc, e.id, l) }
        }
        return book.copy(
            card = card,
            cast = book.cast.filterNot { it.id in members },
            joins = book.joins.filterNot { it.id in joins },
            apart = book.apart.filterNot { it.a in members || it.b in members },
            links = book.links.filterNot { it.personId in gone },
            stories = book.stories.map { if (it.whoId in gone) it.copy(whoId = "") else it },
        )
    }
}
