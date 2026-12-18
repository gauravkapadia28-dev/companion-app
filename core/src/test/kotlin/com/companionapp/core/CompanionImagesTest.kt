package com.companionapp.core

import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CompanionImagesTest {
    private fun engine(
        client: OpenRouterClient = FakeClient { _, _ -> "ok" },
        store: Store = InMemoryStore(),
        clock: Clock = FixedClock(0),
    ): CompanionEngine {
        val b = repoBehaviour()
        val settings = UserSettings()
        return CompanionEngine(store, Router(client, store, { b }, { settings }, clock), { b }, { settings }, clock)
    }

    @Test fun stopsAtTenWithoutStoringTheExtraImage() {
        val e = engine()
        val images = e.companionImages
        repeat(10) { assertNotNull(images.add("companion_$it.jpg")) }
        val records = e.store.records(CompanionImages.K_IMAGE)
        val nextId = e.store.get("companionimage.next_id")
        assertNull(images.add("companion_extra.jpg"))
        assertEquals(10, records.size)
        assertEquals(records.toMap(), e.store.records(CompanionImages.K_IMAGE).toMap())
        assertEquals(nextId, e.store.get("companionimage.next_id"))
    }

    @Test fun exactlyOneMainAndRemovingItPromotesTheOldest() {
        val clock = FixedClock(0)
        val images = engine(clock = clock).companionImages
        val first = assertNotNull(images.add("companion_first.jpg"))
        clock.advance(1)
        val second = assertNotNull(images.add("companion_second.jpg"))
        clock.advance(1)
        assertNotNull(images.add("companion_third.jpg"))

        fun mainId() = images.all().single { it.isMain }.id
        assertEquals(first.id, mainId())
        images.setMain(second.id)
        assertEquals(second.id, mainId())
        assertEquals(second.id, images.current()?.id)
        images.remove(second.id)
        assertEquals(first.id, mainId())
        assertEquals(first.id, images.current()?.id)
    }

    @Test fun dailyCycleIsStableAndResumesAfterAManualPick() {
        val clock = FixedClock(0)
        val day = LocalDate.of(2026, 12, 14)
        val morning = clock.at(day, LocalTime.of(9, 0))
        val afternoon = clock.at(day, LocalTime.of(16, 0))
        val tomorrow = clock.at(day.plusDays(1), LocalTime.of(9, 0))
        val e = engine(clock = clock)
        val images = e.companionImages
        assertNull(images.current())
        repeat(3) { assertNotNull(images.add("companion_$it.jpg")) }
        images.cycle = AvatarCycle.DAILY
        val first = assertNotNull(images.current(morning))
        assertEquals(first, images.current(afternoon))
        assertNotEquals(first, images.current(tomorrow))

        val reopened = engine(store = e.store, clock = clock).companionImages
        assertEquals(images.current(tomorrow), reopened.current(tomorrow))
        val order = images.all().shuffled(Random(morning))
        val picked = order.first { it.id != first.id }
        images.setMain(picked.id, morning)
        assertEquals(picked.id, reopened.current(afternoon)?.id)
        assertEquals(order[(order.indexOf(picked) + 1) % order.size].id, reopened.current(tomorrow)?.id)
        images.cycle = AvatarCycle.OFF
        assertEquals(picked.id, reopened.current(tomorrow)?.id)
    }

    @Test fun weeklyCycleHoldsForSevenLocalDays() {
        val clock = FixedClock(0)
        val images = engine(clock = clock).companionImages
        repeat(2) { assertNotNull(images.add("companion_$it.jpg")) }
        images.cycle = AvatarCycle.WEEKLY
        val weekStart = LocalDate.ofEpochDay(7L * 3000)
        fun at(offset: Long) = clock.at(weekStart.plusDays(offset), LocalTime.NOON)
        val first = assertNotNull(images.current(at(0)))
        for (day in 1L..6L) assertEquals(first, images.current(at(day)))
        assertNotEquals(first, images.current(at(7)))
    }

    @Test fun describeSendsOnlyThePictureAndTheUnfilledInstructions() = runTest {
        val client = FakeClient { _, _ -> "  \"Short dark hair.\"  " }
        val e = engine(client)
        val card = CharacterCard(name = "UniqueName", personality = "UniquePersonality", profileText = "UniqueProfile")
        val chat = "UniqueChatBubble"
        e.saveCharacter(card)
        e.store.addMessage(Message(role = Role.USER, text = chat, createdAt = e.clock.now()))
        val image = assertNotNull(e.companionImages.add("companion_photo.jpg"))
        e.imageBytes = { path -> if (path == image.path) byteArrayOf(1, 2, 3) else null }

        assertEquals("Short dark hair.", e.companionImages.describe(image.id))
        assertEquals("Short dark hair.", e.companionImages.all().single().description)
        assertEquals("companion_image_read", e.store.recentCosts(10).single().job)
        val messages = client.calls.single().second
        assertEquals(listOf("system", "user"), messages.map { it.role })
        assertEquals(e.behaviour().prompt("companion_image_read_system"), messages.first().content)
        assertEquals("Describe this image.", messages.last().content)
        assertEquals("data:image/jpeg;base64,AQID", messages.last().imageDataUrl)
        for (message in messages) {
            for (privateText in listOf(card.name, card.personality, card.profileText, chat)) {
                assertFalse(privateText in message.content)
            }
        }
    }

    @Test fun promptUsesTheDescriptionsAndOnlyTheAllowedCardFields() = runTest {
        val client = FakeClient { _, _ -> "  ```text\nDark hair, round glasses.\n```  " }
        val e = engine(client)
        e.saveCharacter(CharacterCard(name = "UniqueName", age = "29", pronouns = "they/them", personality = "UniquePersonality"))
        val images = e.companionImages
        val first = assertNotNull(images.add("companion_first.jpg"))
        val second = assertNotNull(images.add("companion_second.jpg"))
        images.setDescription(first.id, "  ")
        assertNull(images.buildPrompt())
        assertTrue(client.calls.isEmpty())

        images.setDescription(first.id, "Dark hair.")
        images.setDescription(second.id, "Round glasses.")
        assertEquals("Dark hair, round glasses.", images.buildPrompt())
        assertEquals("image_prompt", e.store.recentCosts(10).single().job)
        val user = client.calls.single().second.last().content
        assertEquals("HOW THEY LOOK\nAn ordinary-looking adult.\nStart from HOW THEY LOOK; use the descriptions only for what they agree on.\n" +
            "IMAGE DESCRIPTIONS\n1. Dark hair.\n2. Round glasses.\nAge: 29\nPronouns: they/them", user)
    }

    @Test fun removeAndDeleteAllDeleteFilesAndRecords() {
        val e = engine()
        val deleted = mutableListOf<String>()
        e.deleteImageFile = { deleted += it }
        val images = e.companionImages
        val first = assertNotNull(images.add("companion_first.jpg"))
        val second = assertNotNull(images.add("companion_second.jpg"))
        val third = assertNotNull(images.add("companion_third.jpg"))
        images.cycle = AvatarCycle.DAILY
        images.setMain(first.id)
        assertNotNull(images.current())

        images.remove(first.id)
        assertEquals(listOf(first.path), deleted)
        assertEquals(listOf(second.id, third.id), images.all().map { it.id })
        images.deleteAll()
        assertEquals(listOf(first.path, second.path, third.path), deleted)
        assertTrue(e.store.records(CompanionImages.K_IMAGE).isEmpty())
        for (key in listOf("next_id", "pick", "seed", "cycle")) assertNull(e.store.get("companionimage.$key"))
        assertEquals(AvatarCycle.OFF, images.cycle)
    }

    @Test fun failedFileDeletionLeavesTheImageAvailableForRetry() {
        val e = engine()
        val images = e.companionImages
        val image = assertNotNull(images.add("companion_first.jpg"))
        e.deleteImageFile = { error("Couldn't delete file") }

        assertFailsWith<IllegalStateException> { images.remove(image.id) }
        assertEquals(listOf(image), images.all())
        assertEquals(image, images.current())

        val deleted = mutableListOf<String>()
        e.deleteImageFile = { deleted += it }
        images.remove(image.id)
        assertEquals(listOf(image.path), deleted)
        assertTrue(images.all().isEmpty())
    }

    @Test fun removingAPictureClearsAnyChatLinkToIt() {
        val e = engine()
        val deleted = mutableListOf<String>()
        e.deleteImageFile = { deleted += it }
        val images = e.companionImages
        val first = assertNotNull(images.add("companion_first.jpg"))
        // What PictureMoments.keep writes when this file is kept from the chat.
        PictureTakes.saveKept(e.store, "chat_1", first.path)
        images.remove(first.id)
        assertEquals(listOf(first.path), deleted)
        assertNull(PictureTakes.kept(e.store, "chat_1"), "deleting either side leaves nothing dangling")

        val second = assertNotNull(images.add("companion_second.jpg"))
        PictureTakes.saveKept(e.store, "chat_2", second.path)
        val held = assertNotNull(images.holdRemove(second.id))
        images.commitRemove(held)
        assertEquals(listOf(first.path, second.path), deleted)
        assertNull(PictureTakes.kept(e.store, "chat_2"))
    }

    @Test fun imagePromptRoundTripsInTheCard() {
        val e = engine()
        val card = CharacterCard(name = "Riya", imagePrompt = "Dark hair, round glasses.")
        e.saveCharacter(card)
        assertEquals(card, e.character())
        assertEquals(card, CardExport.fromV2(CardExport.toV2(card)))
    }

    @Test fun aHeldPictureCanBePutBackAndItsFileGoesOnlyAfterTheHold() {
        val clock = FixedClock(0)
        val e = engine(clock = clock)
        val images = e.companionImages
        val first = assertNotNull(images.add("companion_first.jpg"))
        clock.advance(1)
        val second = assertNotNull(images.add("companion_second.jpg"))
        images.setMain(second.id)
        val deleted = mutableListOf<String>()
        e.deleteImageFile = { deleted += it }

        // Hold the main picture: it leaves the list, the other becomes main, the file stays for now.
        val held = assertNotNull(images.holdRemove(second.id))
        assertEquals(listOf(first.id), images.all().map { it.id })
        assertEquals(first.id, images.all().single { it.isMain }.id)
        assertTrue(deleted.isEmpty(), "the file stays while Undo is possible")

        // Undo puts it back as it was.
        images.restore(held)
        assertEquals(setOf(first.id, second.id), images.all().map { it.id }.toSet())
        assertEquals(second.id, images.all().single { it.isMain }.id)
        images.commitRemove(held)
        assertTrue(deleted.isEmpty(), "a picture that was put back is never deleted")

        // Held again, no Undo: the commit deletes the file.
        val again = assertNotNull(images.holdRemove(second.id))
        images.commitRemove(again)
        assertEquals(listOf(held.path), deleted)
        assertEquals(listOf(first.id), images.all().map { it.id })
    }
}
