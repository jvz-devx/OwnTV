package tv.own.owntv.features.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import java.util.Locale
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.R
import tv.own.owntv.features.subtitles.SUBTITLE_LANGUAGE_TAGS
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.rememberDialogFocusRestore
import tv.own.owntv.ui.format.localizedInteger
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/**
 * Settings › Content & metadata › Online subtitles: the language a search starts with and the
 * downloaded files. Nothing here has to be set before the first search.
 */
@Composable
fun SubtitleSourceScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val vm: SettingsViewModel = koinViewModel()
    val languageChosen by vm.subSearchFilterEnabled.collectAsStateWithLifecycle()
    val chosenLanguage by vm.subSearchLanguages.collectAsStateWithLifecycle()
    val deleteVm: DeleteSubtitlesViewModel = koinViewModel()
    val movieFiles by deleteVm.movieCount.collectAsStateWithLifecycle()
    val seriesFiles by deleteVm.seriesCount.collectAsStateWithLifecycle()

    var showLanguages by remember { mutableStateOf(false) }
    var showFiles by remember { mutableStateOf(false) }
    val languageFocus = remember { FocusRequester() }
    val filesFocus = remember { FocusRequester() }
    var entryFocus by remember { mutableStateOf(languageFocus) }
    if (showFiles) {
        DeleteSubtitlesScreen(onBack = { entryFocus = filesFocus; showFiles = false }, modifier = modifier)
        return
    }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(60)
        runCatching { entryFocus.requestFocus() }
    }
    val scroll = rememberScrollState()
    val dialogFocus = rememberDialogFocusRestore(showLanguages, scroll)

    val display = LocalConfiguration.current.locales[0]
    val automatic = stringResource(R.string.online_subtitles_language_automatic)
    val languages = remember(display, automatic) {
        listOf("" to automatic) + SUBTITLE_LANGUAGE_TAGS.map { it to Locale.forLanguageTag(it).getDisplayName(display) }.sortedBy { it.second }
    }
    val language = chosenLanguage.takeIf { languageChosen }.orEmpty()
    val files = movieFiles + seriesFiles
    val ok = stringResource(R.string.common_ok)
    val open = stringResource(R.string.settings_key_open)
    val back = stringResource(R.string.common_back) to stringResource(R.string.settings_group_content_metadata)
    val rows = 2
    StageFullPage(
        parents = listOf(stringResource(R.string.settings_group_content_metadata)),
        title = stringResource(R.string.online_subtitles_title),
        count = pluralStringResource(R.plurals.settings_setting_count, rows, rows),
        onBack = onBack,
        modifier = modifier,
        scroll = scroll,
        rowsFocus = languageFocus,
    ) {
        StageSettingsHeading(stringResource(R.string.player_subtitles_search), null, first = true)
        val languageTitle = stringResource(R.string.player_subtitles_search_language)
        StageSettingRow(
            icon = OwnTVIcon.LANGUAGE,
            title = languageTitle,
            desc = stringResource(R.string.settings_line_os_search_language),
            value = SettingValue.Choice(languages.firstOrNull { it.first == language }?.second ?: language),
            onClick = { dialogFocus.value = languageFocus; showLanguages = true },
            modifier = Modifier.focusRequester(languageFocus),
            help = SettingHelp(languageTitle, stringResource(R.string.online_subtitles_language_help), hints = listOf(ok to stringResource(R.string.settings_key_change), back)),
        )

        StageSettingsHeading(stringResource(R.string.content_downloads_group_on_tv), null)
        val filesTitle = stringResource(R.string.settings_delete_subtitles)
        StageSettingRow(
            icon = OwnTVIcon.TRASH,
            title = filesTitle,
            desc = pluralStringResource(R.plurals.settings_subtitles_downloaded_count, files, files),
            value = SettingValue.Opens(localizedInteger(files, grouping = false)),
            onClick = { showFiles = true },
            modifier = Modifier.focusRequester(filesFocus),
            help = SettingHelp(filesTitle, stringResource(R.string.player_subtitles_delete_description), hints = listOf(ok to open, back)),
        )
        Text(
            stringResource(R.string.online_subtitles_credit),
            style = stageText(22, 500),
            color = StageColors.Muted,
            modifier = Modifier.padding(start = 22.mpx, top = 28.mpx),
        )
    }

    // Popups after the page: composition order is paint order.
    if (showLanguages) {
        PickerDialog(
            title = stringResource(R.string.player_subtitles_search_language),
            options = languages,
            selected = language,
            searchable = true,
            onSelect = {
                vm.setSubSearchLanguages(it)
                vm.setSubSearchFilterEnabled(it.isNotEmpty())
                showLanguages = false
            },
            onDismiss = { showLanguages = false },
        )
    }
}
