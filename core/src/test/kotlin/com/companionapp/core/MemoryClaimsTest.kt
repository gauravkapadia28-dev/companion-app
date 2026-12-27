package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MemoryClaimsTest {
    private val day = LocalDate.of(2026, 12, 12)
    private val store = InMemoryStore()
    private val clock = FixedClock(FixedClock(0).at(day, LocalTime.of(20, 0)))
    private var answer: (List<ChatMessage>) -> String = { "{}" }
    private val client = FakeClient { _, m -> answer(m) }
    private val b = repoBehaviour()
    private val engine = CompanionEngine(store, Router(client, store, { b }, { UserSettings() }, clock), { b }, { UserSettings() }, clock, Random(3))
        .also { it.saveCharacter(CharacterCard(name = "Mina", userName = "Alex", city = "Pune")) }
    private val keeper get() = engine.memory
    private val claims get() = keeper.claims
    private val hour = 3_600_000L

    private fun say(text: String, role: Role = Role.USER): Message {
        clock.time += 60_000
        val m = Message(role = role, text = text, createdAt = clock.now())
        return m.copy(id = store.addMessage(m))
    }
    private fun bus(vararg from: Long) = store.addMemory(Memory(text = "They usually take the bus to work", about = "commute", importance = 6,
        createdAt = clock.now(), sourceIds = from.toList()))
    private fun guess(on: Long, text: String) = store.addMemory(Memory(text = text, about = "practice", kind = Memory.KIND_PREFERENCE,
        createdAt = clock.now(), source = Memory.SOURCE_CURATOR, derivedFrom = listOf(on)))
    private fun capture(json: String, vararg window: Message) = keeper.applyCapture(json, window.toList(), clock.now())

    @Test fun aGuessIsMarkedUntilThePersonSettlesIt() = runTest {
        val id = guess(bus(say("I usually take the bus to work").id), "They like practising interviews on the bus")
        assertTrue(store.memory(id)!!.isGuess)
        assertEquals("Mina’s guess", MemoryText.origin(store.memory(id)!!, "Mina"))
        keeper.edit(id, store.memory(id)!!.text, 9, pinned = true, neverForget = true)
        assertTrue(store.memory(id)!!.isGuess, "a pinned guess stays a guess")
        assertTrue(keeper.recallFor("practising interviews on the bus", Long.MAX_VALUE, false).single { it.memory?.id == id }.line.contains("your own guess"))

        // Mina saying it, however often, isn't the person saying it.
        val hers = say("you love practising on the bus", Role.COMPANION)
        assertEquals(0, capture("""{"items":[{"op":"mention","id":$id,"sources":[${hers.id}]}]}""", hers).changes)
        assertTrue(store.memory(id)!!.isGuess)
        assertEquals(1, store.memory(id)!!.mentions)

        assertFalse(claims.confirm(id)!!.isGuess)
        assertEquals(Memory.SOURCE_YOU, store.memory(id)!!.source)
        assertTrue(store.memory(id)!!.pinned)
    }

    @Test fun sayingItOutrightSettlesAGuess() {
        val id = guess(bus(), "They like practising on the bus")
        val m = say("I really like practising on the bus")
        capture("""{"items":[{"op":"mention","id":$id,"sources":[${m.id}]}]}""", m)
        assertFalse(store.memory(id)!!.isGuess)
        assertEquals(listOf(m.id), store.memory(id)!!.sourceIds)
    }

    @Test fun theSameMessageReadTwiceCountsOnce() {
        val m = say("I usually take the bus to work")
        val id = bus(m.id)
        val before = store.memory(id)!!
        capture("""{"items":[{"op":"mention","id":$id,"sources":[${m.id}]},
            {"op":"add","kind":"fact","about":"commute","text":"They usually take the bus to work","sources":[${m.id}]}]}""", m)
        assertEquals(before.mentions, store.memory(id)!!.mentions)
        assertEquals(before.strength, store.memory(id)!!.strength)
        assertEquals(1, store.memories().size)
        val copy = store.addMemory(before.copy(id = 0, text = "They take the bus to work"))
        keeper.applyCuration("""{"ops":[{"op":"merge","keep":$id,"drop":[$copy]}]}""", listOf(m), clock.now())
        assertEquals(1, store.memory(id)!!.mentions, "two copies of one message are one mention")
    }

    @Test fun aGuessNeverMergesIntoSomethingTold() {
        val told = bus()
        val g = guess(told, "They usually take the bus to work happily")
        store.updateMemory(store.memory(g)!!.copy(about = "commute"))
        keeper.applyCuration("""{"ops":[{"op":"merge","keep":$told,"drop":[$g]}]}""", emptyList(), clock.now())
        assertNotNull(store.memory(g))
    }

    @Test fun wasWrongTakesTheOldClaimOutOfThePast() = runTest {
        val m = say("I usually take the bus to work")
        say("nice", Role.COMPANION)
        val id = bus(m.id)
        val g = guess(id, "They like practising on the bus")
        val s = store.addSummary(Summary(period = "day", start = clock.at(day, LocalTime.MIDNIGHT), end = clock.at(day.plusDays(1), LocalTime.MIDNIGHT),
            createdAt = 1, text = "They usually take the bus to work. We practised together."))
        val p = assertNotNull(claims.preview(id, "They usually take the train to work", wasWrong = true))
        assertEquals(Triple(emptyList(), 1, listOf("They like practising on the bus")), Triple(p.past, p.summariesToRewrite, p.guessesDropped))

        claims.wasWrong(id, "They usually take the train to work")
        assertEquals("They usually take the train to work", store.memory(id)!!.text)
        assertEquals(emptyList(), claims.pastOf(id))
        assertNull(store.memory(g))
        assertTrue(store.summaries().single { it.id == s }.needsRewrite)
        val guard = engine.router.exclusions()
        assertTrue(guard.states("I usually take the bus to work"))
        assertFalse(guard.states("They usually take the train to work"))
        assertFalse(guard.states("I got the bus to the beach"))

        answer = { "We practised together." }
        clock.time += 24 * hour
        say("morning")
        keeper.rewriteFlagged()
        assertFalse(client.calls.any { (_, c) -> c.any { "take the bus" in it.content } }, "the wrong claim isn't sent to be summarised again")
    }

    @Test fun aWrongClaimComesBackOnlyWhenTheySaySo() {
        val id = bus(say("I usually take the bus to work").id)
        claims.wasWrong(id, "They usually take the train to work")
        say("I never took the bus to work")
        assertTrue(engine.router.exclusions().states("They usually take the bus to work"))
        say("ok fine, I usually take the bus to work")
        assertFalse(engine.router.exclusions().states("They usually take the bus to work"))
        claims.wasWrong(id, "They usually take the bus to work")
        assertFalse(engine.router.exclusions().states("They usually take the bus to work"))
    }

    @Test fun changedKeepsTheOldClaimWithItsDate() = runTest {
        val id = bus(say("I usually take the bus to work").id)
        val s = store.addSummary(Summary(period = "day", start = 0, end = 1, createdAt = 1, text = "They usually take the bus to work."))
        val since = clock.at(LocalDate.of(2026, 12, 7), LocalTime.MIDNIGHT)
        assertEquals(listOf("They usually take the bus to work"), claims.preview(id, "They usually take the train to work", false)!!.past)
        claims.changed(id, "They usually take the train to work", since)
        assertEquals(listOf("They usually take the bus to work" to since), claims.pastOf(id).map { it.text to it.until })
        assertFalse(store.summaries().single { it.id == s }.needsRewrite, "it was true then")
        val line = keeper.recallFor("train to work", Long.MAX_VALUE, false).first { it.memory?.id == id }.line
        assertTrue("train to work" in line && "[until 7 Dec: They usually take the bus to work]" in line, line)
        // Forgetting the memory forgets what it used to be too, and Undo brings both back.
        val gone = keeper.holdForget(id)!!
        assertTrue(engine.router.exclusions().states("They usually take the bus to work"))
        assertTrue(keeper.undoForget(gone))
        assertEquals(1, claims.pastOf(id).size)
    }

    @Test fun chatTellsAMistakeFromAChangeFromAMaybe() = runTest {
        val a = bus(say("I usually take the bus to work").id)
        val maybe = say("I might try the train on monday")
        capture("""{"items":[{"op":"update","id":$a,"text":"They usually take the train to work","sources":[${maybe.id}]}]}""", maybe)
        assertEquals("They usually take the bus to work", store.memory(a)!!.text)

        val switched = say("I switched to the train this week")
        capture("""{"items":[{"op":"update","id":$a,"text":"They usually take the train to work","sources":[${switched.id}]}]}""", switched)
        assertEquals(listOf("They usually take the bus to work"), claims.pastOf(a).map { it.text })

        val b = store.addMemory(Memory(text = "Their sister lives in Nashik", about = "sister", createdAt = 1))
        val meant = say("no, I meant Satara, she's always lived there")
        capture("""{"items":[{"op":"correct","id":$b,"text":"Their sister lives in Satara","sources":[${meant.id}]}]}""", meant)
        assertEquals(emptyList(), claims.pastOf(b))
        assertTrue(engine.router.exclusions().states("Their sister lives in Nashik"))

        // Take the correcting message away and the correction goes with it.
        engine.deleteMessage(meant.id)
        assertFalse(engine.router.exclusions().states("Their sister lives in Nashik"))
    }

    @Test fun sourcesShowWhoWhenAndWhatOrThatTheyAreGone() = runTest {
        val m = say("I usually take the bus to work")
        val gone = say("yep, the bus")
        val id = bus(gone.id, m.id)
        claims.wasWrong(id, "They walk to work")
        engine.deleteMessage(gone.id)
        val kept = assertNotNull(store.memory(id), "their own correction outlives its source")
        val s = claims.sourcesOf(kept)
        assertEquals(listOf(null, "I usually take the bus to work"), s.map { it.excerpt })
        assertEquals(Role.USER to m.createdAt, s.last().role to s.last().at)
    }
}
