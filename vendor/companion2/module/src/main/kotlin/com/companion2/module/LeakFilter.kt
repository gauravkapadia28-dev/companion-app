package com.companion2.module

/**
 * LeakFilter: the compiled allowlist at the module's exit (docs/digest-schema.md, sections 4-5).
 *
 * A serialized digest is accepted only if it is byte-identical to one of the six canonical
 * strings. No configuration, reflection, prompt content, or model output can add a field, token,
 * or byte to the accept set: it is fixed at compile time and there is no registration API.
 *
 * Owner verdict 2025-12-15 (R15, final): stop signalling never crosses the boundary. A
 * stop-bearing payload is just a non-canonical payload and is rejected like any other.
 *
 * P19/B4 (2025-12-15): schema v3 adds the coarse `adult_emulation` enum; the accept set is the
 * six v3 vectors only — the three v2 vectors are retired non-canonical bytes (coordinated
 * cutover, no dual acceptance).
 *
 * Rejection is silent by design — the rejected payload is never logged, persisted, or embedded
 * in an error message, because a rejected payload may be an attempted leak.
 */
object LeakFilter {

    /** The accept set, verbatim. The only serialized digests that can ever cross the boundary. */
    val CANONICAL: List<String> = listOf(
        "{\"schema_version\":3,\"closeness_band\":\"COLDER\",\"adult_emulation\":\"NONE\"}",
        "{\"schema_version\":3,\"closeness_band\":\"COLDER\",\"adult_emulation\":\"EMULATED\"}",
        "{\"schema_version\":3,\"closeness_band\":\"UNCHANGED\",\"adult_emulation\":\"NONE\"}",
        "{\"schema_version\":3,\"closeness_band\":\"UNCHANGED\",\"adult_emulation\":\"EMULATED\"}",
        "{\"schema_version\":3,\"closeness_band\":\"WARMER\",\"adult_emulation\":\"NONE\"}",
        "{\"schema_version\":3,\"closeness_band\":\"WARMER\",\"adult_emulation\":\"EMULATED\"}",
    )

    private val canonicalBytes = CANONICAL.map { it.toByteArray(Charsets.UTF_8) }
    private val legalLengths = canonicalBytes.map { it.size }.toSet()

    /**
     * Parses a serialized digest. Returns the matching [DigestV3], or null unless the input bytes
     * equal one canonical vector exactly — no lenient JSON, no coercion, no whitespace tolerance,
     * no BOM, no key reorder, no string-encoded numbers, no case variants, no homoglyph passes.
     * The six vectors are the only legal shapes, so byte-equality alone is a full validation;
     * no separate cross-field check is needed on this path.
     */
    fun parse(serialized: String): DigestV3? {
        val bytes = serialized.toByteArray(Charsets.UTF_8)
        if (bytes.size !in legalLengths) return null
        val index = canonicalBytes.indexOfFirst { it.contentEquals(bytes) }
        if (index < 0) return null
        val band = when (index / 2) {
            0 -> ClosenessBand.COLDER
            1 -> ClosenessBand.UNCHANGED
            else -> ClosenessBand.WARMER
        }
        val emulation = if (index % 2 == 0) AdultEmulation.NONE else AdultEmulation.EMULATED
        return DigestV3(3, band, emulation)
    }

    /**
     * Validates an in-process digest. With byte-equality carrying the full shape there is no
     * cross-field interaction left; the schema version is the only rule.
     */
    fun validate(digest: DigestV3): DigestV3? = when {
        digest.schemaVersion != 3 -> null
        else -> digest
    }
}
