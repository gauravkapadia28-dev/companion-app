package com.companionapp.core

import java.time.LocalDate
import java.time.LocalTime

object DayEdits {
    /**
     * [stored] with only what the person changed in the block they were shown. The screen leaves out what hasn't
     * happened yet, so saving what it shows would lose it. Null when nothing changed.
     */
    fun apply(stored: DayPlan?, shown: DayPlan, index: Int, edited: PlanBlock): DayPlan? {
        val was = shown.blocks.getOrNull(index) ?: return null
        if (edited == was) return null
        val base = stored?.takeIf { s -> s.blocks.map { it.start } == shown.blocks.map { it.start } } ?: shown
        val kept = base.blocks[index]
        fun <T> pick(new: T, old: T, saved: T) = if (new != old) new else saved
        val block = kept.copy(what = pick(edited.what, was.what, kept.what), where = pick(edited.where, was.where, kept.where),
            with = pick(edited.with, was.with, kept.with), phone = pick(edited.phone, was.phone, kept.phone),
            note = pick(edited.note, was.note, kept.note))
        return base.copy(blocks = base.blocks.toMutableList().also { it[index] = block }, source = "you")
    }
}

object ReminderPick {
    /** A date like 2027-01-20 and a time like 21:00, or null when either can't be read. */
    fun at(date: String, time: String, clock: Clock): Long? = runCatching {
        clock.at(LocalDate.parse(date.trim()), LocalTime.parse(time.trim().padStart(5, '0')))
    }.getOrNull()
}

enum class ReminderAction { CONFIRM, KEEP, CHOOSE_TIME, CANCEL, RETRY_CANCEL, WITHOUT, MESSAGE_SETTINGS, BACKGROUND_SETTINGS }

object ReminderActions {
    fun of(r: Reminder, cancelUnsaved: Boolean = false): List<ReminderAction> = when (r.state) {
        Reminder.SET -> when {
            cancelUnsaved -> listOf(ReminderAction.RETRY_CANCEL)
            r.hold.isNotBlank() -> listOf(ReminderAction.KEEP, ReminderAction.CHOOSE_TIME, ReminderAction.CANCEL)
            else -> listOfNotNull(ReminderAction.CONFIRM.takeIf { r.waitsForWord }, ReminderAction.CHOOSE_TIME, ReminderAction.CANCEL)
        }
        Reminder.NOT_SET -> listOfNotNull(
            when (r.reason()?.let(ReminderText::fix)) {
                ReminderFix.MESSAGES_THEY_START -> ReminderAction.MESSAGE_SETTINGS
                ReminderFix.BACKGROUND_WORK -> ReminderAction.BACKGROUND_SETTINGS
                else -> null
            },
            ReminderAction.CHOOSE_TIME, ReminderAction.WITHOUT)
        else -> emptyList()
    }

    fun confirmLabel(r: Reminder) = if (r.condition.contains("home", ignoreCase = true)) "I’m home" else "That’s happened"

    /** The ones still to come, and the latest that finished. */
    fun shown(all: List<Reminder>): List<Reminder> {
        val (live, done) = all.partition { it.active }
        return live + listOfNotNull(done.maxByOrNull { it.updatedAt })
    }
}

/** "What happened" lines that changed after the diary entry was written. */
fun DiaryEntry.correctionLines(): List<String> = corrections.map {
    "\"${it.was}\" " + if (it.now.isBlank()) "didn't happen." else "was really \"${it.now}\"."
}

/** The message that carried [find], so the person can go to it. */
fun CompanionEngine.messageSharing(find: Find): Long? {
    if (find.sharedAt == null) return null
    val marks = listOfNotNull(find.url, find.image).filter { it.isNotBlank() }
    return store.recentMessages(500).lastOrNull { m -> m.role == Role.COMPANION && marks.any { m.text.contains(it, true) } }?.id
}

/** Saves a chat picture that was made but couldn't be written, and puts it in the chat. Nothing is made again. */
suspend fun CompanionEngine.savePictureAgain(): Message? {
    val id = pictureMoments.unsavedChat() ?: return null
    if (!pictureMoments.saveWaiting(id)) return null
    val takes = PictureTakes.load(store, id)
    if (takes.isEmpty()) return null
    return store.transaction {
        val sent = sendPicture("", exchangeId = id.removePrefix("chat_").toLongOrNull()?.let { store.message(it)?.exchangeId })
        PictureTakes.save(store, sent.id.toString(), takes)
        PictureTakes.clear(store, id)
        sent
    }
}
