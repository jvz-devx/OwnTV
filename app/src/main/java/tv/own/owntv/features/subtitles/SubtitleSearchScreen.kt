package tv.own.owntv.features.subtitles

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import java.text.Collator
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.R
import tv.own.owntv.features.settings.StageFieldRow
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.OwnTVSpinner
import tv.own.owntv.ui.format.localizedInteger
import tv.own.owntv.ui.stage.StagePopup
import tv.own.owntv.ui.stage.StagePopupButton
import tv.own.owntv.ui.stage.StagePopupLabel
import tv.own.owntv.ui.stage.StagePopupOption
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/**
 * "Search subtitles" over the playing film or episode: the results at once, and one press loads a subtitle.
 * No account and no key: the search starts when this opens.
 */
@Composable
fun SubtitleSearchScreen(onDismiss: () -> Unit) {
    val vm: SubtitleSearchViewModel = koinViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val applying by vm.applying.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.start() }
    LaunchedEffect(Unit) { vm.applied.collect { onDismiss() } }

    var editing by remember { mutableStateOf(false) }
    val back = { if (editing) editing = false else if (!vm.leaveLanguages()) onDismiss() }
    BackHandler(onBack = back)

    StagePopup(
        onDismiss = back,
        title = stringResource(R.string.online_subtitles_search),
        eyebrow = null,
        width = 1000.mpx,
    ) {
        if (editing) {
            EditSearchField(
                initial = vm.initialQuery,
                onSubmit = { editing = false; vm.editSearch(it) },
                onCancel = { editing = false },
            )
            return@StagePopup
        }
        val close = stringResource(R.string.settings_close)
        when (val s = state) {
            SubtitleSearchViewModel.UiState.Loading -> Centered {
                OwnTVSpinner()
                Spacer(Modifier.height(12.mpx))
                Text(stringResource(R.string.player_subtitles_working), style = stageText(24, 500), color = StageColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            SubtitleSearchViewModel.UiState.Empty -> Message(
                stringResource(R.string.player_subtitles_no_matches_all_languages),
                primary = stringResource(R.string.player_subtitles_edit_search), onPrimary = { editing = true },
                secondary = close, onSecondary = onDismiss,
            )
            is SubtitleSearchViewModel.UiState.Error -> Message(
                stringResource(
                    when (s.kind) {
                        SubtitleSearchViewModel.UiState.ErrorKind.NETWORK -> R.string.online_subtitles_unreachable
                        SubtitleSearchViewModel.UiState.ErrorKind.DOWNLOAD -> R.string.online_subtitles_download_failed
                    },
                ),
                primary = stringResource(R.string.player_subtitles_try_again), onPrimary = vm::retry,
                secondary = close, onSecondary = onDismiss,
            )
            is SubtitleSearchViewModel.UiState.Results -> ResultsList(
                results = s.results,
                applying = applying,
                onSelect = vm::select,
                onEdit = { editing = true },
                onLanguage = if (s.moreLanguages) vm::chooseLanguage else null,
            )
            is SubtitleSearchViewModel.UiState.Languages -> LanguageList(s.counts, s.noneOfOwn, onSelect = vm::showLanguage, onEdit = { editing = true })
        }
        val credit = when (val s = state) {
            is SubtitleSearchViewModel.UiState.Results -> s.title
            is SubtitleSearchViewModel.UiState.Languages -> s.title
            else -> null
        }?.let { title ->
            stringResource(R.string.online_subtitles_credit_for, title.year?.let { "${title.name} ($it)" } ?: title.name)
        } ?: stringResource(R.string.online_subtitles_credit)
        Text(
            credit, style = stageText(20, 500), color = StageColors.Dim, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 22.mpx),
        )
    }
}

@Composable
private fun ResultsList(
    results: List<OnlineSubtitle>,
    applying: String?,
    onSelect: (OnlineSubtitle) -> Unit,
    onEdit: () -> Unit,
    onLanguage: (() -> Unit)?,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(results) { runCatching { firstFocus.requestFocus() } }
    val locale = LocalConfiguration.current.locales[0]
    val unnamed = stringResource(R.string.player_subtitles_subtitle)
    Column {
        // Above the list, one press Up from the first result: the list can be long.
        ListButtons {
            StagePopupButton(stringResource(R.string.player_subtitles_edit_search), onClick = onEdit, primary = false)
            onLanguage?.let { StagePopupButton(stringResource(R.string.online_subtitles_other_language), onClick = it, primary = false) }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.mpx), verticalArrangement = Arrangement.spacedBy(4.mpx)) {
            items(results, key = { it.id }) { subtitle ->
                StagePopupOption(
                    title = subtitleLanguageName(subtitle.language, locale),
                    subtitle = subtitle.releaseName.ifBlank { unnamed },
                    // Not disabled while one is loading: a disabled row would drop the focus.
                    onClick = { if (applying == null) onSelect(subtitle) },
                    modifier = if (subtitle == results.first()) Modifier.focusRequester(firstFocus) else Modifier,
                    trailing = {
                        if (applying == subtitle.id) OwnTVSpinner(sizeDp = 18)
                    },
                )
            }
        }
    }
}

/** The languages there are subtitles in, by name. */
@Composable
private fun LanguageList(counts: Map<String, Int>, noneOfOwn: Boolean, onSelect: (String) -> Unit, onEdit: () -> Unit) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(counts) { runCatching { firstFocus.requestFocus() } }
    val locale = LocalConfiguration.current.locales[0]
    val languages = remember(counts, locale) {
        counts.keys.map { it to subtitleLanguageName(it, locale) }.sortedWith(compareBy(Collator.getInstance(locale)) { it.second })
    }
    Column {
        if (noneOfOwn) {
            Text(stringResource(R.string.online_subtitles_none_of_own), style = stageText(24, 500), color = StageColors.Muted, modifier = Modifier.padding(bottom = 16.mpx))
            ListButtons { StagePopupButton(stringResource(R.string.player_subtitles_edit_search), onClick = onEdit, primary = false) }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.mpx), verticalArrangement = Arrangement.spacedBy(4.mpx)) {
            items(languages, key = { it.first }) { (code, name) ->
                StagePopupOption(
                    title = name,
                    value = localizedInteger(counts.getValue(code)),
                    onClick = { onSelect(code) },
                    modifier = if (code == languages.first().first) Modifier.focusRequester(firstFocus) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun ListButtons(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 16.mpx), horizontalArrangement = Arrangement.spacedBy(14.mpx), content = content)
}

/** The popup's buttons, bottom right as every Stage popup has them. */
@Composable
internal fun ButtonRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 24.mpx), horizontalArrangement = Arrangement.spacedBy(14.mpx, Alignment.End), content = content)
}

@Composable
private fun EditSearchField(initial: String, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    var value by remember { mutableStateOf(initial) }
    val fieldFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fieldFocus.requestFocus() } }
    Column {
        StagePopupLabel(stringResource(R.string.player_subtitles_edit_search))
        StageFieldRow(
            icon = OwnTVIcon.SEARCH,
            label = stringResource(R.string.player_subtitles_title_label),
            value = value,
            onValueChange = { value = it },
            modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus),
        )
        ButtonRow {
            StagePopupButton(stringResource(R.string.common_cancel), onClick = onCancel, primary = false)
            StagePopupButton(stringResource(R.string.player_subtitles_search), onClick = { onSubmit(value.trim()) })
        }
    }
}

@Composable
internal fun Message(
    text: String,
    primary: String,
    onPrimary: () -> Unit,
    secondary: String? = null,
    onSecondary: (() -> Unit)? = null,
    tertiary: String? = null,
    onTertiary: (() -> Unit)? = null,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column {
        Text(text, style = stageText(24, 500), color = StageColors.Muted)
        ButtonRow {
            secondary?.let { StagePopupButton(it, onClick = { onSecondary?.invoke() }, primary = false) }
            tertiary?.let { StagePopupButton(it, onClick = { onTertiary?.invoke() }, primary = false) }
            StagePopupButton(primary, onClick = onPrimary, modifier = Modifier.focusRequester(focus))
        }
    }
}

@Composable
internal fun Centered(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 24.mpx),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}
