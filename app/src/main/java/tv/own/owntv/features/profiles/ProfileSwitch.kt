package tv.own.owntv.features.profiles

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * Runs [forget] each time another profile comes into use. The view models live as long as the app, so what one
 * profile left open or typed would otherwise be there for the next one. Below zero no profile is chosen yet.
 */
internal fun CoroutineScope.onProfileSwitch(activeProfileId: Flow<Long>, forget: () -> Unit) {
    launch { activeProfileId.filter { it >= 0L }.distinctUntilChanged().drop(1).collect { forget() } }
}
