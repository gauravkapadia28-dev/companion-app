package com.companionapp.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Behaviour updates from a server you control: releases are made by scripts/publish_behaviour.py (openssl signs
 * them) and served as plain files; the phone checks the signature, the bundle's hash and size, its paths and the
 * app build it needs, and follows the publisher's withdrawals.
 */
class UpdateServerTest {
    private val zc = FixedClock(0)
    private val day = LocalDate.of(2026, 12, 14)
    private val repoDir = listOf(File("../behaviour"), File("behaviour")).first { it.exists() }
    private val scripts = listOf(File("../scripts"), File("scripts")).first { it.exists() }
    private val work = Files.createTempDirectory("update-test").toFile()
    private val server = MockWebServer()

    @AfterTest fun done() { server.shutdown(); work.deleteRecursively() }

    // Git for Windows ships Bash and OpenSSL outside the normal PATH. Keep discovery
    // local to these child processes. The Windows Python installer provides python.exe.
    private fun startTool(tool: String, vararg args: String): Process {
        val windows = File.separatorChar == '\\'
        val git = System.getenv("ProgramFiles")?.let { File(it, "Git") }
            ?.takeIf { windows && it.isDirectory }
        val gitTools = listOf("bin", "usr/bin", "mingw64/bin").mapNotNull { dir ->
            git?.resolve(dir)?.takeIf { it.isDirectory }
        }
        val executable = when {
            windows && tool == "python3" -> "python"
            else -> gitTools.map { it.resolve("$tool.exe") }.firstOrNull { it.isFile }?.absolutePath ?: tool
        }
        val builder = ProcessBuilder(executable, *args).directory(work).redirectErrorStream(true)
        if (gitTools.isNotEmpty()) {
            val env = builder.environment()
            val pathKeys = env.keys.filter { it.equals("Path", ignoreCase = true) }
            val oldPath = pathKeys.mapNotNull { env.remove(it) }.distinct()
            env["Path"] = (gitTools.map { it.absolutePath } + oldPath).joinToString(File.pathSeparator)
        }
        return builder.start()
    }

    private fun run(vararg cmd: String) {
        val p = startTool(cmd.first(), *cmd.drop(1).toTypedArray())
        val out = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0) { "${cmd.joinToString(" ")} failed: $out" }
    }

    /** A key pair made the way scripts/make_update_key.sh makes it. */
    private fun keyPair(name: String): File {
        run("bash", File(scripts, "make_update_key.sh").absolutePath, name)
        return File(work, "$name.pem")
    }

    private fun repoFiles(): Map<String, String> = repoDir.walkTopDown().filter { it.isFile }
        .associate { it.relativeTo(repoDir).path.replace(File.separatorChar, '/') to it.readText() }

    /** Writes a behaviour folder at [version] and publishes it into work/site with [key]. */
    /** The version the app carries; releases in these tests are numbered from it. */
    private val v0 = repoFiles().getValue("VERSION").trim().toInt()

    private fun publish(version: Int, key: String = "k1", vararg extra: String, change: (MutableMap<String, String>) -> Unit = {}) {
        val dir = File(work, "behaviour-$version").apply { deleteRecursively(); mkdirs() }
        // The repo's own MIN_APP_BUILD is for real phones; these releases set their own when a test needs one.
        val files = repoFiles().toMutableMap().also { it.remove("MIN_APP_BUILD"); it["VERSION"] = "$version\n"; it["prompts/compose_system.txt"] += "\n(v$version)"; change(it) }
        files.forEach { (p, t) -> File(dir, p).apply { parentFile.mkdirs(); writeText(t) } }
        val live = File(work, "site/stable/manifest.json")
        val liveCopy = File(work, "live.json").also { if (live.exists()) live.copyTo(it, overwrite = true) else it.delete() }
        run("python3", "-I", File(scripts, "publish_behaviour.py").absolutePath, "--key", "$key.private.pem",
            "--out", "site", "--behaviour", dir.name, "--live-manifest", liveCopy.name, *extra)
    }

    private fun serve() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val f = File(work, "site" + request.path!!.substringBefore('?'))
                return if (f.isFile) MockResponse().setBody(Buffer().write(f.readBytes())) else MockResponse().setResponseCode(404)
            }
        }
        server.start()
    }

    private fun source(vararg pems: File) = ServerBehaviourSource(
        { server.url("/").toString() }, { pems.map { UpdateSignature.publicKey(it.readText()) } }, requireHttps = false)

    private fun sync(src: BehaviourSource, appBuild: Int = 100): BehaviourSync {
        val bundled = repoFiles()
        return BehaviourSync(InMemoryStore(), { bundled[it] }, FixedClock(zc.at(day, LocalTime.of(9, 0))), appBuild) { src }
    }

    @Test fun takesASignedReleaseAndRefusesTampering() = runTest {
        val pub = keyPair("k1")
        publish(v0 + 2)
        serve()
        val sync = sync(source(pub))
        assertEquals("Switched to behaviour-v${v0 + 2}.", sync.check())
        assertTrue(sync.current().prompt("compose_system").endsWith("(v${v0 + 2})"))

        // A changed manifest no longer matches its signature.
        publish(v0 + 3)
        val m = File(work, "site/stable/manifest.json")
        m.writeText(m.readText().replace("\"minAppBuild\": 0", "\"minAppBuild\": 1"))
        assertTrue(sync.check().contains("signature didn't check out"))

        // A changed bundle no longer matches the manifest's hash.
        publish(v0 + 3)
        val b = File(work, "site/stable/bundles/behaviour-v${v0 + 3}.json")
        b.writeText(b.readText().replace("(v${v0 + 3})", "(v15)"))
        assertTrue(sync.check().contains("doesn't match its manifest"))
        assertEquals("${v0 + 2}", sync.current().version, "nothing changed after refusals")

        // Signed with a key the app doesn't carry: refused.
        keyPair("other")
        publish(v0 + 3, "other")
        assertTrue(sync.check().contains("signature"))
        // Once the app carries both keys (a key change), it's taken.
        val both = sync(source(pub, File(work, "other.pem")))
        assertEquals("Switched to behaviour-v${v0 + 3}.", both.check())
    }

    @Test fun waitsForANewerAppAndFollowsWithdrawals() = runTest {
        val pub = keyPair("k1")
        publish(v0 + 1)
        serve()
        val old = sync(source(pub), appBuild = 12)
        val phone = sync(source(pub), appBuild = 20)
        old.check(); phone.check()
        publish(v0 + 2) { it["MIN_APP_BUILD"] = "14\n" }
        assertTrue(old.check().contains("needs app build 14"))
        assertTrue("behaviour-v${v0 + 2}" !in old.state().bad, "a release for newer apps isn't marked bad")
        assertEquals("${v0 + 1}", old.current().version)

        assertEquals("Switched to behaviour-v${v0 + 2}.", phone.check())
        assertEquals("${v0 + 2}", phone.current().version)

        // The publisher withdraws the newest release: the server offers the one before again, and phones on it go back.
        publish(v0 + 2, "k1", "--revoke", "${v0 + 2}")
        val line = phone.check()
        assertTrue(line.contains("withdrew"), line)
        assertEquals("${v0 + 1}", phone.current().version)
        assertTrue("behaviour-v${v0 + 2}" in phone.state().bad)
        // The next release carries the withdrawal over, and is taken.
        publish(v0 + 3)
        // Semantic check of the expected revoked list, independent of line endings in the manifest (repair plan §5).
        val manifest = lenientJson.parseToJsonElement(File(work, "site/stable/manifest.json").readText()).jsonObject
        val revoked = (manifest["revoked"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }.orEmpty()
        assertEquals(listOf(v0 + 2), revoked, "the withdrawal list carries the withdrawn version")
        assertEquals("Switched to behaviour-v${v0 + 3}.", phone.check())
    }

    @Test fun refusesOddBundlesAndPlainHttp() = runTest {
        val pub = keyPair("k1")
        serve()
        val none = sync(source(pub))
        assertTrue(none.check().contains("no release yet"))
        // The publisher won't put anything but prompts and settings in a bundle.
        val bad = File(work, "behaviour-bad").apply { mkdirs() }
        File(bad, "VERSION").writeText("18")
        File(bad, "run.sh").writeText("echo hi")
        val p = startTool("python3", "-I", File(scripts, "publish_behaviour.py").absolutePath, "--key", "k1.private.pem",
            "--out", "site", "--behaviour", bad.name)
        assertTrue(p.waitFor() != 0)
        // And the phone won't take one that does, even when it's signed.
        publish(v0 + 1)
        val bundle = File(work, "site/stable/bundles/behaviour-v${v0 + 1}.json")
        val text = bundle.readText().replace("\"VERSION\":", "\"../escape.txt\":\"x\",\"VERSION\":")
        bundle.writeText(text)
        val m = File(work, "site/stable/manifest.json")
        m.writeText(m.readText().replace(Regex("\"sha256\": \"[0-9a-f]+\""), "\"sha256\": \"${UpdateSignature.sha256Hex(text.toByteArray())}\"")
            .replace(Regex("\"size\": \\d+"), "\"size\": ${text.toByteArray().size}"))
        run("openssl", "dgst", "-sha256", "-sign", "k1.private.pem", "-out", "site/stable/manifest.json.sig", "site/stable/manifest.json")
        assertTrue(none.check().contains("unexpected file"))
        // Plain http is refused outside tests.
        val strict = ServerBehaviourSource({ server.url("/").toString() }, { listOf(UpdateSignature.publicKey(pub.readText())) })
        assertTrue(sync(strict).check().contains("https"))
        // No key in the app: nothing is fetched.
        val keyless = ServerBehaviourSource({ server.url("/").toString() }, { emptyList() }, requireHttps = false)
        assertTrue(sync(keyless).check().contains("no update key"))
    }
}
