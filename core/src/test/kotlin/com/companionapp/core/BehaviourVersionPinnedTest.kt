package com.companionapp.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Guard for the round 1 build. Every successful build tags behaviour-v<VERSION> if that tag is new, and phones with a
 * GitHub token switch to it, so a raised version mid-build would ship half-finished prompts and tags to the phone.
 * Step 28 raised it to 23 with the owner's yes (Dec 17), with MIN_APP_BUILD so older app builds keep their own copy.
 * Round 2 raised it to 24 with his yes (Dec 18), MIN_APP_BUILD 191.
 * The next raise changes this test in the same commit, again only after he says yes.
 */
class BehaviourVersionPinnedTest {
    @Test fun behaviourVersionStaysPinnedUntilRelease() {
        val dir = listOf(File("../behaviour"), File("behaviour")).first { it.exists() }
        assertEquals("24", File(dir, "VERSION").readText().trim(),
            "behaviour/VERSION must stay 24 until the next release, which needs the owner's yes")
    }
}
