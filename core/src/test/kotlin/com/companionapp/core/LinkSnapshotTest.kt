package com.companionapp.core

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Round 4, A7.1/A7.3: coherent snapshots, facts, edit capability map and capacity boundaries. */
class LinkSnapshotTest {
    private val gen = 3L
    private val start = 1_800_000_000_000L

    private class Env(
        val store: InMemoryStore = InMemoryStore(),
        val staging: LinkStaging = LinkStaging(Files.createTempDirectory("link-snap-").toFile()),
        val tags: List<Tag> = emptyList(),
    )

    private fun storeCard(store: InMemoryStore, c: CharacterCard) =
        store.put(CompanionEngine.KEY_CHARACTER, lenientJson.encodeToString(CharacterCard.serializer(), c))

    private fun env(card: CharacterCard, tags: List<Tag> = emptyList()): Env {
        val e = Env(tags = tags)
        storeCard(e.store, card)
        assertTrue(LinkSender.setAllowed(e.store, e.staging, gen, true, start))
        return e
    }

    private fun baseCard() = CharacterCard(
        name = "Mira", age = "21", pronouns = "she/her", userName = "Sam", city = "Pune",
        relationship = "close friend", relationshipKind = "close friend", stage = "middle",
        personality = "Warm and teasing", interests = "Ceramics",
        voice = VoiceProfile(notes = "short texts", petPhrases = "ok ok"),
    )

    private fun launch(e: Env, now: Long = start + 10, maxBytes: Int = LinkV2.MAX_FORWARD_BYTES, options: Map<String, OptionFile> = emptyMap(), week: WeekContent = WeekContent.EMPTY): LinkSyncPlan.Launch =
        assertIs<LinkSyncPlan.Launch>(
            LinkSender.planSync(e.store, e.staging, gen, LinkPeerState.READY, now, options, week, e.tags, maxBytes),
        )

    private fun doc(l: LinkSyncPlan.Launch) = lenientJson.parseToJsonElement(String(l.bytes, Charsets.UTF_8)).jsonObject

    private fun edit(l: LinkSyncPlan.Launch): Map<String, String> =
        doc(l)["edit"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }

    private fun accept(e: Env, l: LinkSyncPlan.Launch, status: String = "APPLIED", now: Long = start + 20) =
        LinkSender.recordResult(e.store, e.staging, gen, l.transfer, LinkV2.CODE_OK, status, null, now)

    @Test fun editMapOffersOnlySupportedCapabilities() {
        val tag = Tag(id = "t_pace", label = "Quick texter", sets = mapOf("replyPace" to JsonPrimitive("quick")))
        val card = baseCard().copy(
            picks = mapOf("interests" to listOf("interest_ceramics"), "work" to listOf("work_job_student")),
            tags = "Quick texter", replyPace = "quick", userName = "",
            fieldDrafts = mapOf("values" to FieldDraft(listOf("values_x"), "rev1")),
        )
        val e = env(card, tags = listOf(tag))
        val l = launch(e)
        val editMap = edit(l)
        val fields = doc(l)["fields"]!!.jsonObject
        assertTrue("interests" !in editMap, "replacement would discard picks")
        assertTrue("work" !in editMap, "legacy work picks also block replacement")
        assertTrue("values" !in editMap, "generated/derived prose pending review blocks replacement")
        assertTrue("replyPace" !in editMap, "a tag that owns the setting blocks the enum token")
        assertTrue("usualMood" in editMap && "fixTypos" in editMap)
        assertTrue("userName" !in fields, "blank fields stay out of the sparse fields map")
        assertTrue("userName" in editMap, "an eligible blank field still has its token")
        assertTrue("personality" in editMap && "voiceNotes" in editMap && "petPhrases" in editMap)
        for (topic in LinkV2.ADD_TOPICS) assertTrue("add_$topic" in editMap, "addition is offered even for a structured topic: $topic")
        assertTrue("relationshipKind" in editMap)
        assertTrue(fields.containsKey("interests") && fields.containsKey("personality"))
        assertEquals("short texts", fields["voiceNotes"]!!.jsonPrimitive.content)
        assertEquals("ok ok", fields["petPhrases"]!!.jsonPrimitive.content)
    }

    @Test fun typedWeekCustomLabelAndLongFieldRemoveTokens() {
        val week = WeekPlan(listOf(WeekActivity(id = "act_1", kind = WeekKinds.STUDY, title = "Architecture",
            choices = listOf(WeekChoice(instanceId = "c1", id = "w1", meaning = "Rebuilds models")))))
        val e1 = env(baseCard().copy(week = week))
        val weekEdit = edit(launch(e1, now = start + 10))
        assertTrue("work" !in weekEdit)
        assertTrue("add_work" in weekEdit)
        val e2 = env(baseCard().copy(relationship = "best friend from college"))
        assertTrue("relationshipKind" !in edit(launch(e2)))
        val longText = "x".repeat(4097)
        val e3 = env(baseCard().copy(interests = longText))
        val l3 = launch(e3)
        assertTrue("interests" !in edit(l3), "incompatible current length omits the replacement token")
        assertEquals(longText, doc(l3)["fields"]!!.jsonObject["interests"]!!.jsonPrimitive.content, "no v1 field caps on the forward snapshot")
        assertTrue("add_interests" in edit(l3))
    }

    @Test fun localEditsDependenciesAndNewSequencesRotateOnlyWhatTheyShould() {
        val tag = Tag(id = "t_pace", label = "Quick texter", sets = mapOf("replyPace" to JsonPrimitive("quick")))
        val card = baseCard().copy(tags = "Quick texter", replyPace = "quick")
        val e = env(card, tags = listOf(tag))
        val first = launch(e)
        assertTrue("replyPace" !in edit(first))
        accept(e, first, now = start + 20)
        val beforePersonalityVersion = LinkState.fieldVersion(e.store, "personality")
        val beforePaceVersion = LinkState.fieldVersion(e.store, "replyPace")

        // Changing an unrelated memory never bumps a field version.
        e.store.addMemory(Memory(text = "Sam likes pottery", kind = Memory.KIND_FACT, importance = 4, createdAt = start + 25))
        assertEquals(beforePersonalityVersion, LinkState.fieldVersion(e.store, "personality"))
        assertEquals(beforePaceVersion, LinkState.fieldVersion(e.store, "replyPace"))

        // Removing the tag that owns the setting bumps that enum's version and makes it writable again.
        val untagged = card.copy(tags = "")
        storeCard(e.store, untagged)
        LinkState.onCardSaved(e.store, card, untagged, listOf(tag))
        assertEquals(beforePaceVersion + 1, LinkState.fieldVersion(e.store, "replyPace"))
        assertEquals(beforePersonalityVersion, LinkState.fieldVersion(e.store, "personality"))
        val second = launch(e, now = start + 30)
        assertTrue("replyPace" in edit(second), "no owning tag now, so the pace can be approved elsewhere")
        accept(e, second, now = start + 40)
        val personalityToken2 = edit(second).getValue("personality")

        // A local edit away and back increments the version, so the next snapshot rotates the token.
        val away = untagged.copy(personality = "Quiet")
        storeCard(e.store, away); LinkState.onCardSaved(e.store, untagged, away, listOf(tag))
        storeCard(e.store, untagged); LinkState.onCardSaved(e.store, away, untagged, listOf(tag))
        assertTrue(LinkState.fieldVersion(e.store, "personality") >= beforePersonalityVersion + 2)
        val third = launch(e, now = start + 50)
        assertNotEquals(personalityToken2, edit(third).getValue("personality"))
        val person = LinkState.person(e.store)!!
        val grant = LinkState.activeGrant(e.store, gen)!!
        // The edit away and back invalidated the old token by version drift, and the new snapshot's
        // token is tentative until its result is accepted (A2: build is pure with respect to live tokens).
        assertFalse(LinkCapabilities.tokenMatches(e.store, untagged, person, grant, "personality", personalityToken2))
        assertFalse(LinkCapabilities.tokenMatches(e.store, untagged, person, grant, "personality", edit(third).getValue("personality")))
        accept(e, third, now = start + 60)
        assertTrue(LinkCapabilities.tokenMatches(e.store, untagged, person, grant, "personality", edit(third).getValue("personality")))
    }

    @Test fun factsCoverProfileVoiceRoutinePeopleEventsNotesAndDetails() {
        val options = mapOf("interests" to OptionFile(
            field = "interests", status = OptionFile.STATUS_COMPLETE,
            parts = listOf(OptionPart(id = "main", label = "Interests")),
            options = listOf(OptionItem(id = "interest_ceramics", part = "main", label = "Ceramics", text = "Makes pottery.")),
        ))
        val card = baseCard().copy(
            interests = "", picks = mapOf("interests" to listOf("interest_ceramics")),
            additionalDetails = mapOf("interests" to listOf(SupplementalDetail("ad1", "Collects concert tickets", 5, 0, "companion2"))),
        )
        val e = env(card)
        val life = LifeRecords(e.store)
        life.saveRoutine(Routine(listOf(RoutineBlock(days = "Sat", start = "08:00", end = "14:00", what = "Café shift", where = "café", phone = "away", id = "blk_1"))))
        life.saveCast(CastMember(id = "c1", name = "Leela", relation = "friend", traits = "dry humour"))
        e.store.putRecord(ShapingEvents.KIND, "se1", lenientJson.encodeToString(ShapingEvent.serializer(),
            ShapingEvent(id = "se1", title = "Moved city", effectNow = "Still finds new cities exciting")))
        UsNotes.add(e.store, "We talk openly about family.", 123, "companion2")

        val first = launch(e, options = options)
        val facts = doc(first)["facts"]!!.jsonArray.map { it.jsonObject }
        val byField = facts.groupBy { it["field"]!!.jsonPrimitive.content }
        assertTrue(byField.getValue("interests").any { it["text"]!!.jsonPrimitive.content == "Makes pottery." })
        assertTrue(byField.getValue("interests").any { it["text"]!!.jsonPrimitive.content == "Collects concert tickets" })
        assertTrue(byField.getValue("voiceNotes").any { it["text"]!!.jsonPrimitive.content == "short texts" })
        assertTrue(byField.getValue("petPhrases").any { it["text"]!!.jsonPrimitive.content == "ok ok" })
        assertTrue(byField.getValue("routine").any { val t = it["text"]!!.jsonPrimitive.content; t.contains("Sat 08:00-14:00") && t.contains("Café shift") && t.contains("phone away") })
        assertTrue(byField.getValue("people").any { it["text"]!!.jsonPrimitive.content.contains("Leela") })
        assertTrue(byField.getValue("events").any { it["text"]!!.jsonPrimitive.content.contains("Still finds new cities exciting") })
        assertTrue(byField.getValue("relationshipNote").any { it["text"]!!.jsonPrimitive.content.contains("We talk openly about family.") })
        val ids = facts.map { it["id"]!!.jsonPrimitive.content }
        assertEquals(ids.size, ids.toSet().size, "fact ids are unique")
        assertTrue(ids.all { LinkV2.wireId(it) })

        accept(e, first, now = start + 20)
        val secondFacts = doc(launch(e, now = start + 30, options = options))["facts"]!!.jsonArray.map { it.jsonObject }
        assertEquals(ids, secondFacts.map { it["id"]!!.jsonPrimitive.content }, "fact ids are stable across snapshots")
    }

    private fun buildSnapshot(store: InMemoryStore, card: CharacterCard, limit: Int, seq: Long = 1, transfer: String = "s$seq", now: Long = start + 10): LinkSnapshot.BuildResult {
        val grant = LinkGrant("g1", "p1", gen, true, start)
        return LinkSnapshot.build(store, { card }, emptyMap(), WeekContent.EMPTY, emptyList(), "p1", grant, transfer, seq, now, limit)
    }

    @Test fun memoriesAndMessagesFollowDocumentedPriorityAndOrder() {
        val store = InMemoryStore()
        val card = baseCard().copy(personality = "Warm")
        storeCard(store, card)
        val m1 = store.addMemory(Memory(text = "older important", kind = Memory.KIND_FACT, importance = 9, createdAt = 100))
        val m2 = store.addMemory(Memory(text = "newer important", kind = Memory.KIND_FACT, importance = 9, createdAt = 200))
        val m3 = store.addMemory(Memory(text = "less important", kind = Memory.KIND_FACT, importance = 4, createdAt = 300))
        store.addMessage(Message(role = Role.USER, text = "third", createdAt = 30, deliverAt = 30))
        store.addMessage(Message(role = Role.USER, text = "first", createdAt = 10, deliverAt = 10))
        store.addMessage(Message(role = Role.COMPANION, text = "second", createdAt = 20, deliverAt = 20))
        val built = assertIs<LinkSnapshot.BuildResult.Ok>(buildSnapshot(store, card, 1_000_000)).built
        val d = lenientJson.parseToJsonElement(String(built.bytes, Charsets.UTF_8)).jsonObject
        assertEquals(listOf("m$m2", "m$m1", "m$m3"), d["memories"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content })
        assertEquals(listOf("first", "second", "third"), d["messages"]!!.jsonArray.map { it.jsonObject["text"]!!.jsonPrimitive.content })
        assertEquals(listOf(10L, 20L, 30L), d["messages"]!!.jsonArray.map { it.jsonObject["at"]!!.jsonPrimitive.long })
        assertEquals(0, d["moreMemories"]!!.jsonPrimitive.intOrNull)
        assertEquals(0, d["moreMessages"]!!.jsonPrimitive.intOrNull)
    }

    @Test fun capacitySkipsALargeRowWholeThenTakesLaterShorterOnes() {
        val card = baseCard().copy(personality = "Warm")
        fun probe(limit: Int): LinkSnapshot.BuildResult {
            val store = InMemoryStore()
            storeCard(store, card)
            store.addMessage(Message(role = Role.USER, text = "LARGE-" + "x".repeat(4000), createdAt = 40, deliverAt = 40))
            store.addMessage(Message(role = Role.USER, text = "short-one", createdAt = 30, deliverAt = 30))
            store.addMessage(Message(role = Role.USER, text = "short-two", createdAt = 20, deliverAt = 20))
            return buildSnapshot(store, card, limit)
        }
        val baseStore = InMemoryStore(); storeCard(baseStore, card)
        val baseSize = assertIs<LinkSnapshot.BuildResult.Ok>(buildSnapshot(baseStore, card, 1_000_000)).built.bytes.size
        val full = assertIs<LinkSnapshot.BuildResult.Ok>(probe(1_000_000)).built
        var chosen: LinkSnapshot.Built? = null
        for (limit in baseSize + 10..full.bytes.size) {
            val r = probe(limit) as? LinkSnapshot.BuildResult.Ok ?: continue
            val b = r.built
            val d = lenientJson.parseToJsonElement(String(b.bytes, Charsets.UTF_8)).jsonObject
            val texts = d["messages"]!!.jsonArray.map { it.jsonObject["text"]!!.jsonPrimitive.content }
            if (texts == listOf("short-two", "short-one")) {
                chosen = b
                assertEquals(1, d["moreMessages"]!!.jsonPrimitive.intOrNull, "the skipped large row is counted once")
                assertTrue(b.bytes.size <= limit)
                break
            }
        }
        assertNotNull(chosen, "the algorithm must skip the newest large row and still take later shorter rows")
        // Exact boundary: the full body fits at exactly its own size and never exceeds the limit.
        val exact = assertIs<LinkSnapshot.BuildResult.Ok>(probe(full.bytes.size)).built
        assertEquals(full.bytes.size, exact.bytes.size)
        val oneLess = probe(full.bytes.size - 1)
        when (oneLess) {
            is LinkSnapshot.BuildResult.Ok -> assertTrue(oneLess.built.bytes.size <= full.bytes.size - 1)
            LinkSnapshot.BuildResult.TooLarge -> Unit
            LinkSnapshot.BuildResult.Busy -> throw AssertionError("no source churn in this fixture")
        }
        // A profile alone over the ceiling is refused, with no partial body.
        assertIs<LinkSnapshot.BuildResult.TooLarge>(probe(baseSize - 1))
    }

    @Test fun oversizedProfileRefusalKeepsPreviousCopyAndLastSuccess() {
        val e = env(baseCard())
        val first = launch(e)
        accept(e, first, now = start + 20)
        val base1 = LinkState.acknowledgedBase(e.store, first.person, first.grant)
        val lastSuccess = LinkState.result(e.store).lastFullSuccessAt
        storeCard(e.store, baseCard().copy(personality = "x".repeat(2000)))
        val blocked = assertIs<LinkSyncPlan.Blocked>(LinkSender.planSync(e.store, e.staging, gen, LinkPeerState.READY, start + 30, emptyMap(), WeekContent.EMPTY, emptyList(), maxBytes = 500))
        assertEquals(LinkV2.Status.TOO_LARGE, blocked.status)
        assertEquals(LinkSender.TOO_LARGE, blocked.message)
        assertEquals(base1, LinkState.acknowledgedBase(e.store, first.person, first.grant), "a refusal leaves the previous base intact")
        assertEquals(lastSuccess, LinkState.result(e.store).lastFullSuccessAt, "last full success stays")
        assertEquals(LinkV2.Status.TOO_LARGE.name, LinkState.result(e.store).status)
        assertEquals(LinkSender.TOO_LARGE, LinkSender.uiState(e.store, gen, LinkPeerState.READY, start + 40).lastMessage)
    }
}
