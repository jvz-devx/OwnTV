package tv.own.owntv.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/**
 * Ends the typing in a field once the keyboard is gone. The TV keyboard keeps the Back press that closes it, so
 * the field itself never hears of it: it stayed open for typing and held on to the arrows, with no way to the
 * results below it.
 *
 * It only acts on a keyboard that was seen first. On a TV that does not report its keyboard at all, the field
 * is left with Up and Down instead.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EndTypingWithKeyboard(editing: Boolean, end: () -> Unit) {
    val onEnd by rememberUpdatedState(end)
    // A keyboard that lets Back through (a real one, plugged in): that press only ends the typing.
    BackHandler(enabled = editing) { onEnd() }
    val measured = when (LocalTvImeMetrics.current.source) {
        TvImeMetrics.Source.IME_INSET, TvImeMetrics.Source.VISIBLE_FRAME -> true
        TvImeMetrics.Source.NONE, TvImeMetrics.Source.ESTIMATE -> false
    }
    val open = WindowInsets.isImeVisible || measured
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(editing, open) {
        when {
            !editing -> seen = false
            open -> seen = true
            seen -> {
                // A keyboard that changes its page or language can be gone for a moment.
                delay(KEYBOARD_GONE_MS)
                seen = false
                onEnd()
            }
        }
    }
}

private const val KEYBOARD_GONE_MS = 150L
