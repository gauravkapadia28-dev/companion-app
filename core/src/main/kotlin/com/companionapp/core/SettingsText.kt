package com.companionapp.core

/** The one-line live summaries and warning lines on Settings and its pages. */
object SettingsText {
    fun chat(s: UserSettings): String = listOf(
        if (s.readReceipts) "Seen on" else "Seen off",
        if (s.pacing) "paced like a person" else "answers at once",
    ).joinToString(", ")

    /** "Done" once every phone setup step is in place, else how many are left. */
    fun phoneSetup(stepsLeft: Int): String = when {
        stepsLeft <= 0 -> "Done"
        stepsLeft == 1 -> "1 step left"
        else -> "$stepsLeft steps left"
    }

    fun messages(s: UserSettings, stepsLeft: Int): String =
        if (!s.outreach) "Off" else "On, quiet ${s.quietStart.trim()} to ${s.quietEnd.trim()} · phone setup: " + phoneSetup(stepsLeft)

    fun looking(s: UserSettings, hasKey: Boolean): String = when {
        !hasKey -> "Needs a DeepSeek key"
        !s.web -> "Off"
        else -> "On"
    }

    /** "Off", or "On · 2 pictures today · $0.02". */
    fun pictures(on: Boolean, today: Int, costUsd: Double): String =
        if (!on) "Off" else "On · $today pictures today · $" + "%.2f".format(costUsd)

    /** The current reply model under its friendly name. */
    fun models(s: UserSettings, defaultModel: String): String = ModelNames.friendly(s.replyModel ?: defaultModel)

    /** "$0.42 of $2.00 today". */
    fun dailySpend(spentToday: Double, cap: Double): String =
        "$" + "%.2f".format(spentToday) + " of $" + "%.2f".format(cap) + " today"

    /** Off, or Last sent 16 Dec once it has been sent. */
    fun share(on: Boolean, lastSent: String?): String = when {
        !on -> "Off"
        lastSent == null -> "On, not sent yet"
        else -> "Last sent $lastSent"
    }

    /** Round 4, A7: the Companion 2 row: Off, allowed but not synced, or the last full success. */
    fun link(allowed: Boolean, lastFullSuccess: String?): String = when {
        !allowed -> "Off"
        lastFullSuccess == null -> "Allowed, not synced yet"
        else -> "Last full sync $lastFullSuccess"
    }

    /** "Last backup: 16 Dec, 21:40", or that there hasn't been one. */
    fun yourData(lastBackup: String?): String = lastBackup?.let { "Last backup: $it" } ?: "No backup yet"

    const val DEVELOPER = "Testing, run it now, models and behaviour updates"

    /** What needs attention at the top of Settings, in the order it matters. */
    fun warnings(noZeroRetention: Boolean, capReached: Boolean, setupIncomplete: Boolean): List<String> = buildList {
        if (capReached) add("Today's spending cap is reached. Replies resume at midnight.")
        if (noZeroRetention) add("A model had no provider that keeps no copy this week, so its calls went to the next model.")
        if (setupIncomplete) add("Phone setup isn't finished, so their messages may arrive late.")
    }
}
