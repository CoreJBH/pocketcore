package com.corejbh.pocketcore.esplora

import com.corejbh.pocketcore.core.BtcAmount
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Esplora shapes this server answers with, built from what Bitcoin Core
 * returns.
 *
 * Esplora is a JSON API, and a client written against it reads exact keys with
 * exact meanings: `value` and `fee` are **satoshis** (not the BTC decimals Core
 * uses), `bits` is a number (not Core's hex string), a transaction's `status` is
 * its own object (Core reports the same facts as `blockhash` and `confirmations`
 * on the transaction), and a block found only as a header has no `size` or
 * `weight` to report. Getting one of those wrong is invisible on a phone and
 * fatal to a wallet's balance, which is why every conversion lives here, as a
 * pure function of Core's JSON, and is unit tested against captured replies.
 *
 * The one honesty rule that runs through the file: a figure this node cannot
 * know is JSON `null`, never a plausible zero. A pruned node keeps every block
 * header and the block index, so `/block/{hash}` can still say what the block
 * was - but not how heavy it was, because the bytes its weight described are
 * gone. A client that reads `null` there sees the limit; a client that reads `0`
 * would draw a block with no transactions.
 *
 * The exception is a field Esplora defines without a null: `Tx.fee` is a plain
 * integer in `esplora-client`'s struct, so a transaction answer has to carry a
 * number even when the fee cannot be known. It carries `0` there, which is what
 * Esplora itself reports for a coinbase, and [EsploraTxJson] says why.
 */
internal object EsploraBlockJson {

    /**
     * A block from `getblock <hash> 1`.
     *
     * Every field of Esplora's block object is present in that reply, including
     * `nTx` (which Esplora spells `tx_count`) and the full `tx` list, from which
     * `tx_count` is taken so the two can never disagree.
     */
    fun fromBlock(rpc: JSONObject): JSONObject {
        val txCount = rpc.optJSONArray("tx")?.length()?.toLong() ?: rpc.optLong("nTx", 0L)
        return base(rpc)
            .put("tx_count", txCount)
            .put("size", rpc.optLong("size", 0L))
            .put("weight", rpc.optLong("weight", 0L))
    }

    /**
     * A block from `getblockheader <hash> true`, for a block whose data this
     * pruned node no longer holds.
     *
     * A header carries the identity and the timing of the block - hash, height,
     * version, time, median time, nonce, bits, difficulty, merkle root and the
     * previous hash - and nothing about its size, because size is a property of
     * the bytes rather than of the proof of work. Those three fields are null.
     */
    fun fromHeader(rpc: JSONObject): JSONObject = base(rpc)
        .put("tx_count", JSONObject.NULL)
        .put("size", JSONObject.NULL)
        .put("weight", JSONObject.NULL)

    private fun base(rpc: JSONObject): JSONObject = JSONObject().apply {
        put("id", rpc.optString("hash", ""))
        put("height", rpc.optLong("height", 0L))
        put("version", rpc.optLong("version", 0L))
        // Esplora calls the block's timestamp `timestamp`; Core calls it `time`.
        put("timestamp", rpc.optLong("time", 0L))
        put("merkle_root", rpc.optString("merkleroot", ""))
        put("previousblockhash", rpc.optString("previousblockhash", "").ifEmpty { JSONObject.NULL })
        put("mediantime", rpc.optLong("mediantime", 0L))
        put("nonce", rpc.optLong("nonce", 0L))
        put("bits", bits(rpc))
        put("difficulty", rpc.optDouble("difficulty", 0.0))
    }

    /**
     * Core prints `bits` as the compact target in hex ("207fffff"); Esplora
     * prints the same 32-bit value as a number. A value that is not hex is
     * passed through as the number it already is.
     */
    private fun bits(rpc: JSONObject): Any {
        return when (val raw = rpc.opt("bits")) {
            is Number -> raw.toLong()
            is String -> raw.toLongOrNull(16) ?: raw.toLongOrNull()?.let { it } ?: 0L
            else -> 0L
        }
    }
}

/**
 * Where a block stands in this node's chain: Esplora's `BlockStatus`.
 *
 * `lightning-transaction-sync` asks for this on every tip it follows, right
 * after the header, and reads `in_best_chain` and `height` from it to tell its
 * `Confirm` interface which block is now the tip; a 404 here fails a channel
 * sync outright, which is why it is a route of its own and not a field of the
 * block object. A block this node has never heard of is the 404 case; a block
 * it knows but that is not on the active chain is `in_best_chain: false` with
 * no height in it, because the height of that chain is not a height this one
 * has.
 */
data class EsploraBlockStatus(
    val inBestChain: Boolean,
    val height: Long?,
    val nextBest: String?
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("in_best_chain", inBestChain)
        put("height", height ?: JSONObject.NULL)
        put("next_best", nextBest ?: JSONObject.NULL)
    }

    companion object {
        /**
         * A status read from `getblockheader <hash> true`.
         *
         * Core reports `confirmations` as -1 for a block that is not on the
         * active chain and as 0 or more for one that is - a header is never in
         * the mempool, so there is no third case to read. `nextblockhash` is
         * present exactly when a block builds on this one in the best chain,
         * which is what `next_best` means; the tip has none.
         */
        fun fromHeader(header: JSONObject): EsploraBlockStatus {
            val inBestChain = header.optLong("confirmations", -1L) >= 0L
            if (!inBestChain) return EsploraBlockStatus(false, null, null)
            return EsploraBlockStatus(
                inBestChain = true,
                height = header.optLong("height", 0L),
                nextBest = header.optString("nextblockhash", "").ifEmpty { null }
            )
        }
    }
}

/**
 * Whether an output is spent, and by what: Esplora's `OutputStatus`.
 *
 * The `spent` flag is the answer this server can always give, because
 * `gettxout` asks the node's own UTXO set - the same set a balance is built
 * from. The spending transaction is named only when this server can prove which
 * one it is: a spend the mempool holds (the node answers that for a single
 * outpoint), or a confirmed spend of a coin the wallet index watched leave. A
 * phone node runs without `txindex` and keeps no index of every spend on the
 * chain, so for anything else the fields are left null rather than filled with
 * a transaction that merely happens to be nearby.
 */
data class EsploraOutputStatus(
    val spent: Boolean,
    val txid: String? = null,
    val vin: Long? = null,
    val status: EsploraTxStatus? = null
) {
    /**
     * Esplora's shape: `{"spent": false}` for an unspent output, and the
     * spending transaction with it when there is one. The keys stay present as
     * JSON null when the spender is unknown, so a client that reads them by
     * name never has to tell "absent" from "unknown".
     */
    fun toJson(): JSONObject = JSONObject().apply {
        put("spent", spent)
        if (!spent) return@apply
        put("txid", txid ?: JSONObject.NULL)
        put("vin", vin ?: JSONObject.NULL)
        put("status", status?.toJson() ?: JSONObject.NULL)
    }
}

/** Where a transaction stands: confirmed in a block, or waiting in the mempool. */
data class EsploraTxStatus(
    val confirmed: Boolean,
    val blockHeight: Long?,
    val blockHash: String?,
    val blockTime: Long?
) {
    fun toJson(): JSONObject = if (confirmed) {
        JSONObject()
            .put("confirmed", true)
            .put("block_height", blockHeight ?: 0L)
            .put("block_hash", blockHash ?: "")
            .put("block_time", blockTime ?: 0L)
    } else {
        JSONObject().put("confirmed", false)
    }

    companion object {
        val UNCONFIRMED = EsploraTxStatus(false, null, null, null)

        fun confirmed(height: Long, hash: String, time: Long) =
            EsploraTxStatus(true, height, hash, time)
    }
}

/** A Merkle branch proving one transaction belongs to a block. */
data class EsploraMerkleProof(
    val blockHeight: Long,
    val branch: List<String>,
    val pos: Int
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("block_height", blockHeight)
        put("merkle", JSONArray().apply { branch.forEach { put(it) } })
        put("pos", pos)
    }
}

/** One unspent output of a watched script, as Esplora lists it. */
data class EsploraUtxo(
    val txid: String,
    val vout: Int,
    val valueSat: Long,
    val status: EsploraTxStatus
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("txid", txid)
        put("vout", vout)
        put("status", status.toJson())
        put("value", valueSat)
    }
}

/**
 * A transaction in Esplora's shape, from `getrawtransaction <txid> 2`.
 *
 * Verbosity 2 is required, not preferred: Esplora's `vin` entries carry a
 * `prevout` with the value of the coin being spent, and a wallet computes the
 * transaction's fee from those values. Verbosity 1 has no `prevout`, so the fee
 * would have to be guessed or left out.
 *
 * `fee` is `inputs - outputs` in satoshis. Esplora's `fee` is a plain `u64` in
 * `esplora-client`, so it is never null: a client deserializes the whole
 * transaction into a struct where that field cannot be missing, and one null
 * costs it the transaction - and the wallet's sync - rather than a number. A
 * coinbase spends nothing and pays no fee, and a transaction whose input values
 * this node cannot read (an unavailable block, a coin of another era) has no
 * fee it can compute, so both are reported as `0`. That is the value Esplora
 * itself reports for a coinbase, and it is the one a reader can act on: no fee
 * was taken, or none could be shown.
 */
internal object EsploraTxJson {

    fun fromRpc(tx: JSONObject, status: EsploraTxStatus): JSONObject {
        val vin = JSONArray()
        val vout = JSONArray()
        var inputTotal = 0L
        var inputsKnown = true

        val inputs = tx.optJSONArray("vin") ?: JSONArray()
        // A coinbase has one input with no outpoint and no prevout: there is no
        // total to subtract, so it has no fee to report.
        val coinbaseTx = inputs.length() > 0 && inputs.optJSONObject(0)?.has("coinbase") == true
        for (position in 0 until inputs.length()) {
            val input = inputs.optJSONObject(position) ?: continue
            val coinbase = input.has("coinbase")
            val prevout = input.optJSONObject("prevout")
            val entry = JSONObject()
            if (coinbase) {
                // Esplora keeps the shape of a non-coinbase input rather than
                // omitting the keys, so a parser can read every vin entry the
                // same way.
                entry.put("txid", "0".repeat(64))
                entry.put("vout", 4294967295L)
                entry.put("prevout", JSONObject.NULL)
            } else {
                entry.put("txid", input.optString("txid", ""))
                entry.put("vout", input.optLong("vout", 0L))
                if (prevout != null) {
                    entry.put("prevout", prevoutJson(prevout))
                    val value = BtcAmount.fromJson(prevout, "value")
                    if (value == null) inputsKnown = false else inputTotal += value
                } else {
                    entry.put("prevout", JSONObject.NULL)
                    inputsKnown = false
                }
            }
            val script = input.optJSONObject("scriptSig")
            entry.put("scriptsig", script?.optString("hex", "") ?: "")
            entry.put("scriptsig_asm", script?.optString("asm", "") ?: "")
            entry.put("witness", witness(input))
            entry.put("is_coinbase", coinbase)
            entry.put("sequence", input.optLong("sequence", 0L))
            vin.put(entry)
        }

        var outputTotal = 0L
        val outputs = tx.optJSONArray("vout") ?: JSONArray()
        for (position in 0 until outputs.length()) {
            val output = outputs.optJSONObject(position) ?: continue
            val value = BtcAmount.fromJson(output, "value") ?: 0L
            outputTotal += value
            val script = output.optJSONObject("scriptPubKey") ?: JSONObject()
            vout.put(outputJson(script, value))
        }

        val fee: Long = if (inputsKnown && !coinbaseTx) {
            (inputTotal - outputTotal).coerceAtLeast(0L)
        } else {
            0L
        }

        return JSONObject().apply {
            put("txid", tx.optString("txid", ""))
            put("version", tx.optLong("version", 0L))
            put("locktime", tx.optLong("locktime", 0L))
            put("vin", vin)
            put("vout", vout)
            put("size", tx.optLong("size", 0L))
            put("weight", tx.optLong("weight", 0L))
            put("fee", fee)
            put("status", status.toJson())
        }
    }

    private fun prevoutJson(prevout: JSONObject): JSONObject {
        val script = prevout.optJSONObject("scriptPubKey") ?: JSONObject()
        val value = BtcAmount.fromJson(prevout, "value") ?: 0L
        return outputJson(script, value)
    }

    private fun outputJson(script: JSONObject, valueSat: Long): JSONObject = JSONObject().apply {
        put("scriptpubkey", script.optString("hex", ""))
        put("scriptpubkey_asm", script.optString("asm", ""))
        put("scriptpubkey_type", scriptType(script.optString("type", "")))
        val address = script.optString("address", "")
        if (address.isNotEmpty()) put("scriptpubkey_address", address)
        put("value", valueSat)
    }

    private fun witness(input: JSONObject): JSONArray {
        val array = JSONArray()
        val entries = input.optJSONArray("txinwitness") ?: return array
        for (position in 0 until entries.length()) {
            array.put(entries.optString(position, ""))
        }
        return array
    }

    /**
     * Core's names for output scripts, in Esplora's spelling.
     *
     * A type this mapping does not know is passed through as Core wrote it: a
     * client that expects Esplora's vocabulary will not recognise it, but a name
     * it does not know is a better answer than a wrong one.
     */
    private fun scriptType(core: String): String = when (core) {
        "pubkeyhash" -> "p2pkh"
        "scripthash" -> "p2sh"
        "witness_v0_keyhash" -> "v0_p2wpkh"
        "witness_v0_scripthash" -> "v0_p2wsh"
        "witness_v1_taproot" -> "v1_p2tr"
        "nulldata" -> "op_return"
        "pubkey" -> "p2pk"
        else -> core
    }
}
