package tv.own.owntv.features.shell.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.theme.AccentColor
import tv.own.owntv.core.theme.AnimationLevel
import tv.own.owntv.core.theme.FontCustomization
import tv.own.owntv.core.theme.ThemeMode
import tv.own.owntv.core.theme.UiZoom
import tv.own.owntv.features.look.exampleGroup
import tv.own.owntv.features.look.LookOption
import tv.own.owntv.features.look.labelRes as lookLabel
import tv.own.owntv.features.look.valueRes
import tv.own.owntv.features.settings.PickerDialog
import tv.own.owntv.features.settings.SettingsBackHandler
import tv.own.owntv.features.settings.SettingsViewModel
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.look.*
import tv.own.owntv.ui.stage.*
import tv.own.owntv.ui.theme.*
import tv.own.owntv.ui.theme.labelRes

internal enum class AppearanceSection(@StringRes val title: Int, val icon: OwnTVIcon) {
    PRESETS(R.string.ap_presets, OwnTVIcon.TILES),
    BACKGROUND(R.string.settings_look_pattern, OwnTVIcon.IMAGE),
    COLORS(R.string.ap_colors, OwnTVIcon.PALETTE),
    MOTION(R.string.ap_motion, OwnTVIcon.MOTION),
    READABILITY(R.string.ap_readability, OwnTVIcon.TEXT_SIZE),
    SAVED(R.string.ap_saved, OwnTVIcon.BACKUP),
    RESTORE(R.string.ap_restore, OwnTVIcon.REFRESH),
}

@Composable
internal fun AppearancePage(
    vm: SettingsViewModel, ui: SettingsUi, look: SettingsLook, modifier: Modifier,
    onEntryHook: ((() -> Boolean)?) -> Unit,
) {
    val preferences = koinInject<LookPreferences>()
    val current by preferences.choice.collectAsStateWithLifecycle()
    val saved by preferences.savedLooks.collectAsStateWithLifecycle()
    val section = ui.appearance ?: return
    val choices = AppearancePreset.entries
    val active = choices.indexOfFirst { it.look == current }
    val rail = remember { AppearanceSection.entries.map { FocusRequester() } }
    val fields = remember { List(6) { FocusRequester() } }
    val full = remember { FocusRequester() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val out = if (rtl) Key.DirectionRight else Key.DirectionLeft
    val enter = if (rtl) Key.DirectionLeft else Key.DirectionRight
    var inRail by remember { mutableStateOf(false) }
    var selected by remember { mutableIntStateOf(if (ui.appearanceIndex < 0) active.coerceAtLeast(0) else ui.appearanceIndex) }
    var prompt by remember { mutableIntStateOf(-1) }
    // Read where it is shown and not here: a step of the focus composes the sample again, and not this page.
    fun candidate(): LookChoice = when {
        inRail -> current
        section == AppearanceSection.PRESETS -> choices.getOrNull(selected)?.look ?: current
        section == AppearanceSection.SAVED -> saved.getOrNull(selected) ?: current
        else -> current
    }
    fun point(index: Int) {
        inRail = false
        selected = index
        ui.appearanceIndex = index
    }
    fun leave() {
        if (inRail) ui.leaveAppearance() else rail[section.ordinal].requestFocus()
    }
    fun preview() {
        look.onChooseBackground(SettingsPlace(ui.group, "", null, "look_pattern", 0, section, selected, candidate()))
    }
    var focusNext by remember { mutableStateOf(true) }
    fun open(to: AppearanceSection) {
        val index = if (to == AppearanceSection.PRESETS) active.coerceAtLeast(0) else 0
        ui.appearance = to
        point(index)
        focusNext = true
    }
    val here by rememberUpdatedState(section)
    DisposableEffect(ui) {
        onEntryHook { runCatching { rail[here.ordinal].requestFocus() }.getOrDefault(false) }
        onDispose { onEntryHook(null) }
    }
    LaunchedEffect(section, focusNext, ui.dialog) {
        if (ui.dialog != null || !focusNext) return@LaunchedEffect
        ui.focus = null
        repeat(10) {
            withFrameNanos { }
            if (runCatching { fields[selected].requestFocus() }.getOrDefault(false)) {
                focusNext = false
                return@LaunchedEffect
            }
        }
    }
    LaunchedEffect(Unit) { look.onNearBackground() }
    // The background changes here on purpose: it waits less for the remote, and the changes are not measured as slowness.
    LookNotMeasured()
    val fixedAccent by vm.accent.collectAsStateWithLifecycle()
    val customAccent by vm.customAccent.collectAsStateWithLifecycle()
    var focused by remember { mutableStateOf(false) }
    SettingsBackHandler(focused && prompt < 0 && ui.dialog == null) { leave() }
    BoxWithConstraints(modifier.fillMaxSize().background(StageColors.Page)
        .onFocusChanged { focused = it.hasFocus }
        .onPreviewKeyEvent {
            if (it.key != Key.Menu && it.key != Key.Info) false else {
                if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0) preview()
                true
            }
        }) {
        val side = maxWidth * 0.254f
        val short = maxHeight < 900.mpx || maxWidth < 1440.mpx
        Row(Modifier.fillMaxSize()) {
            Column(
                Modifier.width(side).fillMaxHeight().background(StageColors.Panel)
                    .padding(horizontal = 16.mpx).focusGroup().verticalScroll(rememberScrollState()),
            ) {
                Spacer(Modifier.height(38.mpx))
                Label(stringResource(R.string.common_nav_settings), 23, StageColors.Muted, Modifier.padding(start = 16.mpx))
                Label(stringResource(R.string.settings_group_appearance), 43, StageColors.Text, Modifier.padding(start = 16.mpx, top = 6.mpx, bottom = 36.mpx))
                AppearanceSection.entries.forEach { tab ->
                    if (tab == AppearanceSection.RESTORE) Spacer(Modifier.height(28.mpx))
                    StageGroupItem(
                        text = stringResource(tab.title), icon = tab.icon, selected = tab == section,
                        onClick = { open(tab) },
                        modifier = Modifier.focusRequester(rail[tab.ordinal])
                            .onFocusChanged { if (it.isFocused) inRail = true }
                            .onPreviewKeyEvent { e ->
                                if (e.key != enter && e.key != out) false else {
                                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) {
                                        if (e.key == out) ui.leaveAppearance() else open(tab)
                                    }
                                    true
                                }
                            },
                    )
                    Spacer(Modifier.height(10.mpx))
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 44.mpx, vertical = 28.mpx)) {
                Row(Modifier.fillMaxWidth().padding(end = headLineEnd()).height(StageFrame.HeadHeight), verticalAlignment = Alignment.CenterVertically) {
                    Label(stringResource(section.title), 36, StageColors.Text, Modifier.weight(1f))
                    val name = choices.getOrNull(active)?.let { stringResource(it.title) } ?: stringResource(R.string.ap_custom)
                    if (!short) Label(name, 23, stageAccent.accent, Modifier.widthIn(max = 244.mpx).padding(end = 22.mpx))
                    StageTool(stringResource(R.string.ap_preview), { preview() }, icon = OwnTVIcon.PLAY, boxed = true,
                        modifier = Modifier.focusRequester(full).onFocusChanged { if (it.isFocused) inRail = false }
                            .onPreviewKeyEvent { e ->
                                if (e.key != Key.DirectionDown && e.key != out) false else {
                                    if (e.type == KeyEventType.KeyDown) {
                                        if (e.key == out) rail[section.ordinal].requestFocus() else fields[selected].requestFocus()
                                    }
                                    true
                                }
                            })
                }
                Spacer(Modifier.height(18.mpx))
                AppearanceSample(::candidate, fixedAccent, customAccent, Modifier.fillMaxWidth().weight(if (short) 0.63f else 0.81f))
                Spacer(Modifier.height(28.mpx))
                fun field(index: Int): Modifier = Modifier.focusRequester(fields[index])
                    .onFocusChanged { if (it.isFocused) point(index) }
                    .onPreviewKeyEvent { e ->
                        val grid = section == AppearanceSection.PRESETS
                        val leftEdge = e.key == out && (!grid || index % 3 == 0)
                        val top = e.key == Key.DirectionUp && index < (if (grid) 3 else 1)
                        when {
                            leftEdge || top -> {
                                if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) {
                                    if (top) full.requestFocus() else rail[section.ordinal].requestFocus()
                                }
                                true
                            }
                            grid && e.key == enter && index % 3 == 2 -> true
                            else -> false
                        }
                    }
                ArrivingPage(section, section.ordinal, Modifier.weight(1f).fillMaxWidth()) {
                    if (section == AppearanceSection.PRESETS) {
                        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(20.mpx)) {
                            repeat(2) { row ->
                                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.mpx)) {
                                    repeat(3) { col ->
                                        val n = 3 * row + col
                                        val preset = choices[n]
                                        PresetTile(preset, rememberAppliedLook(preset.look, fixedAccent, customAccent), active == n, Modifier.weight(1f).fillMaxHeight().then(field(n))) {
                                            preferences.set(preset.look)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        AppearanceOptions(section, vm, look, ui, preferences, current, saved, ::field,
                            onConfirm = { prompt = it })
                    }
                }
                Spacer(Modifier.height(20.mpx))
                Label(stringResource(if (section == AppearanceSection.PRESETS) R.string.ap_preset_hint else R.string.ap_hint),
                    22, StageColors.Muted)
            }
        }
    }
    if (prompt >= 0) {
        val reset = prompt == saved.size
        StageConfirm(
            title = stringResource(if (reset) R.string.ap_restore else R.string.ap_replace),
            body = stringResource(if (reset) R.string.ap_reset_body else R.string.ap_replace_body),
            confirm = stringResource(if (reset) R.string.ap_restore else R.string.ap_store),
            onConfirm = {
                if (reset) {
                    preferences.set(AppearancePreset.NORTH.look)
                    preferences.followBackground(true)
                    vm.setThemeMode(ThemeMode.SYSTEM)
                    vm.setAccent(AccentColor.TEAL)
                    vm.setAnimationLevel(AnimationLevel.FULL)
                    look.onSetFont(FontCustomization())
                    look.onSetZoom(UiZoom.DEFAULT)
                    open(AppearanceSection.PRESETS)
                } else preferences.saveLook(prompt, current)
                prompt = -1
            },
            onCancel = { prompt = -1 }, focusCancel = true,
        )
    }
}

@Composable
private fun Label(value: String, size: Int, color: Color, modifier: Modifier = Modifier) {
    Text(value, modifier = modifier, color = color, style = stageText(size, if (size >= 28) 700 else 500), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun PresetTile(preset: AppearancePreset, applied: AppliedLook, active: Boolean, modifier: Modifier, apply: () -> Unit) {
    val colors = applied.colors
    StageSurface(apply, 23.mpx, modifier.semantics { selected = active }, providePalette = false) { focused ->
        Box(Modifier.fillMaxSize().padding(5.mpx).clip(RoundedCornerShape(18.mpx))) {
            AppearanceArt(applied, Modifier.fillMaxSize())
            // At the top, where a page has its title: the background is at its calmest there, and no shade has to cover it.
            Label(stringResource(preset.title), 28, applied.palette.text,
                Modifier.align(Alignment.TopStart).padding(start = 18.mpx, top = 14.mpx, end = if (active) 62.mpx else 18.mpx))
            if (active) Box(Modifier.align(Alignment.TopEnd).padding(12.mpx).size(38.mpx).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
                OwnTVIcon(OwnTVIcon.CHECK, colors.onPrimary, Modifier.size(24.mpx))
            }
            if (!focused) Box(Modifier.matchParentSize().border(1.mpx, applied.palette.ink.copy(alpha = 0.16f), RoundedCornerShape(18.mpx)))
        }
    }
}

/** The look that has the focus: the whole of Home on the left, and its text, accent and focus at their real size beside it. */
@Composable
private fun AppearanceSample(choice: () -> LookChoice, accent: AccentColor, customAccent: String, modifier: Modifier) {
    val applied = rememberAppliedLook(choice(), accent, customAccent)
    InAppliedLook(applied) {
        val shape = RoundedCornerShape(24.mpx)
        val edge = Modifier.border(1.mpx, StageColors.Ink.copy(alpha = 0.16f), shape)
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(20.mpx)) {
            AppearanceArt(applied, Modifier.fillMaxHeight().aspectRatio(16f / 9f, matchHeightConstraintsFirst = true).clip(shape).then(edge), hasHeading = true)
            Column(Modifier.weight(1f).fillMaxHeight().background(StageColors.Page, shape).then(edge).padding(horizontal = 36.mpx), verticalArrangement = Arrangement.Center) {
                Label(stringResource(R.string.common_nav_live_tv) + "   /   " + exampleGroup(), 22, stageAccent.accent)
                Label(stringResource(R.string.ap_title), 40, StageColors.Text, Modifier.padding(top = 8.mpx, bottom = 14.mpx))
                StageProgress(0.47f, Modifier.fillMaxWidth(0.7f))
                Row(Modifier.padding(top = 22.mpx), verticalAlignment = Alignment.CenterVertically) {
                    val ink = stageAccent.onAccent
                    Row(Modifier.weight(1f, fill = false).background(stageAccent.focus, RoundedCornerShape(StageRadii.Button)).padding(horizontal = 24.mpx, vertical = 10.mpx),
                        verticalAlignment = Alignment.CenterVertically) {
                        OwnTVIcon(OwnTVIcon.PLAY, ink, Modifier.size(23.mpx), filled = true)
                        Label(stringResource(R.string.content_key_watch), 24, ink, Modifier.padding(start = 10.mpx))
                    }
                    OwnTVIcon(OwnTVIcon.FAVORITE, StageColors.Favorite, Modifier.padding(start = 22.mpx).size(36.mpx), filled = true)
                }
            }
        }
    }
}

@Composable
private fun AppearanceOptions(
    section: AppearanceSection,
    vm: SettingsViewModel,
    look: SettingsLook,
    ui: SettingsUi,
    prefs: LookPreferences,
    current: LookChoice,
    saved: List<LookChoice?>,
    field: (Int) -> Modifier,
    onConfirm: (Int) -> Unit,
) {
    val end = if (LocalLayoutDirection.current == LayoutDirection.Rtl) Key.DirectionLeft else Key.DirectionRight
    var picker by remember { mutableStateOf<LookOption?>(null) }
    picker?.let { option ->
        PickerDialog(
            title = stringResource(option.lookLabel),
            options = option.valueRes.mapIndexed { i, label -> i.toString() to stringResource(label) },
            selected = option.placeIn(current).toString(),
            onSelect = { value ->
                prefs.set(option.at(value.toInt(), current))
                picker = null
            },
            onDismiss = { picker = null },
        )
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.mpx)) {
        @Composable
        fun option(index: Int, title: Int, value: String = "", color: Color? = null, hold: (() -> Unit)? = null, action: () -> Unit) {
            val ink = stageAccent
            StageSurface(
                onClick = action, onLongClick = hold, radius = StageRadii.Row,
                modifier = field(index).fillMaxWidth().height(78.mpx).onPreviewKeyEvent {
                    if (it.key != end) false else {
                        if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0) action()
                        true
                    }
                },
                idle = Modifier.background(StageColors.ControlFill, RoundedCornerShape(StageRadii.Row)),
            ) { focused ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 22.mpx), verticalAlignment = Alignment.CenterVertically) {
                    Label(stringResource(title), 27, StageColors.Text, Modifier.weight(1f))
                    if (color != null) Box(Modifier.padding(end = 14.mpx).size(27.mpx).background(color, CircleShape))
                    Label(value, 24, if (focused) ink.onAccent else ink.accent, Modifier.widthIn(max = 350.mpx))
                    OwnTVIcon(OwnTVIcon.CHEVRON, StageColors.Muted, Modifier.padding(start = 16.mpx).size(24.mpx))
                }
            }
        }
        when (section) {
            AppearanceSection.PRESETS -> Unit
            AppearanceSection.BACKGROUND -> {
                listOf(LookOption.PATTERN, LookOption.HUE, LookOption.SECOND, LookOption.STRENGTH).forEachIndexed { index, opt ->
                    if (opt.isOpen(current)) {
                        val color = when (opt) {
                            LookOption.HUE -> current.hue?.color(false) ?: stageAccent.accent
                            LookOption.SECOND -> current.second?.color(false)
                            else -> null
                        }
                        option(index, opt.lookLabel, stringResource(opt.valueRes[opt.placeIn(current)]), color) {
                            picker = opt
                        }
                    }
                }
                option(if (current.pattern == LookPattern.NONE) 1 else 4, R.string.ap_editor) {
                    look.onChooseBackground(SettingsPlace(ui.group, "", null, "look_pattern", 0, section, 0))
                }
            }
            AppearanceSection.COLORS -> {
                val auto = LocalAutomaticAccent.current
                val fixed by vm.accent.collectAsStateWithLifecycle()
                val hex by vm.customAccent.collectAsStateWithLifecycle()
                option(0, R.string.settings_theme, themeLabel(look.themeMode)) { ui.open(SettingsDialog.THEME) }
                option(1, R.string.settings_accent, stringResource(if (auto) R.string.ap_follow else R.string.ap_manual), stageAccent.accent) {
                    prefs.followBackground(!auto)
                }
                option(2, R.string.ap_fixed, hex.ifBlank { stringResource(fixed.labelRes) }) { ui.open(SettingsDialog.ACCENT) }
                Label(stringResource(R.string.ap_color_help), 22, StageColors.Muted, Modifier.padding(12.mpx))
            }
            AppearanceSection.MOTION -> {
                val level by vm.animationLevel.collectAsStateWithLifecycle()
                option(0, R.string.settings_animations, stringResource(level.labelRes)) {
                    vm.setAnimationLevel(if (level == AnimationLevel.FULL) AnimationLevel.OFF else AnimationLevel.FULL)
                }
                if (current.pattern != LookPattern.NONE) {
                    option(1, R.string.settings_look_pattern, stringResource(current.movement.lookLabel)) {
                        prefs.set(current.copy(movement = if (current.moves) LookMovement.STILL else LookMovement.MOVING))
                    }
                    tv.own.owntv.features.look.lookStillLine(current, tv.own.owntv.features.look.LookExample.HOME)?.let {
                        Label(it, 22, StageColors.Muted, Modifier.padding(12.mpx))
                    }
                }
            }
            AppearanceSection.READABILITY -> {
                option(0, R.string.settings_font_customization, stringResource(R.string.common_percent, look.font.sizePercent)) { ui.open(SettingsTab.FONTS) }
                option(1, R.string.settings_ui_zoom, stringResource(R.string.common_percent, look.zoomPercent)) { ui.open(SettingsDialog.ZOOM) }
                option(2, R.string.settings_popup_size, stringResource(R.string.common_percent, look.font.popupSizePercent)) { ui.open(SettingsDialog.POPUP_SIZE) }
                option(3, R.string.settings_weather) { ui.open(SettingsTab.WEATHER) }
            }
            AppearanceSection.SAVED -> {
                saved.forEachIndexed { i, slot ->
                    val label = listOf(R.string.ap_slot1, R.string.ap_slot2, R.string.ap_slot3)[i]
                    option(i, label, stringResource(slot?.pattern?.lookLabel ?: R.string.ap_store), slot?.previewColor(),
                        hold = { if (slot == null) prefs.saveLook(i, current) else onConfirm(i) }) {
                        if (slot == null) prefs.saveLook(i, current) else prefs.set(slot)
                    }
                }
                Label(stringResource(R.string.ap_saved_help), 22, StageColors.Muted, Modifier.padding(12.mpx))
            }
            AppearanceSection.RESTORE -> {
                option(0, R.string.ap_restore) { onConfirm(saved.size) }
                option(1, R.string.settings_look_intro) { look.onOpenIntroduction() }
            }
        }
    }
}
