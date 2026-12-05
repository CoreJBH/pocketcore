package com.corejbh.pocketcore.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ln

/**
 * The live pulse card's water, checked as arithmetic rather than as pixels.
 *
 * The sea draws the node's measured byte rates; [waveSamples] is the only place
 * those rates are reshaped before they are drawn, so what it does to a burst, to
 * a quiet second and to an idle minute is what the card is claiming about the
 * node. If this file is wrong the card is decoration.
 */
class WaveSeaTest {

    @Test
    fun anIdleWindowStaysFlatAtZero() {
        val shape = waveSamples(List(30) { 0.0 })
        assertEquals(30, shape.size)
        shape.forEach { assertEquals(0.0, it, 1e-9) }
    }

    @Test
    fun aBurstRisesFasterThanItFalls() {
        // Twelve quiet seconds, one second of 64 KB/s, then twelve quiet ones.
        val values = List(12) { 0.0 } + 64_000.0 + List(12) { 0.0 }
        val shape = waveSamples(values)
        val burstAt = 12
        val rise = shape[burstAt] - shape[burstAt - 1]
        val fall = shape[burstAt] - shape[burstAt + 1]
        assertTrue("the surface did not rise: $rise", rise > 0.0)
        assertTrue("the fall ($fall) is not slower than the rise ($rise)", fall < rise * 0.6)
        // And it keeps falling for a while instead of snapping back in one step.
        assertTrue(shape[burstAt + 1] > shape[burstAt + 2])
    }

    @Test
    fun compressionKeepsASmallReadingVisibleBesideABigOne() {
        // One second of 2 MB/s and one second of 40 KB/s: without compression the
        // smaller second is a twentieth of the axis and disappears into the floor.
        val big = compressRate(2_000_000.0)
        val small = compressRate(40_000.0)
        assertEquals(ln(1.0 + 2_000_000.0), big, 1e-9)
        assertTrue("small reading collapsed: $small of $big", small / big > 0.4)
    }

    @Test
    fun theAxisTopIsInTheSameSpaceAsTheSamples() {
        val top = waveScale(64_000.0)
        assertEquals(compressRate(64_000.0), top, 1e-9)
        // The floor of the graph still gives a usable axis.
        assertTrue(waveScale(0.0) > 0.0)
    }

    @Test
    fun anEmptyWindowStaysEmpty() {
        assertTrue(waveSamples(emptyList()).isEmpty())
    }

    @Test
    fun negativeOrBrokenRatesNeverDrawBelowTheFloor() {
        val shape = waveSamples(listOf(-5.0, 0.0, 10.0))
        assertEquals(0.0, shape.first(), 1e-9)
        assertTrue(shape.all { it.isFinite() && it >= 0.0 })
    }
}
