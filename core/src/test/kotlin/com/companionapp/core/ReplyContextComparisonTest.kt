package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Round 3, C4 (repair F-13): identical C0 fixtures measured in both explicit modes (full card and selective)
 * on the same fixtures, clock and seed. The historical C0 numbers remain a labelled record; the paired
 * current comparison is written to a separate report and never overwrites the historical baseline.
 */
class ReplyContextComparisonTest {
    // Historical C0 prompt chars (read + compose), as recorded in docs/round-3/build-log.md. Kept as a record.
    private val historicalC0 = mapOf(
        "greeting" to 9987, "exam_followup" to 9995, "sibling_question" to 9991,
        "correction" to 10089, "photo_request" to 10053, "sensitive" to 10000,
    )

    private fun absent(text: String, pieces: List<String>, label: String) {
        for (p in pieces) assertFalse(p in text, "$label: unrelated '$p' should be absent")
    }

    private fun present(text: String, pieces: List<String>, label: String) {
        for (p in pieces) assertTrue(p in text, "$label: required '$p' should be present")
    }

    @Test fun pairedFullCardVersusSelectiveComparisonKeepsRequiredFactsAndDropsUnrelatedOnes() = runTest {
        assertTrue(UserSettings().selectiveContext, "selective context is the default after C4")
        assertFalse(UserSettings(selectiveContext = false).selectiveContext, "and it is reversible through the setting")
        val full = ReplyContextHarness.fixtures.associate { it.name to ReplyContextHarness.measure(it, selective = false) }
        val sel = ReplyContextHarness.fixtures.associate { it.name to ReplyContextHarness.measure(it, selective = true) }
        val ms = sel
        val report = StringBuilder("Round 3 paired context comparison (current tree; historical C0 kept separately)\n")
        report.appendLine("historical C0 record (chars, not re-measured): $historicalC0")
        report.appendLine("fixture | historical C0 chars | current full-card chars | current selective chars | " +
            "calls read+compose+decision (full/selective) | payload bytes full/selective | est cost full/selective")
        for ((name, m) in ms) {
            val f = full.getValue(name)
            val base = historicalC0.getValue(name)
            assertTrue(f.selective.not() && m.selective, "$name: both modes were explicitly set")
            assertTrue(f.readCount == 1 && f.composeCount == 1 && f.decisionCount == 0,
                "$name: full-card call count (1 read + 1 compose, no decision), got ${f.readCount}+${f.composeCount}+${f.decisionCount}")
            assertTrue(m.readCount == 1 && m.composeCount == 1 && m.decisionCount == 0,
                "$name: selective ordinary call count unchanged (1 read + 1 compose), got ${m.readCount}+${m.composeCount}+${m.decisionCount}")
            assertTrue(f.promptChars > 0 && m.promptChars < f.promptChars,
                "$name: selective prompt smaller than the paired full card (${m.promptChars} vs ${f.promptChars})")
            assertTrue(f.failedCalls == 0 && m.failedCalls == 0 && f.simulatedLatencyMs > 0 && m.simulatedLatencyMs > 0)
            report.appendLine("$name | $base | ${f.promptChars} | ${m.promptChars} | " +
                "${f.readCount}+${f.composeCount}+${f.decisionCount}/${m.readCount}+${m.composeCount}+${m.decisionCount} | " +
                "${f.payloadBytes}/${m.payloadBytes} | " + "%.6f".format(f.estimatedCostUsd) + "/" + "%.6f".format(m.estimatedCostUsd))
        }
        File("build/reports/round3-c4-comparison.txt").apply { parentFile?.mkdirs() }.writeText(report.toString())
        println(report)

        val greeting = ms.getValue("greeting").composeText
        present(greeting, listOf("Name: Mira", "Personality: warm, dry humour"), "greeting")
        absent(greeting, listOf("third-year college student", "shared flat near campus", "younger brother Rohan",
            "guitar, cricket", "failed an exam", "short dark hair"), "greeting")

        val exam = ms.getValue("exam_followup").composeText
        present(exam, listOf("failed an exam", "third-year college student"), "exam follow-up")
        absent(exam, listOf("shared flat near campus", "round glasses", "guitar, cricket", "younger brother Rohan"), "exam follow-up")

        val sibling = ms.getValue("sibling_question").composeText
        present(sibling, listOf("younger brother Rohan"), "sibling question")
        absent(sibling, listOf("third-year college student", "shared flat near campus", "round glasses",
            "guitar, cricket", "failed an exam"), "sibling question")

        val correction = ms.getValue("correction").composeText
        present(correction, listOf("corrected course to biology", "biology", "third-year college student"), "correction")
        absent(correction, listOf("shared flat near campus", "younger brother Rohan", "guitar, cricket",
            "short dark hair"), "correction")

        val photo = ms.getValue("photo_request").composeText
        present(photo, listOf("How you look: short dark hair"), "photo request")
        absent(photo, listOf("third-year college student", "shared flat near campus", "younger brother Rohan",
            "guitar, cricket", "failed an exam"), "photo request")

        val sensitive = ms.getValue("sensitive").composeText
        present(sensitive, listOf("Name: Mira", "Personality: warm, dry humour"), "sensitive")
        absent(sensitive, listOf("third-year college student", "shared flat near campus", "younger brother Rohan",
            "guitar, cricket", "failed an exam", "short dark hair"), "sensitive")

        // Every fixture's read+compose still ask for zero retention.
        for ((name, m) in ms) {
            assertTrue(m.calls.all { it.policy.zdr && it.policy.dataCollection == "deny" }, "$name stays ZDR")
            assertEquals(2, m.calls.size, "$name: no extra decision call on the ordinary path")
        }
    }

    /**
     * Codex context-measurement check (F-13): an ambiguous fixture really calls decide, returns a valid
     * selection, counts each route separately, and includes failed retries rather than treating them as compose.
     */
    @Test fun ambiguousFixtureCountsDecisionRouteAndRetriesSeparatelyFromCompose() = runTest {
        val ambiguous = ReplyContextHarness.ambiguousFixtures.first { it.name == "ambiguous_decision" }
        val m = ReplyContextHarness.measure(ambiguous, selective = true)
        assertEquals(1, m.readCount, "one read call")
        assertEquals(1, m.decisionCount, "one decision call, not counted as compose")
        assertEquals(1, m.composeCount, "one compose call")
        assertEquals(0, m.failedCalls)
        assertTrue(m.decisionPayloadBytes > 0)
        assertTrue(m.calls.filter { it.isDecision }.all { it.policy.zdr && it.policy.dataCollection == "deny" },
            "decision route stays zero-retention")
        assertTrue("failed an exam years ago" in m.composeText, "the valid selection is applied to the compose context")
        assertFalse("teach an exam preparation class" in m.composeText)
        assertFalse("read books about exam history" in m.composeText)

        val retry = ReplyContextHarness.ambiguousFixtures.first { it.name == "ambiguous_decision_retry" }
        val r = ReplyContextHarness.measure(retry, selective = true)
        assertEquals(1, r.readCount)
        assertEquals(1, r.composeCount, "a decision retry is never counted as compose")
        assertEquals(2, r.decisionCount, "the failed decision attempt and its successful retry are both counted")
        assertEquals(1, r.failedCalls, "the failed attempt is recorded in the cost log without a payload")
        assertTrue(r.calls.filter { it.isDecision }.all { it.policy.zdr && it.policy.dataCollection == "deny" })
        val decisionText = r.calls.filter { it.isDecision }.first().text
        assertTrue("TOPIC CATEGORIES: study" in decisionText, "compact allowed categories only")
        assertFalse("They failed an exam years ago" in decisionText, "raw profile sentences don't go to the decision model")
    }
}
