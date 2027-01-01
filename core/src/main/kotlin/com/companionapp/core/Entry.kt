package com.companionapp.core

/**
 * One readiness result for Root, First Run and a restored navigation stack (Round 4, A1.1).
 * The order is fixed: an interrupted restore is recovered first, then an unreadable or unsupported
 * saved person, then pending review or a valid saved person, and only then the creation draft.
 */
object Entry {
    /** The installation-local permission for work without the app open (A1.2). Holds the generation it was granted for. */
    const val KEY_BACKGROUND_OPTIN = "install.background_optin"
    /** Set after a committed restore when the restored database holds unresolved provider work (A1.2). */
    const val KEY_REVIEW_PENDING = "startup.review_pending"

    /**
     * The editable topics in the order they are listed. A draft saves its topic by name; [legacyStep] is what
     * older drafts saved instead, and the first topic with that step is the one they open.
     */
    enum class Topic(val legacyStep: Int, val title: String, val example: String) {
        BASICS(FirstRun.STEP_BASICS, "Identity", "Name, Bio, age, gender and pronouns"),
        RELATIONSHIP(FirstRun.STEP_BASICS, "Relationship", "Current bond, conversation style, how you met"),
        LOOKS(FirstRun.STEP_LOOKS, "Appearance", "Height, looks, marks and outfits"),
        LIFE_SO_FAR(FirstRun.STEP_STORY, "Life story", "Their story and formative events"),
        HOME(FirstRun.STEP_STORY, "Homes & city", "City, homes and living arrangements"),
        PERSONALITY(FirstRun.STEP_PERSONALITY, "Personality & traits", "Traits, tags and how they respond"),
        VALUES(FirstRun.STEP_PERSONALITY, "Values", "What matters to them"),
        FRIENDS(FirstRun.STEP_STORY, "Friends", "Friends, groups and linked people"),
        FAMILY(FirstRun.STEP_STORY, "Family", "Family and linked people"),
        INTERESTS(FirstRun.STEP_PERSONALITY, "Interests", "Hobbies, frequency and web lookup"),
        WEEK(FirstRun.STEP_BASICS, "Work & study", "Jobs, courses, caring and projects"),
        HOW_THEY_TEXT(FirstRun.STEP_HOW_TEXT, "How they text", "Voice, pace, limits and feedback"),
        ROUTINE(FirstRun.STEP_HOURS, "Routines & hours", "Sleep, regular hours and exceptions");

        companion object {
            fun of(name: String): Topic? = entries.firstOrNull { it.name == name }
        }
    }

    /** Where the app opens, decided once from the stored state. */
    sealed interface Destination {
        /** A restore record is present: finish recovery before touching the live store. */
        data class Recovery(val reason: String) : Destination
        /** A card is stored but cannot be decoded: Recovery with Retry and Restore, never Create over it. */
        data class Unreadable(val hasKey: Boolean) : Destination
        /** A valid saved person: Chat. A missing key only adds Connect. */
        data class Chat(val hasKey: Boolean) : Destination
        /** A creation draft: resume its last topic directly. */
        data class Draft(val state: FirstRun.State, val topic: Topic) : Destination
        /** No person and no real draft: Welcome, leading with Continue when a real draft exists. */
        data class Welcome(
            val draft: FirstRun.State?,
            val continueTopic: Topic?,
            val corrupt: Boolean,
            val hasKey: Boolean,
        ) : Destination
    }

    fun decide(
        restoreMarker: Boolean,
        hasStoredCard: Boolean,
        cardUnreadable: Boolean,
        draft: FirstRun.DraftReading,
        hasKey: Boolean,
        readiness: Readiness? = null,
    ): Destination = when {
        restoreMarker -> Destination.Recovery("A restore was interrupted. Finishing it first.")
        readiness is Readiness.StoreUnverified -> Destination.Recovery("Recovery must finish before the saved data can be opened.")
        hasStoredCard && cardUnreadable || readiness is Readiness.CorruptCard -> Destination.Unreadable(hasKey)
        readiness is Readiness.MigrationFailed -> Destination.Recovery(readiness.reason)
        readiness is Readiness.UnsupportedVersion -> Destination.Recovery("This save needs a newer version of Companion or a restore.")
        readiness is Readiness.PendingReview -> Destination.Chat(hasKey)
        hasStoredCard -> Destination.Chat(hasKey)
        draft.corrupt -> Destination.Welcome(null, null, corrupt = true, hasKey = hasKey)
        !draft.present || !draft.real -> Destination.Welcome(null, null, corrupt = false, hasKey = hasKey)
        else -> {
            val topic = Creation.topic(draft.state)
            if (topic != null) Destination.Draft(draft.state, topic)
            else Destination.Welcome(draft.state, Topic.BASICS, corrupt = false, hasKey = hasKey)
        }
    }

    fun decideFor(
        store: Store,
        hasKey: Boolean,
        restoreMarker: Boolean,
        hasStoredCard: Boolean,
        cardUnreadable: Boolean,
        readiness: Readiness? = null,
    ): Destination {
        val effective = readiness ?: run {
            val profile = CardMigration.decide(store.get(CompanionEngine.KEY_CHARACTER), store.get(CardMigration.KEY_DATA_VERSION))
            val unsupported = (profile as? CardMigration.ProfileDecision.Unsupported)?.let {
                Readiness.UnsupportedVersion(it.reason, it.marker)
            }
            Readiness.decide(
                restoreBlocked = restoreMarker,
                hasStoredCard = hasStoredCard,
                cardUnreadable = cardUnreadable,
                reviewPending = reviewPending(store),
                unsupported = unsupported,
            )
        }
        return decide(restoreMarker, hasStoredCard, cardUnreadable, FirstRun.readDraft(store), hasKey, effective)
    }

    /** A saved navigation stack belongs to one person and installation generation; anything else is stale. */
    fun stackIsCurrent(savedGeneration: Long?, currentGeneration: Long): Boolean =
        savedGeneration != null && savedGeneration == currentGeneration

    /** A person other than the one the screen was saved for: stale editor routes are dropped. */
    fun stackMatchesPerson(savedPerson: String?, currentPerson: String?): Boolean =
        savedPerson != null && currentPerson != null && savedPerson == currentPerson

    // ---- background permission (A1.2) ----

    /** Work without the app open is allowed only on an opted-in installation with the current generation. */
    fun backgroundAllowed(store: Store, generation: Long): Boolean =
        generation > 0 && store.get(KEY_BACKGROUND_OPTIN) == generation.toString()

    /** An explicit enable from the settings beside their existing controls. */
    fun enableBackground(store: Store, generation: Long) {
        check(generation > 0) { "Unknown installation generation" }
        store.put(KEY_BACKGROUND_OPTIN, generation.toString())
    }

    /** Turns off background work for this installation immediately; survives restarts. */
    fun disableBackground(store: Store) {
        store.put(KEY_BACKGROUND_OPTIN, null)
    }

    /**
     * One-time migration for active users: an installation that already had background work switched on
     * keeps it for its current generation. A fresh installation has nothing to migrate and stays off.
     */
    fun migrateLegacyBackground(store: Store, generation: Long, legacyAllowed: Boolean) {
        if (generation <= 0) return
        if (store.get(KEY_BACKGROUND_OPTIN) == null && legacyAllowed)
            store.put(KEY_BACKGROUND_OPTIN, generation.toString())
    }

    /** After a committed restore: the restored data never carries the previous installation's permission. */
    fun onRestoredInstallation(store: Store) {
        store.put(KEY_BACKGROUND_OPTIN, null)
        store.put(KEY_REVIEW_PENDING, null)
        // Round 4, A7.2/A8.2: a restore keeps the known person/sequence but replaces and disables the grant.
        val old = LinkState.grant(store)
        LinkState.revokeGrant(store)
        LinkState.invalidateGrant(store, old)
        store.put(LinkState.KEY_RESULT, null)
        val idx = store.index()
        val nowRev = 6
        listOf("search_fts", "item_tags", "item_entities", "item_temporal", "shared_urls").forEach { name ->
            idx.saveIndexState(IndexState(indexName = name, schemaRev = nowRev, lastItemId = 0L, dirtyCount = 1, rebuiltAt = 0L))
        }
    }

    /** Marks unresolved provider work found in a restored database for Review pending message. */
    fun markReviewPending(store: Store) = store.put(KEY_REVIEW_PENDING, "1")

    fun reviewPending(store: Store): Boolean = store.get(KEY_REVIEW_PENDING) == "1"

    fun clearReviewPending(store: Store) = store.put(KEY_REVIEW_PENDING, null)
}
