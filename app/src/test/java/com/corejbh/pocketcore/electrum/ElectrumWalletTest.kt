package com.corejbh.pocketcore.electrum

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The wallet list: what is stored, what a changed branch looks like, what the card shows. */
class ElectrumWalletTest {

    private val xpub =
        "xpub6CUGRUonZSQ4TWtTMmzXdrXDtypWKiKrhko4egpiMZbpiaQL2jkwSB1icqYh2cfDfVxdx4df189oLKnC5fSwqPfgyP3hooxujYzAu3fDVmz"

    @Test
    fun `the change branch swaps only the branch index`() {
        val descriptor = "wpkh($xpub/0/*)#abcdefgh"
        assertEquals("wpkh($xpub/1/*)", ElectrumWallets.changeBranch(descriptor))
    }

    @Test
    fun `a descriptor that is not a wildcard receive branch has no change branch`() {
        assertNull(ElectrumWallets.changeBranch("wpkh($xpub/1/*)#abcdefgh"))
        assertNull(ElectrumWallets.changeBranch("wpkh($xpub/0/5)#abcdefgh"))
        assertNull(ElectrumWallets.changeBranch("addr(bc1qexample)"))
        assertNull(ElectrumWallets.changeBranch("wpkh($xpub/<0;1>/*)#abcdefgh"))
    }

    @Test
    fun `a change branch never carries the receive branch's checksum`() {
        val change = ElectrumWallets.changeBranch("sh(wpkh($xpub/0/*))#12345678")!!
        assertFalse(change.contains('#'))
        assertEquals("sh(wpkh($xpub/1/*))", change)
    }

    @Test
    fun `the wallet list survives a round trip through storage`() {
        val wallets = listOf(
            ElectrumWallet(
                id = "a",
                label = "wpkh ...abc (0)",
                input = "wpkh($xpub/0/*)",
                network = "MAINNET",
                descriptors = listOf("wpkh($xpub/0/*)#11111111", "wpkh($xpub/1/*)#22222222"),
                addedAt = 1_700_000_000_000L
            ),
            ElectrumWallet(
                id = "b",
                label = "wallet b",
                input = xpub,
                network = "SIGNET",
                descriptors = emptyList(),
                addedAt = 0L
            )
        )
        val decoded = ElectrumWallets.decode(ElectrumWallets.encode(wallets))
        assertEquals(wallets, decoded)
    }

    @Test
    fun `a stored list that cannot be read is empty rather than fatal`() {
        assertEquals(emptyList<ElectrumWallet>(), ElectrumWallets.decode(null))
        assertEquals(emptyList<ElectrumWallet>(), ElectrumWallets.decode(""))
        assertEquals(emptyList<ElectrumWallet>(), ElectrumWallets.decode("not json"))
        assertEquals(emptyList<ElectrumWallet>(), ElectrumWallets.decode("[{\"label\":\"no id\"}]"))
    }

    @Test
    fun `a wallet is only ready once the node has read its descriptor`() {
        val pending = ElectrumWallet("id", "label", xpub, "MAINNET", emptyList(), 0L)
        assertFalse(pending.ready)
        assertEquals("waiting for the node", pending.shortForm())
        assertTrue(pending.copy(descriptors = listOf("wpkh($xpub/0/*)#11111111")).ready)
    }

    @Test
    fun `the short form names the script type and the branch`() {
        assertEquals("wpkh ...Au3fDVmz (0)", ElectrumWallets.shortForm("wpkh($xpub/0/*)#11111111"))
        assertEquals("sh ...Au3fDVmz (0/1)", ElectrumWallets.shortForm("sh(wpkh($xpub/<0;1>/*))#11111111"))
        assertEquals("tr ...Au3fDVmz (1)", ElectrumWallets.shortForm("tr($xpub/1/*)#11111111"))
    }

    @Test
    fun `the default label is derived from the key when the user gives none`() {
        val label = ElectrumWallets.defaultLabel(xpub, listOf("wpkh($xpub/0/*)#11111111"))
        assertTrue(label.startsWith("wpkh"))
        // A wallet the node has not read yet still gets a distinguishable label.
        val pending = ElectrumWallets.defaultLabel(xpub, emptyList())
        assertEquals("Wallet 3fDVmz", pending)
    }
}
