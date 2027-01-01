package com.companionapp.core

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Round 4, A-D3: native card validation (D17) and supplemental detail identity (D12).
 * The native name must be a JSON string (never numeric/null/object); every imported detail ID is
 * reserved transactionally, allocated collision-free, and ambiguous duplicates are refused.
 */
class AD3ImportTest {
    private val tags = repoBehaviour().tags.tags
    private val baseNow = 1_800_000_000_000L
    private val gen = 5L

    private fun native(own: String): String =
        """{"spec":"chara_card_v2","spec_version":"2.0","data":{"name":"ignored","extensions":{"companion_app":$own}}}"""

    // ---- D17: native card validation ----------------------------------------------------------

    @Test fun d17NonStringNativeNamesAreRefusedBeforePreview() {
        val cases = listOf(
            "\"name\":123", "\"name\":1.5", "\"name\":true", "\"name\":false", "\"name\":null",
            "\"name\":{\"first\":\"Mira\"}", "\"name\":[\"Mira\"]",
        )
        for (field in cases) {
            val p = CardImport.preview(native("""{$field,"personality":"quiet"}"""), tags)
            assertTrue(p.native, field)
            assertFalse(p.usable, "the card is refused for $field")
            assertNull(p.card, field)
            assertNotNull(p.error, field)
            assertTrue("name isn't text" in p.error!!, "$field -> ${p.error}")
        }
        // A valid JSON string still previews; a blank string stays the informational missing-name state.
        val ok = CardImport.preview(native("""{"name":"Mira","personality":"quiet"}"""), tags)
        assertEquals("Mira", ok.name)
        assertTrue(ok.usable, ok.error)
        val blank = CardImport.preview(native("""{"name":"  ","personality":"quiet"}"""), tags)
        assertNull(blank.error)
        assertTrue(blank.missingName)
        assertTrue(blank.usable)
        // Valid legacy fixtures still migrate (strict decoding does not break old cards).
        val fixture = java.io.File("src/test/resources/fixtures/card-v1.json").readText()
        val legacy = CardImport.preview(native(fixture), tags)
        assertTrue(legacy.usable, legacy.error)
        assertEquals("Asha", legacy.name)
        assertEquals("babe", legacy.card?.neverWords)
    }

    @Test fun d17NestedWrongTypesAreRefusedGracefully() {
        val cases = listOf(
            """{"name":"Mira","voice":{"notes":5}}""",
            """{"name":"Mira","picks":{"work":[1,"work_baker"]}}""",
            """{"name":"Mira","schedule":{"wake":730}}""",
            """{"name":"Mira","additionalDetails":{"work":[{"id":7,"text":"x"}]}}""",
            """{"name":"Mira","voice":"loud"}""",
        )
        for (own in cases) {
            val p = CardImport.preview(native(own), tags) // never throws
            assertTrue(p.native, own)
            assertFalse(p.usable, own)
            assertNull(p.card, own)
            assertNotNull(p.error, own)
            assertTrue("name isn't text" !in p.error!!, own)
        }
        // Healthy control: the same shapes with the right types preview and keep their values.
        val ok = CardImport.preview(
            native("""{"name":"Mira","voice":{"notes":"short"},"picks":{"work":["work_baker"]},"schedule":{"wake":"07:30"}}"""),
            tags,
        )
        assertTrue(ok.usable, ok.error)
        assertEquals("short", ok.card?.voice?.notes)
        assertEquals("07:30", ok.card?.schedule?.wake)
    }

    // ---- D12: detail identity -----------------------------------------------------------------

    private class Env(val store: InMemoryStore, val engine: CompanionEngine, val staging: LinkStaging)

    private fun env(card: CharacterCard): Env {
        val store = InMemoryStore()
        val clock = FixedClock(baseNow)
        val b = repoBehaviour()
        val settings = UserSettings(slipOneIn = 0.0, pacing = false, outreach = false, web = false)
        val engine = CompanionEngine(store, Router(FakeClient { _, _ -> "{}" }, store, { b }, { settings }, clock),
            { b }, { settings }, clock, Random(3))
        assertTrue(engine.saveCharacter(card))
        return Env(store, engine, LinkStaging(Files.createTempDirectory("ad3-import-").toFile()))
    }

    private fun mira(extra: Map<String, List<SupplementalDetail>> = emptyMap()): CharacterCard = CharacterCard(
        name = "Mira", userName = "Sam", pronouns = "she/her", relationship = "close friend",
        relationshipKind = "close friend", stage = "middle", interests = "Ceramics",
        voice = VoiceProfile(notes = "short texts", petPhrases = "ok ok", emojiRate = 0.1),
        additionalDetails = extra,
    )


    @Test fun d12ImportedDetailIdIsReservedAndNeverReallocatedAcrossAddEditDeleteAndReopen() {
        val imported = mira(mapOf("work" to listOf(SupplementalDetail("ad1", "Collects concert tickets", 10, 0, "companion2"))))
        val e = env(imported)
        // The imported detail ID reserved the counter in the same save transaction.
        assertEquals("2", e.store.get(LinkReturn.DETAIL_NEXT))
        val saved = e.engine.character()
        assertTrue(saved.additionalDetails.isEmpty(), "the imported detail auto-migrates on save")
        assertTrue(saved.profileFields.any { it.id == "pf_supp_work" })
        assertEquals("supp_work_ad1", saved.profileEntries.single().id)
        assertEquals("pf_supp_work", saved.profileEntries.single().fieldId)
        assertEquals("Collects concert tickets", saved.profileEntries.single().text)
        assertEquals(10L, saved.profileEntries.single().at)

        // Next local allocation skips the imported ID.
        val nextId = SupplementalDetails.nextDetailId(e.store, saved)
        assertEquals("ad2", nextId)
        val added = SupplementalDetails.add(imported, "work", nextId, "Runs a weekend stall", baseNow + 5, allowLegacyImport = true)
        val edited = SupplementalDetails.edit(added, "work", "ad1", "Collects signed concert tickets")
        assertEquals(1, edited.additionalDetails.getValue("work").first { it.id == "ad1" }.version)
        assertEquals(0, edited.additionalDetails.getValue("work").first { it.id == "ad2" }.version)
        assertFailsWith<IllegalArgumentException> {
            SupplementalDetails.add(edited, "interests", "ad1", "Duplicate", baseNow, allowLegacyImport = true)
        }
        assertTrue(e.engine.saveCharacter(edited))
        val afterEdit = e.engine.character()
        assertTrue(afterEdit.additionalDetails.isEmpty())
        assertEquals(listOf("supp_work_ad1", "supp_work_ad2"), afterEdit.profileEntries.map { it.id })
        assertEquals(listOf("Collects signed concert tickets", "Runs a weekend stall"), afterEdit.profileEntries.map { it.text })
        assertEquals(listOf(1, 0), afterEdit.profileEntries.map { it.version })

        // Delete affects only that one detail.
        val removed = SupplementalDetails.remove(edited, "work", "ad2")
        assertEquals(listOf("ad1"), removed.additionalDetails.getValue("work").map { it.id })
        assertTrue(e.engine.saveCharacter(removed))
        val afterRemove = e.engine.character()
        assertEquals(listOf("supp_work_ad1"), afterRemove.profileEntries.map { it.id })
        assertEquals("Collects signed concert tickets", afterRemove.profileEntries.single().text)

        // Export/re-import round trip keeps the exact IDs.
        val b = repoBehaviour()
        val exported = CardExport.toV2(afterRemove, options = b.options, weekContent = b.weekContent)
        val preview = CardImport.preview(exported, b.tags.tags)
        assertTrue(preview.usable, preview.error)
        assertEquals(listOf("supp_work_ad1"), preview.card!!.profileEntries.map { it.id })
        assertEquals("Collects signed concert tickets", preview.card!!.profileEntries.single().text)

        // Reopen: a fresh engine over the same store keeps the counter and never reuses ad1.
        val reopened = CompanionEngine(e.store, Router(FakeClient { _, _ -> "{}" }, e.store, { b }, { UserSettings() }, FixedClock(baseNow)),
            { b }, { UserSettings() }, FixedClock(baseNow), Random(4))
        assertTrue(reopened.character().additionalDetails.isEmpty())
        assertEquals(listOf("supp_work_ad1"), reopened.character().profileEntries.map { it.id })
        assertEquals("Collects signed concert tickets", reopened.character().profileEntries.single().text)
        assertEquals("ad3", SupplementalDetails.nextDetailId(e.store, reopened.character()))
    }

    @Test fun d12DuplicateImportedDetailIdentitiesAreRefusedExplicitly() {
        val duplicated = mira(mapOf("work" to listOf(
            SupplementalDetail("ad1", "One", 10, 0, "companion2"),
            SupplementalDetail("ad1", "Two", 11, 0, "companion2"),
        )))
        assertEquals(listOf("ad1"), SupplementalDetails.duplicateIds(duplicated))
        val crossTopic = mira(mapOf(
            "work" to listOf(SupplementalDetail("ad1", "One", 10, 0, "companion2")),
            "home" to listOf(SupplementalDetail("ad1", "Two", 11, 0, "companion2")),
        ))
        assertEquals(listOf("ad1"), SupplementalDetails.duplicateIds(crossTopic))
        assertTrue(SupplementalDetails.duplicateIds(mira()).isEmpty())

        // The native preview refuses a duplicate-identity card before anything can be applied.
        val b = repoBehaviour()
        val exported = CardExport.toV2(duplicated, options = b.options, weekContent = b.weekContent)
        val preview = CardImport.preview(exported, b.tags.tags)
        assertFalse(preview.usable)
        assertNull(preview.card)
        assertTrue("same ID" in (preview.error ?: ""), preview.error)
        // A healthy card with unique IDs passes the same check.
        val healthy = CardImport.preview(CardExport.toV2(mira(mapOf("work" to listOf(
            SupplementalDetail("ad1", "One", 10, 0, "companion2"),
            SupplementalDetail("ad2", "Two", 11, 0, "companion2"),
        ))), options = b.options, weekContent = b.weekContent), b.tags.tags)
        assertTrue(healthy.usable, healthy.error)
    }

    // A minimal approved-return fixture (same shape as LinkReturnTest) for the import + return-add case.

    private fun allow(e: Env) = assertTrue(LinkSender.setAllowed(e.store, e.staging, gen, true, baseNow), "link allowed")

    private fun baseline(e: Env, seq: Long = 7): Map<String, String> {
        allow(e)
        var tokens = emptyMap<String, String>()
        for (i in 1..seq) {
            val l = assertIs<LinkSyncPlan.Launch>(
                LinkSender.planSync(e.store, e.staging, gen, LinkPeerState.READY, baseNow + i),
            )
            assertIs<LinkSyncOutcome.Accepted>(
                LinkSender.recordResult(e.store, e.staging, gen, l.transfer, LinkV2.CODE_OK, "APPLIED", null, baseNow + i),
            )
            tokens = lenientJson.parseToJsonElement(String(l.bytes, Charsets.UTF_8)).jsonObject["edit"]!!
                .jsonObject.mapValues { it.value.jsonPrimitive.content }
        }
        return tokens
    }

    private fun ch(field: String, token: String, value: String) =
        "{\"field\":${JsonPrimitive(field)},\"token\":${JsonPrimitive(token)},\"value\":${JsonPrimitive(value)}}"

    private fun ret(grant: LinkGrant, base: Long, transfer: String, changes: List<String>): ByteArray =
        ("{\"v\":2,\"person\":${JsonPrimitive(grant.person)},\"grant\":${JsonPrimitive(grant.id)}," +
            "\"transfer\":${JsonPrimitive(transfer)},\"base\":$base,\"changes\":[${changes.joinToString(",")}]}").toByteArray()

    @Test fun d12ImportThenReturnAddKeepsBothAndUndoNeverRetargetsAnotherDetail() {
        val imported = mira(mapOf("work" to listOf(SupplementalDetail("ad1", "Collects concert tickets", 10, 0, "companion2"))))
        val e = env(imported)
        val tokens = baseline(e)
        val grant = LinkState.activeGrant(e.store, gen)!!
        val r1 = ret(grant, 7, "r-add", listOf(ch("add_work", tokens.getValue("add_work"), "Runs a weekend stall")))
        val applied = LinkReturn.apply(e.engine, gen, r1, baseNow + 100)
        assertEquals(LinkV2.Status.APPLIED, applied.status)

        // Both details are kept: the imported ad1 and the returned, collision-free ad2, as saved details.
        val card = e.engine.character()
        assertTrue(card.additionalDetails.isEmpty())
        fun savedWork(c: CharacterCard) = c.profileEntries.filter { it.fieldId == "pf_supp_work" }
        assertEquals(listOf("supp_work_ad1", "supp_work_ad2"), savedWork(card).map { it.id })
        assertEquals(listOf("Collects concert tickets", "Runs a weekend stall"), savedWork(card).map { it.text })
        assertEquals("3", e.store.get(LinkReturn.DETAIL_NEXT))

        // The owner deliberately removes the returned ad2 and adds a new local detail. It must get ad3.
        val withoutReturned = ProfileDetails.delete(card, "supp_work_ad2")
        val localId = SupplementalDetails.nextDetailId(e.store, withoutReturned)
        assertEquals("ad3", localId)
        assertTrue(e.engine.saveCharacter(SupplementalDetails.add(withoutReturned, "work", localId, "Bakes on Sundays", baseNow + 150, allowLegacyImport = true)))

        // Undo of the return reports ad2 as already removed and never touches ad1 or the new ad3.
        val undo = e.engine.evolution.undoWithResult(applied.changeId!!)
        assertTrue(undo.undone)
        assertTrue(undo.skippedItems.contains("Additional work detail: already removed"), undo.skippedItems.toString())
        val after = savedWork(e.engine.character())
        assertEquals(listOf("supp_work_ad1", "supp_work_ad3"), after.map { it.id })
        assertEquals(listOf("Collects concert tickets", "Bakes on Sundays"), after.map { it.text })

        // A second return add (ad4) is undone alone, leaving ad1 and ad3 untouched.
        val tokens2 = baseline(e)
        val grant2 = LinkState.activeGrant(e.store, gen)!!
        val r2 = ret(grant2, 14, "r-add-2", listOf(ch("add_work", tokens2.getValue("add_work"), "Teaches pottery")))
        val applied2 = LinkReturn.apply(e.engine, gen, r2, baseNow + 300)
        assertEquals(LinkV2.Status.APPLIED, applied2.status)
        assertEquals(listOf("supp_work_ad1", "supp_work_ad3", "supp_work_ad4"), savedWork(e.engine.character()).map { it.id })
        val undo2 = e.engine.evolution.undoWithResult(applied2.changeId!!)
        assertTrue(undo2.undone)
        assertEquals(listOf("supp_work_ad1", "supp_work_ad3"), savedWork(e.engine.character()).map { it.id })
        // Reopen keeps the same identities and a fresh allocation stays collision-free.
        assertEquals("ad5", SupplementalDetails.nextDetailId(e.store, e.engine.character()))
        val b = repoBehaviour()
        val preview = CardImport.preview(CardExport.toV2(e.engine.character(), options = b.options, weekContent = b.weekContent), b.tags.tags)
        assertTrue(preview.usable, preview.error)
        assertEquals(listOf("supp_work_ad1", "supp_work_ad3"), savedWork(preview.card!!).map { it.id })
    }
}

