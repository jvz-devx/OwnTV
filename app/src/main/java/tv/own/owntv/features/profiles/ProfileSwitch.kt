package tv.own.owntv.features.profiles

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingCommand
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch

/**
 * Runs [forget] each time another profile comes into use. The view models live as long as the app, so what one
 * profile left open or typed would otherwise be there for the next one. Below zero no profile is chosen yet.
 */
internal fun CoroutineScope.onProfileSwitch(activeProfileId: Flow<Long>, forget: () -> Unit) {
    launch { activeProfileId.filter { it >= 0L }.distinctUntilChanged().drop(1).collect { forget() } }
}

/**
 * Kept like `WhileSubscribed(5_000)`, so a page that opens again has its last value in the first frame, but never
 * the value of another profile: that one is let go when the profile changes, also while no page looks at it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun keptForProfile(profileId: Flow<Long>): SharingStarted = SharingStarted { pages ->
    profileId.distinctUntilChanged().flatMapLatest {
        flow {
            emit(SharingCommand.STOP_AND_RESET_REPLAY_CACHE)
            emitAll(SharingStarted.WhileSubscribed(5_000).command(pages))
        }
    }
}
