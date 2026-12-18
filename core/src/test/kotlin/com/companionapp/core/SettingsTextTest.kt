package com.companionapp.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsTextTest {
    @Test fun pageSummaries() {
        assertEquals("Seen on, paced like a person", SettingsText.chat(UserSettings()))
        assertEquals("Seen off, answers at once", SettingsText.chat(UserSettings(readReceipts = false, pacing = false)))
        assertEquals("Done", SettingsText.phoneSetup(0))
        assertEquals("2 steps left", SettingsText.phoneSetup(2))
        assertEquals("Off", SettingsText.messages(UserSettings(outreach = false), 3))
        assertEquals("On, quiet 23:00 to 08:00 · phone setup: 1 step left", SettingsText.messages(UserSettings(), 1))
        assertEquals("Needs a DeepSeek key", SettingsText.looking(UserSettings(), hasKey = false))
        assertEquals("Off", SettingsText.looking(UserSettings(web = false), hasKey = true))
        assertEquals("On", SettingsText.looking(UserSettings(), hasKey = true))
        assertEquals("DeepSeek V4.1 Flash", SettingsText.models(UserSettings(replyModel = "deepseek/deepseek-v4.1-flash-1214"), "z-ai/glm-5.3-flash"))
        assertEquals("GLM 5.3 Flash", SettingsText.models(UserSettings(), "z-ai/glm-5.3-flash"))
        assertEquals("$0.42 of $2.00 today", SettingsText.dailySpend(0.42, 2.0))
        assertEquals("Off", SettingsText.share(false, "16 Dec"))
        assertEquals("On, not sent yet", SettingsText.share(true, null))
        assertEquals("Last sent 16 Dec", SettingsText.share(true, "16 Dec"))
        assertEquals("No backup yet", SettingsText.yourData(null))
        assertEquals("Last backup: 16 Dec, 21:40", SettingsText.yourData("16 Dec, 21:40"))
    }

    @Test fun warningsInOrder() {
        assertTrue(SettingsText.warnings(noZeroRetention = false, capReached = false, setupIncomplete = false).isEmpty())
        val all = SettingsText.warnings(noZeroRetention = true, capReached = true, setupIncomplete = true)
        assertEquals(3, all.size)
        assertTrue(all.first().startsWith("Today's spending cap"))
        assertTrue(all.last().startsWith("Phone setup"))
    }
}
