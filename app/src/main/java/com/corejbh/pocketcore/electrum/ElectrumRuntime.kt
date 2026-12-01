package com.corejbh.pocketcore.electrum

import com.corejbh.pocketcore.BuildConfig
import com.corejbh.pocketcore.core.BitcoinNetwork
import com.corejbh.pocketcore.core.BtcAmount
import com.corejbh.pocketcore.core.Descriptors
import com.corejbh.pocketcore.core.RpcClient
import com.corejbh.pocketcore.core.RpcException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * The part of the local Electrum server that talks to the node.
 *
 * [ElectrumProtocol] answers a wallet out of [ElectrumIndex]; this class fills
 * that index and keeps it current. It is the only place that knows how a
 * descriptor becomes addresses, how a descriptor scan becomes unspent outputs,
 * and how a new block or a mempool transaction changes what the wallets see.
 *
 * **Where the addresses come from.** The node derives them. A wallet registered
 * as an `xpub`, a `zpub` or a full descriptor is normalised by
 * `getdescriptorinfo` and expanded by `deriveaddresses`, which is the same code
 * path `scantxoutset` uses to decide what belongs to the descriptor - so the
 * scripts this server watches and the outputs the scan finds can never disagree
 * about which addresses a wallet has. Implementing BIP32 derivation in Kotlin
 * would have added a second opinion that could be wrong, on a phone, with no way
 * for the user to tell which one was.
 *
 * **Where the balance comes from.** `scantxoutset` over every registered
 * descriptor in one pass. A pruned node has no history before its prune horizon;
 * it does have the current UTXO set, which is exactly what a balance is. Blocks
 * and mempool transactions that arrive afterwards are read one by one, so spends
 * and receives after the scan do appear in history and in the balance.
 *
 * **What it does not do.** It never asks the node for anything that needs a
 * wallet database, never imports a descriptor into one, and never writes to the
 * data directory. The node stays watch-only in the sense the rest of the app
 * means it: no key, no wallet, no rescan of its own.
 */
class ElectrumRuntime(
    private val index: ElectrumIndex,
    private val rpcProvider: () -> RpcClient?,
    private val networkProvider: () -> BitcoinNetwork
) : ElectrumBackend {

    override val serverVersion: String get() = "PocketCore ${BuildConfig.VERSION_NAME}"

    override val protocolVersion: String get() = PROTOCOL_VERSION

    /** Changed by the controller when a tracking pass has something to say. */
    @Volatile var note: String? = null

    private var genesisCache: String? = null

    /** Tip header cache: a wallet asking twice in a second must not cost two RPCs. */
    private var tipCache: ElectrumTip? = null
    private var tipCachedAt = 0L

    /**
     * txids whose mempool transaction this server has already looked at.
     *
     * Written by the tracking loop ([syncMempool]) and by a broadcast, which runs
     * on a connection's coroutine: the two genuinely overlap, so every access goes
     * through [mempoolLock]. An unsynchronized `LinkedHashSet` corrupted by two
     * writers can lose entries (a transaction is then re-read every pass) or, on
     * a resize, throw where a wallet's broadcast is being answered.
     */
    private val mempoolLock = Any()
    private val scannedMempool = LinkedHashSet<String>()

    private fun client(): RpcClient =
        rpcProvider() ?: throw ElectrumError(ElectrumError.SERVER, "The node is not running")

    // --- Backend: identity and state --------------------------------------

    override fun banner(): String = buildString {
        appendLine("PocketCore Electrum server")
        appendLine("Serves this phone's own Bitcoin node over 127.0.0.1 only.")
        val summary = index.summary()
        if (summary.scanFinishedAt > 0L) {
            appendLine("Indexed at block ${summary.tipHeight}, ${summary.scriptCount} watched scripts.")
        } else {
            appendLine("Building the index: no scan has finished yet.")
        }
        append(PRUNED_NOTE)
    }

    override fun isReady(): Boolean = index.isReady()

    override fun pruningHeight(): Long? = index.scanHeight().takeIf { it > 0 }

    override suspend fun genesisHash(): String? {
        genesisCache?.let { return it }
        val hash = runCatching { client().blockHash(0) }.getOrNull() ?: return null
        genesisCache = hash
        return hash
    }

    override fun watches(scripthash: String): Boolean = index.hasScript(scripthash)

    // --- Backend: scripts --------------------------------------------------

    override suspend fun status(scripthash: String): String? = index.status(scripthash)

    override suspend fun history(scripthash: String): List<ElectrumHistoryEntry> = index.history(scripthash)

    override suspend fun balance(scripthash: String): ElectrumBalance = index.balance(scripthash)

    override suspend fun unspent(scripthash: String): List<ElectrumUtxo> = index.unspent(scripthash)

    // --- Backend: chain ----------------------------------------------------

    override suspend fun tip(): ElectrumTip? {
        val now = System.currentTimeMillis()
        tipCache?.let { cached -> if (now - tipCachedAt < TIP_CACHE_MS) return cached }
        val client = rpcProvider() ?: return tipCache
        val height = runCatching { client.blockchainInfo().blocks }.getOrNull() ?: return tipCache
        val hash = runCatching { client.blockHash(height) }.getOrNull() ?: return tipCache
        val hex = runCatching { client.headerHex(hash) }.getOrNull() ?: return tipCache
        index.setTip(height, hash)
        val tip = ElectrumTip(height, hex)
        tipCache = tip
        tipCachedAt = now
        return tip
    }

    override suspend fun headerAt(height: Long): String? {
        val client = rpcProvider() ?: return null
        val hash = runCatching { client.blockHash(height) }.getOrNull() ?: return null
        return runCatching { client.headerHex(hash) }.getOrNull()
    }

    override suspend fun headers(start: Long, count: Int): ElectrumHeaders? {
        val client = rpcProvider() ?: return null
        val tip = tip() ?: return null
        // `max` is the protocol's word for "the most headers one reply may carry",
        // not for the chain's height: Electrum wallets use it to size their next
        // request. Reporting the tip height instead told a wallet on a long chain
        // that the server would return a hundred thousand headers (versionCode 29).
        val maximum = MAX_HEADERS_PER_REPLY
        if (start > tip.height) return ElectrumHeaders("", 0, maximum)
        // One RPC per header, so a reply is capped well below the protocol's
        // 2016: a wallet that has to walk a thousand headers should still see
        // its phone stay responsive, and it will ask again for the next run.
        val remaining = (tip.height - start + 1).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val wanted = minOf(count, remaining, maximum)
        val builder = StringBuilder(wanted * 160)
        var produced = 0
        for (offset in 0 until wanted) {
            val height = start + offset
            val hash = runCatching { client.blockHash(height) }.getOrNull() ?: break
            val hex = runCatching { client.headerHex(hash) }.getOrNull() ?: break
            builder.append(hex)
            produced++
        }
        return ElectrumHeaders(builder.toString(), produced, maximum)
    }

    // --- Backend: transactions --------------------------------------------

    /**
     * A transaction's raw hex, or the daemon's verbose view of it.
     *
     * The node runs without `txindex`: `getrawtransaction` finds a confirmed
     * transaction only when it is told which block to look in. The index knows
     * the height of every transaction it has in a history, so the block hash is
     * added - which is what makes a wallet able to fetch its own past spends
     * from a node that is pruned rather than indexed.
     */
    override suspend fun transactionGet(txid: String, verbose: Boolean): Any {
        val client = client()
        val height = index.heightOf(txid)
        if (height != null && !index.isMempoolTxid(txid)) {
            val hash = runCatching { client.blockHash(height) }.getOrNull()
            if (hash != null) {
                val pinned = runCatching {
                    if (verbose) client.rawTransaction(txid, hash) else client.rawTransactionHex(txid, hash)
                }.getOrNull()
                if (pinned != null) return pinned
            }
        }
        return runCatching {
            if (verbose) client.rawTransaction(txid) else client.rawTransactionHex(txid)
        }.getOrElse { error ->
            throw ElectrumError(
                ElectrumError.SERVER,
                "Transaction $txid is not available from this node: " +
                    (error.message ?: "the pruned node does not hold that block")
            )
        }
    }

    override suspend fun broadcast(hex: String): String {
        val client = client()
        val txid = try {
            client.sendRawTransaction(hex)
        } catch (error: RpcException) {
            throw ElectrumError(ElectrumError.SERVER, error.message ?: "The node refused the transaction")
        }
        // The wallet's own transaction is the one arrival that must not wait for
        // the next budgeted mempool pass: it is fetched here once, so the change
        // output is in the balance the wallet asks for a moment later.
        runCatching {
            val raw = client.rawTransactionHex(txid)
            ElectrumBlock.transaction(raw)?.let { index.applyMempool(it, null) }
            markScanned(txid)
        }
        return txid
    }

    override suspend fun merkle(txid: String, height: Long): JSONObject? {
        val client = rpcProvider() ?: return null
        val hash = runCatching { client.blockHash(height) }.getOrNull() ?: return null
        val txids = runCatching { client.blockTxids(hash) }.getOrNull() ?: return null
        val position = txids.indexOf(txid)
        if (position < 0) return null
        val proof = ElectrumMerkle.proof(txids, position) ?: return null
        return JSONObject().apply {
            put("block_height", height)
            put("merkle", JSONArray().apply { proof.branch.forEach { put(it) } })
            put("pos", position)
            put("root", proof.root)
        }
    }

    // --- Backend: fees -----------------------------------------------------

    override suspend fun estimateFee(blocks: Int): Double? {
        val client = rpcProvider() ?: return null
        return runCatching { client.estimateSmartFee(blocks) }.getOrNull()
    }

    override suspend fun relayFee(): Double? {
        val client = rpcProvider() ?: return null
        return runCatching { client.networkInfo().relayFee }.getOrNull()
    }

    /**
     * A fee curve for the wallet's slider.
     *
     * This is not a histogram of the mempool - counting one honestly means
     * reading every transaction in it, which is minutes of RPC on a phone - it
     * is the node's own estimate for a handful of confirmation targets, turned
     * into the [[sat/vB, vsize], ...] shape the protocol expects. The rates are
     * the node's; the sizes are a fixed unit so that the shape is a curve and not
     * a claim about the mempool. A client that only draws a slider sees the same
     * thing it would see anywhere else.
     */
    override suspend fun feeHistogram(): List<List<Double>> {
        val client = rpcProvider() ?: return emptyList()
        val rates = ArrayList<Double>()
        for (target in FEE_TARGETS) {
            val estimate = runCatching { client.estimateSmartFee(target) }.getOrNull() ?: continue
            // BTC/kB -> sat/vB.
            val satPerVb = estimate * 100_000.0
            if (satPerVb > 0.0) rates.add(satPerVb)
        }
        if (rates.isEmpty()) return emptyList()
        return rates.distinct().sortedDescending().map { listOf(it, FEE_UNIT_VSIZE) }
    }

    // --- Building the index ------------------------------------------------

    /** One descriptor of a wallet, and the branch it stands for. */
    data class DescriptorPath(
        val walletId: String,
        val label: String,
        val descriptor: String,
        val isRange: Boolean,
        val branch: Int
    )

    /** A wallet after the node has read its descriptor. */
    data class PreparedWallet(
        val wallet: ElectrumWallet,
        val paths: List<DescriptorPath>,
        val error: String?
    )

    /**
     * Turns each registered wallet's input into the descriptors this server
     * watches: normalised by the node, split into branches, with the checksum
     * the node computed.
     *
     * Every step is the node's own descriptor engine, so a wallet that the
     * watch-only scan in SETTINGS accepts is accepted here with the same
     * addresses. A wallet the node refuses keeps its registration, and its error
     * is shown on the card - silently dropping a wallet the user pasted would be
     * worse than saying why it could not be read.
     */
    suspend fun prepare(wallets: List<ElectrumWallet>): List<PreparedWallet> {
        val client = client()
        val out = ArrayList<PreparedWallet>(wallets.size)
        for (wallet in wallets) {
            val parsed = Descriptors.parse(wallet.input)
            if (parsed is Descriptors.Parsed.Invalid) {
                out.add(PreparedWallet(wallet, emptyList(), parsed.reason))
                continue
            }
            val valid = parsed as Descriptors.Parsed.Valid
            val info = try {
                client.descriptorInfo(valid.descriptor)
            } catch (error: RpcException) {
                out.add(PreparedWallet(wallet, emptyList(), "The node refused this descriptor: ${error.message}"))
                continue
            }
            if (info.hasPrivateKeys) {
                out.add(
                    PreparedWallet(
                        wallet,
                        emptyList(),
                        "That descriptor contains a private key. This server is watch-only: use the matching xpub/zpub."
                    )
                )
                continue
            }
            val paths = ArrayList<DescriptorPath>(2)
            if (info.expansion.isNotEmpty()) {
                info.expansion.forEachIndexed { position, descriptor ->
                    val branchInfo = runCatching { client.descriptorInfo(descriptor) }.getOrNull()
                        ?: return@forEachIndexed
                    paths.add(
                        DescriptorPath(wallet.id, wallet.label, branchInfo.descriptor, branchInfo.isRange, position)
                    )
                }
            } else {
                paths.add(DescriptorPath(wallet.id, wallet.label, info.descriptor, info.isRange, 0))
                // The change branch of a single-path receive descriptor, so a
                // spend's change output is watched the moment it is created.
                ElectrumWallets.changeBranch(info.descriptor)?.let { change ->
                    runCatching { client.descriptorInfo(change) }.getOrNull()?.let { changeInfo ->
                        paths.add(
                            DescriptorPath(wallet.id, wallet.label, changeInfo.descriptor, changeInfo.isRange, 1)
                        )
                    }
                }
            }
            if (paths.isEmpty()) {
                out.add(PreparedWallet(wallet, emptyList(), "The node did not return a branch for this descriptor."))
                continue
            }
            out.add(PreparedWallet(wallet.copy(descriptors = paths.map { it.descriptor }), paths, null))
        }
        return out
    }

    /**
     * Derives every address of [paths] and installs the scripthash -> wallet map
     * in the index. Returns the number of scripts now watched.
     */
    suspend fun derive(paths: List<DescriptorPath>, network: BitcoinNetwork): Int {
        val client = client()
        val owners = HashMap<String, ElectrumScriptOwner>()
        val scripts = HashMap<String, String>()
        for (path in paths) {
            val range = if (path.isRange) 0..Descriptors.RANGE_END else null
            val addresses = try {
                client.deriveAddresses(path.descriptor, range)
            } catch (error: RpcException) {
                continue
            }
            addresses.forEachIndexed { position, address ->
                val script = ElectrumScripts.scriptPubKey(address, network) ?: return@forEachIndexed
                val scripthash = ElectrumScripts.scripthash(script) ?: return@forEachIndexed
                owners[scripthash] = ElectrumScriptOwner(
                    walletId = path.walletId,
                    label = path.label,
                    address = address,
                    branch = path.branch,
                    index = position
                )
                scripts[script] = scripthash
            }
        }
        index.installOwners(owners, scripts)
        return owners.size
    }

    /**
     * Re-derives the watched scripts for wallets that are already known.
     *
     * Used when a wallet leaves the list: the remaining wallets' addresses do not
     * change, but the map from scripthash to wallet is rebuilt so the index can
     * drop what nobody watches any more. A wallet whose descriptors have not been
     * read yet (registered while the node was stopped) contributes nothing, which
     * is exactly right - it will be read when the session builds.
     */
    suspend fun refreshOwners(wallets: List<ElectrumWallet>) {
        if (rpcProvider() == null) {
            index.installOwners(emptyMap(), emptyMap())
            return
        }
        val paths = wallets.flatMap { wallet ->
            wallet.descriptors.mapIndexed { position, descriptor ->
                DescriptorPath(wallet.id, wallet.label, descriptor, descriptor.contains("*"), position)
            }
        }
        if (paths.isEmpty()) {
            index.installOwners(emptyMap(), emptyMap())
            return
        }
        runCatching { derive(paths, networkProvider()) }
    }

    /** The scan objects for `scantxoutset`: one per descriptor, with its range. */
    fun scanObjects(paths: List<DescriptorPath>): JSONArray {
        val array = JSONArray()
        for (path in paths) {
            val scanObject = JSONObject().put("desc", path.descriptor)
            if (path.isRange) scanObject.put("range", JSONArray().put(0).put(Descriptors.RANGE_END))
            array.put(scanObject)
        }
        return array
    }

    /**
     * Runs one `scantxoutset` over every registered descriptor and installs the
     * unspent outputs it found.
     *
     * The call is made through [client] - the gated one the caller opened - so a
     * scan is never sent to a port this app has not proved is its own node.
     * [onProgress] receives Core's own percentage; a scan that fails leaves the
     * index as it was and reports why.
     */
    suspend fun scan(
        client: RpcClient,
        paths: List<DescriptorPath>,
        onProgress: suspend (Double) -> Unit
    ): ScanOutcome {
        if (paths.isEmpty()) {
            index.applyScan(emptyList(), 0L, System.currentTimeMillis())
            return ScanOutcome(0, 0L, null)
        }
        val objects = scanObjects(paths)
        return coroutineScope {
            // Core's own percentage, read while the scan walks the UTXO set. The
            // poller is a child of this call, so it ends with it - a cancelled
            // scan or a stopped node cannot leave it asking a dead daemon.
            val poller = launch(Dispatchers.IO) {
                while (isActive) {
                    delay(1_500)
                    val status = runCatching { client.scanStatus() }.getOrNull() ?: continue
                    if (!status.has("progress")) continue
                    onProgress((status.optDouble("progress", 0.0) / 100.0).coerceIn(0.0, 0.999))
                }
            }
            try {
                val result = client.scanTxOutSet(objects)
                poller.cancel()
                if (!result.optBoolean("success", false)) {
                    return@coroutineScope ScanOutcome(0, 0L, "The node did not complete the scan.")
                }
                val height = result.optLong("height")
                val utxos = ArrayList<ElectrumUtxo>()
                val unspents = result.optJSONArray("unspents")
                if (unspents != null) {
                    for (position in 0 until unspents.length()) {
                        val item = unspents.optJSONObject(position) ?: continue
                        val script = item.optString("scriptPubKey", "").lowercase()
                        val scripthash = index.ownerOfScript(script) ?: continue
                        utxos.add(
                            ElectrumUtxo(
                                txid = item.optString("txid", ""),
                                vout = item.optInt("vout", 0),
                                scriptHex = script,
                                scripthash = scripthash,
                                satoshis = satoshisOf(item),
                                height = item.optLong("height"),
                                coinbase = item.optBoolean("coinbase", false)
                            )
                        )
                    }
                }
                index.applyScan(utxos, height, System.currentTimeMillis())
                index.setTip(height, result.optString("bestblock", ""))
                ScanOutcome(utxos.size, height, null)
            } catch (error: RpcException) {
                ScanOutcome(0, 0L, describeScanError(error))
            } finally {
                poller.cancel()
            }
        }
    }

    /**
     * `scantxoutset` reports BTC as a decimal, and the index holds satoshis.
     * The decimal text is converted exactly ([BtcAmount]): going through a
     * `Double` first loses the last satoshi of a large balance, and a wallet
     * comparing its own figure with this server's would see a difference of one
     * that no coin explains.
     */
    private fun satoshisOf(item: JSONObject): Long = BtcAmount.fromJson(item, "amount") ?: 0L

    private fun describeScanError(error: RpcException): String {
        val message = error.message.orEmpty()
        return when {
            message.contains("Scan already in progress", true) ->
                "Another UTXO scan is running. Wait for it to finish, then try again."
            message.contains("is not a valid descriptor", true) ->
                "The node rejected a descriptor: $message"
            message.contains("checksum", true) ->
                "A descriptor checksum does not match its content."
            else -> message.ifBlank { "The scan failed." }
        }
    }

    data class ScanOutcome(val utxoCount: Int, val height: Long, val error: String?)

    // --- Following the chain ----------------------------------------------

    /**
     * Reads the blocks between [from] and [to] and applies them to the index.
     *
     * At most [limit] blocks are read in one call: a phone that has been offline
     * for a day comes back to a handful of blocks, and one that has been offline
     * for a month should not spend ten minutes parsing them in the background
     * while its wallet waits. The controller calls this again until it catches
     * up, so the work is bounded and interruptible and the progress is visible.
     */
    suspend fun followBlocks(
        client: RpcClient,
        from: Long,
        to: Long,
        limit: Int = MAX_BLOCKS_PER_PASS
    ): FollowResult {
        if (to < from) return FollowResult(from, emptySet(), 0)
        val changed = LinkedHashSet<String>()
        var height = from
        var processed = 0
        var lastHash = ""
        var failure: FollowFailure? = null
        while (height <= to && processed < limit) {
            val hash = try {
                client.blockHash(height)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: RpcException) {
                // Only a block the node does not hold is a reason to rebuild; a
                // busy or unreachable daemon is a reason to try again next pass.
                failure = if (missingBlock(error)) FollowFailure.MISSING_BLOCK else null
                break
            } catch (error: Exception) {
                break
            }
            // A block the node no longer has is the pruned case: the index cannot
            // be advanced over it, and a caller that read "processed == 0" as
            // "nothing to do" left the index frozen at the prune horizon for the
            // rest of the session (versionCode 29).
            val hex = try {
                client.blockHex(hash)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: RpcException) {
                failure = if (missingBlock(error)) FollowFailure.MISSING_BLOCK else null
                break
            } catch (error: Exception) {
                break
            }
            val txs = ElectrumBlock.transactions(hex)
            if (txs == null) {
                failure = FollowFailure.UNREADABLE_BLOCK
                break
            }
            changed.addAll(index.applyBlock(height, hash, txs))
            lastHash = hash
            processed++
            height++
        }
        if (processed > 0) index.setTip(height - 1, lastHash)
        return FollowResult(height, changed, processed, failure)
    }

    /** Why a block-following pass could not go on. */
    enum class FollowFailure {
        /** `getblockhash` or `getblock` refused: the node does not hold that block. */
        MISSING_BLOCK,

        /** The block arrived but its bytes are not a block this code can read. */
        UNREADABLE_BLOCK
    }

    /**
     * True when [error] says the node does not have the block, rather than that the
     * call did not get through.
     *
     * Core answers a pruned block with `RPC_MISC_ERROR` and the words "Block not
     * available (pruned data)", and a height past its tip with
     * `RPC_INVALID_PARAMETER` and "Block height out of range". Both mean the index
     * cannot read that block; a transport failure or warm-up means the daemon, not
     * the chain, was the problem.
     */
    private fun missingBlock(error: RpcException): Boolean {
        val message = error.message.orEmpty()
        return message.contains("pruned", true) ||
            message.contains("not available", true) ||
            message.contains("out of range", true)
    }

    data class FollowResult(
        val nextHeight: Long,
        val changed: Set<String>,
        val processed: Int,
        /** Null when the pass reached [to] or its limit; set when it stopped early. */
        val failure: FollowFailure? = null
    )

    /**
     * Brings the mempool part of the index up to date.
     *
     * Two things happen here, and they cost very different amounts:
     *
     *  - **Coins leaving.** The outpoints the index holds are handed to
     *    `gettxspendingprevout` in one call, so a spend of one of the wallet's
     *    coins is found by txid without reading the mempool at all. This is the
     *    case that has to be right, because it is the one that changes a balance.
     *  - **Coins arriving.** A payment waiting in the mempool is only visible by
     *    looking at the transactions in it. Mempools on mainnet hold tens of
     *    thousands of transactions, so the scan is given a budget per pass and a
     *    ceiling overall: past [MAX_FOLLOWED_MEMPOOL] the server follows spends
     *    only and says so, and a payment to the wallet appears when the block
     *    that confirms it arrives (minutes later) instead of immediately.
     */
    suspend fun syncMempool(
        client: RpcClient,
        budget: Int = MEMPOOL_BUDGET_PER_PASS
    ): Set<String> {
        val changed = LinkedHashSet<String>()
        val ids = try {
            client.rawMempool()
        } catch (error: RpcException) {
            return changed
        }
        val present = ids.toHashSet()

        // 1. A mempool transaction that is gone was mined (a block read this
        //    pass applied it) or evicted: either way its mempool entry is stale.
        for (txid in index.mempoolTxids()) {
            if (present.contains(txid)) continue
            changed.addAll(index.dropMempool(txid))
        }

        // 2. Spends of the wallet's own coins, one RPC for all of them.
        val held = index.heldOutpoints()
        if (held.isNotEmpty()) {
            val spending = runCatching {
                client.spendingPrevout(held.take(MAX_SPEND_PROBES).map { it.txid to it.vout })
            }.getOrNull().orEmpty()
            for (txid in spending.values.toSet()) {
                if (index.isMempoolTxid(txid) || !present.contains(txid)) continue
                applyMempoolTxid(client, txid)?.let { changed.addAll(it) }
            }
        }

        // 3. Payments arriving, within the budget.
        if (ids.size > MAX_FOLLOWED_MEMPOOL) {
            note = "The mempool holds ${ids.size} transactions. Spends are followed; payments appear when a block confirms them."
            return changed
        }
        var spent = 0
        for (txid in ids) {
            if (spent >= budget) break
            if (index.isMempoolTxid(txid) || alreadyScanned(txid)) continue
            markScanned(txid)
            spent++
            applyMempoolTxid(client, txid)?.let { changed.addAll(it) }
        }
        return changed
    }

    /** True when this pass has already looked at [txid]; safe across threads. */
    private fun alreadyScanned(txid: String): Boolean = synchronized(mempoolLock) { scannedMempool.contains(txid) }

    /** Remembers a txid, starting the set over when it has grown past its ceiling. */
    private fun markScanned(txid: String) {
        synchronized(mempoolLock) {
            scannedMempool.add(txid)
            if (scannedMempool.size > MAX_SCANNED_MEMORY) scannedMempool.clear()
        }
    }

    /** Fetches one mempool transaction, applies it, and returns the changed scripts. */
    private suspend fun applyMempoolTxid(client: RpcClient, txid: String): Set<String>? {
        val raw = runCatching { client.rawTransactionHex(txid) }.getOrNull() ?: return null
        val tx = ElectrumBlock.transaction(raw) ?: return null
        return index.applyMempool(tx, null)
    }

    /** Forgets the mempool bookkeeping when the node restarts. */
    fun resetMempoolScan() {
        synchronized(mempoolLock) { scannedMempool.clear() }
        tipCache = null
        tipCachedAt = 0L
        genesisCache = null
    }

    companion object {
        const val PROTOCOL_VERSION = "1.4"

        /**
         * The sentence the screen and `server.banner` carry. It is the whole
         * contract of this server in one line: a pruned node shows what the
         * wallet holds now and what happens from here on, and it cannot show
         * what happened before the scan.
         */
        const val PRUNED_NOTE =
            "Pruned node: shows current UTXO balance & new activity; pre-snapshot history unavailable"

        /** A headers reply is capped to keep one request from holding the node. */
        private const val MAX_HEADERS_PER_REPLY = 200

        /** A tip read is reused for this long; a wallet often asks twice in a row. */
        private const val TIP_CACHE_MS = 5_000L

        /** Blocks applied in one pass, so a long catch-up stays interruptible. */
        const val MAX_BLOCKS_PER_PASS = 16

        /** Transactions looked at per mempool pass. */
        private const val MEMPOOL_BUDGET_PER_PASS = 250

        /** Mempool outpoints probed for spends in one call. */
        private const val MAX_SPEND_PROBES = 2_000

        /** Above this mempool size, spends are followed and arrivals are left to blocks. */
        private const val MAX_FOLLOWED_MEMPOOL = 20_000

        /** How many txids the scan remembers before starting over. */
        private const val MAX_SCANNED_MEMORY = 60_000

        /** Confirmation targets the fee curve is asked for. */
        private val FEE_TARGETS = listOf(1, 2, 4, 8, 16, 32)

        /** The notional size of each fee step, in vbytes. */
        private const val FEE_UNIT_VSIZE = 1_000.0
    }
}
