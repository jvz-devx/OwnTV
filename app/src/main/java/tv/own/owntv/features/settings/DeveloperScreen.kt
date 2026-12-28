package tv.own.owntv.features.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.R
import tv.own.owntv.features.more.LibraryPageFrame
import tv.own.owntv.ui.components.OwnTVIcon

/**
 * Maintainer-only tools, opened from Library › Developer (as on the phone). Reached only when
 * BuildConfig.DEV_TOOLS is set, so R8 removes this screen from every published APK; English by the
 * same rule.
 */
@Composable
fun DeveloperScreen(
    /** What going into the page from the Library's column focuses. */
    entry: FocusRequester,
) {
    val vm: HomeSettingsViewModel = koinViewModel()
    val devRebuild by vm.devRebuild.collectAsStateWithLifecycle()

    LibraryPageFrame(
        title = "Developer",
        hints = listOf(
            stringResource(R.string.common_ok) to stringResource(R.string.content_key_select),
            stringResource(R.string.common_back) to stringResource(R.string.nav_library),
        ),
    ) {
        StageSettingRow(
            icon = OwnTVIcon.SHARE,
            title = "Rebuild Now Trending",
            desc = "Forces a fresh TMDB trending download for every playlist, ignoring the multi-day fetch timer.",
            value = if (devRebuild == HomeSettingsViewModel.DevRebuildState.STARTED) SettingValue.Action(stringResource(R.string.settings_rebuilding)) else null,
            onClick = { vm.rebuildTrendingNow() },
            modifier = Modifier.focusRequester(entry),
        )
    }
}
