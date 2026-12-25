package com.corejbh.pocketcore.esplora

import com.corejbh.pocketcore.core.BitcoinNetwork
import com.corejbh.pocketcore.core.RpcClient
import com.corejbh.pocketcore.electrum.ElectrumIndex
import com.corejbh.pocketcore.electrum.ElectrumOutpoint
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * A channel the other side opened, followed the way `lightning-transaction-sync`
 * follows it: is the funding transaction confirmed, is its output spent, by what,
 * and is that confirmed.
 *
 * Nothing of it touches a watched wallet, so the wallet index stays empty here
 * and every answer has to come from the node. The node is a stand-in that
 * answers over HTTP as Bitcoin Core does without `txindex`: it refuses to show a
 * confirmed transaction unless its block is named.
 */
class EsploraOutspendTest {

    private val node = FakeNode()
    private val watch = EsploraChainWatch()

    private fun runtime(watch: EsploraChainWatch = this.watch) = EsploraRuntime(
        index = ElectrumIndex(),
        rpcProvider = { RpcClient(node.port, "u", "p") },
        networkProvider = { BitcoinNetwork.entries.first() },
        watch = watch
    )

    private val funding = FakeTx(listOf("11".repeat(32) to 0), listOf("6a0401020304", "0020" + "aa".repeat(32)))
    private val close = FakeTx(listOf("22".repeat(32) to 3, funding.txid to 1), listOf("0014" + "bb".repeat(20)))

    /** Mentions the funding output in a script, the way anybody can, without spending it. */
    private val decoy = FakeTx(
        listOf("33".repeat(32) to 0),
        listOf("6a24" + EsploraSpendScan.needle(ElectrumOutpoint(funding.txid, 1)))
    )

    @After
    fun stop() = node.close()

    private fun openChannel() {
        node.extendTo(110)
        node.mine(100, funding)
        node.mine(103, decoy)
    }

    private fun closeChannel(height: Long) {
        node.extendTo(120)
        node.mine(height, close)
    }

    @Test
    fun aFundingTransactionOfNoWatchedWalletIsConfirmed() = runBlocking {
        openChannel()
        val status = runtime().transactionStatus(funding.txid)
        assertEquals(100L, status.blockHeight)
        assertFalse(runtime().outputStatus(funding.txid, 1).spent)
    }

    @Test
    fun theConfirmedCloseIsNamedAndCanBeRead() = runBlocking {
        openChannel()
        val runtime = runtime()
        assertFalse(runtime.outputStatus(funding.txid, 1).spent)
        closeChannel(115)
        waitForTipCache()

        val spent = runtime.outputStatus(funding.txid, 1)
        assertTrue(spent.spent)
        assertEquals(close.txid, spent.txid)
        assertEquals(1L, spent.vin)
        assertEquals(115L, spent.status?.blockHeight)
        // The client reads the close next, and nothing but this server's memory knows its block.
        node.spendEverythingOf(close)
        assertEquals(115L, runtime.transactionStatus(close.txid).blockHeight)
        assertEquals(close.hex, runtime.transactionHex(close.txid))
    }

    @Test
    fun aCloseWhileTheAppWasOffIsFoundFromWhereTheReadingStopped() = runBlocking {
        openChannel()
        runtime().outputStatus(funding.txid, 1)
        val saved = JSONObject(watch.exportState().toString())
        closeChannel(115)
        node.blocksRead.clear()

        val restored = EsploraChainWatch().apply { assertTrue(importState(saved)) }
        val spent = runtime(restored).outputStatus(funding.txid, 1)
        assertEquals(close.txid, spent.txid)
        assertTrue("read from ${node.blocksRead.min()}", node.blocksRead.min() >= 110 + 1 - EsploraChainWatch.REORG_MARGIN)
    }

    @Test
    fun aCloseThatIsReorganisedAwayIsFoundAgainInItsNewBlock() = runBlocking {
        openChannel()
        val runtime = runtime()
        runtime.outputStatus(funding.txid, 1)
        closeChannel(115)
        waitForTipCache()
        assertEquals(115L, runtime.outputStatus(funding.txid, 1).status?.blockHeight)

        node.reorganise(from = 114)
        node.mine(117, close)
        waitForTipCache()
        assertEquals(117L, runtime.outputStatus(funding.txid, 1).status?.blockHeight)
    }

    @Test
    fun aSpendThatIsInNoBlockYetIsNotAnsweredAsComplete() = runBlocking {
        openChannel()
        val runtime = runtime()
        runtime.outputStatus(funding.txid, 1)
        node.spent += funding.txid to 1
        try {
            runtime.outputStatus(funding.txid, 1)
            fail("answered without the spender")
        } catch (error: EsploraFailure) {
            assertEquals(503, error.status)
        }
    }

    @Test
    fun aPrunedBlockLeavesTheSpenderUnnamed() = runBlocking {
        openChannel()
        val runtime = runtime()
        runtime.outputStatus(funding.txid, 1)
        closeChannel(115)
        node.prunedBelow = 118
        waitForTipCache()
        val spent = runtime.outputStatus(funding.txid, 1)
        assertTrue(spent.spent)
        assertNull(spent.txid)
    }

    @Test
    fun aDataOutputIsNeverSpent() = runBlocking {
        openChannel()
        assertFalse(runtime().outputStatus(funding.txid, 0).spent)
    }

    @Test
    fun anUnknownTransactionIsStillNotFound() = runBlocking {
        openChannel()
        try {
            runtime().outputStatus("99".repeat(32), 0)
            fail("answered for a transaction that does not exist")
        } catch (error: EsploraFailure) {
            assertEquals(404, error.status)
        }
    }

    @Test
    fun aLongSearchKeepsItsPlaceAndEnds() = runBlocking {
        openChannel()
        closeChannel(115)
        val outpoint = ElectrumOutpoint(funding.txid, 1)
        var now = 0L
        val scan = EsploraSpendScan(
            watch,
            hashAt = { node.hashAt(it) },
            blockHex = { hash -> now += 1_500; node.blockHex(hash) },
            budgetMs = 4_000,
            clock = { now }
        )
        var questions = 1
        var result = scan.find(outpoint, 100, 120)
        while (result is EsploraSpendScan.Result.MoreToRead) {
            questions++
            result = scan.find(outpoint, 100, 120)
        }
        assertEquals(close.txid, (result as EsploraSpendScan.Result.Found).spend.txid)
        assertEquals("three blocks a question", 6, questions)
    }

    /** The runtime reuses a tip for a second. */
    private fun waitForTipCache() = Thread.sleep(1_100)
}

/** A transaction with empty input scripts, and the txid its bytes have. */
private class FakeTx(val inputs: List<Pair<String, Int>>, val scripts: List<String>) {
    val hex: String = buildString {
        append("02000000").append("%02x".format(inputs.size))
        for ((txid, vout) in inputs) append(EsploraSpendScan.needle(ElectrumOutpoint(txid, vout))).append("00ffffffff")
        append("%02x".format(scripts.size))
        for (script in scripts) append("e803000000000000").append("%02x".format(script.length / 2)).append(script)
        append("00000000")
    }
    val txid: String = MessageDigest.getInstance("SHA-256").let { sha ->
        sha.digest(sha.digest(hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()))
    }.reversed().joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

/** The RPC calls the Esplora server makes, answered from a chain held in memory. */
private class FakeNode {
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = server.localPort

    private val coinbase = FakeTx(listOf("00".repeat(32) to -1), listOf("0014" + "cc".repeat(20)))
    private val blocks = java.util.TreeMap<Long, List<FakeTx>>()
    private val branch = HashMap<Long, Int>()
    val spent: MutableSet<Pair<String, Int>> = java.util.Collections.synchronizedSet(HashSet())
    val blocksRead: MutableList<Long> = java.util.Collections.synchronizedList(ArrayList())
    @Volatile var prunedBelow = 0L

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { socket.use(::serve) } }
            }
        }
    }

    fun close() = server.close()

    @Synchronized
    fun extendTo(height: Long) {
        for (at in (if (blocks.isEmpty()) 95L else blocks.lastKey() + 1)..height) blocks[at] = listOf(coinbase)
    }

    @Synchronized
    fun mine(height: Long, tx: FakeTx) {
        blocks[height] = blocks.getValue(height) + tx
        tx.inputs.forEach { spent += it }
    }

    fun spendEverythingOf(tx: FakeTx) = tx.scripts.indices.forEach { spent += tx.txid to it }

    @Synchronized
    fun reorganise(from: Long) {
        for (height in blocks.tailMap(from).keys.toList()) {
            blocks[height] = listOf(coinbase)
            branch[height] = (branch[height] ?: 0) + 1
        }
    }

    @Synchronized
    fun hashAt(height: Long): String = "%056x%08x".format(height, branch[height] ?: 0)

    private fun heightOf(hash: String): Long? = blocks.keys.firstOrNull { hashAt(it) == hash }

    @Synchronized
    fun blockHex(hash: String): String {
        val txs = blocks.getValue(heightOf(hash)!!)
        return "00".repeat(80) + "%02x".format(txs.size) + txs.joinToString("") { it.hex }
    }

    @Synchronized
    private fun answer(method: String, params: JSONArray): Any? = when (method) {
        "getblockchaininfo" -> JSONObject().put("chain", "main").put("blocks", blocks.lastKey())
            .put("headers", blocks.lastKey()).put("bestblockhash", hashAt(blocks.lastKey()))
        "getblockhash" -> {
            val height = params.getLong(0)
            if (height !in blocks) throw Refused(-8, "Block height out of range")
            hashAt(height)
        }
        "getblockheader" -> {
            val height = heightOf(params.getString(0)) ?: throw Refused(-5, "Block not found")
            JSONObject().put("hash", params.getString(0)).put("height", height).put("time", 1_700_000_000L + height)
        }
        "getblock" -> {
            val height = heightOf(params.getString(0)) ?: throw Refused(-5, "Block not found")
            if (height < prunedBelow) throw Refused(-1, "Block not available (pruned data)")
            blocksRead += height
            blockHex(params.getString(0))
        }
        "gettxout" -> {
            val txid = params.getString(0)
            val vout = params.getInt(1)
            val height = blocks.entries.firstOrNull { (_, txs) -> txs.any { it.txid == txid } }?.key
            val script = height?.let { at -> blocks.getValue(at).first { it.txid == txid }.scripts.getOrNull(vout) }
            if (script == null || script.startsWith("6a") || txid to vout in spent) {
                null
            } else {
                JSONObject().put("bestblock", hashAt(blocks.lastKey()))
                    .put("confirmations", blocks.lastKey() - height + 1)
            }
        }
        "gettxspendingprevout" -> JSONArray()
        "getrawtransaction" -> {
            val txid = params.getString(0)
            if (params.length() < 3) throw Refused(-5, "No such mempool transaction. Use -txindex or provide a block hash")
            val hash = params.getString(2)
            val height = heightOf(hash) ?: throw Refused(-5, "Block hash not found")
            if (height < prunedBelow) throw Refused(-1, "Block not available")
            val tx = blocks.getValue(height).firstOrNull { it.txid == txid }
                ?: throw Refused(-5, "No such transaction found in the provided block")
            if (params.getInt(1) == 0) {
                tx.hex
            } else {
                val outputs = JSONArray()
                tx.scripts.forEachIndexed { n, script ->
                    outputs.put(JSONObject().put("n", n).put("scriptPubKey", JSONObject().put("hex", script)))
                }
                JSONObject().put("txid", txid).put("hex", tx.hex).put("vout", outputs)
                    .put("vin", JSONArray()).put("blockhash", hash)
            }
        }
        else -> throw Refused(-32601, "Method not found: $method")
    }

    private class Refused(val code: Int, message: String) : Exception(message)

    private fun serve(socket: Socket) {
        val input = socket.getInputStream()
        val head = ByteArrayOutputStream()
        while (!head.toString("ISO-8859-1").endsWith("\r\n\r\n")) head.write(input.read().also { if (it < 0) return })
        val length = Regex("(?i)content-length: (\\d+)").find(head.toString("ISO-8859-1"))!!.groupValues[1].toInt()
        val body = ByteArray(length)
        var read = 0
        while (read < length) read += input.read(body, read, length - read)
        val request = JSONObject(String(body, Charsets.UTF_8))
        val reply = JSONObject().put("id", "pocketcore")
        val status = try {
            reply.put("result", answer(request.getString("method"), request.getJSONArray("params")) ?: JSONObject.NULL)
            "200 OK"
        } catch (refused: Refused) {
            reply.put("error", JSONObject().put("code", refused.code).put("message", refused.message))
            "500 Internal Server Error"
        }
        val bytes = reply.toString().toByteArray(Charsets.UTF_8)
        socket.getOutputStream().apply {
            write("HTTP/1.1 $status\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(bytes)
            flush()
        }
    }
}
