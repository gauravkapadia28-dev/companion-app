package com.companionapp.core

class BondLedger(private val store: Store, private val clock: Clock) {

    fun dayTotals(localDate: String): Map<String, Double> {
        val totals = mutableMapOf<String, Double>()
        for (e in store.index().bondEventsOn(localDate, includeReverted = false)) {
            totals[e.dimension] = (totals[e.dimension] ?: 0.0) + e.delta
        }
        return totals
    }

    fun record(
        localDate: String,
        dimension: String,
        rawDelta: Double,
        reason: String,
        exchangeId: Long? = null,
        sourceMsgId: Long? = null,
        maxDailyCap: Double,
    ): Double {
        if (!rawDelta.isFinite() || rawDelta == 0.0) return 0.0
        val applied = if (rawDelta > 0.0) {
            val used = dayTotals(localDate)[dimension] ?: 0.0
            rawDelta.coerceAtMost((maxDailyCap - used).coerceAtLeast(0.0))
        } else {
            rawDelta
        }
        if (kotlin.math.abs(applied) <= 1e-9) return 0.0
        store.index().addBondEvent(
            BondEvent(
                localDate = localDate,
                exchangeId = exchangeId,
                sourceMsgId = sourceMsgId,
                dimension = dimension,
                delta = applied,
                reason = reason,
                createdAt = clock.now(),
            ),
        )
        return applied
    }

    fun revertForMessage(
        messageId: Long,
        at: Long = clock.now(),
        floorShare: Double = 0.0,
    ): Map<String, Double> {
        val events = store.index().bondEventsForMessage(messageId).filter { it.revertedAt == null }
        if (events.isEmpty()) return emptyMap()
        store.index().revertBondEvents(events.map { it.id }, at)
        val reverted = mutableMapOf<String, Double>()
        for (e in events) {
            reverted[e.dimension] = (reverted[e.dimension] ?: 0.0) + e.delta
        }
        val rawBond = store.record(LifeRecords.K_STATE, "bond")
        val bond = rawBond?.let { runCatching { lenientJson.decodeFromString(Bond.serializer(), it) }.getOrNull() }
        if (bond != null) {
            fun adjust(current: Double, dim: String): Double {
                val delta = reverted[dim] ?: return current
                val floor = (current * floorShare.coerceIn(0.0, 1.0)).coerceAtLeast(0.0)
                return (current - delta).coerceIn(floor, 1.0)
            }
            val updated = bond.copy(
                familiarity = adjust(bond.familiarity, "familiarity"),
                trust = adjust(bond.trust, "trust"),
                warmth = adjust(bond.warmth, "warmth"),
                playfulness = adjust(bond.playfulness, "playfulness"),
            )
            store.putRecord(LifeRecords.K_STATE, "bond", lenientJson.encodeToString(Bond.serializer(), updated))
        }
        return reverted
    }

    fun dimensionRegister(b: Bond): String {
        val fam = when {
            b.familiarity < 0.4 -> "still getting to know each other's rhythms"
            b.familiarity < 0.75 -> "comfortable with shared history"
            else -> "deeply familiar shorthand"
        }
        val trust = when {
            b.trust < 0.4 -> "careful and unassuming"
            b.trust < 0.75 -> "open and steady"
            else -> "candid and grounded"
        }
        val warmth = when {
            b.warmth < 0.4 -> "measured warmth"
            b.warmth < 0.75 -> "easy warmth"
            else -> "genuinely affectionate"
        }
        val play = when {
            b.playfulness < 0.4 -> "keep banter light or absent"
            b.playfulness < 0.75 -> "room for gentle teasing"
            else -> "easy playful banter"
        }
        return "$fam; $trust; $warmth; $play."
    }
}
