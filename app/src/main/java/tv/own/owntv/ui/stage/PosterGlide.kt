package tv.own.owntv.ui.stage

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.util.lerp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import tv.own.owntv.ui.theme.StageRadii

/**
 * The poster of a show on its way from the list to the page of that show, which takes the place of the list. A film has
 * a page over the list and its poster flies there and back ([PosterFlight]). Here the list is gone by then, so what is
 * needed of the card is kept before it goes, and the poster only flies one way.
 */
@Stable
internal class PosterGlide {
    private var picture by mutableStateOf<Bitmap?>(null)
    private var from = Rect.Zero

    /** Where the page has its poster. Null until that has been laid out. */
    private var to by mutableStateOf<Rect?>(null)
    private var way by mutableFloatStateOf(0f)
    private var alpha by mutableFloatStateOf(0f)
    private var isUp by mutableStateOf(false)
    private var isThere by mutableStateOf(false)

    /** The poster of the page waits for the one that flies. */
    private val target = Modifier
        .onPlaced { if (picture != null) to = it.boundsInRoot().takeIf { place -> place.width > 0f && place.height > 0f } }
        .graphicsLayer { this.alpha = if (isUp) 0f else 1f }

    /** Takes what the card of [spot] shows, just before its list goes. Without a picture or a place nothing flies. */
    fun take(spot: PosterSpot?) {
        drop()
        val place = spot?.place?.takeIf(LayoutCoordinates::isAttached)?.boundsInRoot() ?: return
        if (place.width <= 0f || place.height <= 0f) return
        from = place
        picture = spot.picture?.takeUnless { it.isRecycled }
    }

    /** This is the poster of the page. */
    fun asTarget(): Modifier = target

    /** The poster of the page has its own picture now. */
    fun shown() { isThere = true }

    fun drop() {
        picture = null
        to = null
        way = 0f
        alpha = 0f
        isUp = false
        isThere = false
    }

    private suspend fun fly() {
        if (picture == null) return
        try {
            // A page without room for its poster has no place for it.
            val goal = withTimeoutOrNull(PLACE_WAITS_MS) { snapshotFlow { to }.first { it != null } } ?: return
            isUp = true
            alpha = 1f
            glide(posterGlideMs(from, goal), latest = SLOW) { way = it }
            // The page loads the same picture, in its own size.
            withTimeoutOrNull(PICTURE_WAITS_MS) { snapshotFlow { isThere }.first { it } }
            isUp = false
            glide(LAND_MS) { alpha = 1f - it }
        } finally {
            drop()
        }
    }

    /** Draws it over the pages, which are [modifier] in size. [show] is the one that is open, or null for the list. */
    @Composable
    fun Over(show: Any?, moves: Boolean, modifier: Modifier) {
        LaunchedEffect(show, moves) { if (show != null && moves) fly() else drop() }
        val picture = picture ?: return
        val shader = remember(picture) { ImageShader(picture.asImageBitmap()) }
        val brush = remember(shader) { ShaderBrush(shader) }
        val matrix = remember { Matrix() }
        val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
        Box(
            modifier.onPlaced { place[0] = it }.graphicsLayer { }.drawBehind {
                val goal = to
                if (alpha <= 0f || goal == null) return@drawBehind
                val own = place[0]?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero
                val now = between(from, goal, way).translate(-own)
                shader.fit(picture, now, matrix)
                drawRoundRect(brush, now.topLeft, now.size, CornerRadius(StageRadii.Poster.toPx()), alpha = alpha)
            },
        )
    }

    private companion object {
        const val PLACE_WAITS_MS = 400L
        const val PICTURE_WAITS_MS = 600L
        const val LAND_MS = 90
        const val SLOW = 3f
    }
}

/** Fills [place] with [picture], cut off where the shape is another one. */
private fun Shader.fit(picture: Bitmap, place: Rect, matrix: Matrix) {
    val zoom = max(place.width / picture.width, place.height / picture.height)
    matrix.reset()
    matrix.setScale(zoom, zoom)
    matrix.postTranslate(place.left + (place.width - picture.width * zoom) / 2, place.top + (place.height - picture.height * zoom) / 2)
    setLocalMatrix(matrix)
}

internal fun between(from: Rect, to: Rect, way: Float): Rect =
    Rect(lerp(from.left, to.left, way), lerp(from.top, to.top, way), lerp(from.right, to.right, way), lerp(from.bottom, to.bottom, way))

/** A poster from the far side takes a little longer than its neighbor, as with that of a film. */
internal fun posterGlideMs(from: Rect, to: Rect): Int {
    val far = (to.center - from.center).getDistance()
    return lerp(340f, 440f, (far / (to.width * 6f)).coerceIn(0f, 1f)).roundToInt()
}
