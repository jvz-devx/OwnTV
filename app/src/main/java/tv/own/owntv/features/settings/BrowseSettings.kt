package tv.own.owntv.features.settings

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import tv.own.owntv.core.settings.ChNavLimits
import tv.own.owntv.core.settings.SettingsRepository

/**
 * The few settings a page with a list reads. Apart from [SettingsViewModel], which needs half the app to be made: the
 * first page after a start does not have to wait for that. Always followed, so a page has them in its first frame.
 */
class BrowseSettings(settings: SettingsRepository, scope: CoroutineScope) {
    val chNavEnabled: StateFlow<Boolean> = settings.chNavEnabled.stateIn(scope, SharingStarted.Eagerly, true)
    val chNavUpSkip: StateFlow<Int> = settings.chNavUpSkip.stateIn(scope, SharingStarted.Eagerly, ChNavLimits.DEFAULT_SKIP)
    val chNavDownSkip: StateFlow<Int> = settings.chNavDownSkip.stateIn(scope, SharingStarted.Eagerly, ChNavLimits.DEFAULT_SKIP)

    val rememberLastLive: StateFlow<Boolean> = settings.rememberLastLive.stateIn(scope, SharingStarted.Eagerly, false)
    val rememberLastMovies: StateFlow<Boolean> = settings.rememberLastMovies.stateIn(scope, SharingStarted.Eagerly, false)
    val rememberLastSeries: StateFlow<Boolean> = settings.rememberLastSeries.stateIn(scope, SharingStarted.Eagerly, false)
}
