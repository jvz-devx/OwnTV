package tv.own.owntv.features.shell

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs [publish] for the profile in use and again for each one switched to. After a start it first waits
 * [startDelayMs]: the launcher still has the rows of last time, and writing them again reads the same
 * watch history as Home, at the moment Home is loading. A switch of profile ends that wait at once.
 * Below zero no profile is chosen yet.
 */
internal suspend fun Flow<Long>.publishLauncherRows(startDelayMs: Long, publish: suspend (Long) -> Unit) {
    val profiles = distinctUntilChanged().filter { it >= 0L }
    val first = profiles.first()
    withTimeoutOrNull(startDelayMs) { profiles.first { it != first } }
    profiles.collect { publish(it) }
}
