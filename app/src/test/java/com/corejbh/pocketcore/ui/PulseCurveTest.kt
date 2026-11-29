package com.corejbh.pocketcore.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sparkline's geometry, checked as geometry: where a sample lands, how the
 * line moves between two samples, and what a spike looks like once it is drawn.
 *
 * The motion is the point of this file. A curve that is merely smooth in one
 * frame can still jump between two of them, so the checks here are about the
 * step from one frame to the next, not about one pretty shape.
 */
class PulseCurveTest {

    private val width = 1_000f
    private val height = 120f

    private fun frame(
        values: List<Double>,
        scale: Double = values.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0,
        elapsedMillis: Float = 1_000f,
        intervalMillis: Float = 1_000f,
        width: Float = this.width,
        height: Float = this.height,
        topPadding: Float = 0f
    ) = PulseFrame(
        values = values,
        scale = scale,
        elapsedMillis = elapsedMillis,
        intervalMillis = intervalMillis,
        width = width,
        height = height,
        topPadding = topPadding
    )

    /** The x of every sample on screen; the tail segment starts at the newest. */
    private fun PulseCurveShape.sampleXs(): List<Float> = segments.map { it.start.x }

    /** The height of the line at the right edge: the newest sample's height. */
    private fun PulseCurveShape.edgeY(): Float = yAtX(this, width)

    private fun oneStep(): Float = width / 59f

    @Test
    fun everySampleIsDrawnWhereItsValueSays() {
        // A 120 px box, 0..40 B/s axis: every sample is 30 px from the one below.
        val shape = pulseCurveShape(frame(listOf(0.0, 10.0, 20.0, 30.0, 40.0), scale = 40.0))!!
        val step = oneStep()
        val xs = shape.sampleXs()
        assertEquals("the oldest sample", width - 5 * step, xs.first(), 0.01f)
        assertEquals("the newest sample", width - step, xs.last(), 0.01f)
        assertEquals(60f, yAtX(shape, width - 3 * step), 0.2f)
        assertEquals(30f, yAtX(shape, width - 2 * step), 0.2f)
        assertEquals(0f, yAtX(shape, width - step), 0.2f)
    }

    @Test
    fun theLineSlidesAThirdOfAPixelEveryFrameInsteadOfAWholeStepASecond() {
        val values = List(60) { 40.0 + 10.0 * (it % 7) }
        val step = oneStep()
        val positions = ArrayList<Float>()
        var elapsed = 0f
        while (elapsed <= 999f) {
            val shape = pulseCurveShape(frame(values, elapsedMillis = elapsed))!!
            positions.add(shape.sampleXs().last())
            elapsed += 1_000f / 60f
        }
        // Leftward, every frame, by about 1/60 of a sample step (0.28 px here).
        positions.zipWithNext().forEach { (before, after) ->
            val moved = before - after
            assertTrue("moved $moved px between two frames", moved > 0.15f)
            assertTrue("moved $moved px between two frames", moved < 0.45f)
        }
        // A second of frames is one sample step: no drift and no stutter.
        assertEquals(step, positions.first() - positions.last(), 0.5f)
        assertEquals(width, positions.first(), 0.01f)
    }

    @Test
    fun aNewSampleDoesNotTearTheRightEdge() {
        // The same instant seen twice: a hair before the sample arrives, and a
        // hair after. The line has to be in the same place both times.
        val before = pulseCurveShape(
            frame(listOf(10.0, 20.0, 30.0, 40.0, 50.0, 60.0), scale = 70.0, elapsedMillis = 999.9f)
        )!!
        val after = pulseCurveShape(
            frame(listOf(20.0, 30.0, 40.0, 50.0, 60.0, 70.0), scale = 70.0, elapsedMillis = 0f)
        )!!
        val step = oneStep()
        assertEquals(yAtX(before, width - step), yAtX(after, width - step), 0.5f)
        assertEquals(yAtX(before, width - 2 * step), yAtX(after, width - 2 * step), 0.5f)
        assertEquals(yAtX(before, width - 3 * step), yAtX(after, width - 3 * step), 0.5f)
    }

    @Test
    fun theNewestSampleRisesIntoPlaceInsteadOfJumping() {
        val values = listOf(1_000.0, 1_000.0, 1_000.0, 9_000.0)
        var previous = Float.MAX_VALUE
        var elapsed = 0f
        while (elapsed <= 600f) {
            val shape = pulseCurveShape(frame(values, scale = 9_000.0, elapsedMillis = elapsed))!!
            val newestY = shape.edgeY()
            assertTrue("y went back down: $newestY after $previous", newestY <= previous + 0.01f)
            previous = newestY
            elapsed += 1_000f / 60f
        }
        // At the moment it arrives it is the previous sample's height; it has its
        // own height well before the next sample is due.
        val arriving = pulseCurveShape(frame(values, scale = 9_000.0, elapsedMillis = 0f))!!
        assertEquals(height - 1_000f / 9_000f * height, arriving.edgeY(), 0.5f)
        val settled = pulseCurveShape(frame(values, scale = 9_000.0, elapsedMillis = 500f))!!
        assertEquals(0f, settled.edgeY(), 0.5f)
    }

    @Test
    fun aSpikeIsRoundedWithoutInventingAPeak() {
        val values = listOf(0.0, 0.0, 0.0, 10.0, 0.0, 0.0, 0.0, 0.0)
        val shape = pulseCurveShape(frame(values, scale = 10.0))!!
        shape.segments.forEach { segment ->
            val low = minOf(segment.start.y, segment.end.y)
            val high = maxOf(segment.start.y, segment.end.y)
            var t = 0f
            while (t <= 1f) {
                val y = segment.yAt(t)
                // A quarter of a pixel of slack for float maths. The point is that
                // the overshoot is not a visible share of the axis, which is what
                // an unclamped spline would have drawn on this spike.
                assertTrue("y $y outside $low..$high", y >= low - 0.25f && y <= high + 0.25f)
                t += 0.02f
            }
        }
    }

    @Test
    fun theLineHasOneTangentAcrossEverySample() {
        val values = listOf(4.0, 9.0, 2.0, 8.0, 5.0, 5.0, 1.0)
        val shape = pulseCurveShape(frame(values, scale = 9.0))!!
        // Every pair of measured segments: the newest sample also ends in the tail
        // that carries the line to the right edge, and that tip is allowed to
        // flatten so it can never point under the baseline.
        shape.segments.dropLast(1).zipWithNext().forEach { (first, second) ->
            val incoming = (first.end.y - first.control2.y) / (first.end.x - first.control2.x)
            val outgoing = (second.control1.y - second.start.y) / (second.control1.x - second.start.x)
            assertEquals("corner at x=${first.end.x}", incoming, outgoing, 1e-3f)
        }
    }

    @Test
    fun anIdleNodeDrawsAFlatLineAtTheBottom() {
        val shape = pulseCurveShape(frame(List(30) { 0.0 }, scale = 1_024.0))!!
        shape.segments.forEach { segment ->
            assertEquals(height, segment.start.y, 0.001f)
            assertEquals(height, segment.end.y, 0.001f)
        }
    }

    @Test
    fun theWindowIsAFixedWidthWhateverTheSampleCount() {
        // Five seconds in, the line covers the right five steps - it does not
        // stretch five samples over the whole card and shrink as they arrive.
        val shape = pulseCurveShape(frame(listOf(1.0, 2.0, 3.0, 4.0, 5.0), scale = 5.0))!!
        val xs = shape.sampleXs()
        xs.zipWithNext().forEach { (before, after) -> assertEquals(oneStep(), after - before, 0.01f) }
        assertEquals(width - 5 * oneStep(), xs.first(), 0.01f)
        assertEquals(width, shape.end.x, 0.01f)
    }

    @Test
    fun aStalledSamplerKeepsTheLastFrameInsteadOfDrifting() {
        val values = listOf(1.0, 5.0, 2.0, 7.0, 3.0)
        val oneSecond = pulseCurveShape(frame(values, scale = 7.0, elapsedMillis = 1_000f))!!
        val fourSeconds = pulseCurveShape(frame(values, scale = 7.0, elapsedMillis = 4_000f))!!
        assertEquals(oneSecond.sampleXs(), fourSeconds.sampleXs())
        assertEquals(
            oneSecond.segments.zipWithNext().map { it.second.yAt(0.5f) },
            fourSeconds.segments.zipWithNext().map { it.second.yAt(0.5f) }
        )
    }

    @Test
    fun aMeasuredCadenceChangesTheSpeedNotTheShape() {
        // A sampler that takes 1.2 s per pass still slides one step per 1.2 s:
        // the same half-way position, reached later.
        val values = List(20) { 10.0 + it }
        val fast = pulseCurveShape(frame(values, elapsedMillis = 500f, intervalMillis = 1_000f))!!
        val slow = pulseCurveShape(frame(values, elapsedMillis = 600f, intervalMillis = 1_200f))!!
        assertEquals(fast.sampleXs().last(), slow.sampleXs().last(), 0.01f)
    }

    @Test
    fun everythingStaysInsideTheBox() {
        val values = listOf(0.0, 900_000.0, 0.0, 3.0, 250_000.0, 0.0)
        val shape = pulseCurveShape(
            frame(values, scale = 900_000.0, topPadding = 4f, elapsedMillis = 400f)
        )!!
        shape.segments.forEach { segment ->
            listOf(segment.start, segment.control1, segment.control2, segment.end).forEach { point ->
                assertTrue("y=${point.y}", point.y >= 4f - 0.25f && point.y <= height + 0.25f)
                assertTrue("x=${point.x}", point.x.isFinite() && point.y.isFinite())
            }
        }
    }

    @Test
    fun oneSampleAndAnEmptyBoxDrawNothing() {
        assertNull(pulseCurveShape(frame(listOf(1.0))))
        assertNull(pulseCurveShape(frame(emptyList())))
        assertNull(pulseCurveShape(frame(listOf(1.0, 2.0), width = 0f)))
        assertNull(pulseCurveShape(frame(listOf(1.0, 2.0), height = 0f)))
    }

    @Test
    fun aBrokenScaleDoesNotBecomeNaN() {
        val shape = pulseCurveShape(
            frame(listOf(1.0, 2.0, 3.0), scale = Double.NaN, elapsedMillis = 400f)
        )
        assertNotNull(shape)
        shape!!.segments.forEach { segment ->
            assertTrue(segment.end.y.isFinite())
            assertTrue(segment.control1.y.isFinite())
        }
    }

    /** The curve's y at [x], by bisection along the one segment that covers it. */
    private fun yAtX(shape: PulseCurveShape, x: Float): Float {
        val segment = shape.segments.first { x >= it.start.x - 0.01f && x <= it.end.x + 0.01f }
        var low = 0f
        var high = 1f
        repeat(30) {
            val middle = (low + high) / 2f
            if (segment.xAt(middle) < x) low = middle else high = middle
        }
        return segment.yAt((low + high) / 2f)
    }

    private fun CurveSegment.xAt(t: Float): Float =
        cubic(start.x, control1.x, control2.x, end.x, t)

    private fun CurveSegment.yAt(t: Float): Float =
        cubic(start.y, control1.y, control2.y, end.y, t)

    private fun cubic(from: Float, c1: Float, c2: Float, to: Float, t: Float): Float {
        val inverse = 1f - t
        return inverse * inverse * inverse * from +
            3f * inverse * inverse * t * c1 +
            3f * inverse * t * t * c2 +
            t * t * t * to
    }
}
