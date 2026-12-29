package tv.own.owntv.features.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.R
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.model.HeroKind
import tv.own.owntv.core.model.HomeRow
import tv.own.owntv.core.trending.TrendingAvailability
import tv.own.owntv.features.home.displayLabel
import tv.own.owntv.features.home.displayTitle
import tv.own.owntv.features.home.settingsDescription
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.stageText

/**
 * Settings › Layout › Home screen: the Home rows (shown or hidden, from top to bottom as Home shows them; the
 * focused row's Hide / Move / Mode in the panel, Hold OK = Move), then Keep watching and Android TV home.
 * Trending stands at its own place between them, but Home decides where that is, so it cannot be moved. Nor can
 * New episodes, which goes wherever Keep watching goes.
 */
@Composable
fun HomeSettingsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val vm: HomeSettingsViewModel = koinViewModel()
    val settingsVm: SettingsViewModel = koinViewModel()
    val config by vm.config.collectAsStateWithLifecycle()
    val trendingAvailability by vm.trendingAvailability.collectAsStateWithLifecycle()
    val heroPreviewEnabled by vm.heroPreviewEnabled.collectAsStateWithLifecycle()
    val androidTvHomeEnabled by settingsVm.androidTvHomeEnabled.collectAsStateWithLifecycle()
    val tvHomeRefresh by settingsVm.tvHomeRefresh.collectAsStateWithLifecycle()
    val trendingStatus = trendingStatusText(hidden = HomeRow.TRENDING in config.hidden, availability = trendingAvailability)
    val newEpisodesRow by vm.newEpisodesRow.collectAsStateWithLifecycle()
    val rows = homeSettingsRows(config)
    // Core's rows and New episodes.
    val rowCount = rows.size + 1

    val rowsFocus = remember { FocusRequester() }
    val actionsFocus = remember { FocusRequester() }
    val rowFocus = remember { HomeRow.entries.associateWith { FocusRequester() } }
    // The row being moved with ▲ ▼ (Hold OK, or Move in the panel); OK or Back ends it.
    var moving by remember { mutableStateOf<HomeRow?>(null) }
    // The row whose actions the panel shows while focus is in them.
    var acting by remember { mutableStateOf<HomeRow?>(null) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { rowsFocus.requestFocus() } }

    val ok = stringResource(R.string.common_ok)
    val back = stringResource(R.string.common_back)
    val layout = stringResource(R.string.settings_group_layout)
    StageFullPage(
        parents = listOf(layout),
        title = stringResource(R.string.settings_home_screen),
        count = pluralStringResource(R.plurals.settings_home_row_count, rowCount, rowCount),
        onBack = onBack,
        modifier = modifier,
        rowsFocus = rowsFocus,
        handleBack = moving == null,
    ) {
        StageSettingsHeading(stringResource(R.string.settings_sections), rowCount, first = true)
        val hiddenNote = stringResource(R.string.settings_hidden_sections)
        rows.forEach { row ->
            key(row) {
                val movable = row != HomeRow.TRENDING
                val hidden = row in config.hidden
                val liveMode = when (row) {
                    HomeRow.RECENT_CHANNELS -> config.recentLiveMode
                    HomeRow.FAVORITE_CHANNELS -> config.favoriteLiveMode
                    else -> null
                }
                val focus = rowFocus.getValue(row)
                val startMove: () -> Unit = { moving = row; acting = null; runCatching { focus.requestFocus() } }
                val actions = listOfNotNull(
                    StageAction(
                        if (hidden) OwnTVIcon.PLAY_CIRCLE else OwnTVIcon.EYE_OFF,
                        stringResource(if (hidden) R.string.settings_home_show_row else R.string.settings_home_hide_row),
                        { vm.setRowHidden(row, !hidden) },
                    ),
                    if (movable) StageAction(OwnTVIcon.MOVE, stringResource(R.string.settings_home_move_row), startMove) else null,
                    liveMode?.let { mode -> StageAction(OwnTVIcon.GRID, mode.displayLabel(), { vm.setLiveRowMode(row, mode.toggled()) }) },
                )
                val isMoving = moving == row
                val title = row.displayTitle()
                val hiddenWord = stringResource(R.string.settings_hidden)
                StageSettingRow(
                    icon = row.icon,
                    title = title,
                    desc = when {
                        !movable -> trendingStatus
                        hidden -> listOfNotNull(hiddenWord, liveMode?.displayLabel()).joinToString(dotSeparator())
                        else -> row.settingsDescription()
                    },
                    value = SettingValue.Custom {
                        Text(
                            if (hidden) hiddenWord else stringResource(R.string.settings_home_shown),
                            style = stageText(22, 700),
                            color = if (hidden) StageColors.Dim else StageColors.Text,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    },
                    onClick = { if (isMoving) moving = null else { acting = row; runCatching { actionsFocus.requestFocus() } } },
                    onLongClick = startMove.takeIf { movable },
                    marked = isMoving,
                    keepPanel = acting == row,
                    help = SettingHelp(
                        title = title,
                        text = row.settingsDescription() + "\n" + hiddenNote,
                        hints = if (isMoving) {
                            listOf("▲ ▼" to stringResource(R.string.content_move), ok to stringResource(R.string.settings_done))
                        } else {
                            listOfNotNull(
                                HorizontalDirection.END.arrow(LocalLayoutDirection.current) to stringResource(R.string.settings_key_actions),
                                (stringResource(R.string.content_key_hold_ok) to stringResource(R.string.content_move)).takeIf { movable },
                                back to layout,
                            )
                        },
                        extra = { if (!isMoving) StageActionColumn(actions, focus, actionsFocus) },
                    ),
                    modifier = Modifier
                        .focusRequester(focus)
                        .focusProperties { if (!isMoving) end = actionsFocus }
                        .onFocusChanged { if (it.isFocused) acting = null }
                        .onPreviewKeyEvent { e ->
                            if (!isMoving) return@onPreviewKeyEvent false
                            val up = when (e.key) {
                                Key.DirectionUp -> true
                                Key.DirectionDown -> false
                                else -> return@onPreviewKeyEvent e.key == Key.DirectionLeft || e.key == Key.DirectionRight
                            }
                            if (e.type == KeyEventType.KeyDown) vm.move(row, up)
                            true
                        },
                )
                if (row == HomeRow.HERO) NewEpisodesRow(newEpisodesRow, layout) { vm.setNewEpisodesRow(!newEpisodesRow) }
            }
        }

        StageSettingsHeading(stringResource(R.string.settings_keep_watching), 4)
        HomeSwitchRow(OwnTVIcon.LIVE_TV, R.string.settings_live_keep_watching, R.string.settings_live_keep_watching_description, config.heroIncludeLive) {
            vm.setHeroInclude(HeroKind.LIVE, !config.heroIncludeLive)
        }
        HomeSwitchRow(OwnTVIcon.MOVIES, R.string.settings_movies_keep_watching, R.string.settings_movies_keep_watching_description, config.heroIncludeMovies) {
            vm.setHeroInclude(HeroKind.MOVIES, !config.heroIncludeMovies)
        }
        HomeSwitchRow(OwnTVIcon.SERIES, R.string.settings_series_keep_watching, R.string.settings_series_keep_watching_description, config.heroIncludeSeries) {
            vm.setHeroInclude(HeroKind.SERIES, !config.heroIncludeSeries)
        }
        HomeSwitchRow(OwnTVIcon.PLAY, R.string.settings_hero_preview, R.string.settings_hero_preview_description, heroPreviewEnabled) {
            vm.setHeroPreviewEnabled(!heroPreviewEnabled)
        }

        StageSettingsHeading(stringResource(R.string.settings_android_tv_home), if (androidTvHomeEnabled) 2 else 1)
        HomeSwitchRow(OwnTVIcon.HISTORY, R.string.settings_android_tv_home, R.string.settings_android_tv_home_description, androidTvHomeEnabled) {
            settingsVm.setAndroidTvHomeEnabled(!androidTvHomeEnabled)
        }
        if (androidTvHomeEnabled) {
            val refreshTitle = stringResource(R.string.settings_refresh_now)
            val refreshValue = when (tvHomeRefresh) {
                SettingsViewModel.TvHomeRefresh.REFRESHING -> SettingValue.Action(stringResource(R.string.settings_rebuilding))
                SettingsViewModel.TvHomeRefresh.DONE -> SettingValue.Action(stringResource(R.string.settings_done_check))
                else -> null
            }
            val refreshDesc = stringResource(R.string.settings_refresh_description)
            StageSettingRow(
                icon = OwnTVIcon.REFRESH,
                title = refreshTitle,
                desc = refreshDesc,
                value = refreshValue,
                onClick = { if (tvHomeRefresh == SettingsViewModel.TvHomeRefresh.IDLE) settingsVm.refreshAndroidTvHome() },
                help = SettingHelp(refreshTitle, refreshDesc, hints = settingHints(null, pinnable = false)),
            )
        }
    }
    SettingsBackHandler(enabled = moving != null) { moving = null }
}

/** The row of new episodes: shown or hidden, as the rows around it, but it has no place of its own to move to. */
@Composable
private fun NewEpisodesRow(shown: Boolean, layout: String, onToggle: () -> Unit) {
    val focus = remember { FocusRequester() }
    val actionsFocus = remember { FocusRequester() }
    var acting by remember { mutableStateOf(false) }
    val title = stringResource(R.string.home_row_new_episodes)
    val description = stringResource(R.string.home_row_new_episodes_description)
    val hiddenWord = stringResource(R.string.settings_hidden)
    val action = StageAction(
        if (shown) OwnTVIcon.EYE_OFF else OwnTVIcon.PLAY_CIRCLE,
        stringResource(if (shown) R.string.settings_home_hide_row else R.string.settings_home_show_row),
        onToggle,
    )
    StageSettingRow(
        icon = OwnTVIcon.SERIES,
        title = title,
        desc = if (shown) description else hiddenWord,
        value = SettingValue.Custom {
            Text(
                if (shown) stringResource(R.string.settings_home_shown) else hiddenWord,
                style = stageText(22, 700),
                color = if (shown) StageColors.Text else StageColors.Dim,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        },
        onClick = { acting = true; runCatching { actionsFocus.requestFocus() } },
        keepPanel = acting,
        help = SettingHelp(
            title = title,
            text = description + "\n" + stringResource(R.string.home_row_new_episodes_place),
            hints = listOf(
                HorizontalDirection.END.arrow(LocalLayoutDirection.current) to stringResource(R.string.settings_key_actions),
                stringResource(R.string.common_back) to layout,
            ),
            extra = { StageActionColumn(listOf(action), focus, actionsFocus) },
        ),
        modifier = Modifier
            .focusRequester(focus)
            .focusProperties { end = actionsFocus }
            .onFocusChanged { if (it.isFocused) acting = false },
    )
}

@Composable
private fun HomeSwitchRow(icon: OwnTVIcon, titleRes: Int, descRes: Int, on: Boolean, onClick: () -> Unit) {
    val title = stringResource(titleRes)
    val desc = stringResource(descRes)
    val value = SettingValue.Switch(on)
    StageSettingRow(
        icon = icon,
        title = title,
        desc = desc,
        value = value,
        onClick = onClick,
        help = settingHelp(null, title, desc, value, pinnable = false),
    )
}

private val HomeRow.icon: OwnTVIcon get() = when (this) {
    HomeRow.TRENDING -> OwnTVIcon.STAR
    HomeRow.HERO -> OwnTVIcon.PLAY_CIRCLE
    HomeRow.LIVE_SPORTS -> OwnTVIcon.SPORTS
    HomeRow.RECENT_CHANNELS -> OwnTVIcon.LIVE_TV
    HomeRow.FAVORITE_CHANNELS -> OwnTVIcon.FAVORITE
    HomeRow.FAVORITE_MOVIES -> OwnTVIcon.MOVIES
    HomeRow.FAVORITE_SERIES -> OwnTVIcon.SERIES
    HomeRow.CONTINUE_MOVIES -> OwnTVIcon.MOVIES
    HomeRow.CONTINUE_SERIES -> OwnTVIcon.SERIES
    HomeRow.TMDB_POPULAR, HomeRow.TMDB_TOP_RATED, HomeRow.TMDB_NEW -> OwnTVIcon.STAR
}

@Composable
private fun trendingStatusText(hidden: Boolean, availability: TrendingAvailability): String = when {
    hidden -> stringResource(R.string.settings_trending_status_off)
    availability == TrendingAvailability.Building -> stringResource(R.string.settings_trending_status_building)
    availability == TrendingAvailability.MetadataDisabled -> stringResource(R.string.settings_trending_status_metadata_disabled)
    availability == TrendingAvailability.NoVodScope -> stringResource(R.string.settings_trending_status_no_vod)
    availability == TrendingAvailability.Failed -> stringResource(R.string.settings_trending_status_failed)
    availability == TrendingAvailability.WaitingForSync -> stringResource(R.string.settings_trending_status_waiting)
    availability is TrendingAvailability.BelowThreshold && availability.matched == 0 -> stringResource(
        R.string.settings_trending_status_no_matches,
    )
    availability is TrendingAvailability.BelowThreshold -> pluralStringResource(
        R.plurals.settings_trending_status_below_threshold,
        availability.matched,
        availability.matched,
    )
    availability is TrendingAvailability.Showing && availability.refreshFailed -> pluralStringResource(
        R.plurals.settings_trending_status_showing_refresh_failed,
        availability.count,
        availability.count,
    )
    availability is TrendingAvailability.Showing -> pluralStringResource(
        R.plurals.settings_trending_status_showing,
        availability.count,
        availability.count,
    )
    else -> stringResource(R.string.settings_trending_status_waiting)
}
