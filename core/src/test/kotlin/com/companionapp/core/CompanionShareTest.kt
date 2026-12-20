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
    fun roundFourLinkV2HasOneScreenOneProviderAndNoAutomaticSend() {
        // Round 4, A7/A8: the one Companion 2 screen plans and launches only from its Sync button; the
        // manifest has the unexported read-only provider and the exported transient return activity.
        val appSrc = File("../app/src/main/java")
        assertTrue(appSrc.isDirectory, "app sources not found from ${File(".").absolutePath}")
        val files = appSrc.walkTopDown().filter { it.extension == "kt" }.toList()
        val usesLinkIntent = files.filter { f -> f.readText().contains("linkSyncIntent(") }.map { it.name }.toSet()
        assertEquals(setOf("ShareAndroid.kt", "ShareScreen.kt"), usesLinkIntent)
        val buildsPlans = files.filter { f -> f.readText().contains("LinkSender.planSync(") }.map { it.name }.toSet()
        assertEquals(setOf("ShareScreen.kt"), buildsPlans)
        val screen = files.single { it.name == "ShareScreen.kt" }.readText()
        assertTrue(Regex("""onClick = \{[^}]*\btap\(\)""").containsMatchIn(screen), "tap() only from the Sync button")
        assertTrue("LaunchedEffect" !in screen && "DisposableEffect" !in screen, "no effect may start a send when the screen opens")
        assertTrue("createChooser" !in screen && "EXTRA_SNAPSHOT_JSON" !in screen, "no chooser and no snapshot in extras")
        val android = files.single { it.name == "ShareAndroid.kt" }.readText()
        val v2Launch = android.substringAfter("fun linkSyncIntent(")
        assertTrue("EXTRA_SNAPSHOT_JSON" !in v2Launch && "putExtra" !in v2Launch, "the v2 launch never puts the snapshot in Binder extras")
        assertTrue("LinkV2Provider.kt" in files.map { it.name } && "ReceiveChangesV2Activity.kt" in files.map { it.name })

        val manifest = File("../app/src/main/AndroidManifest.xml").readText()
        assertTrue("<service" !in manifest, "sharing adds no service")
        assertTrue("android:name=\".share.LinkV2Provider\"" in manifest)
        assertTrue("android:authorities=\"${com.companionapp.core.LinkV2.AUTHORITY}\"" in manifest)
        assertTrue("android:exported=\"false\"" in manifest)
        assertTrue("android:grantUriPermissions=\"true\"" in manifest)
        assertTrue("android:name=\".share.ReceiveChangesV2Activity\"" in manifest)
        assertTrue("""<package android:name="${ShareContract.PACKAGE}" />""" in manifest, "the queries entry for Companion 2 is present")
    }
}
