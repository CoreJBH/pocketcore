package com.corejbh.pocketcore.electrum

import com.corejbh.pocketcore.core.BitcoinNetwork
import com.corejbh.pocketcore.core.KeyLadder
import com.corejbh.pocketcore.core.KeySource
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * The saved index at rest: sealed, migrated and never written in the clear.
 *
 * The part that needs a phone (the Android Keystore) is behind [IndexSealer], so
 * what is tested here is the half that can be wrong in a way a phone would only
 * show at the next start: the envelope, the plaintext file of an earlier build,
 * a file that cannot be opened, and a Keystore that cannot seal anything right
 * now. The last of those is the one that must not turn into a plaintext file.
 */
class ElectrumIndexStoreTest {

    private val directory: File = Files.createTempDirectory("electrum-index").toFile()

    @After
    fun tearDown() {
        directory.deleteRecursively()
    }

    /** A sealer whose envelope is reversible without a Keystore. */
    private class TestSealer(var available: Boolean = true) : IndexSealer {
        var opens = 0

        override fun seal(plain: ByteArray): ByteArray? {
            if (!available) return null
            return PREFIX.toByteArray(Charsets.ISO_8859_1) + scramble(plain)
        }

        override fun open(stored: ByteArray): ByteArray? {
            opens++
            val prefix = PREFIX.toByteArray(Charsets.ISO_8859_1)
            if (stored.size < prefix.size) return null
            if (!stored.copyOfRange(0, prefix.size).contentEquals(prefix)) return null
            return scramble(stored.copyOfRange(prefix.size, stored.size))
        }

        /** Reversible, and enough to keep the JSON out of the file. */
        private fun scramble(bytes: ByteArray): ByteArray =
            ByteArray(bytes.size) { index -> (bytes[index].toInt() xor 0x2a).toByte() }

        companion object {
            const val PREFIX = "TEST-SEALED:"
        }
    }

    private fun payload(network: BitcoinNetwork = BitcoinNetwork.MAINNET): JSONObject = JSONObject()
        .put("network", network.name)
        .put("descriptors", "ff00")
        .put("height", 840_000L)
        .put("scripthashes", org.json.JSONArray().put("ab".repeat(32)))
        .put("utxos", org.json.JSONArray().put(JSONObject().put("txid", "cd".repeat(32)).put("value", 150_000L)))

    private fun store(sealer: IndexSealer) = ElectrumIndexStore(directory, sealer)

    private fun fileOf(network: BitcoinNetwork = BitcoinNetwork.MAINNET) =
        File(directory, "index-${network.name.lowercase()}.json")

    @Test
    fun `a saved index comes back and is not on disk in the clear`() {
        val sealer = TestSealer()
        val store = store(sealer)
        assertTrue(store.save(BitcoinNetwork.MAINNET, payload()))

        val bytes = fileOf().readBytes()
        assertTrue("the file is sealed", String(bytes, Charsets.ISO_8859_1).startsWith(TestSealer.PREFIX))
        assertFalse(
            "the wallet's scripthash is not readable in the file",
            String(bytes, Charsets.ISO_8859_1).contains("ab".repeat(32))
        )
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains("150000"))

        val restored = store.load(BitcoinNetwork.MAINNET)
        assertNotNull(restored)
        assertEquals(840_000L, restored!!.getLong("height"))
        assertEquals("ff00", restored.getString("descriptors"))
        assertEquals(1, restored.getJSONArray("utxos").length())
        assertEquals(1, sealer.opens)
    }

    @Test
    fun `the temp file of a write does not survive it`() {
        store(TestSealer()).save(BitcoinNetwork.MAINNET, payload())
        assertFalse(File(directory, "index-mainnet.json.tmp").exists())
    }

    @Test
    fun `each network keeps its own file`() {
        val store = store(TestSealer())
        store.save(BitcoinNetwork.MAINNET, payload(BitcoinNetwork.MAINNET))
        store.save(BitcoinNetwork.SIGNET, payload(BitcoinNetwork.SIGNET))

        assertEquals("MAINNET", store.load(BitcoinNetwork.MAINNET)!!.getString("network"))
        assertEquals("SIGNET", store.load(BitcoinNetwork.SIGNET)!!.getString("network"))
        assertNull("a chain this app never saved has no index", store.load(BitcoinNetwork.TESTNET4))
    }

    @Test
    fun `a plaintext index from an earlier build is read and sealed in place`() {
        // Exactly what versionCode 29 wrote: the JSON itself, in the same file.
        val plaintext = payload().toString()
        fileOf().writeText(plaintext)
        val store = store(TestSealer())

        val restored = store.load(BitcoinNetwork.MAINNET)
        assertEquals(plaintext, restored.toString())

        val onDisk = String(fileOf().readBytes(), Charsets.ISO_8859_1)
        assertTrue("the plaintext copy was replaced by a sealed one", onDisk.startsWith(TestSealer.PREFIX))
        assertFalse("the JSON is gone from the file", onDisk.contains("scripthashes"))
        // And the sealed file it left is a readable index, not just ciphertext.
        assertEquals(plaintext, store.load(BitcoinNetwork.MAINNET).toString())
    }

    @Test
    fun `a plaintext index that cannot be sealed is left readable rather than deleted`() {
        val plaintext = payload().toString()
        fileOf().writeText(plaintext)
        val store = store(TestSealer(available = false))

        assertEquals(plaintext, store.load(BitcoinNetwork.MAINNET).toString())
        assertEquals("the file still holds the index it held", plaintext, fileOf().readText())
    }

    @Test
    fun `nothing is written when no key can seal it`() {
        val store = store(TestSealer(available = false))
        assertFalse(store.save(BitcoinNetwork.MAINNET, payload()))
        assertFalse("not even an empty file", fileOf().exists())
        assertFalse(File(directory, "index-mainnet.json.tmp").exists())
    }

    @Test
    fun `a failed save leaves the previous index alone`() {
        val sealer = TestSealer()
        val store = store(sealer)
        store.save(BitcoinNetwork.MAINNET, payload())
        val before = fileOf().readBytes()

        sealer.available = false
        assertFalse(store.save(BitcoinNetwork.MAINNET, payload().put("height", 1L)))
        assertTrue("yesterday's copy is still there", before.contentEquals(fileOf().readBytes()))
        assertEquals(840_000L, store.load(BitcoinNetwork.MAINNET)!!.getLong("height"))
    }

    @Test
    fun `an index this app cannot open is no index at all`() {
        store(TestSealer()).save(BitcoinNetwork.MAINNET, payload())
        // A key that is gone, a truncated file, a file that is not JSON: each is
        // answered by a scan, never by a guess.
        assertNull("another key cannot open it", ElectrumIndexStore(directory, object : IndexSealer {
            override fun seal(plain: ByteArray): ByteArray? = null
            override fun open(stored: ByteArray): ByteArray? = null
        }).load(BitcoinNetwork.MAINNET))

        fileOf().writeText(TestSealer.PREFIX + "not json")
        assertNull(store(TestSealer()).load(BitcoinNetwork.MAINNET))

        fileOf().writeText("{ truncated")
        assertNull(store(TestSealer()).load(BitcoinNetwork.MAINNET))
    }

    // --- The real envelope over a real cipher -------------------------------

    /** A [KeySource] over a key this JVM can actually use. */
    private class JvmKeySource : KeySource {
        var key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        override fun load(): SecretKey = key
        override fun delete(): Boolean {
            key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            return true
        }
    }

    @Test
    fun `the keystore sealer seals with gcm and opens what it sealed`() {
        val sealer = KeystoreIndexSealer(KeyLadder(JvmKeySource()))
        val plain = payload().toString().toByteArray(Charsets.UTF_8)
        val sealed = sealer.seal(plain)
        assertNotNull("a key that works seals", sealed)
        assertTrue(
            "the envelope says which format this is",
            String(sealed!!.take(KeystoreIndexSealer.ENVELOPE.length).toByteArray(), Charsets.UTF_8) ==
                KeystoreIndexSealer.ENVELOPE
        )
        assertFalse(
            "the payload is not in the envelope",
            String(sealed, Charsets.UTF_8).contains("scripthashes")
        )
        val opened = sealer.open(sealed)
        assertNotNull(opened)
        assertTrue(plain.contentEquals(opened!!))
    }

    @Test
    fun `a fresh iv means two seals of one payload differ`() {
        val sealer = KeystoreIndexSealer(KeyLadder(JvmKeySource()))
        val plain = "{\"height\":840000}".toByteArray()
        val first = sealer.seal(plain)!!
        val second = sealer.seal(plain)!!
        assertFalse("the same bytes twice would leak that nothing changed", first.contentEquals(second))
        assertTrue(plain.contentEquals(sealer.open(first)!!))
        assertTrue(plain.contentEquals(sealer.open(second)!!))
    }

    @Test
    fun `a sealed index is not opened by another key or after tampering`() {
        val sealer = KeystoreIndexSealer(KeyLadder(JvmKeySource()))
        val sealed = sealer.seal("{\"height\":840000}".toByteArray())!!

        val otherKey = KeystoreIndexSealer(KeyLadder(JvmKeySource()))
        assertNull("a key that is not the sealing key opens nothing", otherKey.open(sealed))

        // One flipped character inside the ciphertext: the tag has to fail.
        val text = String(sealed, Charsets.UTF_8)
        val body = text.substringAfterLast(':')
        val tampered = text.substringBeforeLast(':') + ":" +
            (if (body.first() == 'A') "B" else "A") + body.substring(1)
        assertNull(sealer.open(tampered.toByteArray(Charsets.UTF_8)))

        assertNull(sealer.open(ByteArray(0)))
        assertNull(sealer.open("PCIX1:notbase64:notbase64".toByteArray()))
    }

    @Test
    fun `a plaintext file is not mistaken for a sealed one`() {
        // The store asks the sealer only about a file that is not plaintext; the
        // sealer itself refuses anything without the envelope.
        val sealer = KeystoreIndexSealer(KeyLadder(JvmKeySource()))
        assertNull(sealer.open("{\"height\":840000}".toByteArray()))
    }
}
