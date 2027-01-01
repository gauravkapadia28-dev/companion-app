package com.companionapp.core

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** P4-12: legacy supplemental details migrate once into deterministic topic fields and entries. */
class SupplementalDetailMigrationTest {
    private val gen = 5L
    private val baseNow = 1_800_000_000_000L

    @Test fun convertsLegacyDetailsIdempotentlyIntoDeterministicTopicFieldPreservingTextTagsAndTimestamp() {
        var card = SupplementalDetails.add(
            CharacterCard(name = "Mira"),
            topic = "work",
            id = "ad7",
            text = "Runs a weekend stall",
            at = 1234L,
            source = "companion2",
            allowLegacyImport = true,
        )
        card = SupplementalDetails.tag(card, "work", "ad7", "market, weekends")
        card = SupplementalDetails.edit(card, "work", "ad7", "Runs a Saturday market stall")

        val once = SupplementalDetails.convertToProfileEntries(card)
        val twice = SupplementalDetails.convertToProfileEntries(once)

        assertEquals(once, twice, "conversion is idempotent")
        for (result in listOf(once, twice)) {
            assertTrue(result.additionalDetails.isEmpty())
            val field = result.profileFields.single { it.id == "pf_supp_work" }
            assertEquals(Entry.Topic.WEEK.name, field.topic)
            assertEquals(Entry.Topic.WEEK.name, ProfileDetails.topicOf(result, field.id), "the field is not Unfiled")
            val entry = result.profileEntries.single { it.id == "supp_work_ad7" }
            assertEquals("Runs a Saturday market stall", entry.text)
            assertEquals(listOf("market", "weekends"), entry.tags)
            assertEquals(1234L, entry.at)
            assertEquals(1, entry.version)
            assertEquals(field.id, entry.fieldId)
            assertTrue(ProfileDetails.unfiled(result).isEmpty(), "converted entries are never Unfiled")
        }
    }

    @Test fun blocksNewSupplementalDetailCreationWithoutFlag() {
        val card = CharacterCard(name = "Mira")
        val error = assertFailsWith<IllegalArgumentException> {
            SupplementalDetails.add(card, "work", "d1", "text", 1000L)
        }
        assertTrue("disabled" in error.message.orEmpty())
    }

    private class Env(val store: InMemoryStore, val engine: CompanionEngine, val staging: LinkStaging)

    private fun env(): Env {
        val store = InMemoryStore()
        val clock = FixedClock(baseNow)
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        val engine = CompanionEngine(
            store,
            Router(FakeClient { _, _ -> "{}" }, store, { b }, { settings }, clock),
            { b }, { settings }, clock, Random(3),
        )
        assertTrue(engine.saveCharacter(
            CharacterCard(
                name = "Mira", userName = "Sam", pronouns = "she/her", relationship = "close friend",
                relationshipKind = "close friend", stage = "middle", interests = "Ceramics",
                voice = VoiceProfile(notes = "short texts", petPhrases = "ok ok", emojiRate = 0.1),
            ),
        ))
        return Env(store, engine, LinkStaging(Files.createTempDirectory("supp-migration-").toFile()))
    }

    private fun baseline(e: Env): Pair<LinkGrant, Map<String, String>> {
        assertTrue(LinkSender.setAllowed(e.store, e.staging, gen, true, baseNow))
        var tokens = emptyMap<String, String>()
        for (i in 1..7) {
            val launch = assertIs<LinkSyncPlan.Launch>(
                LinkSender.planSync(e.store, e.staging, gen, LinkPeerState.READY, baseNow + i),
            )
            assertIs<LinkSyncOutcome.Accepted>(
                LinkSender.recordResult(e.store, e.staging, gen, launch.transfer, LinkV2.CODE_OK, "APPLIED", null, baseNow + i),
            )
            tokens = lenientJson.parseToJsonElement(String(launch.bytes, Charsets.UTF_8)).jsonObject["edit"]!!
                .jsonObject.mapValues { it.value.jsonPrimitive.content }
        }
        return LinkState.activeGrant(e.store, gen)!! to tokens
    }

    private fun returnAdd(grant: LinkGrant, token: String, text: String, transfer: String = "r1"): ByteArray {
        val change = "{\"field\":${JsonPrimitive("add_work")},\"token\":${JsonPrimitive(token)},\"value\":${JsonPrimitive(text)}}"
        return buildString {
            append("{\"v\":2")
            append(",\"person\":").append(JsonPrimitive(grant.person))
            append(",\"grant\":").append(JsonPrimitive(grant.id))
            append(",\"transfer\":").append(JsonPrimitive(transfer))
            append(",\"base\":7")
            append(",\"changes\":[").append(change).append("]")
            append('}')
        }.toByteArray(Charsets.UTF_8)
    }

    @Test fun companion2ReturnAndConditionalUndoWorkAfterAutoConversion() {
        run {
            val e = env()
            val (grant, tokens) = baseline(e)
            val result = LinkReturn.apply(e.engine, gen, returnAdd(grant, tokens.getValue("add_work"), "Runs a weekend stall"), baseNow + 100)
            assertEquals(LinkV2.Status.APPLIED, result.status)
            val changeId = assertNotNull(result.changeId)
            val card = e.engine.character()
            assertTrue(card.additionalDetails.isEmpty(), "the returned detail was auto-converted")
            val field = card.profileFields.single { it.id == "pf_supp_work" }
            assertEquals(Entry.Topic.WEEK.name, field.topic)
            val entry = card.profileEntries.single { it.id == "supp_work_ad1" }
            assertEquals("Runs a weekend stall", entry.text)
            assertEquals(field.id, entry.fieldId)

            val undo = e.engine.evolution.undoWithResult(changeId)
            assertTrue(undo.undone)
            assertTrue(undo.skippedItems.isEmpty(), "the unchanged migrated entry is removed: ${undo.skippedItems}")
            assertTrue(e.engine.character().profileEntries.none { it.id == "supp_work_ad1" })
        }

        run {
            val e = env()
            val (grant, tokens) = baseline(e)
            val result = LinkReturn.apply(e.engine, gen, returnAdd(grant, tokens.getValue("add_work"), "Runs a weekend stall"), baseNow + 100)
            assertEquals(LinkV2.Status.APPLIED, result.status)
            val changeId = assertNotNull(result.changeId)
            val card = e.engine.character()
            val entry = card.profileEntries.single { it.id == "supp_work_ad1" }
            assertEquals(0, entry.version)
            val edited = ProfileDetails.edit(card, entry.id, "Runs a Saturday market stall")
            assertEquals(1, edited.profileEntries.single { it.id == entry.id }.version)
            assertTrue(e.engine.saveCharacter(edited))

            val undo = e.engine.evolution.undoWithResult(changeId)
            assertTrue(undo.undone)
            assertTrue(undo.skippedItems.contains("Additional work detail: changed"), undo.skippedItems.toString())
            val after = e.engine.character().profileEntries.single { it.id == entry.id }
            assertEquals("Runs a Saturday market stall", after.text)
            assertEquals(1, after.version)
        }
    }
}
