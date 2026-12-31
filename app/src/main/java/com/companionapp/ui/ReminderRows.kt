package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.companionapp.CompanionApp
import com.companionapp.OutreachAlarm
import com.companionapp.core.Reminder
import com.companionapp.core.ReminderAction
import com.companionapp.core.ReminderActions
import com.companionapp.core.ReminderPick
import com.companionapp.core.ReminderText
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The reminders of one plan, each with what became of it and what can still be done. All of it works offline. */
@Composable
internal fun ReminderRows(app: CompanionApp, list: List<Reminder>, onMessageSettings: () -> Unit, onBackgroundSettings: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val reminders = app.engine.reminders
    val messages = LocalBottomMessages.current
    // A cancellation that couldn't be saved changes nothing in the store, so it redraws from here.
    var failures by remember { mutableIntStateOf(0) }
    var choosing by rememberSaveable { mutableStateOf<String?>(null) }

    fun changed() = OutreachAlarm.schedule(app)

    fun cancel(r: Reminder) {
        val after = reminders.cancel(r.id)
        changed()
        when {
            after == null -> failures++
            after.state == Reminder.SENT -> messages.show("It had already been sent.")
            else -> messages.show("Reminder cancelled", "Undo") {
                if (!reminders.undoCancel(r)) messages.show("That time can't be set any more.")
                changed()
            }
        }
    }

    ReminderActions.shown(list).forEach { r ->
        val now = app.clock.now()
        val unsaved = remember(version, failures, r) { reminders.couldNotSaveCancel(r.id) }
        Column(Modifier.padding(top = 4.dp)) {
            Text("${r.about}: ${ReminderText.row(r, now, app.clock)}")
            if (unsaved) {
                Note(ReminderText.CANCEL_NOT_SAVED)
                Note(ReminderText.CANCEL_NOT_SAVED_NOTE)
            } else {
                ReminderText.note(r, app.settings())?.let { Note(it) }
            }
            ChipGroup {
                ReminderActions.of(r, unsaved).forEach { action ->
                    val label = when (action) {
                        ReminderAction.CONFIRM -> ReminderActions.confirmLabel(r)
                        ReminderAction.KEEP -> "Keep reminder"
                        ReminderAction.CHOOSE_TIME -> ReminderText.CHOOSE_TIME
                        ReminderAction.CANCEL -> ReminderText.CANCEL
                        ReminderAction.RETRY_CANCEL -> "Retry"
                        ReminderAction.WITHOUT -> ReminderText.KEEP_PLAN
                        ReminderAction.MESSAGE_SETTINGS -> "Messages they start"
                        ReminderAction.BACKGROUND_SETTINGS -> "Background work"
                    }
                    TextButton(modifier = Modifier.spoken("$label, reminder about ${r.about}"), onClick = {
                        when (action) {
                            ReminderAction.CONFIRM -> {
                                if (reminders.confirm(r.id) == null) messages.show("It's past the time for that one.")
                                changed()
                            }
                            ReminderAction.KEEP -> { reminders.keep(r.id); changed() }
                            ReminderAction.CHOOSE_TIME -> choosing = r.id
                            ReminderAction.CANCEL, ReminderAction.RETRY_CANCEL -> cancel(r)
                            ReminderAction.WITHOUT -> reminders.dismiss(r.id)
                            ReminderAction.MESSAGE_SETTINGS -> onMessageSettings()
                            ReminderAction.BACKGROUND_SETTINGS -> onBackgroundSettings()
                        }
                    }) { Text(label) }
                }
            }
        }
    }
    choosing?.let { id -> list.firstOrNull { it.id == id }?.let { ChooseTime(app, it, { choosing = null }) } }
}

@Composable
private fun ChooseTime(app: CompanionApp, r: Reminder, onDismiss: () -> Unit) {
    val start = app.clock.zoned(r.at.takeIf { it > app.clock.now() } ?: (app.clock.now() + 3_600_000L))
    val startDate = start.toLocalDate().toString()
    val startTime = start.format(DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH))
    var date by rememberSaveable(r.id) { mutableStateOf(startDate) }
    var time by rememberSaveable(r.id) { mutableStateOf(startTime) }
    var problem by remember { mutableStateOf<String?>(null) }
    val messages = LocalBottomMessages.current
    EditSheet(
        title = ReminderText.CHOOSE_TIME, onDismiss = onDismiss, dirty = date != startDate || time != startTime,
        onSave = {
            val at = ReminderPick.at(date, time, app.clock)
            val why = at?.let { app.engine.reminderDesk.choose(r.id, it) }
            when {
                at == null -> problem = "Write the date like 2027-01-20 and the time like 21:00."
                why != null -> problem = ReminderText.because(why, app.settings())
                else -> {
                    OutreachAlarm.schedule(app)
                    messages.show("Reminder set for ${ReminderText.time(at, app.clock.now(), app.clock)}.")
                    onDismiss()
                }
            }
        },
    ) {
        Text("When should they remind you about ${r.about}?")
        Field("Date (year-month-day)", date, { date = it; problem = null })
        Field("Time (24-hour)", time, { time = it; problem = null })
        problem?.let { Note(it) }
        ReminderText.upFront(app.settings(), app.engine.reminderPhone()).forEach { Note(it) }
    }
}

/** Under the message that asked for a reminder: what became of it, one tap from its plan. */
@Composable
internal fun ReminderUnderMessage(app: CompanionApp, messageId: Long, version: Long, onOpen: () -> Unit) {
    val r = remember(messageId, version) { app.engine.reminders.forMessages(listOf(messageId)).maxByOrNull { it.updatedAt } } ?: return
    val words = "${r.about}: ${ReminderText.row(r, app.clock.now(), app.clock)}"
    TextButton(onClick = onOpen, modifier = Modifier.spoken("$words. Open things to follow up")) { Text(words) }
}
