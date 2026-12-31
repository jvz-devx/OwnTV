@file:OptIn(ExperimentalCoroutinesApi::class)

package tv.own.owntv.features.downloads

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

/**
 * The rows [load] gives for the active profile; null until they are in, and again from the moment another
 * profile comes into use.
 *
 * [keepMs] after the last page stopped looking they are forgotten. A lock can close and a profile can change
 * while nobody looks, so the next page waits for rows that were checked then. The view model outlives the page
 * and would otherwise show the old ones first.
 */
internal fun <T> Flow<Long>.rowsPerProfile(
    scope: CoroutineScope,
    keepMs: Long = 5_000,
    load: (profileId: Long) -> Flow<List<T>>,
): StateFlow<List<T>?> =
    flatMapLatest { pid ->
        flow {
            emit(null)
            emitAll(if (pid < 0) flowOf(emptyList()) else load(pid))
        }
    }.stateIn(scope, SharingStarted.WhileSubscribed(keepMs, replayExpirationMillis = 0), null)

/**
 * [load] from its start, and all over again on each of these changes. For rows whose reader remembers what it
 * looked up, as core's `withoutSealed` does with the category of a channel.
 */
internal fun <T> Flow<*>.loadsAgain(load: () -> Flow<T>): Flow<T> = flatMapLatest { load() }
