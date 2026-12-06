package com.corejbh.pocketcore.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.corejbh.pocketcore.core.AppTheme
import com.corejbh.pocketcore.core.NodeController

/**
 * Every colour a screen can ask for, in one place, twice: once for the dark
 * theme and once for the light one (versionCode 36).
 *
 * The two themes are a change of light, not of layout. The card is a dark glass
 * surface in both - the figures on it are white in both - so what a theme moves
 * is the room around the card: the backdrop gradient, the glass tint, the
 * hairline that outlines it and the one control that is filled.
 *
 * A palette is a plain value: the composables read the one in
 * [LocalPocketPalette], so switching themes is a single state change and every
 * tab redraws from it.
 */
data class PocketPalette(
    /** How the window's backdrop is painted, top to bottom. */
    val backdrop: List<Color>,
    /**
     * The one soft glow over the backdrop, as a radial gradient: where its
     * centre sits (share of the window's height), how far it reaches (share of
     * its width), and its two stops. A transparent [auraInner] means no glow.
     */
    val auraInner: Color,
    val auraOuter: Color,
    val auraCenter: Float,
    val auraRadius: Float,
    /**
     * The canvas behind system chrome - the bottom tab bar and the launch
     * screen. Kept out of the backdrop gradient: in the light theme the ocean
     * runs behind the tabs, the bar itself stays navy.
     */
    val chrome: Color,
    /**
     * The glass a card is made of: a vertical tint over the backdrop, plus the
     * hairline that outlines it.
     */
    val cardTop: Color,
    val cardBottom: Color,
    val cardBorder: Color,
    /** An inset surface: the field, the pill, the note inside a card. */
    val elevated: Color,
    val hairline: Color,
    val text: Color,
    val muted: Color,
    val faint: Color,
    val accent: Color,
    val accentDeep: Color,
    val onAccent: Color,
    /** Text on a bright tone fill (the green and amber status pills). */
    val onTone: Color,
    /** The quiet navy of a block tile and of a lit outline control. */
    val tile: Color,
    val tileDeep: Color,
    val heroTop: Color,
    val heroBottom: Color,
    val running: Color,
    val warning: Color,
    val error: Color,
    /** The fill of a chosen segment and of the progress hairline. */
    val gradientStart: Color,
    val gradientEnd: Color,
    /**
     * The filled control - STOP on the NODE tab. In the dark theme a deep blue
     * gradient, in the light theme the same glass as the card it sits under:
     * neither is white, because a white slab under a thumb reads as the thing
     * to press and STOP is not (versionCode 36).
     */
    val primaryTop: Color,
    val primaryBottom: Color,
    val onPrimary: Color,
    val primaryBorder: Color
)

/**
 * `D3 · Deep Blue Gradient`: a calm dark navy that sinks into deep water, the
 * card a translucent deep blue glass, and the one glow in the lower half of the
 * window rather than over the figures.
 */
val DeepBluePalette = PocketPalette(
    backdrop = listOf(Color(0xFF070D19), Color(0xFF0B183A)),
    auraInner = Color(0xFF2A5A9E).copy(alpha = 0.18f),
    auraOuter = Color(0xFF143A6E).copy(alpha = 0.08f),
    auraCenter = 0.78f,
    auraRadius = 1.05f,
    chrome = Color(0xFF070D19),
    cardTop = Color(0xFF122244).copy(alpha = 0.84f),
    cardBottom = Color(0xFF0C1A38).copy(alpha = 0.88f),
    cardBorder = Color(0xFF4A94EB).copy(alpha = 0.33f),
    elevated = Color(0xFF14294C),
    hairline = Color(0xFF24406B),
    text = Color(0xFFF1F5F9),
    muted = Color(0xFF94A3B8),
    faint = Color(0xFF64748B),
    accent = Color(0xFF38BDF8),
    accentDeep = Color(0xFF3B82F6),
    onAccent = Color(0xFFF1F5F9),
    onTone = Color(0xFF050912),
    tile = Color(0xFF123A63),
    tileDeep = Color(0xFF0C2444),
    heroTop = Color(0xFF163659).copy(alpha = 0.92f),
    heroBottom = Color(0xFF0C1C3C).copy(alpha = 0.94f),
    running = Color(0xFF34D399),
    warning = Color(0xFFFBBF24),
    error = Color(0xFFF87171),
    gradientStart = Color(0xFF1D4ED8),
    gradientEnd = Color(0xFF0E7490),
    primaryTop = Color(0xFF14305F),
    primaryBottom = Color(0xFF0C1E44),
    onPrimary = Color(0xFFF1F5F9),
    primaryBorder = Color(0xFF38BDF8).copy(alpha = 0.38f)
)

/**
 * `Ocean Bright Glass` (the second direction that was shown): the daylight
 * side of the same app. The room is a
 * cyan-to-cobalt ocean, and the cards on it are the same dark navy glass as in
 * the dark theme - not white cards - so the white figures keep the contrast they
 * were drawn for and the tab bar stays navy.
 */
val OceanGlassPalette = PocketPalette(
    backdrop = listOf(Color(0xFF00ACE6), Color(0xFF0076DE), Color(0xFF0C38D0)),
    auraInner = Color(0xFFE6F9FF).copy(alpha = 0.10f),
    auraOuter = Color(0xFFBFF0FF).copy(alpha = 0.04f),
    auraCenter = 0.06f,
    auraRadius = 1.10f,
    chrome = Color(0xFF050F2A),
    cardTop = Color(0xFF0A1D48).copy(alpha = 0.68f),
    cardBottom = Color(0xFF08183E).copy(alpha = 0.64f),
    cardBorder = Color(0xFF8CE0FF).copy(alpha = 0.45f),
    elevated = Color(0xFF0C2452),
    hairline = Color(0xFF2E5F9E),
    text = Color(0xFFF7FBFF),
    muted = Color(0xFFC7DEF2),
    faint = Color(0xFF9CC0DC),
    accent = Color(0xFF8CE0FF),
    accentDeep = Color(0xFF4A8FF0),
    onAccent = Color(0xFFF7FBFF),
    onTone = Color(0xFF06122B),
    tile = Color(0xFF0D2A5C),
    tileDeep = Color(0xFF0A1E46),
    heroTop = Color(0xFF0D2554).copy(alpha = 0.74f),
    heroBottom = Color(0xFF08183E).copy(alpha = 0.64f),
    running = Color(0xFF34D399),
    warning = Color(0xFFFBBF24),
    error = Color(0xFFF87171),
    gradientStart = Color(0xFF1B84E0),
    gradientEnd = Color(0xFF1552D8),
    primaryTop = Color(0xFF0A1D48).copy(alpha = 0.68f),
    primaryBottom = Color(0xFF08183E).copy(alpha = 0.64f),
    onPrimary = Color(0xFFF7FBFF),
    primaryBorder = Color(0xFF8CE0FF).copy(alpha = 0.45f)
)

/** The palette the app draws with right now. */
val LocalPocketPalette = staticCompositionLocalOf { DeepBluePalette }

/** The palette a stored setting names. */
fun paletteFor(theme: AppTheme): PocketPalette = when (theme) {
    AppTheme.DARK -> DeepBluePalette
    AppTheme.LIGHT -> OceanGlassPalette
}

/**
 * The app's colour tokens, read from the theme in force.
 *
 * The names are the ones every screen already uses - `PocketColors.Text`,
 * `PocketColors.Card` - so switching themes did not turn into a rewrite of the
 * four tabs: each read now resolves against [LocalPocketPalette] instead of a
 * constant.
 */
object PocketColors {
    /** The canvas behind the tab bar and the launch screen. */
    val Background: Color
        @Composable get() = LocalPocketPalette.current.chrome

    /** The top of the backdrop gradient, and the Scaffold's own fill. */
    val BackdropTop: Color
        @Composable get() = LocalPocketPalette.current.backdrop.first()

    val Card: Color
        @Composable get() = LocalPocketPalette.current.cardBottom

    val CardElevated: Color
        @Composable get() = LocalPocketPalette.current.elevated

    val Hairline: Color
        @Composable get() = LocalPocketPalette.current.hairline

    val CardBorder: Color
        @Composable get() = LocalPocketPalette.current.cardBorder

    val Text: Color
        @Composable get() = LocalPocketPalette.current.text

    val Muted: Color
        @Composable get() = LocalPocketPalette.current.muted

    val Faint: Color
        @Composable get() = LocalPocketPalette.current.faint

    val Accent: Color
        @Composable get() = LocalPocketPalette.current.accent

    val AccentDeep: Color
        @Composable get() = LocalPocketPalette.current.accentDeep

    // Text on a filled accent surface. The fills sit far below the cyan this
    // used to be (versionCode 32), so the label on them is the bright thing:
    // a near-white figure on a calm surface is what stops a wall of cyan from
    // glowing at the reader.
    val OnAccent: Color
        @Composable get() = LocalPocketPalette.current.onAccent

    /** Text on a bright tone pill (running green, warning amber). */
    val OnTone: Color
        @Composable get() = LocalPocketPalette.current.onTone

    // The quiet surface an active outline control and the newest block tile sit
    // on: a shade above the card, so a cyan border has something to outline
    // instead of a light to fight.
    val Tile: Color
        @Composable get() = LocalPocketPalette.current.tile
    val TileDeep: Color
        @Composable get() = LocalPocketPalette.current.tileDeep

    val Running: Color
        @Composable get() = LocalPocketPalette.current.running
    val Warning: Color
        @Composable get() = LocalPocketPalette.current.warning
    val Error: Color
        @Composable get() = LocalPocketPalette.current.error
}

val Mono = FontFamily.Monospace

private fun PocketPalette.scheme() = darkColorScheme(
    primary = accent,
    onPrimary = onAccent,
    secondary = accentDeep,
    onSecondary = Color.White,
    background = chrome,
    onBackground = text,
    surface = cardBottom,
    onSurface = text,
    surfaceVariant = elevated,
    onSurfaceVariant = muted,
    outline = hairline,
    error = error,
    onError = onAccent
)

@Composable
fun PocketCoreTheme(content: @Composable () -> Unit) {
    // The theme is a stored setting like any other: the state is read here, so a
    // change on the SETTINGS tab redraws every composable below without a
    // restart (versionCode 36). Until the settings have been read this is DARK,
    // which is also what an install that has never chosen one gets.
    val settings by NodeController.settings.state.collectAsStateWithLifecycle()
    val palette = paletteFor(settings.theme)
    androidx.compose.runtime.CompositionLocalProvider(LocalPocketPalette provides palette) {
        MaterialTheme(
            colorScheme = palette.scheme(),
            typography = Typography(),
            content = content
        )
    }
}
