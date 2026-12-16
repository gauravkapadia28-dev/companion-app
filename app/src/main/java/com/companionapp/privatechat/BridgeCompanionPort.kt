package com.companionapp.privatechat

import com.companion2.module.CompanionPort
import com.companion2.module.DigestV3
import com.companion2.module.LeakFilter
import com.companion2.module.SessionSnapshot
import com.companion2.module.contractJson
import com.companionapp.core.IntimacyBridge

/*
 * The whole app -> module seam. The app imports the module, never the reverse, so the boundary
 * is one-way by construction. Snapshots leave as one JSON read; a digest comes back only if its
 * bytes are one of the six canonical vectors. Every failure fails closed, and no payload is ever
 * logged or persisted here.
 *
 * The bridge is supplied by a provider and resolved on every call, so a cached port never holds
 * a stale enable toggle (writeDigests) captured at construction time.
 */
class BridgeCompanionPort(
    private val bridgeProvider: () -> IntimacyBridge,
) : CompanionPort {

    override fun snapshot(now: Long): SessionSnapshot? {
        val json = runCatching { bridgeProvider().snapshotJson(now) }.getOrDefault("")
        return BridgePortMapping.parseSnapshotJson(json)
    }

    override fun applyDigest(digest: DigestV3): Boolean {
        val serialized = BridgePortMapping.canonicalDigestJson(digest) ?: return false
        return runCatching { bridgeProvider().applyDigestJson(serialized) }.getOrDefault(false)
    }
}

/** Pure mapping logic, kept separate so it can be tested without a bridge or a store. */
internal object BridgePortMapping {

    /** Empty means "no character yet"; anything unparseable fails closed to null. */
    fun parseSnapshotJson(json: String): SessionSnapshot? {
        if (json.isEmpty()) return null
        return runCatching { contractJson.decodeFromString(SessionSnapshot.serializer(), json) }.getOrNull()
    }

    /** Returns the canonical serialized digest, or null when the bytes are not one of the six vectors. */
    fun canonicalDigestJson(digest: DigestV3): String? {
        val serialized = runCatching {
            contractJson.encodeToString(DigestV3.serializer(), digest)
        }.getOrNull() ?: return null
        val parsed = LeakFilter.parse(serialized) ?: return null
        return if (parsed == digest) serialized else null
    }
}