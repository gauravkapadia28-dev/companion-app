package com.companionapp.core

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import java.util.Base64
import kotlin.random.Random

@Serializable
data class CompanionImage(
    val id: String,
    val path: String,
    val addedAt: Long,
    val description: String = "",
    val isMain: Boolean = false,
)

enum class AvatarCycle { OFF, DAILY, WEEKLY }

class CompanionImages(private val engine: CompanionEngine) {
    private val store get() = engine.store

    private fun decode(json: String): CompanionImage? =
        runCatching { lenientJson.decodeFromString(CompanionImage.serializer(), json) }.getOrNull()

    private fun get(id: String): CompanionImage? = store.record(K_IMAGE, id)?.let { decode(it) }

    private fun save(image: CompanionImage) =
        store.putRecord(K_IMAGE, image.id, lenientJson.encodeToString(CompanionImage.serializer(), image))

    @Synchronized
    fun all(): List<CompanionImage> =
        store.records(K_IMAGE).mapNotNull { decode(it.second) }
            .sortedWith(compareBy<CompanionImage> { it.addedAt }.thenBy { it.id })

    @Synchronized
    fun add(path: String): CompanionImage? {
        val rows = store.records(K_IMAGE)
        if (rows.size >= MAX) return null
        val n = store.get(KEY_NEXT_ID)?.toLongOrNull() ?: 1L
        store.put(KEY_NEXT_ID, (n + 1).toString())
        return CompanionImage("ci$n", path, engine.clock.now(), isMain = rows.isEmpty()).also { save(it) }
    }

    @Synchronized
    fun remove(id: String) {
        val image = get(id) ?: return
        engine.deleteImageFile(image.path)
        PictureTakes.clearKeptByPath(store, image.path)
        store.putRecord(K_IMAGE, id, null)
        if (image.isMain) all().firstOrNull()?.let { save(it.copy(isMain = true)) }
        if (store.get(KEY_PICK)?.substringBefore('|') == id) store.put(KEY_PICK, null)
    }

    /**
     * Takes a picture off the list but keeps its file for now, so Undo can put it back: [restore] puts it
     * back as it was, and [commitRemove] deletes the file once the Undo time has run out.
     */
    @Synchronized
    fun holdRemove(id: String): CompanionImage? {
        val image = get(id) ?: return null
        store.putRecord(K_IMAGE, id, null)
        if (image.isMain) all().firstOrNull()?.let { save(it.copy(isMain = true)) }
        if (store.get(KEY_PICK)?.substringBefore('|') == id) store.put(KEY_PICK, null)
        return image
    }

    /** Puts back a picture held by [holdRemove], as it was. */
    @Synchronized
    fun restore(image: CompanionImage) {
        if (get(image.id) != null) return
        if (image.isMain) all().filter { it.isMain }.forEach { save(it.copy(isMain = false)) }
        save(image)
    }

    /** Deletes the file of a picture held by [holdRemove], once its Undo time has run out (never one put back). */
    @Synchronized
    fun commitRemove(image: CompanionImage) {
        if (get(image.id) != null) return
        engine.deleteImageFile(image.path)
        PictureTakes.clearKeptByPath(store, image.path)
    }

    @Synchronized
    fun setMain(id: String, now: Long = engine.clock.now()) {
        val images = all()
        if (images.none { it.id == id }) return
        for (image in images) {
            val main = image.id == id
            if (image.isMain != main) save(image.copy(isMain = main))
        }
        store.put(KEY_PICK, "$id|${period(now, cycle)}")
    }

    var cycle: AvatarCycle
        get() = AvatarCycle.entries.firstOrNull { it.name == store.get(KEY_CYCLE) } ?: AvatarCycle.OFF
        @Synchronized set(value) {
            if (value != cycle) {
                // The old anchor is measured in the previous mode's periods.
                store.put(KEY_PICK, null)
            }
            store.put(KEY_CYCLE, value.name)
        }

    @Synchronized
    fun setDescription(id: String, text: String) {
        get(id)?.let { save(it.copy(description = text)) }
    }

    private fun period(now: Long, mode: AvatarCycle): Long {
        val day = engine.life.dateOf(now).toEpochDay()
        return if (mode == AvatarCycle.WEEKLY) Math.floorDiv(day, 7L) else day
    }

    @Synchronized
    fun current(now: Long = engine.clock.now()): CompanionImage? {
        val images = all()
        if (images.isEmpty()) return null
        val mode = cycle
        if (mode == AvatarCycle.OFF) return images.firstOrNull { it.isMain }

        val p = period(now, mode)
        val seed = store.get(KEY_SEED)?.toLongOrNull() ?: now.also { store.put(KEY_SEED, it.toString()) }
        val order = images.shuffled(Random(seed))
        val pick = store.get(KEY_PICK).orEmpty().split('|', limit = 2)
        val pickedIndex = order.indexOfFirst { it.id == pick[0] }
        val p0 = pick.getOrNull(1)?.toLongOrNull()
        val index = if (pickedIndex >= 0 && p0 != null) pickedIndex + (p - p0) else p
        return order[index.mod(order.size.toLong()).toInt()]
    }

    @Synchronized
    fun deleteAll() {
        for ((id, json) in store.records(K_IMAGE)) {
            store.putRecord(K_IMAGE, id, null)
            decode(json)?.let {
                engine.deleteImageFile(it.path)
                PictureTakes.clearKeptByPath(store, it.path)
            }
        }
        store.deleteKvPrefix(PREFIX)
    }

    suspend fun describe(id: String): String? {
        return try {
            val image = get(id) ?: return null
            val bytes = engine.imageBytes(image.path) ?: return null
            val url = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(bytes)
            val system = engine.behaviour().prompt("companion_image_read_system")
            val result = engine.router.call("companion_image_read", listOf(
                ChatMessage("system", system),
                ChatMessage("user", "Describe this image.", imageDataUrl = url),
            ))
            // Round 4, A-D3: a late image callback from before a restore boundary never writes to the new store.
            if (!engine.generationIsCurrent()) return null
            val text = result.text.trim().removeSurrounding("\"").take(600).trim().ifBlank { return null }
            synchronized(this) {
                if (!engine.generationIsCurrent()) return null
                val latest = get(id)
                // The record may have been removed while the model was working.
                if (latest == null || latest.path != image.path || latest.addedAt != image.addedAt) return null
                setDescription(id, text)
            }
            text
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoProviderException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun buildPrompt(): String? {
        return try {
            val descriptions = all().map { it.description.trim() }.filter { it.isNotBlank() }
            if (descriptions.isEmpty()) return null
            val card = engine.character()
            val user = buildString {
                appendLine("HOW THEY LOOK")
                appendLine(AppearanceSheet.line(card, engine.behaviour().options,
                    runCatching { ConflictLedger.read(engine.store) }.getOrDefault(emptySet())))
                appendLine("Start from HOW THEY LOOK; use the descriptions only for what they agree on.")
                appendLine("IMAGE DESCRIPTIONS")
                descriptions.forEachIndexed { i, text -> appendLine("${i + 1}. $text") }
                if (card.age.isNotBlank()) appendLine("Age: ${card.age.trim().lines().joinToString(" ")}")
                if (card.pronouns.isNotBlank()) appendLine("Pronouns: ${card.pronouns.trim().lines().joinToString(" ")}")
            }.trimEnd()
            val system = engine.behaviour().prompt("image_prompt_system")
            val result = engine.router.call("image_prompt", listOf(ChatMessage("system", system), ChatMessage("user", user)))
            val text = result.text.trim()
            val unfenced = if (text.startsWith("```") && text.endsWith("```")) {
                val body = text.removePrefix("```").removeSuffix("```")
                if ('\n' in body) body.substringAfter('\n') else body
            } else text
            unfenced.trim().ifBlank { null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoProviderException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val K_IMAGE = "companion_image"
        const val MAX = 10
        private const val PREFIX = "companionimage."
        private const val KEY_NEXT_ID = "${PREFIX}next_id"
        private const val KEY_PICK = "${PREFIX}pick"
        private const val KEY_CYCLE = "${PREFIX}cycle"
        private const val KEY_SEED = "${PREFIX}seed"
    }
}
