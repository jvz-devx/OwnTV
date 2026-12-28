package tv.own.owntv.ui.components

import androidx.compose.runtime.withFrameNanos

/** How many frames in a row the focus must stay before it counts as held, and how many to try for. */
private const val HELD_FRAMES = 3
private const val MOST_FRAMES = 30

/**
 * Gives the focus with [request] and sees to it that it stays: [has] says whether it is there. True once it is.
 *
 * One request is not enough where what had the focus goes away in the same moment, such as a button that turns into
 * a field. Its going takes the focus from the whole page, also when that was already given to something else. The
 * next request then only wakes the page up, which puts the focus on what had it last and not on what asked.
 */
internal suspend fun holdFocus(
    has: () -> Boolean,
    nextFrame: suspend () -> Unit = { withFrameNanos { } },
    request: () -> Unit,
): Boolean {
    var held = 0
    repeat(MOST_FRAMES) {
        // What asks for the focus may only be drawn from the next frame on; until then a request throws.
        if (has()) held++ else { held = 0; runCatching(request) }
        if (held >= HELD_FRAMES) return true
        nextFrame()
    }
    return has()
}
