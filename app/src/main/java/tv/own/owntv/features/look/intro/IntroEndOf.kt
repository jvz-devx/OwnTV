package tv.own.owntv.features.look.intro

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.combine
import org.koin.compose.koinInject
import tv.own.owntv.core.database.dao.FavoriteDao
import tv.own.owntv.core.model.HomeRow
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.settings.SettingsRepository

/** What the app opens on for [profile], once its settings have been read; until then the most likely page. */
@Composable
internal fun rememberProfileEnd(profile: Long): IntroEnd {
    val settings = koinInject<SettingsRepository>()
    val favorites = koinInject<FavoriteDao>()
    val end = remember(profile, settings, favorites) {
        combine(
            settings.startupMode(profile), settings.liveView, settings.homeConfig(profile), favorites.count(profile, MediaType.LIVE),
        ) { startup, view, home, count -> introEndOf(startup, view, count > 0 && HomeRow.FAVORITE_CHANNELS in home.visibleOrder) }
    }
    return end.collectAsStateWithLifecycle(IntroEnd.HOME).value
}
