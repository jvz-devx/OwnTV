package tv.own.owntv.ui.stage

import android.view.KeyEvent
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer

/** Tilt only on the way up. At rest the artwork is square to the screen again for the flight to details. */
internal fun Modifier.posterFrame(lift: PictureLift, shape: Shape, growth: Float = PictureLift.GROWS): Modifier =
    graphicsLayer {
        val up = lift.up
        scaleX = 1f + growth * up
        scaleY = scaleX
        transformOrigin = TransformOrigin(0.5f, PictureLift.STILL)
        this.shape = shape
        clip = true
        val tilt = 4f * up * (1f - up)
        cameraDistance = 16f * density
        rotationY = when (lift.direction) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> 3f * tilt
            KeyEvent.KEYCODE_DPAD_LEFT -> -3f * tilt
            else -> 0f
        }
        rotationX = when (lift.direction) {
            KeyEvent.KEYCODE_DPAD_DOWN -> -2f * tilt
            KeyEvent.KEYCODE_DPAD_UP -> 2f * tilt
            else -> 0f
        }
    }.drawWithCache {
        val width = size.width
        val light = Brush.linearGradient(
            listOf(Color.Transparent, Color.White.copy(alpha = 0.09f), Color.Transparent),
            start = Offset(width * 0.32f, 0f),
            end = Offset(width * 0.68f, width * 0.06f),
        )
        onDrawWithContent {
            drawContent()
            val progress = lift.glint
            if (progress > 0f && progress < 1f) {
                val direction = if (lift.direction == KeyEvent.KEYCODE_DPAD_LEFT || lift.direction == KeyEvent.KEYCODE_DPAD_UP) -1f else 1f
                translate(left = direction * (2f * progress - 1f) * width) { drawRect(light) }
            }
        }
    }
