package com.companionapp.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CompanionShareTest {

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
