package com.companionapp.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CompanionShareTest {

    private var on = true
    private var receiver = ReceiverState.READY
    private var json = """{"schema_version":1,"companion_id":"companionapp.character","takenAt":1}"""
    private var snapshotReads = 0
    private var receiverChecks = 0

    private val share = CompanionShare(
        sharingOn = { on },
        receiver = { receiverChecks++; receiver },
        snapshot = { snapshotReads++; json },
    )

    @Test
    fun sendHandsOverTheSnapshotOnce() {
        val plan = assertIs<SharePlan.Launch>(share.plan(ShareMode.SEND))
        assertEquals(ShareMode.SEND, plan.mode)
        assertEquals(json, plan.snapshotJson)
        assertEquals(1, snapshotReads)
    }

    @Test
    fun switchOffBlocksSendAndUpdateWithoutReadingAnything() {
        on = false
        assertEquals(CompanionShare.SHARING_OFF, assertIs<SharePlan.Blocked>(share.plan(ShareMode.SEND)).message)
        assertEquals(CompanionShare.SHARING_OFF, assertIs<SharePlan.Blocked>(share.plan(ShareMode.UPDATE, confirmed = true)).message)
        assertEquals(0, snapshotReads)
        assertEquals(0, receiverChecks)
    }

    @Test
    fun signatureMismatchBlocksTheSend() {
        receiver = ReceiverState.SIGNATURE_MISMATCH
        assertEquals(CompanionShare.SIGNATURE_MISMATCH, assertIs<SharePlan.Blocked>(share.plan(ShareMode.SEND)).message)
        assertEquals(CompanionShare.SIGNATURE_MISMATCH, assertIs<SharePlan.Blocked>(share.plan(ShareMode.UPDATE, confirmed = true)).message)
        assertEquals(0, snapshotReads)
    }

    @Test
    fun missingAppBlocksTheSend() {
        receiver = ReceiverState.NOT_INSTALLED
        assertEquals(CompanionShare.NOT_INSTALLED, assertIs<SharePlan.Blocked>(share.plan(ShareMode.SEND)).message)
        assertEquals(0, snapshotReads)
    }

    @Test
    fun updateNeedsConfirmationAndCancelReadsNothing() {
        assertEquals(CompanionShare.UPDATE_CANCELLED, assertIs<SharePlan.Blocked>(share.plan(ShareMode.UPDATE)).message)
        assertEquals(0, snapshotReads)
        assertEquals(0, receiverChecks)
        val plan = assertIs<SharePlan.Launch>(share.plan(ShareMode.UPDATE, confirmed = true))
        assertEquals(ShareMode.UPDATE, plan.mode)
    }

    @Test
    fun noCompanionAndOversizeAreBlocked() {
        json = ""
        assertEquals(CompanionShare.NO_COMPANION, assertIs<SharePlan.Blocked>(share.plan(ShareMode.SEND)).message)
        json = "x".repeat(ShareContract.MAX_SNAPSHOT_BYTES + 1)
        assertEquals(CompanionShare.TOO_LARGE, assertIs<SharePlan.Blocked>(share.plan(ShareMode.SEND)).message)
    }

    @Test
    fun resultsReadPlainly() {
        assertEquals("Sent to Companion 2.", share.describe(ShareMode.SEND, -1, "OK", null))
        assertEquals("Updated in Companion 2.", share.describe(ShareMode.UPDATE, -1, "OK", null))
        assertTrue(share.describe(ShareMode.SEND, 1, "DUPLICATE", "already stored").contains("Use Update"))
        assertEquals("Companion 2 turned it down: unsupported schema version.",
            share.describe(ShareMode.SEND, 0, "REJECTED", "unsupported schema version"))
        assertEquals("Companion 2 turned it down: no reason given.", share.describe(ShareMode.SEND, 0, "REJECTED", "  "))
        // A crash, a back press or no answer comes back as cancelled with no result: not sent.
        assertEquals("Companion 2 didn't answer, so nothing was sent.", share.describe(ShareMode.SEND, 0, null, null))
        // An OK code without the OK result, or anything unknown, never reads as sent.
        assertTrue(share.describe(ShareMode.SEND, -1, null, null).contains("not sent"))
        assertTrue(share.describe(ShareMode.SEND, 7, "OK", null).contains("not sent"))
    }

    @Test
    fun theirReasonIsCappedToOneShortLine() {
        val line = share.describe(ShareMode.SEND, 0, "REJECTED", "a\nb " + "x".repeat(500))
        assertTrue(!line.contains('\n'))
        assertTrue(line.length < CompanionShare.REASON_CHARS + 60)
    }

    @Test
    fun pinnedCertificateDecodesToThirtyTwoBytes() {
        val bytes = ShareContract.certBytes()
        assertEquals(32, bytes.size)
        assertEquals(ShareContract.CERT_SHA256, bytes.joinToString("") { "%02x".format(it) })
    }

    @Test
    fun cleanupOnlyTouchesTheRetiredModulesKeys() {
        val aliases = listOf("companion-openrouter", "companion-github", "companion-deepseek",
            "companion2-openrouter", "companion2-gate", "companion2-store", "companion2-variant-3")
        assertEquals(listOf("companion2-openrouter", "companion2-gate", "companion2-store", "companion2-variant-3"),
            RetiredModuleData.aliasesToDelete(aliases))
        assertTrue(RetiredModuleData.VAULT_PREFERENCE_KEYS.all { it.startsWith("module.") })
    }

    @Test
    fun sharingHasNoSchedulingSurface() {
        val forbidden = listOf("schedule", "timer", "auto", "background", "periodic", "poll", "alarm", "repeat")
        val names = CompanionShare::class.java.declaredMethods.map { it.name.lowercase() }
        for (name in names) for (bad in forbidden) assertTrue(!name.contains(bad), "CompanionShare must not have $name")
    }

    @Test
    fun onlyTheShareScreenSendsAndNothingStartsItAutomatically() {
        // Source check over the app module: the snapshot extra and the share intent are used
        // in exactly the two share files, and no worker, receiver, scheduler or alarm builds
        // a snapshot or a share plan.
        val appSrc = File("../app/src/main/java")
        assertTrue(appSrc.isDirectory, "app sources not found from ${File(".").absolutePath}")
        val files = appSrc.walkTopDown().filter { it.extension == "kt" }.toList()
        val usesShareIntent = files.filter { f -> f.readText().let { "shareIntent(" in it || "EXTRA_SNAPSHOT_JSON" in it } }
            .map { it.name }.toSet()
        assertEquals(setOf("ShareAndroid.kt", "ShareScreen.kt"), usesShareIntent)
        val buildsSnapshots = files.filter { f -> f.readText().let { "snapshotJson(" in it || "CompanionShare(" in it } }
            .map { it.name }.toSet()
        assertEquals(setOf("ShareScreen.kt"), buildsSnapshots)
        // In the screen, the plan is made only inside tap(), and tap() is called only from button handlers.
        val screen = files.single { it.name == "ShareScreen.kt" }.readText()
        val calls = Regex("""\btap\(ShareMode\.""").findAll(screen).count()
        val inClicks = Regex("""onClick = \{[^}]*\btap\(ShareMode\.""").findAll(screen).count()
        assertEquals(calls, inClicks, "tap() must only be called from onClick handlers")
        assertTrue(calls >= 2)
        assertTrue("LaunchedEffect" !in screen && "DisposableEffect" !in screen, "no effect may start a send when the screen opens")

        val manifest = File("../app/src/main/AndroidManifest.xml").readText()
        assertTrue("<service" !in manifest && "<provider" !in manifest, "sharing adds no service or provider")
        assertTrue("""<package android:name="${ShareContract.PACKAGE}" />""" in manifest, "the queries entry for Companion 2 is present")
    }
}
