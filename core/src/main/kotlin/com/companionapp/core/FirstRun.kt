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
    )

    fun read(store: Store): State = store.get(KEY)
        ?.let { runCatching { lenientJson.decodeFromString(State.serializer(), it) }.getOrNull() } ?: State()

    fun write(store: Store, state: State) =
        store.put(KEY, lenientJson.encodeToString(State.serializer(), state))

    fun clear(store: Store) = store.put(KEY, null)

    /**
     * Where first run picks up, or null when it is over. A companion that already exists is never built
     * again here: with the key missing (a restore on a new phone, say) only the key step is asked, and once
     * a key is saved first run ends, so a new card can't overwrite the existing one. The phone step is the
     * one step that still runs after the companion is saved.
     */
    fun resumeStep(saved: State, hasKey: Boolean, hasCharacter: Boolean): Int? = when {
        hasCharacter && hasKey -> if (saved.step == STEP_PHONE) STEP_PHONE else null
        hasCharacter -> STEP_KEY
        hasKey && saved.step <= STEP_KEY -> STEP_BASICS
        else -> saved.step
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
                 added: List<String>, removed: List<String>): CharacterCard =
        engine.planTagPick(before, draftWithTags, added, removed).card

    /**
     * Creates the companion: the current data version is written first, so the one-time data move never
     * runs on a new card made from scratch, and first run's saved state goes.
     */
    fun finish(store: Store, save: (CharacterCard) -> Unit, card: CharacterCard) {
        store.put(CardMigration.KEY_DATA_VERSION, CardMigration.VERSION.toString())
        save(card)
        clear(store)
    }
}
