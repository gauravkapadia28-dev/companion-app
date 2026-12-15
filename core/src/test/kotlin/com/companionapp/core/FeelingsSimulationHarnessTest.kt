package com.companionapp.core

import java.io.File
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FeelingsSimulationHarnessTest {
    private fun hours(n: Int) = n * 3_600_000L

    @Test
    fun sixMonthsOfModerateFeelingsStayBoundedAndSubtle() {
        val root = generateSequence(File(".").canonicalFile) { it.parentFile }
            .map { it.resolve("behaviour") }
            .first { it.resolve("settings/feelings.json").isFile }
        val behaviour = Behaviour.load { path -> root.resolve(path).takeIf { it.isFile }?.readText() }
        val config = behaviour.feelings.resolve(null)
        assertEquals(FeelingStrength.MODERATE, config.emotionStrength)
        assertEquals(FeelingStrength.MODERATE, config.moodStrength)
        assertEquals(FeelingStrength.MODERATE, config.needStrength)
        val guiltPatterns = behaviour.voice.pressurePatterns.map { Regex(it, RegexOption.IGNORE_CASE) } +
            Regex("""\b(?:ignoring me|left me on read|you owe|your fault)\b""", RegexOption.IGNORE_CASE)

        val start = LocalDate.of(2025, 1, 1)
        val days = (start.plusMonths(6).toEpochDay() - start.toEpochDay()).toInt()
        var state = InnerState(start.toEpochDay() * hours(24))
        val firstAt = state.at
        var replies = 0
        var emotionLines = 0

        repeat(days) { day ->
            val midnight = firstAt + hours(day * 24)
            val blocks = listOf(
                PlanBlock(midnight, midnight + hours(7), "Sleep", phone = "asleep"),
                PlanBlock(midnight + hours(9), midnight + hours(17), "Work", phone = "away"),
            )
            for (hour in 0..23) {
                val at = midnight + hours(hour)
                state = state.advance(at, config, blocks)
                if (hour == 12) {
                    val event = if (day % 4 == 0) Emotion.IRRITATED else Emotion.EXCITED
                    state = state.feel(event, 0.67, config)
                    if (day % 3 == 0) state = state.ease(CompanionNeed.NOVELTY, 0.72)
                }
                if (day % 11 >= 3 && hour in 16..21) {
                    state = state.ease(CompanionNeed.CONNECTION, 0.45)
                    if (hour == 16) {
                        val news = if (day % 3 == 0) Emotion.WORRIED else Emotion.PROUD
                        state = state.feel(news, 0.83, config)
                        if (day % 7 == 0) {
                            val note = "the first seedlings came up"
                            assertTrue(safeStudioReason(note, behaviour.voice.pressurePatterns))
                            state = state.feel(Emotion.CONTENT, 1.0, config, reason = note)
                        }
                    }
                    val words = state.replyWords(config)
                    val line = words.promptLine()
                    replies++
                    if (words.emotions.isNotEmpty()) {
                        emotionLines++
                        assertTrue(words.emotions.size <= 2)
                    }
                    assertTrue(guiltPatterns.none { it.containsMatchIn(line) }, "Pressure on day $day: $line")
                    state = state.afterReply(words)
                }
                assertTrue(state.baseline in -1.0..1.0, "Mood out of bounds on day $day")
                assertEquals(CompanionNeed.entries.toSet(), state.needs.keys)
                assertTrue(state.needs.values.all { it in 0.0..1.0 }, "Need out of bounds on day $day")
            }
        }

        assertTrue(emotionLines > 0, "The simulation must exercise named emotions")
        assertTrue(emotionLines * 2 < replies, "$emotionLines of $replies replies included named emotions")
    }
}
