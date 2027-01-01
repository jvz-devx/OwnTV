package tv.own.owntv.features.look

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import tv.own.owntv.ui.look.LookChoice

/** The keys of the remote. START and END are the arrows to the start and the end of a line of text. */
enum class LookKey { UP, DOWN, START, END, OK, BACK }

/**
 * What the page that chooses a look does with the keys. It has the strip with the options over an example of the app, or
 * that example alone. Nothing here draws or waits; see [LookChooserPage].
 *
 * [onLook] gets every look that has to be shown: at once for a press, and for a held key only when it has come to rest,
 * so its picture is made once and not for every value it passes.
 */
@Stable
class LookChooser(look: LookChoice, example: LookExample = LookExample.HOME, private val onLook: (LookChoice) -> Unit) {
    /** What the strip shows. While a key is held it is ahead of the picture. */
    var look by mutableStateOf(look)
        private set
    var option by mutableStateOf(LookOption.PATTERN)
        private set
    var example by mutableStateOf(example)
        private set

    /** The example is on the screen alone. */
    var isFull by mutableStateOf(false)
        private set

    /** The keys of the example alone are on the screen. */
    var hasBar by mutableStateOf(false)
        private set
    var isClosed by mutableStateOf(false)
        private set

    /** Goes up with every key that did something, for what has to wait for the last one. */
    var presses by mutableIntStateOf(0)
        private set

    /** The picture still has to follow the strip. */
    var isAhead = false
        private set

    var previewOnly = false
        private set

    fun preview() {
        previewOnly = true
        isFull = true
        hasBar = true
    }

    fun press(key: LookKey, isHeld: Boolean = false) {
        // Holding one of these is still one press.
        if (isHeld && (key == LookKey.OK || key == LookKey.BACK)) return
        presses++
        if (isFull) pressInFull(key) else pressInStrip(key, isHeld)
    }

    private fun pressInStrip(key: LookKey, isHeld: Boolean) {
        when (key) {
            LookKey.UP -> go(-1)
            LookKey.DOWN -> go(1)
            LookKey.START -> change(-1, isHeld)
            LookKey.END -> change(1, isHeld)
            LookKey.OK -> {
                settle()
                isFull = true
                hasBar = true
            }
            LookKey.BACK -> {
                settle()
                isClosed = true
            }
        }
    }

    private fun pressInFull(key: LookKey) {
        when (key) {
            LookKey.START -> example.next(-1)?.let { example = it }
            LookKey.END -> example.next(1)?.let { example = it }
            LookKey.OK, LookKey.BACK -> if (previewOnly) isClosed = true else isFull = false
            LookKey.UP, LookKey.DOWN -> Unit
        }
        hasBar = isFull
    }

    private fun go(by: Int) {
        settle()
        LookOption.entries.getOrNull(option.ordinal + by)?.takeIf { it.isOpen(look) }?.let { option = it }
    }

    private fun change(by: Int, isHeld: Boolean) {
        val place = option.placeIn(look) + by
        if (place !in 0 until option.size) return
        look = option.at(place, look)
        isAhead = true
        if (!isHeld) settle()
    }

    /** The picture follows the strip. For a held key that has come to rest. */
    fun settle() {
        if (!isAhead) return
        isAhead = false
        onLook(look)
    }

    /** No key for a while: nothing lies over the example any more. */
    fun hideBar() {
        hasBar = false
    }

    companion object {
        /** So long after the last repeat of a held key the picture follows. */
        const val REST_MS = 140L

        /** So long after the last key the bar goes. */
        const val BAR_MS = 4_000L
    }
}
