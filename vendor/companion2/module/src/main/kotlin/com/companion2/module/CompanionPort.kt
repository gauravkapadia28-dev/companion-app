package com.companion2.module

interface CompanionPort {
    fun snapshot(now: Long): SessionSnapshot?
    fun applyDigest(digest: DigestV3): Boolean
}