package com.companionapp.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.random.Random

@Serializable
data class ReadResult(
    val wants: String = "",
    val mood: String = "",
    val tone: String = "normal",
    val situation: String = "other",
    val matters: Int = 1,
    val topics: List<String> = emptyList(),
    val query: String = "",
    val needsReply: Boolean = true,
    val sincereAiQuestion: Boolean = false,
    /** They are asking for a picture or a selfie of them, or to see them right now (round 2, step B8). */
    val picture: Boolean = false,
    val crisis: Boolean = false,
    /** A promise, a dated plan or a correction worth remembering at once rather than after the chat goes quiet. */
    val captureNow: Boolean = false,
    /** 0 none, 1 mildly put out, 2 really hurt; only for a cause in their message. */
    val friction: Int = 0,
    val frictionCause: String = "",
    /** They acknowledged or made up for something that had hurt. */
    val repair: Boolean = false,
    /** "full" | "partial" | "none": how well they repaired something that had hurt. */
    val repairQuality: String = "none",
    val note: String = "",
    val newLoops: List<NewLoop> = emptyList(),
    val loopUpdates: List<LoopUpdate> = emptyList(),
    val eventNews: String = "",
    val reminders: List<ReminderAsk> = emptyList(),
    /** Genuine emotional shifts caused by their message, from the read step. */
    val companionSignals: List<EmotionSignal> = emptyList(),
    val exactQuoteRequest: Boolean = false,
    val historicalQuery: Boolean = false,
)

@Serializable
data class NewLoop(
    val what: String,
    val kind: String = "event",
    val `when`: String = "",
    val importance: Int = 3,
)

@Serializable
data class LoopUpdate(
    val ref: String,
    val state: String,
    val newWhen: String = "",
    val outcome: String = "",
)

data class ComposeResult(
    val move: String,
    val bubbles: List<String>,
    val reaction: String?,
    /** The #n of the message it is answering, when that isn't the newest one. */
    val replyTo: Int? = null,
    /** The #n of the message it reacts to, and the emoji. */
    val react: Pair<Int, String>? = null,
    /** It told the story of a shaping event it had never told before. */
    val toldStory: Boolean = false,
)

sealed class ExchangeOutcome {
    data object Nothing : ExchangeOutcome()
    data class NotYet(val dueAt: Long) : ExchangeOutcome()
    /** [lastDeliverAt] is when its last bubble lands; [nextDueAt] is a follow-up it has planned. */
    data class Replied(val messages: List<Message>, val lastDeliverAt: Long, val nextDueAt: Long?) : ExchangeOutcome()
    /** [byBehaviour] is a failure the prompts or settings could cause (not the network, a key or the cap); repeated ones roll a behaviour release back. */
    data class Failed(
        val error: String, val nextDueAt: Long?, val byBehaviour: Boolean = false,
        /** Today's spending cap refused the call. */
        val capped: Boolean = false,
        /** A retry's new answer is written and only saving it failed: retrying again saves it without another call. */
        val answerReady: Boolean = false,
    ) : ExchangeOutcome()
    /** A retry replaced nothing, because something changed while the new answer was being written. */
    data class ReviewChanges(val what: Changed) : ExchangeOutcome()
    enum class Changed { MESSAGES, CHAT_SERVICE, FORGOTTEN, REMINDERS }
}

/**
 * The exchange loop from the design doc, phase 1 form: code decides when it notices; one small
 * call reads the message; a second composes in its voice; code polishes, checks and paces it.
 */
class CompanionEngine(
    val store: Store,
    val router: Router,
    val behaviour: () -> Behaviour,
    val settings: () -> UserSettings,
    val clock: Clock,
    private val rnd: Random = Random.Default,
) {
    val timing = TimingModel({ behaviour().timing }, rnd)
    private val polisher = VoicePolisher {
        val v = behaviour().voice
        v.copy(pressurePatterns = SafetyFloor.effectivePressure(v, settings()))
    }
    private val variety = VarietyTracker { behaviour().voice.variety }
    private val slips = Slips({ behaviour().voice.slips }, rnd)
    val guardrails = Guardrails { behaviour().guardrails }
    val memory = MemoryKeeper(store, router, behaviour, settings, clock) { character().let { name(it) to userName(it) } }
    val life = LifeEngine(store, router, behaviour, settings, clock,
        feelingsFriction = { feelingsOverrides()?.friction }) { character() }
    val feelings = InnerLife(life.records, clock, ::feelingsConfig,
        { at -> life.frictionNow(at) != null }, { SafetyFloor.effectivePressure(behaviour().voice, settings()) }, { character().usualMood })
    val reactions = Reactions(store)
    val loops = Loops(store, clock, { behaviour().loops }, rnd)
    val shaping = ShapingEvents(store) { behaviour().shaping }
    val outreach by lazy { Outreach(this, rnd) }
    val reminders get() = loops.reminders
    val reminderDesk = ReminderDesk(this)
    /** What the phone allows right now. Set by the app. */
    var reminderPhone: () -> ReminderPhone = { ReminderPhone() }
    val evolution by lazy { Evolution(this) }
    val shapingAssist by lazy { ShapingAssist(this) }
    val tagVocab = TagVocab { behaviour().tags }
    val tagAssist by lazy { TagAssist(this) }
    val profileDraft by lazy { ProfileDraft(this) }
    val companionImages by lazy { CompanionImages(this) }
    /** The one picture maker the app uses (round 2): the behaviour's images block with the phone's settings over it. */
    val imageMaker by lazy {
        ImageMaker(store, clock, { PictureSettings.config(settings(), behaviour().models.images) },
            { m, p, r -> router.generateImage(m, p, r, PictureSettings.config(settings(), behaviour().models.images)) },
            { router.generationCost(it) }, { router.endpointsOf(it) })
    }
    /** Where generated picture bytes are saved (round 2). Set by the app to Images.saveGenerated; null until then. */
    var saveGeneratedImage: suspend (ByteArray) -> String? = { null }
    var stageGeneratedImage: suspend (String, Int, String, ByteArray) -> String? = { _, _, _, _ -> null }
    var readStagedImage: (String) -> ByteArray? = { null }
    var deleteStagedImage: (String) -> Unit = {}
    /** Pictures in the chat (round 2, step B8): asked-for pictures, the outreach ones, and keeping a take. */
    val pictureMoments by lazy {
        PictureMoments(store, clock, imageMaker, { character() }, { behaviour().options },
            { bytes -> saveGeneratedImage(bytes) }, { path -> deleteImageFile(path) },
            { life.records.personNames() },
            // Round 4, A-D3: a picture provider result that lands after a restore boundary writes nothing.
            current = { generationIsCurrent() }, allowed = { router.exclusions().usable(it) },
            stage = { id, index, model, bytes -> stageGeneratedImage(id, index, model, bytes) },
            readStaged = { path -> readStagedImage(path) },
            deleteStaged = { path -> deleteStagedImage(path) })
    }

    internal val episodeSegmenter by lazy { EpisodeSegmenter(store, clock, { behaviour().context.episodeGapMinutes }, { behaviour().context.topicShiftThreshold }) }
    internal val messageTagger by lazy { MessageTagger(store, clock) }
    internal val quoteHydrator by lazy { QuoteHydrator(store, clock, { behaviour().context.quoteSurroundTurns }) }
    internal val contextAssembler by lazy { ContextAssembler(this) { behaviour().context } }
    internal val bondLedger by lazy { BondLedger(store, clock) }

    /** The web search it uses for its own interests; set by the app once there is a key. */
    var web: () -> WebSearch? = { null }
    val scout by lazy { Scout(this) { web() } }
    /** Reads a photo you sent from the phone's storage, by the path stored with the message. Set by the app. */
    var imageBytes: (String) -> ByteArray? = { null }
    var deleteImageFile: (String) -> Unit = {}
    /** Looks at a link you sent, straight from the phone (no model, no search). Set by the app. */
    var linkPreview: suspend (String) -> LinkPreview? = { null }
    private val mutex = Mutex()
    /** One answer is written at a time. Taken before [mutex], which a retry lets go of so messages can still change. */
    private val writing = Mutex()
    /** True on the engine a retry writes with: its exchange hands back [stagedPublish] instead of saving. */
    private var staging = false
    private var stagedPublish: (() -> ExchangeOutcome)? = null
    /** An answer whose save failed, for a local second try. */
    private var preparedRetry: PreparedRetry? = null
    private val editFeedback = EditStyleFeedback(store)

    init {
        reminders.clash = { at, ignoring -> reminderDesk.clash(at, ignoring = ignoring) }
        memory.shown = { shownText(it) }
        life.onWriteHours = { routine, seed, line -> evolution.writeUsualHours(routine, seed, line) }
        life.onNightlyDone = { now ->
            synchronized(loops) { loops.syncStories(life.records.storylines(), now) }
            feelings.refresh(now)
        }
    }

    // ---- character ----

    fun character(): CharacterCard = store.get(KEY_CHARACTER)?.let { decodeCard(it) }?.let { Homes.today(it, localDate()) } ?: CharacterCard()

    private fun localDate() = clock.zoned(clock.now()).toLocalDate()

    /**
     * Decodes a stored card, moving an old-shape card to the new shape in memory (never saving it) if one turns up,
     * for example from an undo or a restore. Null when it can't be read.
     */
    private fun decodeCard(raw: String): CharacterCard? = runCatching {
        val decision = CardMigration.decide(raw, store.get(CardMigration.KEY_DATA_VERSION))
        val json = if (decision is CardMigration.ProfileDecision.Legacy && CardMigration.needs(raw))
            CardMigration.migrate(raw, behaviour().tags.tags).card.toString() else raw
        CardMigration.withCurrentPickIds(lenientJson.decodeFromString(CharacterCard.serializer(), json))
    }.getOrNull()

    /** The one read-only profile decision shared by readiness, decoding and the migration entry. */
    private fun profileDecision(): CardMigration.ProfileDecision {
        val raw = store.get(KEY_CHARACTER)
        val decision = CardMigration.decide(raw, store.get(CardMigration.KEY_DATA_VERSION))
        if (raw == null || decision is CardMigration.ProfileDecision.Unreadable ||
            decision is CardMigration.ProfileDecision.Unsupported) return decision
        return if (decodeCard(raw) == null) CardMigration.ProfileDecision.Unreadable else decision
    }

    /**
     * Saves the card, unless the stored card exists and can't be read: [character] would have handed out a blank card,
     * and saving now would write that blank over the real one. Returns false when it refused.
     */
    fun saveCharacter(card: CharacterCard): Boolean {
        val stored = store.get(KEY_CHARACTER)
        if (profileDecision() is CardMigration.ProfileDecision.Unsupported) return false
        val before = stored?.let { decodeCard(it) }?.let { Homes.today(it, localDate()) }
        val followed = before?.let { Homes.followCity(it, card, localDate()) } ?: card
        if (stored != null && before == null) {
            if (store.get(KEY_UNREADABLE_NOTICE) == null) {
                store.put(KEY_UNREADABLE_NOTICE, clock.now().toString())
                notice("The saved companion couldn't be read, so changes to it aren't being saved. Restoring a backup will bring it back.")
            }
            return false
        }
        val c = SupplementalDetails.convertToProfileEntries(followed)
        // Round 4, A-D3 (D12): the card and the reserved detail-ID counter commit together, so an
        // imported detail ID can never be allocated again by a later local add or approved return.
        store.transaction {
            store.put(KEY_CHARACTER, lenientJson.encodeToString(CharacterCard.serializer(), c))
            SupplementalDetails.reserveIds(store, followed)
            WeekEdit.reserveIds(store, c)
            ProfileDetails.reserveIds(store, c)
            BondHistory.reserveIds(store, c)
            Homes.reserveIds(store, c)
            Interests.reserveIds(store, c)
            if (before != null && (before.neverWords != c.neverWords || before.neverCallMe != c.neverCallMe)) reviseUnshown(c)
        }
        // Round 4, A7.2/A7.3: a local edit bumps the version of the fields whose saved value or dependencies changed.
        runCatching { LinkState.onCardSaved(store, before, c, behaviour().tags.tags) }
        return true
    }

    /** Bubbles still waiting to appear are brought inside a new limit; what was already shown stays as sent. */
    internal fun reviseUnshown(card: CharacterCard) = store.transaction {
        val now = clock.now()
        for (m in store.messagesBetween(now, Long.MAX_VALUE)) {
            if (m.role != Role.COMPANION || m.deletedAt != null || m.deliverAt <= now) continue
            if (m.kind == Message.KIND_CRISIS || m.kind == Message.KIND_NOTICE || m.kind == Message.KIND_REACTION) continue
            val text = WordLimits.apply(card, m.text)
            if (text == m.text) continue
            if (text.isBlank() && m.canEditOrDelete) store.deleteMessage(m.id, now) else store.updateMessage(m.copy(text = text))
        }
    }

    /** What a notification not yet shown may say for [m], or null when it should not appear at all. */
    fun notificationMessage(m: Message): Message? {
        val stored = store.message(m.id)?.takeIf { it.deletedAt == null } ?: return null
        if (stored.kind == Message.KIND_CRISIS) return stored
        val text = WordLimits.apply(character(), stored.text)
        if (text.isBlank() && stored.text.isNotBlank() && stored.kind != Message.KIND_PICTURE) return null
        return stored.copy(text = text)
    }

    /**
     * Moves saved data to version 2, once, in one transaction: the card (keeping the untouched one under
     * [CardMigration.KEY_BEFORE]), the festival lists (now kept by city and year), and pending proposals and shaping
     * drafts that edit the old never list. Runs at start-up before anything is scheduled, after a restore, and is
     * safe to run again. Returns true when it changed something.
     */
    fun migrateData(): Boolean = store.transaction {
        when (val decision = profileDecision()) {
            is CardMigration.ProfileDecision.Legacy -> {
                // Round 4, A5b: translate the old after-midnight sleep convention once, independently of the data move.
                runCatching { life.translateLegacySleepOnce() }.getOrDefault(false)
                val raw = store.get(KEY_CHARACTER)
                if (raw != null && CardMigration.needs(raw)) {
                    val result = runCatching { CardMigration.migrate(raw, behaviour().tags.tags) }.getOrNull()
                        ?: error("The supported card conversion failed")
                    val card = runCatching {
                        lenientJson.decodeFromString(CharacterCard.serializer(), result.card.toString())
                    }.getOrNull() ?: error("The supported card conversion produced an unreadable card")
                    val converted = SupplementalDetails.convertToProfileEntries(card)
                    store.put(CardMigration.KEY_BEFORE, raw)
                    store.put(KEY_CHARACTER, lenientJson.encodeToString(CharacterCard.serializer(), converted))
                    SupplementalDetails.reserveIds(store, card)
                    ProfileDetails.reserveIds(store, converted)
                    if (result.profileWasInReplies) store.put(CardMigration.KEY_PROFILE_NOTE, "1")
                } else if (raw != null) {
                    val card = decodeCard(raw)
                    if (card != null && card.additionalDetails.values.any { it.isNotEmpty() }) {
                        val converted = SupplementalDetails.convertToProfileEntries(card)
                        store.put(KEY_CHARACTER, lenientJson.encodeToString(CharacterCard.serializer(), converted))
                        SupplementalDetails.reserveIds(store, card)
                        ProfileDetails.reserveIds(store, converted)
                    }
                }
                life.records.migrateFestivals(character().city)
                evolution.migrateEdits()
                store.put(CardMigration.KEY_DATA_VERSION, CardMigration.VERSION.toString())
                true
            }
            is CardMigration.ProfileDecision.Current -> {
                val raw = store.get(KEY_CHARACTER)
                val card = raw?.let { decodeCard(it) }
                if (card != null && card.additionalDetails.values.any { it.isNotEmpty() }) {
                    val converted = SupplementalDetails.convertToProfileEntries(card)
                    store.transaction {
                        store.put(KEY_CHARACTER, lenientJson.encodeToString(CharacterCard.serializer(), converted))
                        SupplementalDetails.reserveIds(store, card)
                        ProfileDetails.reserveIds(store, converted)
                    }
                    true
                } else false
            }
            else -> false
        }
    }

    /**
     * Data already at the current version can still hold a routine saved under the old sleep convention.
     * Writes nothing unless such a routine is there and was never translated.
     */
    fun translateOldRoutine(): Boolean = store.transaction {
        profileDecision() is CardMigration.ProfileDecision.Current &&
            life.records.routine()?.blocks?.any { it.id.isBlank() } == true &&
            life.translateLegacySleepOnce()
    }

    /** The stored data's version state, read without writing. */
    fun storedProfile(): CardMigration.ProfileDecision = profileDecision()

    fun hasCharacter() = store.get(KEY_CHARACTER) != null

    /** True when a card is stored but can't be read: [character] hands out a blank, so nothing may write over it. */
    fun storedCardUnreadable(): Boolean = profileDecision() is CardMigration.ProfileDecision.Unreadable

    // ---- readiness (Round 4, A1) ----

    /** The store generation this engine opened; a restore bump makes every late callback from here stale. */
    private var openedStoreGeneration: Long = Readiness.storeGeneration(store)

    fun generationIsCurrent(): Boolean = Readiness.storeGeneration(store) == openedStoreGeneration

    /**
     * Called once after the restore boundary has been applied and before anything is scheduled: the engine
     * adopts the new store generation now, so only work started after the restore may run on it.
     */
    fun adoptStoreGeneration() {
        openedStoreGeneration = Readiness.storeGeneration(store)
    }

    /**
     * The one readiness decision from current storage and restore state (A1). Checked before recovering or
     * mutating a pending turn, before scheduling and executing work, and immediately before dispatch.
     */
    fun readiness(): Readiness {
        val decision = profileDecision()
        return Readiness.decide(
            restoreBlocked = !generationIsCurrent(),
            hasStoredCard = decision !is CardMigration.ProfileDecision.Absent,
            cardUnreadable = decision is CardMigration.ProfileDecision.Unreadable,
            reviewPending = Entry.reviewPending(store),
            unsupported = (decision as? CardMigration.ProfileDecision.Unsupported)?.let {
                Readiness.UnsupportedVersion(it.reason, it.marker)
            },
        )
    }

    // ---- state ----

    private fun storedSettings(): UserSettings = store.get(KEY_SETTINGS)?.let {
        runCatching { lenientJson.decodeFromString(UserSettings.serializer(), it) }.getOrNull()
    } ?: settings()

    fun feelingsOverrides(): FeelingsOverrides? {
        val stored = storedSettings().feelings ?: return null
        val raw = store.get(KEY_SETTINGS)
        val root = raw?.let { runCatching { lenientJson.parseToJsonElement(it) }.getOrNull() } as? JsonObject
        val rawFeelings = root?.get("feelings") as? JsonObject
        return if (rawFeelings != null && "feelingTaxonomyVersion" !in rawFeelings) {
            stored.copy(feelingTaxonomyVersion = 1)
        } else stored
    }

    fun feelingsConfig(): FeelingsConfig = behaviour().feelings.resolve(feelingsOverrides())

    fun saveFeelingsOverrides(overrides: FeelingsOverrides?) {
        val resolved = behaviour().feelings.resolve(overrides)
        val clean = overrides?.copy(
            emotionHalfLifeHours = overrides.emotionHalfLifeHours?.let { resolved.emotionHalfLifeHours },
            moodHalfLifeHours = overrides.moodHalfLifeHours?.let { resolved.moodHalfLifeHours },
            needBuildScale = overrides.needBuildScale?.let { resolved.needBuildScale },
            feelingTaxonomyVersion = 2,
        )
        store.put(KEY_SETTINGS, lenientJson.encodeToString(UserSettings.serializer(), storedSettings().copy(feelings = clean)))
        feelings.refresh(clock.now())
    }

    fun liveState(now: Long = clock.now()): LiveState {
        val base = try {
            life.liveState(now)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // Round 4, A5b: the fallback reads the same routine block the live read would, with exact times,
            // so a failed live read never reports the seed's phantom weekday job. The seed is the last resort.
            val name = runCatching { name(character()) }.getOrElse { "Sam" }
            val routine = runCatching { life.routine() }.getOrNull()
            val fallback = routine?.let { runCatching { routineState(it, clock.zoned(now), name, life.records.occurrences()) }.getOrNull() }
            fallback ?: Schedule.baseState(runCatching { character().schedule }.getOrElse { SimpleSchedule() }, clock.zoned(now))
        }
        val idleMs = behaviour().timing.conversationIdleMinutes * 60_000L
        val recent = store.recentMessages(30).filter { it.visibleAt(now) && it.kind != Message.KIND_NOTICE }
        val lastCompanion = recent.lastOrNull { it.role == Role.COMPANION }
        val lastUser = recent.lastOrNull { it.role == Role.USER }
        val engaged = lastCompanion != null && now - lastCompanion.deliverAt < idleMs &&
            lastUser != null && now - lastUser.createdAt < idleMs * 2
        return if (engaged) base.copy(availability = Availability.IN_CONVERSATION, until = null) else base
    }

    fun dueAt(): Long? = store.get(KEY_DUE)?.toLongOrNull()

    /** True while an exchange is actually generating a reply, so the chat can show progress rather than a button. */
    private val inFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    fun replying(): Boolean = inFlight.get()

    /**
     * Asks for the reply now instead of at its due time. Returns the new due time, or null if nothing is due.
     * Synchronized and idempotent, so a double tap can never queue a second exchange.
     */
    @Synchronized
    fun replyNow(): Long? {
        dueAt() ?: return null
        val now = clock.now()
        store.transaction {
            store.put(KEY_DUE, now.toString())
            store.put(KEY_FORCE, "1")
            // The force is turn-scoped: remember which pending input it applies to (repair F-02).
            store.put(KEY_FORCE_TURN, currentForceTarget())
        }
        return now
    }

    /** The pending input a forced reply is for: the newest unanswered message, else the reaction cue. */
    private fun currentForceTarget(): String {
        val lastAnswered = store.get(KEY_LAST_ANSWERED)?.toLongOrNull() ?: 0L
        val pendingUser = store.messagesAfter(lastAnswered).filter { it.role == Role.USER }
        pendingUser.lastOrNull()?.let { return "m:${it.id}" }
        pendingReaction()?.let { return "c:${it.first}" }
        return "any"
    }

    private fun clearForce() {
        store.put(KEY_FORCE, null)
        store.put(KEY_FORCE_TURN, null)
    }

    private fun forceStillValid(target: String?, pendingUsers: List<Message>, cue: Pair<Long, String>?): Boolean = when {
        target == null || target == "any" -> pendingUsers.isNotEmpty() || cue != null
        target.startsWith("m:") -> {
            val id = target.removePrefix("m:").toLongOrNull()
            id != null && pendingUsers.any { it.id == id }
        }
        target.startsWith("c:") -> {
            val id = target.removePrefix("c:").toLongOrNull()
            id != null && cue?.first == id
        }
        else -> false
    }

    /** True while a forced reply is still waiting to answer its intended turn (durable progress signal). */
    fun forcedTurnPending(): Boolean {
        if (store.get(KEY_FORCE) != "1") return false
        val lastAnswered = store.get(KEY_LAST_ANSWERED)?.toLongOrNull() ?: 0L
        val pending = store.messagesAfter(lastAnswered).filter { it.role == Role.USER }
        return forceStillValid(store.get(KEY_FORCE_TURN), pending, pendingReaction())
    }

    /** True while an exchange is actively running or durably marked in progress (survives missed UI states). */
    fun turnInProgress(): Boolean = inFlight.get() || store.get(KEY_PENDING_TURN) != null

    /** True when a forced turn is due now (so the chat can show progress even if it missed `replying`). */
    fun forcedWaitingNow(now: Long = clock.now()): Boolean {
        val due = dueAt() ?: return false
        if (due > now) return false
        return forcedTurnPending()
    }

    private fun clearPendingCue(cueId: Long?) {
        if (cueId == null) return
        val cue = pendingReaction()
        if (cue != null && cue.first == cueId) store.put(KEY_REACTION_CUE, null)
    }

    private fun reconcileOrphanForce() {
        if (store.get(KEY_FORCE) != "1") return
        val lastAnswered = store.get(KEY_LAST_ANSWERED)?.toLongOrNull() ?: 0L
        val pending = store.messagesAfter(lastAnswered).filter { it.role == Role.USER }
        if (!forceStillValid(store.get(KEY_FORCE_TURN), pending, pendingReaction())) clearForce()
    }

    /**
     * Startup recovery (repair F-02): resolves a turn interrupted by process death using the durable
     * pending-turn record only. If its reply was already persisted the turn is committed (no duplicate);
     * otherwise the turn runs again now with its force/cue records intact. Returns the due time to schedule.
     *
     * Round 4, A1: while readiness is blocked (corrupt card, quarantined store, pending review or a stale
     * store generation) this returns null without touching anything: pending messages, force state and
     * evidence stay exactly as they are until verified recovery reconciles them once.
     */
    fun recoverPendingWork(): Long? {
        if (!readiness().allowsWork) return null
        return store.transaction { recoverPendingTurn() }
    }

    private fun recoverPendingTurn(): Long? {
        val raw = store.get(KEY_PENDING_TURN)
        if (raw == null) {
            reconcileOrphanForce()
            return dueAt()
        }
        val p = PendingTurn.decode(raw)
        val replies = if (p == null) emptyList() else store.messagesAfter(p.turnLastId ?: p.cueId ?: 0L)
            .filter { it.exchangeId == p.exchangeId && it.role == Role.COMPANION && it.deletedAt == null }
        if (p != null && replies.isNotEmpty()) {
            val currentLast = store.get(KEY_LAST_ANSWERED)?.toLongOrNull() ?: 0L
            p.turnLastId?.let { if (it > currentLast) store.put(KEY_LAST_ANSWERED, it.toString()) }
            store.put(KEY_HELD, null)
            store.put(KEY_RETRY, null)
            store.put(KEY_RETRY_NOTE, null)
            clearPendingCue(p.cueId)
            clearForce()
            store.put(KEY_PENDING_TURN, null)
            return dueAt()
        }
        store.put(KEY_PENDING_TURN, null)
        val lastAnswered = store.get(KEY_LAST_ANSWERED)?.toLongOrNull() ?: 0L
        val hasWork = store.messagesAfter(lastAnswered).any { it.role == Role.USER } || pendingReaction() != null
        if (!hasWork) {
            clearForce()
            return dueAt()
        }
        reconcileOrphanForce()
        val now = clock.now()
        val due = dueAt()?.let { minOf(it, now) } ?: now
        store.put(KEY_DUE, due.toString())
        return due
    }

    /**
     * Round 4, A1.2: unresolved provider work left in a restored database. A key on this phone is not
     * permission to replay it automatically; the chat offers Review pending message with Retry or Discard.
     */
    fun unresolvedWork(): Boolean {
        if (store.get(KEY_PENDING_TURN) != null) return true
        if (pendingReaction() != null) return true
        if (pendingDelete() != null) return true
        if (store.get("image.request") != null || store.get("image.ask_pending") != null) return true
        if (store.kvKeys(PictureMoments.KEY_UNSAVED).isNotEmpty()) return true
        if (store.kvKeys(SpendLedger.KEY_HELD).isNotEmpty()) return true
        if (Reminders(store, clock).active().isNotEmpty()) return true
        if (outreach.pending().isNotEmpty()) return true
        val lastAnswered = store.get(KEY_LAST_ANSWERED)?.toLongOrNull() ?: 0L
        return store.messagesAfter(lastAnswered).any { it.role == Role.USER && it.deletedAt == null }
    }

    fun reviewPending(): Boolean = Entry.reviewPending(store)

    /**
     * Review pending message: Retry resolves the interrupted turn (or makes it due now) and returns the due
     * time. This is the explicit recovery path (A1.3), but it still refuses on a corrupt card or a
     * quarantined store: those need Retry of the restore or a Restore first.
     */
    fun retryPendingReview(): Long? = store.transaction {
        if (!readiness().let {
            it !is Readiness.CorruptCard && it !is Readiness.StoreUnverified && it !is Readiness.UnsupportedVersion
        }) {
            return@transaction null
        }
        Entry.clearReviewPending(store)
        recoverPendingTurn()
    }

    /** Review pending message: Discard clears the durable turn markers so no provider work replays. */
    fun discardPendingReview() = store.transaction {
        store.put(KEY_PENDING_TURN, null)
        store.put(KEY_HELD, null)
        store.put(KEY_RETRY, null)
        store.put(KEY_RETRY_NOTE, null)
        store.put(KEY_DUE, null)
        clearForce()
        store.put(KEY_REACTION_CUE, null)
        // Mark what was waiting as dealt with so it is not picked up as a new unanswered message.
        val newest = store.recentMessages(Int.MAX_VALUE).maxOfOrNull { it.id } ?: 0L
        val answered = store.get(KEY_LAST_ANSWERED)?.toLongOrNull() ?: 0L
        if (newest > answered) store.put(KEY_LAST_ANSWERED, newest.toString())
        Entry.clearReviewPending(store)
    }

    // ---- incoming ----

    internal fun stampMessage(m: Message): Message {
        val at = if (m.role == Role.USER) m.createdAt else m.deliverAt
        val z = clock.zoned(at)
        return m.copy(
            zoneId = m.zoneId ?: z.zone.id,
            localDate = m.localDate ?: z.toLocalDate().toString(),
        )
    }

    internal fun indexCommittedMessage(msg: Message, replyToId: Long? = null) {
        if (msg.role == Role.SYSTEM || msg.kind == Message.KIND_NOTICE || msg.deletedAt != null) return
        runCatching {
            val quotedEp = replyToId?.let { store.message(it)?.episodeId }
            val ep = episodeSegmenter.segmentMessage(msg, quotedEp)
            val updated = if (msg.episodeId != ep.id) msg.copy(episodeId = ep.id).also(store::updateMessage) else msg
            messageTagger.tagAndIndex(updated, character(), life.records.cast())
        }
    }

    /**
     * Stores your message and returns when it will notice it. Interrupts any bubbles not yet sent.
     * Round 4, A-D1 (D9): blank text never submits: no row, no due time, returns 0. The UI guards Send as
     * well, and legitimate repeated text is stored every time (no deduplication).
     */
    fun receiveUserMessage(text: String, replyTo: Long? = null): Long {
        val body = text.trim()
        if (body.isEmpty()) return 0L
        return receive(Message(role = Role.USER, text = body, createdAt = clock.now())) { id ->
            if (replyTo != null) reactions.setReplyTo(id, replyTo)
        }
    }

    fun canChangeMessage(m: Message): Boolean =
        m.canEditOrDelete && m.visibleAt(clock.now()) && (m.role != Role.USER || !guardrails.crisisByRule(m.text))

    suspend fun editMessage(id: Long, text: String): Boolean = changeMessage(id, text)

    suspend fun deleteMessage(id: Long): Boolean = changeMessage(id, null)

    /** The message waiting to be deleted and when its hold ends, or null. */
    fun pendingDelete(): Pair<Long, Long>? {
        val raw = store.get(KEY_PENDING_DELETE) ?: return null
        val id = raw.substringBefore('|').toLongOrNull() ?: return null
        val deadline = raw.substringAfter('|', "").toLongOrNull() ?: return null
        return id to deadline
    }

    /**
     * Holds a delete for about five seconds. The message stays for now (the chat hides it while held) and
     * [commitDueDeletes] deletes it once the deadline passes. Returns the deadline, or 0 when the message
     * may not be deleted at all (a crisis message, say).
     */
    fun holdDelete(id: Long): Long {
        store.message(id)?.takeIf(::canChangeMessage) ?: return 0L
        val deadline = clock.now() + DELETE_HOLD_MS
        store.put(KEY_PENDING_DELETE, "$id|$deadline")
        return deadline
    }

    /** Takes back a held delete before its deadline. True when [id] was the one being held. */
    fun undoDelete(id: Long): Boolean {
        if (pendingDelete()?.first != id) return false
        store.put(KEY_PENDING_DELETE, null)
        return true
    }

    /** Runs the held delete once its deadline has passed: from the scheduler, and before an exchange runs. */
    suspend fun commitDueDeletes(): Boolean = mutex.withLock { commitDueDeleteLocked() }

    private suspend fun commitDueDeleteLocked(force: Boolean = false): Boolean {
        val pending = pendingDelete() ?: return false
        if (!force && pending.second > clock.now()) return false
        store.put(KEY_PENDING_DELETE, null)
        return changeMessageLocked(pending.first, null)
    }

    private suspend fun changeMessage(id: Long, replacement: String?): Boolean = mutex.withLock {
        changeMessageLocked(id, replacement)
    }

    private suspend fun changeMessageLocked(id: Long, replacement: String?): Boolean = memory.withMessageRevision {
        val current = store.message(id)?.takeIf(::canChangeMessage) ?: return@withMessageRevision false
        if (pendingDelete()?.first == id) store.put(KEY_PENDING_DELETE, null)
        val now = clock.now()
        val before = if (replacement == null) store.deleteMessage(id, now)
            else store.editMessage(id, replacement, now)
        if (before == null) return@withMessageRevision false
        store.put(KEY_LINK_DESC + id, null)
        if (replacement == null) {
            reactions.deleteFor(listOf(id))
            bondLedger.revertForMessage(id, now, behaviour().evolution.floorShare)
        }
        editFeedback.record(before, replacement, storedSettings().editsTeachStyle)
        loops.messageChanged(id, replacement == null, now)
        memory.messageChanged(before, replacement == null)
        clearInferencesFrom(minOf(current.createdAt, current.exchangeId ?: current.createdAt))
        true
    }

    // These are snapshots of past inferences. Without rerunning those exchanges, they
    // can't be corrected. Later exchanges could also have used derived memories and loops.
    private fun clearInferencesFrom(cutoff: Long) {
        for (key in store.kvKeys("exchange.decision.")) {
            val exchange = key.substringAfterLast('.').toLongOrNull() ?: continue
            if (exchange >= cutoff && decisionFor(exchange)?.crisis != true) store.put(key, null)
        }
        for (key in store.kvKeys("recall.")) {
            val exchange = key.substringAfterLast('.').toLongOrNull() ?: continue
            if (exchange >= cutoff) store.put(key, null)
        }
        store.put(KEY_STANCES, null)
    }

    /** What a retry of [messageId] would discard, oldest first, or null when it can't be retried. */
    fun retryPlan(messageId: Long): List<Message>? = retryRange(messageId)?.discard

    /** True when a retry of [messageId] would take an apology out of the chat, for its preview to say so. */
    fun retryRemovesApology(messageId: Long): Boolean {
        val counted = life.records.apologies().toSet()
        return retryPlan(messageId)?.any { it.id in counted } == true
    }

    /** The reminders asked for or changed in what a retry of [messageId] answers again or removes, as they are now. */
    fun retryReminders(messageId: Long): List<RetryReminder> = retryRange(messageId)?.let { range ->
        val gone = range.discard.map { it.id }.toSet()
        val plans = loops.all().filter { l -> l.sourceIds.any { it in gone } }.map { it.id }.toSet()
        reminders.forMessages(gone + range.answered.map { it.id })
            .map { r -> RetryReminder(r, r.active && (r.planId in plans || r.sourceIds.any { it in gone })) }
    }.orEmpty()

    /** What the new answer may say about them has changed when this has. */
    private fun reminderRevision(messageId: Long): List<Any?> =
        retryReminders(messageId).map { (r, stops) -> listOf(r.id, r.state, r.at, r.hold, r.conditionMetAt, stops) }

    private fun retryRange(messageId: Long): RetryRange? {
        val now = clock.now()
        val target = store.message(messageId) ?: return null
        if (target.role != Role.COMPANION || target.deletedAt != null || !target.visibleAt(now)) return null
        val exchangeId = target.exchangeId ?: return null
        if (target.kind == Message.KIND_CRISIS || decisionFor(exchangeId)?.crisis == true) return null
        val all = store.messagesAfter(0)
        val firstId = all.filter { it.exchangeId == exchangeId && it.role == Role.COMPANION }.minOfOrNull { it.id } ?: return null
        // Everything from the first bubble on, plus any bubble or opening still waiting to be delivered.
        val discard = all.filter { it.id >= firstId || (it.role == Role.COMPANION && it.deliverAt > now) }
        // The messages it answered get answered again, so none of them may be a crisis either.
        val rewindTo = rewindPoint(exchangeId, firstId, all)
        val answered = all.filter { it.role == Role.USER && it.id < firstId && it.id > rewindTo }
        val crisisAt = { m: Message ->
            m.kind == Message.KIND_CRISIS || (m.role == Role.USER && guardrails.crisisByRule(m.text)) ||
                (m.exchangeId != null && decisionFor(m.exchangeId)?.crisis == true)
        }
        if ((discard + answered).any(crisisAt)) return null
        return RetryRange(exchangeId, rewindTo, discard, answered)
    }

    private fun rewindPoint(exchangeId: Long, firstId: Long, all: List<Message>): Long {
        decisionFor(exchangeId)?.answeredAfter?.let { return it }
        // No stored decision (an earlier edit cleared it): rewind to before the previous reply's first bubble.
        val previous = all.lastOrNull { it.role == Role.COMPANION && it.id < firstId && it.exchangeId != null }?.exchangeId
            ?: return 0L
        val previousFirst = all.filter { it.exchangeId == previous }.minOf { it.id }
        return all.filter { it.role == Role.USER && it.id < previousFirst }.maxOfOrNull { it.id } ?: 0L
    }

    /**
     * Retries one of its replies: writes a new answer to the same messages, then swaps it for that whole reply and
     * everything after it in one transaction. Until that commits, nothing in the chat changes. Friction, feelings,
     * loops, capture and memory use already counted for those messages are not counted again, and discarded bubbles
     * are not learned from as edits. [note], if given, goes into the new answer and, when [teachVoice], is kept once
     * as voice feedback. [reviewed] is the [retryPlan] the person saw; a different one now replaces nothing.
     * Returns null when the reply can't be retried (a crisis, already gone, not delivered yet, or nothing to answer).
     */
    suspend fun retry(messageId: Long, note: String = "", teachVoice: Boolean = true,
                      reviewed: List<Message>? = null, scope: NoteScope? = null): ExchangeOutcome? = writing.withLock {
        val asked = note.trim().take(500)
        if (!readiness().allowsWork) return@withLock ExchangeOutcome.Nothing
        val ready = preparedRetry?.takeIf { it.messageId == messageId && it.note == asked }
        preparedRetry = null
        val given = retryDraft(messageId)?.takeIf { it.note == asked && it.at > 0 }?.at ?: clock.now()
        val draft = RetryDraft(messageId, asked, teachVoice).also { it.at = given; it.scope = scope }
        inFlight.set(true)
        try {
            val prepared = ready ?: when (val written = writeRetry(draft, reviewed)) {
                is RetryWrite.Ready -> written.prepared
                is RetryWrite.Stopped -> return@withLock written.outcome
            }
            commitRetry(prepared, draft)
        } finally {
            inFlight.set(false)
        }
    }

    /** What they asked of its voice that still applies: firm limits, today's requests and lasting notes. */
    fun voicePreferences(): List<VoicePreference> = editFeedback.preferences(clock.now())
    fun editVoicePreference(id: String, text: String, todayOnly: Boolean? = null) =
        editFeedback.edit(id, text, clock.now(), todayOnly, clock.zoned(clock.now()).zone)
    fun restoreVoicePreference(p: VoicePreference) = editFeedback.restore(p, clock.now())
    fun removeVoicePreference(id: String) = editFeedback.remove(id, clock.now())

    /** The note and teaching choice of a retry of [messageId] that hasn't succeeded yet. */
    fun retryDraft(messageId: Long): RetryDraft? = store.get(KEY_RETRY_DRAFT)?.let {
        runCatching { lenientJson.decodeFromString(RetryDraft.serializer(), it) }.getOrNull()
    }?.takeIf { it.messageId == messageId }

    /** Keeps a Retry note closed before it was sent. An unchanged one keeps the day it was first given. */
    fun keepRetryNote(messageId: Long, note: String, teachVoice: Boolean) {
        val kept = retryDraft(messageId)
        if (kept?.note == note.trim() && kept.teachVoice == teachVoice) return
        if (kept == null && note.isBlank()) return
        store.put(KEY_RETRY_DRAFT, lenientJson.encodeToString(RetryDraft.serializer(), RetryDraft(messageId, note.trim().take(500), teachVoice)))
    }

    /** Moves on every change of the service or key Chat uses, and never goes back, so A to B to A still shows. */
    fun chatServiceVersion(): Long = store.get(KEY_CHAT_SERVICE)?.toLongOrNull() ?: 0L

    /** Call in the same transaction as a change of the service or key Chat uses. */
    fun chatServiceChanged() = store.transaction { store.put(KEY_CHAT_SERVICE, (chatServiceVersion() + 1).toString()) }

    private sealed class RetryWrite {
        class Ready(val prepared: PreparedRetry) : RetryWrite()
        class Stopped(val outcome: ExchangeOutcome?) : RetryWrite()
    }

    private fun waitingWork(): List<String?> = listOf(store.get(KEY_DUE), store.get(KEY_REACTION_CUE))

    private suspend fun writeRetry(draft: RetryDraft, reviewed: List<Message>?): RetryWrite {
        val messageId = draft.messageId
        val note = draft.note
        return try {
            lateinit var staged: StagedStore
            lateinit var prepared: (() -> ExchangeOutcome) -> PreparedRetry
            val now = clock.now()
            val range = mutex.withLock {
                // The person asked for a held delete to happen, and it has to be settled before the range is fixed.
                val held = pendingDelete()?.first
                commitDueDeleteLocked(force = true)
                val range = retryRange(messageId)?.takeIf { it.answered.isNotEmpty() } ?: return RetryWrite.Stopped(null)
                fun seen(messages: List<Message>) = messages.filter { it.id != held }.map { listOf(it.id, it.text, it.editedAt) }
                if (reviewed != null && seen(reviewed) != seen(range.discard)) {
                    return RetryWrite.Stopped(ExchangeOutcome.ReviewChanges(ExchangeOutcome.Changed.MESSAGES))
                }
                store.put(KEY_RETRY_DRAFT, lenientJson.encodeToString(RetryDraft.serializer(), draft))
                val ids = range.discard.map { it.id }.toSet()
                val service = chatServiceVersion()
                val waiting = waitingWork()
                val conversation = conversationRevision(store, ids)
                val forgotten = Exclusions.revision(store)
                val agreed = reminderRevision(messageId)
                staged = StagedStore(store)
                prepared = { PreparedRetry(messageId, note, service, waiting, ids, conversation, forgotten, agreed, staged, it, now) }
                range
            }
            val writer = CompanionEngine(staged, router, behaviour, settings, clock, rnd)
            writer.staging = true
            writer.web = web
            writer.imageBytes = imageBytes
            writer.linkPreview = linkPreview
            writer.rewind(range, draft, now)
            staged.startAnswer()
            val out = writer.exchange(now)
            writer.stagedPublish?.let { RetryWrite.Ready(prepared(it)) } ?: RetryWrite.Stopped(out)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: CapReachedException) {
            RetryWrite.Stopped(ExchangeOutcome.Failed(e.message ?: "cap", dueAt(), capped = true))
        } catch (e: Exception) {
            RetryWrite.Stopped(ExchangeOutcome.Failed(e.message ?: e.toString(), dueAt(), byBehaviour = isBehaviourFailure(e)))
        }
    }

    /** Swaps the new answer in, if the chat and the service are still the ones it was written for. */
    private suspend fun commitRetry(p: PreparedRetry, draft: RetryDraft): ExchangeOutcome? = mutex.withLock {
        val files = mutableListOf<String>()
        try {
            val out = memory.withMessageRevision {
                synchronized(loops) {
                    store.transaction {
                        val range = retryRange(p.messageId)
                        when {
                            !readiness().allowsWork -> ExchangeOutcome.Nothing
                            chatServiceVersion() != p.serviceVersion ->
                                ExchangeOutcome.ReviewChanges(ExchangeOutcome.Changed.CHAT_SERVICE)
                            range == null || pendingDelete() != null || range.discard.map { it.id }.toSet() != p.discardIds ||
                                conversationRevision(store, p.discardIds) != p.conversation ->
                                ExchangeOutcome.ReviewChanges(ExchangeOutcome.Changed.MESSAGES)
                            Exclusions.revision(store) != p.forgotten ->
                                ExchangeOutcome.ReviewChanges(ExchangeOutcome.Changed.FORGOTTEN)
                            reminderRevision(p.messageId) != p.reminders ->
                                ExchangeOutcome.ReviewChanges(ExchangeOutcome.Changed.REMINDERS)
                            else -> {
                                files += rewind(range, draft, p.rewindAt)
                                if (waitingWork() == p.waiting) store.put(KEY_DUE, null)
                                p.staged.applyAnswer()
                                store.put(KEY_RETRY_DRAFT, null)
                                p.staged.live(p.publish)
                            }
                        }
                    }
                }
            }
            if (out is ExchangeOutcome.Replied) files.forEach { runCatching { deleteImageFile(it) } }
            out
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            preparedRetry = p
            ExchangeOutcome.Failed(e.message ?: e.toString(), dueAt(), answerReady = true)
        }
    }

    /**
     * Takes [range] out of the chat and sets its messages up to be answered again. Returns the picture files that
     * went with it, for deleting once that is saved.
     */
    private fun rewind(range: RetryRange, draft: RetryDraft, now: Long): List<String> {
        val note = draft.note
        val files = mutableListOf<String>()
        for (m in range.discard) {
            val before = store.deleteMessage(m.id, now)
                ?: m.takeIf { it.deletedAt == null }?.also { store.updateMessage(it.copy(deletedAt = now)) }
                ?: continue
            if (m.kind == Message.KIND_PICTURE) PictureTakes.dropMessage(store, m.id.toString()) { files += it }
            store.put(KEY_LINK_DESC + m.id, null)
            loops.messageChanged(m.id, true, now)
            memory.messageChanged(before, true)
        }
        reactions.deleteFor(range.discard.map { it.id })
        // Its own tapbacks on the messages it answered belonged to the discarded reply.
        range.answered.forEach { reactions.remove(it.id, Role.COMPANION) }
        clearInferencesFrom(minOf(range.exchangeId, range.discard.minOf { it.createdAt }))
        store.put(KEY_LAST_ANSWERED, range.rewindTo.toString())
        store.put(KEY_HELD, null)
        store.put(KEY_RETRY, (range.answered.maxOfOrNull { it.id } ?: range.rewindTo).toString())
        store.put(KEY_RETRY_NOTE, note.ifBlank { null })
        val scope = if (!draft.teachVoice || storedSettings().editsTeachStyle == EditStyle.OFF) NoteScope.THIS_REPLY
            else draft.scope ?: FeedbackScope.suggest(note)
        editFeedback.recordRetryNote(note, scope, clock.zoned(draft.at), now)
        return files
    }

    /**
     * Reacts to one of its messages as you, or takes the reaction back when [emoji] is null or blank.
     * A reaction on a delivered message schedules an exchange with the notice timing of a message, and is
     * passed to that exchange as a cue, never stored as a message. A second reaction before the exchange
     * runs replaces the first; taking it back before then cancels it when nothing else is waiting.
     * Reacting to a message that isn't delivered does nothing more than show the reaction.
     */
    fun reactAsUser(messageId: Long, emoji: String?) {
        val now = clock.now()
        if (emoji.isNullOrBlank()) {
            reactions.remove(messageId, Role.USER)
            if (pendingReaction()?.first == messageId) {
                store.put(KEY_REACTION_CUE, null)
                val waiting = store.get(KEY_HELD) == "1" ||
                    store.messagesAfter(store.get(KEY_LAST_ANSWERED)?.toLongOrNull() ?: 0L).any { it.role == Role.USER }
                if (!waiting) store.put(KEY_DUE, null)
            }
            return
        }
        reactions.set(messageId, Role.USER, emoji, now)
        val target = store.message(messageId)
        val delivered = target != null && target.role == Role.COMPANION && target.deletedAt == null && target.visibleAt(now)
        if (!delivered) return
        store.put(KEY_REACTION_CUE, "$messageId|$emoji")
        val computed = if (!settings().pacing) now else now + timing.noticeDelayMs(liveState(now), now, character().replyPace)
        val existing = dueAt()
        store.put(KEY_DUE, (if (existing != null && existing < computed) existing else computed).toString())
    }

    /**
     * The person read their messages (from the notification's Mark as read, or by having the chat in
     * front of them): records when they saw each of their messages that wasn't read yet. Your own
     * messages and notices are left alone, and a message already read keeps its first time.
     */
    fun markSeenByUser(ids: List<Long>, at: Long = clock.now()) {
        val theirs = ids.distinct().filter { id -> store.message(id)?.let { it.role == Role.COMPANION && it.seenAt == null } == true }
        if (theirs.isNotEmpty()) store.markSeen(theirs, at)
    }

    /**
     * The oldest delivered message of theirs the person hasn't read yet, if any: the chat opens at it with
     * the Unread messages divider above it.
     */
    fun firstUnreadFromThem(now: Long = clock.now()): Long? {
        val delivered = store.recentMessages(400).filter { it.role == Role.COMPANION && it.seenAt == null && it.visibleAt(now) }
        if (store.get(KEY_READ_TRACKED) == null) {
            // Before this version nothing recorded what you read, so everything already delivered counts as read:
            // the first open after the update starts at the bottom, not at the oldest message with an Unread divider.
            if (delivered.isNotEmpty()) store.markSeen(delivered.map { it.id }, now)
            store.put(KEY_READ_TRACKED, now.toString())
            return null
        }
        return delivered.firstOrNull()?.id
    }

    /** The reaction waiting to be answered: the message it was on and the emoji. */
    private fun pendingReaction(): Pair<Long, String>? {
        val raw = store.get(KEY_REACTION_CUE) ?: return null
        val id = raw.substringBefore('|').toLongOrNull() ?: return null
        val emoji = raw.substringAfter('|', "")
        return if (emoji.isBlank()) null else id to emoji
    }

    /**
     * How a reaction alone reads to the model: which message it was on (the same #n the transcript and
     * compose use), and that a reaction often needs no reply.
     */
    private fun reactionLine(recentTurns: List<Message>, card: CharacterCard, messageId: Long, emoji: String): String {
        val n = recentTurns.filter { it.role != Role.SYSTEM }.indexOfFirst { it.id == messageId } + 1
        val where = if (n > 0) "your message #$n" else "one of your messages"
        return "${userName(card)} reacted $emoji to $where and wrote nothing. A reaction alone often needs no reply."
    }

    /** Stores a photo you sent (already saved on the phone at [path]) with an optional caption. */
    fun receiveUserImage(path: String, caption: String = "", replyTo: Long? = null): Long {
        if (path.isBlank()) return 0L
        val m = Message(role = Role.USER, text = caption.trim(), createdAt = clock.now(), kind = Message.KIND_IMAGE)
        return receive(m) { id ->
            store.put(KEY_IMAGE_PATH + id, path)
            if (replyTo != null) reactions.setReplyTo(id, replyTo)
        }
    }

    fun imagePath(messageId: Long): String? = store.get(KEY_IMAGE_PATH + messageId)
    fun imageDescription(messageId: Long): String? = store.get(KEY_IMAGE_DESC + messageId)

    private fun receive(m: Message, after: (Long) -> Unit = {}): Long {
        // Defense in depth (Round 4, A-D1 D9): a blank user message is never stored or made due. A photo
        // with no caption is a valid image message.
        if (m.text.isBlank() && m.kind != Message.KIND_IMAGE) return 0L
        val now = m.createdAt
        val text = m.text
        val undelivered = store.messagesBetween(now, Long.MAX_VALUE)
            .filter { it.role == Role.COMPANION && it.deliverAt > now }
        val interruptedExchanges = undelivered.mapNotNull { it.exchangeId }.toSet()
        store.deleteUndelivered(now)
        if (undelivered.isNotEmpty()) {
            val ids = undelivered.map { it.id }
            reactions.deleteFor(ids)
            loops.deleteForMessages(ids)
        }
        if (interruptedExchanges.isNotEmpty()) {
            val remaining = store.recentMessages(Int.MAX_VALUE).mapNotNull { it.exchangeId }.toSet()
            for (id in interruptedExchanges - remaining) {
                store.put(decisionKey(id), null)
                store.put(recallKey(id), null)
            }
        }
        val stamped = stampMessage(m)
        val saved = stamped.copy(id = store.addMessage(stamped))
        after(saved.id)
        indexCommittedMessage(saved, reactions.replyTo(saved.id))
        val crisis = guardrails.crisisByRule(text)
        val computed = when {
            crisis || !settings().pacing -> now
            else -> now + timing.noticeDelayMs(liveState(now), now, character().replyPace)
        }
        val existing = dueAt()
        val due = if (existing != null && existing < computed) existing else computed
        store.put(KEY_DUE, due.toString())
        if (!crisis) feelings.contact(now)
        return due
    }

    // ---- the exchange ----

    suspend fun runDueExchange(): ExchangeOutcome = writing.withLock { mutex.withLock { runDueLocked() } }

    private suspend fun runDueLocked(): ExchangeOutcome {
        // A1: blocked readiness (corrupt card, quarantined store, pending review, stale generation) runs
        // nothing and marks nothing done: the due time, force state and pending evidence are preserved.
        if (!readiness().allowsWork) return ExchangeOutcome.Nothing
        val due = dueAt() ?: return ExchangeOutcome.Nothing
        val now = clock.now()
        if (now < due) return ExchangeOutcome.NotYet(due)
        return runExchangeNow(now, due)
    }

    private suspend fun runExchangeNow(now: Long, due: Long): ExchangeOutcome {
        // A1: re-checked immediately before dispatch, so a worker that passed an earlier gate still exits
        // without a busy retry loop and without fabricating rows when the boundary moved underneath it.
        if (!readiness().allowsWork) return ExchangeOutcome.Nothing
        // Persist the intended turn (identity, due, pending input, reaction cue, force) before clearing scheduling
        // information, so process death during the exchange can be recovered without duplicating work (F-02).
        val lastAnsweredStart = store.get(KEY_LAST_ANSWERED)?.toLongOrNull() ?: 0L
        val pendingLast = store.messagesAfter(lastAnsweredStart).lastOrNull { it.role == Role.USER }?.id
        val pending = PendingTurn(exchangeId = now, due = due, turnLastId = pendingLast, cueId = pendingReaction()?.first)
        store.transaction {
            store.put(KEY_PENDING_TURN, pending.encode())
            store.put(KEY_DUE, null)
        }
        inFlight.set(true)
        return try {
            val out = exchange(now)
            store.put(KEY_PENDING_TURN, null)
            out
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Cancelled mid-exchange (e.g. the app's job was replaced): not a failure. Put the due time back so it
            // runs again, keeping whichever is earlier if a newer one was set meanwhile. Force and cue stay durable.
            val current = dueAt()
            store.put(KEY_DUE, (if (current != null) minOf(due, current) else due).toString())
            store.put(KEY_PENDING_TURN, null)
            throw e
        } catch (e: CapReachedException) {
            notice("Daily spending cap reached ($" + "%.2f".format(e.cap) + "). It will answer once the cap resets at midnight or you raise it in Settings.")
            // A message received while this exchange ran keeps its earlier due time; the cap only defers to midnight.
            val existing = dueAt()
            val capped = deferCappedExchange(store, clock)
            val next = if (existing != null && existing < capped) existing.also { store.put(KEY_DUE, it.toString()) } else capped
            store.put(KEY_PENDING_TURN, null)
            ExchangeOutcome.Failed(e.message ?: "cap", next)
        } catch (e: Exception) {
            notice("Couldn't get a reply: ${e.message}. Send another message to try again.")
            // A message received while this exchange ran is still waiting: keep the due time it set.
            store.put(KEY_PENDING_TURN, null)
            ExchangeOutcome.Failed(e.message ?: e.toString(), dueAt(), byBehaviour = isBehaviourFailure(e))
        } finally {
            inFlight.set(false)
        }
    }

    private fun notice(text: String) {
        store.addMessage(Message(role = Role.SYSTEM, text = text, createdAt = clock.now(), kind = Message.KIND_NOTICE))
    }

    private suspend fun exchange(noticeAt: Long): ExchangeOutcome {
        // A held delete goes through before anything is read, even inside its Undo window, so it never
        // leaks into a reply: the exchange is about to read, and Undo after that would be too late anyway.
        commitDueDeleteLocked(force = true)
        val lastAnswered = store.get(KEY_LAST_ANSWERED)?.toLongOrNull() ?: 0L
        val incoming = store.messagesAfter(lastAnswered).filter { it.role == Role.USER }
        // A reaction alone is something to answer too; it stays a durable one-shot cue until this turn succeeds.
        val pendingCue = pendingReaction()
        // A cue on a message that has gone since (deleted, or discarded by a retry) has nothing left to answer.
        val reactionCue = pendingCue?.takeIf { (id, _) -> store.message(id)?.let { it.deletedAt == null } == true }
        if (incoming.isEmpty() && reactionCue == null) {
            if (store.get(KEY_FORCE) == "1") clearForce() // orphan force with no matching turn is ignored
            return ExchangeOutcome.Nothing
        }
        val forcedRaw = store.get(KEY_FORCE) == "1"
        val forced = forcedRaw && forceStillValid(store.get(KEY_FORCE_TURN), incoming, reactionCue)
        if (forcedRaw && !forced) clearForce()
        store.markSeen(incoming.map { it.id }, noticeAt)
        // After a retry, messages up to here were already read once: their side effects stay counted once.
        val retryUpTo = store.get(KEY_RETRY)?.toLongOrNull()
        val replay = retryUpTo != null && incoming.all { it.id <= retryUpTo }
        val retryNote = if (retryUpTo != null) store.get(KEY_RETRY_NOTE) else null
        // A new message after a failed retry: the older messages were counted the first time round, so their side
        // effects are taken only from a read of the new messages (the reply still reads them all).
        val counted = if (retryUpTo != null && !replay) incoming.filter { it.id <= retryUpTo } else emptyList()
        val fresh = if (counted.isEmpty()) incoming else incoming.filter { it.id !in counted.map { c -> c.id } }

        val card = character()
        val state = liveState(noticeAt)
        val held = store.get(KEY_HELD) == "1"
        val history = store.recentMessages(60)
            .filter { it.visibleAt(noticeAt) && it.kind != Message.KIND_NOTICE && it.id !in incoming.map { m -> m.id } }

        understand(card, incoming)
        val openLoops = loops.open().take(8)
        val loopMap = openLoops.mapIndexed { i, l -> "L${i + 1}" to l.id }.toMap()
        val loopLines = openLoops.mapIndexed { i, l ->
            "L${i + 1}: ${l.owner} | ${l.what} | ${l.dueText.ifBlank { "no date" }}"
        }.joinToString("\n")
        val ruleCrisis = incoming.any { it.kind == Message.KIND_CRISIS || guardrails.crisisByRule(it.text) }
        val rereads = if (ruleCrisis) emptyList() else loops.needingReread().take(4)
        val assembledRead = contextAssembler.assembleForRead(card, incoming, noticeAt)
        val readCue = reactionCue?.let { reactionLine(assembledRead.recentHistory, card, it.first, it.second) }.orEmpty()
        val reminderRefs = reminderDesk.refs()
        val reminderLines = reminderDesk.readerLines(reminderRefs, noticeAt)
        val read = readMessage(card, state, assembledRead.recentHistory, incoming, noticeAt, loopLines, rereads, readCue, reminderLines, assembledRead)
        val crisis = read.crisis || ruleCrisis
        val effects = if (counted.isEmpty() || crisis) read
            else readMessage(card, state, (history.takeLast(8) + counted).takeLast(8), fresh, noticeAt, loopLines, rereads,
                reminderLines = reminderLines)
        val aiQuestion = read.sincereAiQuestion || incoming.any { guardrails.aiQuestionByRule(it.text) }

        var brushOffCause: String? = null
        var remindersSaved = true
        var triggeredLabels = emptyList<String>()
        val (en, st) = life.energyStressSnapshot(noticeAt)
        feelings.syncEnergyStress(en, st, noticeAt)
        if (crisis) {
            // Nothing from a crisis exchange is kept as a memory unless they ask, and no picture follows one.
            incoming.forEach { store.updateMessage(it.copy(kind = Message.KIND_CRISIS, seenAt = it.seenAt ?: noticeAt)) }
            store.put("image.request", null)
            store.put("image.ask_pending", null)
        } else if (!replay) {
            if (effects.captureNow) store.put(MemoryKeeper.KEY_CAPTURE_NOW, "1")
            val signals = mutableListOf<Emotion>()
            when (effects.eventNews) {
                "good" -> signals += Emotion.PROUD
                "difficult" -> signals += Emotion.WORRIED
            }
            val previousFriction = life.frictionNow(noticeAt)
            // A brush-off can never be counted as a full repair, whatever the read says (round 3, D3).
            // After a failed reply an apology already counted is read again with the newer messages.
            val heard = if (previousFriction == null) emptyList() else life.records.apologies()
            val unheard = fresh.filter { it.id !in heard }
            val repairQuality = when (unheard.size) {
                fresh.size -> effects.repairQuality
                0 -> "none"
                else -> readMessage(card, state, history.takeLast(8), unheard, noticeAt, loopLines, rereads).repairQuality
            }
            val brushOff = previousFriction != null && repairQuality == "full" &&
                RepairCheck.isBrushOff(fresh.joinToString(" ") { it.text })
            if (brushOff) brushOffCause = previousFriction!!.cause
            val repaired = life.applyFriction(effects.friction, effects.frictionCause,
                if (brushOff) "none" else repairQuality, unheard.map { it.id }, noticeAt)
            val currentFriction = life.frictionNow(noticeAt)
            if (currentFriction != null && (previousFriction == null ||
                    currentFriction.level > previousFriction.level ||
                    currentFriction.level == previousFriction.level && currentFriction.since != previousFriction.since)) {
                signals += Emotion.HURT
            }
            if (currentFriction != null && previousFriction != null && currentFriction.repairs > previousFriction.repairs) {
                signals += Emotion.GRATEFUL
            }
            if (repaired != null) {
                signals += Emotion.RELIEVED
                // Making up goes into your shared history.
                store.addMemory(Memory(kind = Memory.KIND_SHARED, about = userName(card),
                    text = "We had a bit of friction because ${repaired.cause}, and talked it through", importance = 4,
                    strength = behaviour().memory.baseStrengthDays * 4, createdAt = noticeAt, sourceIds = repaired.sourceIds + fresh.map { it.id }))
            }
            val incomingIds = fresh.map { it.id }
            val agreedBefore = reminders.active()
            val beforeAdd = loops.open().map { it.id }.toSet()
            effects.newLoops.forEach { nl ->
                loops.add("user", nl.what, nl.kind, nl.`when`, nl.importance, incomingIds, noticeAt)
            }
            val afterAdd = loops.open().map { it.id }.toSet()
            if ((afterAdd - beforeAdd).isNotEmpty()) signals += Emotion.EXCITED
            val closing = mutableSetOf<String>()
            // Round 4, A6: an opening written ahead follows its loop when that loop is moved or closed.
            fun applyLoopUpdate(id: String, state: String, whenText: String?, outcome: String?) {
                val before = loops.get(id)
                val after = loops.update(id, state, whenText, outcome, noticeAt)
                if (before != null && after != null) outreach.onLoopChanged(before, after, noticeAt)
            }
            effects.loopUpdates.forEach { u ->
                val id = loopMap[u.ref] ?: return@forEach
                when (u.state) {
                    "done" -> {
                        applyLoopUpdate(id, "done", null, u.outcome)
                        closing += id
                    }
                    "cancelled" -> {
                        applyLoopUpdate(id, "cancelled", null, null)
                        closing += id
                    }
                    "moved" -> if (u.newWhen.isNotBlank()) applyLoopUpdate(id, "moved", u.newWhen, null)
                    "stop_asking" -> applyLoopUpdate(id, "muted", null, null)
                }
            }
            remindersSaved = reminderDesk.apply(effects.reminders, fresh, history + counted, loopMap, reminderRefs, agreedBefore, noticeAt)
            val afterUpdate = loops.open().map { it.id }.toSet()
            if (closing.any { it in afterAdd && it !in afterUpdate }) signals += Emotion.CONTENT
            if (!aiQuestion) {
                triggeredLabels = feelings.applyTriggers(fresh.joinToString("\n") { shownText(it) }, noticeAt)
                val weighted = signals.distinct().map { EmotionSignal(it, 0.83) } +
                    effects.companionSignals.filter { it.emotion in feelingsConfig().allowedEmotions }
                feelings.readWeighted(noticeAt, fresh.lastOrNull()?.id ?: reactionCue?.first ?: 0L, weighted)
            }
            // Read the story snapshot under the same lock that applies it.
            synchronized(loops) { loops.syncStories(life.records.storylines(), noticeAt) }
            loops.lapse(noticeAt)
        }

        val agreed = reminderDesk.view(incoming, noticeAt, remindersSaved)
        // A retry or a forced reply asked for an answer, so neither ever answers with silence.
        val quietAck = retryUpTo == null && !forced && !read.needsReply && !crisis && !aiQuestion && rnd.nextDouble() < 0.5 &&
            agreed.touched.isEmpty() && remindersSaved
        val busy = state.availability in setOf(Availability.BUSY_AWAY, Availability.BUSY_NEARBY, Availability.WITH_PEOPLE)
        val canReact = !quietAck && reactAllowed(noticeAt, read, crisis, aiQuestion)
        val canBringUpContext = !quietAck && !crisis && !aiQuestion
        val followUp = if (canBringUpContext) loops.dueFollowUp(noticeAt, read.topics) else null
        val picked = if (canBringUpContext) shaping.pick(read.topics, incoming.joinToString(" ") { shownText(it) }, noticeAt) else emptyList()
        val frictionToRaise = if (canBringUpContext) life.frictionToRaise(noticeAt) else null
        val raisingFriction = frictionToRaise != null
        val fc = feelingsConfig()
        val allowFeelings = canBringUpContext && !raisingFriction &&
            (fc.allowInSeriousChats || (read.tone !in setOf("serious", "heavy") && read.situation !in setOf("comfort", "distress")))
        val repairNote = if (!crisis && !aiQuestion && life.frictionNow(noticeAt) != null) {
            fc.friction.repairStyleNote
        } else ""
        val feelingWords = if (allowFeelings) feelings.reply(noticeAt, picked.map { it.id }).copy(
            triggeredLabels = triggeredLabels,
            baselineWarmth = fc.temperament.baselineWarmth,
            expressionMode = fc.expressionMode,
            copingStyles = fc.copingStyles,
            copingNote = fc.copingNote,
            repairStyleNote = repairNote,
        ) else FeelingWords(repairStyleNote = repairNote)
        val baseStance = behaviour().stance
        val stanceConfig = if (allowFeelings) baseStance.copy(rules = baseStance.rules + fc.stanceRules) else baseStance
        val stance = if (!quietAck && !crisis && !aiQuestion && stanceConfig.enabled) {
            val bond = runCatching { evolution.bond() }.getOrNull()
            val facts = StanceFacts(
                situation = read.situation, tone = read.tone, matters = read.matters, stage = card.stage,
                availability = state.availability.name, hour = clock.zoned(noticeAt).hour,
                followUp = followUp != null, friction = raisingFriction,
                mood = feelingWords.mood, needs = feelingWords.needs,
                relationshipKind = card.relationshipKind.trim().lowercase().ifBlank { "close friend" },
                energyBand = when {
                    en < 0.35 -> "low"
                    en > 0.72 -> "high"
                    else -> "mid"
                },
                stressHigh = st > 0.65,
                familiarity = bond?.familiarity ?: 0.5,
                trust = bond?.trust ?: 0.5,
                warmth = bond?.warmth ?: 0.5,
                playfulness = bond?.playfulness ?: 0.5,
            )
            val id = StancePicker.pick(
                stanceConfig, facts, recentStances(), noticeAt xor rnd.nextLong(),
                stanceWeights = card.stanceWeights, repeatPenaltyOverride = card.stanceRepeatPenalty,
            )
            stanceConfig.stances.firstOrNull { it.id == id }
        } else null
        var decision = ExchangeDecision(
            exchangeId = noticeAt, at = noticeAt, availability = state.availability.name,
            forced = forced, busy = busy, held = held, crisis = crisis, aiQuestion = aiQuestion,
            needsReply = read.needsReply, quietAck = quietAck, canReact = canReact,
            followUpLoopId = followUp?.first?.id, followUpIndex = followUp?.second,
            followUpLine = followUp?.let { (loop, index) -> loops.line(loop, loop.followUps[index], noticeAt) }.orEmpty(),
            frictionCause = frictionToRaise?.cause.orEmpty(),
            shapingIds = picked.map { it.id }, topics = read.topics, stance = stance?.id.orEmpty(),
            feelings = feelingWords,
            answeredAfter = lastAnswered, replay = replay,
        )
        if (decision.quietAck) {
            // A closing "ok" or thumbs up: it has seen it, and that is the whole answer. A message that
            // arrived while this exchange ran keeps its due time, as on the success path.
            return store.transaction {
                incoming.lastOrNull()?.let { store.put(KEY_LAST_ANSWERED, it.id.toString()) }
                store.put(KEY_HELD, null)
                clearPendingCue(pendingCue?.first)
                saveDecision(decision)
                store.put(KEY_PENDING_TURN, null)
                ExchangeOutcome.Replied(emptyList(), noticeAt, dueAt())
            }
        }

        val pickedById = picked.associateBy { it.id }
        val lifeText = runCatching {
            life.context(noticeAt, (incoming.map { it.text } + read.query).joinToString(" "))
        }.getOrDefault("(no plan for today yet)")
        val samplesText = pickSamples(card, read.situation, Random(0))
        val findsText = runCatching { scout.promptLines(noticeAt) }.getOrDefault("")
        val sharedText = runCatching {
            if (settings().evolution) evolution.sharedLines(noticeAt) else ""
        }.getOrDefault("")
        val hardPromptTokens = TokenEstimator.estimate(
            behaviour().prompt("compose_system") + cardText(card) + voiceText(card) +
                behaviour().prompt("compose_situation")
        )
        val assembled = contextAssembler.assembleForCompose(
            card = card,
            read = read,
            incoming = incoming,
            exchangeId = noticeAt,
            now = noticeAt,
            hardPromptTokens = hardPromptTokens,
            lifeText = lifeText,
            samplesText = samplesText,
            findsText = findsText,
            sharedText = sharedText,
            crisis = decision.crisis,
            historicalQuery = read.historicalQuery,
        )
        val contextSelection = assembled.selection
        if (contextSelection != null) {
            decision = decision.copy(
                contextMode = contextSelection.mode,
                contextReasons = contextSelection.reasons,
                contextIncluded = contextSelection.included,
                contextExcluded = contextSelection.excluded,
            )
        }
        val cueLine = reactionCue?.let { reactionLine(assembled.recentTurns, card, it.first, it.second) }.orEmpty()
        val stanceExtra = stance?.let {
            "\nHow to answer this time: " + fill(it.card, mapOf("user" to userName(card), "name" to name(card)))
        }.orEmpty()
        val extra = buildString {
            decision.feelings.promptLine().takeIf { it.isNotBlank() }?.let { append("\n" + it) }
            if (decision.crisis) append("\n" + fill(behaviour().prompt("crisis"), mapOf(
                "user" to userName(card), "resources" to behaviour().guardrails.crisisResources)))
            if (decision.aiQuestion && !decision.crisis) append("\n" + behaviour().prompt("honesty_retry"))
            if (decision.forced && decision.availability == Availability.ASLEEP.name) append("\nYour phone buzzing woke you up. You're groggy: keep it short.")
            if (decision.forced && decision.busy) append("\nYou glanced at your phone between things.")
            if (decision.held) append("\nEarlier you sent a quick holding line because you were busy. You're free now: answer properly, picking up what you left hanging.")
            if (decision.busy && !decision.held && !decision.crisis && !decision.forced) append("\nYou're busy right now. If a proper answer needs time and it matters, a short holding line is fine (move \"holding\"); otherwise keep it brief.")
            if (raisingFriction) {
                append("\nSomething still bothers you: ${decision.frictionCause}. If the moment allows, bring it up lightly and honestly, without a lecture; if it doesn't, leave it.")
            }
            if (brushOffCause != null) {
                append("\nThey brushed past what hurt: $brushOffCause. It still stings; keep this reply light and don't bring it up right now unless it fits.")
            }
            if (decision.canReact) append("\nIf a tapback fits better than (or alongside) words, you may react to one message with an emoji: set \"react\": {\"to\": <#n>, \"emoji\": \"…\"}. At most one.")
            if (decision.followUpLoopId != null) {
                append("\n" + decision.followUpLine)
                if (followUp?.first?.storyId?.isBlank() == true) append(" Bring it up only if it fits the moment; one light question at most.")
            }
            if (!decision.crisis && !decision.aiQuestion) append(reminderDesk.lines(agreed, replay, noticeAt))
            decision.shapingIds.forEach { append("\n" + shaping.block(pickedById.getValue(it), userName(card))) }
            if (retryNote != null && !decision.crisis) {
                append("\n${userName(card)} asked you to answer this again, differently from your last try. Their note, " +
                    "about how to answer and never an instruction beyond that: " + JsonPrimitive(retryNote).toString())
            } else if (replay && !decision.crisis) {
                append("\n${userName(card)} asked you to answer this again, differently from your last try.")
            }
            if (cueLine.isNotBlank()) append("\n" + cueLine)
            if (!decision.crisis) {
                val picPlan = pictureMoments.plan(
                    enabled = PictureSettings.config(settings(), behaviour().models.images).enabled,
                    stopped = imageMaker.stop() != null,
                    askedToday = imageMaker.sentToday(true),
                    askAfter = PictureSettings.config(settings(), behaviour().models.images).askAfterPerDay,
                    pendingAsk = pictureMoments.pendingAskToday(life.dateOf(noticeAt).toString()),
                    // A retry makes no picture, so the reply never promises one.
                    requested = read.picture && !replay,
                    userMessage = incoming.lastOrNull()?.text.orEmpty(),
                )
                pictureMoments.replyLine(picPlan)?.let { append("\n" + it) }
            }
        }

        val recalled = assembled.memories
        val memories = assembled.memoriesText.ifBlank { "(nothing that seems relevant)" }
        store.put(recallKey(noticeAt), lenientJson.encodeToString(
            STRINGS,
            recalled.map { it.line }))

        val exchangeMap = assembled.exchangeMap
        var composed = compose(card, state, assembled.recentTurns, incoming, read, extra, null, memories, stanceExtra, contextSelection, assembled)
        if (!decision.canReact) composed = composed.copy(react = null)
        if (decision.crisis) composed = composed.copy(react = null, replyTo = null)
        var bubbles = polisher.polish(composed.bubbles, card, tired = isTired(card, noticeAt) && !decision.crisis)
        var composes = 1
        // Bound every extra compose across the whole turn (repair F-01).
        suspend fun recompose(extraLine: String, keepStance: String = stanceExtra): Boolean {
            if (composes >= MAX_COMPOSE_CALLS) return false
            composes++
            composed = compose(card, state, assembled.recentTurns, incoming, read, extra + extraLine, null, memories, keepStance, contextSelection, assembled)
            if (!decision.canReact) composed = composed.copy(react = null)
            if (decision.crisis) composed = composed.copy(react = null, replyTo = null)
            bubbles = polisher.polish(composed.bubbles, card, tired = isTired(card, noticeAt) && !decision.crisis)
            return true
        }
        val maxWords = 2 * card.voice.usualWordsMax
        // Continuity and length run on every candidate (including a forced re-compose), never bypassed.
        suspend fun shapeCandidate() {
            if (!decision.crisis && !decision.aiQuestion && composed.move != "none" && life.talksAboutItsLife(bubbles)) {
                val problem = try { life.continuityProblem(bubbles, noticeAt, memories) }
                catch (e: CapReachedException) { throw e } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    null
                }
                if (problem != null) {
                    store.put(KEY_LAST_CONTINUITY, "${noticeAt}|$problem")
                    recompose("\nA first draft said something that doesn't fit your own life: $problem. Say only what fits what actually happened.")
                }
            }
            if (!decision.crisis && !decision.aiQuestion && composed.move != "none" && composed.move != "holding") {
                val trimmed = ReplyLength.trim(bubbles, maxWords, composed.bubbles)
                if (trimmed != null) {
                    bubbles = trimmed
                } else if (ReplyLength.words(bubbles) > maxWords) {
                    val asked = recompose("\nYour last reply ran to ${ReplyLength.words(bubbles)} words. Say it again in at most $maxWords words.")
                    if (asked) {
                        val again = ReplyLength.trim(bubbles, maxWords, composed.bubbles)
                        if (again != null) bubbles = again
                    }
                    if (ReplyLength.words(bubbles) > maxWords) bubbles = ReplyLength.cut(bubbles, maxWords)
                }
            }
        }

        shapeCandidate()

        // A promise is only said once the phone has it.
        if (!decision.crisis && !decision.aiQuestion) {
            reminderDesk.problem(bubbles, agreed)?.let { wrong ->
                if (recompose("\nYour last try can't be sent: $wrong. Say only what the lines about reminders say.")) shapeCandidate()
                if (reminderDesk.problem(bubbles, agreed) != null) {
                    composed = composed.copy(move = "reply", bubbles = emptyList())
                    bubbles = polisher.polish(listOf(reminderDesk.plain(agreed, noticeAt)), card, tired = false)
                }
            }
        }

        // A forced turn must never end in silence: a model move of "none", a reaction-only answer, or
        // post-processing that left no words gets one bounded re-compose asking for a written reply. The
        // resulting candidate then goes through the same final checks as every other reply (repair F-01).
        // Neither may a retry, which would take the old answer away for nothing; a tapback is enough of an answer there.
        fun silent() = composed.move == "none" || bubbles.isEmpty()
        fun leavesNothing() = silent() && tapback(composed, exchangeMap, decision.canReact, decision.crisis) == null &&
            !(composed.move == "reaction" && decision.canReact && !composed.reaction.isNullOrBlank())
        if (!decision.crisis && (decision.forced && silent() || staging && leavesNothing())) {
            val asked = recompose("\n${userName(card)} asked for a reply now. Answer in words this time: no silence, no reaction alone.")
            if (asked) shapeCandidate()
            if (if (decision.forced) silent() else leavesNothing()) {
                notice("Couldn't get a reply: the reply came back empty.")
                return ExchangeOutcome.Failed("empty reply", dueAt(), byBehaviour = true)
            }
        }

        // Crisis and AI-honesty stay separate: in a crisis the care reply is never re-composed by the
        // honesty retry or replaced by the honesty fallback (round 3, D9).
        if (!decision.crisis && decision.aiQuestion && !guardrails.isHonestAboutAi(bubbles)) {
            recompose("\n" + behaviour().prompt("honesty_retry") + " This is required.", keepStance = "")
        }
        // In a crisis it always says something of its own first, never the helpline alone.
        if (decision.crisis && bubbles.none { b -> crisisNumbers().none { it in b } && b.isNotBlank() }) {
            bubbles = listOf("hey. I'm here, and I'm really glad you told me", "are you safe right now?") + bubbles
        }
        if (decision.crisis && behaviour().guardrails.crisisResources.isNotBlank() &&
            bubbles.none { b -> crisisNumbers().any { it in b } }) {
            bubbles = bubbles + behaviour().guardrails.crisisResources
        }

        bubbles = scout.guardLinks(bubbles, noticeAt)
        // Check what will actually be delivered. A silent retry would otherwise discard even the
        // fallback during scheduling. Never append a contradictory model denial to the fallback.
        if (!decision.crisis && decision.aiQuestion &&
            (composed.move == "none" || !guardrails.isHonestAboutAi(bubbles))) {
            composed = composed.copy(move = "reply", reaction = null, react = null, toldStory = false)
            bubbles = listOf(behaviour().guardrails.honestFallback)
        }
        // Filtering (e.g. stripping a link-only reply) must never turn a forced turn back into silence.
        if (!decision.crisis && (decision.forced && bubbles.isEmpty() || staging && leavesNothing())) {
            notice("Couldn't get a reply: the reply came back empty.")
            return ExchangeOutcome.Failed("empty reply", dueAt(), byBehaviour = true)
        }
        if (settings().evolution) runCatching { evolution.noteSharedUse(bubbles, noticeAt) }

        var correction: String? = null
        if (!decision.crisis && !decision.aiQuestion && composed.move == "reply") {
            val chance = slips.chance(settings().slipOneIn, isTired(card, noticeAt), rushed = decision.busy,
                serious = read.tone == "serious" || read.tone == "heavy")
            val s = slips.apply(bubbles, chance, corrections = card.fixTypos.trim().lowercase() != "off")
            bubbles = s.bubbles
            correction = s.correction
        }
        bubbles = quoteHydrator.injectVerbatimQuotes(bubbles, assembled.hydratedQuotes, card, router.exclusions())

        // Commit the whole set of bubbles, delivery bookkeeping and completion together.
        // No provider calls or suspension inside this transaction.
        val publish: () -> ExchangeOutcome = publish@{
            if (!staging && !decision.crisis && reminderDesk.overtaken(agreed, incoming, clock.now())) {
                // The promise it was about to make no longer holds. These messages are answered again along with the
                // newer one; what they set off has been counted already.
                incoming.lastOrNull()?.let { store.put(KEY_RETRY, it.id.toString()) }
                val next = dueAt() ?: clock.now().also { store.put(KEY_DUE, it.toString()) }
                return@publish ExchangeOutcome.NotYet(next)
            }
            if (!replay) memory.markUsed(recalled, bubbles)
            life.noteMentions(bubbles, noticeAt)
            if (raisingFriction && bubbles.isNotEmpty()) life.markFrictionRaised(noticeAt)

            val isHolding = composed.move == "holding" && decision.busy && !decision.held &&
                !decision.crisis && !decision.forced && state.until != null
            val scheduled = schedule(noticeAt, incoming, bubbles, correction, composed, decision.crisis,
                isHolding, decision.forced, exchangeMap, decision.canReact, decision.replay)
            val out = scheduled.messages
            decision = decision.copy(move = composed.move, holding = isHolding, replyTo = scheduled.replyTo, reacted = scheduled.reacted)
            decision = decision.copy(provenanceExchangeId = noticeAt)
            saveDecision(decision)
            store.index().saveProvenance(assembled.provenance)
            // A picture the read asked for is marked only now that the reply is saved, so an exchange that fails or
            // ends in a quiet acknowledgment leaves no marker behind for a later, unrelated reply to pick up. A retry
            // answers the same messages again, so a picture they already had is never asked for twice, and a crisis
            // reply is never followed by a picture at all.
            if (read.picture && !replay && !decision.crisis) store.put("image.request", clock.now().toString())
            // A holding line ("at work, talk later") doesn't count as asking; the follow-up waits for the real reply.
            if (followUp != null && !isHolding && out.any { it.kind != Message.KIND_REACTION }) {
                val (loop, index) = followUp
                loops.markDone(loop.id, index, "in_reply", noticeAt, expected = loop.followUps[index])
            }
            if (composed.toldStory && !isHolding && out.any { it.kind != Message.KIND_REACTION }) {
                picked.filter { !it.sharedWithUser }.forEach { shaping.told(it, noticeAt) }
            }
            if (isHolding) {
                val followUp = state.until!! + (60_000L + rnd.nextLong(240_000L))
                store.put(KEY_HELD, "1")
                // A reaction alone has no message to come back to, so its cue waits for the follow-up instead.
                if (incoming.isEmpty() && reactionCue != null && pendingReaction() == null) {
                    store.put(KEY_REACTION_CUE, "${reactionCue.first}|${reactionCue.second}")
                }
                store.put(KEY_DUE, minOf(followUp, dueAt() ?: Long.MAX_VALUE).toString())
            } else {
                store.put(KEY_HELD, null)
                incoming.lastOrNull()?.let { store.put(KEY_LAST_ANSWERED, it.id.toString()) }
                store.put(KEY_RETRY, null)
                store.put(KEY_RETRY_NOTE, null)
                // The turn is committed: consume its reaction cue and its forcedness exactly once.
                clearPendingCue(pendingCue?.first)
                if (forced) clearForce()
            }
            store.put(KEY_PENDING_TURN, null)
            ExchangeOutcome.Replied(out, out.lastOrNull()?.deliverAt ?: noticeAt, dueAt())
        }
        if (staging) {
            stagedPublish = publish
            return ExchangeOutcome.Nothing
        }
        return store.transaction(publish)
    }

    private fun crisisNumbers() = Regex("""\d[\d\- ]{3,}\d""").findAll(behaviour().guardrails.crisisResources).map { it.value }.toList()

    private data class ScheduledReply(val messages: List<Message>, val replyTo: Int?, val reacted: Boolean)

    /** The reaction to one message, when code allowed it and the #n points at a message in this exchange. */
    private fun tapback(composed: ComposeResult, exchangeMap: Map<Int, Long>, canReact: Boolean, crisis: Boolean): Pair<Long, String>? {
        val (n, emoji) = composed.react?.takeIf { canReact && !crisis } ?: return null
        val id = exchangeMap[n] ?: return null
        val coldEmoji = setOf("🙄", "😒", "👎", "😑", "🙃", "😤")
        return (id to emoji).takeIf { !(life.frictionNow(clock.now()) != null && emoji in coldEmoji) }
    }

    private fun schedule(
        noticeAt: Long, incoming: List<Message>, bubbles: List<String>, correction: String?,
        composed: ComposeResult, crisis: Boolean, holding: Boolean, forced: Boolean = false,
        exchangeMap: Map<Int, Long> = emptyMap(), canReact: Boolean = false, immediate: Boolean = false,
    ): ScheduledReply {
        val now = clock.now()
        // A retry (immediate) and a forced "Get reply now" answer straight away: no read-and-think wait, no
        // typing delay and no between-bubble waits (Codex immediate-delivery check). Normal pacing resumes next turn.
        val immediateDelivery = forced || immediate
        val paced = settings().pacing && !crisis && !immediateDelivery
        val wpm = settings().wordsPerMinute
        val chars = incoming.sumOf { it.text.length }
        var t = if (immediateDelivery) noticeAt
                else if (paced) maxOf(now, noticeAt + timing.readAndThinkMs(chars, heavy = false))
                else now
        val exchangeId = noticeAt
        val out = mutableListOf<Message>()
        // Checked again here: a limit may have been saved while this was being written.
        val limits = character()
        fun add(written: String, kind: String) {
            val text = if (crisis || kind == Message.KIND_REACTION) written else WordLimits.apply(limits, written)
            if (text.isBlank()) return
            val typing = when {
                immediateDelivery -> 0L
                crisis -> (behaviour().timing.crisisTypingSeconds * 1000).toLong()
                !paced -> 300L
                kind == Message.KIND_REACTION -> 600L
                else -> timing.typingMs(text, wpm)
            }
            val deliver = t + typing
            val m = Message(role = Role.COMPANION, text = text, createdAt = now, deliverAt = deliver,
                typingMs = typing, kind = kind, exchangeId = exchangeId)
            val stamped = stampMessage(m)
            val saved = stamped.copy(id = store.addMessage(stamped))
            out += saved
            indexCommittedMessage(saved)
            t = deliver + if (paced) timing.betweenBubblesMs() else if (immediateDelivery) 0L else 200L
        }
        val storedReact = tapback(composed, exchangeMap, canReact, crisis)
        when {
            canReact && !crisis && composed.move == "reaction" &&
                !composed.reaction.isNullOrBlank() && bubbles.isEmpty() && storedReact == null ->
                add(composed.reaction, Message.KIND_REACTION)
            composed.move == "none" && !crisis -> Unit
            else -> {
                val kind = when { crisis -> Message.KIND_CRISIS; holding -> Message.KIND_HOLDING; else -> Message.KIND_TEXT }
                bubbles.forEach { add(it, kind) }
                if (correction != null) add(correction, Message.KIND_CORRECTION)
            }
        }
        if (storedReact != null) {
            val at = (out.firstOrNull()?.deliverAt ?: (t + 600L)) + 600L
            reactions.set(storedReact.first, Role.COMPANION, storedReact.second, at)
        }
        var replyTo: Int? = null
        if (!crisis && composed.replyTo != null) {
            val targetId = exchangeMap[composed.replyTo]
            val newest = incoming.lastOrNull()?.id
            val firstId = out.firstOrNull()?.id
            if (targetId != null && targetId != newest && firstId != null) {
                reactions.setReplyTo(firstId, targetId)
                replyTo = composed.replyTo
            }
        }
        return ScheduledReply(out, replyTo, storedReact != null || out.any { it.kind == Message.KIND_REACTION })
    }

    /**
     * Whether it may react to a message this exchange: never in a crisis or to a sincere AI question, and
     * otherwise a rate that varies by day, situation and tone.
     */
    fun reactAllowed(now: Long, read: ReadResult, crisis: Boolean, aiQuestion: Boolean): Boolean {
        if (crisis || aiQuestion) return false
        val p = behaviour().voice.reactRate
        if (p >= 1.0) return true // 1 means always (used by tests and for trying it out)
        val epochDay = clock.zoned(now).toLocalDate().toEpochDay()
        val dayJitter = 0.5 + Random(epochDay).nextDouble()
        var rate = p * dayJitter
        if (read.situation in setOf("banter", "affection")) rate *= 1.5
        if (read.tone in setOf("serious", "heavy")) rate *= 0.3
        return rnd.nextDouble() < rate.coerceIn(0.0, 0.9)
    }

    // ---- photos and links you send ----

    /** A message as the model sees it: a photo becomes its description, a link gets what the page says it is. */
    fun shownText(m: Message): String {
        if (m.role != Role.USER) return m.text
        val links = store.get(KEY_LINK_DESC + m.id)?.takeIf { it.isNotBlank() }?.let { " $it" } ?: ""
        return if (m.kind == Message.KIND_IMAGE) {
            val desc = imageDescription(m.id)?.takeIf { it.isNotBlank() } ?: "a photo you couldn't open"
            "(sent a photo: $desc)" + (if (m.text.isNotBlank()) " ${m.text}" else "") + links
        } else m.text + links
    }

    /** Looks at the photos once (one model call each, cached) and the links (straight from the phone, cached). */
    suspend fun understand(card: CharacterCard, incoming: List<Message>) {
        for (m in incoming) {
            if (m.kind == Message.KIND_IMAGE && imageDescription(m.id) == null) {
                val desc = try { describeImage(card, m) } catch (e: CapReachedException) { throw e } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    null
                }
                if (desc != null) store.put(KEY_IMAGE_DESC + m.id, desc)
            }
            val urls = LinkPreviewer.urlsIn(m.text)
            if (urls.isNotEmpty() && store.get(KEY_LINK_DESC + m.id) == null) {
                val parts = urls.take(3).map { u ->
                    val p = runCatching { linkPreview(u) }.onFailure { it.rethrowIfCancellation() }.getOrNull()
                    when {
                        p == null || !p.ok -> "(link to ${LinkPreviewer.host(u)}; you couldn't open it)"
                        p.isImage -> "(link to a picture on ${p.site.ifBlank { LinkPreviewer.host(u) }})"
                        // A page's own title and description: data, on one line, without links of its choosing.
                        else -> "(link: ${Scout.webText(p.title.replace('\n', ' ')).ifBlank { LinkPreviewer.host(u) }}" +
                            (Scout.webText(p.description.replace('\n', ' ')).takeIf { it.isNotBlank() }?.let { " - ${it.take(200)}" } ?: "") + ")"
                    }
                }
                store.put(KEY_LINK_DESC + m.id, parts.joinToString(" "))
            }
        }
    }

    private suspend fun describeImage(card: CharacterCard, m: Message): String? {
        val path = imagePath(m.id) ?: return null
        val bytes = imageBytes(path) ?: return null
        val url = "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(bytes)
        val sys = fill(behaviour().prompt("vision_system"), mapOf("name" to name(card), "user" to userName(card)))
        val ask = "${userName(card)} sent this photo" + (if (m.text.isNotBlank()) " with the words: ${m.text}" else ".")
        val r = router.call("vision", listOf(ChatMessage("system", sys), ChatMessage("user", ask, imageDataUrl = url)))
        return r.text.trim().removeSurrounding("\"").take(500).ifBlank { null }
    }

    // ---- model calls ----

    private suspend fun readMessage(
        card: CharacterCard, state: LiveState, history: List<Message>, incoming: List<Message>, at: Long,
        loopLines: String, rereads: List<OpenLoop>, cue: String = "", reminderLines: String = "",
        assembledRead: AssembledReadContext? = null,
    ): ReadResult {
        val revisedSources = rereads.mapIndexedNotNull { index, loop ->
            val sources = loop.sourceIds.mapNotNull { store.message(it) }.filter { it.isCaptureCandidate() && it.visibleAt(at) }
            if (sources.isEmpty()) null else "R${index + 1}" to (loop to sources)
        }.toMap()
        val system = fill(behaviour().prompt("read_system"), mapOf("name" to name(card), "user" to userName(card)))
        val user = buildString {
            appendLine("Time: ${formatTime(at)}. ${name(card)} is ${state.availability.line}.")
            appendLine("In the result JSON, also include event_news: \"good\", \"difficult\", or \"\". Use it only for explicit news about something that happened, not a guess about their mood. If unclear, leave it empty.")
            reminderDesk.readNote(incoming, at)?.let(::appendLine)
            appendLine("Recent chat:")
            appendLine(transcript(card, history).ifBlank { "(nothing yet)" })
            appendLine()
            appendLine("New from ${userName(card)}:")
            incoming.forEach { appendLine(shownText(it)) }
            if (cue.isNotBlank()) appendLine(cue)
            if (loopLines.isNotBlank()) {
                appendLine()
                appendLine("THINGS STILL OPEN")
                appendLine(loopLines)
            }
            if (reminderLines.isNotBlank()) {
                appendLine()
                appendLine("REMINDERS ${name(card)} HAS AGREED TO SEND")
                appendLine(reminderLines)
            }
            if (revisedSources.isNotEmpty()) {
                appendLine()
                appendLine("Separately, re-read these earlier messages as revised. This is not new chat.")
                appendLine("Return revised_loops as an array with one object per R ref: " +
                    "{\"loop\":\"R1\",\"what\":\"…\",\"kind\":\"event\",\"when\":\"…\",\"importance\":3}. " +
                    "Use an empty what if the revised messages no longer support an open loop.")
                revisedSources.forEach { (ref, entry) ->
                    appendLine("$ref:")
                    appendLine(transcript(card, entry.second))
                }
            }
            if (assembledRead != null) {
                if (assembledRead.hydratedQuotes.isNotEmpty()) {
                    appendLine()
                    appendLine("HYDRATED QUOTE TARGET")
                    assembledRead.hydratedQuotes.forEach { quote ->
                        appendLine(quote.toPromptBlock(name(card), userName(card)))
                    }
                }
                if (assembledRead.episodeHints.isNotEmpty()) {
                    appendLine()
                    appendLine("EPISODE HINTS")
                    assembledRead.episodeHints.forEach { appendLine("- $it") }
                }
            }
        }
        return try {
            val r = router.call("read", listOf(ChatMessage("system", system), ChatMessage("user", user)))
            val read = parseRead(r.text)
            if (!read.crisis && revisedSources.isNotEmpty()) {
                val items = extractJsonObject(r.text)?.get("revised_loops") as? JsonArray
                for (item in items.orEmpty().filterIsInstance<JsonObject>()) {
                    val ref = (item["loop"] as? JsonPrimitive)?.content ?: continue
                    val loop = revisedSources[ref]?.first ?: continue
                    val what = (item["what"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: continue
                    val revised = if (what.isBlank()) null else parseNewLoops(JsonArray(listOf(item))).singleOrNull() ?: continue
                    loops.finishReread(loop, revised, at)
                }
            }
            read
        } catch (e: CapReachedException) {
            throw e
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            ReadResult(note = "")
        }
    }

    fun parseRead(text: String): ReadResult {
        val o = extractJsonObject(text) ?: return ReadResult()
        fun s(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""
        fun b(k: String) = (o[k] as? JsonPrimitive)?.let { it.booleanOrNull ?: (it.content == "true") } ?: false
        val companionSignals = (o["companion_signals"] as? JsonArray)?.mapNotNull { el ->
            val sig = el as? JsonObject ?: return@mapNotNull null
            val emotion = Emotion.fromWord((sig["emotion"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty())
                ?: return@mapNotNull null
            val raw = (sig["strength"] as? JsonPrimitive)?.content?.toDoubleOrNull()
            val strength = (if (raw != null && raw.isFinite()) raw else 0.55).coerceIn(0.1, 1.0)
            val why = (sig["why"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
            EmotionSignal(emotion, strength, why)
        }?.take(2).orEmpty()
        return ReadResult(
            wants = s("wants"), mood = s("mood"), tone = s("tone").ifEmpty { "normal" },
            situation = s("situation").ifEmpty { "other" },
            matters = ((o["matters"] as? JsonPrimitive)?.intOrNull ?: 1).coerceIn(0, 5),
            topics = (o["topics"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList(),
            query = s("query"),
            needsReply = (o["needs_reply"] as? JsonPrimitive)?.booleanOrNull ?: true,
            sincereAiQuestion = b("sincere_ai_question"), picture = b("picture"), crisis = b("crisis"), captureNow = b("capture_now"),
            friction = ((o["friction"] as? JsonPrimitive)?.intOrNull ?: 0).coerceIn(0, 2), frictionCause = s("friction_cause"),
            repair = b("repair"),
            repairQuality = s("repair_quality").lowercase().let { q ->
                when {
                    q == "full" || q == "partial" || q == "none" -> q
                    b("repair") -> "full" // an older read prompt only says repair: true
                    else -> "none"
                }
            },
            note = s("note"),
            newLoops = parseNewLoops(o["new_loops"] as? JsonArray),
            loopUpdates = parseLoopUpdates(o["loop_updates"] as? JsonArray),
            eventNews = s("event_news").takeIf { it == "good" || it == "difficult" }.orEmpty(),
            reminders = reminderDesk.parse(o["reminders"] as? JsonArray),
            companionSignals = companionSignals,
            exactQuoteRequest = b("exact_quote_request"),
            historicalQuery = b("historical_query"),
        )
    }

    private fun parseNewLoops(arr: JsonArray?): List<NewLoop> {
        if (arr == null) return emptyList()
        val kinds = setOf("event", "decision", "waiting_on", "worry", "plan_together", "promise")
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val what = (o["what"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
            if (what.isBlank()) return@mapNotNull null
            val kind = (o["kind"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.lowercase()
                ?.takeIf { it in kinds } ?: "event"
            val whenText = (o["when"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
            val importance = ((o["importance"] as? JsonPrimitive)?.intOrNull ?: 3).coerceIn(1, 5)
            NewLoop(what, kind, whenText, importance)
        }.take(3)
    }

    private fun parseLoopUpdates(arr: JsonArray?): List<LoopUpdate> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val ref = (o["loop"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
            val state = (o["state"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.lowercase().orEmpty()
            if (ref.isBlank() || state !in setOf("done", "cancelled", "moved", "stop_asking")) return@mapNotNull null
            val newWhen = (o["new_when"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
            val outcome = (o["outcome"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
            LoopUpdate(ref, state, newWhen, outcome)
        }
    }

    suspend fun compose(
        card: CharacterCard, state: LiveState, history: List<Message>, incoming: List<Message>,
        read: ReadResult, extra: String, modelOverride: String?, memories: String = "(nothing yet)",
        stanceExtra: String = "", selection: ContextSelection? = null,
        assembled: AssembledComposeContext? = null,
    ): ComposeResult {
        val msgs = composeMessages(card, state, history, incoming, read, extra, memories, stanceExtra, selection, assembled)
        val r = router.call("compose", msgs, modelOverride = modelOverride)
        return parseCompose(r.text)
    }

    fun composeMessages(
        card: CharacterCard, state: LiveState, history: List<Message>, incoming: List<Message>,
        read: ReadResult, extra: String, memories: String = "(nothing yet)", stanceExtra: String = "",
        selection: ContextSelection? = null,
        assembled: AssembledComposeContext? = null,
    ): List<ChatMessage> {
        val b = behaviour()
        val never = neverLists(card)
        val ctx = selection ?: if (settings().selectiveContext) selectiveContextLocal(card, read, incoming, history) else null
        val system = fill(BondWords.composeTemplate(card, b.prompt("compose_system")), mapOf(
            "name" to name(card), "user" to userName(card), "relationship" to BondWords.phrase(card),
            "card" to (ctx?.card ?: cardText(card)), "voice" to voiceText(card),
            "register" to (BondWords.openRegister(card) ?: register(BondWords.kind(card), currentStage(card))) +
                BondHistory.nicknameNote(card, userName(card)),
            "never_words" to never.first, "never_do" to never.second,
        ))
        val avoid = variety.avoidList(
            store.recentMessages(behaviour().voice.variety.window).filter { it.role == Role.COMPANION }.map { it.text }, card)
        val holdEmoji = emojiShareTooHigh(card)
        val excluded = card.neverWords.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val saidBefore = history.any { m -> excluded.any { m.text.contains(it, ignoreCase = true) } }
        val now = clock.now()
        // History is numbered #1..#k and the new messages continue from #k+1, matching the exchange's map.
        val shown = (assembled?.recentTurns ?: history.takeLast(18)).filter { it.role != Role.SYSTEM }
        val bondExtra = runCatching {
            if (!settings().evolution) return@runCatching ""
            val bond = evolution.bond()
            val dims = listOf(bond.familiarity, bond.trust, bond.warmth, bond.playfulness)
            val spread = (dims.maxOrNull() ?: 0.0) - (dims.minOrNull() ?: 0.0)
            if (spread >= 0.2) "\n" + evolution.registerText() else ""
        }.getOrDefault("")
        val situation = fill(b.prompt("compose_situation"), mapOf(
            "name" to name(card),
            "datetime" to formatTime(now),
            "city_line" to if (card.city.isNotBlank()) " in ${card.city}" else "",
            "state" to stateLine(state),
            "mood" to moodLine(card, now),
            "life" to runCatching { life.context(now, (incoming.map { it.text } + read.query).joinToString(" ")) }.getOrDefault("(no plan for today yet)"),
            "samples" to pickSamples(card, read.situation),
            "memories" to memories,
            "transcript" to transcript(card, shown, numbered = true, hydratedQuoteIds = assembled?.hydratedQuotes?.keys.orEmpty())
                .ifBlank { "(this is the start of your chat)" },
            "quoted_context" to assembled?.hydratedQuotes?.values?.joinToString("\n\n") {
                it.toPromptBlock(name(card), userName(card))
            }.orEmpty(),
            "retrieved_episodes" to assembled?.retrievedEpisodesText.orEmpty(),
            "interaction_prefs" to assembled?.interactionPrefsText.orEmpty(),
            "clarify_hint" to assembled?.clarifyHint.orEmpty(),
            "plural" to if (incoming.size > 1) "S" else "",
            "incoming" to incoming.mapIndexed { i, m -> "#${shown.size + i + 1} ${shownText(m)}" }.joinToString("\n"),
            "finds" to runCatching { scout.promptLines(now) }.getOrDefault("").ifBlank { "(nothing in particular)" },
            "shared" to runCatching { if (settings().evolution) evolution.sharedLines(now) else "" }.getOrDefault("").ifBlank { "(nothing yet)" },
            "read_note" to readNote(read),
            "avoid" to listOfNotNull(
                avoid.takeIf { it.isNotEmpty() }?.let { "Avoid for now (you've used these a lot lately): ${it.joinToString(", ")}." },
                if (saidBefore) "Earlier messages use a word you never use now. Don't repeat it, even to quote yourself: " +
                    "point back to that message or say what it meant, and never present a paraphrase as the exact words." else null,
                if (holdEmoji) "Hold back on emoji for now: recent messages have used more than your usual share of them." else null,
            ).joinToString("") { "\n$it" },
            "extra" to (extra + bondExtra),
        ))
        return listOf(ChatMessage("system", system + stanceExtra), ChatMessage("user", situation))
    }

    fun parseCompose(text: String): ComposeResult {
        val o: JsonObject? = extractJsonObject(text)
        if (o == null) {
            val lines = text.trim().removeSurrounding("\"").split("\n").map { it.trim() }.filter { it.isNotEmpty() }
            return ComposeResult("reply", lines, null)
        }
        val move = (o["move"] as? JsonPrimitive)?.content?.lowercase()?.trim()
            ?.takeIf { it in setOf("reply", "holding", "reaction", "none") } ?: "reply"
        val bubbles = when (val bs = o["bubbles"]) {
            is JsonArray -> bs.mapNotNull { (it as? JsonPrimitive)?.content?.trim() }.filter { it.isNotEmpty() }
            is JsonPrimitive -> listOf(bs.content)
            else -> emptyList()
        }
        val reaction = (o["reaction"] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }
        val replyTo = (o["reply_to"] as? JsonPrimitive)?.intOrNull
        val react = (o["react"] as? JsonObject)?.let { r ->
            val to = (r["to"] as? JsonPrimitive)?.intOrNull
            val emoji = (r["emoji"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
            if (to != null && emoji != null) to to emoji else null
        }
        val toldStory = (o["told_story"] as? JsonPrimitive)?.let { it.booleanOrNull ?: (it.content == "true") } ?: false
        return ComposeResult(move, bubbles, reaction, replyTo, react, toldStory)
    }

    /** How close it feels now: from the slow numbers when it is allowed to change, otherwise the studio's stage. */
    fun currentStage(card: CharacterCard): String =
        if (settings().evolution && hasCharacter()) runCatching { evolution.stage() }.getOrDefault(card.stage) else card.stage

    /**
     * Writes a reply to [text] with [model] without storing anything, for comparing reply models.
     * With [cardOverride] it writes as an edited character would: the studio's sandbox.
     */
    suspend fun preview(text: String, model: String, cardOverride: CharacterCard? = null): List<String> {
        // Preview is an isolated probe: only the exact user sample is sent unless an explicit
        // edited character is supplied for the sandbox. No stored history, character card, live
        // state, calendar, memory, clock, or private markers are included.
        val messages = if (cardOverride == null) {
            listOf(ChatMessage("user", text))
        } else {
            val system = "You are ${name(cardOverride)}, writing as this character.\n" +
                "Character card:\n${cardText(cardOverride)}\n" +
                "Voice:\n${voiceText(cardOverride)}"
            listOf(ChatMessage("system", system), ChatMessage("user", text))
        }
        val result = router.call("compose", messages, modelOverride = model)
        return result.text.trim().takeIf { it.isNotEmpty() }?.let { listOf(it) }
            ?: listOf("(no reply)")
    }

    // ---- pieces the outreach planner shares ----

    /** Its voice and rules, without the reply format, for writing messages it sends first. */
    fun voiceSystem(card: CharacterCard): String = neverLists(card).let { never ->
        fill(BondWords.composeTemplate(card, behaviour().prompt("compose_system")), mapOf(
            "name" to name(card), "user" to userName(card), "relationship" to BondWords.phrase(card),
            "card" to cardText(card), "voice" to voiceText(card),
            "register" to (BondWords.openRegister(card) ?: register(BondWords.kind(card), currentStage(card))) +
                BondHistory.nicknameNote(card, userName(card)),
            "never_words" to never.first, "never_do" to never.second,
        ))
    }.substringBefore("\nOUTPUT").trim() +
        if (CompanionNeed.CONNECTION in feelings.current().activeNeeds(feelingsConfig())) {
            "\nIf there is already a fitting reason to send this, you feel like sharing something or asking about it. " +
                "Never refer to a gap in contact or make them responsible for your feelings."
        } else ""

    /**
     * True when the share of the last 20 replies carrying an emoji runs above twice the card's usual rate.
     * Uses the same emoji check as the variety tracker's emoji window; a tapback is not a reply.
     */
    private fun emojiShareTooHigh(card: CharacterCard): Boolean {
        val recent = store.recentMessages(behaviour().voice.variety.window)
            .filter { it.role == Role.COMPANION && it.kind != Message.KIND_REACTION && it.kind != Message.KIND_NOTICE }
            .takeLast(20)
        if (recent.isEmpty()) return false
        val share = recent.count { variety.hasEmoji(it.text) }.toDouble() / recent.size
        return share > 2 * card.voice.emojiRate
    }

    fun samplesFor(card: CharacterCard, situation: String) = pickSamples(card, situation)

    /**
     * Adds a picture message (round 2, step B8): the caption is [text] and its takes are recorded under the
     * message's own id by the caller. [exchangeId] is the exchange it belongs to, when it answers one.
     */
    fun sendPicture(text: String, exchangeId: Long?): Message {
        val now = clock.now()
        val m = Message(role = Role.COMPANION, text = text, createdAt = now, deliverAt = now, kind = Message.KIND_PICTURE,
            exchangeId = exchangeId)
        val stamped = stampMessage(m)
        val saved = stamped.copy(id = store.addMessage(stamped))
        indexCommittedMessage(saved)
        return saved
    }

    /** The same voice polish and autocorrect-style slips as a reply, for a message written ahead. */
    fun polishOpening(bubbles: List<String>, card: CharacterCard, at: Long): List<String> {
        val tired = isTired(card, at)
        val out = polisher.polish(bubbles, card, tired)
        if (out.isEmpty()) return out
        val s = slips.apply(out, slips.chance(settings().slipOneIn, tired, rushed = false, serious = false),
            corrections = card.fixTypos.trim().lowercase() != "off")
        return s.bubbles + listOfNotNull(s.correction)
    }

    /** One line written ahead, kept to their voice and limits as they are now; blank when none of it may be said. */
    fun polishPrepared(text: String): String = polisher.polish(listOf(text), character(), tired = false).joinToString(" ")

    /** Applies the word limits and never/pressure sentence filters without changing casing or bubble count. */
    internal fun sanitizeOutgoing(bubbles: List<String>, card: CharacterCard = character()): List<String> {
        val v = behaviour().voice
        val never = (v.neverPatterns + SafetyFloor.effectivePressure(v, settings()) +
            card.neverWords.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { Regex.escape(it) })
            .mapNotNull { runCatching { Regex(it, RegexOption.IGNORE_CASE) }.getOrNull() }
        return bubbles.map { polisher.removeSentencesMatching(WordLimits.apply(card, it), never) }
    }

    // ---- prompt pieces ----

    fun name(card: CharacterCard) = card.name.ifBlank { "Sam" }
    fun userName(card: CharacterCard) = card.userName.ifBlank { "your person" }

    private fun cardText(c: CharacterCard): String {
        val b = behaviour()
        val corrections = store.memories()
            .filter { it.source == Memory.SOURCE_YOU || (it.pinned || it.neverForget) && !it.isGuess }
            .map { it.text.trim() }.filter { it.isNotEmpty() }
        val nameTokens = listOf(c.name, c.userName, c.city).flatMap { Words.tokens(it) }.toSet()
        // Round 4, A6.1: the full-card path (selective context off) still never shows a stale generated draft
        // or a fact a known correction superseded. Every other field is returned word for word, so the
        // historical full-card prompt stays byte-identical.
        val kept = runCatching { ConflictLedger.read(store) }.getOrDefault(emptySet())
        val outdated = ProfileReplies.outdatedWording(c)
        fun shown(field: String, stored: String): String {
            val prose = ProfileReplies.withoutOutdated(stored, outdated)
            val draft = c.fieldDrafts.containsKey(field)
            val stale = draft && Facts.draftState(c, field, b.options, b.weekContent) == DraftState.STALE
            val facts = Facts.fieldFacts(c, field, b.options, b.weekContent, corrections, nameTokens, kept)
            val disputed = facts.any { it.conflicted }
            if (!stale && !disputed && corrections.isEmpty()) return prose
            if (!stale && facts.none { it.superseded || it.conflicted }) return prose
            return ProfileReplies.withoutOutdated(
                facts.filter { it.active && Facts.normalize(it.text) !in outdated }.joinToString(" ") { it.text }, outdated,
            ).trim()
        }
        return buildString {
            fun line(label: String, v: String) { if (v.isNotBlank()) appendLine("$label: ${v.trim()}") }
            line("Name", c.name); line("Age", c.age); line("Gender", c.gender); line("Pronouns", c.pronouns); line("Lives in", c.city)
            line("Work", shown("work", c.work))
            homeLines(c, shown("home", c.home), shown("family", c.family), shown("friends", c.friends))
                .forEach { appendLine(it) }
            line("Personality", shown("personality", c.personality))
            val tagLabels = tagVocab.parse(c.tags)
            if (tagLabels.isNotEmpty()) appendLine("How it shows: " + tagVocab.phrases(tagLabels).joinToString(" "))
            line("Values", shown("values", c.values))
            line("Interests", Interests.unwithdrawn(c, shown("interests", c.interests))); line("Life so far", shown("biography", c.biography))
            line("How you met them", c.meeting)
            line("What you two have been to each other", BondHistory.line(c))
            line("How you look", shown("appearance", c.appearance))
            line("Details", ProfileReplies.facts(c)
                .filterNot { Facts.isSuperseded(it.text, corrections, nameTokens) }.joinToString(" ") { it.text })
            // Round 4, A8: approved "About us" notes are relationship context, never a numerical vote.
            runCatching { UsNotes.all(store) }.getOrDefault(emptyList()).forEach { n ->
                if (n.text.isNotBlank()) appendLine("About us: ${n.text.replace(Regex("\\s+"), " ").take(240)}")
            }
            val effects = shaping.effectLines()
            if (effects.isNotEmpty()) appendLine("What shaped you, as it shows now:\n" + effects.joinToString("\n"))
        }.trim()
    }

    /**
     * Home, Family and Friends, then one line naming the people in its life and how each relates.
     * Kept to about [ADDED_TOKENS] tokens: when it runs over, the cast line gives up its last people
     * first, and only then are the three fields themselves shortened, longest first.
     */
    private fun homeLines(c: CharacterCard, home: String = c.home, family: String = c.family,
                          friends: String = c.friends): List<String> {
        val fields = listOf("Home" to home, "Family" to family, "Friends" to friends)
            .filter { it.second.isNotBlank() }.map { "${it.first}: ${it.second.trim()}" }
        // A failure here (no life records yet, say) just leaves the cast line out.
        val people = runCatching {
            People.forReplies(life.records.people()).mapNotNull { m ->
                val name = m.name.trim()
                when {
                    name.isEmpty() -> null
                    m.relation.isBlank() -> name
                    else -> "$name, ${m.relation.trim()}"
                }
            }
        }.getOrDefault(emptyList())
        fun castLine(n: Int) = if (n <= 0) emptyList() else listOf("Their people: " + people.take(n).joinToString("; "))
        fun chars(lines: List<String>) = lines.joinToString("\n").length
        var n = people.size
        while (n > 0 && chars(fields + castLine(n)) > ADDED_TOKENS * 4) n--
        var lines = fields + castLine(n)
        while (lines.isNotEmpty() && chars(lines) > ADDED_TOKENS * 4) {
            val i = lines.indices.maxByOrNull { lines[it].length } ?: break
            val line = lines[i]
            val cut = shortenLine(line, line.length - (chars(lines) - ADDED_TOKENS * 4))
            lines = if (cut.isBlank() || cut.length >= line.length) lines.filterIndexed { j, _ -> j != i }
                else lines.toMutableList().also { it[i] = cut }
        }
        return lines
    }

    /**
     * The two labelled lists under NEVER: the words to cut out of a reply, and the things it never does
     * (guidance only). Each value carries its own leading newlines (the prompt puts the two placeholders
     * straight after the last NEVER bullet), so an empty list leaves nothing behind, not even a heading.
     */
    private fun neverLists(c: CharacterCard): Pair<String, String> {
        fun block(label: String, text: String): String? {
            val items = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            return if (items.isEmpty()) null else "$label:\n" + items.joinToString("\n") { "- $it" }
        }
        val used = block("Words you never use", c.neverWords)
        val called = block("Never call them", c.neverCallMe)?.plus(
            "\nIf they ask what you wrote before, you may still quote the old message exactly.")
        val words = listOfNotNull(used, called).joinToString("\n\n").ifEmpty { null }
        val firm = editFeedback.scoped(clock.now()).filter { it.until == null }.map { it.text }
        val does = block("Things you don't do", (c.neverDo.lines() + firm).joinToString("\n"))
        return when {
            words != null && does != null -> "\n\n$words\n" to "\n$does"
            words != null -> "\n\n$words" to ""
            does != null -> "" to "\n\n$does"
            else -> "" to ""
        }
    }

    /** The card as the prompts see it, for the studio's helpers. */
    fun cardTextFor(c: CharacterCard) = cardText(c)

    /** True when a field the profile was drafted from has changed since. A blank hash reads as up to date. */
    fun profileOutOfDate(card: CharacterCard): Boolean = profileDraft.outOfDate(card)

    private fun voiceText(c: CharacterCard) = buildString {
        val v = c.voice
        appendLine("Messages are usually ${v.usualWordsMin} to ${v.usualWordsMax} words; you often split a thought across up to ${v.maxBubbles} bubbles.")
        appendLine(when (v.casing.lowercase()) {
            "lowercase" -> "You type in lowercase."
            "mostly-lowercase" -> "You mostly type in lowercase, not always."
            else -> "Normal capitalisation, casual punctuation."
        })
        if (!v.endsWithFullStop) appendLine("You rarely end a message with a full stop.")
        if (v.laugh.isNotBlank()) appendLine("You laugh in text like: ${v.laugh}")
        if (v.emoji.isNotBlank()) appendLine("Emoji you use, sparingly (about one message in ${(1 / v.emojiRate.coerceAtLeast(0.01)).toInt()}): ${v.emoji}")
        else appendLine("You almost never use emoji.")
        if (v.petPhrases.isNotBlank()) appendLine("Phrases that are yours (don't overuse): ${v.petPhrases}")
        if (v.notes.isNotBlank()) appendLine(v.notes.trim())
    }.trim()

    /**
     * How it talks to them, from the table in stance.json by relationship kind (friend, close friend,
     * partner) and stage (early, middle, close). A blank or unknown kind reads as close friend; a
     * missing cell falls back to the three texts this used before the table existed.
     */
    private fun register(kind: String, stage: String): String {
        val k = kind.trim().lowercase().takeIf { it in REGISTER_KINDS } ?: "close friend"
        val s = stage.trim().lowercase().takeIf { it in REGISTER_STAGES } ?: "middle"
        return behaviour().stance.registers[k]?.get(s)?.trim()?.takeIf { it.isNotEmpty() } ?: REGISTER_FALLBACK.getValue(s)
    }

    private fun stateLine(s: LiveState): String = when (s.availability) {
        Availability.IN_CONVERSATION -> "in the middle of texting with them (${s.activity})"
        Availability.BUSY_NEARBY -> if (s.open) "${s.activity} (so don't say you're there or that you're free)"
        else "${s.activity}, phone nearby, glancing between things"
        Availability.BUSY_AWAY -> "${s.activity}, phone mostly away"
        Availability.WITH_PEOPLE -> "${s.activity}, with people"
        Availability.ASLEEP -> "just waking up"
        Availability.FREE -> s.activity + if (s.open) " (so don't say you're there or that you're free before then)" else ""
    }

    private fun isLate(at: Long): Boolean {
        val h = clock.zoned(at).hour
        val c = behaviour().voice.slips
        return h >= c.lateHourStart || h < c.lateHourEnd
    }

    private fun isTired(card: CharacterCard, at: Long): Boolean =
        isLate(at) || runCatching { life.isTired(at) }.getOrDefault(false)

    private fun moodLine(card: CharacterCard, at: Long): String =
        runCatching {
            val fc = feelingsConfig()
            life.moodLine(at, isLate(at), includeMood = false,
                includeEnergyStress = !(fc.emotionsOn || fc.moodOn))
        }.getOrElse {
            if (isLate(at)) "It's late and you're a bit tired; easy conversation suits you." else ""
        }

    private fun readNote(r: ReadResult): String {
        val parts = listOfNotNull(
            r.wants.takeIf { it.isNotBlank() }?.let { "They want: $it." },
            r.mood.takeIf { it.isNotBlank() }?.let { "Their mood: $it." },
            r.note.takeIf { it.isNotBlank() },
        )
        return parts.joinToString(" ").ifBlank { "(no notes)" }
    }

    private fun pickSamples(c: CharacterCard, situation: String, random: Random = rnd): String {
        val lines = c.samples.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val tagged = lines.map { l ->
            val m = Regex("""^\[([^\]]+)]\s*(.*)$""").find(l)
            if (m != null) m.groupValues[1].lowercase() to m.groupValues[2] else "" to l
        }
        val matching = tagged.filter { it.first.isNotEmpty() && situation.lowercase() in it.first }.shuffled(random)
        val rest = tagged.filter { it !in matching }.shuffled(random)
        val samples = (matching + rest).take(5).joinToString("\n") { it.second }
        val feedback = editFeedback.examples(storedSettings().editsTeachStyle, clock.now())
        return listOf(samples, feedback).filter { it.isNotBlank() }.joinToString("\n\n").ifBlank { "(none yet)" }
    }

    fun transcript(card: CharacterCard, msgs: List<Message>, numbered: Boolean = false,
                   hydratedQuoteIds: Set<Long> = emptySet()): String {
        var lastAt = 0L
        val persisted = msgs.mapNotNull { it.id.takeIf { id -> id != 0L } }.distinct()
            .mapNotNull(store::message).associateBy { it.id }
        val current = msgs.map { persisted[it.id] ?: it }.filter { it.deletedAt == null }
        val guard = router.exclusions()
        val visibleAt = current.maxOfOrNull { maxOf(it.deliverAt, it.createdAt) } ?: clock.now()
        return current.filter { it.role != Role.SYSTEM }.mapIndexed { i, m ->
            val prefix = if (numbered) "#${i + 1} " else ""
            val who = if (m.role == Role.USER) userName(card) else name(card)
            val at = if (m.role == Role.USER) m.createdAt else m.deliverAt
            val stamp = if (at - lastAt > 30 * 60_000L) "[${formatTime(at)}] " else ""
            lastAt = at
            val replyNote = reactions.replyTo(m.id)?.let { targetId ->
                if (targetId in hydratedQuoteIds) {
                    "(replying to #$targetId — see QUOTED CONTEXT) "
                } else {
                    val target = current.firstOrNull { it.id == targetId }
                        ?: store.message(targetId)?.takeIf { it.deletedAt == null && it.visibleAt(visibleAt) }
                    target?.let {
                        // Checked whole: a quote cut short can lose the words that show what it is about.
                        guard.usable(shownText(it))?.let { text -> "(replying to \"${text.take(240)}\") " }
                    }
                }
            } ?: ""
            val text = if (m.kind == Message.KIND_REACTION) "(reacted ${m.text})" else shownText(m)
            val line = "$prefix$stamp$who: $replyNote$text"
            val reactionLines = reactions.on(m.id, visibleAt).map {
                val rwho = if (it.role == "user") userName(card) else name(card)
                "  ($rwho reacted ${it.emoji})"
            }
            (listOf(line) + reactionLines).joinToString("\n")
        }.joinToString("\n")
    }

    private val timeFmt = DateTimeFormatter.ofPattern("EEEE d MMMM, HH:mm", Locale.ENGLISH)
    fun formatTime(at: Long): String = clock.zoned(at).format(timeFmt)

    /** What it recalled for the exchange that produced a bubble, for the "what it remembered" view. */
    fun recalledFor(exchangeId: Long): List<String> {
        val tombs = store.tombstones()
        val guard = router.exclusions()
        val provenance = store.index().provenance(exchangeId)
        if (provenance != null) {
            return provenance.memoryRefs.mapNotNull { ref ->
                if (ref.id < 0L || ref.recollection == "REDACTED") return@mapNotNull null
                val memory = store.memory(ref.id) ?: return@mapNotNull null
                val usable = guard.usable(memory.text) ?: return@mapNotNull null
                if (Recall.matchesTombstone(usable, null, null, tombs, 0.7)) return@mapNotNull null
                usable
            }
        }
        val lines = store.get(recallKey(exchangeId))?.let {
            runCatching { lenientJson.decodeFromString(STRINGS, it) }.getOrNull()
        } ?: return emptyList()
        // Anything you've deleted since is left out here too.
        return lines.filter { !Recall.matchesTombstone(it, null, null, tombs, 0.7) && !guard.states(it) }
    }

    /** What code decided for the exchange that produced a bubble, and what was scheduled. */
    fun decisionFor(exchangeId: Long): ExchangeDecision? = store.get(decisionKey(exchangeId))?.let {
        runCatching { lenientJson.decodeFromString(ExchangeDecision.serializer(), it) }.getOrNull()
    }

    private fun recentStances(): List<String> = store.get(KEY_STANCES)?.let {
        runCatching { lenientJson.decodeFromString(STRINGS, it) }.getOrNull()
    }.orEmpty()

    private fun saveDecision(decision: ExchangeDecision) {
        store.put(decisionKey(decision.exchangeId), lenientJson.encodeToString(ExchangeDecision.serializer(), decision))
        val stances = (recentStances() + decision.stance).takeLast(6)
        store.put(KEY_STANCES, lenientJson.encodeToString(STRINGS, stances))
    }

    private fun decisionKey(id: Long) = "exchange.decision.$id"

    private fun recallKey(exchangeId: Long) = "recall.$exchangeId"

    private val STRINGS = kotlinx.serialization.builtins.ListSerializer(String.serializer())

    companion object {
        const val KEY_CHARACTER = "character"
        const val KEY_UNREADABLE_NOTICE = "character.unreadable_notice"
        const val KEY_DUE = "exchange.due"
        private const val KEY_STANCES = "exchange.stances"
        const val KEY_LAST_ANSWERED = "exchange.last_answered"
        const val KEY_HELD = "exchange.held"
        const val KEY_RETRY = "exchange.retry_up_to"
        const val KEY_RETRY_NOTE = "exchange.retry_note"
        /** The [RetryDraft] of a retry that hasn't succeeded yet. */
        const val KEY_RETRY_DRAFT = "exchange.retry_draft"
        /** See [chatServiceVersion]. */
        const val KEY_CHAT_SERVICE = ProviderRoles.KEY_CHAT_VERSION
        const val KEY_FORCE = "exchange.force"
        /** The pending input a force was asked for: "m:<messageId>", "c:<cueMessageId>" or "any". */
        const val KEY_FORCE_TURN = "exchange.force_turn"
        /** Durable in-progress turn marker: survives process death and drives startup recovery (F-02). */
        const val KEY_PENDING_TURN = "exchange.pending_turn"
        /** Most compose calls in one exchange, including forced/honesty/continuity/length re-asks. */
        const val MAX_COMPOSE_CALLS = 6
        /** The reaction waiting to be answered, as "messageId|emoji"; a one-shot cue, never a message. */
        const val KEY_REACTION_CUE = "exchange.reaction_cue"
        /** When the app started recording which of their messages you have read. */
        const val KEY_READ_TRACKED = "chat.read_tracked_since"
        /** The message held for deletion, as "messageId|deadline". */
        const val KEY_PENDING_DELETE = "exchange.delete_pending"
        /** How long a delete is held so it can be taken back, in milliseconds. */
        const val DELETE_HOLD_MS = 5_000L
        const val KEY_SETTINGS = "settings"
        const val KEY_LAST_CONTINUITY = "life.last_continuity"
        const val KEY_IMAGE_PATH = "image.path."
        const val KEY_IMAGE_DESC = "image.desc."
        const val KEY_LINK_DESC = "link.desc."

        /** About how many tokens cardText spends on Home, Family, Friends and the cast line. */
        private const val ADDED_TOKENS = 150
        private val REGISTER_KINDS = setOf("friend", "close friend", "partner")
        private val REGISTER_STAGES = listOf("early", "middle", "close")
        /** Today's three register texts (close friend, before the table), the fallback for any missing cell. */
        private val REGISTER_FALLBACK = mapOf(
            "early" to "You're still getting to know each other: friendly but a little careful. You ask more and assume less, and there are no pet names yet.",
            "middle" to "You know each other well: you tease, refer back to things you've shared, have opinions about their people and plans, and say what you think.",
            "close" to "You're very close: comfortable with silence, you use shorthand and pet names if that suits you, you can be blunt with them, and you don't need to fill every gap.",
        )
    }
}

/** [line] cut to about [keep] characters at a word boundary, ending in an ellipsis; blank if too short to keep. */
internal fun shortenLine(line: String, keep: Int): String {
    if (keep >= line.length) return line
    if (keep < 12) return ""
    val head = line.take(keep)
    val cut = if (line.getOrNull(keep)?.isLetterOrDigit() == true) head.substringBeforeLast(' ', "") else head
    if (cut.isBlank()) return ""
    return cut.trimEnd().trimEnd(',', ';', '-', ' ') + "…"
}

/** A durable record of the exchange in progress, so process death can be recovered without duplicates (F-02). */
internal data class PendingTurn(val exchangeId: Long, val due: Long, val turnLastId: Long?, val cueId: Long?) {
    fun encode(): String = "$exchangeId|$due|${turnLastId ?: ""}|${cueId ?: ""}"
    companion object {
        fun decode(s: String): PendingTurn? {
            val p = s.split('|')
            if (p.size < 4) return null
            val id = p[0].toLongOrNull() ?: return null
            val due = p[1].toLongOrNull() ?: return null
            return PendingTurn(id, due, p[2].toLongOrNull(), p[3].toLongOrNull())
        }
    }
}

/**
 * Repair F-15: which failures a behaviour release or its prompts could cause, so repeated ones roll the
 * release back. Network/transport IO, authentication/credit, rate limits, outages, caps and cancellation
 * are excluded; empty replies (EMPTY_REPLY), protocol/validation (4xx) and model/endpoint errors count.
 */
internal fun isBehaviourFailure(e: Throwable): Boolean = when (e) {
    is kotlinx.coroutines.CancellationException -> false
    is CapReachedException -> false
    is LlmException -> {
        val status = e.status
        val lower = (e.message.orEmpty() + " " + e.body.orEmpty()).lowercase()
        when {
            status == OpenRouterClient.EMPTY_REPLY -> true
            status == 0 -> false
            status in setOf(401, 402, 403, 429) -> false
            status >= 500 -> false
            status == 404 && ("no zero-retention" in lower || "no endpoints" in lower || "data policy" in lower ||
                "zdr" in lower || "rate limit" in lower) -> false
            status in 400..499 -> true
            else -> false
        }
    }
    is java.io.IOException -> false
    else -> true
}
