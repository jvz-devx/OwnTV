package tv.own.owntv.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import tv.own.owntv.core.theme.AccentColor

/** What is kept between two rows must be the same object, and never the one of another font, size or colour. */
class StageTokensTest {

    private fun style(font: FontFamily = FontFamily.SansSerif, size: Float = 24f, weight: Int = 500, spacing: TextUnit = TextUnit.Unspecified) =
        textStyleOf(font, size, weight, spacing)

    @Test
    fun `a text style is made once, and each part of it makes another one`() {
        val first = style()
        assertEquals(TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 24.mpxSp, fontWeight = FontWeight(500)), first)
        assertEquals(FontFamily.Monospace, style(font = FontFamily.Monospace).fontFamily)
        assertEquals(30.mpxSp, style(size = 30f).fontSize)
        assertEquals("a small size is drawn halfway back up to 22", 20.mpxSp, style(size = 18f).fontSize)
        assertEquals(FontWeight(700), style(weight = 700).fontWeight)
        assertEquals(2.sp, style(spacing = 2.sp).letterSpacing)
        assertSame(first, style())
    }

    @Test
    fun `an accent is made once, and follows the colours and the theme`() {
        val teal = ownTvColors(isDark = true, accent = AccentColor.TEAL)
        val red = ownTvColors(isDark = true, accent = AccentColor.TEAL, customAccent = "#FF0000")
        val dark = StagePalette.Dark
        val onPage = accentOf(dark, teal)
        val onFocus = accentOf(dark.onFocus, teal)
        assertEquals(StageAccent(teal.primary, dark.focusInk, dark.focusFill, teal.onPrimary), onPage)
        assertEquals(StageAccent(dark.focusInk, dark.focusInk, dark.focusFill, dark.focusFill), onFocus)
        assertSame("a focused row between two others does not push it out", onPage, accentOf(dark, teal))
        assertSame(onFocus, accentOf(dark.onFocus, teal))
        assertEquals(red.primary, accentOf(dark, red).accent)
        assertEquals(StagePalette.Light.focusFill, accentOf(StagePalette.Light, red).focus)
    }
}
