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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.companionapp.core.ImageMaker
import com.companionapp.core.ImageSanitiser
import com.companionapp.core.ModelNames
import com.companionapp.core.PictureChoices
import com.companionapp.core.PictureMoments
import com.companionapp.core.PicturePrompt
import com.companionapp.core.PictureSettings
import com.companionapp.core.PictureTakes
import com.companionapp.core.ProfilePictures
import com.companionapp.core.StoredTake
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Choices not used yet, kept across leaving the screen and process death via rememberSaveable. */
private val PictureChoicesSaver = listSaver<PictureChoices, Any>(
    save = { listOf(ArrayList(it.leaveOut), it.outfit, it.change) },
    restore = { PictureChoices((it[0] as List<*>).filterIsInstance<String>().toSet(), it[1] as String, it[2] as String) },
)

/** A picture whose takes are waiting for one to be kept (the dialog has no cancel: the run can't go on without one). */
private class KeepingAsk(val id: String, val takes: List<StoredTake>) {
    val chosen = CompletableDeferred<Int>()
}

/**
 * Pictures (step 20, flow F22), a Choices screen for rotation and actions for the rest: a grid of up to
 * ten (the main one marked), a tap to open one large with Make main, Describe this photo, its description and
 * Remove (held, so Undo puts it back), then Make set of 4 / Make portrait (one picture, two takes each,
 * keeping one take of each), Add, Change the main picture and Image prompt.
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
    var making by remember { mutableStateOf(false) }
    var makeProgress by remember { mutableStateOf<String?>(null) }
    var makeNotes by remember { mutableStateOf(emptyList<String>()) }
    var keeping by remember { mutableStateOf<KeepingAsk?>(null) }
    var makeJob by remember { mutableStateOf<Job?>(null) }
    var picked by rememberSaveable(stateSaver = PictureChoicesSaver) { mutableStateOf(PictureChoices()) }
    fun setPicked(next: PictureChoices) {
        picked = next
    }
    val requests = remember(version, picked) { ProfilePictures.SCENES.map { app.engine.pictureMoments.promptFor(it, picked) } }
    val cfg = PictureSettings.config(app.settings(), app.behaviour.models.images)
    val prices = cfg.models.map { app.store.get(ImageMaker.KEY_PRICE + it)?.split('|')?.getOrNull(1)?.toDoubleOrNull() }
    var recoveryNonce by remember { mutableStateOf(0) }
    val recovery = remember(version, recoveryNonce) {
        listOf("profile_1", "profile_2", "profile_3", "profile_4").mapIndexedNotNull { i, id ->
            val state = app.engine.pictureMoments.unsavedState(id)
            if (state == PictureMoments.UnsavedState.NONE) null else Triple(i, id, state)
        }
    }
    // Leaving the screen stops the run; the takes of a picture not yet kept stay on disk with their record.
    DisposableEffect(Unit) { onDispose { makeJob?.cancel() } }

    /** Makes [count] profile pictures in order, two takes each, keeping one take of every picture before the next. */
    suspend fun makeThem(requests: List<ImageSanitiser.Outcome>, count: Int = ProfilePictures.SCENES.size,
                         onlyIndex: Int? = null, onlyWaiting: Boolean = false) {
        val maker = app.engine.imageMaker
        val capUsd = app.settings().dailyCapUsd ?: app.behaviour.models.dailyCapUsd
        val capLine = "Today's cap of $" + "%.2f".format(capUsd) + " is reached."
        val moments = app.engine.pictureMoments
        making = true
        makeNotes = emptyList()
        var keptAny = false
        try {
            var keptMain: String? = null
            // Takes that were paid for but not written are saved before anything new is made.
            val scenes = ProfilePictures.SCENES.take(count).withIndex().filter { onlyIndex == null || it.index == onlyIndex }
            val waiting = scenes.filter { moments.awaitingSave("profile_${it.index + 1}") }
            if (onlyWaiting && waiting.isEmpty()) return
            for ((index, scene) in if (onlyWaiting) waiting else waiting.ifEmpty { scenes }) {
                val n = index + 1
                makeProgress = if (n == 1) "Making the main picture…" else "Making picture $n of $count…"
                val id = "profile_$n"
                val write: suspend (ByteArray) -> String? = { Images.saveGenerated(app, it, prefix = "gen_${id}_") }
                var capped = false
                var stopNotice: String? = null
                val takes = if (moments.awaitingSave(id)) moments.retrySave(id, write) else {
                    // The same shared builder as chat pictures (repair F-04): safe visual traits and a minimal scene only.
                    val built = requests[index]
                    if (built is ImageSanitiser.Outcome.Refused) {
                        makeNotes = makeNotes + built.reason
                        return
                    }
                    val promptText = (built as ImageSanitiser.Outcome.Ok).prompt
                    val references = ProfilePictures.references(index, keptMain) { path -> app.engine.imageBytes(path) }
                    val picture = maker.make(promptText, references, asked = true, counted = false)
                    val notTried = picture.notTried
                    if (notTried != null && picture.takes.isEmpty()) {
                        // Off, or stopped before anything was tried: nothing to keep and no reason to go on.
                        makeNotes = makeNotes + notTried
                        return
                    }
                    stopNotice = picture.stopNotice
                    for (t in picture.takes) {
                        if (t.bytes != null) continue
                        val why = t.problem ?: "it didn't make a picture"
                        makeNotes = makeNotes + "Couldn't make a take with ${ModelNames.friendly(t.model)}: $why"
                        if (why.contains("today's spending cap is reached")) capped = true
                    }
                    moments.saveTakes(id, picture.takes, write)
                }
                if (moments.awaitingSave(id)) {
                    makeNotes = makeNotes + (PictureMoments.UNSAVED + " Tap Try saving again (free) to save it again; nothing new is made or charged.")
                    return
                }
                if (takes.isEmpty()) {
                    makeNotes = makeNotes + "Couldn't make that picture."
                    if (capped) {
                        makeNotes = makeNotes + capLine
                        return
                    }
                    stopNotice?.let {
                        makeNotes = makeNotes + it
                        return
                    }
                    if (maker.stop() != null) {
                        maker.stopNotice()?.let { makeNotes = makeNotes + it }
                        return
                    }
                    continue
                }
                val ask = KeepingAsk(id, takes)
                keeping = ask
                val chosen = try {
                    ask.chosen.await()
                } finally {
                    keeping = null
                }
                if (chosen < 0) {
                    takes.forEach { runCatching { Images.delete(app, it.path) } }
                    PictureTakes.clear(app.store, id)
                    continue
                }
                val keep = takes.getOrNull(chosen)
                if (keep == null) {
                    takes.forEach { runCatching { Images.delete(app, it.path) } }
                    PictureTakes.clear(app.store, id)
                    continue
                }
                val added = images.add(keep.path)
                if (added == null) {
                    makeNotes = makeNotes + "No room left in their ten pictures."
                    takes.forEach { runCatching { Images.delete(app, it.path) } }
                    PictureTakes.clear(app.store, id)
                    return
                }
                takes.filter { it.path != keep.path }.forEach { runCatching { Images.delete(app, it.path) } }
                PictureTakes.clear(app.store, id)
                keptAny = true
                messages.show("Kept in their pictures.")
                if (n == 1) keptMain = keep.path
                // After a keep the run ends if the hard stop tripped, the day's cap ran out or making was stopped.
                val stopAfter = maker.stop()
                if (stopAfter != null) {
                    maker.stopNotice(stopAfter)?.let { makeNotes = makeNotes + it }
                    return
                }
                if (capped) {
                    makeNotes = makeNotes + capLine
                    return
                }
            }
        } finally {
            setPicked(PicturePrompt.clearAfterRun(picked, keptAny))
            makeProgress = null
            making = false
        }
    }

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
        } catch (e: com.companionapp.core.NoProviderException) {
            pictureError = e.message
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
                try {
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
                } finally {
                    importing = false
                }
            }
        }
    }
    ChoicesScreen("Pictures", onBack) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Note("Up to 10 pictures of them. The main one shows in the chat and notifications. Each is described by a model (only the picture is sent, never your chat) so a combined image prompt can be built.")
            pictureError?.let { Note(it) }
            recovery.forEach { (index, _, state) ->
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    color = if (state == PictureMoments.UnsavedState.LOCAL_SAVE_READY) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Picture ${index + 1}", style = MaterialTheme.typography.titleSmall)
                        if (state == PictureMoments.UnsavedState.LOCAL_SAVE_READY) {
                            Text(PictureMoments.UNSAVED, style = MaterialTheme.typography.bodySmall)
                            Text("It is still on this phone. Trying again saves it without making or paying for a new picture.",
                                style = MaterialTheme.typography.bodySmall)
                            TextButton(enabled = !making, onClick = {
                                makeNotes = emptyList()
                                val asShown = requests
                                makeJob = app.scope.launch(Dispatchers.Main) {
                                    try {
                                        makeThem(asShown, count = ProfilePictures.SCENES.size, onlyIndex = index, onlyWaiting = true)
                                    } finally {
                                        recoveryNonce++
                                    }
                                }
                            }) { Text("Try saving again (free)") }
                        } else {
                            Text(PictureMoments.UNAVAILABLE, style = MaterialTheme.typography.bodySmall)
                            Text("Making it again is a new paid request: two takes, ${PictureSettings.estimateSetUsd(cfg, 1, prices)} at today's prices, from today's cap.",
                                style = MaterialTheme.typography.bodySmall)
                            TextButton(enabled = !making, onClick = {
                                makeNotes = emptyList()
                                val asShown = requests
                                makeJob = app.scope.launch(Dispatchers.Main) {
                                    try {
                                        makeThem(asShown, count = ProfilePictures.SCENES.size, onlyIndex = index)
                                    } finally {
                                        recoveryNonce++
                                    }
                                }
                            }) { Text("Paid regeneration") }
                        }
                    }
                }
            }
            if (pictures.isEmpty()) Note("No pictures yet. Add one and it becomes the main picture.")
            pictures.chunked(3).forEach { rowPics ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowPics.forEach { picture ->
                        key(picture.id, picture.path) {
                            Column(Modifier.widthIn(max = 104.dp).clickable(onClickLabel = "Open this picture") { selectedId = picture.id }) {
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
            Section("Make their pictures")
            Note("Four pictures: a main portrait and three more. Two takes each, so ${PictureSettings.estimateSetUsd(cfg, ProfilePictures.SCENES.size, prices)} at today's prices, from today's cap. You keep one take from each.")
            Note("One portrait: one picture, two takes, so ${PictureSettings.estimateSetUsd(cfg, 1, prices)} at today's prices, from today's cap. You keep one take.")
            Note("18+ only: portraits are only made for a character aged 18 or over.")
            val picturesOn = cfg.enabled
            if (!picturesOn) {
                PicturesEnableOffer(onEnable = {
                    choices.saveSettings { it.copy(imagesEnabled = true) }
                    messages.show("Pictures are on.")
                })
            }
            val stopText = remember(version) { app.engine.imageMaker.stop()?.let { app.engine.imageMaker.stopNotice(it) } }
            val noService = remember(version) { app.roles.problem(com.companionapp.core.ProviderRole.CHAT) }
            val fullSet = pictures.size >= CompanionImages.MAX
            val cannotMake = when {
                !picturesOn -> "Picture making is off. Turn it on above first, or in Settings > Pictures."
                stopText != null -> stopText
                noService != null -> "$noService."
                fullSet -> "Their ten picture places are full. Remove one to add new ones."
                else -> null
            }
            PictureChoicesSection(PicturePrompt.details(card, app.behaviour.options), picked, ::setPicked, requests)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = cannotMake == null && !making, onClick = {
                    makeNotes = emptyList()
                    val asShown = requests
                    makeJob = app.scope.launch(Dispatchers.Main) { makeThem(asShown) }
                }) {
                    Text(if (making) (makeProgress ?: "Making…") else "Make set of 4")
                }
                OutlinedButton(enabled = cannotMake == null && !making, onClick = {
                    makeNotes = emptyList()
                    val asShown = requests
                    makeJob = app.scope.launch(Dispatchers.Main) { makeThem(asShown.take(1), count = 1) }
                }) {
                    Text(if (making) (makeProgress ?: "Making…") else "Make portrait (1 picture)")
                }
            }
            cannotMake?.let { Note(it) }
            makeNotes.forEach { Note(it) }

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
            // Round 4, A4: changing hair/looks marks a dependent prompt out of date; a saved prompt is never overwritten.
            if (com.companionapp.core.ImagePrompt.isOutdated(card, app.behaviour.options, app.behaviour.weekContent)) {
                Note("Their looks changed since this prompt was saved. It stays exactly as approved; build it again to pick up the new look.")
            }
            OutlinedButton(enabled = !building && pictures.any { it.description.isNotBlank() }, onClick = {
                building = true
                buildFailed = false
                pictureError = null
                scope.launch {
                    try {
                        val built = images.buildPrompt()
                        if (built == null) buildFailed = true
                        else {
                            prompt = built
                            choices.saveCard {
                                it.copy(
                                    imagePrompt = built,
                                    imagePromptSource = com.companionapp.core.ImagePrompt.sourceFor(
                                        it, app.behaviour.options, app.behaviour.weekContent,
                                    ),
                                )
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        pictureError = com.companionapp.core.RoleText.callProblem(e)
                        buildFailed = pictureError == null
                    } finally {
                        building = false
                    }
                }
            }) { Text(if (building) "Building…" else "Build from descriptions") }
            if (buildFailed) Note("Couldn't build it this time.")
            Field("Image prompt", prompt, { prompt = it }, minLines = 4)
            Row {
                TextButton(enabled = prompt != card.imagePrompt, onClick = {
                    choices.saveCard {
                        it.copy(
                            imagePrompt = prompt,
                            imagePromptSource = com.companionapp.core.ImagePrompt.sourceFor(
                                it, app.behaviour.options, app.behaviour.weekContent,
                            ),
                        )
                    }
                }) {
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
    keeping?.let { ask ->
        // No cancel: the picture can't move on until one take is kept (closing the screen ends the run).
        Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                    Text("Keep one of these", style = MaterialTheme.typography.titleLarge)
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ask.takes.forEachIndexed { index, take ->
                            Column(Modifier.clickable(onClickLabel = "Keep picture ${index + 1}") { if (!ask.chosen.isCompleted) ask.chosen.complete(index) }) {
                                val bitmap by produceState<Bitmap?>(null, take.path) { value = Images.local(take.path, 480, app) }
                                bitmap?.let {
                                    Image(it.asImageBitmap(), contentDescription = "A take", contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(120.dp).clip(RoundedCornerShape(12.dp)))
                                }
                                Text(ModelNames.friendly(take.model), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    TextButton(enabled = !ask.chosen.isCompleted, onClick = {
                        if (!ask.chosen.isCompleted) ask.chosen.complete(-1)
                    }) { Text("Keep neither") }
                }
            }
        }
    }
}

/** One picture opened large: Make main, Describe this photo, editable description and Remove. */
@Composable
private fun PictureDialog(app: CompanionApp, picture: CompanionImage, describing: Boolean, onDescribe: () -> Unit,
                          onMakeMain: () -> Unit, onRemove: () -> Unit, onClose: () -> Unit) {
    val images = app.engine.companionImages
    var edited by remember(picture.id) { mutableStateOf(picture.description) }
    var saved by remember(picture.id) { mutableStateOf(picture.description) }
    LaunchedEffect(picture.description) {
        if (edited == saved) edited = picture.description
        saved = picture.description
    }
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
                if (describing) Text("Describing…", modifier = Modifier.padding(vertical = 8.dp))
                Field("Description", edited, { edited = it }, minLines = 4)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(enabled = edited.trim() != picture.description, onClick = {
                        images.setDescription(picture.id, edited.trim())
                    }) { Text("Save description") }
                    if (picture.description.isBlank() && !describing) Note("No description yet.")
                }
                Note("Describe this photo sends only this picture (never your chat) to a model. It may cost a small amount from today's cap.")
                ChipGroup {
                    if (!picture.isMain) Button(onClick = onMakeMain) { Text("Make main") }
                    OutlinedButton(enabled = !describing, onClick = onDescribe) {
                        Text("Describe this photo")
                    }
                    TextButton(onClick = onRemove) { Text("Remove") }
                }
            }
        }
    }
}
