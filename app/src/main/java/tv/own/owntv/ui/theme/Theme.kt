package tv.own.owntv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import tv.own.owntv.ui.look.AppearancePreset
import tv.own.owntv.ui.look.accentSeed
import androidx.tv.material3.ColorScheme
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import androidx.tv.material3.lightColorScheme
import tv.own.owntv.core.theme.AccentColor
import tv.own.owntv.core.theme.AnimationLevel
import tv.own.owntv.core.theme.AppFontFamily
import tv.own.owntv.core.theme.PopupFontScale
import tv.own.owntv.core.theme.PopupSizeScale
import tv.own.owntv.core.theme.ThemeMode
import tv.own.owntv.ui.look.LocalLook
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.on

/**
 * Available OwnTV themes. Persisted via DataStore and selectable from Settings → Theme.
 * SYSTEM follows the platform dark/light setting.
 */
enum class ThemeMode { SYSTEM, DARK, LIGHT }

/** Map the resolved OwnTV tokens onto a tv-material3 M3 [ColorScheme]. */
private fun schemeFrom(c: OwnTVColors): ColorScheme =
    if (c.isDark) {
        darkColorScheme(
            primary = c.primary,
            onPrimary = c.onPrimary,
            primaryContainer = c.primaryContainer,
            onPrimaryContainer = c.onPrimaryContainer,
            secondary = c.secondary,
            onSecondary = c.onSecondary,
            secondaryContainer = c.secondaryContainer,
            onSecondaryContainer = c.onSecondaryContainer,
            tertiary = c.tertiary,
            onTertiary = c.onTertiary,
            tertiaryContainer = c.tertiaryContainer,
            onTertiaryContainer = c.onTertiaryContainer,
            background = c.background,
            onBackground = c.onSurface,
            surface = c.surface,
            onSurface = c.onSurface,
            surfaceVariant = c.surfaceContainerHigh,
            onSurfaceVariant = c.onSurfaceVariant,
            border = c.outline,
            error = c.favorite,
        )
    } else {
        lightColorScheme(
            primary = c.primary,
            onPrimary = c.onPrimary,
            primaryContainer = c.primaryContainer,
            onPrimaryContainer = c.onPrimaryContainer,
            secondary = c.secondary,
            onSecondary = c.onSecondary,
            secondaryContainer = c.secondaryContainer,
            onSecondaryContainer = c.onSecondaryContainer,
            tertiary = c.tertiary,
            onTertiary = c.onTertiary,
            tertiaryContainer = c.tertiaryContainer,
            onTertiaryContainer = c.onTertiaryContainer,
            background = c.background,
            onBackground = c.onSurface,
            surface = c.surface,
            onSurface = c.onSurface,
            surfaceVariant = c.surfaceContainerHigh,
            onSurfaceVariant = c.onSurfaceVariant,
            border = c.outline,
            error = c.favorite,
        )
    }

@Composable
fun OwnTVTheme(
    themeMode: ThemeMode,
    accent: AccentColor,
    systemInDarkTheme: Boolean,
    customAccent: String = "",
    animationLevel: AnimationLevel = AnimationLevel.FULL,
    mainFontFamily: AppFontFamily = AppFontFamily.PLUS_JAKARTA_SANS,
    popupFontFamily: AppFontFamily = AppFontFamily.PLUS_JAKARTA_SANS,
    popupFontSizePercent: Int = PopupFontScale.DEFAULT,
    popupSizePercent: Int = PopupSizeScale.DEFAULT,
    look: LookChoice = LookChoice(),
    automaticAccent: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> systemInDarkTheme
    }

    val follows = automaticAccent ?: (customAccent.isBlank() && accent == AccentColor.TEAL)
    val seed = remember(follows, look, customAccent) { appliedSeed(look, customAccent, follows) }
    val colors = remember(useDark, accent, seed) { ownTvColors(useDark, accent, seed) }
    val palette = remember(colors, look) { appearancePalette(colors, look) }

    CompositionLocalProvider(
        LocalAutomaticAccent provides follows,
        LocalOwnTVColors provides colors,
        LocalStagePalette provides palette,
        LocalAnimationLevel provides animationLevel,
        LocalMainFontFamily provides mainFontFamily.asComposeFamily(),
        LocalPopupFontFamily provides popupFontFamily.asComposeFamily(),
        LocalPopupFontScaleFactor provides PopupFontScale.factor(popupFontSizePercent),
        LocalPopupSizeScaleFactor provides PopupSizeScale.factor(popupSizePercent),
        LocalLook provides look,
    ) {
        MaterialTheme(
            colorScheme = schemeFrom(colors),
            typography = ownTVTypography(LocalMainFontFamily.current),
            content = content,
        )
    }
}

/** Convenience accessor: `OwnTVTheme.colors.primary`. */
object OwnTVTheme {
    val colors: OwnTVColors
        @Composable
        @ReadOnlyComposable
        get() = LocalOwnTVColors.current
}

internal val LocalAutomaticAccent = staticCompositionLocalOf { true }

/** The color the accent comes from with [look]; blank is the accent that was chosen by name. The previews of looks use it too. */
internal fun appliedSeed(look: LookChoice, customAccent: String, follows: Boolean): String =
    if (follows) look.accentSeed() ?: customAccent else customAccent

internal fun appearancePalette(colors: OwnTVColors, look: LookChoice): StagePalette {
    val base = (if (colors.isDark) StagePalette.Dark else StagePalette.Light).on(look.pattern)
    val black = colors.isDark && look == AppearancePreset.BLACK.look
    return base.copy(
        page = if (black) Color.Black else base.page,
        panel = if (black) Color(0xff090a0d) else base.panel,
        focusFill = if (colors.isDark) lerp(colors.primary, Color.White, 0.40f)
            else lerp(colors.primary, Color.Black, 0.40f),
    )
}
