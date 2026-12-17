package com.companionapp.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Guard for the round 1 build. Every successful build tags behaviour-v<VERSION> if that tag is new, and phones with a
 * GitHub token switch to it, so a raised version mid-build would ship half-finished prompts and tags to the phone.
 * The version stays at 22 until the release step, which raises it and changes this test in the same commit, only
 * after Gaurav says yes.
 */
class BehaviourVersionPinnedTest {
    @Test fun behaviourVersionStaysPinnedUntilRelease() {
        val dir = listOf(File("../behaviour"), File("behaviour")).first { it.exists() }
        assertEquals("22", File(dir, "VERSION").readText().trim(),
            "behaviour/VERSION must stay 22 until the release step (step 28), which needs Gaurav's yes")
    }
}
