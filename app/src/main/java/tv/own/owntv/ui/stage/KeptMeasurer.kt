package tv.own.owntv.ui.stage

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

private class KeptMeasurer(val fonts: FontFamily.Resolver, val density: Density, val direction: LayoutDirection) {
    val measurer = TextMeasurer(fonts, density, direction, cacheSize = 400)
}

private var kept: KeptMeasurer? = null

/**
 * A measurer for text that is drawn by hand. It is the same one on every page and keeps what it has laid out, because
 * a page mostly opens with the same names as the last time. For the main thread.
 */
@Composable
internal fun rememberKeptMeasurer(): TextMeasurer {
    val fonts = LocalFontFamilyResolver.current
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    return remember(fonts, density, direction) {
        val same = kept?.takeIf { it.fonts === fonts && it.density == density && it.direction == direction }
        (same ?: KeptMeasurer(fonts, density, direction).also { kept = it }).measurer
    }
}
