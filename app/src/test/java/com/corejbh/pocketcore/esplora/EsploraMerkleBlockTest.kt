package com.corejbh.pocketcore.esplora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/**
 * The BIP-37 `MerkleBlock` this server answers `/tx/{txid}/merkleblock-proof`
 * with.
 *
 * The vectors below were printed by Bitcoin Core 29's `gettxoutproof` on a
 * regtest chain: block 102 has one transaction, 104 three, 106 five, 107 six and
 * 108 seven, and each named proof is that node's own bytes for that transaction
 * in that block. A builder that gets a rule of the tree wrong - a subtree that
 * should stay a hash descended into, a duplicate last hash not repeated, a right
 * child past the width not repeating its left - still produces a valid tree for
 * some block sizes and an unparseable one for others, so the comparison is byte
 * for byte rather than a root check.
 *
 * The second test rebuilds the header's Merkle root from the serialized bytes
 * alone, the way a verifier does: it reads the flags and hashes back out and
 * walks the tree they describe. That is what proves the proof stands on its own
 * rather than matching one particular implementation's memory order.
 */
class EsploraMerkleBlockTest {

    private class Vector(
        val header: String,
        val txids: List<String>,
        val txid: String,
        val expected: String
    )

    private val vectors = listOf(
        // One transaction: the root is the txid, the tree has a single node.
        Vector(
            header = "00000020f76865b5491ac36187f5d903796019a212344037511f37c29ef22d04fc5d067071573ecf4e0b9749ba574c17829d7b0107982f70e6f19f5e25004a2e0cc94baa86ef0e6bffff7f2001000000",
            txids = listOf("aa4bc90c2e4a00255e9ff1e6702f9807017b9d82174c57ba49970b4ecf3e5771"),
            txid = "aa4bc90c2e4a00255e9ff1e6702f9807017b9d82174c57ba49970b4ecf3e5771",
            expected = "00000020f76865b5491ac36187f5d903796019a212344037511f37c29ef22d04fc5d067071573ecf4e0b9749ba574c17829d7b0107982f70e6f19f5e25004a2e0cc94baa86ef0e6bffff7f2001000000010000000171573ecf4e0b9749ba574c17829d7b0107982f70e6f19f5e25004a2e0cc94baa0101"
        ),
        // Three transactions, the last one: level 0 has an odd width, so the
        // last hash is stored once and repeated when the parent is hashed.
        Vector(
            header = "00000020579ab047fe11c32e108e2bce152180b77fc4b49c7b6d905227345714ad46823c8cdb3bdb6a50c3d4417aa77c344b32296c48b756a21f0a75e37d922ddea21c7987ef0e6bffff7f2001000000",
            txids = listOf(
                "820dfe00af44ffdce1d474ee08f81b0a56a7056b59b7b5210cf14e669878b120",
                "f70d3cd2488547fdd8f6880bedc6f03a62027ed6ede2f080813e9f6bf85b4b4f",
                "69519d076fa34334145fe7b53e69631e937863f30b03535ad7d14d2072e8ce8e",
            ),
            txid = "69519d076fa34334145fe7b53e69631e937863f30b03535ad7d14d2072e8ce8e",
            expected = "00000020579ab047fe11c32e108e2bce152180b77fc4b49c7b6d905227345714ad46823c8cdb3bdb6a50c3d4417aa77c344b32296c48b756a21f0a75e37d922ddea21c7987ef0e6bffff7f2001000000030000000210dad4a8156cbd7d2c88c4cb5f15b1d6c46ec5a678c0de77da445f69bfd714938ecee872204dd1d75a53030bf36378931e63693eb5e75f143443a36f079d5169010d"
        ),
        // Five transactions, the last one: an odd width at two levels, so the
        // hash and its repeat have to agree at both.
        Vector(
            header = "0000002094588f7141d08227d95839842ea1d0246a9d75958bb8810974ff8a7a9ec5345b9bb3601bc986819c70a4cf8260d1bc283e70f182eaf53e1f1b3eb89111dd048187ef0e6bffff7f2001000000",
            txids = listOf(
                "2c806ef5b52a858d27d853d81c471ad0db15a7dc11147866ef45f7d69d3f885e",
                "7886dc13e447e89b6a04dcb81e49878d45077718c745ad24cea942af555e6523",
                "2747af6156220bb709f32e0516c5d6e78cdaf0a35b296cd1b7ca89aea3b2a2b8",
                "96f3b0555953bc45a367a768636f2beedfcfd3d6189426446dddfedd902fcdd2",
                "bff64715fcf81e51004d58436e43af1cbce39a3a7b66657ffe3d26cfc1c06ce5",
            ),
            txid = "bff64715fcf81e51004d58436e43af1cbce39a3a7b66657ffe3d26cfc1c06ce5",
            expected = "0000002094588f7141d08227d95839842ea1d0246a9d75958bb8810974ff8a7a9ec5345b9bb3601bc986819c70a4cf8260d1bc283e70f182eaf53e1f1b3eb89111dd048187ef0e6bffff7f200100000005000000025c7ff71bc40beefbbe921e5feda6fd5274b85254afb341bb4c42821f7018cef7e56cc0c1cf263dfe7f65667b3a9ae3bc1caf436e43584d00511ef8fc1547f6bf011d"
        ),
        // Six transactions, the fourth: a match in the middle of a full level, so
        // both subtrees exist and the proof carries a sibling rather than a repeat.
        Vector(
            header = "000000204ad334d6cb03b43035675b14e670418b648b79dcfff837f79eae2ed3055d6f11c5e054eea07a119c6c5752ce9b73df5b63f35df68678d301baf214fa0252dc8f87ef0e6bffff7f2001000000",
            txids = listOf(
                "95f0ba6152ef3b17e84676e764a98ed9c0345cbb0e296e296de78869ceef2889",
                "606e99829798bd88798c1aa3d82877aa94e8b601f7ba64d2a5ca27771ff6af07",
                "c8fedefde0feb07e0767209ac54b35e57da1176fa79d9818125791927532e60e",
                "a9929da727f1284c44c8a2464ef67cfed4530edd6f492e64f8a00491c3e6dd33",
                "bad387f50dd25934227e861038e3a4816900e532283745a10149662b1ede7357",
                "1eec912da18285eb383306eb5ccbcebfaf8809a2eaf36f11bb0bf05dc3208599",
            ),
            txid = "a9929da727f1284c44c8a2464ef67cfed4530edd6f492e64f8a00491c3e6dd33",
            expected = "000000204ad334d6cb03b43035675b14e670418b648b79dcfff837f79eae2ed3055d6f11c5e054eea07a119c6c5752ce9b73df5b63f35df68678d301baf214fa0252dc8f87ef0e6bffff7f200100000006000000046b1553835d3682c38c0c9371c392023add5a8f93ef3d5baf152a89e521325c9a0ee632759291571218989da76f17a17de5354bc59a2067077eb0fee0fddefec833dde6c39104a0f8642e496fdd0e53d4fe7cf64e46a2c8444c28f127a79d92a9274f205e372c7f645895b24dbbd898e4ac36a7b9ca4d217272f185df9c51e3b1012b"
        ),
        // Seven transactions, the last one: an odd width at two levels again, in
        // a tree whose height is three.
        Vector(
            header = "000000200f90bdd4d55bfdaab7d577a1ad7c7a9310e15681ccb3c5a516e4cd8e0606e36af1ec6ff1c4fddf2d50a850b3e3b771321e2163d791e2def7548d1868a754712187ef0e6bffff7f2000000000",
            txids = listOf(
                "7971f3781d1fd637aa8e9c1f88c58067cf6d329bfd27e7a589178b68b120befa",
                "b73885519a244de47baada0fb0ad936510fb79fe1c6a274c530d5bac39fa5d44",
                "14a5fe989250db48925b0cb3131291ccd45055900f8923998bfb777fc8b8ed44",
                "c5fdc1220137fb560aa5009c01ed0c5770c8aea450edc1874e603126e0acb754",
                "671afba40bf048aaac06c968a31c8a4eb914f2b86d41fdda830f9b8eea9868c5",
                "72515f6d7533e5c2e32d445e7461c89381f0988253534d4aee7c137adf7a00ce",
                "34ff4a9094907248d58314c575235b5cb549a21470fcbfd7992d6ca9cf5dd6d1",
            ),
            txid = "34ff4a9094907248d58314c575235b5cb549a21470fcbfd7992d6ca9cf5dd6d1",
            expected = "000000200f90bdd4d55bfdaab7d577a1ad7c7a9310e15681ccb3c5a516e4cd8e0606e36af1ec6ff1c4fddf2d50a850b3e3b771321e2163d791e2def7548d1868a754712187ef0e6bffff7f200000000007000000037acce3e4f2a7d8d7387a72aa75217be4b740436d2e0a5cb4c589eae93c3d9d559621fb1eef39a8faeae8801edc297d144b22a191a0a269f0b99ef20ed9c69766d1d65dcfa96c2d99d7bffc7014a249b55c5b2375c51483d548729094904aff340135"
        ),
    )

    @Test
    fun `the proof is the bytes a node printed for the same block`() {
        for (vector in vectors) {
            val proof = EsploraMerkleBlock.build(vector.header, vector.txids, vector.txid)
            assertNotNull("no proof for ${vector.txid}", proof)
            assertEquals(
                "proof for ${vector.txid} in a ${vector.txids.size}-transaction block",
                vector.expected,
                proof
            )
        }
    }

    @Test
    fun `every transaction of a block has a proof that rebuilds the header's merkle root`() {
        for (count in 1..12) {
            val txids = (1..count).map { "%064x".format(it * 7919) }
            val root = merkleRoot(txids)
            // A header whose Merkle root is the one these leaves hash to; the
            // rest of it has no meaning to the tree and is left zero.
            val header = ByteArray(80)
            root.copyInto(header, 36)
            val headerHex = header.toHex()

            for (position in txids.indices) {
                val proof = EsploraMerkleBlock.build(headerHex, txids, txids[position])
                assertNotNull("no proof for index $position of $count", proof)
                val parsed = parseProof(proof!!)
                assertEquals("height of the tree is not readable", count.toLong(), parsed.transactions)
                assertEquals("the proof's header is not the block's", headerHex, parsed.header.toHex())
                assertEquals(
                    "the proof does not rebuild the root for index $position of $count",
                    root.toHex(),
                    parsed.root().toHex()
                )
                assertEquals(
                    "the proof names another transaction for index $position of $count",
                    listOf(position),
                    parsed.matchedIndexes()
                )
            }
        }
    }

    @Test
    fun `a transaction the block does not hold has no proof`() {
        val vector = vectors[3]
        assertNull(
            EsploraMerkleBlock.build(vector.header, vector.txids, "ff".repeat(32))
        )
        // A header that is not 80 bytes, a txid that is not 32 bytes of hex, and
        // a block with no transactions are all refused rather than guessed at.
        assertNull(EsploraMerkleBlock.build("00".repeat(79), vector.txids, vector.txid))
        assertNull(EsploraMerkleBlock.build(vector.header, vector.txids, "nothex"))
        assertNull(EsploraMerkleBlock.build(vector.header, emptyList(), vector.txid))
        assertNull(EsploraMerkleBlock.build(vector.header, listOf(vector.txid, "zz"), vector.txid))
    }

    /**
     * A `MerkleBlock` read back the way a client reads it: the header, the
     * transaction count, the hashes and the flags, and then the root the flags
     * and hashes rebuild.
     *
     * This is deliberately a second implementation of the tree, not the builder's
     * own: the builder writes the bytes, and this walks them as a verifier with
     * nothing else in common. A mistake in the bit packing or in the order of the
     * hashes survives one direction and not the other.
     */
    private inner class Proof(
        val header: ByteArray,
        val transactions: Long,
        private val hashes: List<ByteArray>,
        private val flags: List<Boolean>
    ) {
        private var bitRead = 0
        private var hashRead = 0
        val matched = ArrayList<Int>()

        fun root(): ByteArray = extract(height(transactions), 0)

        private fun width(level: Int): Long = (transactions + (1L shl level) - 1) shr level

        private fun height(transactions: Long): Int {
            var level = 0
            while (width(level) > 1) level++
            return level
        }

        private fun extract(level: Int, position: Int): ByteArray {
            assertTrue("the proof ran out of flags", bitRead < flags.size)
            val holdsMatch = flags[bitRead++]
            if (level == 0 || !holdsMatch) {
                assertTrue("the proof ran out of hashes", hashRead < hashes.size)
                val hash = hashes[hashRead++]
                if (level == 0 && holdsMatch) matched.add(position)
                return hash
            }
            val left = extract(level - 1, position * 2)
            val right = if (position * 2 + 1 < width(level - 1)) {
                extract(level - 1, position * 2 + 1)
            } else {
                left
            }
            return hash256(left, right)
        }

        /** The leaf indexes the proof claims, in the order it stored them. */
        fun matchedIndexes(): List<Int> = matched.toList()

    }

    /** A `MerkleBlock` in hex, read into the pieces the verifier above walks. */
    private fun parseProof(hex: String): Proof {
        val bytes = hex.toBytes()
        assertTrue("a proof is longer than its header", bytes.size > 84)
        var offset = 84
        val hashCount = readVarInt(bytes, offset)
        offset += hashCount.second
        val hashes = ArrayList<ByteArray>()
        repeat(hashCount.first.toInt()) {
            hashes.add(bytes.copyOfRange(offset, offset + 32))
            offset += 32
        }
        val flagBytes = readVarInt(bytes, offset)
        offset += flagBytes.second
        val flags = ArrayList<Boolean>()
        repeat(flagBytes.first.toInt() * 8) { index ->
            val byte = bytes[offset + index / 8].toInt()
            flags.add((byte shr (index % 8)) and 1 == 1)
        }
        val transactions = (bytes[80].toLong() and 0xFF) or
            ((bytes[81].toLong() and 0xFF) shl 8) or
            ((bytes[82].toLong() and 0xFF) shl 16) or
            ((bytes[83].toLong() and 0xFF) shl 24)
        return Proof(bytes.copyOfRange(0, 80), transactions, hashes, flags)
    }

    /** A CompactSize and how many bytes it took to write it. */
    private fun readVarInt(bytes: ByteArray, offset: Int): Pair<Long, Int> {
        val first = bytes[offset].toInt() and 0xFF
        return when (first) {
            0xFD -> ((bytes[offset + 1].toLong() and 0xFF) or
                ((bytes[offset + 2].toLong() and 0xFF) shl 8)) to 3
            0xFE -> (0 until 4).fold(0L) { total, index ->
                total or ((bytes[offset + 1 + index].toLong() and 0xFF) shl (8 * index))
            } to 5
            else -> first.toLong() to 1
        }
    }

    /** The Merkle root of a full block's txid list, as a block header stores it. */
    private fun merkleRoot(txids: List<String>): ByteArray {
        var layer = txids.map { it.toBytes().reversedArray() }
        while (layer.size > 1) {
            val next = ArrayList<ByteArray>()
            var index = 0
            while (index < layer.size) {
                val left = layer[index]
                val right = if (index + 1 < layer.size) layer[index + 1] else left
                next.add(hash256(left, right))
                index += 2
            }
            layer = next
        }
        return layer[0]
    }

    private fun hash256(left: ByteArray, right: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(left)
        digest.update(right)
        return digest.digest(digest.digest())
    }

    private fun String.toBytes(): ByteArray {
        val out = ByteArray(length / 2)
        for (index in out.indices) {
            out[index] = ((Character.digit(this[index * 2], 16) shl 4) or
                Character.digit(this[index * 2 + 1], 16)).toByte()
        }
        return out
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it.toInt() and 0xFF) }
}
