package com.corejbh.pocketcore.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The peer list's flags, checked as a mapping rather than as pixels.
 *
 * The drawing lives in [PeerFlag]; what a test can hold is that a country the
 * table can report lands on a real flag and everything else lands on the letters,
 * so no peer is ever shown a flag that belongs to somebody else.
 */
class PeerFlagsTest {

    @Test
    fun everyDrawnCountryMapsToItsOwnFlag() {
        val codes = listOf(
            "KR", "US", "JP", "DE", "GB", "CH", "TW", "HR", "NO", "FR", "NL", "CA",
            "SG", "AU", "FI", "SE", "CN", "RU", "IN", "BR", "PL", "IT", "ES", "VN"
        )
        val styles = codes.map { flagStyle(it) }
        assertTrue("a listed country fell through: $styles", styles.none { it == FlagStyle.UNKNOWN })
        assertEquals("two countries share a drawing", codes.size, styles.toSet().size)
    }

    @Test
    fun theCodeIsReadTheWayTheTableWritesIt() {
        assertEquals(FlagStyle.KR, flagStyle("kr"))
        assertEquals(FlagStyle.KR, flagStyle(" KR "))
        assertEquals(FlagStyle.US, flagStyle("us"))
    }

    @Test
    fun aCountryWeCannotDrawGetsItsLettersInstead() {
        assertEquals(FlagStyle.UNKNOWN, flagStyle(null))
        assertEquals(FlagStyle.UNKNOWN, flagStyle(""))
        assertEquals(FlagStyle.UNKNOWN, flagStyle("ZZ"))
        assertEquals(FlagStyle.UNKNOWN, flagStyle("K"))
    }

    @Test
    fun everyStyleExceptUnknownIsReachable() {
        val codes = listOf(
            "KR", "US", "JP", "DE", "GB", "CH", "TW", "HR", "NO", "FR", "NL", "CA",
            "SG", "AU", "FI", "SE", "CN", "RU", "IN", "BR", "PL", "IT", "ES", "VN"
        )
        val drawn = FlagStyle.entries.filter { it != FlagStyle.UNKNOWN }
        assertEquals(drawn.size, codes.size)
        assertEquals(drawn.toSet(), codes.map { flagStyle(it) }.toSet())
    }
}
