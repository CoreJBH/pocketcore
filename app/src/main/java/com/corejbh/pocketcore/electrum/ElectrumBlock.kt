package com.corejbh.pocketcore.electrum

import java.security.MessageDigest

/** One input of a parsed transaction: the outpoint it spends. */
data class ElectrumTxInput(val txid: String, val vout: Int, val coinbase: Boolean = false)

/** One output of a parsed transaction. */
data class ElectrumTxOutput(val vout: Int, val valueSat: Long, val scriptHex: String)

/** A transaction as the index needs it: what it spends and what it creates. */
data class ElectrumTx(
    val txid: String,
    val inputs: List<ElectrumTxInput>,
    val outputs: List<ElectrumTxOutput>
) {
    val isCoinbase: Boolean get() = inputs.isEmpty() || inputs[0].coinbase
}

/**
 * Reads a block's raw bytes into the few facts the Electrum index needs.
 *
 * A pruned node cannot answer "which of my addresses did this block touch?" for
 * blocks it no longer stores, and it has no wallet database to ask either. What
 * it can always answer is the block itself, as hex (`getblock <hash> 0`), for
 * every block it still holds - which is every block from the prune horizon up,
 * and therefore every block that arrives while the server is on.
 *
 * Parsing that hex is deliberately not a JSON job: a full block decoded with
 * verbosity 2 is several megabytes of text for a phone to tokenize, while the
 * same block as bytes is one linear pass that allocates only the scripts the
 * index keeps. The txid is recomputed from the transaction's own bytes - never
 * taken from a field - so a transaction the node reports and a transaction this
 * parser reports can be compared byte for byte, which is what the unit test
 * against a captured regtest block does.
 *
 * Only what an Electrum server needs is kept: inputs (the outpoints spent) and
 * outputs (value and script). Signature scripts and witnesses are walked to
 * find the next field and then dropped: nothing here validates a transaction,
 * because the node already did that before it stored the block.
 */
object ElectrumBlock {

    /** Varint and length sanity cap: no block holds this many of anything. */
    private const val MAX_COUNT = 4_000_000

    /**
     * Every transaction of [blockHex], or null when the hex is not a block this
     * parser can read (odd length, non-hex, truncated, or a count that cannot
     * be real).
     */
    fun transactions(blockHex: String): List<ElectrumTx>? {
        val bytes = hexBytes(blockHex.trim()) ?: return null
        val reader = Reader(bytes)
        // The 80-byte header is not needed: height and hash come from the RPC
        // call that produced this block, and the merkle root is read from the
        // header separately when a wallet asks for a proof.
        if (bytes.size < 81) return null
        reader.skip(80)
        val count = reader.varInt() ?: return null
        if (count < 0 || count > MAX_COUNT) return null
        val out = ArrayList<ElectrumTx>(minOf(count, 4096))
        repeat(count) {
            val tx = reader.transaction() ?: return null
            out.add(tx)
        }
        return out
    }

    /** The txids of [blockHex] in block order, or null when it cannot be read. */
    fun txids(blockHex: String): List<String>? = transactions(blockHex)?.map { it.txid }

    /**
     * One transaction given as its own hex - a mempool transaction, which has no
     * block around it. Null when the hex is not a transaction this parser can
     * read.
     */
    fun transaction(txHex: String): ElectrumTx? {
        val bytes = hexBytes(txHex.trim()) ?: return null
        if (bytes.size < 10) return null
        return Reader(bytes).transaction()
    }

    private fun hexBytes(hex: String): ByteArray? {
        if (hex.isEmpty() || hex.length % 2 != 0) return null
        val out = ByteArray(hex.length / 2)
        for (index in out.indices) {
            val high = Character.digit(hex[index * 2], 16)
            val low = Character.digit(hex[index * 2 + 1], 16)
            if (high < 0 || low < 0) return null
            out[index] = ((high shl 4) or low).toByte()
        }
        return out
    }

    /**
     * A cursor over the block bytes.
     *
     * Every read returns null instead of throwing when the bytes run out, so a
     * block that was truncated in transit is reported as unreadable instead of
     * as an exception inside a background poll.
     */
    private class Reader(private val bytes: ByteArray) {
        private var position = 0

        fun skip(count: Int) {
            position += count
        }

        private fun remaining(): Int = bytes.size - position

        private fun byte(): Int? {
            if (remaining() < 1) return null
            return bytes[position++].toInt() and 0xFF
        }

        private fun take(count: Int): ByteArray? {
            if (count < 0 || remaining() < count) return null
            val slice = bytes.copyOfRange(position, position + count)
            position += count
            return slice
        }

        fun varInt(): Int? {
            val first = byte() ?: return null
            return when (first) {
                in 0..0xFC -> first
                0xFD -> {
                    val low = byte() ?: return null
                    val high = byte() ?: return null
                    low or (high shl 8)
                }
                0xFE -> {
                    val value = unsignedInt() ?: return null
                    if (value > MAX_COUNT.toLong()) return null
                    value.toInt()
                }
                else -> {
                    val value = unsignedLong() ?: return null
                    if (value > MAX_COUNT.toLong()) return null
                    value.toInt()
                }
            }
        }

        private fun unsignedInt(): Long? {
            var value = 0L
            for (index in 0 until 4) {
                val next = byte() ?: return null
                value = value or (next.toLong() shl (8 * index))
            }
            return value
        }

        private fun unsignedLong(): Long? {
            var value = 0L
            for (index in 0 until 8) {
                val next = byte() ?: return null
                value = value or (next.toLong() shl (8 * index))
            }
            return value
        }

        fun transaction(): ElectrumTx? {
            val start = position
            val version = take(4) ?: return null
            // BIP 144: a zero marker followed by a non-zero flag means the
            // transaction carries witnesses. The marker byte replaces the input
            // count, so it is read before the count and never counted as one.
            val marker = if (remaining() >= 2 && bytes[position].toInt() == 0x00 &&
                bytes[position + 1].toInt() != 0x00
            ) {
                position += 2
                true
            } else {
                false
            }
            val bodyStart = position
            val inputCount = varInt() ?: return null
            if (inputCount < 0 || inputCount > MAX_COUNT) return null
            val inputs = ArrayList<ElectrumTxInput>(minOf(inputCount, 1024))
            repeat(inputCount) {
                val prevHash = take(32) ?: return null
                val vout = unsignedInt() ?: return null
                val scriptLength = varInt() ?: return null
                skip(scriptLength)
                if (remaining() < 0) return null
                skip(4) // nSequence
                if (remaining() < 0) return null
                val coinbase = prevHash.all { it.toInt() == 0 } && vout == 0xFFFFFFFFL
                inputs.add(ElectrumTxInput(prevHash.toHexReversed(), vout.toInt(), coinbase))
            }
            val outputCount = varInt() ?: return null
            if (outputCount < 0 || outputCount > MAX_COUNT) return null
            val outputs = ArrayList<ElectrumTxOutput>(minOf(outputCount, 1024))
            repeat(outputCount) {
                val value = unsignedLong() ?: return null
                val scriptLength = varInt() ?: return null
                val script = take(scriptLength) ?: return null
                outputs.add(ElectrumTxOutput(outputs.size, value, script.toHex()))
            }
            val bodyEnd = position
            if (marker) {
                // One witness stack per input, walked and dropped.
                repeat(inputCount) {
                    val items = varInt() ?: return null
                    if (items < 0 || items > MAX_COUNT) return null
                    repeat(items) {
                        val length = varInt() ?: return null
                        skip(length)
                        if (remaining() < 0) return null
                    }
                }
            }
            val lockTime = take(4) ?: return null
            // The txid covers the serialization without the witness: version,
            // the input and output sections as they were read, and the lock
            // time. Slicing the original bytes means nothing is re-encoded.
            val legacy = ByteArray(4 + (bodyEnd - bodyStart) + 4)
            version.copyInto(legacy, 0)
            bytes.copyInto(legacy, 4, bodyStart, bodyEnd)
            lockTime.copyInto(legacy, 4 + (bodyEnd - bodyStart))
            return ElectrumTx(hash256(legacy).toHexReversed(), inputs, outputs)
        }
    }

    private fun hash256(bytes: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(digest.digest(bytes))
    }

    /** A hash as the hex form the RPC sends: internal bytes read backwards. */
    private fun ByteArray.toHexReversed(): String {
        val hex = "0123456789abcdef"
        val builder = StringBuilder(size * 2)
        for (index in indices.reversed()) {
            val value = this[index].toInt() and 0xFF
            builder.append(hex[value ushr 4]).append(hex[value and 0x0F])
        }
        return builder.toString()
    }

    private fun ByteArray.toHex(): String {
        val hex = "0123456789abcdef"
        val builder = StringBuilder(size * 2)
        for (byte in this) {
            val value = byte.toInt() and 0xFF
            builder.append(hex[value ushr 4]).append(hex[value and 0x0F])
        }
        return builder.toString()
    }
}
