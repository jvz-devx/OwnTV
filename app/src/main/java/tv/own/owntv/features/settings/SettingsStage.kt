package tv.own.owntv.features.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.draw.clip
import tv.own.owntv.ui.stage.listChange
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.coerceAtMost
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.core.i18n.stepDirection
import tv.own.owntv.features.live.edgeScrollSpec
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.trapAllFocusExit
import tv.own.owntv.ui.stage.FocusTrail
import tv.own.owntv.ui.stage.LocalFocusTrail
import tv.own.owntv.ui.stage.StageFocus
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageHeader
import tv.own.owntv.ui.stage.StageHintLine
import tv.own.owntv.ui.stage.StageKeyHints
import tv.own.owntv.ui.stage.StagePopupRadio
import tv.own.owntv.ui.stage.StageSearchField
import tv.own.owntv.ui.stage.StageStepper
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.StageSwitch
import tv.own.owntv.ui.stage.StageTag
import tv.own.owntv.ui.stage.focusTrail
import tv.own.owntv.ui.stage.rememberFocusTrail
import tv.own.owntv.ui.stage.stageControl
import tv.own.owntv.ui.stage.stageGlass
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/*
 * The pages of Settings. A page is the main part beside the Settings column: its name on the header line, one
 * row per setting (name, one line, value at the end), the longer explanation of the row in focus under the
 * rows, and the line of key hints. A page whose rows carry actions of their own (Playlists, Customize) shows
 * those in a side panel at the end instead.
 *
 * The setup wizard uses the same pages without the column, over the whole screen.
 */

/** A setting's row: name and line above each other. */
private const val ROW_HEIGHT = 92

/** Between the rows and the side panel. */
private const val SIDE_GAP = 40

/** Three lines of explanation under the rows. */
private const val HELP_HEIGHT = 100

/**
 * True beside the column of Settings. There ◀ goes back to the column, so a row never keeps ◀ ▶ for itself:
 * OK opens or changes its value.
 */
val LocalBesideSettingsColumn = staticCompositionLocalOf { false }

/**
 * Whether focus is somewhere in Settings. While it is in the menu, Back belongs to the shell: a page that took
 * it there put the focus back in Settings, and the question to close the app could never be reached. True
 * where a settings page has the screen to itself.
 */
val LocalSettingsFocused = compositionLocalOf { true }

/** Back for a page of Settings. It does nothing while focus is in the menu ([LocalSettingsFocused]). */
@Composable
fun SettingsBackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    androidx.activity.compose.BackHandler(enabled = enabled && LocalSettingsFocused.current, onBack = onBack)
}

/** What a settings row shows at its end. */
sealed interface SettingValue {
    /** A switch; OK flips it. */
    class Switch(val on: Boolean) : SettingValue
    /** A choice made in a picker, with ▾. */
    class Choice(val text: String) : SettingValue
    /** Opens a screen of its own: a text (may be empty) and ›. The only place a chevron appears. */
    class Opens(val text: String?) : SettingValue
    /** A number: OK opens the stepper. Away from Settings ◀ ▶ change it in place. */
    class Stepper(val text: String) : SettingValue
    /** The options side by side, the chosen one lit; OK moves the choice. Away from Settings ◀ ▶ do too. */
    class Segmented(val options: List<String>, val selected: Int) : SettingValue
    /** "19 saved · Reset". With nothing saved, just the "None saved" text. */
    class Saved(val text: String, val any: Boolean) : SettingValue
    /** A plain action word in full text colour ("Forget", "Check now"). */
    class Action(val text: String) : SettingValue
    /** Anything else drawn there (accent swatches, profile tags). */
    class Custom(val content: @Composable () -> Unit) : SettingValue
}

/**
 * What the page says about the focused row: the long [text], and for a row whose value is picked from a
 * list the [choices] with the current one ([chosen]) and the [recommended] one.
 */
@Stable
data class SettingHelp(
    val title: String,
    val text: String,
    val choices: List<String> = emptyList(),
    val chosen: Int = -1,
    val recommended: Int = -1,
    val hints: List<Pair<String, String>> = emptyList(),
    /** Drawn under the text in the side panel: what can be done with a playlist, a home row, a subtitle. */
    val extra: (@Composable () -> Unit)? = null,
    /** Drawn at the end of the side panel (Customize's span help). */
    val footer: (@Composable () -> Unit)? = null,
    val rowKey: String? = null,
)

/**
 * What a row opens over its page instead of a popup: a choice list, a stepper. [owner] tells the one that
 * opened it from a later one. [title] and [body] head the sheet when no row stands behind it (opened from
 * search); otherwise the row's own words do.
 */
class PanelEditor(
    val owner: Any,
    val onDismiss: () -> Unit,
    val title: String?,
    val body: String?,
    val content: @Composable ColumnScope.(help: SettingHelp?) -> Unit,
)

/** A choice list for [PanelChoices]. */
class PanelPicker(
    val options: List<Pair<String, String>>,
    val selected: String,
    val onSelect: (String) -> Unit,
    val descriptions: Map<String, String>,
    val searchable: Boolean,
    /** Drawn under an option. */
    val preview: (@Composable (String) -> Unit)? = null,
)

/** What the focused row tells its page: its help, its hints, and what it opened. */
@Stable
class SettingsPanelState {
    var help by mutableStateOf<SettingHelp?>(null)

    /** The focused row's own line: the explanation under the rows is left out when it only repeats it. */
    var line by mutableStateOf<String?>(null)
        private set
    var editor by mutableStateOf<PanelEditor?>(null)

    /** The row that opened [editor]: focus goes back to it when the sheet closes. */
    var opener: FocusRequester? = null

    /** The row that had focus last, for coming back from the column. */
    var lastRow: FocusRequester? = null
        private set

    /** The focus is on its way back to a row: until it is there, the keys of the column would be the wrong ones. */
    var isComingBack by mutableStateOf(false)

    /** How many rows on the page have actions or notes for the side panel; with none, the rows get its room. */
    var sideRows by mutableIntStateOf(0)

    fun show(help: SettingHelp?, line: String?, row: FocusRequester) {
        this.help = help
        this.line = line
        lastRow = row
    }
}

val LocalSettingsPanel = staticCompositionLocalOf<SettingsPanelState?> { null }

/**
 * The words for the row [key]: its long explanation from [SETTING_HELP] (falling back to the
 * row's own line), the choices, and key hints from what the row does.
 */
@Composable
fun settingHelp(
    key: String?,
    title: String,
    desc: String?,
    value: SettingValue?,
    choices: List<String> = emptyList(),
    chosen: Int = -1,
    recommended: Int = -1,
    pinnable: Boolean = true,
): SettingHelp {
    val text = key?.let { SETTING_HELP[it] }?.let { stringResource(it, *NO_ARGS) } ?: desc.orEmpty()
    // A switch lists On and Off as its choices.
    if (value is SettingValue.Switch && choices.isEmpty()) {
        val rec = key?.let { SWITCH_RECOMMENDED[it] }?.let { if (it) 0 else 1 } ?: -1
        return SettingHelp(
            title, text,
            listOf(stringResource(R.string.common_on), stringResource(R.string.common_off)),
            if (value.on) 0 else 1, rec, settingHints(value, pinnable), rowKey = key,
        )
    }
    // A choice row that was handed no index finds its current value among the choices by its label.
    val current = if (chosen >= 0) chosen else when (value) {
        is SettingValue.Choice -> choices.indexOf(value.text)
        is SettingValue.Segmented -> value.selected
        else -> -1
    }
    return SettingHelp(title, text, choices, current, recommended, settingHints(value, pinnable), rowKey = key)
}

/** A row's name and short line: the page's own wording where [SETTING_TITLE] / [SETTING_LINE] have one. */
class SettingWords(val title: String, val line: String?)

@Composable
fun settingWords(key: String?, title: String, desc: String?): SettingWords = SettingWords(
    key?.let { SETTING_TITLE[it] }?.let { stringResource(it) } ?: title,
    key?.let { SETTING_LINE[it] }?.let { stringResource(it, *NO_ARGS) } ?: desc,
)

/** Key hints for a row, from what pressing it does. [pinnable] adds "Hold OK · Pin to Quick". */
@Composable
fun settingHints(value: SettingValue?, pinnable: Boolean = true): List<Pair<String, String>> {
    val ok = stringResource(R.string.common_ok)
    val change = stringResource(R.string.settings_key_change)
    val keys = when (value) {
        is SettingValue.Stepper -> listOf(ok to stringResource(R.string.settings_key_open), STEP_KEYS to change)
        is SettingValue.Segmented -> listOf(STEP_KEYS to change)
        is SettingValue.Switch -> listOf(ok to stringResource(R.string.settings_key_switch))
        is SettingValue.Opens, null -> listOf(ok to stringResource(R.string.settings_key_open))
        else -> listOf(ok to change)
    }
    return keys + listOfNotNull(
        if (pinnable) stringResource(R.string.content_key_hold_ok) to stringResource(R.string.settings_row_menu_pin) else null,
        stringResource(R.string.common_back) to stringResource(R.string.common_nav_settings),
    )
}

internal const val STEP_KEYS = "◀ ▶"

/** The hints of a row that steps with ◀ ▶ as they are beside the column, where only [ok] changes it. */
internal fun hintsBesideColumn(hints: List<Pair<String, String>>, ok: String): List<Pair<String, String>> =
    hints.map { (key, label) -> (if (key == STEP_KEYS) ok else key) to label }.distinctBy { it.first }

/** About how many letters of a row's line are readable beside a value. */
private const val LINE_FITS = 80

/** The help under the rows: what the row's own [line] does not say yet, then the recommended choice. */
internal fun helpUnderRows(help: SettingHelp?, line: String?, recommended: (String) -> String): String {
    if (help == null) return ""
    // A row's line is one line: a long one is cut there, so it is written out here.
    val text = help.text.takeIf { it.isNotBlank() && (it != line || it.length > LINE_FITS) }
    return listOfNotNull(text, help.choices.getOrNull(help.recommended)?.let(recommended)).joinToString(" ")
}

/**
 * One page of settings: header, [rows], what the row in focus means, and the key hints. [panelTop] is drawn
 * at the top of the side panel (the QR code of a phone page).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StageSettingsPage(
    title: String,
    count: String,
    scroll: ScrollState,
    modifier: Modifier = Modifier,
    /** On the rows: requesting it puts focus on the page's first row. */
    rowsFocus: FocusRequester = remember { FocusRequester() },
    panel: SettingsPanelState = remember { SettingsPanelState() },
    panelTop: (@Composable ColumnScope.() -> Unit)? = null,
    /** The path to this page ("Sources", "EPG sources" for the form of one feed). */
    parents: List<String> = emptyList(),
    /** A page's own tools on the header line. */
    tools: (@Composable RowScope.() -> Unit)? = null,
    /** A list page's tool row (Customize's tabs, Sort, Filter…), above the rows. */
    toolbar: (@Composable RowScope.() -> Unit)? = null,
    /** A list too long for one column (Customize): drawn in place of [rows], given the rows' position. */
    list: (@Composable (Modifier) -> Unit)? = null,
    /** Off: the path starts at [parents] ("Add a source › Type it here"), not at Settings. */
    settingsRoot: Boolean = true,
    preview: (@Composable (String?, Modifier) -> Unit)? = null,
    rows: @Composable ColumnScope.() -> Unit = {},
) {
    val beside = LocalBesideSettingsColumn.current
    val from = parents.lastOrNull() ?: stringResource(R.string.common_nav_settings).takeIf { settingsRoot }
    // Popups opened from this page are labelled with its path, "SETTINGS · PLAYER".
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val eyebrow = (if (from != null) stringResource(R.string.settings_breadcrumb_eyebrow, from, title) else title).uppercase(locale)
    var inside by remember { mutableStateOf(false) }
    CompositionLocalProvider(LocalSettingsPanel provides panel, tv.own.owntv.ui.stage.LocalPopupEyebrow provides eyebrow) {
        BoxWithConstraints(modifier.fillMaxSize().onFocusChanged { inside = it.hasFocus }) {
            val start = if (beside) StageFrame.Main - StageFrame.Column else StageFrame.Nav
            val main = maxWidth - start - StageFrame.End
            val withPreview = preview != null && main >= 1140.mpx && maxHeight >= 880.mpx &&
                androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.18f
            val side = withPreview || panelTop != null || list != null || panel.sideRows > 0
            val sideWidth = if (withPreview) 498.mpx else if (beside) 440.mpx else 560.mpx
            val rowsWidth = if (side) main - sideWidth - SIDE_GAP.mpx else main
            // The column already marks the group, so the path is only written where it says more.
            val path = from != null && tools == null && (!beside || !settingsRoot || parents.size > 1)
            StageHeader(
                title = if (path) stringResource(R.string.settings_breadcrumb, from.orEmpty(), title) else title,
                modifier = Modifier.padding(start = start),
                count = count.ifEmpty { null },
                large = !beside || preview != null,
                tools = tools,
            )
            if (toolbar != null) {
                Row(
                    Modifier.padding(start = start, top = StageFrame.BodyTop).width(rowsWidth).height(72.mpx),
                    horizontalArrangement = Arrangement.spacedBy(8.mpx),
                    verticalAlignment = Alignment.CenterVertically,
                    content = toolbar,
                )
            }
            val body = Modifier
                .padding(
                    start = start - StageFrame.RowInset,
                    top = StageFrame.BodyTop + if (toolbar != null) 84.mpx else 0.mpx,
                    bottom = StageFrame.BodyBottom + if (side) 0.mpx else (HELP_HEIGHT + 12).mpx,
                )
                .width(rowsWidth + StageFrame.RowInset * 2)
                .fillMaxHeight()
            if (list != null) list(body)
            else {
                val trail = rememberFocusTrail(FocusTrail.SHORT) { scroll.isScrollInProgress }
                CompositionLocalProvider(LocalBringIntoViewSpec provides edgeScrollSpec, LocalFocusTrail provides trail, LocalContextRows provides withPreview) {
                    Column(
                        body.focusTrail(trail).focusRequester(rowsFocus).focusGroup().verticalScroll(scroll).padding(bottom = 24.mpx),
                        verticalArrangement = Arrangement.spacedBy(4.mpx),
                        content = rows,
                    )
                }
            }
            val help = panel.help
            val editor = panel.editor
            if (withPreview && preview != null) {
                ContextPanel(
                    preview, help, panel.line, title,
                    Modifier.align(Alignment.TopEnd).padding(top = StageFrame.BodyTop, end = StageFrame.End, bottom = StageFrame.BodyBottom)
                        .width(sideWidth).fillMaxHeight(),
                )
            } else if (side) {
                Column(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = StageFrame.BodyTop, end = StageFrame.End)
                        .width(sideWidth)
                        .heightIn(max = maxHeight - StageFrame.BodyTop - StageFrame.BodyBottom)
                        .background(StageColors.Panel, RoundedCornerShape(StageRadii.Sheet))
                        .verticalScroll(rememberScrollState())
                        .padding(28.mpx),
                ) {
                    // A row that brings its own picture shows it in place of the page's.
                    if (panelTop != null && help?.extra == null) panelTop()
                    if (help != null) SettingPanelBody(help)
                }
            } else if (editor == null) {
                val recommended = stringResource(R.string.settings_recommended_value)
                val text = helpUnderRows(help, panel.line) { recommended.format(locale, it) }
                Text(
                    text,
                    // The few texts longer than three lines of 24 fit at 22.
                    style = stageText(if (text.length > 250) 22 else 24, 500).copy(lineHeight = 32.mpxSp),
                    color = StageColors.Muted, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = start, bottom = StageFrame.BodyBottom)
                        .width(rowsWidth)
                        .height(HELP_HEIGHT.mpx),
                )
            }
            if (editor == null) {
                StageHintLine(
                    if (inside || !beside || panel.isComingBack) help?.hints.orEmpty() else listOf(
                        stringResource(R.string.common_ok) to stringResource(R.string.settings_key_open),
                        stringResource(R.string.common_back) to stringResource(R.string.content_key_menu),
                    ),
                    Modifier.padding(start = start),
                )
            } else {
                // Keyed: a second list opened from the first (a playlist, then its choices) starts fresh and
                // takes focus itself. Reusing the first one's state left focus on a row that was gone.
                androidx.compose.runtime.key(editor.owner) {
                    SettingEditorSheet(
                        editor, help,
                        onClosed = { panel.opener?.let { r -> runCatching { r.requestFocus() } } },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = StageFrame.BodyTop, end = StageFrame.End)
                            .width(760.mpx.coerceAtMost(main))
                            .heightIn(max = maxHeight - StageFrame.BodyTop - StageFrame.HintBottom),
                    )
                }
            }
        }
    }
}

private val LocalContextRows = staticCompositionLocalOf { false }

/** The sample stays in place. Only the copy changes as the remote moves through the list. */
@Composable
private fun ContextPanel(
    preview: @Composable (String?, Modifier) -> Unit,
    help: SettingHelp?,
    line: String?,
    title: String,
    modifier: Modifier,
) {
    val accent = stageAccent.accent
    val current = help?.choices?.getOrNull(help.chosen)
    val recommended = help?.choices?.getOrNull(help.recommended)
    Column(
        modifier.clip(RoundedCornerShape(StageRadii.Sheet)).background(StageColors.Panel)
            .verticalScroll(androidx.compose.runtime.key(help?.title) { rememberScrollState() }).padding(24.mpx),
    ) {
        preview(help?.rowKey, Modifier.fillMaxWidth().height(260.mpx))
        Spacer(Modifier.height(24.mpx))
        Column(Modifier.fillMaxWidth().listChange(help?.title)) {
            Text(help?.title?.takeIf { it.isNotBlank() } ?: title, style = stageText(30, 700),
                color = StageColors.Text, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (!current.isNullOrBlank()) {
                Text(current, style = stageText(25, 600), color = accent, modifier = Modifier.padding(top = 8.mpx))
            }
            val body = help?.text?.takeIf { it.isNotBlank() } ?: line
            if (!body.isNullOrBlank()) Text(body, style = stageText(25, 500).copy(lineHeight = 34.mpxSp),
                color = StageColors.Body, modifier = Modifier.padding(top = 14.mpx))
            if (recommended != null && recommended != current) Text(
                stringResource(R.string.settings_recommended_value, recommended), style = stageText(23, 600),
                color = accent, modifier = Modifier.padding(top = 16.mpx),
            )
            help?.extra?.invoke()
            help?.footer?.invoke()
        }
    }
}

/** A small heading inside the side panel or a sheet ("Choices", "How to select more"). */
@Composable
fun SettingPanelHeading(text: String, modifier: Modifier = Modifier) {
    Text(text, style = stageText(24, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier.padding(bottom = 8.mpx))
}

@Composable
private fun PanelLine() {
    Box(Modifier.padding(top = 22.mpx, bottom = 18.mpx).fillMaxWidth().height(2.mpx).background(StageColors.Line))
}

@Composable
private fun SettingPanelBody(help: SettingHelp) {
    if (help.title.isNotEmpty()) {
        Text(help.title, style = stageText(28, 600), color = StageColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 10.mpx))
    }
    if (help.text.isNotBlank()) Text(help.text, style = stageText(24, 500).copy(lineHeight = 33.mpxSp), color = StageColors.Body)
    help.extra?.invoke()
    if (help.choices.isNotEmpty()) {
        PanelLine()
        SettingPanelHeading(stringResource(R.string.settings_panel_choices))
        help.choices.forEachIndexed { i, label ->
            val on = i == help.chosen
            Row(Modifier.heightIn(min = 48.mpx), horizontalArrangement = Arrangement.spacedBy(14.mpx), verticalAlignment = Alignment.CenterVertically) {
                StageRadio(on)
                Text(label, style = stageText(24, 500), color = if (on) StageColors.Text else StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    // A long choice gives way to the Recommended tag, never the other way round.
                    modifier = Modifier.weight(1f, fill = false))
                if (i == help.recommended) StageTag(stringResource(R.string.settings_panel_recommended))
            }
        }
    }
    help.footer?.invoke()
}

/**
 * Opens [content] in a sheet over the page while this is composed: the way a settings row edits its value
 * without a popup. Returns false off a settings page or inside a popup, where the caller draws its own popup
 * instead. [title] and [body] head the sheet when it was opened from search, where no row has said them.
 */
@Composable
fun panelEditor(
    onDismiss: () -> Unit,
    title: String? = null,
    body: String? = null,
    content: @Composable ColumnScope.(help: SettingHelp?) -> Unit,
): Boolean {
    val panel = LocalSettingsPanel.current
    if (panel == null) return false
    val token = remember { Any() }
    val editor = PanelEditor(token, onDismiss, title, body, content)
    SideEffect { panel.editor = editor }
    DisposableEffect(panel) { onDispose { if (panel.editor?.owner === token) panel.editor = null } }
    return true
}

/** The sheet of an open editor: the setting's name, what it does, then the choices. Back closes it; focus returns to the row after. */
@Composable
private fun SettingEditorSheet(editor: PanelEditor, help: SettingHelp?, onClosed: () -> Unit, modifier: Modifier) {
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(editor.owner) { onDispose { view.post { onClosed() } } }
    androidx.activity.compose.BackHandler { editor.onDismiss() }
    Column(modifier.stageGlass(StageRadii.Sheet, overContent = true).padding(30.mpx)) {
        val title = help?.title?.ifEmpty { null } ?: editor.title
        val body = help?.text?.ifBlank { null } ?: editor.body
        if (title != null) Text(title, style = stageText(34, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (body != null) Text(body, style = stageText(24, 500).copy(lineHeight = 33.mpxSp), color = StageColors.Muted, maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.mpx))
        PanelLine()
        editor.content(this, help)
    }
}

/**
 * A choice list in the sheet: focus starts on the current one, ▲ ▼ move, OK picks, ◀ or Back closes without
 * a change. Focus never leaves the list.
 */
@Composable
fun ColumnScope.PanelChoices(picker: PanelPicker, help: SettingHelp?, onDismiss: () -> Unit) {
    val pickerLayoutDirection = LocalLayoutDirection.current
    var query by remember { mutableStateOf("") }
    val shown = if (picker.searchable && query.isNotBlank()) {
        picker.options.filter { it.second.contains(query.trim(), ignoreCase = true) }
    } else picker.options
    val selIndex = shown.indexOfFirst { it.first == picker.selected }.coerceAtLeast(0)
    val recommended = help?.choices?.getOrNull(help.recommended)
    val first = remember { FocusRequester() }
    val search = remember { FocusRequester() }
    val list = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (selIndex - 2).coerceAtLeast(0))
    LaunchedEffect(Unit) {
        // The list is composed in the frame the row is clicked; focus it once it is placed.
        kotlinx.coroutines.delay(60)
        runCatching { (if (picker.searchable) search else first).requestFocus() }
    }
    Column(
        // After the list's own controls: the search text cursor and its microphone use this arrow first.
        Modifier.weight(1f, fill = false).trapAllFocusExit().focusGroup().onKeyEvent { e ->
            if (e.key.horizontalDirection(pickerLayoutDirection) == HorizontalDirection.START && e.type == KeyEventType.KeyDown) { onDismiss(); true } else false
        },
    ) {
        if (picker.searchable) {
            StageSearchField(
                query = query,
                onQueryChange = { query = it },
                placeholder = stringResource(R.string.common_search_hint),
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.mpx),
                fieldModifier = Modifier.focusRequester(search),
                height = 60.mpx,
            )
        }
        androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f, fill = false), state = list, verticalArrangement = Arrangement.spacedBy(4.mpx)) {
            items(shown.size, key = { shown[it].first }) { i ->
                val (value, label) = shown[i]
                StageSurface(
                    onClick = { picker.onSelect(value) },
                    radius = StageRadii.Row,
                    focusStyle = StageFocus.FX,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 64.mpx).then(if (i == selIndex) Modifier.focusRequester(first) else Modifier),
                ) { _ ->
                    Row(Modifier.padding(horizontal = 16.mpx, vertical = 10.mpx), horizontalArrangement = Arrangement.spacedBy(16.mpx), verticalAlignment = Alignment.CenterVertically) {
                        StageRadio(value == picker.selected)
                        Column(Modifier.weight(1f, fill = false)) {
                            Text(label, style = stageText(26, 500), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            picker.descriptions[value]?.let { Text(it, style = stageText(22, 500), color = StageColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                            picker.preview?.let { Box(Modifier.padding(top = 8.mpx)) { it(value) } }
                        }
                        if (label == recommended) StageTag(stringResource(R.string.settings_panel_recommended))
                    }
                }
            }
        }
    }
    StageKeyHints(
        listOf(
            "▲ ▼" to stringResource(R.string.content_key_select),
            stringResource(R.string.common_ok) to stringResource(R.string.settings_key_change),
            stringResource(R.string.common_back) to stringResource(R.string.common_cancel),
        ),
        Modifier.padding(top = 20.mpx),
    )
}

/**
 * A number changed in the sheet: the value between ◀ ▶, which change it at once, then Reset and Done. Back or
 * Done closes.
 */
@Composable
fun PanelStepper(
    value: String,
    onStep: (Int) -> Unit,
    onReset: (() -> Unit)?,
    onDone: () -> Unit,
    /** Drawn above the value: what the setting does, live (Popup size's sample popup). */
    preview: (@Composable () -> Unit)? = null,
    /** The value is kept only on OK (the day steppers): the button says OK and Back cancels. */
    confirm: Boolean = false,
) {
    val stepLayoutDirection = LocalLayoutDirection.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { first.requestFocus() } }
    preview?.let { Box(Modifier.fillMaxWidth().padding(bottom = 18.mpx), contentAlignment = Alignment.Center) { it() } }
    Column(Modifier.trapAllFocusExit().focusGroup()) {
        StageSurface(
            onClick = onDone,
            radius = StageRadii.Row,
            focusStyle = StageFocus.FX,
            modifier = Modifier.fillMaxWidth().height(92.mpx).focusRequester(first).onPreviewKeyEvent { e ->
                val d = e.key.stepDirection(stepLayoutDirection)
                if (d != 0 && e.type == KeyEventType.KeyDown) onStep(d)
                d != 0
            },
            contentAlignment = Alignment.Center,
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 22.mpx), verticalAlignment = Alignment.CenterVertically) {
                OwnTVIcon(OwnTVIcon.CHEVRON, StageColors.Muted, Modifier.size(32.mpx).graphicsLayer { rotationZ = 180f })
                Text(value, style = stageText(38, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.weight(1f))
                OwnTVIcon(OwnTVIcon.CHEVRON, StageColors.Muted, Modifier.size(32.mpx))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 18.mpx), horizontalArrangement = Arrangement.spacedBy(12.mpx, Alignment.End)) {
            if (onReset != null) tv.own.owntv.ui.stage.StageButton(stringResource(R.string.common_reset), onClick = onReset)
            tv.own.owntv.ui.stage.StageButton(stringResource(if (confirm) R.string.common_ok else R.string.common_done), onClick = onDone, tinted = true)
        }
    }
    StageKeyHints(
        listOf(
            STEP_KEYS to stringResource(R.string.settings_key_change),
            stringResource(R.string.common_back) to stringResource(if (confirm) R.string.common_cancel else R.string.common_done),
        ),
        Modifier.padding(top = 20.mpx),
    )
}

/** A few on/off values in the sheet (External player's sections): one switch row each, then Done. */
@Composable
fun PanelSwitches(items: List<Triple<String, Boolean, () -> Unit>>, onDone: () -> Unit) {
    val first = remember { FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { first.requestFocus() } }
    Column(Modifier.trapAllFocusExit().focusGroup()) {
        items.forEachIndexed { i, (label, on, toggle) ->
            tv.own.owntv.ui.stage.StagePopupOption(
                title = label, onClick = toggle,
                modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                trailing = { tv.own.owntv.ui.stage.StageSwitch(on) },
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 16.mpx), horizontalArrangement = Arrangement.End) {
            tv.own.owntv.ui.stage.StageButton(stringResource(R.string.common_done), onClick = onDone, tinted = true)
        }
    }
}

/**
 * The exit question as a real popup draws it at [sizePercent] and the user's popup font size, not
 * focusable: Popup size's live sample above its stepper.
 */
@Composable
fun PopupSizeSample(sizePercent: Int) {
    val base = androidx.compose.ui.platform.LocalDensity.current
    val sized = androidx.compose.ui.unit.Density(
        density = base.density * tv.own.owntv.core.theme.PopupSizeScale.factor(sizePercent),
        fontScale = base.fontScale / tv.own.owntv.ui.theme.LocalUiFontScaleFactor.current * tv.own.owntv.ui.theme.LocalPopupFontScaleFactor.current,
    )
    val a = stageAccent
    CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides sized) {
        Column(Modifier.width(560.mpx).stageGlass(StageRadii.Sheet, overContent = true).padding(30.mpx)) {
            Text(stringResource(R.string.content_exit_owntv), style = stageText(38, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.content_exit_confirmation), style = stageText(24, 500), color = StageColors.Muted, modifier = Modifier.padding(top = 10.mpx))
            Row(Modifier.fillMaxWidth().padding(top = 36.mpx), horizontalArrangement = Arrangement.spacedBy(14.mpx, Alignment.End)) {
                Box(Modifier.height(64.mpx).background(a.focus, RoundedCornerShape(StageRadii.Button)).padding(horizontal = 26.mpx), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.common_cancel), style = stageText(26, 600), color = a.onAccent, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                Box(Modifier.height(64.mpx).background(a.accent.copy(alpha = 0.2f), RoundedCornerShape(StageRadii.Button)).padding(horizontal = 26.mpx), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.common_exit), style = stageText(26, 600), color = a.accent, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** A "label  value" line in the side panel (an account's details). */
@Composable
fun SettingPanelLine(label: String, value: String) {
    Row(Modifier.padding(vertical = 4.mpx), horizontalArrangement = Arrangement.spacedBy(12.mpx)) {
        Text(label, style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = stageText(22, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The radio of a choice, the same one popups use. */
@Composable
fun StageRadio(on: Boolean) = StagePopupRadio(on, focused = false)

/** "Player 8" above a part of a page. [first] = the page's first heading, which needs no room above it. */
@Composable
fun StageSettingsHeading(text: String, count: Int?, first: Boolean = false) {
    Row(
        Modifier.padding(start = StageFrame.RowInset, top = if (first) 0.mpx else 22.mpx, bottom = 6.mpx),
        horizontalArrangement = Arrangement.spacedBy(12.mpx),
    ) {
        Text(text, style = stageText(24, 600), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // A heading over a single setting carries no count (Home's NOW TRENDING).
        if (count != null) Text(count.toString(), style = stageText(24, 500), color = StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A setting: icon, name, one line under it, and the value at the end. A held OK calls [onLongClick] (pin to
 * Quick) without the release also firing [onClick]. [onStep] receives −1 / +1 for ◀ ▶ on a stepper or
 * segmented value, except beside the Settings column, where OK does it.
 */
@Composable
fun StageSettingRow(
    icon: OwnTVIcon,
    title: String,
    desc: String?,
    value: SettingValue?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    help: SettingHelp? = null,
    onLongClick: (() -> Unit)? = null,
    onStep: ((Int) -> Unit)? = null,
    /** The small dot after the title: this row is also pinned to Quick. */
    pinned: Boolean = false,
    enabled: Boolean = true,
    /** Part of a span being picked: a faint accent wash. */
    marked: Boolean = false,
    /** Keep the side panel on this row while focus is in its actions (list pages). */
    keepPanel: Boolean = false,
    /** Built only while focused or keeping the panel, for rows with no side-panel [SettingHelp.extra] or [SettingHelp.footer]. */
    helpOf: (@Composable () -> SettingHelp?)? = null,
) {
    val panel = LocalSettingsPanel.current
    var longAt by remember { mutableLongStateOf(0L) }
    val stepLayoutDirection = LocalLayoutDirection.current
    val self = remember { FocusRequester() }
    val steps = onStep.takeIf { !LocalBesideSettingsColumn.current }
    val compact = LocalContextRows.current
    val detail = if (compact) when (value) {
        is SettingValue.Choice -> value.text.takeIf { it.length > 15 || title.length + it.length > 35 }
        is SettingValue.Opens -> value.text?.takeIf { it.length > 16 }
        is SettingValue.Saved -> if (value.any) value.text + " · " + stringResource(R.string.common_reset) else null
        else -> null
    } else null
    if (panel != null && (help?.extra != null || help?.footer != null)) {
        DisposableEffect(panel) { panel.sideRows++; onDispose { panel.sideRows-- } }
    }
    StageSurface(
        onClick = {
            if (android.os.SystemClock.uptimeMillis() - longAt > 800) {
                // A choice list this opens hands focus back here when it closes.
                panel?.opener = self
                onClick()
            }
        },
        radius = StageRadii.Row,
        focusStyle = StageFocus.FX,
        enabled = enabled,
        // A span member, the row whose actions have focus, or the row whose choices are open.
        idle = when {
            marked || keepPanel || (panel?.editor != null && panel.opener === self) -> Modifier.background(stageAccent.accent.copy(alpha = 0.14f), RoundedCornerShape(StageRadii.Row))
            compact -> Modifier.background(StageColors.ControlFill, RoundedCornerShape(StageRadii.Row))
            else -> Modifier
        },
        onLongClick = onLongClick?.let { l -> { longAt = android.os.SystemClock.uptimeMillis(); l() } },
        modifier = modifier
            .focusRequester(self)
            .fillMaxWidth()
            .then(if (compact) Modifier.heightIn(min = 90.mpx) else Modifier.height(ROW_HEIGHT.mpx))
            .then(
                if (steps != null) {
                    Modifier.onPreviewKeyEvent { e ->
                        val step = e.key.stepDirection(stepLayoutDirection)
                        if (step != 0 && e.type == KeyEventType.KeyDown) steps(step)
                        step != 0
                    }
                } else Modifier,
            ),
    ) { focused ->
        // While focused the page follows this row, value changes included.
        if ((focused || keepPanel) && panel != null) {
            val resolved = help ?: helpOf?.invoke()
            // A row that does not step with the arrows never says it does, whatever its value looks like.
            val shownHelp = if (resolved != null && steps == null) {
                resolved.copy(hints = hintsBesideColumn(resolved.hints, stringResource(R.string.common_ok)))
            } else resolved
            SideEffect { panel.show(shownHelp, desc, self) }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = if (compact) 18.mpx else StageFrame.RowInset, vertical = if (compact) 10.mpx else 0.mpx),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 14.mpx else 20.mpx),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OwnTVIcon(icon, if (compact && !focused && enabled) stageAccent.accent else StageColors.Muted, Modifier.size(32.mpx))
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.mpx), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = stageText(28, 600), color = if (enabled) StageColors.Text else StageColors.Dim, maxLines = if (compact) 2 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (pinned) Box(Modifier.size(9.mpx).background(if (focused) stageAccent.onAccent else stageAccent.accent, CircleShape))
                }
                if (!detail.isNullOrBlank()) {
                    Text(detail, style = stageText(23, 500), color = StageColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                } else if (!compact && !desc.isNullOrBlank()) {
                    Text(desc, style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            // A disabled row's "−" / "+" must not change it either.
            if (!detail.isNullOrBlank()) {
                OwnTVIcon(if (value is SettingValue.Choice) OwnTVIcon.CHEVRON_DOWN else OwnTVIcon.CHEVRON, StageColors.Muted, Modifier.size(26.mpx))
            } else if (value != null) SettingValueView(value, onStep.takeIf { enabled }, narrow = compact || (panel?.sideRows ?: 0) > 0)
        }
    }
}

/** At most half of what the row has left, so a long value is cut before the setting's name is. */
private fun Modifier.atMostHalf() = layout { measurable, constraints ->
    val placed = measurable.measure(constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth / 2))
    layout(placed.width, placed.height) { placed.placeRelative(0, 0) }
}

@Composable
private fun SettingValueView(value: SettingValue, onStep: ((Int) -> Unit)?, narrow: Boolean) {
    val valueStyle = stageText(26, 500)
    Row(Modifier.atMostHalf(), horizontalArrangement = Arrangement.spacedBy(12.mpx), verticalAlignment = Alignment.CenterVertically) {
        when (value) {
            is SettingValue.Switch -> StageSwitch(value.on)
            is SettingValue.Choice -> {
                Text(value.text, style = valueStyle, color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                OwnTVIcon(OwnTVIcon.CHEVRON_DOWN, StageColors.Muted, Modifier.size(26.mpx))
            }
            is SettingValue.Opens -> {
                if (!value.text.isNullOrBlank()) {
                    Text(value.text, style = valueStyle, color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                }
                OwnTVIcon(OwnTVIcon.CHEVRON, StageColors.Muted, Modifier.size(26.mpx))
            }
            is SettingValue.Stepper -> StageStepper(value.text, onStep)
            is SettingValue.Segmented -> {
                // Too many options for the row: the chosen one says enough.
                if (segmentsFit(value.options, if (narrow) 340 else 570)) SegmentedDisplay(value.options, value.selected)
                else Text(value.options.getOrNull(value.selected).orEmpty(), style = valueStyle, color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            is SettingValue.Saved -> {
                Text(value.text, style = valueStyle, color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (value.any) {
                    Text("·", style = valueStyle, color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.offset(x = (-4).mpx))
                    Text(stringResource(R.string.common_reset), style = valueStyle, color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            is SettingValue.Action -> Text(value.text, style = valueStyle, color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            is SettingValue.Custom -> value.content()
        }
    }
}

/** Whether [options] can stand side by side in [room] design pixels: about 14 a letter, 28 around each. */
internal fun segmentsFit(options: List<String>, room: Int): Boolean = options.sumOf { it.length * 14 + 30 } + 8 <= room

/** The options of a segmented value, drawn only: the row owns the focus. */
@Composable
private fun SegmentedDisplay(options: List<String>, selected: Int) {
    Row(
        Modifier.background(StageColors.ControlFill, RoundedCornerShape(StageRadii.Tool)).padding(4.mpx),
        horizontalArrangement = Arrangement.spacedBy(2.mpx),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier
                    .height(46.mpx)
                    .then(if (on) Modifier.background(LocalStagePalette.current.segmentOn, RoundedCornerShape(StageRadii.Plate)) else Modifier)
                    .padding(horizontal = 14.mpx),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = stageText(24, if (on) 600 else 500), color = if (on) StageColors.Text else StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The accent presets, then the colour in use with a ring round it. */
@Composable
fun AccentSwatches(presets: List<Color>, current: Color) {
    val ring = StageColors.Text
    val edge = StageColors.Ink.copy(alpha = 0.25f)
    Row(horizontalArrangement = Arrangement.spacedBy(10.mpx), verticalAlignment = Alignment.CenterVertically) {
        (presets + current).forEachIndexed { i, c ->
            val on = i == presets.size
            Box(
                Modifier
                    .size(30.mpx)
                    .drawBehind {
                        val px = 1.mpx.toPx()
                        val r = size.minDimension / 2f
                        if (on) drawCircle(ring, radius = r + 5 * px, style = androidx.compose.ui.graphics.drawscope.Stroke(3 * px))
                        drawCircle(c, radius = r)
                        if (!on) drawCircle(edge, radius = r - px, style = androidx.compose.ui.graphics.drawscope.Stroke(2 * px))
                    },
            )
        }
    }
}

/** A short message in place of rows: a bold line and an optional muted one (no search match, empty Quick). */
@Composable
fun StageSettingsNote(title: String, body: String?) {
    Column(Modifier.padding(horizontal = StageFrame.RowInset, vertical = 16.mpx)) {
        Text(title, style = stageText(28, 600), color = StageColors.Text)
        if (body != null) Text(body, style = stageText(24, 500), color = StageColors.Muted, modifier = Modifier.padding(top = 6.mpx))
    }
}

/**
 * A search result: the setting's name over the group it lives in, and its value. Opening it goes to the
 * setting itself, or flips it here.
 */
@Composable
fun StageSearchResultRow(icon: OwnTVIcon, path: String, title: String, value: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val hints = listOf(
        stringResource(R.string.common_ok) to stringResource(R.string.settings_key_open),
        stringResource(R.string.common_back) to stringResource(R.string.common_search),
    )
    StageSettingRow(
        icon = icon, title = title, desc = path, value = SettingValue.Opens(value), onClick = onClick, modifier = modifier,
        help = SettingHelp(title, "", hints = hints),
    )
}

/**
 * A page Settings opens beside its column, or the setup wizard over the whole screen: [parents] › [title],
 * [tools] on the header line, the rows. Back returns to where it was opened from.
 */
@Composable
fun StageFullPage(
    parents: List<String>,
    title: String,
    count: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    rowsFocus: FocusRequester = remember { FocusRequester() },
    tools: (@Composable RowScope.() -> Unit)? = null,
    panelTop: (@Composable ColumnScope.() -> Unit)? = null,
    toolbar: (@Composable RowScope.() -> Unit)? = null,
    list: (@Composable (Modifier) -> Unit)? = null,
    /** Off when the page handles Back itself (Customize cancels a span first). */
    handleBack: Boolean = true,
    /** Off for a page opened from another page: its path starts at that page. */
    settingsRoot: Boolean = true,
    rows: @Composable ColumnScope.() -> Unit = {},
) {
    SettingsBackHandler(enabled = handleBack) { onBack() }
    StageSettingsPage(
        title = title, count = count, scroll = scroll, modifier = modifier, rowsFocus = rowsFocus, parents = parents,
        tools = tools, panelTop = panelTop, toolbar = toolbar, list = list, settingsRoot = settingsRoot, rows = rows,
    )
}

/**
 * A text field as a settings row: the label as the title, the value (or the dim
 * placeholder) as its line, "Edit" at the end while focused. D-pad focus only highlights the row, OK
 * opens the keyboard, Back or Done ends editing and calls [onDone]. Up and Down end it too and go on to the
 * row before or after this one.
 * A password row shows dots; ▶ shows or hides it.
 */
@Composable
fun StageFieldRow(
    icon: OwnTVIcon,
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** The panel text while focused; null in a popup, which has no panel. */
    help: SettingHelp? = null,
    placeholder: String = "",
    password: Boolean = false,
    keyboardType: androidx.compose.ui.text.input.KeyboardType = androidx.compose.ui.text.input.KeyboardType.Text,
    onDone: () -> Unit = {},
    /** Where Back goes, for the key hint ("Add a source" on a form). */
    backLabel: String? = null,
    /** "▶ Start Import" on a form whose button sits in the panel; a password row's ▶ shows the text instead. */
    submitHint: Pair<String, String>? = null,
) {
    val panel = LocalSettingsPanel.current
    var editing by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    // An empty field without an example is made when the typing starts, and it first says it has no focus.
    var typing by remember(editing) { mutableStateOf(false) }
    val rowFocus = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val imeWatcher = tv.own.owntv.ui.components.LocalTvImeWatcher.current
    val bring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val typed = tv.own.owntv.ui.components.rememberTypedText(value, editing, onValueChange)
    fun stop() {
        if (!editing) return
        editing = false
        keyboard?.hide()
        runCatching { rowFocus.requestFocus() }
        onDone()
    }
    tv.own.owntv.ui.components.EndTypingWithKeyboard(editing) { stop() }
    androidx.compose.runtime.LaunchedEffect(editing) {
        if (editing) {
            imeWatcher?.onImeRequested()
            runCatching { fieldFocus.requestFocus() }
            // The field's input session starts on the frame after it takes focus. Asked for in the same
            // frame, the keyboard inside a popup's own window either never opened or opened without
            // focus, greyed out behind the D-pad.
            androidx.compose.runtime.withFrameNanos { }
            kotlinx.coroutines.delay(50)
            keyboard?.show()
            kotlinx.coroutines.delay(120)
            runCatching { bring.bringIntoView() }
        } else {
            imeWatcher?.onImeDismissed()
        }
    }
    val fieldLayoutDirection = LocalLayoutDirection.current
    StageSurface(
        onClick = { editing = true },
        radius = StageRadii.Row,
        focusStyle = StageFocus.FX,
        // While the keyboard is up the field holds focus, so the row keeps its focused look itself.
        highlighted = editing,
        modifier = modifier
            .fillMaxWidth()
            .height(ROW_HEIGHT.mpx)
            .focusRequester(rowFocus)
            .then(
                if (password) Modifier.onPreviewKeyEvent { e ->
                    if (!editing && e.key.horizontalDirection(fieldLayoutDirection) == HorizontalDirection.END) {
                        if (e.type == KeyEventType.KeyDown) shown = !shown
                        true
                    } else false
                } else Modifier,
            ),
    ) { focused ->
        val hints = listOfNotNull(
            stringResource(R.string.common_ok) to stringResource(R.string.common_edit),
            if (password) HorizontalDirection.END.arrow(fieldLayoutDirection) to stringResource(if (shown) R.string.common_hide else R.string.common_show) else submitHint,
            stringResource(R.string.common_back) to (backLabel ?: stringResource(R.string.common_nav_settings)),
        )
        if ((focused || editing) && panel != null && help != null) androidx.compose.runtime.SideEffect { panel.show(help.copy(hints = hints), line = null, row = rowFocus) }
        val lit = focused || editing
        Row(
            Modifier.fillMaxWidth().padding(horizontal = StageFrame.RowInset),
            horizontalArrangement = Arrangement.spacedBy(18.mpx),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OwnTVIcon(icon, StageColors.Muted, Modifier.size(30.mpx))
            Column(Modifier.weight(1f)) {
                Text(label, style = stageText(28, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // An empty field with no example has no second line, so its label stands in the middle of the row.
                if (value.isNotEmpty() || editing || placeholder.isNotEmpty()) Box(Modifier.padding(top = 3.mpx)) {
                    if (value.isEmpty() && !editing) {
                        Text(placeholder, style = stageText(24, 500), color = StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    androidx.compose.foundation.text.BasicTextField(
                        value = typed.value,
                        onValueChange = typed.onChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewRequester(bring)
                            .focusRequester(fieldFocus)
                            .focusProperties { canFocus = editing }
                            .onFocusChanged { if (it.isFocused) typing = true else if (typing) stop() }
                            .onPreviewKeyEvent {
                                when (it.key) {
                                    Key.Back -> {
                                        if (it.type == KeyEventType.KeyUp) stop()
                                        true
                                    }
                                    // One line has nothing above or below the cursor. The row takes the focus
                                    // first, so with no row that way it stays here instead of getting lost.
                                    Key.DirectionUp, Key.DirectionDown -> {
                                        if (it.type == KeyEventType.KeyDown) {
                                            stop()
                                            focusManager.moveFocus(if (it.key == Key.DirectionUp) FocusDirection.Up else FocusDirection.Down)
                                        }
                                        true
                                    }
                                    else -> false
                                }
                            },
                        textStyle = stageText(24, 500).copy(color = StageColors.Text),
                        singleLine = true,
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(StageColors.Text),
                        // A password row gets the password keyboard: the text one auto-corrects and
                        // capitalises, which turned a correct backup password into a wrong one.
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = if (password && keyboardType == androidx.compose.ui.text.input.KeyboardType.Text) androidx.compose.ui.text.input.KeyboardType.Password else keyboardType,
                            imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                            autoCorrectEnabled = if (password) false else null,
                        ),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { stop() }),
                        visualTransformation = if (password && !shown) androidx.compose.ui.text.input.PasswordVisualTransformation()
                            else androidx.compose.ui.text.input.VisualTransformation.None,
                    )
                }
            }
            // Without a settings panel (the setup wizard, a popup) nothing else tells the user ▶ shows the password.
            if (password && lit && !editing && panel == null) {
                Text(HorizontalDirection.END.arrow(fieldLayoutDirection) + " " + stringResource(if (shown) R.string.common_hide else R.string.common_show), style = stageText(24, 600), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (lit && !editing) Text(stringResource(R.string.common_edit), style = stageText(24, 600), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** One action of a list page's focused item, drawn in the side panel: Edit, Re-sync, Hide… */
class StageAction(
    val icon: OwnTVIcon,
    val label: String,
    val onClick: () -> Unit,
    val onLongClick: (() -> Unit)? = null,
    val danger: Boolean = false,
)

/**
 * The focused item's actions as a column of buttons in the side panel. ▶ from the row reaches them; ◀ and
 * Back return to the row ([back]). A held OK runs [StageAction.onLongClick] (starts a span).
 */
@Composable
fun StageActionColumn(actions: List<StageAction>, back: FocusRequester?, first: FocusRequester? = null) {
    Column(Modifier.padding(top = 20.mpx), verticalArrangement = Arrangement.spacedBy(8.mpx)) {
        actions.forEachIndexed { i, act ->
            var longAt by remember { mutableLongStateOf(0L) }
            StageSurface(
                onClick = { if (android.os.SystemClock.uptimeMillis() - longAt > 800) act.onClick() },
                radius = StageRadii.Button,
                idle = Modifier.stageControl(StageRadii.Button),
                onLongClick = act.onLongClick?.let { l -> { longAt = android.os.SystemClock.uptimeMillis(); l() } },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.mpx)
                    .then(if (i == 0 && first != null) Modifier.focusRequester(first) else Modifier)
                    .focusProperties { if (back != null) start = back }
                    .onPreviewKeyEvent { e ->
                        if (back != null && e.key == Key.Back) {
                            if (e.type == KeyEventType.KeyUp) runCatching { back.requestFocus() }
                            true
                        } else false
                    },
            ) { _ ->
                Row(
                    Modifier.padding(horizontal = 18.mpx),
                    horizontalArrangement = Arrangement.spacedBy(12.mpx),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val c = if (act.danger) StageColors.Danger else StageColors.Text
                    OwnTVIcon(act.icon, c, Modifier.size(26.mpx))
                    Text(act.label, style = stageText(24, 600), color = c, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** " · " between two parts of a line (the eyebrow format with both parts empty, so it is localised). */
@Composable
fun dotSeparator(): String = stringResource(R.string.settings_breadcrumb_eyebrow, "", "")
