package com.companionapp.core

import kotlinx.serialization.Serializable

/**
 * First run (step 25, flow F1): its steps in order, the state saved so leaving the app comes back to the
 * same step with what was typed, and the card it creates as a current-version card from the start.
 */
object FirstRun {
    const val STEP_WELCOME = 0
    const val STEP_KEY = 1
    const val STEP_BASICS = 2
    const val STEP_LOOKS = 3
    const val STEP_PERSONALITY = 4
    const val STEP_STORY = 5
    const val STEP_HOURS = 6
    const val STEP_HOW_TEXT = 7
    const val STEP_PHONE = 8
    const val CHARACTER_STEPS = 5
    const val KEY = "firstrun.state"
    /** The creation screens a draft can reopen on (B04). */
    const val SCREEN_CHARACTER = "character"
    const val SCREEN_TOPICS = "topics"
    const val SCREEN_TOPIC = "topic"
    const val SCREEN_SEARCH = "search"

    /** Where first run is: its step and the card being built (typed in so far, nothing saved yet). */
    @Serializable
    data class State(
        val step: Int = STEP_WELCOME,
        val card: CharacterCard = CharacterCard(relationship = ""),
        /** Tag effect provenance for this draft, kept beside the card (Round 4, A2.2). */
        val tagLedger: TagLedger = TagLedger(),
        /** The open creation screen; blank in drafts written before B04. */
        val screen: String = "",
        /** The open [Entry.Topic] by name, because several topics share one legacy step. */
        val topic: String = "",
        /** The screen that opened the topic, so Back returns there after a restart too. */
        val returnTo: String = "",
        /** EditorFields ID to refocus. Older drafts and newly opened screens have no target. */
        val field: String = "",
        /** The open topic by name, or [Creation.TOPICS]. Blank in drafts saved when only [step] existed. */
        val topicId: String = "",
        /** Places to return to from a side trip, the nearest last. */
        val trail: List<String> = emptyList(),
        val detail: DetailEdit? = null,
        val searchTopic: String = "",
        val searchReturn: String = "",
    )

    /**
     * Where a draft reopens. On [SCREEN_TOPIC], [topic] is the open one. On [SCREEN_CHARACTER] it is set only
     * when a topic sent the person there for the missing name, so Back and Skip can return to it.
     */
    data class Place(val screen: String, val topic: Entry.Topic?, val returnTo: String)

    fun place(state: State): Place {
        if (state.screen.isBlank() && state.topicId.isNotBlank()) {
            if (Creation.atTopics(state)) return Place(SCREEN_TOPICS, null, "")
            Entry.Topic.of(state.topicId)?.let { open ->
                val from = when (state.trail.lastOrNull()) {
                    Creation.TOPICS -> SCREEN_TOPICS
                    Entry.Topic.BASICS.name -> SCREEN_CHARACTER
                    else -> "guided"
                }
                return if (open == Entry.Topic.BASICS) Place(SCREEN_CHARACTER, null, from)
                    else Place(SCREEN_TOPIC, open, from)
            }
        }
        val topic = Entry.Topic.of(state.topic)
            ?: Entry.Topic.entries.firstOrNull { it.legacyStep == state.step }
        val screen = when {
            state.screen == SCREEN_CHARACTER || state.screen == SCREEN_TOPICS ||
                state.screen == SCREEN_SEARCH -> state.screen
            state.screen == SCREEN_TOPIC && topic != null -> SCREEN_TOPIC
            // Older drafts: the basics step was the first screen; a later step was one of its topics.
            state.step == STEP_BASICS || topic == null -> SCREEN_CHARACTER
            else -> SCREEN_TOPIC
        }
        val pending = screen == SCREEN_CHARACTER && state.screen == SCREEN_CHARACTER && state.topic == topic?.name
        return Place(screen, topic.takeIf { screen == SCREEN_TOPIC || pending }, state.returnTo)
    }

    /** Something was written. Only visiting a screen leaves nothing to resume. */
    fun hasContent(state: State): Boolean = state.detail != null || state.card != State().card

    fun read(store: Store): State = store.get(KEY)
        ?.let { runCatching { lenientJson.decodeFromString(State.serializer(), it) }.getOrNull() } ?: State()

    /** What is actually stored for the creation draft, keeping a corrupt one distinguishable from none. */
    data class DraftReading(
        val state: State,
        val present: Boolean,
        val corrupt: Boolean,
        val real: Boolean,
    )

    fun readDraft(store: Store): DraftReading {
        val raw = store.get(KEY) ?: return DraftReading(State(), present = false, corrupt = false, real = false)
        val parsed = runCatching { lenientJson.decodeFromString(State.serializer(), raw) }.getOrNull()
            ?: return DraftReading(State(), present = true, corrupt = true, real = false)
        return DraftReading(parsed, present = true, corrupt = false, real = isRealDraft(parsed))
    }

    /**
     * A draft is real once something in it was filled in or picked; opening topics alone leaves nothing to
     * resume. Older drafts started with close friend already picked, so that alone doesn't count in them.
     */
    fun isRealDraft(state: State): Boolean {
        if (state.detail != null) return true
        val blank = State().card
        if (state.card == blank) return false
        return state.screen.isNotBlank() || state.topicId.isNotBlank() || state.card != blank.copy(relationshipKind = "close friend")
    }

    fun write(store: Store, state: State) =
        store.put(KEY, lenientJson.encodeToString(State.serializer(), state))

    fun clear(store: Store) = store.put(KEY, null)

    /**
     * Where first run picks up, or null when it is over. A companion that already exists is never built
     * again here, with or without a key: the key only adds Connect to the chat. Without a person, a real
     * draft resumes its own topic and anything else (including a blank old key step) opens Welcome.
     */
    fun resumeStep(saved: State, hasKey: Boolean, hasCharacter: Boolean): Int? = when {
        hasCharacter -> null
        !isRealDraft(saved) -> STEP_WELCOME
        saved.step in STEP_BASICS..STEP_HOW_TEXT -> saved.step
        else -> STEP_BASICS
    }

    /** Which of the five character steps this screen is, 1 to 5; 0 when it isn't one of them. */
    fun characterStepNumber(step: Int): Int =
        if (step in STEP_BASICS..STEP_HOURS) step - STEP_BASICS + 1 else 0

    /** Next waits on The basics until Name is filled in. */
    fun canGoNext(step: Int, card: CharacterCard): Boolean = step != STEP_BASICS || card.name.isNotBlank()

    /** The step after [step], skipping the phone setup when Messages they start is off. */
    fun next(step: Int, outreachOn: Boolean): Int =
        if (step == STEP_HOW_TEXT && !outreachOn) STEP_HOW_TEXT else step + 1

    /** The step before [step], skipping the phone setup when Messages they start is off. */
    fun back(step: Int, outreachOn: Boolean): Int =
        if (step == STEP_PHONE && !outreachOn) STEP_HOW_TEXT else (step - 1).coerceAtLeast(STEP_WELCOME)

    /**
     * Tags picked in first run write their values and the hours they move straight into the draft, the last
     * picked tag winning: a night owl or early bird shifts the seed hours the first routine is drafted from.
     */
    fun pickTags(engine: CompanionEngine, before: CharacterCard, draftWithTags: CharacterCard,
                 added: List<String>, removed: List<String>, ledger: TagLedger = TagLedger()): CharacterCard =
        engine.planTagPick(before, draftWithTags, added, removed, ledger).card

    /** The full tag pick plan (card, provenance ledger, preview lines) for one ordered edit. */
    fun planTags(engine: CompanionEngine, before: CharacterCard, draftWithTags: CharacterCard,
                 added: List<String>, removed: List<String>, ledger: TagLedger = TagLedger()): TagPickPlan =
        engine.planTagPick(before, draftWithTags, added, removed, ledger)

    /**
     * Creates the companion in one store transaction: the card, the current data version (so the one-time
     * data move never runs on a new card made from scratch) and retiring the draft all commit together.
     * A blank name, an answer over its word limit or a refused save ([save] returning false) rolls everything back and leaves the draft
     * byte-for-byte intact. A second call after a commit finds the companion there and saves nothing.
     * Returns true when the companion exists afterwards.
     */
    fun finish(store: Store, save: (CharacterCard) -> Boolean, card: CharacterCard): Boolean {
        if (card.name.trim().isEmpty() || ProfileLimits.over(card) != null) return false
        return try {
            store.transaction {
                if (store.get(CompanionEngine.KEY_CHARACTER) != null) return@transaction
                if (!save(card)) throw SaveRefused()
                store.put(CardMigration.KEY_DATA_VERSION, CardMigration.VERSION.toString())
                // Nothing made here uses the old sleep convention, so a later start must not translate it.
                store.put(LifeEngine.KEY_SLEEP_TRANSLATED, "1")
                clear(store)
            }
            true
        } catch (_: SaveRefused) {
            false
        }
    }

    private class SaveRefused : Exception()
}
