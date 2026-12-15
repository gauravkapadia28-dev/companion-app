Item 8: the companion's own images (up to 10), a main image (chat header and notifications) that can cycle daily or
weekly, an AI description of each image, and one combined "image prompt" the user can copy. Nothing is generated in the app.

Storage decision: the files live in the SAME app folder as chat photos (Images.dir, files/images/) with names starting
"companion_", so the existing backup, restore, path guard (Images.read) and deleteEverything already cover them.

CORE
1. New file core/src/main/kotlin/com/companionapp/core/CompanionImages.kt:
   - `@Serializable data class CompanionImage(val id: String, val path: String, val addedAt: Long, val description: String = "",
     val isMain: Boolean = false)`
   - `enum class AvatarCycle { OFF, DAILY, WEEKLY }`
   - `class CompanionImages(private val engine: CompanionEngine)`, record kind `K_IMAGE = "companion_image"` (companion object
     const), key = id, value = JSON (use the generic Store.putRecord/records like Shaping.kt does). kv keys start "companionimage.".
     - `const val MAX = 10`.
     - all(): sorted by addedAt then id.
     - add(path: String): CompanionImage? -> null (and nothing stored) when MAX already reached. id "ci<n>" from a kv counter like
       Shaping.newId. The first image becomes main.
     - remove(id): deletes the record AND calls engine.deleteImageFile(path) (new engine callback, see 3). If it was main, the
       oldest remaining becomes main.
     - setMain(id, now = engine.clock.now()): exactly one record has isMain = true afterwards; also stores the manual pick
       anchor (id + the period index at `now`) under kv "companionimage.pick".
     - cycle getter/setter stored under kv "companionimage.cycle" (default OFF).
     - setDescription(id, text).
     - current(now = engine.clock.now()): CompanionImage? — the image to show now.
       OFF -> the isMain one. DAILY/WEEKLY -> period index p = local epoch day (engine.life.dateOf(now).toEpochDay()) for DAILY,
       floorDiv(epochDay, 7) for WEEKLY. Order = all() shuffled with kotlin.random.Random(seed) where seed is a stored kv
       "companionimage.seed" (created once from now). With anchor (pickedId, p0) where pickedId is still present:
       index = (order.indexOf(picked) + (p - p0)).mod(order.size); with no valid anchor: index = p.mod(order.size).
       So a manual pick holds for the rest of its period, then cycling resumes from it. Empty -> null.
     - deleteAll(): removes every record (calling deleteImageFile for each) and the "companionimage." kv keys.
     - `suspend fun describe(id: String): String?` — job "companion_image_read". Reads bytes with engine.imageBytes(path),
       sends ChatMessage("system", behaviour prompt "companion_image_read_system" UNFILLED: no name, no card, no chat) and
       ChatMessage("user", "Describe this image.", imageDataUrl = "data:image/jpeg;base64,...") exactly like
       Engine.describeImage builds its data URL. Trim, removeSurrounding("\""), take(600); blank -> null; store it via
       setDescription. Exception -> null, rethrow CancellationException. THE REQUEST MUST CARRY NO CARD OR CHAT TEXT.
     - `suspend fun buildPrompt(): String?` — job "image_prompt". System = behaviour prompt "image_prompt_system". User =
       "IMAGE DESCRIPTIONS\n" + numbered non-blank descriptions + (card age and pronouns if set, one line each; nothing else
       from the card). Returns trimmed text, strips a ``` fence; blank or no descriptions -> null (no call made when there are
       no descriptions). Rethrow CancellationException, other exceptions -> null.
2. Model.kt CharacterCard: after the item-9 fields (profileText/profileInReplies) add
   `/** The combined prompt for an outside image generator, built from the companion's images; editable. */
   val imagePrompt: String = ""`. Not an editable evolution field (it saves at once, like the voice).
3. Engine.kt: `val images by lazy { CompanionImages(this) }` (name it companionImages if `images` clashes), and next to
   `var imageBytes` add `var deleteImageFile: (String) -> Unit = {}`. Also make Data.wipe-style "delete everything" in core
   (if there is a core path that deletes the character's records) call companionImages.deleteAll(); otherwise leave it, the
   app's Backup.deleteEverything removes the folder.
4. behaviour:
   - prompts/companion_image_read_system.txt: describe the person in the image for a consistent character reference:
     apparent age range, face, hair, eyes, skin tone, build, clothing and style, expression, setting and lighting, art style
     if not a photo; plain sentences, under 120 words; describe only what is visible; no guesses about identity, no names,
     no judgements of attractiveness; if there is no person, describe the image briefly.
   - prompts/image_prompt_system.txt: merge the numbered descriptions of one character into ONE prompt for an image
     generator: stable traits first (face, hair, eyes, skin, build, usual style), then the traits that vary as options in
     the form "(variant: a / b)"; resolve contradictions by majority; no names, no real people, nothing sexual; reply with
     the prompt only, under 150 words.
   - models.json: "companion_image_read": model deepseek/deepseek-v4.1-flash-1214, fallback z-ai/glm-5.3-flash,
     maxTokens 300, temperature 0.2, reasoning enabled false. "image_prompt": model deepseek/deepseek-v4.1-flash-1214,
     fallback z-ai/glm-5.3-flash, maxTokens 400, temperature 0.4, reasoning enabled false. (Testing.kt maps every job except
     embed/vision to the fake model; add "companion_image_read" to that vision-like exclusion only if tests need it.)
   - behaviour/VERSION +1; shift the hard-coded behaviour version numbers in FinishTest.kt and UpdateServerTest.kt by exactly one.
5. Tests core/src/test/kotlin/com/companionapp/core/CompanionImagesTest.kt (see TagsTest/ProfileTest for engine + FakeClient):
   - at most 10: the 11th add returns null and stores nothing.
   - exactly one main after adds, setMain and removing the main.
   - cycling: DAILY gives the same image all day and a different one (when >1 image) on another day for the same seed;
     deterministic across two engines with the same store; a manual pick shows on that day and the next day is the
     next image in the order after the pick; WEEKLY holds for 7 days; OFF shows the main.
   - describe: the request has job companion_image_read, an image data URL, and does NOT contain the card's name,
     personality or any chat message text (put distinctive words in the card and chat and assert they are absent from
     every message the FakeClient received).
   - buildPrompt: no call when there are no descriptions; with two descriptions the user message has both.
   - remove and deleteAll call deleteImageFile with the paths and leave no records.
   - CharacterCard with imagePrompt round-trips.

APP (exact Compose; app/ only builds on CI)
   a. app/src/main/java/com/companionapp/Images.kt: `save(context, uri, prefix: String = "")` -> file name
      "${prefix}${System.currentTimeMillis()}.jpg". Add `fun delete(context: Context, path: String)` that deletes the file only
      if its canonical path is inside dir(context).
   b. CompanionApp.kt: next to `engine.imageBytes = ...` set `engine.deleteImageFile = { path -> Images.delete(this, path) }`.
   c. StudioScreen.kt: new `@Composable private fun CompanionImagesSection(app: CompanionApp, c: CharacterCard,
      onChange: (CharacterCard) -> Unit)` placed right after the item-9 ProfileSection, Section("Their pictures"):
      - Note: "Up to 10 pictures of them. The main one shows in the chat and notifications. Each is described by a model
        (only the picture is sent, never your chat) so a combined image prompt can be built."
      - Add button using rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) with
        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly); disabled at 10. On a uri: in app.scope.launch
        save with prefix "companion_", add(path) (if null, Images.delete the file), then describe(id) in the background;
        refresh the list state afterwards.
      - A horizontally scrolling Row of thumbnails (Images.local(path, 240) via produceState/LaunchedEffect, 96.dp,
        clip RoundedCornerShape), each with: a "Main" label or a TextButton "Make main" (setMain), TextButton "Remove",
        and the description (first 120 chars) or "Describing…"/"No description" with TextButton "Describe again".
      - Row of FilterChips Off / Daily / Weekly bound to companionImages.cycle.
      - Button "Build image prompt" (disabled while running or when no image has a description) -> buildPrompt(); on success
        onChange(c.copy(imagePrompt = it)), on null Note "Couldn't build it this time.". Field("Image prompt", c.imagePrompt,
        { onChange(c.copy(imagePrompt = it)) }, minLines = 4). TextButton "Copy" using LocalClipboardManager.current
        .setText(AnnotatedString(c.imagePrompt)).
      - All launches catch exceptions (rethrow CancellationException) so a failure never crashes the screen.
   d. ChatScreen.kt: before the companion's name Text in the header (around `Text(app.engine.name(card), style =
      MaterialTheme.typography.titleLarge)`), show the current image (companionImages.current()) as a 36.dp circle
      (Images.local(path, 128) in produceState keyed on the path; nothing when there is no image), padding end 8.dp.
   e. Notifier.kt: when there is a current image, decode it small (BitmapFactory with inSampleSize so the longest side is
      about 256 px; wrap in try/catch, null on failure) and set it on the companion's Person via
      `.setIcon(IconCompat.createWithBitmap(bmp))` and on the builder via `.setLargeIcon(bmp)`. Import
      androidx.core.graphics.drawable.IconCompat and android.graphics.BitmapFactory.
