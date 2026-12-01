package com.corejbh.pocketcore.electrum

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** A transaction output identified without its script. */
data class ElectrumOutpoint(val txid: String, val vout: Int)

/**
 * One unspent output of a watched script.
 *
 * [height] is the block the output was confirmed in, and 0 means it exists only
 * in the mempool - the same convention `blockchain.scripthash.listunspent`
 * uses, so no conversion happens between the index and the protocol.
 */
data class ElectrumUtxo(
    val txid: String,
    val vout: Int,
    val scriptHex: String,
    val scripthash: String,
    val satoshis: Long,
    val height: Long,
    val coinbase: Boolean = false
) {
    val outpoint: ElectrumOutpoint get() = ElectrumOutpoint(txid, vout)
}

/** One line of `blockchain.scripthash.get_history`. */
data class ElectrumHistoryEntry(val txid: String, val height: Long)

/**
 * A confirmed spend of a coin the index was watching: which transaction spent
 * it, with which input, in which block.
 *
 * Kept after the coin leaves the unspent set because it is the only record this
 * node can produce of a spending transaction: it runs without `txindex`, so
 * given an outpoint nothing else here can name the transaction that took it.
 * Esplora's `/tx/{txid}/outspend/{n}` is answered from this.
 */
data class ElectrumSpend(
    val txid: String,
    val vin: Int,
    val height: Long,
    val scripthash: String
)

/** `blockchain.scripthash.get_balance`, in satoshis. */
data class ElectrumBalance(val confirmed: Long, val unconfirmed: Long)

/** Which wallet an indexed script belongs to, for the screen and for refunds of work. */
data class ElectrumScriptOwner(
    val walletId: String,
    val label: String,
    val address: String,
    val branch: Int,
    val index: Int
)

/**
 * What the server knows about the watched scripts right now.
 *
 * The index is a plain in-memory structure with one lock around it, because the
 * things that write it - the initial `scantxoutset` walk, each new block, each
 * mempool transaction - and the things that read it - one Electrum request per
 * connected wallet, on its own thread - genuinely run at the same time. Locking
 * is coarse on purpose: the writes are short (a block's transactions are parsed
 * before the lock is taken) and a request that waits a millisecond behind a
 * block is still a fast request.
 *
 * **What is in it, and what is not.** A pruned node hands over the current UTXO
 * set and every block after the prune horizon; it has no record of the
 * transactions that spent an output before that. So confirmed history begins
 * with what the scan found: the funding transaction of each unspent output the
 * wallet still holds, at its block height. From then on every block and every
 * mempool transaction is read as it arrives, so spends and receives after that
 * point do appear - and this is exactly the limitation the screen states:
 * "Pruned node: shows current UTXO balance & new activity; pre-snapshot history
 * unavailable".
 *
 * The balance is therefore *not* a sum of history. It is the set of unspent
 * outputs the scan found, minus what the mempool has since spent, plus what the
 * mempool has since created. A wallet that recomputed a balance from the history
 * this server can honestly produce (funding transactions only) would be right;
 * one that expects every historical spend will notice the gap, which is why the
 * note is on screen and in `server.features`.
 */
class ElectrumIndex {

    private val lock = Any()

    /** scripthash -> wallet script. */
    private val owners = HashMap<String, ElectrumScriptOwner>()

    /** scriptPubKey hex -> scripthash, so a block can be matched without hashing per output. */
    private val scripts = HashMap<String, String>()

    /** Confirmed unspent outputs of our scripts. */
    private val confirmed = HashMap<ElectrumOutpoint, ElectrumUtxo>()

    /** scripthash -> txid -> block height, for confirmed transactions that touch it. */
    private val history = HashMap<String, MutableMap<String, Long>>()

    /** Our mempool transactions, by txid, in arrival order. */
    private val mempool = LinkedHashMap<String, MempoolEntry>()

    /** outpoint -> txid of the mempool transaction spending it. */
    private val mempoolSpends = HashMap<ElectrumOutpoint, String>()

    /**
     * outpoint -> the confirmed spend that removed it, for coins this index held.
     *
     * Bounded by the wallet's own activity rather than by the chain: only an
     * output that was in the unspent set this server serves can enter, and the
     * scan that rebuilds that set clears it.
     */
    private val confirmedSpends = HashMap<ElectrumOutpoint, ElectrumSpend>()

    /** txid -> block height, for every confirmed transaction the history names. */
    private val txHeights = HashMap<String, Long>()

    /**
     * The last few blocks this index applied, newest last, so a reorganisation
     * can be undone without walking the chainstate again.
     *
     * A block entry records the coins it took out of the unspent set (a rollback
     * has to put them back), the mempool entries it cleared because it mined
     * them, and the tip it replaced. Coins the block *added* need no record:
     * anything confirmed above the rollback height leaves the set by its height.
     * The log is capped at [MAX_UNDO_BLOCKS]; a fork deeper than that, or one
     * whose blocks the node has pruned, is answered by a fresh `scantxoutset`
     * scan instead (versionCode 29).
     */
    private val undo = ArrayDeque<BlockUndo>()

    private data class BlockUndo(
        val height: Long,
        val hash: String,
        val previousTipHeight: Long,
        val previousTipHash: String,
        val removedUtxos: List<ElectrumUtxo>,
        val droppedMempool: List<MempoolEntry>
    )

    private var tipHeight = 0L
    private var tipHash = ""

    /**
     * The block a scan or an imported index left the tip at.
     *
     * The undo log starts at the first block applied *after* the base, so the
     * base's own hash is not in it; the fork walk needs it to recognise a fork
     * that reaches exactly back to where the scan ended (versionCode 29).
     */
    private var anchorHeight = 0L
    private var anchorHash = ""
    private var scanHeight = 0L
    private var scanFinishedAt = 0L

    /** One of our transactions as it waits in the mempool. */
    data class MempoolEntry(
        val txid: String,
        val outputs: List<ElectrumUtxo>,
        val spends: List<ElectrumOutpoint>,
        val scripthashes: Set<String>,
        val feeSat: Long?
    )

    /** A consistent copy of everything the screen shows, taken under the lock. */
    data class Summary(
        val scriptCount: Int,
        val utxoCount: Int,
        val satoshis: Long,
        val mempoolCount: Int,
        val tipHeight: Long,
        val scanHeight: Long,
        val scanFinishedAt: Long
    )

    // --- Writers -----------------------------------------------------------

    /**
     * Replaces the watched scripts. Called when a wallet is added, removed or
     * re-derived; the caller rebuilds the balances from a scan afterwards,
     * because the confirmed set refers to scripts that may no longer exist.
     */
    fun installOwners(next: Map<String, ElectrumScriptOwner>, nextScripts: Map<String, String>) {
        synchronized(lock) {
            owners.clear()
            owners.putAll(next)
            scripts.clear()
            scripts.putAll(nextScripts)
        }
    }

    /** Drops every piece of derived state, keeping the watched scripts. */
    fun clearBalances() {
        synchronized(lock) {
            confirmed.clear()
            history.clear()
            txHeights.clear()
            mempool.clear()
            mempoolSpends.clear()
            confirmedSpends.clear()
            scanHeight = 0L
            scanFinishedAt = 0L
        }
    }

    /** The owner of a watched scripthash, or null when no wallet claims it. */
    fun owner(scripthash: String): ElectrumScriptOwner? = synchronized(lock) { owners[scripthash] }

    fun hasScript(scripthash: String): Boolean = synchronized(lock) { owners.containsKey(scripthash) }

    fun ownerOfScript(scriptHex: String): String? =
        synchronized(lock) { scripts[scriptHex.trim().lowercase()] }

    /**
     * Replaces the confirmed state with what `scantxoutset` found.
     *
     * The scan is the only source of pre-existing history there is, so the
     * confirmed set and the confirmed history are rebuilt from it together: an
     * output that the node no longer reports unspent is not in the index either,
     * whether it was spent last week or five minutes before this scan.
     */
    fun applyScan(utxos: List<ElectrumUtxo>, height: Long, scannedAt: Long) {
        synchronized(lock) {
            confirmed.clear()
            history.clear()
            txHeights.clear()
            // The scan describes the UTXO set as it is now: a spend that
            // happened before it is not in the set and was never watched here.
            confirmedSpends.clear()
            // A scan is a new base: the blocks applied before it describe a
            // chain the scan has just re-read, and undoing one of them would
            // restore a coin the set no longer has.
            undo.clear()
            for (utxo in utxos) {
                confirmed[utxo.outpoint] = utxo
                entryHistory(utxo.scripthash, utxo.txid, utxo.height)
                txHeights[utxo.txid] = utxo.height
            }
            scanHeight = height
            scanFinishedAt = scannedAt
        }
    }

    /**
     * Applies one block: outputs that pay a watched script become unspent, inputs
     * that spend one are removed from the unspent set, and each touched script
     * gets the transaction into its history.
     *
     * Returns the scripthashes whose status changed, which is what the server
     * sends to subscribers.
     */
    fun applyBlock(height: Long, hash: String, txs: List<ElectrumTx>): Set<String> {
        synchronized(lock) {
            val changed = LinkedHashSet<String>()
            val removed = ArrayList<ElectrumUtxo>()
            val dropped = ArrayList<MempoolEntry>()
            val previousTipHeight = tipHeight
            val previousTipHash = tipHash
            for (tx in txs) {
                // A transaction that was in the mempool and is now mined must not
                // be counted twice: its mempool entry goes first, and the block's
                // own view of it is what remains.
                dropMempoolLocked(tx.txid, changed, dropped)
                val touchedScripts = LinkedHashSet<String>()
                for (output in tx.outputs) {
                    val script = output.scriptHex.lowercase()
                    val scripthash = scripts[script] ?: continue
                    val utxo = ElectrumUtxo(
                        txid = tx.txid,
                        vout = output.vout,
                        scriptHex = script,
                        scripthash = scripthash,
                        satoshis = output.valueSat,
                        height = height
                    )
                    confirmed[utxo.outpoint] = utxo
                    entryHistory(scripthash, tx.txid, height)
                    changed.add(scripthash)
                    touchedScripts.add(scripthash)
                }
                for ((vin, input) in tx.inputs.withIndex()) {
                    if (input.coinbase) continue
                    val outpoint = ElectrumOutpoint(input.txid, input.vout)
                    val spent = confirmed.remove(outpoint) ?: continue
                    // The coin left while this index was watching: this spend is
                    // now the only thing that can answer for that outpoint.
                    removed.add(spent)
                    confirmedSpends[outpoint] = ElectrumSpend(tx.txid, vin, height, spent.scripthash)
                    entryHistory(spent.scripthash, tx.txid, height)
                    changed.add(spent.scripthash)
                    touchedScripts.add(spent.scripthash)
                }
                // The height is what `blockchain.transaction.get` needs to find
                // a confirmed transaction on a node that runs without txindex.
                if (touchedScripts.isNotEmpty()) txHeights[tx.txid] = height
            }
            if (tipHeight == 0L || height > tipHeight) {
                tipHeight = height
                tipHash = hash
            }
            // Only a block that advanced the tip is undoable: a block at or below
            // it was applied by a caller that did not roll back first, and the
            // entry would describe a step of a chain the tip has already left.
            if (height > previousTipHeight) {
                undo.addLast(
                    BlockUndo(height, hash, previousTipHeight, previousTipHash, removed, dropped)
                )
                while (undo.size > MAX_UNDO_BLOCKS) undo.removeFirst()
            }
            return changed
        }
    }

    /**
     * Records a mempool transaction if it touches a watched script.
     *
     * Returns the scripthashes whose status changed (empty when the transaction
     * is somebody else's, which is the common case and must stay cheap).
     */
    fun applyMempool(tx: ElectrumTx, feeSat: Long?): Set<String> {
        synchronized(lock) {
            val outputs = ArrayList<ElectrumUtxo>(tx.outputs.size)
            val touched = LinkedHashSet<String>()
            for (output in tx.outputs) {
                val script = output.scriptHex.lowercase()
                val scripthash = scripts[script] ?: continue
                outputs.add(
                    ElectrumUtxo(
                        txid = tx.txid,
                        vout = output.vout,
                        scriptHex = script,
                        scripthash = scripthash,
                        satoshis = output.valueSat,
                        height = 0L
                    )
                )
                touched.add(scripthash)
            }
            val spends = ArrayList<ElectrumOutpoint>(tx.inputs.size)
            for (input in tx.inputs) {
                if (input.coinbase) continue
                val outpoint = ElectrumOutpoint(input.txid, input.vout)
                val scripthash = outpointOwnerLocked(outpoint) ?: continue
                spends.add(outpoint)
                touched.add(scripthash)
            }
            if (touched.isEmpty()) return emptySet()
            mempool.remove(tx.txid)
            mempool[tx.txid] = MempoolEntry(tx.txid, outputs, spends, touched, feeSat)
            rebuildMempoolSpendsLocked()
            return touched
        }
    }

    /** Forgets a mempool transaction that is gone (mined by a block we have not read yet, or evicted). */
    fun dropMempool(txid: String): Set<String> {
        synchronized(lock) {
            val changed = LinkedHashSet<String>()
            dropMempoolLocked(txid, changed)
            return changed
        }
    }

    private fun dropMempoolLocked(
        txid: String,
        changed: MutableSet<String>,
        dropped: MutableList<MempoolEntry>? = null
    ) {
        val entry = mempool.remove(txid) ?: return
        dropped?.add(entry)
        changed.addAll(entry.scripthashes)
        rebuildMempoolSpendsLocked()
    }

    private fun rebuildMempoolSpendsLocked() {
        mempoolSpends.clear()
        for (entry in mempool.values) {
            for (outpoint in entry.spends) mempoolSpends[outpoint] = entry.txid
        }
    }

    fun setTip(height: Long, hash: String) {
        synchronized(lock) {
            tipHeight = height
            tipHash = hash
            if (height > 0L && hash.isNotEmpty()) {
                anchorHeight = height
                anchorHash = hash
            }
        }
    }

    fun tip(): Pair<Long, String> = synchronized(lock) { tipHeight to tipHash }

    /**
     * The block hash this index recorded at [height], or null when it is beyond
     * the undo log.
     *
     * This is how a caller finds where a reorganisation forked: walk down from
     * the tip while the node's `getblockhash(height)` still equals what the index
     * applied there.
     */
    fun hashAt(height: Long): String? = synchronized(lock) {
        if (height == tipHeight) return tipHash
        if (height == anchorHeight && anchorHash.isNotEmpty()) return anchorHash
        undo.lastOrNull { it.height == height }?.hash
    }

    /**
     * True when [height] is a point this index can still roll back to.
     *
     * At or above the tip there is nothing to undo. Below it, the undo log has to
     * reach back to the block at [height] + 1 - otherwise the blocks that have to
     * be undone are gone from the log, and the chainstate has to be walked again.
     */
    fun canRollbackTo(height: Long): Boolean = synchronized(lock) {
        if (height >= tipHeight) return true
        val oldest = undo.firstOrNull() ?: return false
        oldest.height <= height + 1
    }

    /**
     * Undoes every block above [height], restoring what the index held before
     * them, and returns the scripthashes whose status changed.
     *
     * The blocks themselves are read again by the caller after this: the new
     * chain's blocks are applied from [height] + 1, so a transaction that is
     * re-mined at a different height gets its history and its height from the new
     * block rather than from a remembered one.
     *
     * A rollback the undo log does not reach leaves the tip's hash empty, which is
     * the signal that a scan has to rebuild the index instead.
     */
    fun rollbackTo(height: Long): Set<String> = synchronized(lock) {
        val changed = LinkedHashSet<String>()
        if (height >= tipHeight) return changed
        // Anything confirmed above the new tip is not part of the chain this index
        // now follows, whatever block put it there.
        val above = confirmed.values.filter { it.height > height }
        for (utxo in above) {
            confirmed.remove(utxo.outpoint)
            changed.add(utxo.scripthash)
        }
        var restoredHeight = tipHeight
        var restoredHash = tipHash
        while (undo.isNotEmpty() && undo.last().height > height) {
            val record = undo.removeLast()
            // The coins the block spent are unspent again on the chain it left.
            for (utxo in record.removedUtxos) {
                if (utxo.height > height) continue
                confirmed[utxo.outpoint] = utxo
                changed.add(utxo.scripthash)
            }
            // A transaction the block mined is back in the mempool: it was in the
            // set the index was holding before that block arrived.
            for (entry in record.droppedMempool) {
                mempool[entry.txid] = entry
                changed.addAll(entry.scripthashes)
            }
            restoredHeight = record.previousTipHeight
            restoredHash = record.previousTipHash
        }
        // History, transaction heights and spends recorded above the fork belong
        // to blocks that are no longer on the chain.
        val staleHistory = ArrayList<Pair<String, String>>()
        for ((scripthash, entries) in history) {
            for ((txid, entryHeight) in entries) {
                if (entryHeight > height) staleHistory.add(scripthash to txid)
            }
        }
        for ((scripthash, txid) in staleHistory) {
            val entries = history[scripthash] ?: continue
            if (entries.remove(txid) != null) changed.add(scripthash)
            if (entries.isEmpty()) history.remove(scripthash)
        }
        txHeights.entries.removeAll { it.value > height }
        confirmedSpends.entries.removeAll { it.value.height > height }
        rebuildMempoolSpendsLocked()
        if (restoredHeight > height) {
            // The log did not reach the fork: say so with an empty hash instead of
            // pretending the tip is a block this index can still describe.
            restoredHeight = height
            restoredHash = ""
        }
        if (restoredHeight < anchorHeight) {
            // The base the anchor describes has been rolled back past.
            anchorHeight = 0L
            anchorHash = ""
        }
        tipHeight = restoredHeight
        tipHash = restoredHash
        return changed
    }

    // --- Readers -----------------------------------------------------------

    /**
     * The Electrum status of a script: SHA-256, over the text
     * `txid:height:txid:height:` in history order, as hex and **not** reversed
     * (Electrum computes this one forward).
     *
     * A wallet compares this value against the one it computes from the history
     * it was given; equal means "nothing new", different means "ask again". So
     * the order has to be deterministic and has to match the order `get_history`
     * returns, which is why both come from [historyLocked].
     */
    fun status(scripthash: String): String? = synchronized(lock) {
        val entries = historyLocked(scripthash)
        if (entries.isEmpty()) return null
        val builder = StringBuilder(entries.size * 72)
        for (entry in entries) builder.append(entry.txid).append(':').append(entry.height).append(':')
        val digest = MessageDigest.getInstance("SHA-256").digest(builder.toString().toByteArray(Charsets.UTF_8))
        val hex = "0123456789abcdef"
        val out = StringBuilder(digest.size * 2)
        for (byte in digest) {
            val value = byte.toInt() and 0xFF
            out.append(hex[value ushr 4]).append(hex[value and 0x0F])
        }
        out.toString()
    }

    fun history(scripthash: String): List<ElectrumHistoryEntry> = synchronized(lock) {
        historyLocked(scripthash)
    }

    private fun historyLocked(scripthash: String): List<ElectrumHistoryEntry> {
        val confirmedEntries = history[scripthash].orEmpty()
        val out = ArrayList<ElectrumHistoryEntry>(confirmedEntries.size + 4)
        for ((txid, height) in confirmedEntries) out.add(ElectrumHistoryEntry(txid, height))
        for (entry in mempool.values) {
            if (entry.scripthashes.contains(scripthash)) out.add(ElectrumHistoryEntry(entry.txid, 0L))
        }
        // Confirmed by height, then by txid so the order is stable for two
        // transactions in the same block; unconfirmed (height 0) last, which is
        // what Electrum expects to see at the end of a history.
        return out.sortedWith(compareBy<ElectrumHistoryEntry> { if (it.height == 0L) Long.MAX_VALUE else it.height }.thenBy { it.txid })
    }

    fun balance(scripthash: String): ElectrumBalance = synchronized(lock) {
        var confirmedSat = 0L
        var unconfirmedSat = 0L
        for (utxo in confirmed.values) {
            if (utxo.scripthash != scripthash) continue
            if (mempoolSpends.containsKey(utxo.outpoint)) {
                unconfirmedSat -= utxo.satoshis
            } else {
                confirmedSat += utxo.satoshis
            }
        }
        for (entry in mempool.values) {
            for (utxo in entry.outputs) {
                if (utxo.scripthash != scripthash) continue
                if (mempoolSpends.containsKey(utxo.outpoint)) continue
                unconfirmedSat += utxo.satoshis
            }
        }
        ElectrumBalance(confirmedSat, unconfirmedSat)
    }

    fun unspent(scripthash: String): List<ElectrumUtxo> = synchronized(lock) {
        val out = ArrayList<ElectrumUtxo>()
        for (utxo in confirmed.values) {
            if (utxo.scripthash != scripthash) continue
            if (mempoolSpends.containsKey(utxo.outpoint)) continue
            out.add(utxo)
        }
        for (entry in mempool.values) {
            for (utxo in entry.outputs) {
                if (utxo.scripthash != scripthash) continue
                if (mempoolSpends.containsKey(utxo.outpoint)) continue
                out.add(utxo)
            }
        }
        out.sortWith(compareBy<ElectrumUtxo> { it.height }.thenBy { it.txid }.thenBy { it.vout })
        out
    }

    /** The block height of a confirmed transaction the server knows about. */
    fun heightOf(txid: String): Long? = synchronized(lock) {
        txHeights[txid] ?: history.values.firstNotNullOfOrNull { it[txid] }
    }

    fun isMempoolTxid(txid: String): Boolean = synchronized(lock) { mempool.containsKey(txid) }

    /**
     * The confirmed transaction that spent an outpoint this index held, or null
     * when the spend happened before the index knew the coin, or was never this
     * index's to watch.
     */
    fun spentBy(outpoint: ElectrumOutpoint): ElectrumSpend? =
        synchronized(lock) { confirmedSpends[outpoint] }

    fun mempoolTxids(): Set<String> = synchronized(lock) { mempool.keys.toSet() }

    /**
     * Every outpoint the wallet still holds, confirmed or waiting in the mempool.
     *
     * This is the list `gettxspendingprevout` is asked about: an outpoint in it
     * that the node says is being spent tells the server that a coin left the
     * wallet before the block that spends it exists.
     */
    fun heldOutpoints(): List<ElectrumOutpoint> = synchronized(lock) {
        val out = ArrayList<ElectrumOutpoint>(confirmed.size)
        for (utxo in confirmed.values) {
            if (!mempoolSpends.containsKey(utxo.outpoint)) out.add(utxo.outpoint)
        }
        for (entry in mempool.values) {
            for (utxo in entry.outputs) {
                if (!mempoolSpends.containsKey(utxo.outpoint)) out.add(utxo.outpoint)
            }
        }
        out
    }

    fun summary(): Summary = synchronized(lock) {
        // The balance the screen shows is the same one a wallet is given: coins
        // the mempool has already spent are not part of it, and coins the mempool
        // created are. Summing the confirmed map alone reported a balance that
        // ignored a payment already in flight - and an output the wallet had just
        // spent still counted until its block arrived.
        var satoshis = 0L
        var utxoCount = 0
        for (utxo in confirmed.values) {
            if (mempoolSpends.containsKey(utxo.outpoint)) continue
            satoshis += utxo.satoshis
            utxoCount++
        }
        for (entry in mempool.values) {
            for (utxo in entry.outputs) {
                if (mempoolSpends.containsKey(utxo.outpoint)) continue
                satoshis += utxo.satoshis
                utxoCount++
            }
        }
        Summary(
            scriptCount = owners.size,
            utxoCount = utxoCount,
            satoshis = satoshis,
            mempoolCount = mempool.size,
            tipHeight = tipHeight,
            scanHeight = scanHeight,
            scanFinishedAt = scanFinishedAt
        )
    }

    fun scanHeight(): Long = synchronized(lock) { scanHeight }

    fun isReady(): Boolean = synchronized(lock) { scanFinishedAt > 0L }

    /** Confirmed satoshis and unspent outputs per registered wallet, for the card. */
    fun walletTotals(): Map<String, WalletTotal> = synchronized(lock) {
        val totals = HashMap<String, WalletTotal>()
        for (owner in owners.values) {
            totals.getOrPut(owner.walletId) { WalletTotal(0L, 0) }
        }
        for (utxo in confirmed.values) {
            if (mempoolSpends.containsKey(utxo.outpoint)) continue
            val walletId = owners[utxo.scripthash]?.walletId ?: continue
            val current = totals[walletId] ?: WalletTotal(0L, 0)
            totals[walletId] = WalletTotal(current.satoshis + utxo.satoshis, current.utxoCount + 1)
        }
        for (entry in mempool.values) {
            for (utxo in entry.outputs) {
                if (mempoolSpends.containsKey(utxo.outpoint)) continue
                val walletId = owners[utxo.scripthash]?.walletId ?: continue
                val current = totals[walletId] ?: WalletTotal(0L, 0)
                totals[walletId] = WalletTotal(current.satoshis + utxo.satoshis, current.utxoCount + 1)
            }
        }
        totals
    }

    data class WalletTotal(val satoshis: Long, val utxoCount: Int)

    /** Every watched scripthash, for a broadcast after a scan rebuilt the index. */
    fun allScripthashes(): Set<String> = synchronized(lock) { owners.keys.toSet() }

    /**
     * The index as JSON, for the saved copy that spares the next start a scan.
     *
     * Only what was learned is written: the unspent outputs a scan found, the
     * history that scan and the blocks since produced, and the height of every
     * transaction in that history. The watched scripts are not stored - they are
     * derived from the wallets, which are stored separately - so a changed wallet
     * list invalidates the copy without any bookkeeping here.
     */
    fun exportState(): JSONObject = synchronized(lock) {
        val utxos = JSONArray()
        for (utxo in confirmed.values) {
            utxos.put(
                JSONObject()
                    .put("txid", utxo.txid)
                    .put("vout", utxo.vout)
                    .put("script", utxo.scriptHex)
                    .put("sh", utxo.scripthash)
                    .put("sat", utxo.satoshis)
                    .put("height", utxo.height)
                    .put("coinbase", utxo.coinbase)
            )
        }
        val historyObject = JSONObject()
        for ((scripthash, entries) in history) {
            val entryObject = JSONObject()
            for ((txid, height) in entries) entryObject.put(txid, height)
            historyObject.put(scripthash, entryObject)
        }
        val heights = JSONObject()
        for ((txid, height) in txHeights) heights.put(txid, height)
        return JSONObject()
            .put("version", 1)
            .put("tipHeight", tipHeight)
            .put("tipHash", tipHash)
            .put("scanHeight", scanHeight)
            .put("scanFinishedAt", scanFinishedAt)
            .put("utxos", utxos)
            .put("history", historyObject)
            .put("txHeights", heights)
    }

    /**
     * Restores a state produced by [exportState], or returns false and changes
     * nothing when the JSON is not one this build wrote.
     *
     * A confirmed output whose script is no longer watched is dropped: the wallet
     * list is what decides which scripts exist, and a saved copy must not be able
     * to make the server answer for a wallet that was removed.
     */
    fun importState(json: JSONObject): Boolean = synchronized(lock) {
        if (json.optInt("version", 0) != 1) return false
        val utxos = json.optJSONArray("utxos") ?: return false
        val nextConfirmed = HashMap<ElectrumOutpoint, ElectrumUtxo>()
        for (index in 0 until utxos.length()) {
            val item = utxos.optJSONObject(index) ?: return false
            val scripthash = item.optString("sh", "")
            if (!owners.containsKey(scripthash)) continue
            val utxo = ElectrumUtxo(
                txid = item.optString("txid", ""),
                vout = item.optInt("vout", 0),
                scriptHex = item.optString("script", ""),
                scripthash = scripthash,
                satoshis = item.optLong("sat", 0L),
                height = item.optLong("height", 0L),
                coinbase = item.optBoolean("coinbase", false)
            )
            if (utxo.txid.isEmpty()) return false
            nextConfirmed[utxo.outpoint] = utxo
        }
        val nextHistory = HashMap<String, MutableMap<String, Long>>()
        val historyObject = json.optJSONObject("history") ?: JSONObject()
        for (scripthash in historyObject.keys()) {
            if (!owners.containsKey(scripthash)) continue
            val entries = historyObject.optJSONObject(scripthash) ?: continue
            val map = HashMap<String, Long>()
            for (txid in entries.keys()) map[txid] = entries.optLong(txid, 0L)
            nextHistory[scripthash] = map
        }
        val nextHeights = HashMap<String, Long>()
        val heightsObject = json.optJSONObject("txHeights") ?: JSONObject()
        for (txid in heightsObject.keys()) nextHeights[txid] = heightsObject.optLong(txid, 0L)

        confirmed.clear()
        confirmed.putAll(nextConfirmed)
        history.clear()
        history.putAll(nextHistory)
        txHeights.clear()
        txHeights.putAll(nextHeights)
        // Spends are not part of the saved copy: a replayed index knows which
        // coins it holds, not which transaction took the ones it no longer has.
        confirmedSpends.clear()
        // Spends and blocks are not part of the saved copy either: a replayed
        // index knows which coins it holds and what history made them, not which
        // transaction took the ones it no longer has, nor the steps that built it.
        undo.clear()
        tipHeight = json.optLong("tipHeight", 0L)
        tipHash = json.optString("tipHash", "")
        anchorHeight = if (tipHeight > 0L && tipHash.isNotEmpty()) tipHeight else 0L
        anchorHash = if (tipHeight > 0L) tipHash else ""
        scanHeight = json.optLong("scanHeight", 0L)
        scanFinishedAt = json.optLong("scanFinishedAt", 0L)
        true
    }

    /**
     * Drops everything that belongs to a script no wallet claims any more.
     *
     * Removing a wallet has to remove its coins from the totals as well: the
     * screen would otherwise keep showing a balance for a wallet that is no
     * longer listed, and a notification would fire for a script nobody watches.
     */
    fun pruneUnowned() {
        synchronized(lock) {
            val staleScripts = confirmed.values.filter { !owners.containsKey(it.scripthash) }
            for (utxo in staleScripts) confirmed.remove(utxo.outpoint)
            val staleHistory = history.keys.filter { !owners.containsKey(it) }
            for (scripthash in staleHistory) history.remove(scripthash)
            confirmedSpends.entries.removeAll { !owners.containsKey(it.value.scripthash) }
            val staleMempool = mempool.values.filter { entry ->
                entry.scripthashes.none { owners.containsKey(it) }
            }
            for (entry in staleMempool) mempool.remove(entry.txid)
            rebuildMempoolSpendsLocked()
        }
    }

    // --- Helpers -----------------------------------------------------------

    private companion object {
        /**
         * How many applied blocks the undo log keeps.
         *
         * A mainnet reorganisation is one or two blocks, and the deepest one this
         * app has to survive is a few: 144 blocks (about a day) is far past any
         * reorg a phone will see, and it costs one small record per block. A fork
         * deeper than this is answered with a scan instead.
         */
        const val MAX_UNDO_BLOCKS = 144
    }

    private fun entryHistory(scripthash: String, txid: String, height: Long) {
        history.getOrPut(scripthash) { HashMap() }[txid] = height
    }

    /** The scripthash of an outpoint we hold, confirmed or in the mempool. */
    private fun outpointOwnerLocked(outpoint: ElectrumOutpoint): String? {
        confirmed[outpoint]?.let { return it.scripthash }
        for (entry in mempool.values) {
            entry.outputs.firstOrNull { it.outpoint == outpoint }?.let { return it.scripthash }
        }
        return null
    }
}
