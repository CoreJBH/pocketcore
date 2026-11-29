package com.corejbh.pocketcore.ui

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corejbh.pocketcore.core.LivePulse
import com.corejbh.pocketcore.core.PeerPulse
import com.corejbh.pocketcore.core.PulseDirection
import com.corejbh.pocketcore.core.PulseEngine
import com.corejbh.pocketcore.core.PulseEvent
import com.corejbh.pocketcore.core.PulseText
import kotlin.math.abs
import kotlin.math.exp

/** How long a peer's dot and numbers stay lit after the last packet. */
private const val ACTIVITY_WINDOW_MS = 1_600L

/** The pulse card draws this many lines; the engine keeps a couple more. */
private const val SHOWN_EVENTS = 4

/** How long a figure takes to travel from its old value to the new one. */
private const val RATE_TWEEN_MS = 520

/** How long a new log line takes to push the column down. */
private const val LOG_SLIDE_MS = 240

/** How long a log line takes to appear or leave. */
private const val LOG_FADE_MS = 180

/** The gap between two log lines; also the step the column moves by. */
private val LOG_LINE_GAP = 4.dp

/**
 * How long after its last sample a curve is still considered live. Past this the
 * sampler has stopped (the node stopped, or the card went to the background), and
 * the card keeps its last frame instead of redrawing sixty times a second.
 */
private const val LIVE_WINDOW_MS = 2_500L

/** A frame longer than this is a pause, not a frame: do not integrate across it. */
private const val MAX_FRAME_MS = 64f

/** The longest interval between two samples the card will follow. */
private const val MAX_INTERVAL_MS = 2_500f

/** Share of a newly measured cadence the card takes on in one step. */
private const val INTERVAL_SHARE = 0.35f

/** The time constant of the axis top catching up to a new peak. */
private const val SCALE_CHASE_MS = 260f

/**
 * `LIVE NODE PULSE`: this node's P2P traffic, one sample a second, and the
 * messages bitcoind logged for it.
 *
 * The card sits between the START / STOP buttons and the peer card because it
 * answers the question those two raise: the node is up - is it doing anything?
 * Every figure comes from the daemon (getnettotals, getpeerinfo, debug.log);
 * nothing here is a placeholder, so an idle node shows an empty log and a flat
 * line rather than an animation.
 */
@Composable
fun LivePulseCard(pulse: LivePulse, running: Boolean) {
    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Live node pulse", Modifier.weight(1f))
            Text(
                text = "P2P THROUGHPUT",
                color = PocketColors.Faint,
                fontSize = 8.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp
            )
        }
        SpacerH(10)
        // The figures ease between samples for the same reason the line slides:
        // a number that is replaced once a second reads as a counter, not as a
        // measurement of something continuous.
        val inBps by animateFloatAsState(
            targetValue = pulse.inBps.toFloat(),
            animationSpec = tween(RATE_TWEEN_MS),
            label = "pulse-in"
        )
        val outBps by animateFloatAsState(
            targetValue = pulse.outBps.toFloat(),
            animationSpec = tween(RATE_TWEEN_MS),
            label = "pulse-out"
        )
        val txPerSecond by animateFloatAsState(
            targetValue = pulse.txPerSecond.toFloat(),
            animationSpec = tween(RATE_TWEEN_MS),
            label = "pulse-tx"
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "IN",
                    color = PocketColors.Accent,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = formatRate(inBps.toDouble()),
                    color = PocketColors.Text,
                    fontSize = 10.sp,
                    fontFamily = Mono,
                    maxLines = 1
                )
                Text(
                    text = "  \u00b7  ",
                    color = PocketColors.Faint,
                    fontSize = 10.sp
                )
                Text(
                    text = "OUT",
                    color = PocketColors.Accent,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = formatRate(outBps.toDouble()),
                    color = PocketColors.Text,
                    fontSize = 10.sp,
                    fontFamily = Mono,
                    maxLines = 1
                )
            }
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "TX RATE",
                    color = PocketColors.Faint,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp
                )
                SpacerH(2)
                Text(
                    text = "${formatTxRate(txPerSecond.toDouble())} TX/s",
                    color = PocketColors.Text,
                    fontSize = 10.sp,
                    fontFamily = Mono,
                    maxLines = 1
                )
            }
        }
        SpacerH(10)
        PulseGraph(pulse)
        SpacerH(10)
        PulseLog(pulse.events.take(SHOWN_EVENTS), running)
    }
}

/**
 * The sparkline: total P2P bytes a second over the window, cyan line over a
 * gradient fill, scaled to the window's own peak.
 *
 * Drawn from [LivePulse.samples] alone, so what is on screen is the recorded
 * series and not a second, smoother estimate of it: the smoothing is in where
 * those samples sit on the card ([PulseCurve]), not in their values.
 *
 * The card is redrawn from the frame clock instead of from the sampler. The
 * sampler says what the numbers are once a second; the frame clock says where
 * the line has slid to since. The clock is read inside the draw scope, so a new
 * sample costs one recomposition and the sixty frames a second cost one draw
 * each - and while nothing is moving the card does not redraw at all.
 */
@Composable
private fun PulseGraph(pulse: LivePulse) {
    val motion = remember { PulseMotion() }
    val clock = remember { mutableLongStateOf(0L) }
    val line = remember { Path() }
    val fill = remember { Path() }
    val density = LocalDensity.current
    val topPadding = with(density) { 2.dp.toPx() }
    val stroke = remember(density) {
        Stroke(
            width = with(density) { 1.6.dp.toPx() },
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    }
    val hairline = remember(density) { with(density) { 1.dp.toPx() } }
    val fillBrush = remember {
        Brush.verticalGradient(
            colors = listOf(
                PocketColors.Accent.copy(alpha = 0.38f),
                PocketColors.AccentDeep.copy(alpha = 0.02f)
            )
        )
    }

    // One frame loop per sample: it runs while the line is moving and stops as
    // soon as it is not, so a stopped node leaves the card asking for no frames
    // at all. The next sample is a new key and starts it again.
    LaunchedEffect(pulse.updatedAt) {
        val sampleAt = pulse.updatedAt
        motion.onSample(sampleAt)
        if (sampleAt <= 0L) return@LaunchedEffect
        val target = pulse.scale.coerceAtLeast(PulseEngine.MIN_SCALE).toFloat()
        var previousFrame = 0L
        while (true) {
            var animating = false
            withFrameNanos { frameNanos ->
                val step = if (previousFrame == 0L) {
                    0f
                } else {
                    (frameNanos - previousFrame) / 1_000_000f
                }
                previousFrame = frameNanos
                val now = SystemClock.elapsedRealtime()
                val live = now - sampleAt <= LIVE_WINDOW_MS
                val settling = motion.chaseScale(target, step.coerceIn(0f, MAX_FRAME_MS))
                animating = live || settling
                if (animating) clock.longValue = now
            }
            if (!animating) return@LaunchedEffect
        }
    }

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
    ) {
        val width = size.width
        val height = size.height
        drawLine(
            color = PocketColors.Hairline,
            start = Offset(0f, height),
            end = Offset(width, height),
            strokeWidth = hairline
        )
        val now = clock.longValue
        val updatedAt = pulse.updatedAt
        val elapsed = if (now > 0L && updatedAt > 0L) {
            (now - updatedAt).coerceAtLeast(0L).toFloat()
        } else {
            0f
        }
        val shape = pulseCurveShape(
            PulseFrame(
                values = pulse.samples,
                scale = motion.scale.toDouble(),
                elapsedMillis = elapsed,
                intervalMillis = motion.intervalMillis,
                width = width,
                height = height,
                topPadding = topPadding,
                windowSeconds = pulse.windowSeconds
            )
        ) ?: return@Canvas
        line.rewind()
        line.moveTo(shape.start.x, shape.start.y)
        for (segment in shape.segments) {
            line.cubicTo(
                segment.control1.x,
                segment.control1.y,
                segment.control2.x,
                segment.control2.y,
                segment.end.x,
                segment.end.y
            )
        }
        fill.rewind()
        fill.addPath(line)
        fill.lineTo(shape.end.x, height)
        fill.lineTo(shape.start.x, height)
        fill.close()
        // The curve starts one step left of the card so its tangent is honest;
        // the clip is what makes that invisible.
        clipRect(0f, 0f, width, height) {
            drawPath(path = fill, brush = fillBrush)
            drawPath(path = line, color = PocketColors.Accent, style = stroke)
        }
    }
}

/**
 * The few values the graph has to remember between two samples: how far apart
 * the sampler really is, and where the top of the axis is.
 *
 * Neither is snapshot state. They are written and read in the frame loop and the
 * draw that follows it, and making them state would recompose the card sixty
 * times a second for two numbers nothing in the layout uses.
 */
private class PulseMotion {
    /** Distance between the last two samples, in milliseconds. */
    var intervalMillis = DEFAULT_INTERVAL_MILLIS
        private set

    /** Top of the vertical axis, which chases a new peak instead of jumping to it. */
    var scale = 0f
        private set

    private var lastSampleAt = 0L

    /** A sample arrived: follow the cadence it arrived on. */
    fun onSample(atMillis: Long) {
        if (atMillis <= 0L) {
            lastSampleAt = 0L
            return
        }
        val previous = lastSampleAt
        lastSampleAt = atMillis
        if (previous == 0L) return
        val measured = (atMillis - previous).toFloat()
        if (measured < MIN_INTERVAL_MILLIS || measured > MAX_INTERVAL_MS) return
        // The sampler is not exactly one second: every pass waits for two RPC
        // replies and then for the rest of the second. Following the measured
        // interval keeps the slide in step with the samples, so a sample never
        // arrives while the line is still short of the edge.
        intervalMillis += (measured - intervalMillis) * INTERVAL_SHARE
    }

    /** Moves the axis top toward [target]; true while it is still moving. */
    fun chaseScale(target: Float, frameMillis: Float): Boolean {
        if (!target.isFinite() || target <= 0f) return false
        // The first frame after the card appears has no previous frame to
        // measure against, and an axis that grows out of zero would draw the
        // window as a slope on the way in: the first target is taken as it is.
        if (scale <= 0f) {
            scale = target
            return true
        }
        if (frameMillis <= 0f) return false
        val eased = scale + (target - scale) * (1f - exp(-frameMillis / SCALE_CHASE_MS))
        val moving = abs(eased - scale) > 0.05f
        scale = if (moving) eased else target
        return moving
    }
}

/**
 * The four newest lines, as a feed rather than a list.
 *
 * A new line arrives at the top and the column moves down by one row while the
 * oldest fades out at the bottom: what a log does at a speed the eye can follow,
 * instead of four rows of text replaced once a second.
 */
@Composable
private fun PulseLog(events: List<PulseEvent>, running: Boolean) {
    if (events.isEmpty()) {
        Muted(
            if (running) "Waiting for the next P2P message." else "Start the node to see live traffic.",
            color = PocketColors.Faint
        )
        return
    }
    val density = LocalDensity.current
    var rowHeight by remember { mutableIntStateOf(0) }
    AnimatedContent(
        targetState = events,
        transitionSpec = {
            // The new list is the old one with a line on top, so sliding it in
            // from above while the old one slides away leaves the three shared
            // lines exactly where they were and only the ends move.
            (
                slideInVertically(tween(LOG_SLIDE_MS)) { -rowHeight } +
                    fadeIn(tween(LOG_FADE_MS))
            ).togetherWith(
                slideOutVertically(tween(LOG_SLIDE_MS)) { rowHeight } +
                    fadeOut(tween(LOG_FADE_MS))
            ).using(SizeTransform(clip = true))
        },
        label = "pulse-log"
    ) { shown ->
        Column(verticalArrangement = Arrangement.spacedBy(LOG_LINE_GAP)) {
            shown.forEach { event ->
                PulseLogRow(
                    event = event,
                    modifier = Modifier.onGloballyPositioned { placed ->
                        val gap = with(density) { LOG_LINE_GAP.roundToPx() }
                        val measured = placed.size.height + gap
                        if (measured != rowHeight) rowHeight = measured
                    }
                )
            }
        }
    }
    SpacerH(8)
    Muted(
        "Each line is a message bitcoind actually sent or received while this card was open " +
            "(debug.log, net + mempool logging); the time is that peer's measured round trip.",
        color = PocketColors.Faint,
        size = 8
    )
}

/** One message line: the mark coloured by direction, the rest in muted mono. */
@Composable
private fun PulseLogRow(event: PulseEvent, modifier: Modifier = Modifier) {
    val markColor = when (event.direction) {
        PulseDirection.ACCEPTED -> PocketColors.Running
        PulseDirection.IN, PulseDirection.ROUND_TRIP -> PocketColors.Accent
        PulseDirection.OUT -> PocketColors.Faint
    }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = PulseText.mark(event),
            color = markColor,
            fontSize = 9.sp,
            fontFamily = Mono,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = PulseText.body(event),
            color = if (event.direction == PulseDirection.ACCEPTED) PocketColors.Text else PocketColors.Muted,
            fontSize = 9.sp,
            fontFamily = Mono,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * A peer's live numbers, left of its `IN`/`OUT` mark: what it is sending this
 * phone and what the phone is sending it, with a dot that lights while it is
 * moving something.
 *
 * [now] is the pulse's own clock (monotonic), so the dot goes out by itself if
 * the sampler stops: a figure that stays lit after the node died would be the
 * one thing this card must not do.
 */
@Composable
internal fun PeerPulseCell(peer: PeerPulse?, now: Long) {
    val active = peer != null && peer.lastActivityAt > 0L &&
        now - peer.lastActivityAt in 0..ACTIVITY_WINDOW_MS
    val glow by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(durationMillis = 450),
        label = "peer-pulse"
    )
    val color by animateColorAsState(
        targetValue = lerp(PocketColors.Muted, PocketColors.Text, glow),
        animationSpec = tween(durationMillis = 450),
        label = "peer-pulse-text"
    )
    // The two rates travel to their new values instead of being swapped: a
    // per-peer figure that blinks every second is the same stutter the card's
    // curve just lost.
    val down by animateFloatAsState(
        targetValue = (peer?.inBps ?: 0.0).toFloat(),
        animationSpec = tween(durationMillis = RATE_TWEEN_MS),
        label = "peer-down"
    )
    val up by animateFloatAsState(
        targetValue = (peer?.outBps ?: 0.0).toFloat(),
        animationSpec = tween(durationMillis = RATE_TWEEN_MS),
        label = "peer-up"
    )
    Text(
        text = "\u2193${formatRateShort(down.toDouble())} \u2191${formatRateShort(up.toDouble())}",
        color = color,
        fontSize = 9.sp,
        fontFamily = Mono,
        maxLines = 1
    )
}

/** The dot beside a peer's `IN`/`OUT` mark, lit for a moment after a packet. */
@Composable
internal fun PeerActivityDot(peer: PeerPulse?, now: Long, size: Int = 5) {
    val active = peer != null && peer.lastActivityAt > 0L &&
        now - peer.lastActivityAt in 0..ACTIVITY_WINDOW_MS
    val glow by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(durationMillis = 450),
        label = "peer-dot"
    )
    Box(
        Modifier
            .size(size.dp)
            .graphicsLayer {
                // A quarter larger while it is lit, so the dot swells into the
                // colour rather than being recoloured in place.
                val grown = 1f + 0.25f * glow
                scaleX = grown
                scaleY = grown
            }
            .clip(CircleShape)
            .background(lerp(PocketColors.Faint.copy(alpha = 0.35f), PocketColors.Running, glow))
    )
}
