package com.companionapp.privatechat

import com.companion2.module.OutboundBoundary
import com.companion2.module.SessionOutcome
import com.companion2.module.SessionRecord
import com.companion2.module.Turn
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** No crypto: tags bytes so a round-trip is observable and a wrong codec is detectable. */
private class PassthroughCodec : VaultCodec {
    var destroyed = false
        private set

    override fun encrypt(plain: ByteArray): ByteArray =
        byteArrayOf(MAGIC) + plain.map { (it.toInt() xor KEY).toByte() }.toByteArray()

    override fun decrypt(enc: ByteArray): ByteArray {
        require(enc.isNotEmpty() && enc[0] == MAGIC) { "not our ciphertext" }
        return enc.copyOfRange(1, enc.size).map { (it.toInt() xor KEY).toByte() }.toByteArray()
    }

    override fun destroy() {
        destroyed = true
    }

    private companion object {
        const val MAGIC: Byte = 0x42
        const val KEY: Int = 0x5A
    }
}

private class CodecRegistry {
    val codecs = mutableMapOf<Long, PassthroughCodec>()
    fun forVariant(id: Long): PassthroughCodec = codecs.getOrPut(id) { PassthroughCodec() }
}

class PrivateStorageTest {

    private lateinit var dir: File

    @BeforeTest
    fun setUp() {
        dir = Files.createTempDirectory("private-storage-test").toFile()
    }

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun variantPersistsAcrossInstances() {
        val storeCodec = PassthroughCodec()
        val registry = CodecRegistry()
        val store = PrivateModuleStore(dir, storeCodec, registry::forVariant)

        val v = store.createVariant("alpha", OutboundBoundary.Policy.SEALED, 1000L)
        assertEquals(listOf(v), store.variants())

        val reopened = PrivateModuleStore(dir, storeCodec, registry::forVariant)
        assertEquals(listOf(v), reopened.variants())
        assertEquals(v, reopened.variant(v.variantId))
    }

    @Test
    fun variantDataRoundTripsAndIsIsolated() {
        val storeCodec = PassthroughCodec()
        val registry = CodecRegistry()
        val store = PrivateModuleStore(dir, storeCodec, registry::forVariant)

        val a = store.createVariant("A", OutboundBoundary.Policy.SEALED, 1L)
        val b = store.createVariant("B", OutboundBoundary.Policy.DIGEST, 2L)

        val sessionId = store.openSession(
            a.variantId,
            SessionRecord(variantId = a.variantId, startedAt = 10L, snapshotJson = "{}")
        )
        store.addTurn(
            a.variantId,
            Turn(variantId = a.variantId, sessionId = sessionId, role = "user", text = "hi", at = 11L)
        )
        store.addOutcome(
            a.variantId,
            SessionOutcome(
                variantId = a.variantId,
                closenessStep = 1,
                stop = false,
                policy = OutboundBoundary.Policy.DIGEST,
                createdAt = 12L
            )
        )
        store.put(a.variantId, "k", "v")

        // B's namespace is empty.
        assertTrue(store.sessions(b.variantId).isEmpty())
        assertTrue(store.turns(b.variantId, sessionId).isEmpty())
        assertTrue(store.getOutcomes(b.variantId).isEmpty())
        assertNull(store.get(b.variantId, "k"))

        val reopened = PrivateModuleStore(dir, storeCodec, registry::forVariant)
        assertEquals(1, reopened.sessions(a.variantId).size)
        assertEquals("hi", reopened.turns(a.variantId, sessionId).single().text)
        assertEquals(1, reopened.getOutcomes(a.variantId).size)
        assertEquals("v", reopened.get(a.variantId, "k"))
    }

    @Test
    fun deleteVariantRemovesFileAndDestroysKey() {
        val storeCodec = PassthroughCodec()
        val registry = CodecRegistry()
        val store = PrivateModuleStore(dir, storeCodec, registry::forVariant)

        val v = store.createVariant("gone", OutboundBoundary.Policy.SEALED, 1L)
        val file = File(dir, "variant-${v.variantId}.json")
        assertTrue(file.exists())

        assertTrue(store.deleteVariant(v.variantId))
        assertFalse(file.exists())
        assertTrue(store.variants().isEmpty())
        assertTrue(registry.codecs[v.variantId]!!.destroyed)
        assertFalse(store.deleteVariant(v.variantId))
    }

    @Test
    fun gateStoragePersists() {
        val codec = PassthroughCodec()
        val gate = PrivateGateStorage(dir, codec)
        assertNull(gate.get("missing"))
        gate.put("k", "v")
        assertEquals("v", gate.get("k"))

        val reopened = PrivateGateStorage(dir, codec)
        assertEquals("v", reopened.get("k"))
        assertNull(reopened.get("missing"))
    }

    @Test
    fun corruptVariantsFileStartsEmpty() {
        val storeCodec = PassthroughCodec()
        val registry = CodecRegistry()
        val store = PrivateModuleStore(dir, storeCodec, registry::forVariant)
        store.createVariant("x", OutboundBoundary.Policy.SEALED, 1L)

        File(dir, "variants.json").writeBytes(byteArrayOf(1, 2, 3, 4, 5))

        val reopened = PrivateModuleStore(dir, storeCodec, registry::forVariant)
        assertTrue(reopened.variants().isEmpty())
    }

    // --- B9 audit closure: deleted-variant rejection, isolation, remnants, corruption ---

    @Test
    fun deletedVariantRejectsReadsAndWritesWithoutRecreatingFiles() {
        val storeCodec = PassthroughCodec()
        val registry = CodecRegistry()
        val store = PrivateModuleStore(dir, storeCodec, registry::forVariant)

        val v = store.createVariant("gone", OutboundBoundary.Policy.SEALED, 1L)
        val file = File(dir, "variant-${v.variantId}.json")
        assertTrue(file.exists())

        assertTrue(store.deleteVariant(v.variantId))
        assertFalse(file.exists())

        // Reads return empty and never recreate the file.
        assertNull(store.get(v.variantId, "k"))
        assertTrue(store.turns(v.variantId, 1L).isEmpty())
        assertTrue(store.sessions(v.variantId).isEmpty())
        assertFalse(file.exists(), "reads on a deleted variant must not recreate its file")

        // Writes are rejected and never recreate the file or metadata.
        runCatching { store.put(v.variantId, "k", "v") }
        runCatching {
            store.addTurn(
                v.variantId,
                Turn(variantId = v.variantId, sessionId = 1L, role = "user", text = "hi", at = 2L)
            )
        }
        assertFalse(file.exists(), "writes on a deleted variant must not recreate its file")
        assertTrue(store.variants().isEmpty(), "a deleted variant must not be re-added to metadata")
    }

    @Test
    fun noCrossVariantReads() {
        val storeCodec = PassthroughCodec()
        val registry = CodecRegistry()
        val store = PrivateModuleStore(dir, storeCodec, registry::forVariant)

        val a = store.createVariant("A", OutboundBoundary.Policy.SEALED, 1L)
        val b = store.createVariant("B", OutboundBoundary.Policy.SEALED, 2L)

        val sessionId = store.openSession(
            a.variantId,
            SessionRecord(variantId = a.variantId, startedAt = 10L, snapshotJson = "{}")
        )
        store.addTurn(
            a.variantId,
            Turn(variantId = a.variantId, sessionId = sessionId, role = "user", text = "secret", at = 11L)
        )
        store.put(a.variantId, "k", "v")

        // A sees its own data.
        assertEquals("secret", store.turns(a.variantId, sessionId).single().text)
        assertEquals("v", store.get(a.variantId, "k"))

        // None of A's data is visible through B.
        assertTrue(store.turns(b.variantId, sessionId).isEmpty())
        assertTrue(store.sessions(b.variantId).isEmpty())
        assertNull(store.get(b.variantId, "k"))
    }

    @Test
    fun deleteVariantLeavesNoReadableRemnants() {
        val storeCodec = PassthroughCodec()
        val registry = CodecRegistry()
        val store = PrivateModuleStore(dir, storeCodec, registry::forVariant)

        val v = store.createVariant("gone", OutboundBoundary.Policy.SEALED, 1L)
        store.put(v.variantId, "k", "v")
        val file = File(dir, "variant-${v.variantId}.json")
        assertTrue(file.exists())

        assertTrue(store.deleteVariant(v.variantId))
        assertFalse(file.exists(), "variant file must not exist on disk after deleteVariant")
        assertFalse(File(dir, "variant-${v.variantId}.json.tmp").exists())
    }

    @Test
    fun corruptVariantFileStartsFreshWithoutAffectingOtherVariants() {
        val storeCodec = PassthroughCodec()
        val registry = CodecRegistry()
        val store = PrivateModuleStore(dir, storeCodec, registry::forVariant)

        val a = store.createVariant("A", OutboundBoundary.Policy.SEALED, 1L)
        val b = store.createVariant("B", OutboundBoundary.Policy.SEALED, 2L)
        store.put(a.variantId, "k", "v")
        store.put(b.variantId, "k", "v")

        // Overwrite A's per-variant file with garbage bytes.
        File(dir, "variant-${a.variantId}.json").writeBytes(byteArrayOf(1, 2, 3, 4, 5))

        val reopened = PrivateModuleStore(dir, storeCodec, registry::forVariant)

        // A starts fresh, no throw.
        assertNull(reopened.get(a.variantId, "k"))
        assertTrue(reopened.turns(a.variantId, 1L).isEmpty())
        assertTrue(reopened.sessions(a.variantId).isEmpty())

        // B is unaffected.
        assertEquals("v", reopened.get(b.variantId, "k"))
    }
}