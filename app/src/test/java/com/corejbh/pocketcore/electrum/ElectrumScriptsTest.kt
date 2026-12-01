package com.corejbh.pocketcore.electrum

import com.corejbh.pocketcore.core.BitcoinNetwork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two conversions an Electrum wallet depends on, against published vectors.
 *
 * The scripthash is the whole contract between a wallet and a server that does
 * not share its keys: the wallet hashes its own script and asks about the result,
 * so a server that hashes the bytes in the other order answers "nothing" to every
 * question and looks empty rather than broken. The vectors here are BIP 173 and
 * BIP 350 addresses, the genesis coinbase address, and scripts captured from a
 * real block (see [ElectrumBlockFixture]).
 */
class ElectrumScriptsTest {

    @Test
    fun `scripthash is sha256 of the script reversed`() {
        // From a regtest block: a P2WPKH output and its scripthash, hashed by
        // Python's hashlib and reversed by hand.
        val (script, expected) = ElectrumBlockFixture.SCRIPTHASHES.first()
        assertEquals(expected, ElectrumScripts.scripthash(script))
    }

    @Test
    fun `every script in the captured block hashes the same way as the fixture`() {
        for ((script, expected) in ElectrumBlockFixture.SCRIPTHASHES) {
            assertEquals("script $script", expected, ElectrumScripts.scripthash(script))
        }
    }

    @Test
    fun `scripthash refuses text that is not hex`() {
        assertNull(ElectrumScripts.scripthash("zz"))
        assertNull(ElectrumScripts.scripthash("abc"))
        assertNull(ElectrumScripts.scripthash(""))
    }

    @Test
    fun `bech32 version 0 key hash address becomes a p2wpkh script`() {
        // BIP 173 test vector.
        val address = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
        assertEquals(
            "0014751e76e8199196d454941c45d1b3a323f1433bd6",
            ElectrumScripts.scriptPubKey(address, BitcoinNetwork.MAINNET)
        )
    }

    @Test
    fun `bech32 version 0 script hash address becomes a p2wsh script`() {
        val address = "bc1qrp33g0q5c5txsp9arysrx4k6zdkfs4nce4xj0gdcccefvpysxf3qccfmv3"
        val script = ElectrumScripts.scriptPubKey(address, BitcoinNetwork.MAINNET)
        assertNotNull(script)
        assertTrue(script!!.startsWith("0020"))
        assertEquals(34 * 2, script.length)
    }

    @Test
    fun `bech32m taproot address becomes a version 1 witness script`() {
        // BIP 350 test vector: the internal key is the generator point.
        val address = "bc1p0xlxvlhemja6c4dqv22uapctqupfhlxm9h8z3k2e72q4k9hcz7vqzk5jj0"
        assertEquals(
            "512079be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798",
            ElectrumScripts.scriptPubKey(address, BitcoinNetwork.MAINNET)
        )
    }

    @Test
    fun `a bech32 address is refused on the wrong network`() {
        val mainnet = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
        assertNull(ElectrumScripts.scriptPubKey(mainnet, BitcoinNetwork.SIGNET))
        assertNull(ElectrumScripts.scriptPubKey(mainnet, BitcoinNetwork.TESTNET4))
    }

    @Test
    fun `a corrupted checksum is refused`() {
        assertNull(ElectrumScripts.scriptPubKey("bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t5", BitcoinNetwork.MAINNET))
    }

    @Test
    fun `mixed case is refused as bech32 requires`() {
        assertNull(ElectrumScripts.scriptPubKey("bc1Qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4", BitcoinNetwork.MAINNET))
    }

    @Test
    fun `base58 p2pkh address becomes the genesis coinbase script`() {
        assertEquals(
            "76a91462e907b15cbf27d5425399ebf6f0fb50ebb88f1888ac",
            ElectrumScripts.scriptPubKey("1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa", BitcoinNetwork.MAINNET)
        )
    }

    @Test
    fun `base58 p2sh address becomes a p2sh script`() {
        val script = ElectrumScripts.scriptPubKey("3J98t1WpEZ73CNmQviecrnyiWrnqRhWNLy", BitcoinNetwork.MAINNET)
        assertNotNull(script)
        assertTrue(script!!.startsWith("a914"))
        assertTrue(script.endsWith("87"))
    }

    @Test
    fun `a mainnet base58 address is refused on signet`() {
        assertNull(ElectrumScripts.scriptPubKey("1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa", BitcoinNetwork.SIGNET))
    }

    @Test
    fun `a testnet address becomes its own script`() {
        // tb1 is the human readable part of the public test networks.
        val script = ElectrumScripts.scriptPubKey("tb1qw508d6qejxtdg4y5r3zarvary0c5xw7kxpjzsx", BitcoinNetwork.SIGNET)
        assertNotNull(script)
        assertEquals("0014751e76e8199196d454941c45d1b3a323f1433bd6", script)
    }

    @Test
    fun `an address that is not an address at all is refused`() {
        assertNull(ElectrumScripts.scriptPubKey("hello", BitcoinNetwork.MAINNET))
        assertNull(ElectrumScripts.scriptPubKey("", BitcoinNetwork.MAINNET))
        assertNull(ElectrumScripts.scriptPubKey("xpub6CUGRUonZSQ4TWtTMmzXdrXDtypWKiKrhko4egpiMZbpiaQL2jkwSB1icqYh2cfDfVxdx4df189oLKnC5fSwqPfgyP3hooxujYzAu3fDVmz", BitcoinNetwork.MAINNET))
    }

    @Test
    fun `a scripthash of an address matches the script it decodes to`() {
        val address = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
        val script = ElectrumScripts.scriptPubKey(address, BitcoinNetwork.MAINNET)!!
        assertEquals(ElectrumScripts.scripthash(script), ElectrumScripts.scripthashOf(address, BitcoinNetwork.MAINNET))
        assertFalse(ElectrumScripts.scripthashOf(address, BitcoinNetwork.MAINNET)!!.contains('-'))
    }
}
