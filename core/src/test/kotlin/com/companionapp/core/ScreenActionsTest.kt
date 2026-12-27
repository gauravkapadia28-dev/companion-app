package com.companionapp.core

import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ScreenActionsTest {
    private val clock = FixedClock(0).also { it.time = it.at(LocalDate.of(2027, 1, 20), LocalTime.of(15, 0)) }

    private fun plan(note: String, what: String = "shift", source: String = "routine") =
        DayPlan("2027-01-20", listOf(PlanBlock(start = 1, end = 2, what = what, where = "shop", note = note)), source)

    @Test fun editingAShownBlockKeepsTheWordingStillHidden() {
        val stored = plan("opened up; a customer at five")
        val shown = plan("opened up")
        val saved = DayEdits.apply(stored, shown, 0, shown.blocks[0].copy(what = "late shift"))!!
        assertEquals("late shift", saved.blocks[0].what)
        assertEquals("opened up; a customer at five", saved.blocks[0].note)
        assertEquals("you", saved.source)
    }

    @Test fun savingWithNothingChangedWritesNothing() {
        assertNull(DayEdits.apply(plan("x; y"), plan("x"), 0, plan("x").blocks[0]))
    }

    @Test fun aChosenTimeIsReadFromPlainDateAndTime() {
        assertEquals(clock.at(LocalDate.of(2027, 1, 20), LocalTime.of(21, 0)), ReminderPick.at("2027-01-20", "21:00", clock))
        assertEquals(clock.at(LocalDate.of(2027, 1, 21), LocalTime.of(9, 5)), ReminderPick.at(" 2027-01-21 ", "9:05", clock))
        assertNull(ReminderPick.at("tomorrow", "9", clock))
    }

    @Test fun eachReminderOffersWhatCanBeDoneWithIt() {
        val set = Reminder("r", at = 1)
        assertEquals(listOf(ReminderAction.CHOOSE_TIME, ReminderAction.CANCEL), ReminderActions.of(set))
        assertEquals(listOf(ReminderAction.CONFIRM, ReminderAction.CHOOSE_TIME, ReminderAction.CANCEL),
            ReminderActions.of(set.copy(condition = "you're home")))
        assertEquals("I’m home", ReminderActions.confirmLabel(set.copy(condition = "you're home")))
        assertEquals(listOf(ReminderAction.RETRY_CANCEL), ReminderActions.of(set, cancelUnsaved = true))
        assertEquals(listOf(ReminderAction.KEEP, ReminderAction.CHOOSE_TIME, ReminderAction.CANCEL),
            ReminderActions.of(set.copy(hold = ReminderWhy.MESSAGE_CHANGED.name)))
        assertEquals(listOf(ReminderAction.MESSAGE_SETTINGS, ReminderAction.CHOOSE_TIME, ReminderAction.WITHOUT),
            ReminderActions.of(set.copy(state = Reminder.NOT_SET, why = ReminderWhy.TEXTING_OFF.name)))
        assertEquals(emptyList(), ReminderActions.of(set.copy(state = Reminder.SENT)))
    }

    @Test fun onlyLiveOnesAndTheLastFinishedOneShow() {
        val list = listOf(Reminder("a", state = Reminder.MISSED, updatedAt = 1), Reminder("b", state = Reminder.SENT, updatedAt = 2),
            Reminder("c"))
        assertEquals(listOf("c", "b"), ReminderActions.shown(list).map { it.id })
    }
}
