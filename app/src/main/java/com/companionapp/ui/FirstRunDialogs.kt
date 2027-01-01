package com.companionapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.companionapp.Backup
import com.companionapp.core.CardImport
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The import preview: name, sections found, unsupported fields and a missing name before anything opens. */
@Composable
fun ImportPreviewDialog(
    preview: CardImport.Preview, hasDraft: Boolean, draftName: String,
    onDismiss: () -> Unit, onOpen: (CardImport.Preview) -> Unit,
    confirmLabel: String = "Open a draft",
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (preview.error != null) "Can't read that card" else "Import ${preview.name.ifBlank { "this card" }}?") },
        text = {
            Column {
                val error = preview.error
                if (error != null) Text(error)
                else {
                    Note((if (preview.native) "Companion card" else "Another app's card") +
                        " \u00b7 " + (preview.sections.joinToString(", ").ifBlank { "no sections found" }))
                    if (preview.missingName) Note("This card has no name. Add one before you start chatting.")
                    preview.notes.forEach { Note(it) }
                    if (hasDraft) Note("Opening this draft replaces the unfinished draft" +
                        (if (draftName.isBlank()) "" else " for $draftName") + " you already have.")
                }
            }
        },
        confirmButton = {
            if (preview.usable) TextButton(onClick = { onOpen(preview) }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The restore scope before committing: what is replaced, missing photos if detectable, keys excluded. */
@Composable
fun RestoreConfirmDialog(
    staged: Backup.StagedRestore, onCancel: () -> Unit, onConfirm: (Backup.StagedRestore) -> Unit,
    companionName: String? = null, backupAt: Long? = null,
) {
    val name = companionName?.trim().orEmpty()
    val backedUp = backupAt?.let { SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(it)) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(if (name.isEmpty()) "Restore this backup?" else "Restore $name\u2019s backup?") },
        text = {
            Column {
                val details = listOfNotNull(
                    name.takeIf { it.isNotEmpty() }?.let { "Companion: $it" },
                    backedUp?.let { "Backed up $it" },
                )
                if (details.isNotEmpty()) Note(details.joinToString(" \u00b7 ") + ".")
                Note("This replaces the chat, memories, their life, the character and settings on this phone. The app will restart after restoring.")
                Note("Photos in the backup: ${staged.photoCount}." +
                    if (staged.missingPhotos.isNotEmpty()) " Missing photos the chat refers to: ${staged.missingPhotos.size}." else "")
                Note(if (staged.keepsForgotten) "Anything you've asked them to forget stays forgotten, even if the backup is older."
                    else "What you've asked them to forget since this backup can't be read here, so it may come back. Check What they remember after restoring.")
                Note("Device keys are not in the backup. A key stays on the phone it was added to; a new device needs its own key.")
                Note("Cancel keeps everything exactly as it is now.")
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(staged) }) { Text("Restore and restart") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

/** Confirm starting a new companion while an unfinished draft exists; confirming replaces it. */
@Composable
fun NewCompanionConfirmDialog(draftName: String, onCancel: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Start over?") },
        text = {
            Text("This replaces your unfinished draft" + (if (draftName.isBlank()) "" else " for $draftName") +
                " with an empty one. It can't be brought back.")
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Start over") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}
