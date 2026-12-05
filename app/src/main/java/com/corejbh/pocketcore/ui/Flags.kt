package com.corejbh.pocketcore.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The peer list's country flags, drawn instead of pasted.
 *
 * The list used to print the system's regional-indicator emoji with a cyan
 * colour blend over it, inside a rounded square with its own border. Two things
 * were wrong with that: an emoji is a picture the phone draws, so the blend let
 * the original reds and blacks through, and the box around it read as a badge
 * glued to every row. Here each flag is a 20x14 dp rectangle painted from three
 * colours of this app's palette - [FLAG_NAVY], [FLAG_SKY] and [FLAG_CYAN] - with
 * the shapes that make a country recognisable at that size: bands, a Nordic
 * cross, a crescent, a checkered shield. No border, no blend, no emoji font in
 * the layout path.
 *
 * A country the table cannot place, or one of the other ~230 the country index
 * knows, gets a two-letter mini badge in the same palette instead of a wrong
 * flag: a made-up flag would be a lie about where a peer is.
 */
private val FLAG_NAVY = Color(0xFF1E406E)
private val FLAG_SKY = Color(0xFF38BDF8)
private val FLAG_CYAN = Color(0xFF22D3EE)

/** The width and height of one flag; the row aligns its two text lines to it. */
internal val FlagWidth = 20.dp
internal val FlagHeight = 14.dp

/** The countries this file can draw, by ISO 3166-1 alpha-2 code. */
internal enum class FlagStyle {
    KR, US, JP, DE, GB, CH, TW, HR, NO, FR, NL, CA, SG, AU, FI, SE, CN, RU, IN, BR, PL, IT, ES, VN,
    UNKNOWN
}

/**
 * Which drawing a country code gets.
 *
 * Unknown, blank and null all land on [FlagStyle.UNKNOWN]; the caller shows the
 * letters instead.
 */
internal fun flagStyle(country: String?): FlagStyle {
    val code = country?.trim()?.uppercase() ?: return FlagStyle.UNKNOWN
    return when (code) {
        "KR" -> FlagStyle.KR
        "US" -> FlagStyle.US
        "JP" -> FlagStyle.JP
        "DE" -> FlagStyle.DE
        "GB" -> FlagStyle.GB
        "CH" -> FlagStyle.CH
        "TW" -> FlagStyle.TW
        "HR" -> FlagStyle.HR
        "NO" -> FlagStyle.NO
        "FR" -> FlagStyle.FR
        "NL" -> FlagStyle.NL
        "CA" -> FlagStyle.CA
        "SG" -> FlagStyle.SG
        "AU" -> FlagStyle.AU
        "FI" -> FlagStyle.FI
        "SE" -> FlagStyle.SE
        "CN" -> FlagStyle.CN
        "RU" -> FlagStyle.RU
        "IN" -> FlagStyle.IN
        "BR" -> FlagStyle.BR
        "PL" -> FlagStyle.PL
        "IT" -> FlagStyle.IT
        "ES" -> FlagStyle.ES
        "VN" -> FlagStyle.VN
        else -> FlagStyle.UNKNOWN
    }
}

/** One peer's flag: a drawn rectangle, or the country's two letters. */
@Composable
fun PeerFlag(country: String?, modifier: Modifier = Modifier) {
    val style = flagStyle(country)
    if (style == FlagStyle.UNKNOWN) {
        FlagLetters(country, modifier)
        return
    }
    Canvas(
        modifier
            .width(FlagWidth)
            .height(FlagHeight)
            .clip(RoundedCornerShape(2.dp))
    ) {
        drawFlag(style)
    }
}

/** The fallback: the code itself, in cyan on the flag's navy. */
@Composable
private fun FlagLetters(country: String?, modifier: Modifier = Modifier) {
    val letters = country?.trim()?.uppercase()?.takeIf { it.length == 2 } ?: "--"
    Box(
        modifier
            .width(FlagWidth)
            .height(FlagHeight)
            .clip(RoundedCornerShape(2.dp))
            .background(FLAG_NAVY),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = letters,
            color = FLAG_CYAN,
            fontSize = 7.sp,
            lineHeight = 7.sp,
            fontFamily = Mono,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.3).sp,
            maxLines = 1
        )
    }
}

/**
 * Paints one flag into the whole canvas. Every case starts by filling the
 * rectangle, so no flag depends on what was drawn before it.
 */
private fun DrawScope.drawFlag(style: FlagStyle) {
    when (style) {
        // Taegeukgi: cyan field, navy bands for the trigrams, and a disc split
        // into the two halves the taegeuk is made of.
        FlagStyle.KR -> {
            fillAll(FLAG_CYAN)
            hBand(0f, 0.12f, FLAG_NAVY)
            hBand(0.88f, 1f, FLAG_NAVY)
            disc(0.5f, 0.5f, 0.27f, FLAG_NAVY)
            halfDisc(0.5f, 0.5f, 0.27f, FLAG_SKY)
        }
        // Stars and stripes: the stripes, then the canton over their left end.
        FlagStyle.US -> {
            for (stripe in 0 until 7) {
                val share = 1f / 7f
                hBand(stripe * share, (stripe + 1) * share, if (stripe % 2 == 0) FLAG_NAVY else FLAG_CYAN)
            }
            block(0f, 0.42f, 0f, 0.5f, FLAG_SKY)
        }
        // Hinomaru: the disc on a light field.
        FlagStyle.JP -> {
            fillAll(FLAG_CYAN)
            disc(0.5f, 0.5f, 0.30f, FLAG_NAVY)
        }
        FlagStyle.DE -> {
            hBand(0f, 1f / 3f, FLAG_NAVY)
            hBand(1f / 3f, 2f / 3f, FLAG_CYAN)
            hBand(2f / 3f, 1f, FLAG_SKY)
        }
        // Union Jack: the cross, with the lighter core that keeps it from
        // reading as a plus sign on a plain field.
        FlagStyle.GB -> {
            fillAll(FLAG_NAVY)
            block(0.40f, 0.60f, 0f, 1f, FLAG_CYAN)
            block(0f, 1f, 0.38f, 0.62f, FLAG_CYAN)
            block(0.46f, 0.54f, 0f, 1f, FLAG_SKY)
            block(0f, 1f, 0.46f, 0.54f, FLAG_SKY)
        }
        // The square cross of the Swiss flag.
        FlagStyle.CH -> {
            fillAll(FLAG_NAVY)
            block(0.42f, 0.58f, 0.16f, 0.84f, FLAG_CYAN)
            block(0.20f, 0.80f, 0.40f, 0.60f, FLAG_CYAN)
        }
        // Red field and blue canton become navy field and sky canton, with the
        // sun as a cyan disc.
        FlagStyle.TW -> {
            fillAll(FLAG_NAVY)
            block(0f, 0.55f, 0f, 0.5f, FLAG_SKY)
            disc(0.27f, 0.25f, 0.13f, FLAG_CYAN)
        }
        // The tricolour and its checkered shield.
        FlagStyle.HR -> {
            fillAll(FLAG_CYAN)
            hBand(0f, 0.30f, FLAG_NAVY)
            block(0.37f, 0.63f, 0.36f, 0.88f, FLAG_NAVY)
            block(0.39f, 0.50f, 0.40f, 0.62f, FLAG_SKY)
            block(0.50f, 0.61f, 0.40f, 0.62f, FLAG_CYAN)
            block(0.39f, 0.50f, 0.62f, 0.84f, FLAG_CYAN)
            block(0.50f, 0.61f, 0.62f, 0.84f, FLAG_SKY)
        }
        // The Nordic cross, with a lighter fimbriation on either side of it.
        FlagStyle.NO -> {
            fillAll(FLAG_NAVY)
            block(0.26f, 0.50f, 0f, 1f, FLAG_SKY)
            block(0f, 1f, 0.38f, 0.62f, FLAG_SKY)
            block(0.30f, 0.46f, 0f, 1f, FLAG_CYAN)
            block(0f, 1f, 0.42f, 0.58f, FLAG_CYAN)
        }
        FlagStyle.FR -> {
            vBand(0f, 1f / 3f, FLAG_NAVY)
            vBand(1f / 3f, 2f / 3f, FLAG_CYAN)
            vBand(2f / 3f, 1f, FLAG_SKY)
        }
        FlagStyle.NL -> {
            hBand(0f, 1f / 3f, FLAG_SKY)
            hBand(1f / 3f, 2f / 3f, FLAG_CYAN)
            hBand(2f / 3f, 1f, FLAG_NAVY)
        }
        // The pale between two navy bands, and the leaf as a diamond.
        FlagStyle.CA -> {
            fillAll(FLAG_NAVY)
            vBand(0.28f, 0.72f, FLAG_CYAN)
            diamond(0.5f, 0.5f, 0.10f, 0.26f, FLAG_NAVY)
        }
        // The red band and the crescent, cut out of it by overpainting.
        FlagStyle.SG -> {
            fillAll(FLAG_CYAN)
            hBand(0f, 0.5f, FLAG_SKY)
            disc(0.24f, 0.25f, 0.13f, FLAG_NAVY)
            disc(0.29f, 0.25f, 0.10f, FLAG_SKY)
        }
        // The union canton and the Southern Cross.
        FlagStyle.AU -> {
            fillAll(FLAG_NAVY)
            block(0f, 0.45f, 0f, 0.5f, FLAG_SKY)
            disc(0.22f, 0.25f, 0.09f, FLAG_CYAN)
            diamond(0.72f, 0.34f, 0.05f, 0.12f, FLAG_CYAN)
            diamond(0.62f, 0.68f, 0.05f, 0.12f, FLAG_CYAN)
            diamond(0.86f, 0.66f, 0.04f, 0.10f, FLAG_CYAN)
        }
        FlagStyle.FI -> {
            fillAll(FLAG_CYAN)
            block(0.30f, 0.46f, 0f, 1f, FLAG_NAVY)
            block(0f, 1f, 0.42f, 0.58f, FLAG_NAVY)
        }
        FlagStyle.SE -> {
            fillAll(FLAG_NAVY)
            block(0.30f, 0.46f, 0f, 1f, FLAG_CYAN)
            block(0f, 1f, 0.42f, 0.58f, FLAG_CYAN)
        }
        FlagStyle.CN -> {
            fillAll(FLAG_NAVY)
            diamond(0.24f, 0.28f, 0.10f, 0.20f, FLAG_CYAN)
            diamond(0.44f, 0.16f, 0.04f, 0.08f, FLAG_SKY)
        }
        FlagStyle.RU -> {
            hBand(0f, 1f / 3f, FLAG_CYAN)
            hBand(1f / 3f, 2f / 3f, FLAG_NAVY)
            hBand(2f / 3f, 1f, FLAG_SKY)
        }
        // The saffron band, the pale, and the wheel.
        FlagStyle.IN -> {
            fillAll(FLAG_SKY)
            hBand(0f, 1f / 3f, FLAG_SKY)
            hBand(1f / 3f, 2f / 3f, FLAG_CYAN)
            disc(0.5f, 0.5f, 0.09f, FLAG_NAVY)
        }
        FlagStyle.BR -> {
            fillAll(FLAG_NAVY)
            diamond(0.5f, 0.5f, 0.44f, 0.46f, FLAG_CYAN)
            disc(0.5f, 0.5f, 0.16f, FLAG_SKY)
        }
        FlagStyle.PL -> {
            hBand(0f, 0.5f, FLAG_CYAN)
            hBand(0.5f, 1f, FLAG_NAVY)
        }
        FlagStyle.IT -> {
            vBand(0f, 1f / 3f, FLAG_CYAN)
            vBand(1f / 3f, 2f / 3f, FLAG_NAVY)
            vBand(2f / 3f, 1f, FLAG_SKY)
        }
        // The two bands and the small coat of arms on the hoist.
        FlagStyle.ES -> {
            fillAll(FLAG_CYAN)
            hBand(0f, 0.25f, FLAG_NAVY)
            hBand(0.75f, 1f, FLAG_NAVY)
            block(0.11f, 0.21f, 0.38f, 0.62f, FLAG_NAVY)
        }
        FlagStyle.VN -> {
            fillAll(FLAG_NAVY)
            diamond(0.5f, 0.5f, 0.28f, 0.34f, FLAG_CYAN)
        }
        FlagStyle.UNKNOWN -> fillAll(FLAG_NAVY)
    }
}

private fun DrawScope.fillAll(color: Color) = drawRect(color, size = size)

private fun DrawScope.hBand(from: Float, to: Float, color: Color) {
    drawRect(
        color = color,
        topLeft = Offset(0f, size.height * from),
        size = Size(size.width, size.height * (to - from))
    )
}

private fun DrawScope.vBand(from: Float, to: Float, color: Color) {
    drawRect(
        color = color,
        topLeft = Offset(size.width * from, 0f),
        size = Size(size.width * (to - from), size.height)
    )
}

/** A rectangle given in fractions of the flag, which is what a canton is. */
private fun DrawScope.block(left: Float, right: Float, top: Float, bottom: Float, color: Color) {
    drawRect(
        color = color,
        topLeft = Offset(size.width * left, size.height * top),
        size = Size(size.width * (right - left), size.height * (bottom - top))
    )
}

/** A disc whose radius is a fraction of the flag's height. */
private fun DrawScope.disc(cx: Float, cy: Float, radius: Float, color: Color) {
    drawCircle(
        color = color,
        radius = size.height * radius,
        center = Offset(size.width * cx, size.height * cy)
    )
}

/** The lower half of such a disc, which is how a taegeuk reads at this size. */
private fun DrawScope.halfDisc(cx: Float, cy: Float, radius: Float, color: Color) {
    drawArc(
        color = color,
        startAngle = 0f,
        sweepAngle = 180f,
        useCenter = true,
        topLeft = Offset(size.width * cx - size.height * radius, size.height * cy - size.height * radius),
        size = Size(size.height * radius * 2f, size.height * radius * 2f)
    )
}

/** A four-pointed star, used where a flag has a star too small to draw round. */
private fun DrawScope.diamond(cx: Float, cy: Float, rx: Float, ry: Float, color: Color) {
    val centerX = size.width * cx
    val centerY = size.height * cy
    val path = Path().apply {
        moveTo(centerX, centerY - size.height * ry)
        lineTo(centerX + size.width * rx, centerY)
        lineTo(centerX, centerY + size.height * ry)
        lineTo(centerX - size.width * rx, centerY)
        close()
    }
    drawPath(path, color)
}
