package com.companion2.module

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DigestSlot(
    private val clock: () -> Long,
    private val cooldownMs: Long = 360 * 60_000L
) {
    private var acceptedAt: Long? = null
    private var expiresAt: Long? = null
    private var currentDigest: DigestV3? = null

    fun accept(digest: DigestV3): Boolean {
        val now = clock()
        if (acceptedAt != null && now - acceptedAt!! < cooldownMs) {
            // Second accept within cooldown: rejected, existing slot unchanged
            return false
        }

        acceptedAt = now
        expiresAt = now + cooldownMs
        currentDigest = digest
        return true
    }

    fun current(): DigestV3? {
        val now = clock()
        if (expiresAt != null && now >= expiresAt!!) {
            acceptedAt = null
            expiresAt = null
            currentDigest = null
        }
        return currentDigest
    }
}

class SlotSimTest {

    @Test
    fun slotAcceptsOncePerCooldown() {
        var now = 0L
        val slot = DigestSlot({ now }, 60 * 60_000L) // 60 min cooldown
        val digest = DigestV3(3, ClosenessBand.WARMER, AdultEmulation.NONE)

        assertTrue(slot.accept(digest))
        assertEquals(digest, slot.current())
        
        now += 59 * 60_000L // 59 minutes later
        assertFalse(slot.accept(digest))
        assertEquals(digest, slot.current())
        
        now += 60_000L // Now 60 minutes since first accept
        assertTrue(slot.accept(digest))
    }

    @Test
    fun slotExpiresSilentlyAfterCooldown() {
        var now = 0L
        val slot = DigestSlot({ now }, 60 * 60_000L)
        val digest = DigestV3(3, ClosenessBand.UNCHANGED, AdultEmulation.NONE)

        assertTrue(slot.accept(digest))
        now = 60 * 60_000L - 1 // Last millisecond before expiry
        assertEquals(digest, slot.current())
        
        now += 1 // Expired
        assertNull(slot.current())
    }

    @Test
    fun secondAcceptInCooldownRejected() {
        var now = 0L
        val slot = DigestSlot({ now }, 60 * 60_000L)
        val first = DigestV3(3, ClosenessBand.WARMER, AdultEmulation.NONE)
        val second = DigestV3(3, ClosenessBand.COLDER, AdultEmulation.NONE)

        assertTrue(slot.accept(first))
        now += 30 * 60_000L // Halfway through cooldown
        assertFalse(slot.accept(second))
        assertEquals(first, slot.current())
    }
}