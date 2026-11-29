package com.corejbh.pocketcore.ui

import com.corejbh.pocketcore.core.PulseEngine
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** One point of the sparkline, in pixels. */
internal data class CurvePoint(val x: Float, val y: Float)

/**
 * One cubic Bézier of the sparkline: from [start], pulled through [control1] and
 * [control2], to [end].
 *
 * Neighbouring segments meet at a shared point with a shared tangent, which is
 * what a sample looks like on a drawn line: a change of direction, not a corner.
 */
internal data class CurveSegment(
    val start: CurvePoint,
    val control1: CurvePoint,
    val control2: CurvePoint,
    val end: CurvePoint
)

/** The sparkline at one frame, left to right. */
internal data class PulseCurveShape(val segments: List<CurveSegment>) {
    val start: CurvePoint get() = segments.first().start
    val end: CurvePoint get() = segments.last().end
}

/**
 * Everything [pulseCurveShape] needs to place the curve for one frame.
 *
 * [elapsedMillis] is the time since the newest sample was taken and
 * [intervalMillis] the measured distance between two samples. Together they give
 * the curve's position between two samples: at 60 frames a second the line moves
 * a fraction of a pixel per frame instead of a whole step once a second, which
 * is the difference between a pulse and a slideshow.
 *
 * [scale] is the top of the vertical axis (the window's own peak), so the curve
 * shows shape and never claims an absolute rate the card did not read.
 */
internal data class PulseFrame(
    val values: List<Double>,
    val scale: Double,
    val elapsedMillis: Float,
    val intervalMillis: Float,
    val width: Float,
    val height: Float,
    val topPadding: Float = 0f,
    val windowSeconds: Int = PulseEngine.DEFAULT_WINDOW_SECONDS
)

/**
 * Places the curve for one frame.
 *
 * **The slide.** Sample `k` is drawn at the x its age deserves:
 * `width - (age + progress) * step`, where `progress` is how far into the current
 * second the clock is. Every frame moves the whole line left by that frame's
 * worth of a step, so it flows; the newest sample enters at the right edge and
 * drifts left as it ages, and a sample that leaves the window leaves at the left
 * edge instead of vanishing in the middle of the card.
 *
 * **The shape.** Between two samples the line is a monotone cubic
 * (Fritsch-Carlson): it passes through every measured point, keeps one tangent
 * across each of them, and never rises above or falls below the two values it
 * joins. That rounds the corners without inventing a peak the node did not have -
 * which is the whole difference between a smoothed curve and a prettier lie.
 *
 * **The newest sample.** It rises from the previous sample's height over the
 * first [RAMP_SHARE] of its life, so a sample twice as tall as the one before it
 * draws as a slope rather than a wall, and a sample that arrives while the
 * previous point is still sliding does not tear the right edge of the line.
 *
 * Returns null when there is nothing to draw (fewer than two samples, or no
 * area): the card then shows its baseline only.
 */
internal fun pulseCurveShape(frame: PulseFrame): PulseCurveShape? {
    val values = frame.values
    if (values.size < 2) return null
    if (frame.width <= 0f || frame.height <= 0f) return null
    val scale = if (frame.scale.isFinite() && frame.scale > 0.0) frame.scale else 1.0
    val usable = (frame.height - frame.topPadding).coerceAtLeast(1f)
    val measured = frame.intervalMillis
    val interval = if (measured.isFinite() && measured >= MIN_INTERVAL_MILLIS) {
        measured
    } else {
        DEFAULT_INTERVAL_MILLIS
    }
    val progress = (frame.elapsedMillis / interval).coerceIn(0f, 1f)
    val stepX = frame.width / max(frame.windowSeconds - 1, 1).toFloat()

    fun yOf(value: Double): Float {
        val share = (value.coerceIn(0.0, scale) / scale).toFloat()
        return frame.height - share * usable
    }

    // The newest point starts at the previous sample's height and takes its own
    // over the ramp; every older point is where its value puts it.
    val last = values.lastIndex
    val rampMillis = min(RAMP_MILLIS, interval * RAMP_SHARE)
    val ramp = smoothStep((frame.elapsedMillis / rampMillis).coerceIn(0f, 1f))
    val previousY = yOf(values[last - 1])
    val newestY = previousY + (yOf(values[last]) - previousY) * ramp

    // Newest first while collecting, so the loop stops as soon as it walks off
    // the left edge; one step of margin keeps the tangent at the edge honest.
    val points = ArrayList<CurvePoint>(values.size + 1)
    for (index in last downTo 0) {
        val x = frame.width - (last - index + progress) * stepX
        if (x < -2f * stepX) break
        points.add(CurvePoint(x, if (index == last) newestY else yOf(values[index])))
    }
    points.reverse()
    if (points.size < 2) return null

    val count = points.size
    // Slopes are per pixel, not per sample: the newest gap is only as wide as the
    // time since that sample arrived, so a slope taken over it has to be
    // normalized before it can be used as a tangent.
    val slope = FloatArray(count - 1) {
        val from = points[it]
        val to = points[it + 1]
        val span = to.x - from.x
        if (span > 0f) (to.y - from.y) / span else 0f
    }
    val tangent = FloatArray(count)
    tangent[0] = slope[0]
    tangent[count - 1] = slope[count - 2]
    for (index in 1 until count - 1) tangent[index] = (slope[index - 1] + slope[index]) / 2f
    // Fritsch-Carlson: a tangent that is too steep for the interval it spans is
    // pulled back until the cubic cannot overshoot the two points it joins.
    for (index in 0 until count - 1) {
        val delta = slope[index]
        if (delta == 0f) {
            tangent[index] = 0f
            tangent[index + 1] = 0f
        } else {
            val a = tangent[index] / delta
            val b = tangent[index + 1] / delta
            val sum = a * a + b * b
            if (sum > 9f) {
                val pulled = 3f / sqrt(sum)
                tangent[index] = pulled * a * delta
                tangent[index + 1] = pulled * b * delta
            }
        }
    }

    val segments = ArrayList<CurveSegment>(count)
    for (index in 0 until count - 1) {
        val from = points[index]
        val to = points[index + 1]
        val third = (to.x - from.x) / 3f
        segments.add(
            CurveSegment(
                start = from,
                control1 = CurvePoint(from.x + third, from.y + tangent[index] * third),
                control2 = CurvePoint(to.x - third, to.y - tangent[index + 1] * third),
                end = to
            )
        )
    }

    // The newest sample is a moment old, not at the edge yet: carry the line to
    // the edge at its height, easing the slope out, so the card is filled to the
    // right side between two samples. The tail is always there, even when the
    // sample has just arrived and the segment has no length, which keeps one
    // rule for reading the shape: it starts at the oldest sample on screen and
    // ends at the right edge. Its one control point is held inside the card: the
    // line's slope at its tip comes from a single neighbour, and a rising tip at
    // the floor would otherwise point the curve under the baseline.
    val newest = points[count - 1]
    val third = (frame.width - newest.x) / 3f
    val tipY = (newest.y + tangent[count - 1] * third).coerceIn(frame.topPadding, frame.height)
    segments.add(
        CurveSegment(
            start = newest,
            control1 = CurvePoint(newest.x + third, tipY),
            control2 = CurvePoint(frame.width, newest.y),
            end = CurvePoint(frame.width, newest.y)
        )
    )
    return PulseCurveShape(segments)
}

/** 0 at 0, 1 at 1, with no slope at either end. */
private fun smoothStep(t: Float): Float = t * t * (3f - 2f * t)

/** How long a new sample takes to rise into its own height, at most. */
private const val RAMP_MILLIS = 420f

/** The ramp is at most this share of a sample interval, so it always settles. */
private const val RAMP_SHARE = 0.45f

/** A sample interval below this is not a cadence, it is a glitch. */
internal const val MIN_INTERVAL_MILLIS = 300f

/** The sampler's nominal cadence, used until one interval has been measured. */
internal const val DEFAULT_INTERVAL_MILLIS = 1_000f
