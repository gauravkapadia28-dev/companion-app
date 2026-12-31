package com.companionapp.debug

import android.graphics.Bitmap
import android.os.Build
import com.companionapp.Images
import com.companionapp.core.ChatDraft
import com.companionapp.core.CastMember
import com.companionapp.core.LinkKind
import com.companionapp.core.ProfileLink
import com.companionapp.core.ProfileEntry
import com.companionapp.core.ProfileField
import java.io.ByteArrayOutputStream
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
        require(fixture in setOf("creation", "editing", "composer", "search"))
        require(count == 0 || count == 150)
        check(app.initialized && app.readiness().allowsWork && app.roles.savedKeys().isEmpty())
        val ids = app.behaviour.options.getValue("interests").options.take(count).map { it.id }
        check(ids.distinct().size == count)
        val card = CharacterCard(
            name = if (fixture == "creation") "" else "Mina",
            biography = "I grew up by the sea.",
            relationshipKind = "close friend",
            profileFields = if (fixture == "search") listOf(
                ProfileField("east", "Shelf"), ProfileField("west", "Shelf")
            ) else emptyList(),
            profileEntries = if (fixture == "search") List(36) { index ->
                ProfileEntry("book$index", "Lantern $index", fieldId = "east", tags = listOf("amber"),
                    links = listOf(ProfileLink(LinkKind.PERSON, "reader")))
            }.toMutableList().apply {
                for (id in listOf("Slate", "Copper")) add(9,
                    ProfileEntry("twin$id", "Lantern pair", fieldId = "east", note = id, tags = listOf("amber"),
                        links = listOf(ProfileLink(LinkKind.PERSON, "reader"))))
                add(0, ProfileEntry("other", "Lantern distractor", fieldId = "west", tags = listOf("amber")))
            } else emptyList(),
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
                if (fixture == "search") app.engine.life.records.saveCast(CastMember("reader", "Leela"))
                LinkState.ensurePerson(store)
                store.put(CardMigration.KEY_DATA_VERSION, CardMigration.VERSION.toString())
                val id = store.addMessage(Message(role = Role.COMPANION,
                    text = "Fictional quoted reply", createdAt = app.clock.now() - 60_000))
                store.put(QUOTE, id.toString())
                if (fixture == "composer") {
                    val photo = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
                    photo.eraseColor(android.graphics.Color.BLUE)
                    val bytes = ByteArrayOutputStream()
                    check(photo.compress(Bitmap.CompressFormat.JPEG, 90, bytes))
                    val path = checkNotNull(Images.saveGenerated(app, bytes.toByteArray(), "fixture_"))
                    ChatDraft.write(store, ChatDraft("Unsent quote draft", photoPath = path, quotedId = id))
                } else {
                    store.put(ComposerState.KEY_DRAFT, "Unsent quote draft")
                }
            }
            store.put(STATE, fixture)
            store.put(COUNT, count.toString())
        }
    }
}
