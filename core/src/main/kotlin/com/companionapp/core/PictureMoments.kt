package com.companionapp.core

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/**
 * Pictures in the chat (round 2, step B8): what to do when one is asked for, and how one is made and recorded.
 * Every picture goes through [ImageMaker] (the listed-price gate, the $0.05 hard stop, the daily cap and the
 * allowance) and every prompt through [ImageSanitiser] with the appearance sheet, the generated description
 * (round 3, E2) and the scene only: never chat text, the user's name, memories or the companion's name.
 */
class PictureMoments(
    private val store: Store,
    private val clock: Clock,
    private val maker: ImageMaker,
    private val card: () -> CharacterCard,
    private val options: () -> Map<String, OptionFile>,
    private val save: suspend (ByteArray) -> String?,   // app-side: Images.saveGenerated
    private val delete: (String) -> Unit,                // app-side: engine.deleteImageFile
    private val people: () -> List<String> = { emptyList() },
    /** Round 4, A-D3: false once a restore boundary replaced this engine's store (late image callback). */
    private val current: () -> Boolean = { true },
    /** What is left of a prompt once forgotten things are out, so a preview is exactly what goes. */
    private val allowed: (String) -> String? = { it },
    /** Durable staging hooks so failed picture saves survive process death without paid regeneration. */
    private val stage: suspend (id: String, index: Int, model: String, bytes: ByteArray) -> String? = { _, _, _, _ -> null },
    private val readStaged: (String) -> ByteArray? = { null },
    private val deleteStaged: (String) -> Unit = {},
) {
    @Serializable
    private data class StagedTake(
        val model: String,
        val costUsd: Double?,
        val stagedPath: String? = null,
        val problem: String? = null,
    )

    @Serializable
    private data class UnsavedRecord(
        val id: String,
        val asked: Boolean,
        val takes: List<StagedTake>,
    )

    enum class UnsavedState { NONE, LOCAL_SAVE_READY, UNAVAILABLE }

    /** Takes already paid for that couldn't be written, so trying again only saves. */
    private val unsaved = ConcurrentHashMap<String, List<ImageTake>>()
    private val unsavedAsked = ConcurrentHashMap<String, Boolean>()
    private val savingAgain = Mutex()

    sealed interface Decision { object Make : Decision; object AskFirst : Decision; object Nothing : Decision }

    enum class Answer { YES, NO, OTHER }

    enum class Plan { MAKE, ASK_FIRST, OFF, STOPPED, AT_LIMIT, NONE }

    /** Sorts a reply to the day's-ten question: a clear yes, a clear no, or anything else. */
    fun answerTo(userMessage: String): Answer {
        val normalised = userMessage.trim().lowercase()
            .replace("'", "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex(" +"), " ")
            .trim()
        val padded = " $normalised "
        if (NO_ANSWERS.any { " $it " in padded }) return Answer.NO
        if (YES_ANSWERS.any { " $it " in padded }) return Answer.YES
        return Answer.OTHER
    }

    /** Pure. [askedToday] = maker.sentToday(true); [pendingAsk] = an earlier AskFirst awaiting an answer. */
    fun decide(askedToday: Int, askAfter: Int, pendingAsk: Boolean, userMessage: String): Decision {
        if (pendingAsk) {
            return if (answerTo(userMessage) == Answer.YES) Decision.Make else Decision.Nothing
        }
        return if (askedToday < askAfter) Decision.Make else Decision.AskFirst
    }

    /** True only while a pending ask was set today; an ask from an earlier day is cleared and ends. */
    fun pendingAskToday(date: String): Boolean {
        val set = store.get("image.ask_pending") ?: return false
        if (set == date) return true
        store.put("image.ask_pending", null)
        return false
    }

    /** What will happen to a picture in play, decided before the reply is written. Never a picture in a crisis. */
    fun plan(enabled: Boolean, stopped: Boolean, askedToday: Int, askAfter: Int,
             pendingAsk: Boolean, requested: Boolean, userMessage: String, crisis: Boolean = false): Plan {
        if (crisis) return Plan.NONE
        if (!requested && !pendingAsk) return Plan.NONE
        if (!enabled) return Plan.OFF
        if (stopped) return Plan.STOPPED
        if (pendingAsk) return if (answerTo(userMessage) == Answer.YES) Plan.MAKE else Plan.AT_LIMIT
        return if (askedToday < askAfter) Plan.MAKE else Plan.ASK_FIRST
    }

    /**
     * What the app does about a picture after a reply (its askedPicture): [plan], except that a retried exchange
     * never makes a picture (the messages it answers again already had theirs) and a crisis never does either.
     * Pure, so the whole decision the app acts on can be tested here.
     */
    fun afterReply(enabled: Boolean, stopped: Boolean, askedToday: Int, askAfter: Int, pendingAsk: Boolean,
                   requested: Boolean, userMessage: String, crisis: Boolean, replay: Boolean): Plan =
        if (replay) Plan.NONE else plan(enabled, stopped, askedToday, askAfter, pendingAsk, requested, userMessage, crisis)

    /** One plain line for the reply prompt so the companion's words match the picture, or none. */
    fun replyLine(plan: Plan): String? = when (plan) {
        Plan.NONE -> null
        Plan.MAKE -> "A picture of you is going out just after this reply. You can mention it naturally, but don't promise anything else."
        Plan.ASK_FIRST -> "You'll ask whether they want one more picture after this reply (that's ten today). Don't promise a picture yet."
        Plan.OFF -> "No picture will follow: picture making is off. Don't promise one."
        Plan.STOPPED -> "No picture will follow: picture making stopped over the cost limit. Don't promise one."
        Plan.AT_LIMIT -> "No picture will follow: today's pictures are used up. Don't promise one."
    }

    /** The app notice under the reply when no picture came out, or null when there is one. */
    fun failureNotice(picture: ImagePicture?): String? {
        if (picture != null && picture.usable.isNotEmpty() && picture.notTried == null) return null
        picture?.notTried?.let { return it }
        val problem = picture?.takes?.firstOrNull { it.problem != null }?.problem
        return if (problem != null) "Couldn't make that picture: $problem" else "Couldn't make that picture."
    }

    /** "<time of day>, <what it is doing>", from its life only - never from chat or a planner topic. */
    fun sceneFor(now: Long, activity: String?): String {
        val what = activity?.trim().orEmpty().ifBlank { "free time" }
        val time = clock.zoned(now).toLocalTime()
        val part = when {
            time.hour < 12 -> "this morning"
            time.hour < 17 -> "this afternoon"
            time.hour < 21 -> "this evening"
            else -> "tonight"
        }
        return "$part, $what".replace(Regex("\\s+"), " ")
    }

    /**
     * The request for one picture, or why it was refused. What a preview shows is this object, and [make] sends
     * its prompt unchanged. Shared builder (repair F-04).
     */
    fun promptFor(scene: String, choices: PictureChoices = PictureChoices()): ImageSanitiser.Outcome {
        val built = PicturePrompt.forCard(card(), options(), scene, people(), choices = choices)
        if (built !is ImageSanitiser.Outcome.Ok) return built
        return allowed(built.prompt)?.let { ImageSanitiser.Outcome.Ok(it) }
            ?: ImageSanitiser.Outcome.Refused("Everything in that picture's description has been forgotten.")
    }

    /** Makes one picture (asked or not), saves its takes and records them under [id]. Never throws. */
    suspend fun make(id: String, scene: String, asked: Boolean): ImagePicture = guarded {
        if (awaitingSave(id)) return@guarded saveAgain(id, asked)
        when (val built = promptFor(scene)) {
            is ImageSanitiser.Outcome.Refused -> ImagePicture(emptyList(), notTried = built.reason)
            is ImageSanitiser.Outcome.Ok -> send(id, built, asked)
        }
    }

    /** The same for a request already previewed. */
    suspend fun make(id: String, request: ImageSanitiser.Outcome.Ok, asked: Boolean): ImagePicture = guarded {
        if (awaitingSave(id)) saveAgain(id, asked) else send(id, request, asked)
    }

    private suspend fun guarded(block: suspend () -> ImagePicture): ImagePicture = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ImagePicture(emptyList(), notTried = e.message ?: "it didn't make a picture")
    }

    private suspend fun send(id: String, request: ImageSanitiser.Outcome.Ok, asked: Boolean): ImagePicture {
        val picture = maker.make(request.prompt, emptyList(), asked, counted = false)
        if (picture.notTried != null) return picture
        // Round 4, A-D3: a provider result from before a restore boundary saves no take and writes
        // no store record onto the new store.
        if (!current()) return ImagePicture(emptyList(), notTried = "A restore replaced the store while this picture was being made.")
        val stored = saveTakes(id, picture.takes, asked = asked)
        // A picture that never reached the phone doesn't use up one of the day's.
        if (stored.isNotEmpty()) maker.count(asked, picture.takes)
        return if (stored.isEmpty() && awaitingSave(id)) picture.copy(notTried = UNSAVED) else picture
    }

    private suspend fun saveAgain(id: String, asked: Boolean): ImagePicture {
        val takes = loadUnsavedTakes(id).orEmpty()
        if (retrySave(id).isEmpty()) return ImagePicture(takes, notTried = UNSAVED)
        maker.count(asked, takes)
        return ImagePicture(takes)
    }

    private fun readUnsaved(id: String): UnsavedRecord? = store.get(KEY_UNSAVED + id)
        ?.let { runCatching { lenientJson.decodeFromString(UnsavedRecord.serializer(), it) }.getOrNull() }

    private fun clearUnsaved(id: String) {
        unsaved.remove(id)
        unsavedAsked.remove(id)
        readUnsaved(id)?.takes?.forEach { t -> t.stagedPath?.let { runCatching { deleteStaged(it) } } }
        runCatching { store.put(KEY_UNSAVED + id, null) }
    }

    private fun loadUnsavedTakes(id: String): List<ImageTake>? {
        unsaved[id]?.takeIf { it.any { t -> t.bytes != null } }?.let { return it }
        val rec = readUnsaved(id) ?: return null
        val hydrated = rec.takes.map { t ->
            val bytes = t.stagedPath?.takeIf { it.isNotBlank() }?.let { runCatching { readStaged(it) }.getOrNull() }
                ?.takeIf { it.isNotEmpty() }
            ImageTake(t.model, bytes, t.costUsd, problem = t.problem)
        }
        return hydrated.takeIf { it.any { t -> t.bytes != null } }
    }

    /** Reports whether [id] has recoverable local bytes or was lost across process death. */
    fun unsavedState(id: String): UnsavedState {
        if (unsaved[id]?.any { it.bytes != null } == true) return UnsavedState.LOCAL_SAVE_READY
        val rec = readUnsaved(id) ?: return UnsavedState.NONE
        val recoverable = rec.takes.any { t ->
            val path = t.stagedPath?.takeIf { it.isNotBlank() } ?: return@any false
            runCatching { readStaged(path)?.isNotEmpty() == true }.getOrDefault(false)
        }
        return if (recoverable) UnsavedState.LOCAL_SAVE_READY else UnsavedState.UNAVAILABLE
    }

    /**
     * Writes [takes] to the phone and records them under [id], trying each file twice. When none can be written
     * they are held in memory and durably staged when possible for [retrySave]; nothing is generated again.
     */
    suspend fun saveTakes(
        id: String,
        takes: List<ImageTake>,
        write: suspend (ByteArray) -> String? = save,
        asked: Boolean = unsavedAsked[id] ?: true,
    ): List<StoredTake> {
        suspend fun once(bytes: ByteArray) = try {
            write(bytes)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val stored = takes.mapNotNull { t ->
            val bytes = t.bytes ?: return@mapNotNull null
            (once(bytes) ?: once(bytes))?.let { StoredTake(t.model, it, t.costUsd, t.problem) }
        }
        val recorded = stored.isNotEmpty() && runCatching { PictureTakes.save(store, id, stored) }.isSuccess
        if (recorded) clearUnsaved(id)
        else {
            stored.forEach { runCatching { delete(it.path) } }
            if (takes.any { it.bytes != null }) {
                unsaved[id] = takes
                unsavedAsked[id] = asked
                val existing = readUnsaved(id)?.takes.orEmpty()
                val stagedTakes = takes.mapIndexed { idx, t ->
                    val priorPath = existing.getOrNull(idx)?.stagedPath?.takeIf { it.isNotBlank() }
                        ?.takeIf { p -> runCatching { readStaged(p)?.isNotEmpty() == true }.getOrDefault(false) }
                    val path = if (t.bytes != null) {
                        priorPath ?: try {
                            stage(id, idx, t.model, t.bytes)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    } else null
                    StagedTake(t.model, t.costUsd, path, t.problem)
                }
                runCatching {
                    store.put(KEY_UNSAVED + id, lenientJson.encodeToString(UnsavedRecord.serializer(), UnsavedRecord(id, asked, stagedTakes)))
                }
            }
        }
        return if (recorded) stored else emptyList()
    }

    /** Saves a picture that is still waiting. False when it can't be written or another tap has already saved it. */
    suspend fun saveWaiting(id: String): Boolean = savingAgain.withLock {
        val takes = loadUnsavedTakes(id) ?: return@withLock false
        val wasAsked = unsavedAsked[id] ?: readUnsaved(id)?.asked ?: true
        if (retrySave(id).isEmpty()) return@withLock false
        maker.count(wasAsked, takes)
        true
    }

    /** Whether a picture was made under [id] and still has local bytes waiting to be saved. */
    fun awaitingSave(id: String): Boolean = unsavedState(id) == UnsavedState.LOCAL_SAVE_READY

    /** The newest picture asked for in the chat that is still waiting to be saved locally. */
    fun unsavedChat(): String? {
        val ids = (unsaved.keys + store.kvKeys(KEY_UNSAVED).map { it.removePrefix(KEY_UNSAVED) }).distinct()
        return ids.filter { it.startsWith("chat_") && unsavedState(it) == UnsavedState.LOCAL_SAVE_READY }
            .maxByOrNull { it.removePrefix("chat_").toLongOrNull() ?: 0L }
    }

    /** True when a prior chat picture failed to save and its image bytes did not survive restart. */
    fun hasUnavailableChat(): Boolean = store.kvKeys(KEY_UNSAVED)
        .map { it.removePrefix(KEY_UNSAVED) }
        .any { it.startsWith("chat_") && unsavedState(it) == UnsavedState.UNAVAILABLE }

    suspend fun retrySave(id: String, write: suspend (ByteArray) -> String? = save): List<StoredTake> {
        val takes = loadUnsavedTakes(id) ?: return emptyList()
        val wasAsked = unsavedAsked[id] ?: readUnsaved(id)?.asked ?: true
        return saveTakes(id, takes, write, wasAsked)
    }

    /**
     * Keeps [takeIndex] of the picture [id] into the ten-picture set through [add]; deletes the other takes'
     * files and clears the record. Returns the kept path, or the plain reason nothing was kept (with every
     * take file deleted when the set is full).
     */
    fun keep(id: String, takeIndex: Int, add: (String) -> CompanionImage?): String? {
        val takes = PictureTakes.load(store, id)
        val chosen = takes.getOrNull(takeIndex) ?: return GONE
        val added = add(chosen.path)
        if (added == null) {
            takes.forEach { runCatching { delete(it.path) } }
            PictureTakes.clear(store, id)
            return FULL
        }
        takes.filter { it.path != chosen.path }.forEach { runCatching { delete(it.path) } }
        PictureTakes.saveKept(store, id, added.path)
        PictureTakes.clear(store, id)
        return added.path
    }

    /** The kept file linked to message [id] after a reload, or null. */
    fun keptPath(id: String): String? = PictureTakes.kept(store, id)

    /** Keeps the first usable take of every week-old chat picture nobody tapped, and deletes the rest. Never throws. */
    fun tidyOldTakes(now: Long, add: (String) -> CompanionImage?, days: Int = 7) {
        val cutoff = now - days * 86_400_000L
        for (key in store.kvKeys(PictureTakes.KIND_PREFIX)) {
            try {
                val id = key.removePrefix(PictureTakes.KIND_PREFIX)
                val messageId = id.toLongOrNull() ?: continue
                val message = store.message(messageId)
                if (message == null || message.deletedAt != null) {
                    PictureTakes.dropMessage(store, id) { path -> delete(path) }
                    continue
                }
                if (message.createdAt <= cutoff && PictureTakes.kept(store, id) == null) {
                    keep(id, 0, add)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // One bad record never stops the rest.
            }
        }
    }

    companion object {
        const val KEY_UNSAVED = "picture_unsaved."
        const val FULL = "No room left in their ten pictures."
        const val UNSAVED = "The picture was made but couldn't be saved to the phone."
        const val UNAVAILABLE = "This picture couldn't be saved before the app closed, and its image is no longer on this phone. Making another picture is a new paid request."
        const val GONE = "The takes are gone; the picture wasn't kept."
        const val REMOVED = "That picture is no longer in their pictures."

        /** Plain refusals to an offer of one more picture after the tenth in a day. */
        val REFUSALS = setOf("no", "nope", "nah", "not now", "later", "stop", "don't", "dont", "i'm good", "im good",
            "that's enough", "thats enough")

        /** Whole-word refusals and yeses on [answerTo]'s normalised text. */
        val NO_ANSWERS = setOf("no", "nope", "nah", "not now", "later", "stop", "dont", "im good", "thats enough")
        val YES_ANSWERS = setOf("yes", "yeah", "yep", "yup", "ok", "okay", "sure", "alright", "all right", "go on",
            "go ahead", "please", "why not", "do it")
    }
}
