package tv.own.owntv.features.groups

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/** How long the content of the group before may stay when the new group has nothing to replace it with. */
private const val MAX_WAIT_MS = 1_000L

/**
 * Which group the content on screen belongs to. A paged list keeps its old items until the first page of the
 * new group is in, so what goes with those items (the scroll, the row that was last in focus) has to wait too,
 * or the old list jumps just before it is replaced.
 */
internal class ShownKey<K>(private var shown: K) {
    private var waitingFor: K = shown
    private var before: Any? = null

    /**
     * [content] is the loaded list itself: another instance means new items are in. [waited] ends the wait without
     * one, which is what a group with the same items or none at all gives. Not while [loading]: a slow list is
     * still the old one on screen, however long it takes.
     */
    fun of(selected: K, content: Any, waited: Boolean, loading: Boolean = false): K {
        if (selected != waitingFor) {
            waitingFor = selected
            before = content
        }
        if (shown != selected && (content !== before || (waited && !loading))) shown = selected
        return shown
    }

    /** True while [selected] has not yet replaced the group before it. */
    fun isWaiting(selected: K): Boolean = shown != selected
}

/** [selected] once the items of that group are on screen, and the group before it until then. [loading]: the list is being read. */
@Composable
internal fun <K> rememberShownKey(selected: K, content: Any, loading: Boolean = false): K {
    val shown = remember { ShownKey(selected) }
    var waited by remember(selected) { mutableStateOf(false) }
    val result = shown.of(selected, content, waited, loading)
    if (shown.isWaiting(selected)) {
        LaunchedEffect(selected) {
            delay(MAX_WAIT_MS)
            if (shown.isWaiting(selected)) waited = true
        }
    }
    return result
}
