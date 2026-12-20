package com.companionapp.core

import kotlinx.coroutines.CancellationException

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
) {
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
        if (picture != null && picture.usable.isNotEmpty()) return null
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

    /** The scene + sanitised prompt for one picture, or why it was refused. Shared builder (repair F-04). */
    fun promptFor(scene: String): ImageSanitiser.Outcome =
        PicturePrompt.forCard(card(), options(), scene, people())

    /** Makes one picture (asked or not), saves its takes and records them under [id]. Never throws. */
    suspend fun make(id: String, scene: String, asked: Boolean): ImagePicture {
        return try {
            val prompt = when (val built = promptFor(scene)) {
                is ImageSanitiser.Outcome.Refused -> return ImagePicture(emptyList(), notTried = built.reason)
                is ImageSanitiser.Outcome.Ok -> built.prompt
            }
            val picture = maker.make(prompt, emptyList(), asked)
            if (picture.notTried != null) return picture
            // Round 4, A-D3: a provider result from before a restore boundary saves no take and writes
            // no store record onto the new store.
            if (!current()) return ImagePicture(emptyList(), notTried = "A restore replaced the store while this picture was being made.")
            val takes = mutableListOf<StoredTake>()
            for (t in picture.takes) {
                val bytes = t.bytes ?: continue
                val path = save(bytes) ?: continue
                takes += StoredTake(t.model, path, t.costUsd, t.problem)
            }
            if (takes.isNotEmpty()) PictureTakes.save(store, id, takes)
            picture
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ImagePicture(emptyList(), notTried = e.message ?: "it didn't make a picture")
        }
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
        const val FULL = "No room left in their ten pictures."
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
