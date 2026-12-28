package tv.own.owntv.ui.look

import androidx.compose.ui.graphics.Color
import java.io.File
import kotlin.math.floor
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

/** The picture of [choice] on [screen] as ARGB, the way the app makes it, with the page around its pieces. */
internal fun painted(choice: LookChoice, tokens: LookTokens, screen: LookScreen, half: Boolean = false): IntArray {
    val spot = choice.pattern.spotOn(screen)!!
    val whole = spot.picture
    if (whole.pieces.size == 1) return painted(choice, tokens, spot, whole, half)
    val out = IntArray(whole.width * whole.height) { tokens.page }
    for (piece in whole.pieces) {
        val pixels = painted(choice, tokens, spot, piece, half = false)
        for (y in 0 until piece.height) pixels.copyInto(out, (piece.top + y) * whole.width + piece.left, y * piece.width, (y + 1) * piece.width)
    }
    return out
}

private fun painted(choice: LookChoice, tokens: LookTokens, spot: LookSpot, picture: LookPicture, half: Boolean): IntArray {
    val shape = LookShape.read(asset(if (tokens.isLight) picture.light else picture.dark))
    val grain = if (tokens.isLight) picture.lightGrain else picture.darkGrain
    val column = if (picture.column > 0) 148 to 596 else 0 to 0
    val parts = lookParts(LookRequest(picture, choice, tokens, column.first, column.second, spot.lower), shape.width)
    val width = if (half) shape.width / 2 else shape.width
    val out = IntArray(width * if (half) shape.height / 2 else shape.height)
    LookPainter().paint(shape, parts, grain?.let { asset("grain.tile") }, grain?.let(LookPainter::gainOf), half, picture.left, picture.top + spot.lower, {}) { first, count, pixels ->
        pixels.copyInto(out, first * width, 0, count * width)
    }
    return out
}

/** A texture with a straight line between its pixels, the way the graphics chip reads it. */
internal fun readTexture(texture: IntArray, width: Int, height: Int, u: Float, v: Float): List<Float> {
    val x = u * width - 0.5f
    val y = v * height - 0.5f
    val left = floor(x).toInt()
    val top = floor(y).toInt()
    fun at(column: Int, row: Int, shift: Int) = (texture[row.coerceIn(0, height - 1) * width + column.coerceIn(0, width - 1)] shr shift and 1023).toFloat()
    fun mix(a: Float, b: Float, share: Float) = a + (b - a) * share
    return listOf(0, 10, 20).map { shift ->
        mix(mix(at(left, top, shift), at(left + 1, top, shift), x - left), mix(at(left, top + 1, shift), at(left + 1, top + 1, shift), x - left), y - top)
    }
}
