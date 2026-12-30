package tv.own.owntv.ui.components

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.layout.LayoutCoordinates
import kotlinx.coroutines.currentCoroutineContext
import tv.own.owntv.ui.stage.PageMotion
import tv.own.owntv.ui.stage.PosterSpot

/**
 * How a page over the app comes in and goes: first its background over the old page, and only then its text, so two texts
 * never lie through each other. A page that fades its own parts provides one of these around the page and reads it there;
 * any other page is faded as a whole over a flat color. Without the layer it all stays 1: the page is simply there.
 */
@Stable
internal class PageScene(
    /** The card the page was opened from. Its poster flies to the page. */
    val poster: PosterSpot? = null,
    val fliesIn: Boolean = poster != null,
) {
    /** How much there is of the background. */
    var cover by mutableFloatStateOf(1f)

    /** The same for the text, and for the poster of the page, which waits for the one that flies. */
    var text by mutableFloatStateOf(1f)
    var art by mutableFloatStateOf(1f)

    /** How far the text is below its place, from 1 to 0. */
    var rise by mutableFloatStateOf(0f)

    /** The movement is over: time for what costs work and can wait. */
    var isIn by mutableStateOf(true)

    /** Where the page has its poster. */
    var place: LayoutCoordinates? = null

    /** The page closes with Back. Everything else that closes it goes somewhere else, and there is no way back to show. */
    var goesBack = false

    /** Nothing of it is there yet. */
    fun prepare() {
        cover = 0f
        text = 0f
        art = 0f
        rise = 1f
        isIn = false
    }

    fun arrive() {
        cover = 1f
        text = 1f
        art = 1f
        rise = 0f
        isIn = true
    }

    companion object {
        // Milliseconds from the start. The text begins when the old page is gone.
        const val COVER = 130f
        const val TEXT_FROM = 120f
        const val TEXT = 220f

        /** The way out. */
        const val TEXT_OUT = 80f
        const val COVER_OUT_FROM = 50f
        const val COVER_OUT = 150f

        /** The poster on the card has its marks on it. They come up while the one that flew fades away. */
        const val LAND = 80f
    }
}

/** For the page that is opened inside it. */
internal val LocalPageScene = staticCompositionLocalOf<PageScene?> { null }

/** How far a part is that starts at [from] and takes [length]. */
internal fun partOf(ms: Float, from: Float, length: Float): Float = ((ms - from) / length).coerceIn(0f, 1f)

/**
 * Calls [step] on every frame with the milliseconds of the movement so far, until it says that it is done. Unlike glide it
 * never hurries to the end: a poster that flies would jump then. A late frame makes it take a little longer.
 */
internal suspend fun steadily(step: (Float) -> Boolean) {
    val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
    var done = 0f
    var last = 0L
    var goesOn = true
    while (goesOn) withFrameNanos { frame ->
        done += if (last == 0L) PageMotion.FIRST_FRAME_NANOS.toFloat() else (frame - last).coerceIn(0L, PageMotion.LONGEST_FRAME_NANOS).toFloat()
        last = frame
        goesOn = step(if (scale <= 0f) Float.MAX_VALUE else done / 1_000_000f / scale)
    }
}
