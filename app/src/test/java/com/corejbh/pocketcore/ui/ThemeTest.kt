package com.corejbh.pocketcore.ui

import androidx.compose.ui.graphics.Color
import com.corejbh.pocketcore.core.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two themes, as colours rather than as pixels: what the app guarantees
 * about either one (versionCode 36).
 *
 * These are the promises a redesign can quietly break - white figures on the
 * card, a dark label on a bright status pill, and a STOP button that is not the
 * brightest thing in the window - so they are checked here instead of being
 * noticed in a screenshot.
 */
class ThemeTest {

    /** [fg] laid over [bg], the way Compose paints a translucent card. */
    private fun over(fg: Color, bg: Color): Color {
        val a = fg.alpha
        return Color(
            red = fg.red * a + bg.red * (1f - a),
            green = fg.green * a + bg.green * (1f - a),
            blue = fg.blue * a + bg.blue * (1f - a)
        )
    }

    /** W3C relative luminance of an opaque colour. */
    private fun luminance(color: Color): Double {
        fun channel(value: Float): Double {
            val c = value.toDouble()
            return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }

    private fun contrast(a: Color, b: Color): Double {
        val first = luminance(a)
        val second = luminance(b)
        val lighter = maxOf(first, second)
        val darker = minOf(first, second)
        return (lighter + 0.05) / (darker + 0.05)
    }

    /** The card as it actually appears: its glass painted on the backdrop. */
    private fun cardOnBackdrop(palette: PocketPalette): Color =
        over(palette.cardTop, over(palette.cardBottom, palette.backdrop.last()))

    /** The STOP surface as it actually appears. */
    private fun primaryOnBackdrop(palette: PocketPalette): Color =
        over(palette.primaryTop, over(palette.primaryBottom, palette.backdrop.last()))

    @Test
    fun darkIsTheThemeAnInstallStartsWith() {
        assertEquals(AppTheme.DARK, AppTheme.fromName(null))
        assertEquals(AppTheme.DARK, AppTheme.fromName(""))
        assertEquals(AppTheme.DARK, AppTheme.fromName("SEPIA"))
        assertTrue(paletteFor(AppTheme.DARK) === DeepBluePalette)
        assertEquals("Dark", AppTheme.DARK.label)
    }

    @Test
    fun everyStoredNameResolvesBackToItsTheme() {
        AppTheme.entries.forEach { theme ->
            assertEquals(theme, AppTheme.fromName(theme.name))
        }
        assertNotEquals(AppTheme.DARK, AppTheme.fromName("LIGHT"))
    }

    @Test
    fun theTwoThemesAreRoomsNotRecoloursOfOneRoom() {
        assertNotEquals(DeepBluePalette.backdrop.first(), OceanGlassPalette.backdrop.first())
        assertNotEquals(DeepBluePalette.cardBorder, OceanGlassPalette.cardBorder)
        // The card stays dark glass in both: it is the room that changes.
        assertTrue(luminance(cardOnBackdrop(DeepBluePalette)) < 0.06)
        assertTrue(luminance(cardOnBackdrop(OceanGlassPalette)) < 0.12)
    }

    @Test
    fun whiteFiguresStayReadableOnTheCardInBothThemes() {
        listOf(DeepBluePalette, OceanGlassPalette).forEach { palette ->
            val card = cardOnBackdrop(palette)
            assertTrue(
                "body text on the card is below 7:1",
                contrast(palette.text, card) >= 7.0
            )
            assertTrue(
                "secondary text on the card is below 4.5:1",
                contrast(palette.muted, card) >= 4.5
            )
            assertTrue(
                "the accent on the card is below 3:1",
                contrast(palette.accent, card) >= 3.0
            )
        }
    }

    @Test
    fun theLightThemeNeverFillsStopWhite() {
        val palette = OceanGlassPalette
        // A white slab under a thumb reads as "press me", and STOP is not that.
        assertNotEquals(Color.White, palette.primaryTop)
        assertNotEquals(Color.White, palette.primaryBottom)
        assertTrue("the light theme's STOP surface is bright", luminance(primaryOnBackdrop(palette)) < 0.12)
        assertTrue(
            "the STOP label is below 7:1",
            contrast(palette.onPrimary, primaryOnBackdrop(palette)) >= 7.0
        )
    }

    @Test
    fun theDarkThemeStopStaysADeepBlueSurface() {
        val palette = DeepBluePalette
        assertTrue(luminance(primaryOnBackdrop(palette)) < 0.10)
        assertTrue(contrast(palette.onPrimary, primaryOnBackdrop(palette)) >= 7.0)
    }

    @Test
    fun brightStatusPillsKeepTheirDarkLabel() {
        listOf(DeepBluePalette, OceanGlassPalette).forEach { palette ->
            assertTrue(contrast(palette.onTone, palette.running) >= 4.5)
            assertTrue(contrast(palette.onTone, palette.warning) >= 4.5)
        }
    }

    @Test
    fun theTabBarIsNavyUnderBothThemes() {
        // The ocean is a backdrop, not the chrome: the tabs and the launch
        // screen sit on navy in both themes.
        assertTrue(luminance(DeepBluePalette.chrome) < 0.02)
        assertTrue(luminance(OceanGlassPalette.chrome) < 0.02)
    }

    @Test
    fun theDaylightBackdropIsActuallyBright() {
        assertTrue(luminance(OceanGlassPalette.backdrop.first()) > 0.25)
        assertTrue(luminance(DeepBluePalette.backdrop.first()) < 0.02)
    }
}
