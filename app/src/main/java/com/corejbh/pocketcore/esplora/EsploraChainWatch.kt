package com.corejbh.pocketcore.esplora

import com.corejbh.pocketcore.electrum.ElectrumBlock
import com.corejbh.pocketcore.electrum.ElectrumOutpoint
import org.json.JSONArray
import org.json.JSONObject

/** A confirmed spend found in a block, with the block it was found in. */
data class EsploraSpend(val txid: String, val vin: Int, val height: Long, val blockHash: String)

/**
 * What this server has learned about transactions that belong to no watched
 * wallet: the height of a transaction, and how far the blocks have been read for
 * the spend of an output.
 *
 * A Lightning client asks about exactly these. A channel's funding output pays a
 * two-party script, so the wallet index never holds it, and the node has no
 * `txindex` to ask. Both facts are cheap to keep and expensive to find again, so
 * they are kept across restarts ([exportState]): a channel that closed while the
 * app was off is found from where the reading stopped, not from the funding
 * block.
 *
 * The maps are bounded, oldest question first, because any local client can ask
 * about any output.
 */
class EsploraChainWatch(private val capacity: Int = 1_000) {

    private data class Watched(val nextHeight: Long, val spend: EsploraSpend?)

    private val lock = Any()
    private val outpoints = bounded<ElectrumOutpoint, Watched>()
    private val heights = bounded<String, Long>()
    private var revision = 0L

    private fun <K, V> bounded() = object : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>) = size > capacity
    }

    /** Grows with every change, so a caller can tell whether there is something to save. */
    fun revision(): Long = synchronized(lock) { revision }

    fun heightOf(txid: String): Long? = synchronized(lock) { heights[txid] }

    fun rememberHeight(txid: String, height: Long): Unit = synchronized(lock) {
        if (height > 0L && heights.put(txid, height) != height) revision++
    }

    fun forgetHeight(txid: String): Unit = synchronized(lock) {
        if (heights.remove(txid) != null) revision++
    }

    fun isWatched(outpoint: ElectrumOutpoint): Boolean = synchronized(lock) { outpoints[outpoint] != null }

    fun spendOf(outpoint: ElectrumOutpoint): EsploraSpend? = synchronized(lock) { outpoints[outpoint]?.spend }

    /** The first block that still has to be read for a spend of [outpoint], or null when it is new. */
    fun nextHeight(outpoint: ElectrumOutpoint): Long? = synchronized(lock) { outpoints[outpoint]?.nextHeight }

    /**
     * The node's UTXO set held [outpoint] when the tip was [tip]: no block up to
     * there spends it. A few blocks are kept in hand, because a reorganisation
     * can replace them with ones that do.
     */
    fun seenUnspent(outpoint: ElectrumOutpoint, tip: Long) = readTo(outpoint, tip + 1 - REORG_MARGIN)

    /** Every block below [nextHeight] has been read and holds no spend of [outpoint]. */
    fun readTo(outpoint: ElectrumOutpoint, nextHeight: Long): Unit = synchronized(lock) {
        val height = nextHeight.coerceAtLeast(0L)
        val known = outpoints[outpoint]
        if (known != null && known.spend == null && known.nextHeight >= height) return
        outpoints[outpoint] = Watched(height, null)
        revision++
    }

    fun found(outpoint: ElectrumOutpoint, spend: EsploraSpend): Unit = synchronized(lock) {
        outpoints[outpoint] = Watched(spend.height, spend)
        heights[spend.txid] = spend.height
        revision++
    }

    /** The block [outpoint]'s spend was found in left the chain: read again from before it. */
    fun rewind(outpoint: ElectrumOutpoint): Unit = synchronized(lock) {
        val known = outpoints[outpoint] ?: return
        known.spend?.let { heights.remove(it.txid) }
        outpoints[outpoint] = Watched((known.nextHeight - REORG_MARGIN).coerceAtLeast(0L), null)
        revision++
    }

    fun clear(): Unit = synchronized(lock) {
        outpoints.clear()
        heights.clear()
        revision++
    }

    fun exportState(): JSONObject = synchronized(lock) {
        val spends = JSONArray()
        for ((outpoint, watched) in outpoints) {
            val entry = JSONObject().put("t", outpoint.txid).put("n", outpoint.vout).put("next", watched.nextHeight)
            watched.spend?.let {
                entry.put("by", it.txid).put("vin", it.vin).put("h", it.height).put("block", it.blockHash)
            }
            spends.put(entry)
        }
        val known = JSONObject()
        for ((txid, height) in heights) known.put(txid, height)
        JSONObject().put("v", 1).put("outpoints", spends).put("heights", known)
    }

    /** Replaces the state with a saved one. False, and empty, when it cannot be read. */
    fun importState(json: JSONObject): Boolean = synchronized(lock) {
        clear()
        if (json.optInt("v", 0) != 1) return false
        json.optJSONArray("outpoints")?.let { saved ->
            for (position in 0 until saved.length()) {
                val entry = saved.optJSONObject(position) ?: continue
                val txid = entry.optString("t", "")
                val vout = entry.optInt("n", -1)
                if (txid.length != 64 || vout < 0) continue
                val spend = entry.optString("by", "").takeIf { it.length == 64 }?.let {
                    EsploraSpend(it, entry.optInt("vin", 0), entry.optLong("h", 0L), entry.optString("block", ""))
                }
                outpoints[ElectrumOutpoint(txid, vout)] = Watched(entry.optLong("next", 0L), spend)
            }
        }
        json.optJSONObject("heights")?.let { saved ->
            for (txid in saved.keys()) heights[txid] = saved.optLong(txid, 0L)
        }
        true
    }

    companion object {
        const val REORG_MARGIN = 6L
    }
}

/**
 * Finds the block that spent an output by reading blocks forward from where
 * [watch] says the reading stopped.
 *
 * Reading is bounded by [budgetMs] per question, because the client that asks
 * gives up after ten seconds. A question that runs out of time keeps its place,
 * so asking again goes on from there and always ends.
 *
 * @param hashAt the hash of the block at a height
 * @param blockHex a block's bytes as hex, or null when the node has pruned it
 */
class EsploraSpendScan(
    private val watch: EsploraChainWatch,
    private val hashAt: suspend (Long) -> String,
    private val blockHex: suspend (String) -> String?,
    private val budgetMs: Long = 4_000L,
    private val clock: () -> Long = System::currentTimeMillis
) {
    sealed interface Result {
        data class Found(val spend: EsploraSpend) : Result

        /** Out of time; [next] is the block the next question starts at. */
        data class MoreToRead(val next: Long) : Result

        /** Every block up to the tip was read and none spends the output. */
        object NotInChain : Result

        /** The node no longer has the block at [height], so the spend cannot be looked for past it. */
        data class Pruned(val height: Long) : Result
    }

    /** [from] is the block that created the output; it is used for an output seen for the first time. */
    suspend fun find(outpoint: ElectrumOutpoint, from: Long, tip: Long): Result {
        watch.spendOf(outpoint)?.let { known ->
            if (known.height <= tip && hashAt(known.height) == known.blockHash) return Result.Found(known)
            watch.rewind(outpoint)
        }
        val started = clock()
        val needle = needle(outpoint)
        // An output cannot be spent before the block that created it.
        var height = maxOf(watch.nextHeight(outpoint) ?: from, from)
        while (height <= tip) {
            if (clock() - started >= budgetMs) {
                watch.readTo(outpoint, height)
                return Result.MoreToRead(height)
            }
            val hash = hashAt(height)
            val hex = blockHex(hash)
            if (hex == null) {
                watch.readTo(outpoint, height)
                return Result.Pruned(height)
            }
            spenderIn(hex, needle, outpoint)?.let { (txid, vin) ->
                val spend = EsploraSpend(txid, vin, height, hash)
                watch.found(outpoint, spend)
                return Result.Found(spend)
            }
            height++
        }
        watch.seenUnspent(outpoint, tip)
        return Result.NotInChain
    }

    companion object {
        /** An input names the output it spends as the txid's internal bytes and a little-endian index. */
        internal fun needle(outpoint: ElectrumOutpoint): String =
            outpoint.txid.lowercase().chunked(2).reversed().joinToString("") +
                (0 until 4).joinToString("") { "%02x".format((outpoint.vout ushr (8 * it)) and 0xff) }

        /**
         * The transaction and input of a block that spend [outpoint]. The bytes are
         * searched first, which skips parsing for nearly every block; a match is
         * then confirmed on the parsed inputs, since a script may hold any bytes.
         */
        internal fun spenderIn(blockHex: String, needle: String, outpoint: ElectrumOutpoint): Pair<String, Int>? {
            if (!blockHex.contains(needle)) return null
            val txs = ElectrumBlock.transactions(blockHex) ?: return null
            for (tx in txs) {
                val vin = tx.inputs.indexOfFirst {
                    !it.coinbase && it.vout == outpoint.vout && it.txid.equals(outpoint.txid, ignoreCase = true)
                }
                if (vin >= 0) return tx.txid to vin
            }
            return null
        }
    }
}
