package tv.own.owntv.features.groups

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import tv.own.owntv.ui.stage.listChange
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.R
import tv.own.owntv.features.live.edgeScrollSpec
import tv.own.owntv.features.setup.SetupBrand
import tv.own.owntv.features.setup.SetupButton
import tv.own.owntv.features.setup.SetupColumn
import tv.own.owntv.features.setup.SetupRowHeight
import tv.own.owntv.features.setup.SetupRowWidth
import tv.own.owntv.features.setup.WizardAction
import tv.own.owntv.features.setup.WizardStep
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.OwnTVPopup
import tv.own.owntv.ui.components.OwnTVSpinner
import tv.own.owntv.ui.components.formatCount
import tv.own.owntv.ui.components.longPressMenuGuard
import tv.own.owntv.ui.components.trapAllFocusExit
import tv.own.owntv.ui.stage.StageFocus
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageHintLine
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.stageBackground
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText
import java.util.Locale

/** Asks once per profile, over whatever screen is open, as soon as the playlist's groups are in. */
@Composable
internal fun GroupLanguagesQuestion(enabled: Boolean, onClosed: () -> Unit) {
    val vm: GroupLanguagesViewModel = koinViewModel()
    val ask by vm.ask.collectAsStateWithLifecycle()
    // Held open once shown: the answer itself makes [ask] false, and that must not close it half way.
    var open by remember { mutableStateOf(false) }
    // Not while a menu or another popup is open: that is a window over the app, and the page would come up under it.
    val isInFront = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(ask, enabled, isInFront) { if (ask && enabled && isInFront) open = true }
    if (open) GroupLanguagesPage(onDismiss = { open = false; onClosed() }, question = true)
}

/**
 * "Which languages do you watch?": the languages found in the playlist's own group names, most groups first,
 * and beside them what the group list becomes. OK picks one or takes it out; the number in its box is its
 * place in the order. Back and the button both keep what is picked, also when that is nothing: then the
 * lists stay in the provider's order. [question] is the first time, as a step of setting up: with something
 * picked already it opens on the button, so one press confirms it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GroupLanguagesPage(onDismiss: () -> Unit, question: Boolean = false) {
    val vm: GroupLanguagesViewModel = koinViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val locale = androidx.compose.ui.text.intl.Locale.current.platformLocale
    var picked by rememberSaveable(state.profileId) { mutableStateOf(languagesPicked(state, locale.language)) }
    // What is picked as the page opens is on top, so it is in sight in a playlist with thirty languages.
    val shown = remember(state.profileId) { picked.toMutableList() }
    val found = remember(state.profileId, state.found) {
        steadyOrder(shown, state.found).also { now -> shown.clear(); now.mapTo(shown) { it.code } }
    }
    val close = { vm.save(state.profileId, picked); onDismiss() }
    val button = remember { FocusRequester() }
    val firstRow = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    /** The language in focus, or null on the button. */
    var focused by remember { mutableStateOf<String?>(null) }
    BackHandler { close() }
    OwnTVPopup(onDismissRequest = close, stageLayout = true, stageScaled = false, page = stringResource(R.string.groups_languages_title)) {
        LaunchedEffect(found.isNotEmpty()) {
            withFrameNanos { }
            runCatching { (if (found.isEmpty() || question && picked.isNotEmpty()) button else firstRow).requestFocus() }
        }
        // A sync can take the language in focus off the list; the button is always there.
        LaunchedEffect(found) {
            withFrameNanos { }
            withFrameNanos { }
            if (!hasFocus) runCatching { button.requestFocus() }
        }
        BoxWithConstraints(
            Modifier.fillMaxSize().stageBackground().longPressMenuGuard().onFocusChanged { hasFocus = it.hasFocus }
                // Without the group the trap would sit on the list itself, and Left could never leave it for the button.
                .trapAllFocusExit().focusGroup(),
        ) {
            val width = with(LocalDensity.current) { constraints.maxWidth.toDp() }
            // With a large zoom there is not room for everything: the column goes first, then the preview.
            val both = SetupRowWidth + PreviewGap + PreviewWidth + StageFrame.End
            val withColumn = width >= StageFrame.Nav + StageFrame.Main + both - StageFrame.RowInset
            val start = StageFrame.Nav + if (withColumn) StageFrame.Main else StageFrame.Start
            val withPreview = width >= start + both - StageFrame.RowInset

            SetupBrand(Modifier.offset(y = StageFrame.HeadTop))
            if (withColumn) {
                val languages = stringResource(R.string.setup_step_languages)
                if (question) {
                    val steps = WizardStep.entries.flatMap { step ->
                        if (step == WizardStep.READY) listOf(languages, stringResource(step.label)) else listOf(stringResource(step.label))
                    }
                    SetupColumn(stringResource(R.string.setup_column_title), steps, steps.lastIndex - 1)
                } else {
                    SetupColumn(stringResource(R.string.content_live_groups), listOf(languages), 0)
                }
            }
            Column(
                Modifier
                    .padding(start = start - StageFrame.RowInset, end = StageFrame.End, top = StageFrame.HeadTop, bottom = 104.mpx)
                    .fillMaxSize(),
            ) {
                Text(
                    stringResource(R.string.groups_languages_title), style = stageText(44, 700, (-0.9).mpxSp), color = StageColors.Text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = StageFrame.RowInset).heightIn(min = StageFrame.HeadHeight),
                )
                Text(
                    stringResource(R.string.setup_languages_ask), style = stageText(27, 400), color = StageColors.Body,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = StageFrame.RowInset, top = 8.mpx),
                )
                if (loading) Row(
                    Modifier.padding(start = StageFrame.RowInset, top = 16.mpx), horizontalArrangement = Arrangement.spacedBy(14.mpx),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OwnTVSpinner(sizeDp = 16)
                    Text(
                        stringResource(R.string.sync_slow_notice), style = stageText(25, 600), color = StageColors.Text,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(Modifier.padding(top = 32.mpx).fillMaxSize(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f, fill = false).widthIn(max = SetupRowWidth)) {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides edgeScrollSpec) {
                            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.mpx)) {
                                itemsIndexed(found, key = { _, it -> it.code }) { i, language ->
                                    LanguageRow(
                                        language, locale,
                                        place = picked.indexOf(language.code) + 1,
                                        onClick = { picked = if (language.code in picked) picked - language.code else picked + language.code },
                                        modifier = Modifier
                                            .then(if (i == 0) Modifier.focusRequester(firstRow) else Modifier)
                                            // The button is below a list that can be long, so Left and Right are a short way to it.
                                            .focusProperties { left = button; right = button }
                                            .onFocusChanged { if (it.isFocused) focused = language.code },
                                    )
                                }
                            }
                        }
                        val label = stringResource(
                            when {
                                !question -> R.string.common_save
                                picked.isEmpty() -> R.string.setup_languages_continue_none
                                else -> R.string.setup_continue
                            },
                        )
                        Box(Modifier.padding(start = StageFrame.RowInset, top = 22.mpx).onFocusChanged { if (it.hasFocus) focused = null }) {
                            SetupButton(WizardAction(label, close, button))
                        }
                    }
                    if (withPreview) GroupListPreviewPanel(groupListPreview(picked, found), locale)
                }
            }
            StageHintLine(
                listOf(
                    stringResource(R.string.common_ok) to stringResource(
                        when {
                            focused == null -> if (question) R.string.setup_continue else R.string.setup_languages_key_save
                            focused in picked -> R.string.settings_customize_remove
                            else -> R.string.setup_languages_key_pick
                        },
                    ),
                    stringResource(R.string.common_back) to stringResource(R.string.setup_languages_key_back),
                ),
                Modifier.padding(start = start),
            )
        }
    }
}

private val PreviewWidth = 400.mpx
private val PreviewGap = 92.mpx

/** One language: its place in the order in a box, its name, and how much of it there is. */
@Composable
private fun LanguageRow(language: LanguageFound, locale: Locale, place: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val surface = if (place > 0) stageAccent.accent.copy(alpha = 0.11f) else StageColors.ControlFill
    StageSurface(
        onClick = onClick,
        idle = Modifier.background(surface, RoundedCornerShape(StageRadii.Row)),
        radius = StageRadii.Row,
        focusStyle = StageFocus.FX,
        modifier = modifier.fillMaxWidth().heightIn(min = SetupRowHeight),
    ) { focused ->
        val a = stageAccent
        val on = place > 0
        Row(Modifier.fillMaxWidth().padding(start = 12.mpx, end = 24.mpx), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(52.mpx).listChange(place)
                    .then(
                        if (on) Modifier.background(a.accent, RoundedCornerShape(StageRadii.Row))
                        else Modifier.border(2.mpx, if (focused) LocalStagePalette.current.focusInk else StageColors.LineStrong, RoundedCornerShape(StageRadii.Row)),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (on) Text(formatCount(place), style = stageText(28, 700), color = a.onFill, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                GroupLanguage.label(language.code, locale), style = stageText(32, 600), color = if (on) a.accent else StageColors.Text,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 22.mpx, end = 16.mpx).weight(1f),
            )
            Text(languageSize(language), style = stageText(24, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** "44 groups, 1,234 channels"; only the groups for a language that has nothing but films and series. */
@Composable
private fun languageSize(language: LanguageFound): String {
    val groups = pluralStringResource(R.plurals.groups_count, language.groups, formatCount(language.groups))
    if (language.channels == 0) return groups
    return stringResource(
        R.string.setup_languages_size, groups,
        pluralStringResource(R.plurals.setup_languages_channels, language.channels, formatCount(language.channels)),
    )
}

/** What the group list becomes with the languages picked now. Only to look at. */
@Composable
private fun GroupListPreviewPanel(preview: GroupListPreview, locale: Locale) {
    val line = StageColors.Line
    Column(
        Modifier
            .width(PreviewWidth)
            .listChange(preview.shown.map { it.code })
            .background(StageColors.Panel, RoundedCornerShape(16.mpx))
            .padding(start = 28.mpx, end = 28.mpx, top = 26.mpx, bottom = 30.mpx),
    ) {
        Text(stringResource(R.string.setup_languages_preview), style = stageText(30, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val small = stageText(23, 500).copy(lineHeight = 31.mpxSp)
        if (preview.shown.isEmpty()) {
            Text(stringResource(R.string.groups_languages_none), style = small, color = StageColors.Muted, modifier = Modifier.padding(top = 14.mpx))
            return@Column
        }
        preview.shown.forEachIndexed { index, language ->
            Text(
                formatCount(index + 1) + "   " + GroupLanguage.label(language.code, locale), style = stageText(26, 700).copy(lineHeight = 40.mpxSp), color = stageAccent.accent,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 18.mpx),
            )
            language.examples.forEach { name ->
                Text(
                    name, style = stageText(28, 600).copy(lineHeight = 46.mpxSp), color = StageColors.Text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 24.mpx),
                )
            }
        }
        if (preview.rest.isNotEmpty()) {
            Text(
                stringResource(R.string.setup_languages_preview_then, preview.rest.joinToString(", ") { GroupLanguage.label(it, locale) }),
                style = small, color = StageColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.mpx),
            )
        }
        Row(
            Modifier
                .padding(top = 22.mpx)
                .fillMaxWidth()
                .drawBehind { drawRect(line, size = Size(size.width, 2.mpx.toPx())) }
                .padding(top = 16.mpx)
                .height(44.mpx),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.groups_others), style = stageText(26, 700), color = StageColors.Muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            OwnTVIcon(OwnTVIcon.CHEVRON, StageColors.Muted, Modifier.size(28.mpx))
        }
        Text(stringResource(R.string.setup_languages_preview_others), style = small, color = StageColors.Muted, modifier = Modifier.padding(top = 4.mpx))
    }
}
