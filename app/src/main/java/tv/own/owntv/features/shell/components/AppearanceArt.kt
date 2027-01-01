package tv.own.owntv.features.shell.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.LookPattern
import tv.own.owntv.ui.look.LookStrength
import tv.own.owntv.ui.look.color
import tv.own.owntv.ui.look.previewColor
import tv.own.owntv.ui.stage.pageMotionMs
import kotlin.math.cos
import kotlin.math.sin

/** Lightweight swatches. Only the full-screen example starts the actual live renderer. */
@Composable
internal fun AppearanceArt(choice: LookChoice, accent: Color, modifier: Modifier, animate: Boolean = false) {
    val first = remember(choice, accent) { if (choice.hue == null) accent else choice.previewColor() }
    val second = remember(choice, first) { choice.second?.color(false) ?: lerp(first, Color.White, 0.4f) }
    val ms = pageMotionMs(6200)
    val wave = if (animate && choice.moves && ms > 0) {
        rememberInfiniteTransition(label = "preview").animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(ms, easing = LinearEasing), RepeatMode.Reverse),
            label = "drift",
        )
    } else null
    Box(modifier.graphicsLayer {
        val t = wave?.value ?: 0f
        scaleX = 1f + 0.09f * t
        scaleY = scaleX
        translationX = -size.width * t * 0.035f
    }.drawWithCache {
        val strength = when (choice.strength) {
            LookStrength.CALM -> 0.62f
            LookStrength.NORMAL -> 0.88f
            LookStrength.STRONG -> 1f
        }
        val origin = Offset(422f, 85f)
        val halo = Brush.radialGradient(listOf(first.copy(alpha = 0.38f), second.copy(alpha = 0.18f), Color.Transparent), origin, 245f)
        val flare = Brush.radialGradient(listOf(Color.White, first, second, Color.Transparent), Offset(425f, 145f), 191f)
        val ink = Brush.linearGradient(listOf(first, second, first), Offset(185f, 170f), Offset(614f, 18f))
        val lines = when (choice.pattern) {
            LookPattern.FLOW -> List(42) { i ->
                val t = i.toFloat()
                Path().apply {
                    moveTo(-30f, 160f + t)
                    cubicTo(182f, -90f + t * 4f, 262f, 302f - t * 2f, 405f, 90f + t * 2f)
                    cubicTo(501f, -60f + t * 3f, 560f, -12f + t * 5f, 655f, 80f + t)
                }
            }
            LookPattern.SILK -> List(54) { i ->
                val t = i.toFloat()
                Path().apply {
                    moveTo(40f, -110f + t * 2f)
                    cubicTo(320f, 322f - t * 4f, 390f, -94f + t * 4f, 638f, 232f - t * 6f)
                }
            }
            else -> emptyList()
        }
        val glass = Brush.horizontalGradient(listOf(Color.Transparent, first.copy(alpha = 0.15f), second.copy(alpha = 0.58f), first), 0f, 18f)
        onDrawBehind {
            drawRect(if (choice.pattern == LookPattern.NONE) Color.Black else Color(0xff08101d))
            scale(size.width / 600f, size.height / 200f, pivot = Offset.Zero) {
                if (choice.pattern != LookPattern.NONE) drawRect(halo, size = Size(600f, 200f), alpha = strength)
                when (choice.pattern) {
                    LookPattern.FLOW -> lines.forEachIndexed { i, path ->
                        drawPath(path, ink, alpha = strength * (0.56f + 0.34f * cos(i * 0.36f)), style = Stroke(if (i % 7 == 0) 2.4f else 1.15f))
                    }
                    LookPattern.SILK -> lines.forEachIndexed { i, path ->
                        val sheen = sin(i * 0.12f)
                        drawPath(path, ink, alpha = strength * (0.045f + 0.3f * sheen * sheen * sheen * sheen), style = Stroke(3.5f))
                    }
                    LookPattern.GLOW -> {
                        drawRect(flare, size = Size(600f, 200f), alpha = strength)
                        drawCircle(Color(0xff0a0c15), 153f, Offset(426f, 208f))
                        drawCircle(ink, 154f, Offset(426f, 208f), alpha = strength, style = Stroke(3.5f))
                    }
                    LookPattern.RIBBED -> repeat(34) { i ->
                        val top = 60f + 77f * sin(i * 0.27f)
                        translate(left = i * 18f) {
                            drawRect(glass, Offset(0f, top), Size(18f, 220f), alpha = strength * 0.88f)
                            drawRect(glass, Offset(0f, -28f), Size(18f, top + 28f), alpha = strength * 0.22f)
                        }
                    }
                    LookPattern.RINGS -> repeat(12) { i ->
                        drawCircle(ink, 50f + i * 15f, Offset(440f, 206f),
                            alpha = strength * (0.6f + 0.38f * sin(i * 1.6f)), style = Stroke(if (i % 3 == 0) 10f else 3f))
                    }
                    LookPattern.NONE -> Unit
                }
            }
        }
    })
}
