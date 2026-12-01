package com.corejbh.pocketcore.electrum

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The raw-block parser against a block Core itself decoded.
 *
 * The fixture is a regtest block holding a coinbase and three segwit payments.
 * The expectations are Core's `getblock <hash> 2` answer, which means the test
 * checks the parser against the node rather than against a second parser written
 * for the test: txids, the outpoints each transaction spends, and the value and
 * script of each output all have to match.
 *
 * The txid is the interesting one. It is recomputed from the transaction's own
 * bytes without the witness, so a parser that includes the witness, or that
 * trips over the segwit marker, produces a completely different hash on the very
 * first transaction - which is exactly what a wallet would see as "that
 * transaction does not exist".
 */
class ElectrumBlockTest {

    @Test
    fun `the block parses into the transactions Core reports`() {
        val txs = ElectrumBlock.transactions(ElectrumBlockFixture.RAW_BLOCK)
        assertNotNull(txs)
        assertEquals(ElectrumBlockFixture.TXIDS, txs!!.map { it.txid })
    }

    @Test
    fun `each transaction spends the outpoints Core reports`() {
        val txs = ElectrumBlock.transactions(ElectrumBlockFixture.RAW_BLOCK)!!
        for ((position, tx) in txs.withIndex()) {
            val (expectedInputs, coinbase) = ElectrumBlockFixture.INPUTS[position]
            assertEquals("tx $position", coinbase, tx.isCoinbase)
            val actual = tx.inputs.filterNot { it.coinbase }.map { it.txid to it.vout }
            assertEquals("tx $position inputs", expectedInputs, actual)
        }
    }

    @Test
    fun `each transaction creates the outputs Core reports`() {
        val txs = ElectrumBlock.transactions(ElectrumBlockFixture.RAW_BLOCK)!!
        for ((position, tx) in txs.withIndex()) {
            val expected = ElectrumBlockFixture.OUTPUTS[position]
            assertEquals("tx $position output count", expected.size, tx.outputs.size)
            for ((index, output) in tx.outputs.withIndex()) {
                val (number, value, script) = expected[index]
                assertEquals("tx $position output $index index", number, output.vout)
                assertEquals("tx $position output $index value", value, output.valueSat)
                assertEquals("tx $position output $index script", script, output.scriptHex)
            }
        }
    }

    @Test
    fun `a coinbase transaction has no spendable input`() {
        val txs = ElectrumBlock.transactions(ElectrumBlockFixture.RAW_BLOCK)!!
        assertTrue(txs.first().isCoinbase)
        assertTrue(txs.first().inputs.all { it.coinbase })
        assertTrue(txs.drop(1).none { it.isCoinbase })
    }

    @Test
    fun `a standalone transaction has the txid Core reports`() {
        val tx = ElectrumBlock.transaction(ElectrumBlockFixture.MEMPOOL_TX_HEX)
        assertNotNull(tx)
        assertEquals(ElectrumBlockFixture.MEMPOOL_TXID, tx!!.txid)
        assertEquals(
            ElectrumBlockFixture.MEMPOOL_INPUTS,
            tx.inputs.map { it.txid to it.vout }
        )
        assertEquals(ElectrumBlockFixture.MEMPOOL_OUTPUTS, tx.outputs.map { Triple(it.vout, it.valueSat, it.scriptHex) })
    }

    @Test
    fun `truncated or non-hex input is refused instead of throwing`() {
        assertNull(ElectrumBlock.transactions(""))
        assertNull(ElectrumBlock.transactions("00"))
        assertNull(ElectrumBlock.transactions(ElectrumBlockFixture.RAW_BLOCK.dropLast(20)))
        assertNull(ElectrumBlock.transactions("zz" + ElectrumBlockFixture.RAW_BLOCK.drop(2)))
        assertNull(ElectrumBlock.transaction("0100000001"))
    }
}
