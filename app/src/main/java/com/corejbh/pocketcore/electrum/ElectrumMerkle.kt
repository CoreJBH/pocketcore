package com.corejbh.pocketcore.electrum

import java.security.MessageDigest

/**
 * Merkle proof of one transaction inside a block.
 *
 * `blockchain.transaction.get_merkle` is how a wallet checks that a server it
 * does not trust is not lying about a transaction. This server is the phone's
 * own node, but the wallets that connect to it still ask - and the honest answer
 * is cheap: the block's txid list is already fetched to prove the block exists,
 * and a branch is a handful of double-SHA256 pairs.
 *
 * Hex is handled the way the RPC and the protocol both print it: a hash's
 * *display* form, which is its internal byte order read backwards. Every value
 * this file returns (a branch entry, a root) is in that form, and every value it
 * takes is read back the same way, so a caller never has to think about byte
 * order. That is exactly the kind of quiet reversal a test can catch and a
 * reader cannot, which is why [ElectrumMerkleTest] verifies a branch against the
 * merkle root in a real block header.
 */
object ElectrumMerkle {

    /** A proof for [txid] at [index]: the sibling hashes and the root. */
    data class Proof(val branch: List<String>, val root: String, val index: Int)

    /**
     * The branch that proves [txid] at [index] belongs to the block whose txids
     * are [txids], or null when the arguments do not fit together (an index
     * outside the list, or a txid at that index that is not the one given).
     *
     * An odd level duplicates its last hash, as Bitcoin's tree does, and the
     * duplicate is included in the branch the same way: a verifier rebuilds the
     * root from the branch alone and must arrive at the same value.
     */
    fun proof(txids: List<String>, index: Int): Proof? {
        if (index !in txids.indices) return null
        var layer = txids.map { it.hexToInternal() ?: return null }
        val branch = ArrayList<String>(8)
        var position = index
        while (layer.size > 1) {
            if (layer.size % 2 == 1) layer = layer + layer.last()
            val sibling = if ((position xor 1) < layer.size) position xor 1 else position
            branch.add(layer[sibling].toHexReversed())
            layer = layer.chunked(2).map { pair -> hash256(pair[0] + pair[1]) }
            position /= 2
        }
        return Proof(branch, layer[0].toHexReversed(), index)
    }

    /**
     * The root [txid] at [index] rebuilds from [branch], or null when a hash in
     * the branch is not hex. Used by the tests and by the server's own check
     * before it hands a proof out: a proof that does not rebuild the block
     * header's root is not a proof.
     */
    fun root(txid: String, index: Int, branch: List<String>): String? {
        var current = txid.hexToInternal() ?: return null
        var position = index
        for (entry in branch) {
            val sibling = entry.hexToInternal() ?: return null
            current = if (position and 1 == 0) {
                hash256(current + sibling)
            } else {
                hash256(sibling + current)
            }
            position /= 2
        }
        return current.toHexReversed()
    }

    private fun hash256(bytes: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(digest.digest(bytes))
    }

    private fun String.hexToInternal(): ByteArray? {
        val text = trim()
        if (text.length % 2 != 0) return null
        val out = ByteArray(text.length / 2)
        for (index in out.indices) {
            val high = Character.digit(text[index * 2], 16)
            val low = Character.digit(text[index * 2 + 1], 16)
            if (high < 0 || low < 0) return null
            out[index] = ((high shl 4) or low).toByte()
        }
        return out.reversedArray()
    }

    private fun ByteArray.toHexReversed(): String {
        val hex = "0123456789abcdef"
        val builder = StringBuilder(size * 2)
        for (index in indices.reversed()) {
            val value = this[index].toInt() and 0xFF
            builder.append(hex[value ushr 4]).append(hex[value and 0x0F])
        }
        return builder.toString()
    }
}
