package com.corejbh.pocketcore.esplora

import com.corejbh.pocketcore.BuildConfig
import com.corejbh.pocketcore.core.BitcoinNetwork
import com.corejbh.pocketcore.core.RpcClient
import com.corejbh.pocketcore.core.RpcException
import com.corejbh.pocketcore.electrum.ElectrumBlock
import com.corejbh.pocketcore.electrum.ElectrumHistoryEntry
import com.corejbh.pocketcore.electrum.ElectrumIndex
import com.corejbh.pocketcore.electrum.ElectrumMerkle
import com.corejbh.pocketcore.electrum.ElectrumOutpoint
import com.corejbh.pocketcore.electrum.ElectrumScripts
import org.json.JSONObject

/**
 * The part of the Esplora server that talks to the node.
 *
 * [EsploraRouter] turns URLs into questions; this class answers them from the
 * same two places the Electrum server does:
 *
 *  - **The node, over RPC**, through [rpcProvider] - `NodeController.client()`,
 *    which is bound to the port and the credentials of the daemon this app
 *    started. Nothing here names a port: a node that moved to 8335 because 8332
 *    was taken is reached exactly as the rest of the app reaches it.
 *  - **The wallet index**, the [ElectrumIndex] the local Electrum server fills.
 *    It is the same object, not a copy: the UTXO scan that finds a wallet's coins
 *    ran once for both servers, and a block or a mempool transaction either of
 *    them followed is visible to both. Two servers, one view of the wallet.
 *
 * What that means for a pruned node is stated wherever it can be seen: UTXOs and
 * balances are complete (the scan is the UTXO set), blocks from the prune horizon
 * up are complete, a header is always available, and a transaction whose block
 * was pruned is answered with a 404 that says so instead of an empty answer.
 */
class EsploraRuntime(
    private val index: ElectrumIndex,
    private val rpcProvider: () -> RpcClient?,
    private val networkProvider: () -> BitcoinNetwork,
    private val watch: EsploraChainWatch = EsploraChainWatch()
) : EsploraBackend {

    override val serverVersion: String get() = "PocketCore ${BuildConfig.VERSION_NAME}"

    override fun indexReady(): Boolean = index.isReady()

    override val indexNote: String
        get() = "The local wallet index is still being built: the UTXO scan has not finished. " +
            "Ask again once the Esplora card has stopped saying SCANNING."

    /** The tip is read once per second at most; a wallet polls it far more often. */
    private val tipLock = Any()
    private var tipCache: Pair<Long, String>? = null
    private var tipCachedAt = 0L

    /**
     * Block hash -> (height, time), for the status objects every UTXO carries.
     *
     * A height's block never changes except in a reorganisation, and a reorg
     * replaces the hash at that height rather than the header this map was built
     * from; the cache is bounded so a chain that moves cannot grow it without
     * limit.
     */
    private val blockMeta = object : LinkedHashMap<String, Pair<Long, Long>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, Long>>) = size > 256
    }

    private fun client(): RpcClient =
        rpcProvider() ?: throw EsploraFailure.unavailable("The node is not running.")

    // --- Chain --------------------------------------------------------------

    private suspend fun currentTip(): Pair<Long, String>? {
        val now = System.currentTimeMillis()
        synchronized(tipLock) {
            tipCache?.let { cached -> if (now - tipCachedAt < TIP_CACHE_MS) return cached }
        }
        val client = rpcProvider() ?: return null
        val info = runCatching { client.blockchainInfo() }.getOrNull() ?: return null
        val tip = info.blocks to info.bestBlockHash
        synchronized(tipLock) {
            tipCache = tip
            tipCachedAt = now
        }
        return tip
    }

    override suspend fun tipHeight(): Long? = currentTip()?.first

    override suspend fun tipHash(): String? = currentTip()?.second

    override suspend fun blockHashAt(height: Long): String {
        val client = client()
        return try {
            client.blockHash(height)
        } catch (error: RpcException) {
            throw EsploraFailure.notFound(
                "The chain this node runs has no block at height $height: ${error.message ?: "out of range"}."
            )
        }
    }

    override suspend fun block(hash: String): JSONObject {
        val client = client()
        return try {
            EsploraBlockJson.fromBlock(client.blockVerbose(hash))
        } catch (error: RpcException) {
            // A pruned block still has a header and a block index entry: what is
            // gone is the bytes, so the identity of the block can still be told.
            val header = runCatching { client.blockHeader(hash) }.getOrNull()
                ?: throw EsploraFailure.notFound(describeMissing(hash, error, "block"))
            EsploraBlockJson.fromHeader(header)
        }
    }

    override suspend fun blockHeader(hash: String): String {
        val client = client()
        return try {
            client.headerHex(hash)
        } catch (error: RpcException) {
            throw EsploraFailure.notFound(describeMissing(hash, error, "block"))
        }
    }

    /**
     * Where a block stands in this chain, from `getblockheader`.
     *
     * A pruned node answers this for every block it ever validated: the header
     * and the block index are kept even when the bytes are gone, which is why
     * this route works for blocks `/block/{hash}/raw` cannot serve.
     */
    override suspend fun blockStatus(hash: String): EsploraBlockStatus {
        val client = client()
        val header = try {
            client.blockHeader(hash)
        } catch (error: RpcException) {
            throw EsploraFailure.notFound(describeMissing(hash, error, "block"))
        }
        return EsploraBlockStatus.fromHeader(header)
    }

    override suspend fun rawBlock(hash: String): ByteArray {
        val client = client()
        val hex = try {
            client.blockHex(hash)
        } catch (error: RpcException) {
            throw EsploraFailure.notFound(describeMissing(hash, error, "block"))
        }
        return hexBytes(hex)
    }

    override suspend fun blockTxids(hash: String): List<String> {
        val client = client()
        return try {
            txidsOf(client, hash)
        } catch (error: RpcException) {
            throw EsploraFailure.notFound(describeMissing(hash, error, "block"))
        }
    }

    private suspend fun txidsOf(client: RpcClient, hash: String): List<String> {
        val block = client.blockVerbose(hash)
        val array = block.optJSONArray("tx") ?: return emptyList()
        return buildList {
            for (position in 0 until array.length()) {
                array.optString(position, "").takeIf { it.isNotBlank() }?.let { add(it) }
            }
        }
    }

    // --- Transactions -------------------------------------------------------

    /**
     * The node's verbose view of a transaction, pinned to its block when the
     * index knows one.
     *
     * The daemon runs without `txindex`: `getrawtransaction` finds a confirmed
     * transaction only when it is told which block to look in. The index knows
     * the height of every transaction it has a history entry for, so the block
     * hash is added - which is what lets a wallet fetch its own past spends from
     * a node that is pruned rather than indexed.
     */
    private suspend fun verbose(client: RpcClient, txid: String): JSONObject =
        inItsBlock(client, txid) { client.rawTransaction(txid, it) }

    private suspend fun rawHex(client: RpcClient, txid: String): String =
        inItsBlock(client, txid) { client.rawTransactionHex(txid, it) }

    /**
     * Reads a transaction with the block it is in named, when this server knows
     * or can find that block, and from the mempool otherwise.
     */
    private suspend fun <T> inItsBlock(client: RpcClient, txid: String, read: suspend (String?) -> T): T {
        blockHint(txid, client)?.let { hash ->
            runCatching { read(hash) }.getOrNull()?.let { return it }
        }
        val missing = try {
            return read(null)
        } catch (error: RpcException) {
            error
        }
        blockFromCoins(txid, client)?.let { hash ->
            runCatching { read(hash) }.getOrNull()?.let { return it }
        }
        throw EsploraFailure.notFound(describeMissing(txid, missing, "transaction"))
    }

    private suspend fun blockHint(txid: String, client: RpcClient): String? {
        if (index.isMempoolTxid(txid)) return null
        val height = index.heightOf(txid) ?: watch.heightOf(txid) ?: return null
        return runCatching { client.blockHash(height) }.getOrNull()
    }

    /**
     * The block of a transaction no wallet here has a history entry for, found
     * through a coin it created.
     *
     * The UTXO set names every unspent output of the chain, on a pruned node too,
     * and says how deep it is. That is how the funding transaction of a channel
     * the other side opened is found: it pays nothing to this wallet, but its
     * channel output stays unspent for as long as the channel is open. The height
     * is remembered, because that way of finding it ends when the coin is spent.
     */
    private suspend fun blockFromCoins(txid: String, client: RpcClient): String? {
        for (vout in 0 until COINS_TO_TRY) {
            val coin = try {
                client.txOut(txid, vout, includeMempool = false)
            } catch (error: RpcException) {
                return null
            } ?: continue
            val height = heightOfCoin(client, coin) ?: return null
            watch.rememberHeight(txid, height)
            return runCatching { client.blockHash(height) }.getOrNull()
        }
        return null
    }

    /** `gettxout` gives the depth of a coin below the block it names; null for a mempool coin. */
    private suspend fun heightOfCoin(client: RpcClient, coin: JSONObject): Long? {
        val confirmations = coin.optLong("confirmations", 0L)
        val best = coin.optString("bestblock", "")
        if (confirmations <= 0L || best.isEmpty()) return null
        val (tip, _) = runCatching { blockMetaOf(client, best) }.getOrNull() ?: return null
        return (tip - confirmations + 1).takeIf { it > 0L }
    }

    override suspend fun transaction(txid: String): JSONObject {
        val client = client()
        val tx = verbose(client, txid)
        return EsploraTxJson.fromRpc(tx, statusOf(client, txid, tx))
    }

    override suspend fun transactionHex(txid: String): String = rawHex(client(), txid)

    override suspend fun transactionStatus(txid: String): EsploraTxStatus {
        val client = client()
        val tx = verbose(client, txid)
        return statusOf(client, txid, tx)
    }

    private suspend fun statusOf(client: RpcClient, txid: String, tx: JSONObject): EsploraTxStatus {
        val blockHash = tx.optString("blockhash", "")
        if (blockHash.isEmpty()) return EsploraTxStatus.UNCONFIRMED
        val (height, time) = blockMetaOf(client, blockHash)
        return EsploraTxStatus.confirmed(height, blockHash, tx.optLong("blocktime", time))
    }

    override suspend fun merkleProof(txid: String): EsploraMerkleProof {
        val client = client()
        val tx = verbose(client, txid)
        val blockHash = tx.optString("blockhash", "")
        if (blockHash.isEmpty()) {
            throw EsploraFailure.notFound("Transaction $txid is not confirmed yet, so it has no Merkle proof.")
        }
        val txids = try {
            txidsOf(client, blockHash)
        } catch (error: RpcException) {
            throw EsploraFailure.notFound(describeMissing(blockHash, error, "block"))
        }
        val position = txids.indexOf(txid)
        if (position < 0) {
            throw EsploraFailure.notFound("Transaction $txid is not in block $blockHash according to this node.")
        }
        val proof = ElectrumMerkle.proof(txids, position)
            ?: throw EsploraFailure.serverError("The Merkle branch of $txid could not be built.")
        val (height, _) = blockMetaOf(client, blockHash)
        return EsploraMerkleProof(height, proof.branch, position)
    }

    /**
     * The BIP-37 `MerkleBlock` for one transaction, built on the phone from the
     * block's own header and txid list.
     *
     * The block is found the same way every other transaction route finds it: the
     * wallet index knows the height of a transaction it recorded, `getblockhash`
     * turns that into the block, and `getrawtransaction` with the block named
     * works on a node without `txindex`. Everything the proof needs is then two
     * more reads from that block - the 80-byte header and its txid list - and the
     * tree is a few hundred hashes.
     *
     * Built here rather than asked for with `gettxoutproof` because the node's own
     * answer costs a second read of the whole block from disk to find the same
     * transaction, and because both answers are byte-identical: the live test
     * beside this compares this server's proof with `gettxoutproof` for every
     * transaction of a freshly mined block, and the unit test's vectors are that
     * RPC's own bytes for blocks of one to seven transactions. A pruned block
     * fails both ways - the bytes the proof is made of are gone - and that 404
     * says so.
     */
    override suspend fun merkleBlockProof(txid: String): String {
        val client = client()
        val tx = verbose(client, txid)
        val blockHash = tx.optString("blockhash", "")
        if (blockHash.isEmpty()) {
            throw EsploraFailure.notFound(
                "Transaction $txid is not confirmed yet, so there is no block to prove it against."
            )
        }
        val header = try {
            client.headerHex(blockHash)
        } catch (error: RpcException) {
            throw EsploraFailure.notFound(describeMissing(blockHash, error, "block"))
        }
        val txids = try {
            txidsOf(client, blockHash)
        } catch (error: RpcException) {
            throw EsploraFailure.notFound(describeMissing(blockHash, error, "block"))
        }
        if (txids.none { it.equals(txid, ignoreCase = true) }) {
            throw EsploraFailure.notFound(
                "Transaction $txid is not in block $blockHash according to this node."
            )
        }
        return EsploraMerkleBlock.build(header, txids, txid)
            ?: throw EsploraFailure.serverError(
                "The Merkle block proof of $txid could not be built from block $blockHash."
            )
    }

    /**
     * Whether one output is spent, and by which transaction when this server can
     * prove it.
     *
     * `gettxout` is the node's own answer from the UTXO set, so `spent` is exact
     * for confirmed and for mempool spends alike - the same set a balance is
     * computed from. Naming the spender is the harder half on a node without
     * `txindex`: there is no index of every spend on the chain here, so the
     * places this server can find one are asked in turn.
     *
     *  - **The mempool**, through `gettxspendingprevout`, which answers for a
     *    single outpoint: the funding output of a channel that a force-close is
     *    spending is answered with that close before its block exists.
     *  - **The wallet index**, which recorded the block that removed the coin
     *    from the watched set, with the transaction and input that did it.
     *  - **The blocks**, read forward from the last one this output is known to
     *    have survived ([EsploraSpendScan]). A channel's funding output belongs to
     *    no watched wallet, so this is where its confirmed close is found.
     *
     * The client this route exists for (`lightning-transaction-sync`) ignores
     * `"spent": true` without a transaction, so it would never learn that a
     * channel closed. Reading that runs out of time is therefore a 503, which that
     * client retries, and never an answer that looks complete. Only when the node
     * has pruned the blocks that would have to be read is the spender left null: a
     * transaction id that would only be a guess is worse than none.
     */
    override suspend fun outputStatus(txid: String, outputIndex: Int): EsploraOutputStatus {
        val client = client()
        val outpoint = ElectrumOutpoint(txid, outputIndex)
        // Read before the coin: every block up to this tip is one the coin survived.
        val tip = tipHeight() ?: throw EsploraFailure.unavailable("The node did not name its tip.")
        val coin = try {
            client.txOut(txid, outputIndex)
        } catch (error: RpcException) {
            throw EsploraFailure.unavailable(
                "The node could not say whether output $outputIndex of $txid is spent: " +
                    (error.message ?: "unknown error")
            )
        }
        if (coin != null) {
            heightOfCoin(client, coin)?.let { height ->
                watch.rememberHeight(txid, height)
                watch.seenUnspent(outpoint, maxOf(tip, height))
            }
            return EsploraOutputStatus(spent = false)
        }
        // No coin means spent, or that there never was such an output. An output
        // this server saw unspent earlier is known to exist; for any other the
        // transaction has to be one this node can show, both because Esplora
        // answers 404 for an unknown txid and because the output index can only
        // be checked against the transaction's own outputs.
        val created = if (watch.isWatched(outpoint)) {
            watch.heightOf(txid)
        } else {
            val tx = verbose(client, txid)
            // A data output is never in the UTXO set, because nothing can spend it.
            if (isData(outputOf(tx, txid, outputIndex))) return EsploraOutputStatus(spent = false)
            confirmedHeight(client, tx)?.also { watch.rememberHeight(txid, it) }
        }
        mempoolSpender(client, txid, outputIndex)?.let { return it }
        index.spentBy(outpoint)?.let { confirmed ->
            return EsploraOutputStatus(
                spent = true,
                txid = confirmed.txid,
                vin = confirmed.vin.toLong(),
                status = statusAtHeight(client, confirmed.height)
            )
        }
        return spentInBlocks(client, outpoint, created, tip)
    }

    private fun outputOf(tx: JSONObject, txid: String, outputIndex: Int): JSONObject? {
        val outputs = tx.optJSONArray("vout")
        val outputCount = outputs?.length() ?: 0
        if (outputIndex < 0 || outputIndex >= outputCount) {
            throw EsploraFailure.badRequest(
                "Transaction $txid has $outputCount output(s): there is no output $outputIndex to ask about."
            )
        }
        return outputs?.optJSONObject(outputIndex)
    }

    private fun isData(output: JSONObject?): Boolean =
        output?.optJSONObject("scriptPubKey")?.optString("hex", "")?.startsWith("6a") == true

    private suspend fun confirmedHeight(client: RpcClient, tx: JSONObject): Long? =
        tx.optString("blockhash", "").takeIf { it.isNotEmpty() }?.let { blockMetaOf(client, it).first }

    private suspend fun spentInBlocks(
        client: RpcClient,
        outpoint: ElectrumOutpoint,
        created: Long?,
        tip: Long
    ): EsploraOutputStatus {
        val from = created ?: watch.nextHeight(outpoint)
            ?: throw EsploraFailure.unavailable("The spend of this output is not in a block yet. Ask again.")
        val scan = EsploraSpendScan(watch, client::blockHash, { hash -> blockHexOrNull(client, hash) })
        val result = try {
            scan.find(outpoint, from, tip)
        } catch (error: RpcException) {
            throw EsploraFailure.unavailable(
                "The node could not be read while looking for the spend: ${error.message ?: "unknown error"}"
            )
        }
        return when (result) {
            is EsploraSpendScan.Result.Found -> EsploraOutputStatus(
                spent = true,
                txid = result.spend.txid,
                vin = result.spend.vin.toLong(),
                status = statusAtHeight(client, result.spend.height)
            )
            is EsploraSpendScan.Result.MoreToRead -> throw EsploraFailure.unavailable(
                "Looking for the transaction that spent this output: block ${result.next} of $tip. Ask again."
            )
            EsploraSpendScan.Result.NotInChain -> throw EsploraFailure.unavailable(
                "The output is spent, but its spend is in no block up to $tip yet. Ask again."
            )
            is EsploraSpendScan.Result.Pruned -> EsploraOutputStatus(spent = true)
        }
    }

    /** A block's bytes, or null when the node has pruned it. */
    private suspend fun blockHexOrNull(client: RpcClient, hash: String): String? = try {
        client.blockHex(hash)
    } catch (error: RpcException) {
        val message = error.message.orEmpty()
        if (message.contains("pruned", true) || message.contains("not available", true)) null else throw error
    }

    /**
     * The confirmation status of the block at [height], or null when the node
     * cannot name it.
     *
     * A block can be reorganised away between the index recording a spend and
     * this read. That leaves the spend itself certain (`gettxout` said so) and
     * only the confirmation unknown, which is what a null says here.
     */
    private suspend fun statusAtHeight(client: RpcClient, height: Long): EsploraTxStatus? {
        val hash = runCatching { client.blockHash(height) }.getOrNull() ?: return null
        val (at, time) = runCatching { blockMetaOf(client, hash) }.getOrNull() ?: return null
        return EsploraTxStatus.confirmed(at, hash, time)
    }

    /**
     * The mempool transaction spending an outpoint, with the input it spends it
     * with, or null when the mempool holds no such spend.
     *
     * The node answers which transaction spends a list of outpoints in one call,
     * and that answer is the one this route is for: the client that watches a
     * channel's funding output needs the spending transaction to report the
     * close. The input's position is read from that transaction's own `vin`; a
     * transaction whose body this node cannot show still leaves the spend and
     * the transaction that made it, with only the input index missing.
     */
    private suspend fun mempoolSpender(client: RpcClient, txid: String, vout: Int): EsploraOutputStatus? {
        val spending = runCatching { client.spendingPrevout(listOf(txid to vout)) }
            .getOrNull()
            ?.get("$txid:$vout")
            ?: return null
        val spender = runCatching { client.rawTransaction(spending) }.getOrNull()
        val position = spender?.let { inputPosition(it, txid, vout) }
        return EsploraOutputStatus(
            spent = true,
            txid = spending,
            vin = position?.toLong(),
            status = EsploraTxStatus.UNCONFIRMED
        )
    }

    /** Which of [transaction]'s inputs spends the outpoint, or null when none does. */
    private fun inputPosition(transaction: JSONObject, txid: String, vout: Int): Int? {
        val inputs = transaction.optJSONArray("vin") ?: return null
        for (candidate in 0 until inputs.length()) {
            val input = inputs.optJSONObject(candidate) ?: continue
            if (input.optString("txid", "") != txid) continue
            if (input.optLong("vout", -1L) != vout.toLong()) continue
            return candidate
        }
        return null
    }

    override suspend fun broadcast(hex: String): String {
        val client = client()
        val txid = try {
            client.sendRawTransaction(hex)
        } catch (error: RpcException) {
            throw EsploraFailure.badRequest(
                error.message ?: "The node refused the transaction."
            )
        }
        // The wallet's own transaction is the one arrival that must not wait for
        // the Electrum session's next mempool pass: applying it here means the
        // change output is in the next `/scripthash/.../utxo` the wallet asks for.
        runCatching {
            val raw = client.rawTransactionHex(txid)
            ElectrumBlock.transaction(raw)?.let { index.applyMempool(it, null) }
        }
        return txid
    }

    // --- Wallet scripts -----------------------------------------------------

    override suspend fun scriptHistory(scripthash: String): List<ElectrumHistoryEntry> {
        if (!index.isReady()) throw EsploraFailure.unavailable(indexNote)
        return index.history(scripthash)
    }

    override suspend fun scriptUtxos(scripthash: String): List<EsploraUtxo> {
        if (!index.isReady()) throw EsploraFailure.unavailable(indexNote)
        val client = client()
        val out = ArrayList<EsploraUtxo>()
        for (utxo in index.unspent(scripthash)) {
            val status = if (utxo.height <= 0L) {
                EsploraTxStatus.UNCONFIRMED
            } else {
                val hash = runCatching { client.blockHash(utxo.height) }.getOrNull()
                    ?: throw EsploraFailure.unavailable(
                        "The node could not name the block at height ${utxo.height} for this output."
                    )
                val (height, time) = blockMetaOf(client, hash)
                EsploraTxStatus.confirmed(height, hash, time)
            }
            out.add(EsploraUtxo(utxo.txid, utxo.vout, utxo.satoshis, status))
        }
        return out
    }

    override fun scripthashOf(address: String): String? =
        ElectrumScripts.scripthashOf(address, networkProvider())

    // --- Fees ---------------------------------------------------------------

    /**
     * `estimatesmartfee` for the targets a wallet asks about, in sat/vB.
     *
     * The value Core returns is BTC per 1000 virtual bytes, so sat/vB is the same
     * number times 100,000. A target Core has no data for is left out rather than
     * filled with a neighbour's rate: a wallet that asks for "confirmation within
     * 6 blocks" and is handed the 144-block estimate is being told something the
     * node did not say.
     *
     * A node that has not seen enough blocks to estimate anything at all - a
     * fresh regtest chain, a node that just finished syncing - answers a wallet
     * with an empty map, and a client that cannot read a fee cannot sign. So when
     * nothing can be estimated, the map carries the node's own minimum relay fee,
     * which is a rate this node does know and does enforce.
     */
    override suspend fun feeEstimates(): Map<Int, Double> {
        val client = client()
        val rates = LinkedHashMap<Int, Double>()
        for (target in FEE_TARGETS) {
            val estimate = runCatching { client.estimateSmartFee(target) }.getOrNull() ?: continue
            val satPerVb = estimate * 100_000.0
            if (satPerVb > 0.0) rates[target] = round(satPerVb)
        }
        if (rates.isNotEmpty()) return rates
        val minimum = runCatching { client.mempoolInfo().minFee }.getOrNull()
            ?: runCatching { client.networkInfo().relayFee }.getOrNull()
            ?: return emptyMap()
        val satPerVb = (minimum * 100_000.0).coerceAtLeast(MINIMUM_RATE)
        return FEE_TARGETS.associateWith { round(satPerVb) }
    }

    private fun round(value: Double): Double =
        Math.round(value * 1000.0) / 1000.0

    // --- Helpers ------------------------------------------------------------

    private suspend fun blockMetaOf(client: RpcClient, hash: String): Pair<Long, Long> {
        synchronized(blockMeta) { blockMeta[hash] }?.let { return it }
        val header = try {
            client.blockHeader(hash)
        } catch (error: RpcException) {
            throw EsploraFailure.notFound(describeMissing(hash, error, "block"))
        }
        val meta = header.optLong("height", 0L) to header.optLong("time", 0L)
        synchronized(blockMeta) { blockMeta[hash] = meta }
        return meta
    }

    /**
     * A sentence for something this node does not hold.
     *
     * Core's own message says what happened ("Block not available (pruned
     * data)"), but not what the caller can do about it, and the caller here is a
     * wallet or a person with `curl`. The prune note is the part that turns an
     * error into an explanation.
     */
    private fun describeMissing(id: String, error: RpcException, what: String): String {
        val message = error.message.orEmpty()
        return when {
            message.contains("pruned", true) ->
                "The $what $id is before this node's prune horizon: its data is no longer on disk. " +
                    "Headers, the block index and the current UTXO set are still served."
            message.contains("No such mempool", true) || message.contains("not found", true) ->
                "The node does not have the $what $id. It runs without txindex, so a confirmed " +
                    "transaction is found only when this server's index knows its block."
            else -> "The node could not answer for the $what $id: ${message.ifBlank { "unknown error" }}"
        }
    }

    private fun hexBytes(hex: String): ByteArray {
        if (hex.length % 2 != 0) throw EsploraFailure.serverError("The node returned data with an odd number of hex digits.")
        val out = ByteArray(hex.length / 2)
        for (index in out.indices) {
            val high = Character.digit(hex[index * 2], 16)
            val low = Character.digit(hex[index * 2 + 1], 16)
            if (high < 0 || low < 0) throw EsploraFailure.serverError("The node returned data that is not hex.")
            out[index] = ((high shl 4) or low).toByte()
        }
        return out
    }

    companion object {
        /** A tip read is reused for this long; a wallet polls it regularly. */
        private const val TIP_CACHE_MS = 1_000L

        /** The confirmation targets a wallet's fee slider asks about. */
        private val FEE_TARGETS = listOf(1, 2, 3, 4, 5, 6, 10, 20, 144, 504, 1008)

        /** Never answer a rate below one satoshi per virtual byte. */
        private const val MINIMUM_RATE = 1.0

        /** How many of a transaction's outputs are looked up to find its block. */
        private const val COINS_TO_TRY = 8
    }
}
