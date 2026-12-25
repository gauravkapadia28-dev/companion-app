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

    /** Where first run is: its step and the card being built (typed in so far, nothing saved yet). */
    @Serializable
    data class State(
        val step: Int = STEP_WELCOME,
        val card: CharacterCard = CharacterCard(relationship = "", relationshipKind = "close friend"),
        /** Tag effect provenance for this draft, kept beside the card (Round 4, A2.2). */
        val tagLedger: TagLedger = TagLedger(),
    )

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
     * A draft is real when it has a character step or typed text. An old blank key step (step 0 or 1 with
     * nothing typed) is recognized separately so Welcome does not offer Continue for it.
     */
    fun isRealDraft(state: State): Boolean {
        if (state.step in STEP_BASICS..STEP_PHONE) return true
        return state.card != State().card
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
     * A blank name or a refused save ([save] returning false) rolls everything back and leaves the draft
     * byte-for-byte intact. Returns true only when the commit succeeded.
     */
    fun finish(store: Store, save: (CharacterCard) -> Boolean, card: CharacterCard): Boolean {
        if (card.name.trim().isEmpty()) return false
        return try {
            store.transaction {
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
