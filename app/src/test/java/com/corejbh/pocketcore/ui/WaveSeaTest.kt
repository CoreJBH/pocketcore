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

    // --- The open-water surface (versionCode 32) ---------------------------

    @Test
    fun aStillSurfaceIsOneHeightAcrossTheCard() {
        // With no amplitude the wave is the base line, wherever it is sampled:
        // what a stopped node draws.
        val base = 30f
        for (step in 0..20) {
            val y = seaSurfaceY(step * 10f, 200f, base, 0f, phase = 1.3f)
            assertEquals(base, y, 1e-3f)
        }
    }

    @Test
    fun theSurfaceNeverLeavesItsBand() {
        // The three waves are weighted to sum to one, so no phase and no point
        // can put the water above the crest top or below the base line.
        val base = 40f
        val amplitude = 12f
        for (phase in listOf(0f, 0.7f, 2.1f, 4.9f, 9.3f)) {
            for (step in 0..40) {
                val y = seaSurfaceY(step * 5f, 200f, base, amplitude, phase)
                assertTrue("y=$y left the band", y <= base + amplitude + 1e-3f)
                assertTrue("y=$y left the band", y >= base - amplitude - 1e-3f)
            }
        }
    }

    @Test
    fun thePhaseMovesTheWater() {
        // Advancing the phase changes the shape: that is the motion, and it is
        // the only thing time does to the surface.
        val atRest = (0..10).map { seaSurfaceY(it * 20f, 200f, 40f, 10f, 0f) }
        val later = (0..10).map { seaSurfaceY(it * 20f, 200f, 40f, 10f, 0.9f) }
        assertTrue("the surface did not move", atRest != later)
        // And the two ends are still the ends of one continuous curve.
        val left = seaSurfaceY(0f, 200f, 40f, 10f, 1.1f)
        val right = seaSurfaceY(200f, 200f, 40f, 10f, 1.1f)
        assertTrue(left.isFinite() && right.isFinite())
    }

    @Test
    fun anIdleWindowHasNoEnergy() {
        assertEquals(0f, seaEnergy(List(30) { 0.0 }, 0.0), 1e-6f)
        assertEquals(0f, seaEnergy(emptyList(), 64_000.0), 1e-6f)
    }

    @Test
    fun oneBusySecondLiftsTheSurfaceMostOfTheWay() {
        // Twelve quiet seconds then one at the window's peak: the EMA's attack
        // takes the surface to about 0.55 of the top, which is a swell that
        // arrives at once - not a full window's energy.
        val burst = seaEnergy(List(12) { 0.0 } + 64_000.0, 64_000.0)
        assertTrue("energy=$burst", burst > 0.4f)
        assertTrue("energy=$burst", burst < 0.8f)
    }

    @Test
    fun trafficHeldAtThePeakFillsTheRange() {
        // Five seconds at the window's peak settle the EMA at the top.
        val sustained = seaEnergy(List(5) { 64_000.0 }, 64_000.0)
        assertTrue("energy=$sustained", sustained > 0.9f)
        assertTrue("energy=$sustained", sustained <= 1f)
    }

    @Test
    fun energyIsAShareOfTheWindowNotAnAbsoluteRate() {
        // The same shape at a tenth of the rate is the same energy: the surface
        // says "more than usual", never "this many bytes".
        val slow = List(12) { 0.0 } + 6_400.0
        val fast = List(12) { 0.0 } + 64_000.0
        assertEquals(seaEnergy(fast, 64_000.0), seaEnergy(slow, 6_400.0), 1e-4f)
    }

    @Test
    fun aRunningNodeBreathesEvenWithNoTraffic() {
        // 3-5% of the water band, per the design: motion, not a measurement.
        val breath = seaAmplitude(running = true, energy = 0f, impulse = 0f)
        assertTrue("breath=$breath", breath >= 0.03f)
        assertTrue("breath=$breath", breath <= 0.05f)
    }

    @Test
    fun trafficAndBlocksOnlyEverRaiseTheSurface() {
        val idle = seaAmplitude(true, 0f, 0f)
        val busy = seaAmplitude(true, 1f, 0f)
        val block = seaAmplitude(true, 1f, 1f)
        assertTrue(busy > idle)
        assertTrue(block > busy)
        assertTrue("the surface left its band", block <= 0.42f)
    }

    @Test
    fun aStoppedNodeKeepsStillWaterWhateverTrafficIsLeftInTheWindow() {
        val still = seaAmplitude(running = false, energy = 0f, impulse = 0f)
        assertEquals(still, seaAmplitude(false, 1f, 1f), 1e-6f)
        assertTrue("still=$still", still < seaAmplitude(true, 0f, 0f))
    }
}
