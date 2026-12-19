package com.companionapp.core

import java.io.File
import java.time.LocalTime
import java.util.Random as JRandom
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Round 3, D2: measure which personality tags change outbound behaviour. Cards differ only in one tag.
 * Mechanical tags (with `sets`) change real settings; prompt-only tags change only the "How it shows"
 * phrase in the outbound prompt. Writes the measurement to build/reports/round3-d2-tags.txt.
 */
class PersonalityExpressionTest {
    private val b = repoBehaviour()
    private val clock = FixedClock(0)
    private val settings = UserSettings(selectiveContext = false, pacing = false, slipOneIn = 0.0, outreach = false, web = false)
    private val engine = CompanionEngine(InMemoryStore(), Router(FakeClient { _, _ -> "ok" }, InMemoryStore(), { b },
        { settings }, clock), { b }, { settings }, clock, Random(7))
    // Repair F-14: use a base where the typo-related tags can actually show a change (fixTypos = "on"), and
    // record any configured tag whose set equals this base default or is a random roll as a fixture artifact.
    private val base = ReplyContextHarness.studentCard.copy(
        tags = "", relationshipKind = "close friend", stage = "middle", replyPace = "steady", fixTypos = "on",
        schedule = SimpleSchedule(), voice = VoiceProfile(),
    )

    init {
        // An ordinary routine so phone-away and sleep-shift tags can show their mechanical effect.
        engine.life.records.saveRoutine(Routine(listOf(
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "09:30", end = "18:30", what = "at work", kind = "work"),
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "20:00", end = "21:30", what = "free evening", kind = "evening"),
            RoutineBlock(days = "Mon,Tue,Wed,Thu,Fri", start = "23:30", end = "07:30", what = "asleep", kind = "sleep"),
        )))
    }

    private fun outboundSystem(card: CharacterCard): String =
        engine.composeMessages(card, LiveState(Availability.FREE, "at home", null), emptyList(),
            listOf(Message(role = Role.USER, text = "hey, you around?", createdAt = 0)), ReadResult(), "").first().content

    @Test fun measureMechanicalVersusPromptOnlyTags() {
        val tags = b.tags.tags
        assertTrue(tags.size > 400, "tag vocabulary: ${tags.size}")
        val baseSystem = outboundSystem(base)
        val baseNoTagsLine = baseSystem.lines().filterNot { it.startsWith("How it shows:") }
        data class Row(val tag: Tag, val configured: Boolean, val settingsChanged: Boolean, val promptOutsideTagChanged: Boolean)
        val rows = tags.map { tag ->
            val tagged = base.copy(tags = tag.label)
            val plan = engine.planTagPick(base, tagged, listOf(tag.label), emptyList())
            val cardAfter = plan.card
            val changedSettings = cardAfter.copy(tags = base.tags) != base || plan.routine != null
            val taggedSystem = outboundSystem(cardAfter.copy(tags = tag.label))
            val changedOutside = taggedSystem.lines().filterNot { it.startsWith("How it shows:") } != baseNoTagsLine
            Row(tag, tag.sets.isNotEmpty(), changedSettings, changedOutside)
        }
        val configured = rows.filter { it.configured }
        val promptOnly = rows.filter { !it.configured }
        val promptOnlyChanged = promptOnly.filter { it.settingsChanged || it.promptOutsideTagChanged }
        val configuredChanged = configured.filter { it.settingsChanged }

        val report = buildString {
            appendLine("Round 3 D2 personality expression measurement")
            appendLine("tags total: ${rows.size}")
            appendLine("mechanical (configured sets): ${configured.size}; observed real settings change: ${configuredChanged.size}")
            appendLine("prompt-only: ${promptOnly.size}; changed anything outside the tag phrase line: ${promptOnlyChanged.size}")
            appendLine("prompt-only tags (gap: prompt text only): " +
                promptOnly.take(12).joinToString(", ") { it.tag.label })
            appendLine("mechanical tags: " + configured.joinToString(", ") { it.tag.label })
            appendLine("configured but not observed changing defaults (base-equal or random-roll fixture artifact): " +
                configured.filter { !it.settingsChanged }
                    .joinToString(", ") { "${it.tag.label} (sets=${it.tag.sets})" })
        }
        File("build/reports/round3-d2-tags.txt").apply { parentFile?.mkdirs() }.writeText(report)
        println(report)

        // Prompt-only tags produce no mechanical difference at all: they are prompt phrases only today.
        assertTrue(promptOnlyChanged.isEmpty(),
            "prompt-only tags unexpectedly changed outbound behaviour: ${promptOnlyChanged.map { it.tag.label }}")
        // Tags with sets exist and produce real setting changes. A configured tag that does not change this
        // fixture is allowed only when explained: its set equals the base default (fixTypos="on") or it is a
        // runtime random-roll value (phoneAway) - never silently ignored (repair F-14).
        assertTrue(configured.isNotEmpty())
        val unexplained = configured.filter { !it.settingsChanged }
            .filterNot { row -> row.tag.sets.keys.all { it == "fixTypos" || it == "phoneAway" } }
        assertTrue(unexplained.isEmpty(), "configured tags with no effect and no fixture explanation: ${unexplained.map { it.tag.label }}")
        assertTrue(configuredChanged.size >= configured.size - 3,
            "configured mechanical tags: ${configured.size}, observed: ${configuredChanged.size} (three documented artifacts: two fixTypos=on tags equal the base and phoneAway is a runtime roll)")
        // The tag phrase itself still reaches the outbound prompt.
        val one = tags.first { it.label.isNotBlank() }
        assertTrue(one.prompt.isNotBlank())
        assertFalse(outboundSystem(base.copy(tags = one.label)) == baseSystem, "the tag is visible in the prompt")
    }
}
