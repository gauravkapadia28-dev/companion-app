package com.companionapp.core

import kotlinx.serialization.Serializable
import kotlin.random.Random

/*
 * Generated pictures (round 2, item 6). Two models, Muse Image 2 and FLUX 3.1 Image, at about a cent a picture.
 * "Give two options each time": every picture is made twice, once by each model, from the same grounded prompt, and
 * he keeps one. Each image must cost at most maxUsdPerImage ($0.05): above that, picture making stops until he turns
 * it back on, with a notice. The prompt carries the companion's looks and a scene only, never chat, names or memories.
 */

@Serializable
data class ImageGenConfig(
    val enabled: Boolean = false,
    /** One take per model, in this order. */
    val models: List<String> = listOf("meta/muse-image-2", "black-forest-labs/flux-3-1-image"),
    val resolution: String? = "1K",
    val quality: String? = "low",
    /** The hard stop: one image may cost at most this, in US dollars. */
    val maxUsdPerImage: Double = 0.05,
    /** Pictures it may send on its own each day: a number from min to max, picked each morning. */
    val perDayMin: Int = 2,
    val perDayMax: Int = 4,
    /** Takes per picture ("two options each time"). */
    val takes: Int = 2,
    /** Pictures asked for in one day before it checks with him first. */
    val askAfterPerDay: Int = 10,
    /** How long a listed price is trusted before it is read again. */
    val priceHours: Int = 24,
)

/**
 * Builds the picture prompt from its parts, always in the same order: looks, description, scene, style.
 * The description (round 3, E2) is the person's generated profile description, capped so the scene and
 * style still fit inside the sanitiser's 120-word limit.
 */
object ImagePrompt {
    const val STYLE = "Candid phone photo, natural light, realistic."
    /** Most words taken from the generated description, so looks, scene and style still fit. */
    const val MAX_DESCRIPTION_WORDS = 30
    const val MAX_APPEARANCE_WORDS = 45
    const val MAX_SCENE_WORDS = 24

    private fun words(s: String) = s.trim().replace(Regex("\\s+"), " ").split(' ').count { it.isNotBlank() }

    private fun takeWords(s: String, max: Int): String {
        val clean = s.trim().replace(Regex("\\s+"), " ")
        if (max <= 0 || clean.isBlank()) return ""
        val parts = clean.split(' ').filter { it.isNotBlank() }
        return if (parts.size <= max) clean else parts.take(max).joinToString(" ")
    }

    /**
     * Builds the prompt in its fixed order (looks, description, scene, style) while reserving words for the
     * scene and style inside the sanitiser's limit (repair R-05), so a long appearance or description can
     * never push Scene or Style out of the prompt.
     */
    /** Round 4, A4: a fingerprint of the resolved looks a saved picture prompt was built from. */
    fun sourceFor(card: CharacterCard, options: Map<String, OptionFile> = emptyMap(), weekContent: WeekContent = WeekContent.EMPTY): String =
        UpdateSignature.sha256Hex(Facts.publicText(card, "appearance", options, weekContent).trim().toByteArray(Charsets.UTF_8))

    /** True when the visible looks changed since the saved prompt was built; the prompt itself is never overwritten. */
    fun isOutdated(card: CharacterCard, options: Map<String, OptionFile> = emptyMap(), weekContent: WeekContent = WeekContent.EMPTY): Boolean =
        card.imagePrompt.isNotBlank() && card.imagePromptSource.isNotBlank() &&
            card.imagePromptSource != sourceFor(card, options, weekContent)

    fun build(appearance: String, scene: String, description: String = "", style: String = STYLE): String {
        // Keep editable text from being parsed as prompt section boundaries.
        fun section(text: String) = text.replace(Regex("""(Looks|Description|Scene|Style):"""), "$1 ")
            .trim().replace(Regex("\\s+"), " ")
        val looksAll = section(appearance).ifBlank { "An ordinary-looking adult." }
        val whereAll = section(scene).ifBlank { "At home, relaxed." }
        val aboutAll = section(description)
        val fixed = words("A photo of one adult. Looks: ") + words(" Scene: ") + words(" Style: ") +
            words(style.trim()) + if (aboutAll.isNotBlank()) words(" Description: ") else 0
        var budget = (ImageSanitiser.MAX_WORDS - fixed).coerceAtLeast(8)
        val where = takeWords(whereAll, minOf(MAX_SCENE_WORDS, budget / 3))
        budget -= words(where)
        val about = takeWords(aboutAll, minOf(MAX_DESCRIPTION_WORDS, budget * 2 / 5))
        budget -= words(about)
        val looks = takeWords(looksAll, minOf(MAX_APPEARANCE_WORDS, budget))
            .ifBlank { "An ordinary-looking adult." }
        val middle = if (about.isBlank()) "" else " Description: $about"
        return "A photo of one adult. Looks: $looks$middle Scene: $where Style: ${style.trim()}"
    }
}

/** Keeps picture prompts safe to send and unlikely to be refused. Pure, so it can be tested. */
object ImageSanitiser {
    sealed class Outcome {
        data class Ok(val prompt: String) : Outcome()
        data class Refused(val reason: String) : Outcome()
    }

    const val MAX_WORDS = 120

    /** Words that stop a picture outright: the companion is an adult, and pictures stay non-sexual. */
    private val REFUSE = listOf(
        "child", "children", "kid", "kids", "minor", "minors", "teen", "teens", "teenage", "teenager", "underage",
        "schoolgirl", "schoolboy", "school uniform", "little girl", "little boy", "young girl", "young boy", "loli", "shota",
        "baby face", "childlike", "child-like",
        "nude", "naked", "topless", "bottomless", "nsfw", "explicit", "sexual", "sexy", "erotic", "lingerie", "underwear",
        "porn", "fetish", "seductive",
    )

    /** Words removed, with a plain word in their place where one helps. */
    private val REPLACE = mapOf(
        "gun" to "", "guns" to "", "rifle" to "", "pistol" to "", "knife" to "", "knives" to "", "weapon" to "", "weapons" to "",
        "blood" to "", "bloody" to "", "gore" to "", "corpse" to "", "wound" to "", "bikini" to "swimwear",
    )

    /**
     * The first whole number in [age], or null. "29", "29 years", "about 30" all read. A birth year or
     * "born ..." is refused as ambiguous (repair R-04: "born 2012" must never read as 201).
     */
    fun ageOf(age: String): Int? {
        val t = age.trim().lowercase()
        if (t.isEmpty()) return null
        if (Regex("""\bborn\b|\b(?:19|20)\d{2}\b""").containsMatchIn(t)) return null
        return Regex("""(?<!\d)(\d{1,3})(?!\d)""").find(t)?.value?.toIntOrNull()
    }

    /**
     * Checks and cleans [prompt]: refuses when [age] doesn't read as 18 or over, or the prompt asks for anything on
     * the refuse list; removes contact details and names, keeps only visual wording in Looks and Description,
     * applies the replace list and caps length.
     */
    fun clean(prompt: String, age: String, names: List<String> = emptyList()): Outcome {
        val years = ageOf(age)
        if (years == null || years < 18) return Outcome.Refused("Their age needs to read as 18 or over before pictures can be made.")
        val scrubbed = Privacy.scrubContact(prompt.replace(Regex("\\s+"), " ").trim())
        var p = " " + scrubbed + " "
        val lower = p.lowercase()
        REFUSE.firstOrNull { Regex("(?<![a-z])" + Regex.escape(it) + "(?![a-z])").containsMatchIn(lower) }
            ?.let { return Outcome.Refused("The picture asked for something pictures never show.") }
        val sectioned = cleanSections(scrubbed, names)
        p = " $sectioned "
        // Only known names (and names already detected/redacted inside Looks/Description) are replaced here,
        // so fixed scene words like "Main portrait" are never mistaken for a name.
        for (n in names.map { it.trim() }.filter { it.length >= 2 }.distinct().sortedByDescending { it.length }) {
            p = p.replace(Regex("(?i)(?<![\\p{L}])" + Regex.escape(n) + "(?![\\p{L}])"), "the person")
        }
        for ((w, with) in REPLACE) p = p.replace(Regex("(?i)(?<![a-z])" + Regex.escape(w) + "(?![a-z])"), with)
        p = p.replace(Regex("\\s+"), " ").replace(Regex("\\s+([.,;:])"), "$1").trim()
        val words = p.split(' ')
        if (words.size > MAX_WORDS) p = words.take(MAX_WORDS).joinToString(" ")
        return Outcome.Ok(p)
    }

    /**
     * Filters the assembled Looks/Description/Scene sections: Looks and Description keep visual, non-contact
     * clauses only (and are omitted when nothing safe remains); Scene and Style keep only contact-free text.
     * A prompt without these markers (direct units) is returned unchanged here.
     */
    private fun cleanSections(prompt: String, names: List<String>): String {
        val looksAt = prompt.indexOf("Looks:")
        val descAt = prompt.indexOf("Description:")
        val sceneAt = prompt.indexOf("Scene:")
        val styleAt = prompt.indexOf("Style:")
        if (looksAt < 0 || sceneAt < 0 || styleAt < 0) return prompt
        val before = prompt.substring(0, looksAt)
        val looksEnd = listOf(descAt, sceneAt).filter { it > looksAt }.minOrNull() ?: sceneAt
        val looksRaw = prompt.substring(looksAt + "Looks:".length, looksEnd).trim()
        val descRaw = if (descAt in 0 until sceneAt) prompt.substring(descAt + "Description:".length, sceneAt).trim() else ""
        val sceneRaw = prompt.substring(sceneAt + "Scene:".length, styleAt).trim()
        val styleRaw = prompt.substring(styleAt + "Style:".length).trim()
        val looks = Privacy.visualOnly(looksRaw, names).ifBlank { "An ordinary-looking adult." }
        val desc = Privacy.descriptionTraits(Privacy.visualOnly(descRaw, names))
        val scene = Privacy.redactNames(Privacy.scrubContact(sceneRaw), names)
        val style = Privacy.redactNames(Privacy.scrubContact(styleRaw), names)
        return buildString {
            append(before.trim())
            append(" Looks: ").append(looks)
            if (desc.isNotBlank()) append(" Description: ").append(desc)
            append(" Scene: ").append(scene)
            append(" Style: ").append(style)
        }.trim()
    }
}

/** One take of a picture: the bytes from one model, or why there are none. */
class ImageTake(val model: String, val bytes: ByteArray?, val costUsd: Double?, val problem: String? = null)

/** What asking for a picture came to. */
data class ImagePicture(
    val takes: List<ImageTake>,
    /** Set when this picture tripped the hard stop: picture making is now off until he turns it back on. */
    val stopNotice: String? = null,
    /** Set when nothing was tried: off, stopped, refused, or no allowance left. */
    val notTried: String? = null,
) {
    val usable: List<ImageTake> get() = takes.filter { it.bytes != null }
}

/**
 * Makes pictures: the price check before each call, the takes one after another (so a take over the limit stops
 * the next one before it is made), the hard stop and its notice, and the daily allowance.
 */
class ImageMaker(
    private val store: Store,
    private val clock: Clock,
    private val config: () -> ImageGenConfig,
    /** Makes one image and logs it (Router.generateImage). */
    private val generate: suspend (model: String, prompt: String, references: List<String>) -> ImageResult,
    /** OpenRouter's charge for a generation, when the reply didn't carry it. */
    private val generationCost: suspend (String) -> Double?,
    /** The model's listed endpoints, for its listed price per image. */
    private val endpoints: suspend (String) -> List<EndpointInfo>,
) {
    @Serializable
    data class Stop(val at: Long, val model: String, val costUsd: Double?, val limitUsd: Double)

    /** The hard stop, when it is on. */
    fun stop(): Stop? = store.get(KEY_STOP)?.let { runCatching { lenientJson.decodeFromString(Stop.serializer(), it) }.getOrNull() }

    /** Turns picture making back on after a hard stop. Only he does this, from Settings > Pictures. */
    fun resume() = store.put(KEY_STOP, null)

    /** The line for the chat's top bar and Settings > Pictures while the hard stop is on. */
    fun stopNotice(s: Stop? = stop()): String? = s?.let {
        val cost = it.costUsd?.let { c -> "cost $" + money(c) } ?: "had no cost OpenRouter could confirm"
        "Picture making stopped: the last picture $cost, over your $${money(it.limitUsd)} limit."
    }

    /** Today's allowance of pictures it may send unasked: a number from perDayMin to perDayMax, the same all day. */
    fun allowanceToday(): Int {
        val c = config()
        val lo = c.perDayMin.coerceAtLeast(0)
        val hi = c.perDayMax.coerceAtLeast(lo)
        val day = clock.startOfToday()
        return lo + Random(day / 86_400_000L).nextInt(hi - lo + 1)
    }

    fun sentToday(asked: Boolean): Int = store.get(countKey(asked))?.toIntOrNull() ?: 0

    /** Whether it may send a picture of its own now. */
    fun maySendUnasked(): Boolean = config().enabled && stop() == null && sentToday(false) < allowanceToday()

    /** Whether a picture he asks for can be made without checking with him first. */
    fun mayMakeAsked(): Boolean = config().enabled && stop() == null && sentToday(true) < config().askAfterPerDay

    /**
     * Makes one picture as [ImageGenConfig.takes] takes, one model each. [prompt] must already be sanitised.
     * [asked] says whether he asked for it (it then doesn't use up the daily allowance of unasked pictures).
     */
    suspend fun make(prompt: String, references: List<String> = emptyList(), asked: Boolean = false,
                     counted: Boolean = true): ImagePicture {
        val c = config()
        if (!c.enabled) return ImagePicture(emptyList(), notTried = "Picture making is off.")
        stop()?.let { return ImagePicture(emptyList(), notTried = stopNotice(it)) }
        return runTakes(prompt, c.models, references, asked, counted, requireEnabled = true)
    }

    /** Zero-network cached price read for opening/rendering the disclosure card safely. */
    fun cachedPriceUsd(modelId: String): Double? =
        store.get(KEY_PRICE + modelId)?.split('|')?.getOrNull(1)?.toDoubleOrNull()

    /**
     * Live/cached listed price lookup; invoke ONLY after an explicit user tap on
     * "Generate portrait preview" (never while opening or scrolling PresetPickerDialog).
     */
    suspend fun previewPriceUsd(modelId: String): Double? =
        listedPrice(modelId, config())

    /**
     * One-shot opt-in preview for an explicit user tap (e.g. starter preset gallery).
     * Bypasses ONLY global `config().enabled` (never turns on unasked daily chat pictures).
     * Enforces KEY_STOP, listedPrice, maxUsdPerImage (<= $0.05), generationCost, and SpendLedger.
     * Only accepts models configured in `config().models`.
     * [prompt] MUST already have passed ImageSanitiser.clean(...) (18+ floor, no names/contact/NSFW).
     */
    suspend fun makeSinglePreview(
        prompt: String,
        modelIds: List<String> = listOfNotNull(config().models.firstOrNull()),
    ): ImagePicture {
        stop()?.let { return ImagePicture(emptyList(), notTried = stopNotice(it)) }
        val allowed = config().models.toSet()
        val chosen = modelIds.filter { it in allowed }.distinct()
        if (chosen.isEmpty()) return ImagePicture(emptyList(), notTried = "No configured portrait model selected.")
        return runTakes(prompt, chosen, references = emptyList(), asked = true, counted = false, requireEnabled = false)
    }

    private suspend fun runTakes(
        prompt: String,
        models: List<String>,
        references: List<String>,
        asked: Boolean,
        counted: Boolean,
        requireEnabled: Boolean,
    ): ImagePicture {
        val c = config()
        val takes = mutableListOf<ImageTake>()
        for (model in models.filter { it.isNotBlank() }.distinct().take(c.takes.coerceAtLeast(1))) {
            // Switched off, or stopped by another picture, while the last take was being made.
            if (takes.isNotEmpty() && ((requireEnabled && !config().enabled) || stop() != null)) break
            val listed = listedPrice(model, c)
            if (listed == null) { takes += ImageTake(model, null, null, "its price couldn't be checked"); continue }
            if (listed > c.maxUsdPerImage + 1e-9) {
                takes += ImageTake(model, null, null, "it is listed at $" + money(listed) + ", over the limit"); continue
            }
            val r = try {
                generate(model, prompt, references)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: CapReachedException) {
                takes += ImageTake(model, null, null, "today's spending cap is reached"); break
            } catch (e: Exception) {
                takes += ImageTake(model, null, null, e.message ?: "it didn't make a picture"); continue
            }
            val cost = r.costUsd ?: r.generationId?.let { id -> runCatching { generationCost(id) }.getOrNull() }
            takes += ImageTake(model, r.bytes, cost)
            if (cost == null || cost > c.maxUsdPerImage + 1e-9) {
                // Kept, logged, and nothing more is made until he turns it back on.
                val s = Stop(clock.now(), model, cost, c.maxUsdPerImage)
                store.put(KEY_STOP, lenientJson.encodeToString(Stop.serializer(), s))
                if (counted) count(asked, takes)
                return ImagePicture(takes, stopNotice = stopNotice(s))
            }
        }
        if (counted) count(asked, takes)
        return ImagePicture(takes)
    }

    internal fun count(asked: Boolean, takes: List<ImageTake>) {
        if (takes.none { it.bytes != null }) return
        store.put(countKey(asked), (sentToday(asked) + 1).toString())
    }

    private fun countKey(asked: Boolean) = (if (asked) KEY_ASKED else KEY_UNASKED) + clock.startOfToday()

    /** The listed price per image, read at most once per [ImageGenConfig.priceHours]; the last known one if reading fails. */
    private suspend fun listedPrice(model: String, c: ImageGenConfig): Double? {
        val saved = store.get(KEY_PRICE + model)?.split('|')
        val savedAt = saved?.getOrNull(0)?.toLongOrNull()
        val savedPrice = saved?.getOrNull(1)?.toDoubleOrNull()
        if (savedAt != null && savedPrice != null && clock.now() - savedAt < c.priceHours.coerceAtLeast(1) * 3_600_000L) return savedPrice
        val fresh = try {
            // R-08: the endpoint `status` field is undocumented; never infer availability from it. Any listed
            // per-image price counts, and when none can be read the price is unknown (no call).
            endpoints(model).mapNotNull { it.perImageUsd }.minOrNull()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (fresh != null) {
            store.put(KEY_PRICE + model, "${clock.now()}|$fresh")
            return fresh
        }
        return savedPrice
    }

    private fun money(v: Double) = String.format(java.util.Locale.US, "%.2f", v)

    companion object {
        const val KEY_STOP = "image.stop"
        const val KEY_PRICE = "image.price."
        const val KEY_UNASKED = "image.sent."
        const val KEY_ASKED = "image.asked."
    }
}
