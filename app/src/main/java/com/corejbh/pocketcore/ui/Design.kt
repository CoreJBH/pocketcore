package com.corejbh.pocketcore.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ln1p

/**
 * The shapes the four tabs are built from: the backdrop aura, the hero surface,
 * the gradient fill, the segment chips and the small live indicators.
 *
 * Nothing here reads node state. These are drawing primitives, which is what
 * makes the 1.4.0 pass a design change: the screens keep their controllers and
 * their figures, and only the surfaces they are drawn on moved.
 */

/** The palette's gradients, in one place so every accent surface matches. */
object PocketGradients {

    /** Blue to cyan, left to right: the fill of an active button or segment. */
    val accent = Brush.linearGradient(
        colors = listOf(Color(0xFF2563EB), Color(0xFF38BDF8), Color(0xFF67E8F9))
    )

    /** The same ramp for a progress bar, which is wider than it is tall. */
    val progress = Brush.horizontalGradient(
        colors = listOf(Color(0xFF3B82F6), Color(0xFF38BDF8), Color(0xFF67E8F9))
    )

    /** The hero card's own surface: a shade lighter at the top than the card. */
    val hero = Brush.linearGradient(
        colors = listOf(Color(0xFF0D1728), PocketColors.Card)
    )

    /** The hairline that carries the accent on a hero card only. */
    val heroBorder = Brush.linearGradient(
        colors = listOf(
            PocketColors.Accent.copy(alpha = 0.45f),
            PocketColors.Hairline,
            PocketColors.AccentDeep.copy(alpha = 0.28f)
        )
    )

    /** Sky blue to deep water: the live pulse card's sea. */
    val sea = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF67E8F9).copy(alpha = 0.34f),
            Color(0xFF38BDF8).copy(alpha = 0.18f),
            Color(0xFF0B2A45).copy(alpha = 0.06f),
            Color.Transparent
        )
    )

    /** The lit crest of the sea, in front of the fill. */
    val crest = Brush.horizontalGradient(
        colors = listOf(
            Color(0xFF38BDF8).copy(alpha = 0.55f),
            Color(0xFF7DD3FC).copy(alpha = 0.95f),
            Color(0xFF38BDF8).copy(alpha = 0.60f)
        )
    )
}

/**
 * The app's backdrop: deep space, with one soft cyan aura falling from the top
 * of the window.
 *
 * The aura is a single radial gradient drawn behind everything, not a texture
 * per screen: it is the same light on every tab, so switching tabs does not
 * change what the room looks like.
 */
@Composable
fun AuraBackdrop(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val radiusShare = 1.15f
    Box(
        modifier
            .fillMaxSize()
            .background(PocketColors.Background)
            .drawBehind {
                val radius = size.width * radiusShare
                val center = Offset(size.width * 0.5f, -size.width * 0.08f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            PocketColors.Accent.copy(alpha = 0.13f),
                            PocketColors.AccentDeep.copy(alpha = 0.05f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = radius
                    ),
                    radius = radius,
                    center = center
                )
            },
        content = content
    )
}

/**
 * A hero card: the one surface on a tab that may carry a cyan border and a
 * glow. Cards and insets below it stay on the dark slate hairline, so the
 * accent keeps meaning "this is the number you came for".
 */
@Composable
fun HeroSurface(
    modifier: Modifier = Modifier,
    sweep: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(PocketGradients.hero)
            .drawBehind {
                // A low cyan bloom in the top-right corner, inside the card's
                // own clip: light on the surface, not a second border.
                val radius = size.width * 0.95f
                val center = Offset(size.width * 0.92f, -size.height * 0.25f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            PocketColors.Accent.copy(alpha = 0.12f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = radius
                    ),
                    radius = radius,
                    center = center
                )
            }
            .border(1.dp, PocketGradients.heroBorder, shape)
    ) {
        if (sweep) EnergySweep(Modifier.matchParentSize())
        Column(Modifier.padding(18.dp)) { content() }
    }
}

/**
 * A thin band of cyan light that crosses a hero card every few seconds.
 *
 * It says the card underneath is live - a chain state that is being validated -
 * without drawing a spinner over the figures.
 */
@Composable
fun EnergySweep(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "energy-sweep")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4_600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "energy-sweep-phase"
    )
    Box(
        modifier.drawBehind {
            val band = size.width * 0.42f
            val start = -band + (size.width + band) * phase
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        PocketColors.Accent.copy(alpha = 0.10f),
                        Color(0xFF67E8F9).copy(alpha = 0.05f),
                        Color.Transparent
                    ),
                    startX = start,
                    endX = start + band
                ),
                size = Size(size.width, size.height)
            )
        }
    )
}

/** A progress bar that fills blue to cyan, as the hero cards and SYNC use. */
@Composable
fun GradientProgress(
    fraction: Double,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp,
    active: Boolean = true
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(PocketColors.CardElevated)
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0.0, 1.0).toFloat())
                .height(height)
                .clip(shape)
                .background(if (active) PocketGradients.progress else SolidColor(PocketColors.Faint))
        )
    }
}

/**
 * A status dot that breathes while [active].
 *
 * The glow is a halo drawn behind the dot at a slowly changing alpha, so the
 * dot itself never changes size and a column of them stays aligned.
 */
@Composable
fun BreathingDot(color: Color, size: Int = 8, active: Boolean = true) {
    if (!active) {
        StatusDot(color, size)
        return
    }
    val transition = rememberInfiniteTransition(label = "dot-breath")
    val glow by transition.animateFloat(
        initialValue = 0.15f,
        targetValue = 0.55f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot-breath-alpha"
    )
    Box(
        Modifier
            .size((size + 6).dp)
            .drawBehind {
                drawCircle(color = color.copy(alpha = glow * 0.5f), radius = this.size.minDimension / 2f)
                drawCircle(color = color, radius = this.size.minDimension / 2.9f)
            }
    )
}

/** The small pair of figure and label that a hero's telemetry strip is made of. */
@Composable
fun TelemetryItem(
    label: String,
    value: String,
    dot: Color,
    breathing: Boolean = false,
    modifier: Modifier = Modifier
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        BreathingDot(dot, size = 6, active = breathing)
        Spacer(Modifier.width(6.dp))
        Column {
            Text(
                text = label,
                color = PocketColors.Faint,
                fontSize = 7.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
                maxLines = 1
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                color = PocketColors.Text,
                fontSize = 10.sp,
                fontFamily = Mono,
                maxLines = 1
            )
        }
    }
}

/**
 * A country flag from the bundled DB-IP table, toned to the console palette: a
 * cyan wash over the emoji's own luminance, so the flags read as one set of
 * console glyphs instead of a row of full-colour stickers.
 */
@Composable
fun FlagBadge(flag: String, size: Int = 26) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .size(size.dp)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        PocketColors.AccentDeep.copy(alpha = 0.26f),
                        PocketColors.Accent.copy(alpha = 0.10f)
                    )
                )
            )
            .border(1.dp, PocketColors.Accent.copy(alpha = 0.30f), shape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = flag.ifBlank { "??" },
            fontSize = 12.sp,
            lineHeight = 14.sp,
            modifier = Modifier.drawWithContent {
                drawContent()
                // Luminosity-preserving cyan: the flag keeps its shapes, the
                // colour becomes the palette's.
                drawRect(
                    color = PocketColors.Accent.copy(alpha = 0.45f),
                    blendMode = BlendMode.Color
                )
            }
        )
    }
}

/**
 * A quick jump: a compact pill beside a lookup field that fills the field and
 * runs the lookup it names.
 */
@Composable
fun QuickChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier
            .height(28.dp)
            .clip(shape)
            .background(
                if (enabled) {
                    Brush.linearGradient(
                        colors = listOf(
                            PocketColors.AccentDeep.copy(alpha = 0.16f),
                            PocketColors.Accent.copy(alpha = 0.06f)
                        )
                    )
                } else {
                    SolidColor(Color.Transparent)
                }
            )
            .border(
                1.dp,
                if (enabled) PocketColors.Accent.copy(alpha = 0.32f) else PocketColors.Hairline,
                shape
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (enabled) PocketColors.Accent else PocketColors.Faint,
            fontSize = 9.sp,
            fontFamily = Mono,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

/**
 * The chain track under the NODE hero: the last few block tiles, the newest lit,
 * and a hairline that fills as the chain is verified.
 *
 * A new block slides the row left by one tile instead of replacing it: three of
 * the heights on screen are the ones that were there a moment ago, and one has
 * arrived, which is what "another block" looks like. The incoming row travels
 * exactly one tile (the row's width over [TILE_COUNT]) so the shared tiles land
 * where they already were. While the node is still verifying, the fill under the
 * tiles follows verification progress, so the track answers "how far is it" as
 * well as "is it alive".
 */
@Composable
fun BlockTrack(
    blocks: Long,
    progress: Double,
    syncing: Boolean,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(5.dp)
    Column(modifier.fillMaxWidth()) {
        if (blocks <= 0L) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(TILE_GAP)
            ) {
                repeat(TILE_COUNT) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(TILE_HEIGHT)
                            .clip(shape)
                            .background(PocketColors.CardElevated)
                            .border(1.dp, PocketColors.Hairline, shape)
                    )
                }
            }
        } else {
            AnimatedContent(
                targetState = blocks,
                transitionSpec = {
                    (
                        slideInHorizontally(tween(460)) { width -> width / TILE_COUNT } +
                            fadeIn(tween(280))
                    ).togetherWith(
                        slideOutHorizontally(tween(460)) { width -> -width / TILE_COUNT } +
                            fadeOut(tween(280))
                    )
                },
                label = "block-track"
            ) { latest ->
                // Four tiles, each carrying the whole height of the block it
                // stands for - 978,835 and not 835: the figure is the chain's
                // own number, and a shortened one reads as a different block.
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(TILE_GAP),
                    verticalAlignment = Alignment.Bottom
                ) {
                    for (offset in TILE_COUNT - 1 downTo 0) {
                        val height = latest - offset
                        val newest = offset == 0
                        if (height < 0) {
                            Box(Modifier.weight(1f).height(TILE_HEIGHT))
                        } else {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(TILE_HEIGHT)
                                    .clip(shape)
                                    .background(
                                        if (newest) {
                                            PocketGradients.accent
                                        } else {
                                            SolidColor(PocketColors.CardElevated)
                                        }
                                    )
                                    .border(
                                        1.dp,
                                        if (newest) {
                                            PocketColors.Accent.copy(alpha = 0.55f)
                                        } else {
                                            PocketColors.Hairline
                                        },
                                        shape
                                    )
                                    .padding(horizontal = 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = formatCount(height),
                                    color = if (newest) PocketColors.OnAccent else PocketColors.Muted,
                                    fontSize = 10.sp,
                                    lineHeight = 11.sp,
                                    fontFamily = Mono,
                                    fontWeight = if (newest) FontWeight.SemiBold else FontWeight.Normal,
                                    letterSpacing = (-0.2).sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Clip,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(2.dp)
                .clip(RoundedCornerShape(50))
                .background(PocketColors.Hairline)
        ) {
            Box(
                Modifier
                    .fillMaxWidth((if (syncing) progress else 1.0).coerceIn(0.0, 1.0).toFloat())
                    .height(2.dp)
                    .clip(RoundedCornerShape(50))
                    .background(PocketGradients.progress)
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = when {
                    blocks <= 0L -> "WAITING FOR A BLOCK"
                    syncing -> "VERIFYING ${formatPercent(progress)}"
                    else -> "CHAIN TIP"
                },
                color = PocketColors.Faint,
                fontSize = 7.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.9.sp,
                modifier = Modifier.weight(1f)
            )
            if (blocks > 0L) {
                Text(
                    text = "NEWEST \u2192",
                    color = PocketColors.Faint,
                    fontSize = 7.sp,
                    fontFamily = Mono,
                    letterSpacing = 0.6.sp
                )
            }
        }
    }
}

/** How many block tiles the hero track shows, and how big one is. */
private const val TILE_COUNT = 4
private val TILE_GAP = 4.dp
private val TILE_HEIGHT = 30.dp

/** `ln(1 + v)`: the compression the sea applies to a byte rate. */
internal fun compressRate(value: Double): Double = ln1p(value.coerceAtLeast(0.0))

/** Rounded corner radius used by the inset pills across the tabs. */
internal val InsetShape = RoundedCornerShape(14.dp)

/** Applies a soft cyan glow ring behind a focused field. */
@Composable
internal fun GlowRing(focused: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier.drawBehind {
            if (!focused) return@drawBehind
            val inset = 2.dp.toPx()
            drawRoundRect(
                color = PocketColors.Accent.copy(alpha = 0.16f),
                topLeft = Offset(inset, inset),
                size = Size(size.width - inset * 2, size.height - inset * 2),
                cornerRadius = CornerRadius(14.dp.toPx()),
                style = Stroke(width = 4.dp.toPx())
            )
        }
    ) {
        content()
    }
}
