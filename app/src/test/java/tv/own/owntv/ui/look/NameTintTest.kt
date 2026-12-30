package tv.own.owntv.ui.look

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NameTintTest {
    @Test
    fun `the text is readable on both tones of every hue, in both themes`() {
        val names = (0..400).map { "name $it" }
        assertEquals(LookHue.entries.toSet(), names.map(::hueOf).toSet())
        for (name in names) for (isLight in listOf(false, true)) {
            val tint = nameTint(name, isLight)
            for (ground in listOf(tint.fill, tint.second)) assertTrue("${hueOf(name)} $isLight", contrast(tint.ink, ground) >= 5.5f)
        }
    }

    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }
}
