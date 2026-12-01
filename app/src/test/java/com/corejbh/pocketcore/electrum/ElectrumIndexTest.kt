package com.corejbh.pocketcore.electrum

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/**
 * The index: what a wallet is told about its coins.
 *
 * The rules this file pins down are the ones a wallet's balance depends on:
 *
 *  - a scan is the starting point, and its unspent outputs are the confirmed
 *    balance;
 *  - a block that spends one of those outputs removes it and adds the spending
 *    transaction to the history;
 *  - a mempool transaction moves value between confirmed and unconfirmed without
 *    changing the history the node has not confirmed yet;
 *  - a transaction that is both in the mempool and in a block is counted once;
 *  - a status hash changes exactly when the history changes, and is computed the
 *    way Electrum computes it.
 */
class ElectrumIndexTest {

    private val scriptA = "0014" + "aa".repeat(20)
    private val scriptB = "0014" + "bb".repeat(20)
    private val hashA = ElectrumScripts.scripthash(scriptA)!!
    private val hashB = ElectrumScripts.scripthash(scriptB)!!

    private fun index(): ElectrumIndex {
        val index = ElectrumIndex()
        index.installOwners(
            mapOf(
                hashA to ElectrumScriptOwner("wallet-a", "A", "addrA", 0, 0),
                hashB to ElectrumScriptOwner("wallet-b", "B", "addrB", 0, 0)
            ),
            mapOf(scriptA to hashA, scriptB to hashB)
        )
        return index
    }

    private fun utxo(txid: String, vout: Int, script: String, hash: String, sat: Long, height: Long) =
        ElectrumUtxo(txid, vout, script, hash, sat, height)

    @Test
    fun `a scan sets the confirmed balance and the funding history`() {
        val index = index()
        index.applyScan(
            listOf(
                utxo("a1", 0, scriptA, hashA, 100_000, 100),
                utxo("a2", 1, scriptA, hashA, 50_000, 101)
            ),
            height = 101,
            scannedAt = 1L
        )
        assertEquals(ElectrumBalance(150_000, 0), index.balance(hashA))
        assertEquals(ElectrumBalance(0, 0), index.balance(hashB))
        assertEquals(
            listOf(ElectrumHistoryEntry("a1", 100), ElectrumHistoryEntry("a2", 101)),
            index.history(hashA)
        )
        assertEquals(2, index.unspent(hashA).size)
        assertTrue(index.isReady())
    }

    @Test
    fun `a status hash is the sha256 of the history in the order it is served`() {
        val index = index()
        index.applyScan(listOf(utxo("a1", 0, scriptA, hashA, 100_000, 100)), 100, 1L)
        val expected = sha256("a1:100:")
        assertEquals(expected, index.status(hashA))
        assertNull(index.status(hashB))
    }

    @Test
    fun `a block that spends a coin removes it and records the spend`() {
        val index = index()
        index.applyScan(listOf(utxo("a1", 0, scriptA, hashA, 100_000, 100)), 100, 1L)
        val before = index.status(hashA)

        val spend = ElectrumTx(
            txid = "b1",
            inputs = listOf(ElectrumTxInput("a1", 0)),
            outputs = listOf(
                ElectrumTxOutput(0, 60_000, scriptA),
                ElectrumTxOutput(1, 39_000, scriptB)
            )
        )
        val changed = index.applyBlock(101, "hash101", listOf(spend))

        assertTrue(changed.contains(hashA))
        assertTrue(changed.contains(hashB))
        assertEquals(ElectrumBalance(60_000, 0), index.balance(hashA))
        assertEquals(ElectrumBalance(39_000, 0), index.balance(hashB))
        assertEquals(
            listOf(ElectrumHistoryEntry("a1", 100), ElectrumHistoryEntry("b1", 101)),
            index.history(hashA)
        )
        assertEquals(listOf(ElectrumHistoryEntry("b1", 101)), index.history(hashB))
        assertTrue(index.status(hashA) != before)
        assertEquals(101L, index.heightOf("b1"))
    }

    @Test
    fun `a mempool spend moves the coin to unconfirmed without a confirmed entry`() {
        val index = index()
        index.applyScan(listOf(utxo("a1", 0, scriptA, hashA, 100_000, 100)), 100, 1L)

        val spend = ElectrumTx(
            txid = "m1",
            inputs = listOf(ElectrumTxInput("a1", 0)),
            outputs = listOf(ElectrumTxOutput(0, 90_000, scriptB))
        )
        assertTrue(index.applyMempool(spend, 1_000L).contains(hashA))

        assertEquals(ElectrumBalance(0, -100_000), index.balance(hashA))
        assertEquals(ElectrumBalance(0, 90_000), index.balance(hashB))
        assertEquals(
            listOf(ElectrumHistoryEntry("a1", 100), ElectrumHistoryEntry("m1", 0)),
            index.history(hashA)
        )
        // The spent coin is not offered as unspent any more.
        assertTrue(index.unspent(hashA).isEmpty())
        assertEquals(1, index.unspent(hashB).size)
        assertEquals(0L, index.unspent(hashB).first().height)
    }

    @Test
    fun `a mempool transaction that touches nobody is ignored`() {
        val index = index()
        val unrelated = ElectrumTx(
            txid = "x1",
            inputs = listOf(ElectrumTxInput("z1", 0)),
            outputs = listOf(ElectrumTxOutput(0, 1_000, "0014" + "cc".repeat(20)))
        )
        assertTrue(index.applyMempool(unrelated, null).isEmpty())
        assertEquals(0, index.summary().mempoolCount)
    }

    @Test
    fun `the summary counts what is unconfirmed the way a balance does`() {
        val index = index()
        index.applyScan(
            listOf(
                utxo("a1", 0, scriptA, hashA, 100_000, 100),
                utxo("a2", 1, scriptA, hashA, 25_000, 101)
            ),
            101,
            1L
        )
        // Nothing in flight: the summary is the confirmed set.
        assertEquals(125_000L, index.summary().satoshis)
        assertEquals(2, index.summary().utxoCount)

        // One coin is spent in the mempool and a new one is created: the card has
        // to show the same figure a wallet's own balance query would.
        val spend = ElectrumTx(
            txid = "m1",
            inputs = listOf(ElectrumTxInput("a1", 0)),
            outputs = listOf(ElectrumTxOutput(0, 90_000, scriptB))
        )
        index.applyMempool(spend, 1_000L)

        val summary = index.summary()
        // What the wallet holds now: the coin that was not spent (25,000) and the
        // change the mempool transaction created (90,000). The 100,000 that left
        // is not subtracted again - it is simply no longer held.
        assertEquals(115_000L, summary.satoshis)
        assertEquals(2, summary.utxoCount)
        assertEquals(1, summary.mempoolCount)
    }

    @Test
    fun `a transaction that is mined after being in the mempool is counted once`() {
        val index = index()
        index.applyScan(listOf(utxo("a1", 0, scriptA, hashA, 100_000, 100)), 100, 1L)
        val spend = ElectrumTx(
            txid = "m1",
            inputs = listOf(ElectrumTxInput("a1", 0)),
            outputs = listOf(ElectrumTxOutput(0, 90_000, scriptB))
        )
        index.applyMempool(spend, 1_000L)
        assertEquals(ElectrumBalance(0, -100_000), index.balance(hashA))

        index.applyBlock(101, "hash101", listOf(spend))

        assertEquals(ElectrumBalance(0, 0), index.balance(hashA))
        assertEquals(ElectrumBalance(90_000, 0), index.balance(hashB))
        assertEquals(
            listOf(ElectrumHistoryEntry("a1", 100), ElectrumHistoryEntry("m1", 101)),
            index.history(hashA)
        )
        assertEquals(0, index.summary().mempoolCount)
    }

    @Test
    fun `an evicted mempool transaction is rolled back`() {
        val index = index()
        index.applyScan(listOf(utxo("a1", 0, scriptA, hashA, 100_000, 100)), 100, 1L)
        val spend = ElectrumTx(
            txid = "m1",
            inputs = listOf(ElectrumTxInput("a1", 0)),
            outputs = listOf(ElectrumTxOutput(0, 90_000, scriptB))
        )
        index.applyMempool(spend, null)
        index.dropMempool("m1")

        assertEquals(ElectrumBalance(100_000, 0), index.balance(hashA))
        assertEquals(ElectrumHistoryEntry("a1", 100), index.history(hashA).single())
        assertEquals(1, index.unspent(hashA).size)
    }

    @Test
    fun `a chained mempool spend is followed through the mempool outputs`() {
        val index = index()
        val first = ElectrumTx(
            txid = "m1",
            inputs = listOf(ElectrumTxInput("a1", 0)),
            outputs = listOf(ElectrumTxOutput(0, 100_000, scriptA))
        )
        index.applyMempool(first, null)
        val second = ElectrumTx(
            txid = "m2",
            inputs = listOf(ElectrumTxInput("m1", 0)),
            outputs = listOf(ElectrumTxOutput(0, 70_000, scriptB))
        )
        index.applyMempool(second, null)

        assertEquals(ElectrumBalance(0, 0), index.balance(hashA))
        assertEquals(ElectrumBalance(0, 70_000), index.balance(hashB))
    }

    @Test
    fun `a block with a coinbase does not treat the coinbase input as a spend`() {
        val index = index()
        val coinbase = ElectrumTx(
            txid = "c1",
            inputs = listOf(ElectrumTxInput("00".repeat(32), Int.MAX_VALUE, coinbase = true)),
            outputs = listOf(ElectrumTxOutput(0, 312_500_000, scriptA))
        )
        val changed = index.applyBlock(102, "hash102", listOf(coinbase))
        assertTrue(changed.contains(hashA))
        assertEquals(ElectrumBalance(312_500_000, 0), index.balance(hashA))
    }

    @Test
    fun `a reorganisation that removes an output takes it out of the balance`() {
        // A block at height 101 pays A; the chain then moves to a different block
        // at that height which pays B instead, and the index is rebuilt from a
        // scan - which is what the rescan button does after a reorg.
        val index = index()
        index.applyBlock(
            101,
            "hash101a",
            listOf(
                ElectrumTx(
                    "r1",
                    emptyList(),
                    listOf(ElectrumTxOutput(0, 10_000, scriptA))
                )
            )
        )
        assertEquals(10_000, index.balance(hashA).confirmed)
        index.applyScan(listOf(utxo("r2", 0, scriptB, hashB, 5_000, 101)), 101, 1L)
        assertEquals(0, index.balance(hashA).confirmed)
        assertEquals(0, index.history(hashA).size)
        assertEquals(5_000, index.balance(hashB).confirmed)
    }

    @Test
    fun `a removed wallet takes its coins out of the totals`() {
        val index = index()
        index.applyScan(
            listOf(
                utxo("a1", 0, scriptA, hashA, 10_000, 100),
                utxo("b1", 0, scriptB, hashB, 20_000, 100)
            ),
            100,
            1L
        )
        // Only wallet A remains watched.
        index.installOwners(
            mapOf(hashA to ElectrumScriptOwner("wallet-a", "A", "addrA", 0, 0)),
            mapOf(scriptA to hashA)
        )
        index.pruneUnowned()
        assertEquals(10_000, index.summary().satoshis)
        assertEquals(1, index.summary().utxoCount)
        assertNull(index.owner(hashB))
    }

    @Test
    fun `wallet totals separate the coins of two wallets on one node`() {
        val index = index()
        index.applyScan(
            listOf(
                utxo("a1", 0, scriptA, hashA, 10_000, 100),
                utxo("b1", 0, scriptB, hashB, 20_000, 100)
            ),
            100,
            1L
        )
        val totals = index.walletTotals()
        assertEquals(10_000L, totals["wallet-a"]?.satoshis)
        assertEquals(20_000L, totals["wallet-b"]?.satoshis)
        assertEquals(1, totals["wallet-a"]?.utxoCount)
    }

    @Test
    fun `held outpoints list what is still unspent, confirmed or in the mempool`() {
        val index = index()
        index.applyScan(listOf(utxo("a1", 0, scriptA, hashA, 10_000, 100)), 100, 1L)
        assertEquals(listOf(ElectrumOutpoint("a1", 0)), index.heldOutpoints())
        index.applyMempool(
            ElectrumTx("m1", listOf(ElectrumTxInput("a1", 0)), listOf(ElectrumTxOutput(0, 9_000, scriptB))),
            null
        )
        // The spent confirmed coin is gone; the mempool output the spend created
        // is what the wallet holds now.
        assertEquals(listOf(ElectrumOutpoint("m1", 0)), index.heldOutpoints())
    }

    private fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }

    @Test
    fun `the owner of a script answers only for watched scripts`() {
        val index = index()
        assertEquals("wallet-a", index.owner(hashA)?.walletId)
        assertNull(index.owner("00".repeat(32)))
        assertTrue(index.hasScript(hashA))
        assertFalse(index.hasScript("11".repeat(32)))
        assertNotNull(index.ownerOfScript(scriptA))
    }

    // --- Reorganisations (versionCode 29) ----------------------------------

    @Test
    fun `a reorganisation is rolled back with the coins the removed block spent`() {
        val index = index()
        index.applyScan(listOf(utxo("a1", 0, scriptA, hashA, 100_000, 100)), 100, 1L)
        index.setTip(100, "hash100")
        val spend = ElectrumTx(
            txid = "b1",
            inputs = listOf(ElectrumTxInput("a1", 0)),
            outputs = listOf(ElectrumTxOutput(0, 60_000, scriptB))
        )
        index.applyBlock(101, "hash101", listOf(spend))
        assertEquals("hash101", index.hashAt(101))
        assertEquals("hash100", index.hashAt(100))
        assertTrue(index.canRollbackTo(100))

        val changed = index.rollbackTo(100)

        // The coin the removed block spent is unspent again, and the coin it
        // created is gone: both wallets have to be told.
        assertTrue(changed.contains(hashA))
        assertTrue(changed.contains(hashB))
        assertEquals(ElectrumBalance(100_000, 0), index.balance(hashA))
        assertEquals(ElectrumBalance(0, 0), index.balance(hashB))
        assertEquals(listOf(ElectrumHistoryEntry("a1", 100)), index.history(hashA))
        assertTrue(index.history(hashB).isEmpty())
        assertNull(index.heightOf("b1"))
        assertNull(index.spentBy(ElectrumOutpoint("a1", 0)))
        assertEquals(100L to "hash100", index.tip())
        // The log held one block, and it has been undone.
        assertFalse(index.canRollbackTo(99))
    }

    @Test
    fun `a transaction that is re-mined after a rollback is counted once`() {
        val index = index()
        index.applyScan(emptyList(), 100, 1L)
        index.setTip(100, "hash100")
        val coin = ElectrumTx(
            "c1",
            emptyList(),
            listOf(ElectrumTxOutput(0, 10_000, scriptA))
        )
        index.applyBlock(101, "hash101a", listOf(coin))
        assertEquals(10_000, index.balance(hashA).confirmed)

        index.rollbackTo(100)
        assertEquals(0, index.balance(hashA).confirmed)
        assertTrue(index.history(hashA).isEmpty())

        // The new chain at the same height carries the same transaction: it is
        // counted once, at the height it is confirmed at now.
        index.applyBlock(101, "hash101b", listOf(coin))
        assertEquals(10_000, index.balance(hashA).confirmed)
        assertEquals(listOf(ElectrumHistoryEntry("c1", 101)), index.history(hashA))
        assertEquals(1, index.unspent(hashA).size)
    }

    @Test
    fun `a rollback puts a transaction the block mined back in the mempool`() {
        val index = index()
        index.applyScan(listOf(utxo("a1", 0, scriptA, hashA, 100_000, 100)), 100, 1L)
        index.setTip(100, "hash100")
        val spend = ElectrumTx(
            "m1",
            listOf(ElectrumTxInput("a1", 0)),
            listOf(ElectrumTxOutput(0, 90_000, scriptB))
        )
        index.applyMempool(spend, 1_000L)
        index.applyBlock(101, "hash101", listOf(spend))
        assertEquals(0, index.summary().mempoolCount)

        index.rollbackTo(100)

        // Before that block arrived the transaction was waiting in the mempool,
        // and that is where the index finds itself again.
        assertEquals(1, index.summary().mempoolCount)
        assertTrue(index.isMempoolTxid("m1"))
        assertEquals(ElectrumBalance(0, -100_000), index.balance(hashA))
    }

    @Test
    fun `a fork deeper than the undo log is not described as a rollback`() {
        val index = index()
        index.setTip(1_000, "base")
        for (height in 1_001L..1_145L) index.applyBlock(height, "hash$height", emptyList())

        // The log keeps the last 144 blocks; the scan base is now out of reach.
        assertFalse(index.canRollbackTo(1_000))
        assertTrue(index.canRollbackTo(1_001))
        // The base's own hash is still known (it is the point the scan set the
        // tip to), but the blocks between it and the log cannot be undone.
        assertEquals("base", index.hashAt(1_000))
        assertNull(index.hashAt(999))

        val changed = index.rollbackTo(1_000)
        assertTrue(changed.isEmpty())
        // The tip is the fork, but it cannot be described: the empty hash is the
        // signal that a scan has to rebuild the index.
        assertEquals(1_000L, index.tip().first)
        assertEquals("", index.tip().second)
    }
}
