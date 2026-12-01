package com.corejbh.pocketcore.electrum

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Merkle proofs against a real block.
 *
 * Every branch the test asks for is rebuilt into a root and compared with the
 * merkle root in that block's header - the value the node put in the block, not
 * one computed here. A branch is a chain of double-SHA256 pairs where the order
 * of the two halves depends on the bit of the index at that level, and the hash
 * bytes sit reversed relative to the hex every RPC prints; both mistakes are
 * invisible except to exactly this comparison.
 */
class ElectrumMerkleTest {

    @Test
    fun `every branch rebuilds the block's merkle root`() {
        for (index in ElectrumBlockFixture.TXIDS.indices) {
            val proof = ElectrumMerkle.proof(ElectrumBlockFixture.TXIDS, index)
            val rebuilt = ElectrumMerkle.root(ElectrumBlockFixture.TXIDS[index], index, proof!!.branch)
            assertEquals("tx $index", ElectrumBlockFixture.MERKLE_ROOT, rebuilt)
        }
    }

    @Test
    fun `the branch matches the one computed for the fixture`() {
        for (index in ElectrumBlockFixture.TXIDS.indices) {
            val proof = ElectrumMerkle.proof(ElectrumBlockFixture.TXIDS, index)!!
            assertEquals("tx $index", ElectrumBlockFixture.MERKLE_BRANCHES[index], proof.branch)
            assertEquals(ElectrumBlockFixture.MERKLE_ROOT, proof.root)
            assertEquals(index, proof.index)
        }
    }

    @Test
    fun `a single transaction block has an empty branch and the txid as root`() {
        val single = listOf(ElectrumBlockFixture.TXIDS.first())
        val proof = ElectrumMerkle.proof(single, 0)!!
        assertTrue(proof.branch.isEmpty())
        assertEquals(single.first(), proof.root)
    }

    @Test
    fun `an index outside the block is refused`() {
        assertNull(ElectrumMerkle.proof(ElectrumBlockFixture.TXIDS, -1))
        assertNull(ElectrumMerkle.proof(ElectrumBlockFixture.TXIDS, ElectrumBlockFixture.TXIDS.size))
        assertNull(ElectrumMerkle.proof(emptyList(), 0))
    }

    @Test
    fun `a proof for the wrong transaction does not rebuild the root`() {
        // The first txid with the second transaction's branch.
        val wrong = ElectrumMerkle.root(
            ElectrumBlockFixture.TXIDS[1],
            0,
            ElectrumBlockFixture.MERKLE_BRANCHES[0]
        )
        assertTrue(wrong != ElectrumBlockFixture.MERKLE_ROOT)
    }
}
