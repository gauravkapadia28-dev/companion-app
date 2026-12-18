package com.companionapp.core

import kotlinx.coroutines.CancellationException

/**
 * Pictures in the chat (round 2, step B8): what to do when one is asked for, and how one is made and recorded.
 * Every picture goes through [ImageMaker] (the listed-price gate, the $0.05 hard stop, the daily cap and the
 * allowance) and every prompt through [ImageSanitiser] with the appearance sheet, the scene and nothing else:
 * never chat text, the user's name, memories or the companion's name.
 */
class PictureMoments(
    private val store: Store,
    private val clock: Clock,
    private val maker: ImageMaker,
    private val card: () -> CharacterCard,
    private val options: () -> Map<String, OptionFile>,
    private val save: suspend (ByteArray) -> String?,   // app-side: Images.saveGenerated
    private val delete: (String) -> Unit,                // app-side: engine.deleteImageFile
) {
    sealed interface Decision { object Make : Decision; object AskFirst : Decision; object Nothing : Decision }

    enum class Answer { YES, NO, OTHER }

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

    /** The scene + sanitised prompt for one picture, or why it was refused. */
    fun promptFor(scene: String): ImageSanitiser.Outcome {
        val c = card()
        return ImageSanitiser.clean(ImagePrompt.build(AppearanceSheet.line(c, options()), scene), c.age,
            listOf(c.name, c.userName))
    }

    /** Makes one picture (asked or not), saves its takes and records them under [id]. Never throws. */
    suspend fun make(id: String, scene: String, asked: Boolean): ImagePicture? {
        return try {
            val prompt = when (val built = promptFor(scene)) {
                is ImageSanitiser.Outcome.Refused -> return null
                is ImageSanitiser.Outcome.Ok -> built.prompt
            }
            val picture = maker.make(prompt, emptyList(), asked)
            if (picture.notTried != null) return null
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
        } catch (_: Exception) {
            null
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
        PictureTakes.clear(store, id)
        return added.path
    }

    companion object {
        const val FULL = "No room left in their ten pictures."
        const val GONE = "The takes are gone; the picture wasn't kept."

        /** Plain refusals to an offer of one more picture after the tenth in a day. */
        val REFUSALS = setOf("no", "nope", "nah", "not now", "later", "stop", "don't", "dont", "i'm good", "im good",
            "that's enough", "thats enough")

        /** Whole-word refusals and yeses on [answerTo]'s normalised text. */
        val NO_ANSWERS = setOf("no", "nope", "nah", "not now", "later", "stop", "dont", "im good", "thats enough")
        val YES_ANSWERS = setOf("yes", "yeah", "yep", "yup", "ok", "okay", "sure", "alright", "all right", "go on",
            "go ahead", "please", "why not", "do it")
    }
}
