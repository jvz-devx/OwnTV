package tv.own.owntv.features.shell.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import java.util.Locale
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.features.look.LOOK_SEARCH_NAMES
import tv.own.owntv.features.look.labelRes
import tv.own.owntv.ui.look.LocalLook
import tv.own.owntv.core.i18n.SupportedLocales
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.theme.AccentColor
import tv.own.owntv.core.theme.AnimationLevel
import tv.own.owntv.core.theme.AppFontFamily
import tv.own.owntv.core.theme.ThemeMode
import tv.own.owntv.features.look.intro.introGoal
import tv.own.owntv.features.settings.AccentSwatches
import tv.own.owntv.features.settings.LanguageSettingsViewModel
import tv.own.owntv.features.settings.SettingValue
import tv.own.owntv.features.settings.SettingWords
import tv.own.owntv.features.settings.SettingsViewModel
import tv.own.owntv.features.settings.StageSettingRow
import tv.own.owntv.features.settings.VIDEO_QUICK_ROWS
import tv.own.owntv.features.settings.lock.SettingsLockState
import tv.own.owntv.features.settings.lock.SettingsPinViewModel
import tv.own.owntv.features.settings.settingHelp
import tv.own.owntv.features.settings.settingWords
import tv.own.owntv.features.settings.videoGroupCount
import tv.own.owntv.features.settings.videoGroupOf
import tv.own.owntv.features.settings.videoQuickBinding
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.longPressMenuGuard
import tv.own.owntv.ui.components.trapAllFocusExit
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.labelRes
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.primary
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/*
 * The rows of each group of Settings, as data: the page draws them, Quick shows the pinned ones among them.
 * One function per group. A single one for all of them had reached the JVM's 64 KB method limit.
 */

internal class RootRow(
    val key: String,
    val icon: OwnTVIcon,
    val title: String,
    val desc: String? = null,
    val chip: String? = null,
    /** Set only where the key does not say whether the row opens a page (see [showChevron]). */
    val chevron: Boolean? = null,
    /** Drawn above this row, starting a part of its group. */
    val heading: String? = null,
    /** What the row shows at its end when the chip alone does not say (a switch). */
    val value: SettingValue? = null,
    /** What the search finds it by as well, besides its name. */
    val searchWords: List<String> = emptyList(),
    /** Called when it gets the focus: OK may come next. */
    val onFocus: (() -> Unit)? = null,
    val onClick: () -> Unit,
) {
    /** An arrow promises a page, so only the rows that open one carry it: those with a [SettingsTab] key. */
    val showChevron: Boolean get() = chevron ?: key.startsWith("tab_")
}

/** What the rows of App need beside the view model, shared with search and the popups. */
internal class SettingsAppState(val autoStart: AutoStartSettingsState, val lock: SettingsLockState, val lockVm: SettingsPinViewModel)

/** The rows of [group]. Quick, Profile and the Video player's groups have none here: their pages build their own. */
@Composable
internal fun settingsRows(group: SettingsGroup, vm: SettingsViewModel, ui: SettingsUi, look: SettingsLook, app: SettingsAppState): List<RootRow> = when (group) {
    SettingsGroup.SOURCES -> sourceRows(vm, ui)
    SettingsGroup.APPEARANCE -> appearanceRows(vm, ui, look)
    SettingsGroup.LAYOUT -> layoutRows(vm, ui)
    SettingsGroup.CONTENT -> contentRows(ui)
    SettingsGroup.APP -> appRows(vm, ui, app)
    else -> emptyList()
}

@Composable
private fun sourceRows(vm: SettingsViewModel, ui: SettingsUi): List<RootRow> {
    val epgOffset by vm.epgOffsetMinutes.collectAsStateWithLifecycle()
    val reminderMode by vm.reminderMode.collectAsStateWithLifecycle()
    val reminderLead by vm.reminderLeadMinutes.collectAsStateWithLifecycle()
    val guideDays by vm.guideDaysToKeep.collectAsStateWithLifecycle()
    val catchupChannels by vm.catchupChannelCount.collectAsStateWithLifecycle()
    val catchupTz by vm.catchupTimezone.collectAsStateWithLifecycle()
    val catchupOffset by vm.catchupOffsetMinutes.collectAsStateWithLifecycle()
    val playlistSources by vm.sources.collectAsStateWithLifecycle()
    val catchupOverrides = playlistSources.count { it.catchupTimezone != null }
    return listOfNotNull(
        RootRow(
            SettingsTab.SOURCES.rowKey, OwnTVIcon.PLAYLIST,
            heading = stringResource(R.string.settings_sources_title),
            title = stringResource(R.string.settings_playlists), desc = stringResource(R.string.settings_playlists_description),
            onClick = { ui.open(SettingsTab.SOURCES) },
        ),
        RootRow(
            SettingsTab.EPG.rowKey, OwnTVIcon.EPG,
            title = stringResource(R.string.settings_epg_sources), desc = stringResource(R.string.settings_epg_sources_nav_description),
            onClick = { ui.open(SettingsTab.EPG) },
        ),
        // The guide's own settings, under a divider of their own: they tune the guide, they are not
        // sources, and sitting straight under the two source lists they read as if they were.
        RootRow(
            "epg_offset", OwnTVIcon.EPG,
            heading = stringResource(R.string.settings_part_guide_catchup),
            title = stringResource(R.string.content_epg_time_offset),
            desc = stringResource(R.string.settings_epg_offset_root_description),
            chip = epgShiftLabel(epgOffset),
            onClick = { ui.open(SettingsDialog.EPG_OFFSET, "epg_offset") },
        ),
        RootRow(
            "reminders", OwnTVIcon.BELL,
            title = stringResource(R.string.settings_reminders),
            desc = stringResource(R.string.settings_reminders_description),
            chip = stringResource(reminderModeLabelRes(reminderMode)),
            onClick = { ui.open(SettingsDialog.REMINDERS, "reminders") },
        ),
        RootRow(
            "reminder_lead", OwnTVIcon.CLOCK,
            title = stringResource(R.string.settings_reminder_lead),
            desc = stringResource(R.string.settings_reminder_lead_description),
            chip = tv.own.owntv.features.live.reminderLeadText(reminderLead),
            onClick = { ui.open(SettingsDialog.REMINDER_LEAD, "reminder_lead") },
        ),
        // How far ahead the guide is stored. Global rather than per-source: it is one horizon that
        // every feed is trimmed to, so it sits beside the other guide-wide setting, not inside a feed.
        RootRow(
            "guide_days", OwnTVIcon.EPG,
            title = stringResource(R.string.settings_epg_guide_days),
            chip = pluralStringResource(R.plurals.settings_epg_guide_days_value, guideDays, guideDays),
            onClick = { ui.open(SettingsDialog.GUIDE_DAYS, "guide_days") },
        ),
        // Sits with the EPG offset, not with Playback: both answer "the guide/archive clock is wrong",
        // and a user fixing one almost always looks at the other next.
        RootRow(
            "catchup", OwnTVIcon.CATCHUP,
            title = stringResource(R.string.settings_catchup),
            desc = if (catchupChannels > 0) pluralStringResource(R.plurals.settings_catchup_supported, catchupChannels, catchupChannels)
                else stringResource(R.string.settings_catchup_unavailable),
            chip = when (catchupTz) {
                SettingsRepository.CatchupTimezone.AUTOMATIC -> stringResource(R.string.settings_catchup_timezone_automatic)
                SettingsRepository.CatchupTimezone.DEVICE -> stringResource(R.string.settings_device)
                SettingsRepository.CatchupTimezone.MANUAL -> utcOffsetLabel(catchupOffset)
            },
            onClick = { ui.open(SettingsDialog.CATCHUP, "catchup") },
        ),
        if (playlistSources.isNotEmpty()) RootRow(
            "catchup_sources", OwnTVIcon.CATCHUP,
            title = stringResource(R.string.settings_catchup_timezone_per_playlist),
            desc = stringResource(R.string.settings_catchup_timezone_per_playlist_description),
            chip = if (catchupOverrides == 0) stringResource(R.string.common_off)
                else pluralStringResource(R.plurals.settings_live_preroll_overrides, catchupOverrides, catchupOverrides),
            onClick = { ui.open(SettingsDialog.CATCHUP_SOURCES, "catchup_sources") },
        ) else null,
    )
}

@Composable
private fun appearanceRows(vm: SettingsViewModel, ui: SettingsUi, look: SettingsLook): List<RootRow> {
    val accent by vm.accent.collectAsStateWithLifecycle()
    val customAccent by vm.customAccent.collectAsStateWithLifecycle()
    val animationLevel by vm.animationLevel.collectAsStateWithLifecycle()
    val weatherEnabled by vm.weatherEnabled.collectAsStateWithLifecycle()
    return listOf(
        RootRow(
            "theme", OwnTVIcon.THEME,
            title = stringResource(R.string.settings_theme), desc = stringResource(R.string.settings_theme_description),
            chip = themeLabel(look.themeMode),
            onClick = { ui.open(SettingsDialog.THEME, "theme") },
        ),
        RootRow(
            "accent", OwnTVIcon.PALETTE,
            title = stringResource(R.string.settings_accent), desc = stringResource(R.string.settings_accent_description),
            chip = if (customAccent.isNotBlank()) customAccent.uppercase() else stringResource(accent.labelRes),
            onClick = { ui.open(SettingsDialog.ACCENT, "accent") },
        ),
        RootRow(
            "look_pattern", OwnTVIcon.IMAGE,
            title = stringResource(R.string.settings_look_pattern), desc = stringResource(R.string.settings_look_pattern_line),
            chip = stringResource(LocalLook.current.pattern.labelRes),
            chevron = true,
            searchWords = LOOK_SEARCH_NAMES.map { stringResource(it) } + stringResource(R.string.settings_look_search_words).split(',').map(String::trim),
            onFocus = look.onNearBackground,
            onClick = { look.onChooseBackground(ui.placeOf("look_pattern")) },
        ),
        RootRow(
            INTRODUCTION_ROW, OwnTVIcon.PLAY,
            title = stringResource(R.string.settings_look_intro), desc = stringResource(R.string.settings_look_intro_line),
            chevron = true,
            onClick = look.onOpenIntroduction,
        ),
        RootRow(
            "fonts", OwnTVIcon.TEXT_SIZE,
            title = stringResource(R.string.settings_font_customization),
            desc = stringResource(R.string.settings_font_customization_description),
            chip = stringResource(R.string.common_percent, look.font.sizePercent),
            onClick = { ui.open(SettingsTab.FONTS) },
        ),
        RootRow(
            "popup_size", OwnTVIcon.ZOOM,
            title = stringResource(R.string.settings_popup_size),
            desc = stringResource(R.string.settings_popup_size_description),
            chip = stringResource(R.string.common_percent, look.font.popupSizePercent),
            onClick = { ui.open(SettingsDialog.POPUP_SIZE, "popup_size") },
        ),
        RootRow(
            "ui_zoom", OwnTVIcon.ZOOM,
            title = stringResource(R.string.settings_ui_zoom), desc = stringResource(R.string.settings_ui_zoom_description),
            chip = stringResource(R.string.common_percent, look.zoomPercent),
            onClick = { ui.open(SettingsDialog.ZOOM, "ui_zoom") },
        ),
        RootRow(
            "animations", OwnTVIcon.MOTION,
            title = stringResource(R.string.settings_animations), desc = stringResource(R.string.settings_animations_description),
            chip = stringResource(animationLevel.labelRes),
            onClick = { ui.open(SettingsDialog.ANIMATIONS, "animations") },
        ),
        RootRow(
            SettingsTab.WEATHER.rowKey, OwnTVIcon.WEATHER,
            title = stringResource(R.string.settings_weather),
            desc = stringResource(R.string.settings_weather_description_root),
            chip = if (weatherEnabled) stringResource(R.string.common_on) else stringResource(R.string.common_off),
            onClick = { ui.open(SettingsTab.WEATHER) },
        ),
    )
}

@Composable
private fun layoutRows(vm: SettingsViewModel, ui: SettingsUi): List<RootRow> {
    val liveView by vm.liveView.collectAsStateWithLifecycle()
    val chNavEnabled by vm.chNavEnabled.collectAsStateWithLifecycle()
    return listOf(
        RootRow(
            "live_opens_in", OwnTVIcon.LIVE_TV,
            title = stringResource(R.string.settings_live_opens_in),
            desc = stringResource(R.string.settings_live_opens_in_description),
            chip = stringResource(liveViewLabelRes(liveView)),
            onClick = { ui.open(SettingsDialog.LIVE_OPENS_IN, "live_opens_in") },
        ),
        RootRow(
            "browsing_lists", OwnTVIcon.LIST_GRID,
            title = stringResource(R.string.settings_browsing_lists), desc = stringResource(R.string.settings_browsing_description),
            chevron = true,
            onClick = { ui.open(SettingsTab.BROWSING) },
        ),
        RootRow(
            SettingsTab.HOME.rowKey, OwnTVIcon.HOME,
            title = stringResource(R.string.settings_home_root), desc = stringResource(R.string.settings_home_root_description),
            onClick = { ui.open(SettingsTab.HOME) },
        ),
        RootRow(
            SettingsTab.CONTENT_MENUS.rowKey, OwnTVIcon.MENU,
            title = stringResource(R.string.settings_content_menus_title),
            desc = stringResource(R.string.settings_content_menus_description),
            onClick = { ui.open(SettingsTab.CONTENT_MENUS) },
        ),
        RootRow(
            SettingsTab.CH_NAV.rowKey, OwnTVIcon.CH_NAV,
            title = stringResource(R.string.settings_ch_paging), desc = stringResource(R.string.settings_ch_paging_description),
            chip = if (chNavEnabled) stringResource(R.string.common_on) else stringResource(R.string.common_off),
            onClick = { ui.open(SettingsTab.CH_NAV) },
        ),
    )
}

@Composable
private fun contentRows(ui: SettingsUi): List<RootRow> {
    val settings = koinInject<SettingsRepository>()
    val scope = rememberCoroutineScope()
    val onlineLyrics by settings.onlineLyrics.collectAsStateWithLifecycle(true)
    val onlineCovers by settings.onlineCovers.collectAsStateWithLifecycle(true)
    val audioBackKeepsPlaying by settings.audioBackKeepsPlaying.collectAsStateWithLifecycle(true)
    return listOf(
        RootRow(
            SettingsTab.CUSTOMIZE.rowKey, OwnTVIcon.SORT,
            title = stringResource(R.string.settings_customize), desc = stringResource(R.string.settings_customize_nav_description),
            onClick = { ui.open(SettingsTab.CUSTOMIZE) },
        ),
        RootRow(
            SettingsTab.METADATA.rowKey, OwnTVIcon.IMAGE,
            title = stringResource(R.string.settings_tmdb), desc = stringResource(R.string.settings_metadata_root_description),
            onClick = { ui.open(SettingsTab.METADATA) },
            // Two services feed the library's details: TMDB (posters, plots, cast) and TheIntroDB (skip
            // times). Each has its own screen under one heading.
            heading = stringResource(R.string.settings_heading_metadata),
        ),
        RootRow(
            SettingsTab.THEINTRODB.rowKey, OwnTVIcon.SKIP_NEXT,
            title = stringResource(R.string.settings_theintrodb), desc = stringResource(R.string.settings_theintrodb_root_description),
            onClick = { ui.open(SettingsTab.THEINTRODB) },
        ),
        RootRow(
            "online_lyrics", OwnTVIcon.AUDIO,
            title = stringResource(R.string.audio_online_lyrics), value = SettingValue.Switch(onlineLyrics),
            onClick = { scope.launch { settings.setOnlineLyrics(!onlineLyrics) } },
        ),
        RootRow(
            "online_covers", OwnTVIcon.IMAGE,
            title = stringResource(R.string.audio_online_covers), value = SettingValue.Switch(onlineCovers),
            onClick = { scope.launch { settings.setOnlineCovers(!onlineCovers) } },
        ),
        RootRow(
            "audio_back_keeps_playing", OwnTVIcon.AUDIO,
            title = stringResource(R.string.audio_back_keeps_playing),
            desc = stringResource(R.string.audio_back_keeps_playing_description),
            value = SettingValue.Switch(audioBackKeepsPlaying),
            onClick = { scope.launch { settings.setAudioBackKeepsPlaying(!audioBackKeepsPlaying) } },
        ),
        RootRow(
            SettingsTab.OPEN_SUBTITLES.rowKey, OwnTVIcon.SUBTITLE,
            title = stringResource(R.string.settings_open_subtitles), desc = stringResource(R.string.settings_open_subtitles_description),
            heading = stringResource(R.string.player_subtitles),
            onClick = { ui.open(SettingsTab.OPEN_SUBTITLES) },
        ),
    )
}

@Composable
private fun appRows(vm: SettingsViewModel, ui: SettingsUi, app: SettingsAppState): List<RootRow> {
    val languageVm: LanguageSettingsViewModel = koinViewModel()
    val languageTag by languageVm.currentTag.collectAsStateWithLifecycle()
    val appIcon by vm.appIcon.collectAsStateWithLifecycle()
    val brandAccent by vm.brandAccentTriangle.collectAsStateWithLifecycle()
    val startupMode by vm.startupMode.collectAsStateWithLifecycle()
    val startupChannel by vm.startupChannel.collectAsStateWithLifecycle()
    val updateCheckOnStart by vm.updateCheckOnStart.collectAsStateWithLifecycle()
    val verifyMpv by vm.verifyMpvCertificates.collectAsStateWithLifecycle()
    return listOf(
        // One row for everything about Sports, the switch that hides it from the menu included.
        RootRow(
            SettingsTab.SPORTS.rowKey, OwnTVIcon.SPORTS,
            title = stringResource(R.string.sports_title), desc = stringResource(R.string.sports_leagues),
            onClick = { ui.open(SettingsTab.SPORTS) },
        ),
        RootRow(
            SettingsTab.LANGUAGE.rowKey, OwnTVIcon.LANGUAGE,
            heading = stringResource(R.string.settings_group_app),
            title = stringResource(R.string.settings_language),
            desc = stringResource(R.string.settings_language_description),
            chip = languageChipText(languageTag),
            onClick = { ui.open(SettingsTab.LANGUAGE) },
        ),
        RootRow(
            "app_icon", OwnTVIcon.PALETTE,
            title = stringResource(R.string.settings_app_icon), desc = stringResource(R.string.settings_app_icon_summary),
            chip = stringResource(appIcon.label),
            onClick = { ui.open(SettingsDialog.APP_ICON, "app_icon") },
        ),
        RootRow(
            "brand_accent", OwnTVIcon.PALETTE,
            title = stringResource(R.string.settings_brand_accent), desc = stringResource(R.string.settings_line_brand_accent),
            chip = stringResource(if (brandAccent) R.string.common_on else R.string.common_off),
            onClick = { vm.setBrandAccentTriangle(!brandAccent) },
        ),
        RootRow(
            "app_startup", OwnTVIcon.POWER,
            title = stringResource(R.string.settings_app_startup), desc = stringResource(R.string.settings_app_startup_description),
            chip = if (startupMode == tv.own.owntv.core.settings.StartupMode.SPECIFIC_CHANNEL) {
                startupChannel?.name ?: startupLabel(startupMode)
            } else startupLabel(startupMode),
            onClick = { ui.open(SettingsDialog.STARTUP, "app_startup") },
        ),
        *autoStartRootRows(app.autoStart).toTypedArray(),
        *tv.own.owntv.features.settings.lock.settingsLockRootRows(app.lock, app.lockVm) { ui.remember("settings_lock") }.toTypedArray(),
        RootRow(
            "check_updates", OwnTVIcon.REFRESH,
            title = stringResource(R.string.settings_check_updates), desc = stringResource(R.string.settings_check_updates_description),
            chip = "v${tv.own.owntv.BuildConfig.VERSION_NAME}",
            onClick = { ui.open(SettingsDialog.UPDATE, "check_updates") },
        ),
        RootRow(
            "update_startup", OwnTVIcon.REFRESH,
            title = stringResource(R.string.settings_update_startup), desc = stringResource(R.string.settings_update_startup_description),
            chip = if (updateCheckOnStart) stringResource(R.string.common_on) else stringResource(R.string.common_off),
            onClick = { vm.setUpdateCheckOnStart(!updateCheckOnStart) },
        ),
        RootRow(
            SettingsTab.NETWORK.rowKey, OwnTVIcon.NETWORK,
            heading = stringResource(R.string.settings_group_network),
            title = stringResource(R.string.common_proxy), desc = stringResource(R.string.settings_proxy_description),
            onClick = { ui.open(SettingsTab.NETWORK) },
        ),
        RootRow(
            SettingsTab.DNS.rowKey, OwnTVIcon.DNS,
            title = stringResource(R.string.settings_dns),
            desc = stringResource(R.string.settings_dns_description),
            onClick = { ui.open(SettingsTab.DNS) },
        ),
        RootRow(
            "verify_mpv_certificates", OwnTVIcon.NETWORK,
            title = stringResource(R.string.settings_verify_mpv_certificates),
            desc = stringResource(R.string.settings_verify_mpv_certificates_description),
            chip = stringResource(if (verifyMpv) R.string.common_on else R.string.common_off),
            onClick = { vm.setVerifyMpvCertificates(!verifyMpv) },
        ),
    )
}

/** Rows that only exist as pins on Quick, from before a setting could be pinned from its own group. */
@Composable
private fun quickOnlyRows(vm: SettingsViewModel): List<RootRow> {
    val livePreview by vm.livePreviewEnabled.collectAsStateWithLifecycle()
    val previewAudio by vm.livePreviewAudio.collectAsStateWithLifecycle()
    val channelNumbers by vm.directTune.collectAsStateWithLifecycle()
    val hdr by vm.preferSdr.collectAsStateWithLifecycle()
    val autoPlayNext by vm.autoPlayNext.collectAsStateWithLifecycle()
    val updateCheckOnStart by vm.updateCheckOnStart.collectAsStateWithLifecycle()
    return listOf(
        RootRow(
            "quick_live_preview", OwnTVIcon.LIVE_TV,
            title = stringResource(R.string.settings_quick_live_preview),
            chip = stringResource(if (livePreview) R.string.common_on else R.string.common_off),
            onClick = { vm.setLivePreviewEnabled(!livePreview) },
        ),
        RootRow(
            "quick_preview_sound", OwnTVIcon.AUDIO,
            title = stringResource(R.string.settings_quick_preview_sound),
            chip = stringResource(if (previewAudio) R.string.common_on else R.string.common_off),
            onClick = { vm.setLivePreviewAudio(!previewAudio) },
        ),
        RootRow(
            "quick_channel_numbers", OwnTVIcon.LIVE_TV,
            title = stringResource(R.string.settings_quick_channel_numbers),
            chip = stringResource(if (channelNumbers) R.string.common_on else R.string.common_off),
            onClick = { vm.setDirectTune(!channelNumbers) },
        ),
        RootRow(
            "quick_hdr", OwnTVIcon.VIDEO,
            title = stringResource(R.string.settings_quick_prefer_sdr),
            chip = stringResource(if (hdr) R.string.common_on else R.string.common_off),
            onClick = { vm.setPreferSdr(!hdr) },
        ),
        RootRow(
            "quick_autoplay", OwnTVIcon.AUTOPLAY_NEXT,
            title = stringResource(R.string.settings_quick_autoplay),
            chip = stringResource(if (autoPlayNext) R.string.common_on else R.string.common_off),
            onClick = { vm.setAutoPlayNext(!autoPlayNext) },
        ),
        RootRow(
            "quick_check_update", OwnTVIcon.DOWNLOADS,
            title = stringResource(R.string.settings_quick_check_update),
            chip = stringResource(if (updateCheckOnStart) R.string.common_on else R.string.common_off),
            onClick = { vm.setUpdateCheckOnStart(!updateCheckOnStart) },
        ),
    )
}

/**
 * The pinned rows, in the order they were pinned. A pin is the row itself, so it shows and changes the same
 * value. A pinned Video player row that cannot change in place opens its group on that row.
 */
@Composable
internal fun quickRows(pinned: List<String>, vm: SettingsViewModel, ui: SettingsUi, look: SettingsLook, app: SettingsAppState): List<RootRow> {
    val all = quickOnlyRows(vm) + SettingsGroup.entries.flatMap { settingsRows(it, vm, ui, look, app) }
    // A pin that matches no setting at all (one that was removed) is dropped.
    LaunchedEffect(pinned, all.size) {
        val kept = keptPins(pinned, all.map { it.key }.toSet() + VIDEO_QUICK_ROWS.map { it.key })
        if (kept.size < pinned.size) vm.setQuickPinnedKeys(kept)
    }
    val rows = all.associateBy { it.key } + VIDEO_QUICK_ROWS.filter { it.key in pinned }.associate { ref ->
        val binding = androidx.compose.runtime.key(ref.key) { videoQuickBinding(ref.key, vm) }
        val home = SettingsGroup.of(videoGroupOf(ref.section))
        ref.key to RootRow(
            key = ref.key,
            icon = ref.icon,
            title = stringResource(ref.titleRes),
            // Where it lives, so a pin never loses its home ("Pinned from Player").
            desc = stringResource(R.string.settings_pinned_from, stringResource(home.titleRes)),
            chip = binding?.chip,
            chevron = binding?.onToggle == null,
            onClick = binding?.onToggle ?: { ui.openVideoRow(home, ref.key, fromPin = true) },
        )
    }
    return pinned.mapNotNull { rows[it] }
}

/** Rows that come and go with other settings, or with the device: their pins stay while they are away. */
private val SOMETIMES_HIDDEN = setOf(
    "catchup_sources", "settings_lock_menus", "auto_start_wake", "vp_tunneled", "vp_preview_audio",
    "vp_timeshift_window", "vp_timeshift_resume", "vp_multiview_tiles",
)

/** The pins that still stand for a setting, [known] being every row there is now. */
internal fun keptPins(pinned: List<String>, known: Set<String>): List<String> = pinned.filter { it in known || it in SOMETIMES_HIDDEN }

/**
 * A row of a group. The value is the row's own, or read from its chip: On / Off in place is a switch, a row
 * that opens a page keeps its ›, anything else was picked in a list (▾).
 */
@Composable
internal fun RootRowStage(
    item: RootRow,
    pinned: Boolean,
    onLongClick: () -> Unit,
    focus: FocusRequester,
    /** On Quick the hold-OK hint says Unpin. */
    inQuick: Boolean,
    extra: RowExtra?,
) {
    val on = stringResource(R.string.common_on)
    val off = stringResource(R.string.common_off)
    val pin = stringResource(R.string.settings_row_menu_pin)
    val unpin = stringResource(R.string.settings_key_unpin)
    val value = extra?.value ?: item.value ?: when {
        item.showChevron || item.key == "catchup_sources" -> SettingValue.Opens(item.chip)
        item.key == "epg_offset" -> SettingValue.Choice(item.chip.orEmpty())
        item.chip == on || item.chip == off -> SettingValue.Switch(item.chip == on)
        item.chip != null -> SettingValue.Choice(item.chip)
        else -> null
    }
    val words = settingWords(item.key, item.title, item.desc).let {
        if (inQuick && item.key.startsWith("vp_")) SettingWords(it.title, item.desc) else it
    }
    StageSettingRow(
        icon = item.icon,
        title = words.title,
        desc = words.line,
        value = value,
        onClick = extra?.onClick ?: item.onClick,
        onLongClick = onLongClick,
        pinned = pinned,
        help = settingHelp(item.key, words.title, item.desc, value).let { h ->
            val hints = (extra?.hints ?: h.hints).map { if (inQuick && it.second == pin) it.first to unpin else it }
            h.copy(text = extra?.help ?: h.text, hints = hints)
        },
        modifier = Modifier.focusRequester(focus).onFocusChanged { if (it.hasFocus) item.onFocus?.invoke() }
            .then(if (item.key == INTRODUCTION_ROW) Modifier.introGoal(StageRadii.Row) else Modifier),
    )
}

/** The outline of the introduction comes back to this row. */
private const val INTRODUCTION_ROW = "look_introduction"

/**
 * Hold OK on a row: pin it to Quick, take it back out, or move it within Quick. Actions that
 * cannot apply are left out rather than greyed — a focusable row that refuses to do anything is worse
 * on a remote than one that is simply not there.
 */
@Composable
internal fun SettingsRowMenu(
    title: String,
    pinned: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onPinToggle: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler { onDismiss() }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { first.requestFocus() } }
    tv.own.owntv.ui.components.OwnTVPopup(onDismissRequest = onDismiss, stageLayout = true) {
        Box(
            Modifier.fillMaxSize().background(tv.own.owntv.ui.theme.StageColors.Scrim).longPressMenuGuard(),
            contentAlignment = Alignment.Center,
        ) {
            tv.own.owntv.ui.stage.StageMenu(Modifier.width(520.mpx).trapAllFocusExit().focusGroup()) {
                tv.own.owntv.ui.stage.StageMenuHeader(title = title, subtitle = null)
                tv.own.owntv.ui.stage.StageMenuItem(
                    stringResource(if (pinned) R.string.settings_row_menu_unpin else R.string.settings_row_menu_pin),
                    onClick = { onPinToggle(); onDismiss() },
                    icon = OwnTVIcon.SPARKLE,
                    modifier = Modifier.focusRequester(first),
                )
                if (canMoveUp) {
                    tv.own.owntv.ui.stage.StageMenuItem(
                        stringResource(R.string.settings_row_menu_move_up),
                        onClick = { onMoveUp(); onDismiss() },
                        icon = OwnTVIcon.CHEVRON_UP,
                    )
                }
                if (canMoveDown) {
                    tv.own.owntv.ui.stage.StageMenuItem(
                        stringResource(R.string.settings_row_menu_move_down),
                        onClick = { onMoveDown(); onDismiss() },
                        icon = OwnTVIcon.CHEVRON_DOWN,
                    )
                }
            }
        }
    }
}

/** What a row shows and does beyond its chip. */
internal class RowExtra(
    val value: SettingValue? = null,
    /** Replaces the row's click: a switch or segmented value changes in place instead of opening a list. */
    val onClick: (() -> Unit)? = null,
    /** Help that needs an argument (Language: how many languages). */
    val help: String? = null,
    val hints: List<Pair<String, String>>? = null,
)

/** The values that say more than a chip, by row key: switches, segmented choices, the accent swatches. */
@Composable
internal fun rowExtras(vm: SettingsViewModel, look: SettingsLook): Map<String, RowExtra> {
    val playlists by vm.loadedSources.collectAsStateWithLifecycle()
    val customAccent by vm.customAccent.collectAsStateWithLifecycle()
    val animation by vm.animationLevel.collectAsStateWithLifecycle()
    val weatherOn by vm.weatherEnabled.collectAsStateWithLifecycle()
    val weatherPlace by vm.weatherLocation.collectAsStateWithLifecycle()
    val fahrenheit by vm.weatherFahrenheit.collectAsStateWithLifecycle()
    val liveView by vm.liveView.collectAsStateWithLifecycle()
    val appIcon by vm.appIcon.collectAsStateWithLifecycle()
    val brandAccent by vm.brandAccentTriangle.collectAsStateWithLifecycle()
    val sep = stringResource(R.string.content_epg_bits_separator)
    fun <T> next(all: List<T>, now: T): T = all[(all.indexOf(now) + 1).mod(all.size)]

    val themes = ThemeMode.entries
    val liveViews = SettingsRepository.LiveView.entries
    val presetColors = AccentColor.entries.map { it.primary(true) }
    val current = stageAccent.accent
    val hex = if (customAccent.isNotBlank()) customAccent.uppercase() else String.format(Locale.ROOT, "#%06X", 0xFFFFFF and current.toArgb())
    val languages = SupportedLocales.all.count { it.packaged }
    return mapOf(
        "tab_SOURCES" to RowExtra(SettingValue.Opens(playlists?.let { pluralStringResource(R.plurals.more_playlist_count, it.size, it.size) })),
        "theme" to RowExtra(
            SettingValue.Segmented(themes.map { themeLabel(it) }, themes.indexOf(look.themeMode)),
            onClick = { vm.setThemeMode(next(themes, look.themeMode)) },
        ),
        "accent" to RowExtra(
            SettingValue.Custom {
                AccentSwatches(presetColors, current)
                Text(hex, style = stageText(26, 500), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.mpx))
            },
            hints = listOf(
                stringResource(R.string.common_ok) to stringResource(R.string.settings_key_palette),
                stringResource(R.string.content_key_hold_ok) to stringResource(R.string.settings_row_menu_pin),
                stringResource(R.string.common_back) to stringResource(R.string.common_nav_settings),
            ),
        ),
        "fonts" to RowExtra(SettingValue.Opens(fontFamilyLabel(look.font.mainFamily) + sep + stringResource(R.string.common_percent, look.font.sizePercent))),
        "popup_size" to RowExtra(SettingValue.Stepper(stringResource(R.string.common_percent, look.font.popupSizePercent))),
        "ui_zoom" to RowExtra(SettingValue.Stepper(stringResource(R.string.common_percent, look.zoomPercent))),
        "animations" to RowExtra(
            SettingValue.Switch(animation == AnimationLevel.FULL),
            onClick = { vm.setAnimationLevel(if (animation == AnimationLevel.FULL) AnimationLevel.OFF else AnimationLevel.FULL) },
        ),
        "tab_WEATHER" to RowExtra(SettingValue.Opens(
            if (!weatherOn) stringResource(R.string.common_off)
            else listOfNotNull(weatherPlace.ifBlank { null }, stringResource(if (fahrenheit) R.string.settings_degree_fahrenheit else R.string.settings_degree_celsius)).joinToString(sep),
        )),
        "live_opens_in" to RowExtra(
            SettingValue.Segmented(liveViews.map { stringResource(if (it == SettingsRepository.LiveView.LIST) R.string.settings_view_list else R.string.settings_seg_guide) }, liveViews.indexOf(liveView)),
            onClick = { vm.setLiveView(next(liveViews, liveView)) },
        ),
        "app_icon" to RowExtra(SettingValue.Opens(stringResource(appIcon.label))),
        "brand_accent" to RowExtra(SettingValue.Switch(brandAccent), onClick = { vm.setBrandAccentTriangle(!brandAccent) }),
        "check_updates" to RowExtra(SettingValue.Action(stringResource(R.string.settings_check_now))),
        "tab_LANGUAGE" to RowExtra(help = pluralStringResource(R.plurals.settings_help_language, languages, languages)),
    ) + serviceExtras(vm)
}

/** What EPG sources, the metadata services, proxy and DNS are set to. */
@Composable
private fun serviceExtras(vm: SettingsViewModel): Map<String, RowExtra> {
    val epgVm: tv.own.owntv.features.settings.EpgSourcesViewModel = koinViewModel()
    val feeds by epgVm.sources.collectAsStateWithLifecycle()
    val osVm: tv.own.owntv.features.settings.OpenSubtitlesViewModel = koinViewModel()
    val os by osVm.state.collectAsStateWithLifecycle()
    val mode by vm.metadataMode.collectAsStateWithLifecycle()
    val tier by vm.metadataTier.collectAsStateWithLifecycle()
    val introKey by vm.theIntroDbApiKey.collectAsStateWithLifecycle()
    val proxy by vm.proxyConfig.collectAsStateWithLifecycle()
    val dns by vm.dnsConfig.collectAsStateWithLifecycle()
    val on = stringResource(R.string.common_on)
    val off = stringResource(R.string.common_off)
    val signedIn = os is tv.own.owntv.features.settings.OpenSubtitlesViewModel.UiState.SignedIn
    val dnsHost = dns.dohUrl.ifBlank { dns.host }.removePrefix("https://").substringBefore('/')
    return mapOf(
        "tab_EPG" to RowExtra(SettingValue.Opens(pluralStringResource(R.plurals.settings_epg_feed_count, feeds.size, feeds.size))),
        "tab_METADATA" to RowExtra(SettingValue.Opens(if (!mode.enrich) off else when (tier) {
            tv.own.owntv.core.metadata.MetadataConfig.Tier.BUILT_IN -> stringResource(R.string.settings_metadata_built_in)
            tv.own.owntv.core.metadata.MetadataConfig.Tier.OWN_KEY -> stringResource(R.string.settings_tier_key)
            tv.own.owntv.core.metadata.MetadataConfig.Tier.SELF_HOST -> stringResource(R.string.settings_tier_self_host)
        })),
        "tab_THEINTRODB" to RowExtra(SettingValue.Opens(if (introKey.isBlank()) stringResource(R.string.settings_shared) else tv.own.owntv.features.settings.maskSecret(introKey))),
        "tab_OPEN_SUBTITLES" to RowExtra(SettingValue.Opens(stringResource(if (signedIn) R.string.settings_open_subtitles_connected else R.string.settings_signed_out))),
        "tab_NETWORK" to RowExtra(SettingValue.Opens(if (proxy.usable) "${proxy.host}:${proxy.port}" else off)),
        "tab_DNS" to RowExtra(SettingValue.Opens(if (dns.enabled && dnsHost.isNotBlank()) dnsHost else if (dns.enabled) on else off)),
    )
}

/** Rows a Video player group's page shows right now — for the count in its header. */
@Composable
internal fun videoCardCount(group: SettingsGroup, vm: SettingsViewModel): Int =
    videoGroupCount(requireNotNull(group.video), vm) + when (group) {
        SettingsGroup.WATCHING -> 4 + tv.own.owntv.features.settings.PROFILE_WATCHING_ROW_COUNT
        // The languages you watch.
        SettingsGroup.LIVE -> 1
        else -> 0
    }

@Composable
internal fun epgShiftLabel(minutes: Int): String {
    if (minutes == 0) return stringResource(R.string.common_off)
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0] ?: java.util.Locale.US
    val number = java.text.NumberFormat.getIntegerInstance(locale)
    val sign = if (minutes < 0) "−" else "+"
    val absolute = kotlin.math.abs(minutes)
    val hours = absolute / 60
    val remainder = absolute % 60
    return when {
        hours == 0 -> stringResource(R.string.content_epg_shift_minutes, sign, number.format(remainder))
        remainder == 0 -> stringResource(R.string.content_epg_shift_hours, sign, number.format(hours))
        else -> stringResource(
            R.string.content_epg_shift_hours_minutes,
            sign,
            number.format(hours),
            number.format(remainder),
        )
    }
}

@Composable
internal fun themeLabel(mode: ThemeMode): String = stringResource(
    when (mode) {
        ThemeMode.DARK -> R.string.settings_theme_dark
        ThemeMode.LIGHT -> R.string.settings_theme_light
        ThemeMode.SYSTEM -> R.string.settings_theme_system
    },
)

/** Chip text for the Language settings row: system-default label, or the selected locale's endonym. */
@Composable
internal fun languageChipText(tag: String): String {
    if (tag.isEmpty()) return stringResource(R.string.settings_language_system_default)
    return SupportedLocales.all.find { it.languageTag == tag }?.endonym
        ?: stringResource(R.string.settings_language_system_default)
}

/** "UTC", "UTC+05:00", "UTC-03:30" — labels a UTC offset (in minutes) for catch-up. */
internal fun utcOffsetLabel(minutes: Int): String {
    if (minutes == 0) return "UTC"
    val sign = if (minutes < 0) "-" else "+"
    val abs = kotlin.math.abs(minutes)
    return "UTC$sign%02d:%02d".format(Locale.ROOT, abs / 60, abs % 60)
}

internal fun liveViewLabelRes(view: SettingsRepository.LiveView): Int =
    if (view == SettingsRepository.LiveView.GUIDE) R.string.content_live_guide_view else R.string.content_live_list_view

/** Programme reminders: ask, switch, or only notify. */
internal fun reminderModeLabelRes(mode: SettingsRepository.ReminderMode): Int = when (mode) {
    SettingsRepository.ReminderMode.ASK -> R.string.settings_reminder_ask
    SettingsRepository.ReminderMode.SWITCH -> R.string.settings_reminder_switch
    SettingsRepository.ReminderMode.NOTIFY -> R.string.settings_reminder_notify
}

@Composable
internal fun fontFamilyLabel(family: AppFontFamily): String = stringResource(
    when (family) {
        AppFontFamily.LORA -> R.string.settings_font_lora
        AppFontFamily.SYSTEM_SANS -> R.string.settings_font_system_sans
        AppFontFamily.MONOSPACE -> R.string.settings_font_monospace
        AppFontFamily.PLAYFAIR_DISPLAY -> R.string.settings_font_playfair_display
        AppFontFamily.DANCING_SCRIPT -> R.string.settings_font_dancing_script
        AppFontFamily.POPPINS -> R.string.settings_font_poppins
        AppFontFamily.PLUS_JAKARTA_SANS -> R.string.settings_font_plus_jakarta_sans
    },
)
