package com.companionapp.debug

import android.os.Build
import com.companionapp.CompanionApp
import com.companionapp.core.CardMigration
import com.companionapp.core.CharacterCard
import com.companionapp.core.FirstRun
import com.companionapp.core.LinkState
import com.companionapp.core.Message
import com.companionapp.core.Role
import com.companionapp.core.SupplementalDetail
import com.companionapp.core.ComposerState

/** Only seed a blank disposable emulator. Never clear or replace existing user data. */
internal object B041Fixtures {
    const val STATE = "debug.b041.fixture"
    const val COUNT = "debug.b041.count"
    const val QUOTE = "debug.b041.quote"

    fun seed(app: CompanionApp, fixture: String, count: Int) {
        require(Build.HARDWARE in setOf("ranchu", "goldfish"))
        require(fixture == "creation" || fixture == "editing")
        require(count == 0 || count == 150)
        check(app.initialized && app.readiness().allowsWork && app.roles.savedKeys().isEmpty())
        val ids = app.behaviour.options.getValue("interests").options.take(count).map { it.id }
        check(ids.distinct().size == count)
        val card = CharacterCard(
            name = if (fixture == "editing") "Mina" else "",
            biography = "I grew up by the sea.",
            relationshipKind = "close friend",
            picks = if (count == 0) emptyMap() else mapOf("interests" to ids),
            additionalDetails = mapOf("interests" to listOf(
                SupplementalDetail(id = "b041_pressed_leaf", text = "Pressed leaf")
            )),
        )
        val store = app.store
        store.transaction {
            check(store.get(STATE) == null && store.get("character") == null)
            check(store.get(FirstRun.KEY) == null && store.get(ComposerState.KEY_DRAFT) == null)
            check(store.recentMessages(1).isEmpty())
            if (fixture == "creation") {
                FirstRun.write(store, FirstRun.State(step = FirstRun.STEP_BASICS, card = card))
            } else {
                check(app.engine.saveCharacter(card))
                LinkState.ensurePerson(store)
                store.put(CardMigration.KEY_DATA_VERSION, CardMigration.VERSION.toString())
                val id = store.addMessage(Message(role = Role.COMPANION,
                    text = "Fictional quoted reply", createdAt = app.clock.now() - 60_000))
                store.put(QUOTE, id.toString())
                store.put(ComposerState.KEY_DRAFT, "Unsent quote draft")
            }
            store.put(STATE, fixture)
            store.put(COUNT, count.toString())
        }
    }
}
