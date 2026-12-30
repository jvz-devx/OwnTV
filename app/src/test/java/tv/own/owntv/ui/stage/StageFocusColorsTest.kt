package tv.own.owntv.ui.stage

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.ui.theme.StagePalette

class StageFocusColorsTest {

    @Test
    fun `poster label focus palette flips to exact dark and light focus ink and fill`() {
        val darkFocused = StagePalette.Dark.onFocus
        assertTrue(darkFocused.focused)
        assertEquals(Color(0xFF15130D), darkFocused.focusInk)
        assertEquals(Color(0xFFF3E8D0), darkFocused.focusFill)

        val lightFocused = StagePalette.Light.onFocus
        assertTrue(lightFocused.focused)
        assertEquals(Color(0xFFF7F2E6), lightFocused.focusInk)
        assertEquals(Color(0xFF1B2723), lightFocused.focusFill)
    }

    @Test
    fun `untitled artwork placeholder switches to focus dim in both themes`() {
        assertEquals(Color(0xFF86908D), placeholderIconColor(StagePalette.Dark, focused = false))
        assertEquals(Color(0xFF5A5341), placeholderIconColor(StagePalette.Dark, focused = true))
        assertEquals(Color(0xFF5A5341), placeholderIconColor(StagePalette.Dark.onFocus, focused = true))

        assertEquals(Color(0xFF6B7671), placeholderIconColor(StagePalette.Light, focused = false))
        assertEquals(Color(0xFFB9C2BC), placeholderIconColor(StagePalette.Light, focused = true))
        assertEquals(Color(0xFFB9C2BC), placeholderIconColor(StagePalette.Light.onFocus, focused = true))
    }

    @Test
    fun `still background follows focus inversion in both dark and light themes`() {
        assertEquals(Color(0xFF0F1518), stageStillBackOf(StagePalette.Dark, focused = false))
        assertEquals(Color(0xFF15130D).copy(alpha = 0.06f), stageStillBackOf(StagePalette.Dark, focused = true))
        assertEquals(Color(0xFF15130D).copy(alpha = 0.06f), stageStillBackOf(StagePalette.Dark.onFocus, focused = true))

        assertEquals(Color(0xFF0C1814).copy(alpha = 0.06f), stageStillBackOf(StagePalette.Light, focused = false))
        assertEquals(Color(0xFF0F1518), stageStillBackOf(StagePalette.Light, focused = true))
        assertEquals(Color(0xFF0F1518), stageStillBackOf(StagePalette.Light.onFocus, focused = true))
    }
}
