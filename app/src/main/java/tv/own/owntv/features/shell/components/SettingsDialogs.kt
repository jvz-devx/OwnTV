package tv.own.owntv.features.shell.components

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.theme.PopupSizeScale
import tv.own.owntv.core.theme.ThemeMode
import tv.own.owntv.core.theme.UiZoom
import tv.own.owntv.features.groups.GroupLanguagesPage
import tv.own.owntv.features.settings.AccentPopup
import tv.own.owntv.features.settings.PanelStepper
import tv.own.owntv.features.settings.PickerDialog
import tv.own.owntv.features.settings.PopupSizeSample
import tv.own.owntv.features.settings.SettingsViewModel
import tv.own.owntv.features.settings.panelEditor
import tv.own.owntv.features.update.UpdateDialog
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.trapAllFocusExit
import tv.own.owntv.ui.stage.StageButton
import tv.own.owntv.ui.stage.StageConfirm
import tv.own.owntv.ui.stage.StageFocus
import tv.own.owntv.ui.stage.StageMenuChoice
import tv.own.owntv.ui.stage.StagePopup
import tv.own.owntv.ui.stage.StagePopupIcon
import tv.own.owntv.ui.stage.StagePopupOption
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.labelRes
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/**
 * What [SettingsUi.dialog] names. A list or a number opens in the sheet of the open page; a popup of its own
 * otherwise. Closing clears the name, and the screen gives focus back to the row that opened it.
 */
@Composable
internal fun SettingsDialogHost(vm: SettingsViewModel, ui: SettingsUi, look: SettingsLook) {
    val close = { ui.dialog = null }
    val sources by vm.sources.collectAsStateWithLifecycle()
    // The playlist whose own catch-up time zone is being picked: the list opens on it when Back returns there.
    var catchupSource by remember { mutableStateOf<tv.own.owntv.core.database.entity.SourceEntity?>(null) }
    when (ui.dialog) {
        null -> Unit
        SettingsDialog.LANGUAGES -> GroupLanguagesPage(onDismiss = close)
        SettingsDialog.THEME -> ThemeDialogHost(vm, look.themeMode, close)
        SettingsDialog.ACCENT -> {
            val accent by vm.accent.collectAsStateWithLifecycle()
            val customAccent by vm.customAccent.collectAsStateWithLifecycle()
            AccentPopup(
                accent = accent,
                customAccent = customAccent,
                onPickPreset = { vm.setAccent(it) },
                onPickCustom = { vm.setCustomAccent(it) },
                onDismiss = close,
            )
        }
        SettingsDialog.LOOK_COLOR -> LookHueDialog(second = false, onClose = close)
        SettingsDialog.LOOK_SECOND -> LookHueDialog(second = true, onClose = close)
        SettingsDialog.POPUP_SIZE -> PopupSizeDialog(
            current = look.font.popupSizePercent,
            onSet = { look.onSetFont(look.font.copy(popupSizePercent = it)) },
            onDismiss = close,
        )
        SettingsDialog.ZOOM -> ZoomDialog(current = look.zoomPercent, onSet = look.onSetZoom, onDismiss = close)
        SettingsDialog.ANIMATIONS -> AnimationsDialogHost(vm, close)
        SettingsDialog.APP_ICON -> {
            val chosen by vm.appIcon.collectAsStateWithLifecycle()
            tv.own.owntv.ui.components.AppIconSettingsDialog(chosen = chosen, onPick = vm::setAppIcon, onDismiss = close)
        }
        SettingsDialog.EPG_OFFSET -> EpgOffsetRootDialog(vm, close)
        SettingsDialog.GUIDE_DAYS -> GuideDaysDialog(vm, close)
        SettingsDialog.CATCHUP -> CatchupTimeHost(vm, close)
        SettingsDialog.CATCHUP_SOURCES -> CatchupSourcesHost(
            sources, catchupSource,
            onPick = { picked ->
                catchupSource = picked
                ui.dialog = SettingsDialog.CATCHUP_SOURCE_VALUE.takeIf { picked != null }
            },
            onDismiss = { catchupSource = null; close() },
        )
        SettingsDialog.CATCHUP_SOURCE_VALUE -> CatchupSourceValueHost(vm, sources.firstOrNull { it.id == catchupSource?.id } ?: catchupSource) {
            ui.dialog = SettingsDialog.CATCHUP_SOURCES
        }
        SettingsDialog.LIVE_OPENS_IN -> LiveOpensInDialog(vm, close)
        SettingsDialog.REMINDERS -> RemindersDialog(vm, close)
        SettingsDialog.REMINDER_LEAD -> ReminderLeadDialog(vm, close)
        SettingsDialog.STARTUP -> {
            val mode by vm.startupMode.collectAsStateWithLifecycle()
            StartupDialogHost(vm, mode, onClose = close, onPickChannel = { ui.dialog = SettingsDialog.STARTUP_CHANNEL })
        }
        SettingsDialog.STARTUP_CHANNEL -> {
            val channel by vm.startupChannel.collectAsStateWithLifecycle()
            StartupChannelPickerHost(vm, channel, close)
        }
        SettingsDialog.UPDATE -> UpdateDialog(onDismiss = close, checkOnOpen = true)
    }
}

@Composable
private fun ThemeDialogHost(vm: SettingsViewModel, themeMode: ThemeMode, onClose: () -> Unit) {
    PickerDialog(
        title = stringResource(R.string.settings_theme_dialog),
        options = ThemeMode.entries.map { it.name to themeLabel(it) },
        selected = themeMode.name,
        onSelect = { vm.setThemeMode(ThemeMode.valueOf(it)); onClose() },
        onDismiss = { onClose() },
    )
}

@Composable
private fun AnimationsDialogHost(vm: SettingsViewModel, onClose: () -> Unit) {
    val animationLevel by vm.animationLevel.collectAsStateWithLifecycle()
    PickerDialog(
        title = stringResource(R.string.settings_animations_dialog),
        options = tv.own.owntv.core.theme.AnimationLevel.entries.map { it.name to stringResource(it.labelRes) },
        selected = animationLevel.name,
        onSelect = { vm.setAnimationLevel(tv.own.owntv.core.theme.AnimationLevel.valueOf(it)); onClose() },
        onDismiss = { onClose() },
    )
}

@Composable
private fun EpgOffsetRootDialog(vm: SettingsViewModel, onClose: () -> Unit) {
    val epgOffset by vm.epgOffsetMinutes.collectAsStateWithLifecycle()
    EpgOffsetSettingDialog(
        offsetMinutes = epgOffset,
        onAdjust = vm::adjustEpgOffset,
        onReset = { vm.setEpgOffsetMinutes(0) },
        onDismiss = onClose,
    )
}

@Composable
private fun GuideDaysDialog(vm: SettingsViewModel, onClose: () -> Unit) {
    val guideDays by vm.guideDaysToKeep.collectAsStateWithLifecycle()
    tv.own.owntv.ui.components.DayStepperDialog(
        title = stringResource(R.string.settings_epg_guide_days),
        hint = stringResource(
            R.string.settings_epg_guide_days_hint,
            tv.own.owntv.core.settings.GuideRetention.MIN_DAYS,
            tv.own.owntv.core.settings.GuideRetention.MAX_DAYS,
        ),
        initialDays = guideDays,
        minDays = tv.own.owntv.core.settings.GuideRetention.MIN_DAYS,
        maxDays = tv.own.owntv.core.settings.GuideRetention.MAX_DAYS,
        label = { days -> pluralStringResource(R.plurals.settings_epg_guide_days_value, days, days) },
        onConfirm = { vm.setGuideDaysToKeep(it); onClose() },
        onDismiss = onClose,
    )
}

@Composable
private fun LiveOpensInDialog(vm: SettingsViewModel, onClose: () -> Unit) {
    val current by vm.liveView.collectAsStateWithLifecycle()
    PickerDialog(
        title = stringResource(R.string.settings_live_opens_in),
        subtitle = stringResource(R.string.settings_live_opens_in_description),
        options = SettingsRepository.LiveView.entries.map { it.name to stringResource(liveViewLabelRes(it)) },
        selected = current.name,
        onSelect = { vm.setLiveView(SettingsRepository.LiveView.valueOf(it)); onClose() },
        onDismiss = onClose,
    )
}

@Composable
private fun RemindersDialog(vm: SettingsViewModel, onClose: () -> Unit) {
    val current by vm.reminderMode.collectAsStateWithLifecycle()
    PickerDialog(
        title = stringResource(R.string.settings_reminders),
        subtitle = stringResource(R.string.settings_reminders_description),
        options = SettingsRepository.ReminderMode.entries.map { it.name to stringResource(reminderModeLabelRes(it)) },
        selected = current.name,
        onSelect = { vm.setReminderMode(SettingsRepository.ReminderMode.valueOf(it)); onClose() },
        onDismiss = onClose,
    )
}

@Composable
private fun ReminderLeadDialog(vm: SettingsViewModel, onClose: () -> Unit) {
    val current by vm.reminderLeadMinutes.collectAsStateWithLifecycle()
    PickerDialog(
        title = stringResource(R.string.settings_reminder_lead),
        subtitle = stringResource(R.string.settings_reminder_lead_description),
        options = tv.own.owntv.core.reminder.ReminderSchedule.LEAD_CHOICES.map { it.toString() to tv.own.owntv.features.live.reminderLeadText(it) },
        selected = current.toString(),
        onSelect = { vm.setReminderLeadMinutes(it.toInt()); onClose() },
        onDismiss = onClose,
    )
}

/** The global catch-up time and player dialog. */
@Composable
private fun CatchupTimeHost(vm: SettingsViewModel, onDismiss: () -> Unit) {
    val mode by vm.catchupTimezone.collectAsStateWithLifecycle()
    val offsetMinutes by vm.catchupOffsetMinutes.collectAsStateWithLifecycle()
    val player by vm.catchupPlayer.collectAsStateWithLifecycle()
    CatchupTimeDialog(
        mode = mode,
        offsetMinutes = offsetMinutes,
        offsetStep = vm.catchupOffsetStepMinutes,
        onSetMode = vm::setCatchupTimezone,
        onAdjustOffset = vm::adjustCatchupOffset,
        player = player,
        onSetPlayer = vm::setCatchupPlayer,
        onDismiss = onDismiss,
    )
}

/** The playlist list behind "Catch-up time zone per playlist". */
@Composable
private fun CatchupSourcesHost(
    sources: List<tv.own.owntv.core.database.entity.SourceEntity>,
    current: tv.own.owntv.core.database.entity.SourceEntity?,
    onPick: (tv.own.owntv.core.database.entity.SourceEntity?) -> Unit,
    onDismiss: () -> Unit,
) {
    PickerDialog(
        title = stringResource(R.string.settings_live_preroll_playlist_picker),
        options = sources.map { src -> src.id.toString() to "${src.name}  ·  ${catchupOverrideLabel(src)}" },
        selected = current?.id?.toString() ?: "",
        onSelect = { id -> onPick(sources.firstOrNull { it.id.toString() == id }) },
        onDismiss = onDismiss,
    )
}

/** One playlist's catch-up time zone. */
@Composable
private fun CatchupSourceValueHost(vm: SettingsViewModel, src: tv.own.owntv.core.database.entity.SourceEntity?, onDone: () -> Unit) {
    PickerDialog(
        title = src?.name ?: stringResource(R.string.settings_catchup_timezone_per_playlist),
        options = listOf(
            CATCHUP_FOLLOW to stringResource(R.string.settings_live_preroll_follow),
            SettingsRepository.CatchupTimezone.DEVICE.name to stringResource(R.string.settings_catchup_timezone_device),
        ) + vm.catchupOffsetChoicesMinutes.map { "$CATCHUP_MANUAL_PREFIX$it" to utcOffsetLabel(it) },
        selected = when (src?.catchupTimezone) {
            null -> CATCHUP_FOLLOW
            SettingsRepository.CatchupTimezone.MANUAL.name -> "$CATCHUP_MANUAL_PREFIX${src.catchupOffsetMin ?: 0}"
            else -> src.catchupTimezone ?: CATCHUP_FOLLOW
        },
        onSelect = { value ->
            src?.let {
                when {
                    value == CATCHUP_FOLLOW -> vm.setSourceCatchupTimezone(it.id, null, null)
                    value.startsWith(CATCHUP_MANUAL_PREFIX) -> vm.setSourceCatchupTimezone(
                        it.id, SettingsRepository.CatchupTimezone.MANUAL.name,
                        value.removePrefix(CATCHUP_MANUAL_PREFIX).toIntOrNull() ?: 0,
                    )
                    else -> vm.setSourceCatchupTimezone(it.id, value, null)
                }
            }
            onDone()
        },
        // Back goes back one level, to the playlist list — same as the Video player overrides.
        onDismiss = onDone,
    )
}

/** A stepper for shared popup geometry. Changes apply live to this dialog too. */
@Composable
private fun PopupSizeDialog(current: Int, onSet: (Int) -> Unit, onDismiss: () -> Unit) {
    // The value with a real-size sample popup above it.
    val stepper: @Composable () -> Unit = {
        PanelStepper(
            value = stringResource(R.string.common_percent, current),
            onStep = { d -> onSet(PopupSizeScale.clamp(current + d * PopupSizeScale.STEP)) },
            onReset = { onSet(PopupSizeScale.DEFAULT) },
            onDone = onDismiss,
            preview = { PopupSizeSample(current) },
        )
    }
    val title = stringResource(R.string.settings_popup_size)
    val body = stringResource(R.string.settings_popup_size_range, PopupSizeScale.MIN, PopupSizeScale.MAX)
    if (!panelEditor(onDismiss, title, body) { stepper() }) StagePopup(onDismiss = onDismiss, title = title, body = body) { stepper() }
}

/** A stepper for the global UI scale. Changes apply live (the whole UI re-scales as you adjust). */
@Composable
private fun ZoomDialog(current: Int, onSet: (Int) -> Unit, onDismiss: () -> Unit) {
    // Zoom below LOW_RAM_WARN doubles the on-screen item count, which can OOM-crash 2 GB devices
    // the first step under it asks first (a Stage question, focus on Cancel). Accepting once
    // arms the rest of this session; if it was opened already below the line, don't nag.
    var lowZoomAccepted by remember { mutableStateOf(current < UiZoom.LOW_RAM_WARN) }
    var pendingLowZoom by remember { mutableStateOf<Int?>(null) }
    val stepper: @Composable () -> Unit = {
        PanelStepper(
            value = stringResource(R.string.common_percent, current),
            onStep = { d ->
                val next = UiZoom.clamp(current + d * UiZoom.STEP)
                if (d < 0 && next < UiZoom.LOW_RAM_WARN && !lowZoomAccepted) pendingLowZoom = next else onSet(next)
            },
            onReset = { onSet(UiZoom.DEFAULT) },
            onDone = onDismiss,
        )
    }
    val title = stringResource(R.string.settings_ui_zoom)
    val body = stringResource(R.string.settings_ui_zoom_range, UiZoom.MIN, UiZoom.MAX)
    if (!panelEditor(onDismiss, title, body) { stepper() }) StagePopup(onDismiss = onDismiss, title = title, body = body) { stepper() }
    pendingLowZoom?.let { target ->
        StageConfirm(
            title = stringResource(R.string.settings_low_zoom_warning_title),
            body = stringResource(R.string.settings_low_zoom_warning, UiZoom.LOW_RAM_WARN, UiZoom.LOW_RAM_WARN),
            confirm = stringResource(R.string.settings_low_zoom_accept),
            onConfirm = { lowZoomAccepted = true; pendingLowZoom = null; onSet(target) },
            onCancel = { pendingLowZoom = null },
            focusCancel = true,
        )
    }
}

/** Per-playlist catch-up picker keys: follow the global setting, or a UTC offset in minutes. */
private const val CATCHUP_FOLLOW = ""
private const val CATCHUP_MANUAL_PREFIX = "MANUAL:"

/** A playlist's own catch-up time zone as the playlist list shows it. */
@Composable
private fun catchupOverrideLabel(source: tv.own.owntv.core.database.entity.SourceEntity): String =
    when (source.catchupTimezone) {
        null -> stringResource(R.string.settings_live_preroll_follow)
        SettingsRepository.CatchupTimezone.MANUAL.name -> utcOffsetLabel(source.catchupOffsetMin ?: 0)
        else -> stringResource(R.string.settings_device)
    }

@Composable
private fun CatchupTimeDialog(
    mode: SettingsRepository.CatchupTimezone,
    offsetMinutes: Int,
    onSetMode: (SettingsRepository.CatchupTimezone) -> Unit,
    onAdjustOffset: (Int) -> Unit,
    /** One −/+ press, in minutes (a quarter hour). */
    offsetStep: Int,
    player: SettingsRepository.CatchupPlayer,
    onSetPlayer: (SettingsRepository.CatchupPlayer) -> Unit,
    onDismiss: () -> Unit,
) {
    val manual = mode == SettingsRepository.CatchupTimezone.MANUAL
    val form: @Composable () -> Unit = {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { first.requestFocus() } }
        val modes = SettingsRepository.CatchupTimezone.entries
        Column(Modifier.trapAllFocusExit().focusGroup()) {
            StageMenuChoice(
                options = listOf(
                    stringResource(R.string.settings_catchup_timezone_automatic),
                    stringResource(R.string.settings_catchup_timezone_device),
                    stringResource(R.string.settings_manual),
                ),
                selected = modes.indexOf(mode),
                onSelect = { onSetMode(modes[it]) },
                focusRequester = first,
            )
            if (manual) {
                // ◀ ▶ move the offset by a quarter hour; clamped at the ends.
                StageSurface(
                    onClick = {},
                    radius = StageRadii.Row,
                    focusStyle = StageFocus.FX,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.mpx).height(80.mpx).onPreviewKeyEvent { e ->
                        val d = when (e.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> 0 }
                        if (d != 0 && e.type == KeyEventType.KeyDown) onAdjustOffset(d * offsetStep)
                        d != 0
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 22.mpx), verticalAlignment = Alignment.CenterVertically) {
                        OwnTVIcon(OwnTVIcon.CHEVRON, StageColors.Muted, Modifier.size(24.mpx).graphicsLayer { rotationZ = 180f })
                        Text(
                            utcOffsetLabel(offsetMinutes), style = stageText(32, 700), color = StageColors.Text,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.weight(1f),
                        )
                        OwnTVIcon(OwnTVIcon.CHEVRON, StageColors.Muted, Modifier.size(24.mpx))
                    }
                }
            }
            // Which player takes an archive programme — "Ask" puts the choice on "Watch from start" itself.
            Text(
                stringResource(R.string.settings_catchup_player),
                style = stageText(24, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.mpx, top = 18.mpx, bottom = 4.mpx),
            )
            val players = SettingsRepository.CatchupPlayer.entries
            StageMenuChoice(
                options = players.map {
                    when (it) {
                        SettingsRepository.CatchupPlayer.ASK -> stringResource(R.string.settings_catchup_player_ask)
                        SettingsRepository.CatchupPlayer.INTERNAL -> stringResource(R.string.settings_catchup_player_internal)
                        SettingsRepository.CatchupPlayer.EXTERNAL -> stringResource(R.string.settings_catchup_player_external)
                    }
                },
                selected = players.indexOf(player),
                onSelect = { onSetPlayer(players[it]) },
            )
            Row(Modifier.fillMaxWidth().padding(top = 16.mpx), horizontalArrangement = Arrangement.End) {
                StageButton(stringResource(R.string.settings_done), onClick = onDismiss, tinted = true)
            }
        }
    }
    val title = stringResource(R.string.settings_catchup)
    val body = stringResource(R.string.settings_catchup_timezone_description)
    if (!panelEditor(onDismiss, title, body) { form() }) StagePopup(onDismiss = onDismiss, title = title, body = body) { form() }
}

/**
 * Global guide shift. Some XMLTV feeds publish in a timezone the channels don't actually air in;
 * this moves every programme by a fixed amount. A per-channel override (channel long-press → EPG
 * time offset) wins over it — that's what a lineup carrying both East and West feeds needs, since
 * one global shift can only ever fix one of the two.
 */
@Composable
private fun EpgOffsetSettingDialog(
    offsetMinutes: Int,
    onAdjust: (Int) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val stepper: @Composable () -> Unit = {
        PanelStepper(
            value = epgShiftLabel(offsetMinutes),
            onStep = { d -> onAdjust(d * 30) },
            onReset = onReset,
            onDone = onDismiss,
        )
    }
    val title = stringResource(R.string.content_epg_time_offset)
    val body = stringResource(R.string.settings_epg_offset_dialog_description)
    if (!panelEditor(onDismiss, title, body) { stepper() }) StagePopup(onDismiss = onDismiss, title = title, body = body) { stepper() }
}

/** The repository line More › About shows. */
internal const val GITHUB_REPO = "github.com/ahXN00/OwnTV"
internal const val TELEGRAM_LINK = "t.me/owntvplayer"

/** An engine's name as the error log shows it. */
@Composable
internal fun String.playbackDisplayName(): String = when (trim().lowercase(java.util.Locale.ROOT)) {
    "mpv" -> stringResource(R.string.settings_player_mpv)
    "exoplayer", "exo" -> stringResource(R.string.settings_player_exoplayer)
    else -> this
}

/**
 * Warn before enabling Auto frame rate below Android 12, where smooth refresh-rate alternatives cannot
 * be queried and a mode switch can trigger a visible HDMI re-handshake.
 */
@Composable
internal fun AutoFrameRateWarningDialog(onEnable: () -> Unit, onDismiss: () -> Unit) {
    StageConfirm(
        title = stringResource(R.string.settings_auto_frame_rate_warning_title),
        body = stringResource(R.string.settings_auto_frame_rate_warning_description, android.os.Build.VERSION.RELEASE),
        cancel = stringResource(R.string.settings_auto_frame_rate_keep_off),
        confirm = stringResource(R.string.settings_auto_frame_rate_turn_on_anyway),
        onConfirm = onEnable,
        onCancel = onDismiss,
        focusCancel = true,
    )
}

/** Stable, non-display choices for the history picker. */
private enum class HistoryScope(val type: tv.own.owntv.core.model.MediaType?, val labelRes: Int) {
    LIVE(tv.own.owntv.core.model.MediaType.LIVE, R.string.settings_history_live),
    MOVIES(tv.own.owntv.core.model.MediaType.MOVIE, R.string.settings_history_movies),
    SERIES(tv.own.owntv.core.model.MediaType.SERIES, R.string.settings_history_series),
    ALL(null, R.string.settings_history_all),
}

/**
 * Pick what watch history to clear: everything, or just Live TV / Movies / Series. Over a dimmed scrim;
 * Cancel is focused first so a stray OK doesn't wipe anything. [onClear] gets null for "all".
 */
@Composable
internal fun ClearHistoryDialog(
    onClear: (tv.own.owntv.core.model.MediaType?) -> Unit,
    onDismiss: () -> Unit,
) {
    var pending by remember { mutableStateOf<HistoryScope?>(null) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(pending) { kotlinx.coroutines.delay(60); runCatching { firstFocus.requestFocus() } }
    val p = pending
    // One popup, two steps: what to clear, then "can't be undone" (focus on No). Back steps back first.
    StagePopup(
        onDismiss = { if (pending != null) pending = null else onDismiss() },
        title = if (p == null) stringResource(R.string.settings_clear_history) else stringResource(R.string.settings_clear_history_confirm, stringResource(p.labelRes)),
        body = if (p == null) stringResource(R.string.settings_choose_history) else stringResource(R.string.settings_cannot_undo),
        width = 760.mpx,
        buttons = {
            if (p == null) {
                StageButton(stringResource(R.string.common_cancel), onClick = onDismiss)
            } else {
                StageButton(stringResource(R.string.settings_no), onClick = { pending = null }, modifier = Modifier.focusRequester(firstFocus))
                StageButton(stringResource(R.string.settings_yes_clear), onClick = { onClear(p.type) }, tinted = true)
            }
        },
    ) {
        if (p == null) {
            listOf(HistoryScope.LIVE to OwnTVIcon.LIVE_TV, HistoryScope.MOVIES to OwnTVIcon.MOVIES, HistoryScope.SERIES to OwnTVIcon.SERIES, HistoryScope.ALL to OwnTVIcon.TRASH).forEachIndexed { i, (scope, icon) ->
                val all = scope == HistoryScope.ALL
                StagePopupOption(
                    title = stringResource(if (all) R.string.settings_all_history else scope.labelRes),
                    onClick = { pending = scope }, danger = all,
                    modifier = if (i == 0) Modifier.focusRequester(firstFocus) else Modifier,
                    leading = { StagePopupIcon(icon, if (all) StageColors.Danger else StageColors.Text) },
                )
            }
        }
    }
}
