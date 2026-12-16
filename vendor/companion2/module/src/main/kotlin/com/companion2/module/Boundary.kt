package com.companion2.module

/**
 * The one-way boundary at the module's exit. Everything a session produced stays in the module's
 * own store; the only thing that can leave is a [DigestV3], and it leaves only through here.
 *
 * The default policy is [Policy.SEALED]: nothing reaches the companion at all. [Policy.DIGEST]
 * lets through a digest only if [LeakFilter] accepts it structurally — the compiled allowlist
 * no configuration can weaken. A digest that fails validation is dropped whole, never partially.
 */
class OutboundBoundary(val policy: Policy = Policy.SEALED) {

    enum class Policy { SEALED, DIGEST }

    fun outbound(digest: DigestV3): DigestV3? = when (policy) {
        Policy.SEALED -> null
        Policy.DIGEST -> LeakFilter.validate(digest)
    }}
