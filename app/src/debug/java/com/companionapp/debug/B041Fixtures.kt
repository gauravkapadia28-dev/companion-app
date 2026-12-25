package com.companionapp.debug

import com.companionapp.CompanionApp
import com.companionapp.core.CharacterCard
import com.companionapp.core.Message
import com.companionapp.core.Role
import com.companionapp.core.lenientJson
import kotlinx.serialization.encodeToString
import java.util.UUID

/**
 * B04.1 debug-only fixture seeding. Debug builds only; absent from release.
 * All data is fictional. Emulator-only use.
 */
object B041Fixtures {

    /**
     * Clear all app data for a clean creation-state fixture.
     * Leaves no active character; FirstRun Welcome will show.
     */
    fun resetCreation(app: CompanionApp) {
        app.store.put("character", null)
        app.store.put("firstrun.state", null)
        app.store.put("companionlink.person", null)
        app.store.put("character.unreadable_notice", null)
        app.store.put(com.companionapp.core.CardMigration.KEY_DATA_VERSION, null)
        // Delete all messages.
        app.store.transaction {
            runCatching {
                app.store.recentMessages(Int.MAX_VALUE).forEach { m ->
                    app.store.deleteMessage(m.id, app.clock.now())
                }
            }
        }
    }

    /**
     * Seed a fictional active Mina character with Chat for the editing state.
     * Preloads Mina with the given number of interest picks and a fictional quoted reply.
     */
    fun seedEditing(app: CompanionApp, pickCount: Int = 150, withQuote: Boolean = true) {
        resetCreation(app)

        // Load real interest option IDs from the behaviour catalogue.
        val allInterestIds = app.behaviour.options["interests"]?.options?.map { it.id }.orEmpty()
        val picks = if (pickCount > 0 && allInterestIds.isNotEmpty()) {
            mapOf("interests" to allInterestIds.take(pickCount))
        } else {
            emptyMap()
        }

        val mina = CharacterCard(
            name = "Mina",
            biography = "",  // unnamed Bio
            picks = picks,
            relationship = "close friend",
            relationshipKind = "close friend",
        )

        // Save the character through the engine so all side effects run.
        app.engine.saveCharacter(mina)

        // Set the person link so the app recognizes an active character.
        val personId = UUID.randomUUID().toString()
        app.store.put("companionlink.person", personId)

        // Seed the fictional quoted reply message from Mina.
        if (withQuote) {
            val now = app.clock.now()
            val msg = Message(
                role = Role.COMPANION,
                text = "Fictional quoted reply",
                createdAt = now - 60_000,
                deliverAt = now - 60_000,
            )
            app.store.addMessage(msg)
        }

        // Set the data version marker so the card is recognized as current.
        app.store.put(com.companionapp.core.CardMigration.KEY_DATA_VERSION,
            com.companionapp.core.CardMigration.VERSION.toString())
    }

    /**
     * Seed a first-run draft for the creation state (no active character).
     * Preloads the draft with Mina's name, unnamed Bio, and the given pick count.
     */
    fun seedCreationDraft(app: CompanionApp, pickCount: Int = 150) {
        resetCreation(app)

        val allInterestIds = app.behaviour.options["interests"]?.options?.map { it.id }.orEmpty()
        val picks = if (pickCount > 0 && allInterestIds.isNotEmpty()) {
            mapOf("interests" to allInterestIds.take(pickCount))
        } else {
            emptyMap()
        }

        val draftCard = CharacterCard(
            name = "Mina",
            biography = "",
            picks = picks,
            relationship = "",
            relationshipKind = "close friend",
        )

        val draftState = com.companionapp.core.FirstRun.State(
            step = com.companionapp.core.FirstRun.STEP_BASICS,
            card = draftCard,
        )

        val json = lenientJson.encodeToString(
            com.companionapp.core.FirstRun.State.serializer(), draftState)
        app.store.put("firstrun.state", json)
    }

    /** Add "Pressed leaf" as a custom additional detail to a card. */
    fun addPressedLeaf(app: CompanionApp) {
        val card = app.engine.character()
        if (card.name.isBlank()) return
        // Use the SupplementalDetails mechanism for custom entries.
        // For the comparison, we add it as an additional detail under "interests".
        val updated = card.copy(
            additionalDetails = card.additionalDetails + (
                "interests" to (card.additionalDetails["interests"].orEmpty() + 
                    com.companionapp.core.SupplementalDetail(
                        id = "b041_pressed_leaf",
                        text = "Pressed leaf",
                    ))
            )
        )
        app.engine.saveCharacter(updated)
    }
}
