package com.companionapp.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.companionapp.CompanionApp
import com.companionapp.Images
import com.companionapp.core.AvatarCycle
import com.companionapp.core.CompanionImage
import com.companionapp.core.CompanionImages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Pictures (step 20, flow F22), a Choices screen for rotation and actions for the rest: a grid of up to
 * ten (the main one marked), a tap to open one large with Make main, Describe again, its description and
 * Remove (held, so Undo puts it back), then Add, Change the main picture and Image prompt.
 */
@Composable
fun PicturesScreen(app: CompanionApp, onBack: () -> Unit) {
    val version by app.store.changes.collectAsState()
    val choices = rememberChoices(app)
    val messages = LocalBottomMessages.current
    val images = app.engine.companionImages
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val pictures = remember(version) { images.all() }
    val cycle = remember(version) { images.cycle }
    val card = remember(version) { app.engine.character() }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var held by remember { mutableStateOf<CompanionImage?>(null) }
    var importing by remember { mutableStateOf(false) }
    var describing by remember { mutableStateOf(emptySet<String>()) }
    var pictureError by remember { mutableStateOf<String?>(null) }
    var building by remember { mutableStateOf(false) }
    var buildFailed by remember { mutableStateOf(false) }
    var prompt by remember(version) { mutableStateOf(card.imagePrompt) }

    // A held picture's file goes once its five seconds (and a little) have run out, unless Undo put it back.
    LaunchedEffect(held?.id) {
        val h = held ?: return@LaunchedEffect
        delay(6_000)
        if (held?.id == h.id) {
            runCatching { withContext(Dispatchers.IO) { images.commitRemove(h) } }
            held = null
        }
    }

    suspend fun describe(id: String) {
        describing = describing + id
        try {
            images.describe(id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            pictureError = "Couldn't describe that picture."
        } finally {
            describing = describing - id
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && !importing) {
            importing = true
            pictureError = null
            app.scope.launch(Dispatchers.Main) {
                val added = try {
                    val path = Images.save(app, uri, prefix = "companion_")
                    var kept = false
                    try {
                        images.add(path).also { kept = it != null }
                    } finally {
                        if (!kept) Images.delete(app, path)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    pictureError = "Couldn't add that picture."
                    null
                } finally {
                    importing = false
                }
                if (added != null) describe(added.id)
            }
        }
    }
    ChoicesScreen("Pictures", onBack) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Note("Up to 10 pictures of them. The main one shows in the chat and notifications. Each is described by a model (only the picture is sent, never your chat) so a combined image prompt can be built.")
            pictureError?.let { Note(it) }
            if (pictures.isEmpty()) Note("No pictures yet. Add one and it becomes the main picture.")
            pictures.chunked(3).forEach { rowPics ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowPics.forEach { picture ->
                        key(picture.id, picture.path) {
                            Column(Modifier.widthIn(max = 104.dp).clickable { selectedId = picture.id }) {
                                val bitmap by produceState<Bitmap?>(null, picture.path) { value = Images.local(picture.path, 240, app) }
                                bitmap?.let {
                                    Image(it.asImageBitmap(), contentDescription = "Their picture", contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(96.dp).clip(RoundedCornerShape(12.dp))
                                            .then(if (picture.isMain) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)) else Modifier))
                                }
                                Text(if (picture.isMain) "Main" else if (picture.id in describing) "Describing…" else " ",
                                    style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            Button(enabled = !importing && pictures.size < CompanionImages.MAX, onClick = {
                pictureError = null
                try {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                } catch (_: Exception) {
                    pictureError = "Couldn't open the photo picker."
                }
            }, modifier = Modifier.padding(top = 8.dp)) { Text(if (importing) "Adding…" else "Add") }

            Section("Change the main picture")
            ChipGroup {
                listOf(AvatarCycle.OFF to "Off", AvatarCycle.DAILY to "Daily", AvatarCycle.WEEKLY to "Weekly").forEach { (option, label) ->
                    FilterChip(selected = cycle == option, onClick = { images.cycle = option }, label = { Text(label) })
                }
            }
            Note("Off keeps the main picture; Daily or Weekly changes it on its own.")

            Section("Image prompt")
            Note("Built from the descriptions of the pictures, for use elsewhere.")
            OutlinedButton(enabled = !building && pictures.any { it.description.isNotBlank() }, onClick = {
                building = true
                buildFailed = false
                scope.launch {
                    try {
                        val built = images.buildPrompt()
                        if (built == null) buildFailed = true
                        else {
                            prompt = built
                            choices.saveCard { it.copy(imagePrompt = built) }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        buildFailed = true
                    } finally {
                        building = false
                    }
                }
            }) { Text(if (building) "Building…" else "Build from descriptions") }
            if (buildFailed) Note("Couldn't build it this time.")
            Field("Image prompt", prompt, { prompt = it }, minLines = 4)
            Row {
                TextButton(enabled = prompt != card.imagePrompt, onClick = { choices.saveCard { it.copy(imagePrompt = prompt) } }) {
                    Text("Save prompt")
                }
                TextButton(enabled = prompt.isNotBlank(), onClick = {
                    clipboard.setText(AnnotatedString(prompt))
                    messages.show("Copied")
                }) { Text("Copy") }
            }
        }
    }
    val selected = pictures.firstOrNull { it.id == selectedId }
    if (selected != null) {
        PictureDialog(
            app = app, picture = selected, describing = selected.id in describing,
            onDescribe = { app.scope.launch(Dispatchers.Main) { describe(selected.id) } },
            onMakeMain = { images.setMain(selected.id) },
            onRemove = {
                val h = runCatching { images.holdRemove(selected.id) }.getOrNull()
                selectedId = null
                if (h != null) {
                    held = h
                    messages.show("Removed", "Undo") {
                        if (held?.id == h.id) {
                            images.restore(h)
                            held = null
                        }
                    }
                }
            },
            onClose = { selectedId = null },
        )
    }
}

/** One picture opened large: Make main, Describe again, its description and Remove. */
@Composable
private fun PictureDialog(app: CompanionApp, picture: CompanionImage, describing: Boolean, onDescribe: () -> Unit,
                          onMakeMain: () -> Unit, onRemove: () -> Unit, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Their picture", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClose) { Text("Close") }
                }
                val bitmap by produceState<Bitmap?>(null, picture.path) { value = Images.local(picture.path, 960, app) }
                bitmap?.let {
                    Image(it.asImageBitmap(), contentDescription = "Their picture", contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp).clip(RoundedCornerShape(12.dp)))
                }
                Text(when {
                    describing -> "Describing…"
                    picture.description.isNotBlank() -> picture.description
                    else -> "No description yet."
                }, modifier = Modifier.padding(vertical = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!picture.isMain) Button(onClick = onMakeMain) { Text("Make main") }
                    OutlinedButton(enabled = !describing, onClick = onDescribe) { Text("Describe again") }
                    TextButton(onClick = onRemove) { Text("Remove") }
                }
            }
        }
    }
}
