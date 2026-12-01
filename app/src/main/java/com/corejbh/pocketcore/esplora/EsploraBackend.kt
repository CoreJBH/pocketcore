package com.corejbh.pocketcore.esplora

import com.corejbh.pocketcore.electrum.ElectrumHistoryEntry
import org.json.JSONObject

/**
 * Everything the Esplora router asks of the rest of the app.
 *
 * The router is written against this interface and not against the runtime so
 * that the URLs and the JSON a wallet receives can be tested without a node, a
 * socket or an Android device: [EsploraRouterTest] hands in canned answers and
 * checks the bytes that come back. The one implementation that talks to Bitcoin
 * Core is [EsploraRuntime].
 *
 * A method that cannot answer throws [EsploraFailure] with the status the client
 * should see - 404 for something this node does not hold, 503 for a question the
 * local index cannot answer yet - because the difference matters to a wallet's
 * log and to the person reading it.
 */
interface EsploraBackend {

    /** The name this server reports on its index page. */
    val serverVersion: String

    /** True once the UTXO scan behind the wallet index has finished. */
    fun indexReady(): Boolean

    /** Why an answer that needs the index cannot be given yet. */
    val indexNote: String

    /** The chain tip's height, or null when the node has not answered. */
    suspend fun tipHeight(): Long?

    /** The chain tip's hash, or null when the node has not answered. */
    suspend fun tipHash(): String?

    /** The hash of the block at [height]; 404 when the chain has no such height. */
    suspend fun blockHashAt(height: Long): String

    /** An Esplora block object; shaped as [EsploraBlockJson] describes. */
    suspend fun block(hash: String): JSONObject

    /** The 80-byte header of a block, as hex. */
    suspend fun blockHeader(hash: String): String

    /** A block's raw bytes. */
    suspend fun rawBlock(hash: String): ByteArray

    /** A block's transaction ids in block order. */
    suspend fun blockTxids(hash: String): List<String>

    /**
     * Where a block stands in this chain; 404 when this node has no such block.
     *
     * Separate from [block] because a wallet that follows the tip asks only
     * this, and because the answer is the same for a block whose bytes were
     * pruned: the block index and the header are kept.
     */
    suspend fun blockStatus(hash: String): EsploraBlockStatus

    /** A transaction in Esplora's shape. */
    suspend fun transaction(txid: String): JSONObject

    /** A transaction's raw bytes, as hex. */
    suspend fun transactionHex(txid: String): String

    /** Where a transaction stands: confirmed, or in the mempool. */
    suspend fun transactionStatus(txid: String): EsploraTxStatus

    /** The Merkle branch that proves [txid] belongs to its block. */
    suspend fun merkleProof(txid: String): EsploraMerkleProof

    /**
     * The BIP-37 `MerkleBlock` proving [txid] belongs to its block, as hex - the
     * form `esplora-client`'s `get_merkle_block` parses. 404 when this node
     * cannot show the transaction in a block: unconfirmed, or pruned.
     */
    suspend fun merkleBlockProof(txid: String): String

    /**
     * Whether output [index] of [txid] is spent, and by what when it is known;
     * 404 when this node does not have the transaction, 400 when it has no such
     * output.
     */
    suspend fun outputStatus(txid: String, index: Int): EsploraOutputStatus

    /** Hands a raw transaction to the node; returns the txid it accepted. */
    suspend fun broadcast(hex: String): String

    /** Every transaction of a watched script, confirmed and unconfirmed. */
    suspend fun scriptHistory(scripthash: String): List<ElectrumHistoryEntry>

    /** Every unspent output of a watched script, confirmed and unconfirmed. */
    suspend fun scriptUtxos(scripthash: String): List<EsploraUtxo>

    /** The node's fee estimates in sat/vB, by confirmation target. */
    suspend fun feeEstimates(): Map<Int, Double>

    /** The scripthash of an address on this chain, or null when it is not one. */
    fun scripthashOf(address: String): String?
}
