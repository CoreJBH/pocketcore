package com.corejbh.pocketcore.ui

import androidx.compose.ui.graphics.Color
import com.corejbh.pocketcore.core.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two themes, as colours rather than as pixels: what the app guarantees
 * about either one (versionCode 36, DARK restored and LIGHT turned down in 37).
 *
 * These are the promises a redesign can quietly break - white figures on the
 * card, a dark label on a bright status pill, the exact midnight room 1.4.4 had,
 * and a daylight backdrop that is bright without being a glare - so they are
 * checked here instead of being noticed in a screenshot.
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

    /**
     * DARK is 1.4.4's screen, value for value (versionCode 37).
     *
     * The palette is not allowed to drift here: these are the constants the
     * 1.4.4 build held in `Theme.kt` and `Design.kt`, and the release that
     * restored them was only worth shipping if they came back unchanged.
     */
    @Test
    fun theDarkThemeIsTheRoomVersion144Had() {
        val palette = DeepBluePalette
        // The room: one flat #050912 fill, twice, so the gradient paints it flat.
        assertEquals(listOf(Color(0xFF050912), Color(0xFF050912)), palette.backdrop)
        assertEquals(Color(0xFF050912), palette.chrome)
        // The 1.4.4 aura: cyan from above the top edge, radius 1.15 of the width.
        assertEquals(Color(0xFF38BDF8).copy(alpha = 0.13f), palette.auraInner)
        assertEquals(Color(0xFF3B82F6).copy(alpha = 0.05f), palette.auraOuter)
        assertEquals(-0.08f, palette.auraCenterY, 0.0001f)
        assertEquals(1.15f, palette.auraRadius, 0.0001f)
        // The card: a flat #0B1220 on the #1E293B hairline, no translucency.
        assertEquals(Color(0xFF0B1220), palette.cardTop)
        assertEquals(Color(0xFF0B1220), palette.cardBottom)
        assertEquals(Color(0xFF1E293B), palette.cardBorder)
        assertEquals(Color(0xFF111A2E), palette.elevated)
        assertEquals(Color(0xFF1E293B), palette.hairline)
        // The ink and the accent.
        assertEquals(Color(0xFFF1F5F9), palette.text)
        assertEquals(Color(0xFF94A3B8), palette.muted)
        assertEquals(Color(0xFF64748B), palette.faint)
        assertEquals(Color(0xFF38BDF8), palette.accent)
        assertEquals(Color(0xFF3B82F6), palette.accentDeep)
        assertEquals(Color(0xFFF1F5F9), palette.onAccent)
        assertEquals(Color(0xFF050912), palette.onTone)
        // The inset surfaces and the one filled ramp.
        assertEquals(Color(0xFF10304C), palette.tile)
        assertEquals(Color(0xFF0E1A2E), palette.tileDeep)
        assertEquals(Color(0xFF0D1728), palette.heroTop)
        assertEquals(Color(0xFF0B1220), palette.heroBottom)
        assertEquals(Color(0xFF34D399), palette.running)
        assertEquals(Color(0xFFFBBF24), palette.warning)
        assertEquals(Color(0xFFF87171), palette.error)
        assertEquals(Color(0xFF1D4ED8), palette.gradientStart)
        assertEquals(Color(0xFF0E7490), palette.gradientEnd)
    }

    @Test
    fun theDarkBackdropIsTheFlatNearBlackCanvas() {
        // 1.4.4 painted one colour, so both stops are the same and the room is
        // as dark at the bottom as at the top.
        assertEquals(DeepBluePalette.backdrop.first(), DeepBluePalette.backdrop.last())
        assertTrue(luminance(DeepBluePalette.backdrop.first()) < 0.01)
        assertTrue(luminance(DeepBluePalette.chrome) < 0.01)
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
            // Whatever the theme, the card's own outline is a hairline over the
            // glass - dim enough to outline every tile instead of lighting it.
            assertTrue(luminance(over(palette.cardBorder, card)) < 0.25)
        }
    }

    /**
     * LIGHT is daylight, one step down (versionCode 37): the top of its backdrop
     * is still clearly a bright sky - not the dark room - and no longer the
     * #00ACE6 cyan that read as glare on a handset.
     */
    @Test
    fun theLightBackdropIsDaylightWithoutTheGlare() {
        val backdrop = OceanGlassPalette.backdrop
        val top = luminance(backdrop.first())
        assertTrue("the light backdrop's top is not daylight", top > 0.10)
        assertTrue("the light backdrop's top is still a glare", top < 0.20)
        // It ran cyan (#00ACE6, luminance ~0.35) before this build.
        assertTrue("the light backdrop did not come down a step", top < 0.25)
        // It still darkens as it goes down the window, and it is still blue.
        assertEquals(3, backdrop.size)
        assertTrue(luminance(backdrop[0]) > luminance(backdrop[1]))
        assertTrue(luminance(backdrop[1]) > luminance(backdrop[2]))
        backdrop.forEach { stop ->
            assertTrue(stop.blue > stop.red && stop.blue > stop.green)
        }
        // The dark room is untouched by any of this.
        assertTrue(luminance(DeepBluePalette.backdrop.first()) < 0.01)
    }

    @Test
    fun theLightRoomKeepsItsChipsOnDarkGlass() {
        val palette = OceanGlassPalette
        // The card is the same navy glass as before, not a white card: the white
        // figures on it keep the contrast they were drawn for.
        assertEquals(Color(0xFF08183E).copy(alpha = 0.68f), palette.cardTop)
        assertEquals(Color(0xFF08183E).copy(alpha = 0.68f), palette.cardBottom)
        assertEquals(Color(0xFF7CC8F5).copy(alpha = 0.38f), palette.cardBorder)
        assertTrue(luminance(cardOnBackdrop(palette)) < 0.06)
        assertTrue(luminance(palette.text) > 0.85)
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
}
