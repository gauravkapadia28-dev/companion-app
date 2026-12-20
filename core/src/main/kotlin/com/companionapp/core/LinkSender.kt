package com.companionapp.core

import java.util.UUID

/** What the other app looks like on this phone at the moment of the tap. */
enum class LinkPeerState { READY, NOT_INSTALLED, OUTDATED, SIGNATURE_MISMATCH }

/** One plan for a Sync tap: launch the exact peer component with one short-lived URI, or show why not. */
sealed interface LinkSyncPlan {
    data class Launch(
        val person: String, val grant: String, val transfer: String, val seq: Long,
        val uri: String, val bytes: ByteArray, val fingerprint: String, val retry: Boolean,
    ) : LinkSyncPlan

    data class Blocked(val status: LinkV2.Status?, val message: String) : LinkSyncPlan
}

sealed interface LinkSyncOutcome {
    data class Accepted(val status: LinkV2.Status, val omitted: Int?, val seq: Long, val message: String) : LinkSyncOutcome
    data class Refused(val status: LinkV2.Status, val message: String) : LinkSyncOutcome
    data class Unknown(val message: String) : LinkSyncOutcome
    data object Ignored : LinkSyncOutcome
}

data class LinkUiState(
    val allowed: Boolean,
    val peer: LinkPeerState,
    val peerLine: String?,
    val destination: String,
    val explain: String,
    val offLine: String,
    val lastStatus: LinkV2.Status?,
    val lastMessage: String?,
    val lastAt: Long,
    val lastFullSuccessAt: Long,
    val partialOmitted: Int?,
    val partialMessage: String?,
    val unresolved: Boolean,
    val unresolvedMessage: String?,
    val canSync: Boolean,
)

/**
 * Round 4, A2 (URI lifecycle): the app-side half of closing a transfer down. Whenever new access is
 * invalidated (disable, replacement, timeout, result, cancellation and restore) the hook revokes the
 * Android URI permission first and then terminates any active delivery. Bytes already read cannot be
 * recalled; a fresh explicit launch regrants access only while the attempt is still valid.
 */
interface LinkAccessControl {
    fun terminate(transfer: String)
    fun terminateAll()
}

/**
 * Round 4, A7/A7.2: Companion owns Allow and Sync. The link is off by default; Allow activates one
 * installation-local grant; each Sync tap builds or retries one current attempt with a short-lived
 * content URI; only a valid paired result acknowledges its base; revoking closes new access and clears
 * staging. Nothing here schedules, repeats or sends on its own.
 */
object LinkSender {
    const val APP_NAME = "Companion 2"
    const val EXPLAIN = "Sync shares this person’s profile, routine, memories and visible chat text with Companion 2. " +
        "Its chosen provider can use relevant details. Only changes you approve there can come back."
    const val OFF_LINE = "Turning this off stops new transfers. Remove an existing copy in Companion 2."
    const val UNKNOWN_MESSAGE = "Delivery not confirmed. Sync again to check."
    const val NOT_INSTALLED = "Install Companion 2 to sync."
    const val OUTDATED = "Update Companion 2 to sync."
    const val INCOMPATIBLE = "These builds can't connect."
    const val NOT_ALLOWED = "Turn on Allow first."
    const val NO_COMPANION = "There's no companion to sync yet. Set one up first."
    const val TOO_LARGE = "This profile is too large, so nothing was sent."
    const val STORAGE = "The transfer couldn't be prepared. Free some space and try again."
    const val RESOLVE = "Open Companion 2 to unlock or resolve the person, then sync again."
    const val BUSY = "Companion 2 is busy. Wait a moment and sync again."
    const val STORAGE_PEER = "Companion 2 couldn't store it. Free some space and sync again."
    const val INVALID_PEER = "The copy couldn't be read. Try syncing again."
    const val OFF_PEER = "Sync is off in Companion 2. Turn it on there and sync again."
    const val RETRY_BUSY = "Things are changing quickly here. Try Sync again in a moment."

    /** Set by the app: revokes URI permission and ends active delivery when access is invalidated. */
    @Volatile
    var accessControl: LinkAccessControl? = null

    private fun terminateAccess(transfer: String) {
        runCatching { accessControl?.terminate(transfer) }
    }

    private fun terminateAllAccess() {
        runCatching { accessControl?.terminateAll() }
    }

    fun uriFor(transfer: String): String = LinkV2.URI_PREFIX + transfer

    fun messageFor(status: LinkV2.Status, omitted: Int? = null): String = when (status) {
        LinkV2.Status.APPLIED -> "Updated just now"
        LinkV2.Status.UNCHANGED -> "Already up to date"
        LinkV2.Status.PARTIAL -> "Updated, ${omitted ?: 0} items skipped."
        LinkV2.Status.LOCKED, LinkV2.Status.WRONG_PERSON, LinkV2.Status.STALE -> RESOLVE
        LinkV2.Status.BUSY -> BUSY
        LinkV2.Status.STORAGE -> STORAGE_PEER
        LinkV2.Status.TOO_LARGE -> TOO_LARGE
        LinkV2.Status.INVALID -> INVALID_PEER
        LinkV2.Status.OFF -> OFF_PEER
        LinkV2.Status.UNSUPPORTED -> INCOMPATIBLE
    }

    fun peerLine(peer: LinkPeerState): String? = when (peer) {
        LinkPeerState.READY -> null
        LinkPeerState.NOT_INSTALLED -> NOT_INSTALLED
        LinkPeerState.OUTDATED -> OUTDATED
        LinkPeerState.SIGNATURE_MISMATCH -> INCOMPATIBLE
    }

    /** Allow on creates one fresh grant (old grants never reactivate); Allow off revokes and cleans up. */
    fun setAllowed(store: Store, staging: LinkStaging, generation: Long, allow: Boolean, now: Long): Boolean =
        LinkState.withLock {
            val currently = LinkState.allowed(store, generation)
            if (allow == currently) return@withLock currently
            val old = LinkState.grant(store)
            if (!allow) {
                val attempt = LinkState.attempt(store)
                LinkState.revokeGrant(store)
                LinkState.invalidateGrant(store, old)
                staging.clear()
                attempt?.let { staging.remove(it.transfer) }
                LinkState.saveResult(store, LinkResultState())
                // A2: disable invalidates new access first, then ends any active delivery.
                terminateAllAccess()
                return@withLock false
            }
            // A fresh Allow is required for the wider permission; a new grant starts its own base.
            LinkState.invalidateGrant(store, old)
            staging.clear()
            LinkState.createGrant(store, generation, now)
            LinkState.saveResult(store, LinkResultState())
            true
        }

    private fun decodeCard(store: Store): CharacterCard? =
        store.get(CompanionEngine.KEY_CHARACTER)?.let { raw ->
            runCatching { lenientJson.decodeFromString(CharacterCard.serializer(), raw) }.getOrNull()
        }?.takeIf { it.name.isNotBlank() }

    /**
     * One Sync tap. An unresolved attempt with unchanged source and live staged bytes is retried
     * exactly (same transfer, same bytes, fresh access); anything else builds a new snapshot with a
     * larger persisted sequence and a new transfer ID before anything is launched. The issued sequence,
     * fingerprint, candidate tokens and transfer binding are persisted together before launch; a source
     * that changes under the staging step yields a recoverable busy state instead of an approximate match.
     */
    fun planSync(
        store: Store, staging: LinkStaging, generation: Long, peer: LinkPeerState, now: Long,
        options: Map<String, OptionFile> = emptyMap(), weekContent: WeekContent = WeekContent.EMPTY,
        tags: List<Tag> = emptyList(), maxBytes: Int = LinkV2.MAX_FORWARD_BYTES,
    ): LinkSyncPlan = LinkState.withLock {
        if (!LinkState.allowed(store, generation)) return@withLock LinkSyncPlan.Blocked(LinkV2.Status.OFF, NOT_ALLOWED)
        peerLine(peer)?.let { return@withLock LinkSyncPlan.Blocked(peerStatus(peer), it) }
        val grant = LinkState.activeGrant(store, generation)
            ?: return@withLock LinkSyncPlan.Blocked(LinkV2.Status.OFF, NOT_ALLOWED)
        val card = decodeCard(store)
            ?: return@withLock LinkSyncPlan.Blocked(LinkV2.Status.INVALID, NO_COMPANION)
        val sig = LinkSnapshot.sourceSignature(store, card, now, options, weekContent, tags)

        val prior = LinkState.attempt(store)
        if (prior != null && prior.state != "resolved" && prior.grant == grant.id && prior.person == grant.person) {
            val bytes = if (prior.hasBytes && staging.exists(prior.transfer)) staging.read(prior.transfer) else null
            val live = bytes != null && now < prior.expiresAt && LinkState.sha256Hex(bytes) == prior.fingerprint
            // An unknown (empty) signature, legacy or churning, forces a fresh snapshot: never approximate equality.
            if (live && sig.isNotEmpty() && prior.sourceRevision == sig) {
                LinkState.saveAttempt(store, prior.copy(state = "sent", hasBytes = true))
                return@withLock LinkSyncPlan.Launch(
                    grant.person, grant.id, prior.transfer, prior.seq, uriFor(prior.transfer), bytes!!, prior.fingerprint, retry = true,
                )
            }
            if (!live) {
                // Expired or vanished material: stop new reads and any active delivery. The small unknown
                // marker stays, so cleanup never erases the difference from a known rejection.
                terminateAccess(prior.transfer)
                staging.remove(prior.transfer)
                LinkState.saveAttempt(store, prior.copy(state = "unknown", hasBytes = false))
            }
        }

        val seq = LinkState.allocateSequence(store, grant.person)
        val transfer = UUID.randomUUID().toString()
        // A2: issued token numbers are never reused — an outstanding attempt's candidate counter floors
        // the next mint even though that candidate is not the acknowledged record.
        val tokenFloor = maxOf(LinkState.editState(store).next, prior?.candidate?.next ?: 0L)
        val built = when (val r = LinkSnapshot.build(
            store, { decodeCard(store) ?: card }, options, weekContent, tags, grant.person, grant, transfer, seq, now, maxBytes,
            tokenFloor = tokenFloor,
        )) {
            is LinkSnapshot.BuildResult.TooLarge -> {
                // The acknowledged edit record survives a profile refusal untouched (A2/D5).
                val old = LinkState.result(store)
                LinkState.saveResult(store, old.copy(status = LinkV2.Status.TOO_LARGE.name, at = now, omitted = null))
                return@withLock LinkSyncPlan.Blocked(LinkV2.Status.TOO_LARGE, TOO_LARGE)
            }
            LinkSnapshot.BuildResult.Busy ->
                return@withLock LinkSyncPlan.Blocked(LinkV2.Status.BUSY, RETRY_BUSY)
            is LinkSnapshot.BuildResult.Ok -> r.built
        }
        if (!staging.write(transfer, built.bytes)) {
            // A proven prelaunch failure: nothing was handed to Android, so no delivery can have happened.
            val old = LinkState.result(store)
            LinkState.saveResult(store, old.copy(status = LinkV2.Status.STORAGE.name, at = now, omitted = null))
            return@withLock LinkSyncPlan.Blocked(LinkV2.Status.STORAGE, STORAGE)
        }
        if (store.changeRevision() != built.revision) {
            // The source changed while the bytes were staged: retire them and let the next tap rebuild.
            staging.remove(transfer)
            return@withLock LinkSyncPlan.Blocked(LinkV2.Status.BUSY, RETRY_BUSY)
        }
        prior?.takeIf { it.transfer != transfer }?.let {
            terminateAccess(it.transfer)
            staging.remove(it.transfer)
        }
        LinkState.saveAttempt(
            store,
            LinkAttempt(
                transfer = transfer, person = grant.person, grant = grant.id, seq = seq, at = now,
                expiresAt = now + LinkV2.ATTEMPT_TTL_MS, fingerprint = built.fingerprint, state = "sent",
                hasBytes = true, sourceRevision = built.sourceSignature, candidate = built.candidateEdit,
            ),
        )
        staging.cleanup(keepTransfer = transfer)
        LinkSyncPlan.Launch(grant.person, grant.id, transfer, seq, uriFor(transfer), built.bytes, built.fingerprint, retry = false)
    }

    private fun peerStatus(peer: LinkPeerState): LinkV2.Status = when (peer) {
        LinkPeerState.READY -> LinkV2.Status.OFF
        LinkPeerState.NOT_INSTALLED, LinkPeerState.OUTDATED, LinkPeerState.SIGNATURE_MISMATCH -> LinkV2.Status.UNSUPPORTED
    }

    /**
     * Records one activity result against the current attempt only. A late, duplicate or revoked
     * result is ignored; a valid paired APPLIED/UNCHANGED/PARTIAL acknowledges the base; an absent or
     * contradictory result marks the attempt unknown and keeps the staged bytes for an exact retry.
     */
    fun recordResult(
        store: Store, staging: LinkStaging, generation: Long, transfer: String,
        resultCode: Int?, status: String?, omitted: Int?, now: Long,
    ): LinkSyncOutcome = LinkState.withLock {
        val attempt = LinkState.attempt(store) ?: return@withLock LinkSyncOutcome.Ignored
        if (attempt.transfer != transfer) return@withLock LinkSyncOutcome.Ignored
        val grant = LinkState.activeGrant(store, generation) ?: return@withLock LinkSyncOutcome.Ignored
        if (attempt.grant != grant.id || attempt.person != grant.person || attempt.person != LinkState.person(store)) {
            return@withLock LinkSyncOutcome.Ignored
        }
        if (attempt.state == "resolved") return@withLock LinkSyncOutcome.Ignored // duplicate cannot advance twice
        return@withLock when (val parsed = LinkV2.parseResult(resultCode, status, omitted, forward = true)) {
            LinkV2.ParsedResult.Unknown -> {
                // Delivery is unconfirmed: the barrier stays unresolved and the exact bytes stay for retry.
                terminateAccess(transfer)
                LinkState.saveAttempt(store, attempt.copy(state = "unknown", hasBytes = staging.exists(transfer)))
                val old = LinkState.result(store)
                LinkState.saveResult(store, old.copy(status = null, at = now, omitted = null))
                LinkSyncOutcome.Unknown(UNKNOWN_MESSAGE)
            }
            is LinkV2.ParsedResult.Accepted -> {
                terminateAccess(transfer)
                staging.remove(transfer)
                // A2: promote only the matching accepted result's tentative tokens (PARTIAL and UNCHANGED
                // included); a stale callback for another transfer never reaches this branch.
                attempt.candidate?.let { LinkState.promoteEditState(store, it) }
                LinkState.saveAttempt(store, attempt.copy(state = "resolved", hasBytes = false, candidate = null))
                LinkState.saveBase(store, attempt.person, attempt.grant, attempt.seq)
                val old = LinkState.result(store)
                val next = if (parsed.status == LinkV2.Status.PARTIAL) {
                    old.copy(
                        status = LinkV2.Status.PARTIAL.name, at = now, omitted = parsed.omitted, seq = attempt.seq,
                        transfer = transfer, partialOmitted = parsed.omitted, partialSeq = attempt.seq, partialTransfer = transfer,
                    )
                } else {
                    old.copy(
                        status = parsed.status.name, at = now, omitted = null, seq = attempt.seq, transfer = transfer,
                        lastFullSuccessAt = now, partialOmitted = null, partialSeq = null, partialTransfer = null,
                    )
                }
                LinkState.saveResult(store, next)
                LinkSyncOutcome.Accepted(
                    parsed.status, parsed.omitted, attempt.seq, messageFor(parsed.status, parsed.omitted),
                )
            }
            is LinkV2.ParsedResult.Refused -> {
                // A definite rejection is no uncertainty: the acknowledged record survives untouched.
                terminateAccess(transfer)
                staging.remove(transfer)
                LinkState.saveAttempt(store, attempt.copy(state = "resolved", hasBytes = false, candidate = null))
                val old = LinkState.result(store)
                LinkState.saveResult(store, old.copy(status = parsed.status.name, at = now, omitted = null, seq = attempt.seq, transfer = transfer))
                LinkSyncOutcome.Refused(parsed.status, messageFor(parsed.status))
            }
        }
    }

    /**
     * On process start: an attempt that never got a result is unconfirmed (the small marker stays);
     * expired or vanished staged bytes are removed and the next manual Sync builds a new revision.
     */
    fun cleanupOnStartup(store: Store, staging: LinkStaging, now: Long) {
        LinkState.withLock {
            val attempt = LinkState.attempt(store)
            if (attempt != null && attempt.state != "resolved") {
                val bytes = if (attempt.hasBytes && staging.exists(attempt.transfer)) staging.read(attempt.transfer) else null
                val usable = bytes != null && now < attempt.expiresAt && LinkState.sha256Hex(bytes) == attempt.fingerprint
                if (!usable) {
                    // Timeout ends new access and any active delivery; the small unknown marker stays.
                    terminateAccess(attempt.transfer)
                    staging.remove(attempt.transfer)
                }
                LinkState.saveAttempt(store, attempt.copy(state = "unknown", hasBytes = usable))
            }
            val keep = LinkState.attempt(store)?.takeIf { it.state != "resolved" && it.hasBytes }?.transfer
            staging.cleanup(keepTransfer = keep)
        }
    }

    /** A committed restore or a reset invalidates the old grant, attempts, stream staging and receipts. */
    fun onRestoredOrReset(store: Store, staging: LinkStaging) {
        LinkState.withLock {
            val old = LinkState.grant(store)
            LinkState.revokeGrant(store)
            LinkState.invalidateGrant(store, old)
            LinkState.saveResult(store, LinkResultState())
            staging.clear()
            terminateAllAccess()
        }
    }

    /** A failed launch (nothing was handed to Android) drops that attempt and its temporary bytes. */
    fun discardAttempt(store: Store, staging: LinkStaging, transfer: String) {
        LinkState.withLock {
            val attempt = LinkState.attempt(store) ?: return@withLock
            if (attempt.transfer != transfer) return@withLock
            terminateAccess(transfer)
            staging.remove(transfer)
            LinkState.clearAttempt(store)
        }
    }

    fun unresolved(store: Store): Boolean =
        LinkState.attempt(store)?.let { it.state != "resolved" } == true

    /** The single Companion 2 screen's state: Off, peer problem, Ready, last result and partial notice. */
    fun uiState(store: Store, generation: Long, peer: LinkPeerState, now: Long): LinkUiState {
        val allowed = LinkState.allowed(store, generation)
        val result = LinkState.result(store)
        val partial = result.partialOmitted
        val unresolved = allowed && unresolved(store)
        val lastStatus = if (!allowed || unresolved) null else result.status?.let { LinkV2.statusNamed(it) }
        val lastMessage = when {
            !allowed -> null
            peer != LinkPeerState.READY -> peerLine(peer)
            unresolved -> UNKNOWN_MESSAGE
            lastStatus == LinkV2.Status.PARTIAL -> messageFor(LinkV2.Status.PARTIAL, result.omitted ?: partial ?: 0)
            lastStatus != null -> messageFor(lastStatus, result.omitted)
            else -> null
        }
        return LinkUiState(
            allowed = allowed,
            peer = peer,
            peerLine = peerLine(peer),
            destination = APP_NAME,
            explain = EXPLAIN,
            offLine = OFF_LINE,
            lastStatus = lastStatus,
            lastMessage = lastMessage,
            lastAt = result.at,
            lastFullSuccessAt = result.lastFullSuccessAt,
            partialOmitted = partial,
            partialMessage = partial?.let { messageFor(LinkV2.Status.PARTIAL, it) },
            unresolved = unresolved,
            unresolvedMessage = if (unresolved) UNKNOWN_MESSAGE else null,
            canSync = allowed && peer == LinkPeerState.READY,
        )
    }
}
