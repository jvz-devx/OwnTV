package tv.own.owntv.features.shell.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.R
import tv.own.owntv.features.groups.GroupLanguage
import tv.own.owntv.features.groups.GroupLanguagesViewModel
import tv.own.owntv.features.settings.DNS_SEARCH_ROWS
import tv.own.owntv.features.settings.PLAYER_BUTTONS_SEARCH_ROWS
import tv.own.owntv.features.settings.PROFILE_WATCHING_SEARCH_ROWS
import tv.own.owntv.features.settings.PROXY_SEARCH_ROWS
import tv.own.owntv.features.settings.RECORDING_SEARCH_ROWS
import tv.own.owntv.features.settings.SUBTITLE_APPEARANCE_SEARCH_ROWS
import tv.own.owntv.features.settings.SettingValue
import tv.own.owntv.features.settings.SettingsViewModel
import tv.own.owntv.features.settings.VIDEO_QUICK_ROWS
import tv.own.owntv.features.settings.VideoQuickRef
import tv.own.owntv.features.settings.settingWords
import tv.own.owntv.features.settings.videoGroupOf
import tv.own.owntv.features.settings.videoQuickBinding
import tv.own.owntv.features.settings.videoRowPath
import tv.own.owntv.ui.components.OwnTVIcon
import java.util.Locale

/*
 * What Settings search finds. The rows of the groups and of the Video player are taken from the rows
 * themselves, so a new row can be found the day it exists. Only what stands on a page of its own, or in the
 * column, is written out here; SettingsSearchCoverageTest holds that part to the pages.
 *
 * Backup, Local sync, the download folder and Clear history are not here: they are in Library, and a result
 * for something that is not in Settings would be a lie about where it is.
 */

/** The settings with the typed text in their name. */
@Composable
internal fun settingsSearchResults(vm: SettingsViewModel, ui: SettingsUi, look: SettingsLook, app: SettingsAppState): List<SettingsSearchEntry> {
    val entries = searchEntries(vm, ui, look, app)
    val query = ui.query
    return remember(entries, query) { matchSettings(entries, query) }
}

/** One part of what the search can find. Each follows only the settings it names. */
private fun interface SearchPart {
    @Composable
    fun entries(vm: SettingsViewModel, ui: SettingsUi, look: SettingsLook, app: SettingsAppState): List<SettingsSearchEntry>
}

private val SearchParts: List<SearchPart> = listOf(SearchPart { _, ui, _, _ -> columnEntries(ui) }) +
    SettingsGroup.entries.map { group -> SearchPart { vm, ui, look, app -> rowEntries(group, vm, ui, look, app) } } +
    VIDEO_QUICK_ROWS.chunked(10).map { rows -> SearchPart { vm, ui, _, _ -> videoEntries(rows, vm, ui) } } +
    SearchPart { _, ui, _, _ -> subScreenSearchEntries(ui) } +
    SearchPart { _, ui, _, _ -> screenRowEntries(ui) }

/**
 * Everything the search can find. A switch makes its own part again, and a typed letter none. The first letter needs
 * all of them. Before it, while the keyboard comes up, every frame makes one.
 */
@Composable
private fun searchEntries(vm: SettingsViewModel, ui: SettingsUi, look: SettingsLook, app: SettingsAppState): List<SettingsSearchEntry> {
    val made = remember { SearchParts.map { mutableStateOf(emptyList<SettingsSearchEntry>()) } }
    var ready by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (ready < SearchParts.size) withFrameNanos { ready++ } }
    SearchParts.take(if (ui.searching) SearchParts.size else ready).forEachIndexed { i, part ->
        key(i) { MakePart(part, made[i], vm, ui, look, app) }
    }
    val all = made.map { it.value }
    return remember(all) { all.flatten() }
}

@Composable
private fun MakePart(part: SearchPart, into: MutableState<List<SettingsSearchEntry>>, vm: SettingsViewModel, ui: SettingsUi, look: SettingsLook, app: SettingsAppState) {
    into.value = part.entries(vm, ui, look, app)
}

/** What stands in the column itself, or is a page without rows of its own to find. */
@Composable
private fun columnEntries(ui: SettingsUi): List<SettingsSearchEntry> = listOf(
    languagesEntry(ui),
    SettingsSearchEntry(stringResource(R.string.settings_group_profile), stringResource(R.string.profiles_title), OwnTVIcon.PERSON) { ui.openGroup(SettingsGroup.PROFILE) },
    SettingsSearchEntry(stringResource(R.string.settings_group_watching_recording), stringResource(R.string.recording_settings_group), OwnTVIcon.REC) { ui.openGroup(SettingsGroup.WATCHING) },
)

/** The languages you watch: found by what people call it and by the languages themselves, "Dutch" as well as "Nederlands". */
@Composable
private fun languagesEntry(ui: SettingsUi): SettingsSearchEntry {
    val languages by koinViewModel<GroupLanguagesViewModel>().state.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    return SettingsSearchEntry(
        stringResource(R.string.settings_live_tv), stringResource(R.string.settings_languages_item), OwnTVIcon.LANGUAGE,
        chip = languagesValue(languages.chosen, locale),
        otherTitle = stringResource(R.string.groups_languages_title),
        words = stringResource(R.string.settings_languages_search_words).split(',').map(String::trim) + languageNames(languages.found.map { it.code }, locale),
    ) { ui.open(SettingsDialog.LANGUAGES) }
}

/** What the languages with these [codes] are called: in the language of the app, in English and in their own. */
internal fun languageNames(codes: List<String>, locale: Locale): List<String> =
    codes.flatMap { code ->
        // A code in capitals is a country, which has no language of its own to be written in.
        val own = Locale.forLanguageTag(code).takeIf { code.first().isLowerCase() }
        listOfNotNull(locale, Locale.ENGLISH, own).map { GroupLanguage.label(code, it) }
    }.distinct()

/** Every row of [group], doing what the row does: open its page or list, or switch right here. */
@Composable
private fun rowEntries(group: SettingsGroup, vm: SettingsViewModel, ui: SettingsUi, look: SettingsLook, app: SettingsAppState): List<SettingsSearchEntry> {
    val path = stringResource(group.titleRes)
    val rows = settingsRows(group, vm, ui, look, app)
    val extras = rowExtras(vm, look, rows.mapTo(HashSet()) { it.key })
    return rows.map { row ->
        val extra = extras[row.key]
        val words = settingWords(row.key, row.title, row.desc)
        SettingsSearchEntry(
            path, words.title, row.icon,
            chip = resultValue(extra?.value ?: row.value) ?: row.chip,
            otherTitle = row.title,
            words = row.searchWords,
            onClick = extra?.onClick ?: row.onClick,
        )
    }
}

/** A value as the results write it, where a row draws a switch or segments. */
@Composable
private fun resultValue(value: SettingValue?): String? = when (value) {
    is SettingValue.Switch -> stringResource(if (value.on) R.string.common_on else R.string.common_off)
    is SettingValue.Choice -> value.text
    is SettingValue.Opens -> value.text
    is SettingValue.Stepper -> value.text
    is SettingValue.Segmented -> value.options.getOrNull(value.selected)
    else -> null
}

/** These Video player [rows], bound as Quick binds them: a plain toggle flips here, anything else opens at its row. */
@Composable
private fun videoEntries(rows: List<VideoQuickRef>, vm: SettingsViewModel, ui: SettingsUi): List<SettingsSearchEntry> = rows.map { ref ->
    val binding = key(ref.key) { videoQuickBinding(ref.key, vm) }
    val title = stringResource(ref.titleRes)
    SettingsSearchEntry(
        videoRowPath(ref.key), settingWords(ref.key, title, null).title, ref.icon, chip = binding?.chip, otherTitle = title,
        onClick = binding?.onToggle ?: when (ref.key) {
            "vp_sub_style" -> ({ ui.open(SettingsTab.SUBTITLE_STYLE) })
            else -> ({ ui.openVideoRow(SettingsGroup.of(videoGroupOf(ref.section)), ref.key, fromPin = false) })
        },
    )
}

/** The rows inside pages and popups by their own names, each list kept beside the rows it names. */
@Composable
private fun screenRowEntries(ui: SettingsUi): List<SettingsSearchEntry> {
    @Composable fun path(vararg parts: String): String {
        var path = parts.first()
        for (part in parts.drop(1)) path = stringResource(R.string.settings_breadcrumb, path, part)
        return path
    }
    @Composable fun rowsOf(path: String, titles: List<Int>, icon: OwnTVIcon, onClick: () -> Unit) =
        titles.map { SettingsSearchEntry(path, stringResource(it), icon, onClick = onClick) }
    val app = stringResource(R.string.settings_group_app)
    val network = stringResource(R.string.settings_group_network)
    val watching = stringResource(R.string.settings_group_watching_recording)
    return rowsOf(path(watching, stringResource(R.string.recording_settings_group)), RECORDING_SEARCH_ROWS, OwnTVIcon.REC) { ui.openGroup(SettingsGroup.WATCHING) } +
        rowsOf(path(watching, stringResource(R.string.settings_profile_group)), PROFILE_WATCHING_SEARCH_ROWS, OwnTVIcon.HISTORY) { ui.openGroup(SettingsGroup.WATCHING) } +
        rowsOf(path(videoRowPath("vp_sub_style"), stringResource(R.string.settings_subtitle_appearance)), SUBTITLE_APPEARANCE_SEARCH_ROWS, OwnTVIcon.SUBTITLE) { ui.open(SettingsTab.SUBTITLE_STYLE) } +
        rowsOf(path(app, network, stringResource(R.string.common_proxy)), PROXY_SEARCH_ROWS, OwnTVIcon.NETWORK) { ui.open(SettingsTab.NETWORK) } +
        rowsOf(path(app, network, stringResource(R.string.settings_dns)), DNS_SEARCH_ROWS, OwnTVIcon.DNS) { ui.open(SettingsTab.DNS) } +
        rowsOf(path(stringResource(R.string.settings_group_layout), stringResource(R.string.settings_remote_shortcuts)), PLAYER_BUTTONS_SEARCH_ROWS, OwnTVIcon.CH_NAV) { ui.open(SettingsTab.CH_NAV) }
}

/** The settings that live inside a sub-screen, findable by their own names; each opens its screen. */
@Composable
private fun subScreenSearchEntries(ui: SettingsUi): List<SettingsSearchEntry> = listOf(
    SettingsSearchEntry(stringResource(R.string.settings_group_sources), stringResource(R.string.settings_epg_sources_auto_refresh_title), OwnTVIcon.EPG) { ui.open(SettingsTab.EPG) },
    SettingsSearchEntry(stringResource(R.string.settings_group_layout), stringResource(R.string.home_row_now_trending), OwnTVIcon.HOME) { ui.open(SettingsTab.HOME) },
    SettingsSearchEntry(stringResource(R.string.settings_group_layout), stringResource(R.string.home_row_new_episodes), OwnTVIcon.HOME) { ui.open(SettingsTab.HOME) },
    SettingsSearchEntry(stringResource(R.string.settings_group_layout), stringResource(R.string.settings_hero_preview), OwnTVIcon.HOME) { ui.open(SettingsTab.HOME) },
    SettingsSearchEntry(stringResource(R.string.settings_group_layout), stringResource(R.string.settings_live_keep_watching), OwnTVIcon.HOME) { ui.open(SettingsTab.HOME) },
    SettingsSearchEntry(stringResource(R.string.settings_group_layout), stringResource(R.string.settings_movies_keep_watching), OwnTVIcon.HOME) { ui.open(SettingsTab.HOME) },
    SettingsSearchEntry(stringResource(R.string.settings_group_layout), stringResource(R.string.settings_series_keep_watching), OwnTVIcon.HOME) { ui.open(SettingsTab.HOME) },
    SettingsSearchEntry(stringResource(R.string.settings_group_layout), stringResource(R.string.settings_android_tv_home), OwnTVIcon.HOME) { ui.open(SettingsTab.HOME) },
    SettingsSearchEntry(stringResource(R.string.settings_group_layout), stringResource(R.string.settings_ch_nav_up), OwnTVIcon.CH_NAV) { ui.open(SettingsTab.CH_NAV) },
    SettingsSearchEntry(stringResource(R.string.settings_group_layout), stringResource(R.string.settings_ch_nav_down), OwnTVIcon.CH_NAV) { ui.open(SettingsTab.CH_NAV) },
    SettingsSearchEntry(stringResource(R.string.settings_group_layout), stringResource(R.string.settings_remote_shortcuts), OwnTVIcon.CH_NAV) { ui.open(SettingsTab.CH_NAV) },
    SettingsSearchEntry(stringResource(R.string.settings_group_appearance), stringResource(R.string.settings_show_weather), OwnTVIcon.WEATHER) { ui.open(SettingsTab.WEATHER) },
    SettingsSearchEntry(stringResource(R.string.settings_group_appearance), stringResource(R.string.settings_temperature_unit), OwnTVIcon.WEATHER) { ui.open(SettingsTab.WEATHER) },
    SettingsSearchEntry(stringResource(R.string.settings_group_appearance), stringResource(R.string.settings_custom_location), OwnTVIcon.WEATHER) { ui.open(SettingsTab.WEATHER) },
    SettingsSearchEntry(stringResource(R.string.settings_group_content_metadata), stringResource(R.string.settings_metadata_source), OwnTVIcon.IMAGE) { ui.open(SettingsTab.METADATA) },
    SettingsSearchEntry(stringResource(R.string.settings_group_content_metadata), stringResource(R.string.settings_metadata_language), OwnTVIcon.IMAGE) { ui.open(SettingsTab.METADATA) },
    SettingsSearchEntry(stringResource(R.string.settings_group_content_metadata), stringResource(R.string.settings_skip_group), OwnTVIcon.SKIP_NEXT) { ui.open(SettingsTab.THEINTRODB) },
    SettingsSearchEntry(stringResource(R.string.settings_group_content_metadata), stringResource(R.string.settings_skip_button_show), OwnTVIcon.SKIP_NEXT) { ui.open(SettingsTab.THEINTRODB) },
    SettingsSearchEntry(stringResource(R.string.settings_group_content_metadata), stringResource(R.string.settings_theintrodb_account), OwnTVIcon.PERSON) { ui.open(SettingsTab.THEINTRODB) },
    SettingsSearchEntry(stringResource(R.string.settings_group_content_metadata), stringResource(R.string.player_subtitles_search_language), OwnTVIcon.SUBTITLE) { ui.open(SettingsTab.OPEN_SUBTITLES) },
    SettingsSearchEntry(stringResource(R.string.settings_group_content_metadata), stringResource(R.string.player_subtitles_filter_title), OwnTVIcon.SUBTITLE) { ui.open(SettingsTab.OPEN_SUBTITLES) },
    SettingsSearchEntry(stringResource(R.string.settings_group_content_metadata), stringResource(R.string.player_subtitles_stay_signed_in), OwnTVIcon.SUBTITLE) { ui.open(SettingsTab.OPEN_SUBTITLES) },
    // Sports is the one menu item that can be hidden; its switch is on the Sports page.
    SettingsSearchEntry(stringResource(R.string.settings_group_app), stringResource(R.string.sports_show_in_menu), OwnTVIcon.SPORTS) { ui.open(SettingsTab.SPORTS) },
    // The Catch-up popup's second row; its first, the time zone, is the Catch-up row itself.
    SettingsSearchEntry(stringResource(R.string.settings_group_sources), stringResource(R.string.settings_catchup_player), OwnTVIcon.CATCHUP) { ui.open(SettingsDialog.CATCHUP) },
    SettingsSearchEntry(stringResource(R.string.settings_group_sources), stringResource(R.string.settings_search_guide_logos), OwnTVIcon.EPG) { ui.open(SettingsTab.EPG) },
    SettingsSearchEntry(stringResource(R.string.settings_group_content_metadata), stringResource(R.string.settings_metadata), OwnTVIcon.IMAGE) { ui.open(SettingsTab.METADATA) },
)
