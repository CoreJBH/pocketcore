package com.corejbh.pocketcore.esplora

import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/**
 * The BIP-37 `MerkleBlock` that proves one transaction belongs to its block: the
 * body of `GET /tx/{txid}/merkleblock-proof`.
 *
 * This is not the JSON branch `/tx/{txid}/merkle-proof` serves. Both forms exist
 * because two different clients ask for them: `esplora-client`'s
 * `get_merkle_proof` reads the JSON one, and its `get_merkle_block` - which is
 * the call `lightning-transaction-sync` makes for a channel's funding
 * transaction, `get_confirmed_tx` in `esplora.rs` - decodes this one's body as
 * hex and parses it as a `bitcoin::MerkleBlock`. A 404 on that path is not an
 * error to the client: it reads as `Ok(None)`, no block, and a funding
 * transaction LDK can never place in a block stays unconfirmed for as long as
 * the channel exists. So the bytes here are a contract, not a summary.
 *
 * The serialization is BIP-37's, byte for byte what Bitcoin Core's
 * `gettxoutproof` prints and what the `bitcoin` crate's consensus decoder reads:
 *
 * ```
 * 80 bytes                block header, as `getblockheader <hash> false` prints
 * uint32 little-endian    nTransactions, the block's total transaction count
 * varint + 32 bytes each  hashes, in internal byte order, partial tree depth-first
 * varint + bytes          flags, one bit per stored node of the tree, LSB first
 * ```
 *
 * The tree is built the way Core's `CPartialMerkleTree` builds it, and all three
 * of its rules are load-bearing: a node whose subtree holds no match is stored
 * as a hash and never descended into (that is the whole point - the proof is
 * small), an odd level duplicates its last hash, and a right child past the
 * tree's width repeats its left hash. A tree built with any of those wrong still
 * hashes to a correct root often enough that a root check alone would not catch
 * it; [EsploraMerkleBlockTest] therefore compares the serialized bytes with
 * vectors a real node produced, and rebuilds each header's Merkle root from the
 * bytes alone.
 *
 * Hashes inside the proof are in internal byte order - the order a block header
 * stores its Merkle root in - not the display order a txid is printed in. That
 * reversal is the one thing a hand-written builder gets wrong, and it is why the
 * txids coming in are read the same way a reader reads them and written out the
 * other way only where the header needs it.
 */
object EsploraMerkleBlock {

    /** The 80 bytes of a block header; a longer or shorter string is not one. */
    private const val HEADER_BYTES = 80

    /**
     * The hex of the `MerkleBlock` proving [txid] is in the block whose header is
     * [headerHex] and whose txids are [txids] in block order, or null when the
     * arguments cannot describe such a proof: a header that is not 80 bytes, a
     * txid that is not 32 bytes of hex, or a [txid] the list does not hold.
     *
     * The answer is lowercase hex, as Core prints it and as the client's hex
     * decoder accepts.
     */
    fun build(headerHex: String, txids: List<String>, txid: String): String? {
        val header = bytes(headerHex) ?: return null
        if (header.size != HEADER_BYTES) return null
        if (txids.isEmpty()) return null
        val leaves = ArrayList<ByteArray>(txids.size)
        for (text in txids) {
            val leaf = bytes(text) ?: return null
            if (leaf.size != 32) return null
            // A txid is printed with its bytes reversed; the tree hashes the
            // bytes the block header commits to.
            leaves.add(leaf.reversedArray())
        }
        val position = txids.indexOfFirst { it.equals(txid, ignoreCase = true) }
        if (position < 0) return null
        val matched = BooleanArray(leaves.size)
        matched[position] = true
        val tree = Tree(leaves)
        tree.traverse(tree.height, 0, matched)
        return tree.serialized(header)
    }

    /**
     * The partial tree of one block: the flags and hashes a verifier needs, in
     * the order a depth-first walk of the full tree would meet them.
     *
     * [width] and [height] are Core's `CalcTreeWidth` and `CalcTreeHeight`: the
     * tree is the smallest one that covers every transaction, and a level whose
     * width is not a power of two has a right-most node that stands for its
     * left child alone.
     */
    private class Tree(private val leaves: List<ByteArray>) {

        private val bits = ArrayList<Boolean>(leaves.size * 2)
        private val hashes = ArrayList<ByteArray>(leaves.size)

        val height: Int
            get() {
                var level = 0
                while (width(level) > 1) level++
                return level
            }

        /** How many nodes the tree has at [level]; level 0 is the transactions. */
        private fun width(level: Int): Int =
            (leaves.size + (1 shl level) - 1) shr level

        /**
         * The hash of the node at ([level], [position]) over the whole tree.
         *
         * A level-0 node is its transaction's txid; otherwise the node is the
         * double-SHA256 of its children, with the left hash repeated when there
         * is no right child - a node whose subtree does not reach the end of the
         * transaction list.
         */
        private fun hash(level: Int, position: Int): ByteArray {
            if (level == 0) return leaves[position]
            val left = hash(level - 1, position * 2)
            val right = if (position * 2 + 1 < width(level - 1)) {
                hash(level - 1, position * 2 + 1)
            } else {
                left
            }
            return sha256d(left, right)
        }

        /**
         * Walks the tree from ([level], [position]), recording what a verifier
         * needs: whether a node's subtree holds a match, and, for a node that is
         * a leaf of the partial tree, its hash.
         *
         * A node is a leaf of the partial tree when it is a transaction, or when
         * nothing below it matched - which is what keeps the proof proportional
         * to the number of matches rather than to the block.
         */
        fun traverse(level: Int, position: Int, matched: BooleanArray) {
            var holdsMatch = false
            var first = position shl level
            val end = (position + 1) shl level
            while (first < end && first < leaves.size) {
                if (matched[first]) {
                    holdsMatch = true
                    break
                }
                first++
            }
            bits.add(holdsMatch)
            if (level == 0 || !holdsMatch) {
                hashes.add(hash(level, position))
                return
            }
            traverse(level - 1, position * 2, matched)
            if (position * 2 + 1 < width(level - 1)) {
                traverse(level - 1, position * 2 + 1, matched)
            }
        }

        /** The BIP-37 bytes of this tree, after the block header. */
        fun serialized(header: ByteArray): String {
            val out = ByteArrayOutputStream(header.size + 16 + hashes.size * 32 + bits.size / 8)
            out.write(header)
            out.write(leaves.size and 0xFF)
            out.write((leaves.size shr 8) and 0xFF)
            out.write((leaves.size shr 16) and 0xFF)
            out.write((leaves.size shr 24) and 0xFF)
            compactSize(out, hashes.size.toLong())
            for (store in hashes) out.write(store)
            val flags = ByteArray((bits.size + 7) / 8)
            for (index in bits.indices) {
                if (bits[index]) {
                    flags[index / 8] = (flags[index / 8].toInt() or (1 shl (index % 8))).toByte()
                }
            }
            compactSize(out, flags.size.toLong())
            out.write(flags)
            return out.toByteArray().toHex()
        }
    }

    /** Bitcoin's `CompactSize`: the length prefix the serialization uses. */
    private fun compactSize(out: ByteArrayOutputStream, value: Long) {
        when {
            value < 0xFD -> out.write(value.toInt())
            value <= 0xFFFF -> {
                out.write(0xFD)
                out.write((value and 0xFF).toInt())
                out.write((value shr 8 and 0xFF).toInt())
            }
            value <= 0xFFFFFFFFL -> {
                out.write(0xFE)
                for (shift in 0..24 step 8) out.write((value shr shift and 0xFF).toInt())
            }
            else -> {
                out.write(0xFF)
                for (shift in 0..56 step 8) out.write((value shr shift and 0xFF).toInt())
            }
        }
    }

    private fun sha256d(left: ByteArray, right: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(left)
        digest.update(right)
        return digest.digest(digest.digest())
    }

    private fun bytes(hex: String): ByteArray? {
        val text = hex.trim()
        if (text.length % 2 != 0) return null
        val out = ByteArray(text.length / 2)
        for (index in out.indices) {
            val high = Character.digit(text[index * 2], 16)
            val low = Character.digit(text[index * 2 + 1], 16)
            if (high < 0 || low < 0) return null
            out[index] = ((high shl 4) or low).toByte()
        }
        return out
    }

    private fun ByteArray.toHex(): String {
        val digits = "0123456789abcdef"
        val builder = StringBuilder(size * 2)
        for (value in this) {
            val byte = value.toInt() and 0xFF
            builder.append(digits[byte ushr 4]).append(digits[byte and 0x0F])
        }
        return builder.toString()
    }
}
