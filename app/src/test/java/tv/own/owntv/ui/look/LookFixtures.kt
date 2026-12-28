package tv.own.owntv.ui.look

import androidx.compose.ui.graphics.Color
import java.io.File
import tv.own.owntv.ui.theme.StagePalette

/** The accents of the app: in the dark theme and in the light one. */
internal val ACCENTS = listOf(
    0xFF52DBC8 to 0xFF006B5E, 0xFF6FB0FF to 0xFF1565C0, 0xFFCBBEFF to 0xFF5B45C9, 0xFF6FDB94 to 0xFF1B6B3F, 0xFFFFB95C to 0xFF8A5100,
).map { (dark, light) -> dark.toInt() to light.toInt() }

internal fun paletteOf(isLight: Boolean): StagePalette = if (isLight) StagePalette.Light else StagePalette.Dark

internal fun tokensOf(isLight: Boolean, accent: Pair<Int, Int> = ACCENTS.first()) =
    LookTokens(paletteOf(isLight), Color(if (isLight) accent.second else accent.first))

internal val DARK = tokensOf(isLight = false)

internal val PATTERNS = LookPattern.entries - LookPattern.NONE

/** The accent or one of the hues, with every second color and strength. */
internal fun choicesOf(pattern: LookPattern, hues: List<LookHue?> = LookHue.entries + null): List<LookChoice> =
    hues.flatMap { hue ->
        (LookHue.entries + null).flatMap { second -> LookStrength.entries.map { LookChoice(pattern, hue, second, it) } }
    }

internal fun asset(name: String): ByteArray = File("src/main/assets/look/$name").readBytes()

/** The picture of [choice] on [screen] as ARGB, the way the app makes it. */
internal fun painted(choice: LookChoice, tokens: LookTokens, screen: LookScreen, half: Boolean = false): IntArray {
    val picture = choice.pattern.spotOn(screen)!!.picture
    val shape = LookShape.read(asset(if (tokens.isLight) picture.light else picture.dark))
    val grain = if (tokens.isLight) picture.lightGrain else picture.darkGrain
    val column = if (picture.column > 0) 148 to 596 else 0 to 0
    val parts = lookParts(LookRequest(picture, choice, tokens, column.first, column.second), shape.width)
    val width = if (half) shape.width / 2 else shape.width
    val out = IntArray(width * if (half) shape.height / 2 else shape.height)
    LookPainter().paint(shape, parts, grain?.let { asset("grain.tile") }, grain?.let(LookPainter::gainOf), half, {}) { first, count, pixels ->
        pixels.copyInto(out, first * width, 0, count * width)
    }
    return out
}
