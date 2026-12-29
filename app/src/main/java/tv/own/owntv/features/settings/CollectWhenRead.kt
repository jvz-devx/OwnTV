package tv.own.owntv.features.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Like collectAsStateWithLifecycle, but it starts with the first use of the value. For a page that names all its
 * settings at the top and shows a few of them: every one that is followed costs time when the page opens.
 */
@Composable
internal fun <T> StateFlow<T>.collectWhenRead(): State<T> {
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return remember(this, scope, lifecycle) { StateWhenRead(this, scope, lifecycle) }
}

internal class StateWhenRead<T>(private val flow: StateFlow<T>, private val scope: CoroutineScope, private val lifecycle: Lifecycle) : State<T> {
    private var latest by mutableStateOf(flow.value)
    private var isFollowed = false

    override val value: T get() {
        if (!isFollowed) {
            isFollowed = true
            scope.launch { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { flow.collect { latest = it } } }
        }
        return latest
    }
}
