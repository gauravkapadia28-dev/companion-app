package com.companionapp.core

internal fun Clock.nextCapResetAt(): Long =
    zoned(now()).toLocalDate().plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli()

internal fun deferCappedExchange(store: Store, clock: Clock): Long =
    clock.nextCapResetAt().also { store.put(CompanionEngine.KEY_DUE, it.toString()) }
