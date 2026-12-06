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
 * is the room around the card: the backdrop gradient, the glass tint and the
 * hairline that outlines it.
 *
 * A palette is a plain value: the composables read the one in
 * [LocalPocketPalette], so switching themes is a single state change and every
 * tab redraws from it.
 *
 * DARK is not a second design: versionCode 37 put back the exact colours the app
 * had in 1.4.4 (versionCode 35), which is the room the screen's owner asked for
 * after seeing the 1.5.0 one. LIGHT is that 1.5.0 room with its backdrop turned
 * down a step, because it was too bright to look at (versionCode 37).
 */
data class PocketPalette(
    /** How the window's backdrop is painted, top to bottom. */
    val backdrop: List<Color>,
    /**
     * The one soft glow over the backdrop, as a radial gradient: where its
     * centre sits, how far it reaches, and its two stops.
     *
     * The centre is given in shares of the window's WIDTH, both across and down
     * ([auraCenterY] is negative above the top edge), and so is the radius - the
     * way 1.4.4 placed its one aura. Measured against the width, a glow keeps
     * its shape on a tall phone and on a short one. A transparent [auraInner]
     * means no glow.
     */
    val auraInner: Color,
    val auraOuter: Color,
    val auraCenterY: Float,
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
    val gradientEnd: Color
)

/**
 * The room 1.4.4 (versionCode 35) had, value for value: midnight navy
 * `#050912` with one soft cyan aura falling from the top of the window, cards
 * of `#0B1220` on `#1E293B` hairlines, the cyan-blue accent, and the STOP button
 * with no fill of its own.
 *
 * These are not a new direction - versionCode 37 restored them after the 1.5.0
 * palettes were compared on a handset and the earlier room won. Every value here
 * is the constant `Theme.kt` and `Design.kt` held in 1.4.4, so DARK is that
 * build's screen again, and a future edit to this block is a visible change to
 * the theme rather than a tidy-up.
 */
val DeepBluePalette = PocketPalette(
    // Flat `#050912`, twice: 1.4.4 painted one Background colour behind the
    // aura, not a gradient.
    backdrop = listOf(Color(0xFF050912), Color(0xFF050912)),
    // The 1.4.4 aura: a cyan glow centred above the top edge, radius 1.15 of the
    // window's width.
    auraInner = Color(0xFF38BDF8).copy(alpha = 0.13f),
    auraOuter = Color(0xFF3B82F6).copy(alpha = 0.05f),
    auraCenterY = -0.08f,
    auraRadius = 1.15f,
    chrome = Color(0xFF050912),
    // A card is the 1.4.4 `Card` fill, flat, outlined on the 1.4.4 hairline.
    cardTop = Color(0xFF0B1220),
    cardBottom = Color(0xFF0B1220),
    cardBorder = Color(0xFF1E293B),
    elevated = Color(0xFF111A2E),
    hairline = Color(0xFF1E293B),
    text = Color(0xFFF1F5F9),
    muted = Color(0xFF94A3B8),
    faint = Color(0xFF64748B),
    accent = Color(0xFF38BDF8),
    accentDeep = Color(0xFF3B82F6),
    onAccent = Color(0xFFF1F5F9),
    // 1.4.4 printed the label on a bright status pill in `Background`.
    onTone = Color(0xFF050912),
    tile = Color(0xFF10304C),
    tileDeep = Color(0xFF0E1A2E),
    heroTop = Color(0xFF0D1728),
    heroBottom = Color(0xFF0B1220),
    running = Color(0xFF34D399),
    warning = Color(0xFFFBBF24),
    error = Color(0xFFF87171),
    gradientStart = Color(0xFF1D4ED8),
    gradientEnd = Color(0xFF0E7490)
)

/**
 * `Ocean Bright Glass` (the second direction that was shown), turned down a
 * step: the daylight side of the same app. The room is a deep ocean from
 * `#0C74AD` to `#0C327E` - the cyan-to-cobalt it shipped with in 1.5.0 was too
 * bright to look at, so both ends keep their hue and lose about a quarter of
 * their brightness (versionCode 37) - and the cards on it are the same dark navy
 * glass as in the dark theme, not white cards, so the white figures keep the
 * contrast they were drawn for and the tab bar stays navy.
 */
val OceanGlassPalette = PocketPalette(
    backdrop = listOf(Color(0xFF0C74AD), Color(0xFF0B559C), Color(0xFF0C327E)),
    auraInner = Color(0xFFE6F9FF).copy(alpha = 0.08f),
    auraOuter = Color(0xFFBFF0FF).copy(alpha = 0.03f),
    auraCenterY = 0.13f,
    auraRadius = 1.10f,
    chrome = Color(0xFF050F2A),
    cardTop = Color(0xFF08183E).copy(alpha = 0.68f),
    cardBottom = Color(0xFF08183E).copy(alpha = 0.68f),
    cardBorder = Color(0xFF7CC8F5).copy(alpha = 0.38f),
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
    gradientEnd = Color(0xFF1552D8)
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
