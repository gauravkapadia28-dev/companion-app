package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Repair R-07: clear validation, literal default for new phrases, saved rules untouched. */
class PressurePatternTest {
    private val voice = repoBehaviour().voice

    @Test fun invalidExpensiveAndNestedPatternsAreReportedNotSilentlyUsed() {
        assertNotNull(PressurePattern.problem("("), "invalid regex is reported")
        assertNotNull(PressurePattern.problem("a".repeat(PressurePattern.MAX_LENGTH + 1)), "too long is reported")
        assertNotNull(PressurePattern.problem("(a+)+"), "nested quantifier is reported")
        assertNotNull(PressurePattern.problem("(.*)*"), "nested star is reported")
        assertNull(PressurePattern.problem("don't ignore me"), "a plain phrase is valid")
        val user = UserSettings(pressureUserPatterns = listOf("don't ignore me", "(", "(a+)+"))
        val effective = SafetyFloor.effectivePressure(voice, user)
        assertTrue("don't ignore me" in effective)
        assertFalse("(" in effective, "an invalid saved pattern is never scanned")
        assertFalse("(a+)+" in effective, "a pathological saved pattern is never scanned")
        assertEquals(listOf("(", "(a+)+"), SafetyFloor.skippedUserPatterns(user).map { it.first },
            "saved rules are kept exactly and clearly reported as skipped")
    }

    @Test fun newPhrasesDefaultToLiteralTextWhileSavedRegexesStayUnchanged() {
        val literal = PressurePattern.literal("he said (really)? [yes]")
        assertTrue(literal.startsWith("\\Q") && literal.endsWith("\\E"), literal)
        val re = Regex(literal, RegexOption.IGNORE_CASE)
        assertTrue(re.containsMatchIn("He said (really)? [yes]."))
        assertFalse(re.containsMatchIn("He said really yes."), "regex syntax inside a new plain phrase is literal")
        // An existing saved regex still works exactly as saved (no silent rewriting).
        val savedRegex = "ignore\\s+me"
        val effective = SafetyFloor.effectivePressure(voice, UserSettings(pressureUserPatterns = listOf(savedRegex)))
        assertTrue(savedRegex in effective)
        assertTrue(Regex(savedRegex, RegexOption.IGNORE_CASE).containsMatchIn("please ignore   me"))
    }
}
