package tv.own.owntv.player

import tv.own.owntv.features.shell.LocalShowChannelNumbers
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import tv.own.owntv.R
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.core.settings.PlayerDpadUpDownAction
import tv.own.owntv.core.settings.PlayerRemoteOptions
import tv.own.owntv.core.settings.RemoteShortcutAction
import tv.own.owntv.core.settings.RemoteShortcutPress
import tv.own.owntv.ui.components.LocalRemoteShortcuts
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.OwnTVSpinner
import tv.own.owntv.ui.components.displayText // PlayerFailureReason.displayText, for the error overlay
import tv.own.owntv.ui.stage.StageButton
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.theme.mpx

/**
 * The full-screen player. This file owns its state (what is visible, the number being typed, the open panel,
 * the short messages) and the remote's keys, and puts together the pieces that draw it: the sheet with the
 * title, the timeline and the buttons (PlayerHudSheet, PlayerHudButtons), the cards over the picture
 * (PlayerHudChrome) and the panels (PlayerHudDialogs).
 */

@Composable
private fun PlaybackFailure.displayText(): String {
    // Resolved through the same [describe] mapping the toast renderer uses. LocalConfiguration is read
    // so a language change still recomposes this, exactly as stringResource would.
    androidx.compose.ui.platform.LocalConfiguration.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    return describe { id, args -> resources.getString(id, *args.toTypedArray()) }
}

internal const val DIRECT_TUNE_TIMEOUT_MS = 2_000L
private const val DIRECT_TUNE_FEEDBACK_MS = 1_500L
private const val DIRECT_TUNE_PLAYBACK_WAIT_MS = 8_000L
private const val MAX_DIRECT_TUNE_DIGITS = 5
private const val PLAYER_SHORTCUT_LONG_PRESS_MS = 600L
/** Where the cards at the bottom stand: above the sheet, also while it is hidden, so they never jump. */
private val ABOVE_SHEET = HUD_SHEET_HEIGHT + 32.mpx

/** Re-poll for late-arriving audio/subtitle tracks while the track menu is open and still empty.
 *  20 × 300 ms = 6 s, comfortably past the slowest observed HDR/DTS track report, then it stops. */
private const val TRACK_POLL_MS = 300L
private const val TRACK_POLL_TRIES = 20

/** A stall shorter than this is an ordinary re-buffer and gets the plain spinner. Past it, a line under the
 *  spinner says the stream is reconnecting by itself, so a long outage doesn't look like a hung app.
 *  Counted from the stall, which itself only starts once the buffer (~10s) has run dry. */
private const val RECONNECT_NOTICE_AFTER_MS = 10_000L

internal enum class HudDialog { NONE, AUDIO, SUBS, SPEED, ZOOM, QUALITY, VOLUME, JUMP_BACK, SLEEP_TIMER, SOURCES, MORE }

/** Which next-episode prompt, if any, is currently due. */
internal enum class NextPrompt { NONE, CARD, NOTICE }

/**
 * Evaluates next-episode prompt visibility, deferring [upNext] and [position] reads until a next
 * episode can actually advance so growing durations (recordings, live TV) never recompose the HUD root.
 */
internal fun resolveNextPrompt(
    canAdvance: Boolean,
    hasDuration: Boolean,
    position: () -> Long,
    upNext: () -> UpNext,
): NextPrompt {
    if (!canAdvance || !hasDuration) return NextPrompt.NONE
    val next = upNext()
    val pos = position()
    if (pos < next.cardAtMs || next.advanceAtMs - pos < 0L) return NextPrompt.NONE
    return if (next.notice) NextPrompt.NOTICE else NextPrompt.CARD
}

/** One version of a channel or film in "Sources"; [onPick] in [HudSources] gets its [id]. */
class HudSource(val id: Long, val name: String, val group: String?, val playlist: String?, val tags: List<String>)

/**
 * "Sources": the other versions of the live channel or film playing. [load] is read as the list opens, never on a
 * zap; [playingId] marks the one on screen; [onPick] plays the pick. [onErrorPage] puts the button on the error page
 * too, when the app could not choose for itself. [inTools] is false when the error page is its only place.
 */
class HudSources(
    val load: suspend () -> List<HudSource>,
    val playingId: Long,
    val onPick: (Long) -> Unit,
    val onErrorPage: Boolean = false,
    val inTools: Boolean = true,
)

/** The guide's answer for "Go back to…"'s first row; held in a box so "answered: no row" differs from "not answered yet". */
private class Lookup(val start: tv.own.owntv.core.live.CatchupProgrammeStart?)

/** What the top-left channel OSD shows for direct tune: the digits being typed, the channel a number
 *  resolved to, or a failure message. All three render as the same card as the channel OSD. */
private sealed interface TuneOsd {
    data class Entry(val digits: String) : TuneOsd
    data class Tuned(val info: DirectTuneChannelInfo) : TuneOsd
    data class Message(val digits: String, val text: String) : TuneOsd
}

@Composable
fun PlayerHud(
    player: PlaybackEngine,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onPip: (() -> Unit)? = null,
    // Switch to audio-only mode (stops video decode, surfaces the top-bar now-playing bar). Null hides it.
    onAudioMode: (() -> Unit)? = null,
    // Live only, and only when Multiview is switched on in Settings: turn this channel into tile 1 of
    // the grid. Null hides the button entirely — the feature is opt-in, like the record button.
    onMultiview: (() -> Unit)? = null,
    // Live only, and only once "Record what I'm watching" is switched on in Settings: record the
    // channel already playing, over the connection already open. Null hides the button entirely —
    // the feature does not exist until the user has accepted the one-connection trade-off.
    onRecordThis: (() -> Unit)? = null,
    /** True while that recording is running, so the button can say Stop instead of Record. */
    recordingThis: Boolean = false,
    // True while the shell draws an overlay ABOVE the HUD (e.g. the channel-list overlay). The HUD goes
    // inert: its auto-hide timer pauses and — crucially — it makes no focus requests, so it can't yank
    // D-pad focus off the overlay. The existing dialog guard below covers only the HUD's OWN dialogs;
    // shell-level overlays need this flag. Default false = no behavior change for other callers.
    inert: Boolean = false,
    onChannelUp: (() -> Unit)? = null,
    onChannelDown: (() -> Unit)? = null,
    // Live: open the channel-list overlay (Left while the controls are hidden). Null = not a live channel.
    onOpenChannelList: (() -> Unit)? = null,
    // Live: open the watch-history list (Right while the controls are hidden) — jump straight back to a
    // recent channel without leaving full-screen. Null = not a live channel.
    onOpenHistoryList: (() -> Unit)? = null,
    // Live rewind / timeshift (catch-up channels). onRewindLive non-null = this live channel can rewind;
    // timeshiftOffsetSec non-null = currently watching that many seconds behind the live edge.
    // Retry on the error screen. A live channel is tuned again as a whole, which only its owner can do.
    onRetry: () -> Unit = player::retry,
    onRewindLive: (() -> Unit)? = null,
    onForwardLive: (() -> Unit)? = null,
    goLive: HudGoLive? = null,
    onScrubLive: ((Int) -> Unit)? = null, // timeline scrub: +sec = back, −sec = toward live
    // The playing channel's guide, for the timeline's programme ticks and the scrub bubble's name.
    liveProgrammes: List<LiveProgramme> = emptyList(),
    /** The saved copy's holes, for the rewind bar. */
    liveGaps: () -> List<LongRange> = { emptyList() },
    // "Go back to…": aim at a point in the archive instead of nudging toward it with rewind. Null =
    // not a catch-up channel. [jumpBackOptions] is read when the list opens so its clock times are
    // computed against the moment the user asked, not the moment the HUD was composed.
    jumpBackOptions: (() -> List<Int>)? = null,
    onJumpBack: ((Int) -> Unit)? = null,
    // Opens Watch back over the picture. Null for a channel that can't go back.
    onOpenArchive: (() -> Unit)? = null,
    // Back to the channel watched before this one. Null hides the button (no previous channel yet).
    onPreviousChannel: (() -> Unit)? = null,
    // Archive depth of the current channel, for the exact-time picker's day/HH:MM bounds.
    jumpBackWindowSec: (() -> Int)? = null,
    // The start of the programme on air, from the guide, offered first in "Go back to…". Looked up as
    // the list opens; null (or a null answer) = no such row.
    jumpBackProgrammeStart: (suspend () -> tv.own.owntv.core.live.CatchupProgrammeStart?)? = null,
    // Read as a lambda, not a value: the offset ticks once a second, and taking it as a plain Int?
    // made the shell (the caller) recompose on every tick just to hand it over. Invoked below, so the
    // per-second read lands in the HUD's own scope, which already recomposes with the position clock.
    timeshiftOffsetSec: (() -> Int?)? = null,
    // Direct tune: enter a provider channel number to switch channels. Null = disabled (not live / no channel).
    onTuneToNumber: (suspend (Int) -> DirectTuneResult)? = null,
    // Channel identity key for direct tune: changing this cancels any in-flight submission.
    directTuneContextKey: Long = 0L,
    remoteOptions: PlayerRemoteOptions = PlayerRemoteOptions(), // Settings › Remote shortcuts › Player buttons
    // Live "compatibility mode": pin this channel to the mpv engine (fixes UHD artifacts / undecodable
    // streams ExoPlayer can't handle). null = not a live channel; true = currently pinned to mpv.
    compatMode: Boolean? = null,
    onToggleCompatMode: (() -> Unit)? = null,
    // VOD engine toggle: switch THIS movie/episode between mpv and ExoPlayer (e.g. to reach tracks only
    // one engine exposes, or to try the other engine on a problem file). null = not a VOD;
    // true = currently playing on ExoPlayer.
    vodOnExo: Boolean? = null,
    onToggleVodEngine: (() -> Unit)? = null,
    // Movie/episode only: open the online search from the Subtitles dialog.
    // Null for Live TV and when there's no current-item context, which hides the ADD SUBTITLES row.
    onSearchSubtitles: (() -> Unit)? = null,
    // Movie/episode only: pick a local subtitle file — no account needed, same gating.
    onSelectLocalSubtitle: (() -> Unit)? = null,
    // Movie/episode only: the subtitle files in the chosen folder, same gating.
    onFindSubtitleInFolder: (() -> Unit)? = null,
    // Favorite toggle for the CURRENT item (live channel / movie / series). Null hides the button
    // (no item context). [favorite] = current state, which fills the heart.
    favorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    // Now/next lines for the channel-change banner (the playing channel's guide). Null = name only.
    zapGuide: (@Composable () -> Unit)? = null,
    // The channel a CH+/- step moved to. The banner names it at once; the engine's metadata still
    // names the previous channel until the new stream opens, next to [zapGuide]'s new programme.
    zapChannel: DirectTuneChannelInfo? = null,
    // The archive's own wall-clock instant while catch-up/rewind is playing; null means the picture is
    // the present, and only the real clock shows. Drives the second time in the sheet's title line.
    // Lambda for the same reason as [timeshiftOffsetSec]: this instant advances every second too.
    watchingWallMs: (() -> Long?)? = null,
    // When the programme on air ends, read as the sleep timer opens. Null = no "End of programme".
    sleepProgrammeEndMs: (() -> Long?)? = null,
    // Settings → "Left and right rewind live TV": with the controls hidden, Left/Right on a
    // catch-up channel scrub instead of opening the lists. Films always seek.
    liveLeftRightRewinds: Boolean = false,
    // Sports Hub — only for a channel started from a match; all null means the plain Live player.
    // The match's score line under the channel name, drawn only while the controls are up.
    matchLine: (@Composable () -> Unit)? = null,
    // The other channels showing the match, and their count for the tool's label.
    onOtherChannels: (() -> Unit)? = null,
    otherChannelsCount: Int = 0,
    // The match page.
    // A goal toast for another followed match is up: OK switches to it instead of showing the controls.
    onToastOk: (() -> Unit)? = null,
    // Live only: the Sources button and its list. Null hides the button.
    sources: HudSources? = null,
    // Another version is being looked for: the ring stays, as this error may not be the last word.
    holdError: Boolean = false,
) {
    // Nothing that ticks is read in this root scope: with the controls hidden it used to recompose
    // the whole HUD once a second for a position or duration nobody could see. The offset, the archive
    // clock, the position and the duration are handed down as lambdas and read by the piece that draws them.
    val timeshiftOffset = remember(timeshiftOffsetSec) { { timeshiftOffsetSec?.invoke() } }
    val layoutDirection = LocalLayoutDirection.current
    // Kept here and not with the buttons, so their labels are not measured again each time the controls come up.
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val isPlaying by player.isPlaying.collectAsStateWithLifecycle()
    val position = player.position.collectAsStateWithLifecycle()
    val duration = player.duration.collectAsStateWithLifecycle()
    val hasDuration by remember(duration) { derivedStateOf { duration.value > 0L } }
    val engineError by player.error.collectAsStateWithLifecycle()
    val error = engineError?.takeUnless { holdError }
    val engineBuffering by player.buffering.collectAsStateWithLifecycle()
    val buffering = engineBuffering || engineError != null
    val errorInfo by player.errorInfo.collectAsStateWithLifecycle()
    val providerBackOff by player.providerBackOff.collectAsStateWithLifecycle()
    val stalledSinceMs by player.stalledSinceMs.collectAsStateWithLifecycle()
    val nav by player.nav.collectAsStateWithLifecycle()
    val videoRes by player.videoRes.collectAsStateWithLifecycle()
    val streamChips by player.streamChips.collectAsStateWithLifecycle()
    val engineChip by player.engineChip.collectAsStateWithLifecycle()
    val audioDelayMs by player.audioDelayMs.collectAsStateWithLifecycle()
    val tunneled by player.audioDelayTunneled.collectAsStateWithLifecycle()
    val audioDelayRemembered by player.audioDelayRemembered.collectAsStateWithLifecycle()
    val zoomMode by player.zoomMode.collectAsStateWithLifecycle()
    val speed by player.speed.collectAsStateWithLifecycle()
    val reportSavedMessage = stringResource(R.string.player_report_saved)
    val isLive = player.isLiveContent
    val switchedToExo = stringResource(R.string.player_switch_exo)
    val switchedToMpv = stringResource(R.string.player_switch_mpv)
    val tuneNotFound = stringResource(R.string.player_channel_not_found)
    val multipleChannels = stringResource(R.string.player_multiple_channels)
    val tuneFailed = stringResource(R.string.player_tune_failed)

    val nextUpTitle by player.nextUpTitle.collectAsStateWithLifecycle()
    // The sleep timer's "End of episode" stops there, so there is no next to count down to.
    val stopsAtItemEnd by player.stopsAtItemEnd.collectAsStateWithLifecycle()

    var dialog by remember { mutableStateOf(HudDialog.NONE) }
    // A panel opened from More goes back to More: Back is one level up.
    var openedFromMore by remember { mutableStateOf(false) }
    var lastInMore by remember { mutableStateOf<HudAction?>(null) }
    val closeDialog: () -> Unit = { dialog = HudDialog.NONE }
    val leaveDialog: () -> Unit = { dialog = if (openedFromMore) HudDialog.MORE else HudDialog.NONE }
    val openMore: () -> Unit = { lastInMore = null; dialog = HudDialog.MORE }
    val hudFocus = remember { HudFocus() }
    val retryFocus = remember { FocusRequester() }
    // The error page's own way to the sources. Back from the list lands on it again.
    val sourcesFocus = remember { FocusRequester() }
    var backToSources by remember { mutableStateOf(false) }
    val catchFocus = remember { FocusRequester() }
    val nextFocus = remember { FocusRequester() }
    // Whether the next reveal of the controls lands on the timeline rather than Pause.
    var focusSeekOnShow by remember { mutableStateOf(false) }

    // Skip intro & credits: core decides what the button does and when the episode moves on.
    val skip = org.koin.compose.koinInject<tv.own.owntv.player.SkipSegmentController>()
    val activeSkip by skip.active.collectAsStateWithLifecycle()
    val upNextState = skip.upNext.collectAsStateWithLifecycle()
    val skipButtonShow by skip.buttonShow.collectAsStateWithLifecycle()
    val skipFocus = remember { FocusRequester() }

    // Next-episode countdown card (VOD queues only): appears at core's card time — 30 s before the
    // end of the file, or at the start of the end credits when they are known — counts down to the
    // advance, and offers Play now / Cancel. Skipping the end credits automatically shows a short
    // notice instead, which any key turns into watching the credits.
    var autoNextDismissed by remember { mutableStateOf(false) }
    // Re-arm when the queued next episode changes (i.e. after an advance to a new item).
    LaunchedEffect(nextUpTitle, nav.hasNext) { autoNextDismissed = false }
    // Keep upNextState out of root composition: core combines every duration into upNext even with no next episode.
    val canAdvance = !isLive && error == null && nav.hasNext && nextUpTitle != null && !stopsAtItemEnd && !autoNextDismissed
    val msToAdvance: () -> Long = { if (!isLive && hasDuration) upNextState.value.advanceAtMs - position.value else Long.MAX_VALUE }
    val nextPrompt by remember(canAdvance, hasDuration, upNextState, position) {
        derivedStateOf { resolveNextPrompt(canAdvance, hasDuration, { position.value }, { upNextState.value }) }
    }
    val showNextCard = nextPrompt == NextPrompt.CARD
    val showNextNotice = nextPrompt == NextPrompt.NOTICE

    var controlsVisible by remember { mutableStateOf(true) }
    var showInfo by remember { mutableStateOf(false) } // stream technical-info overlay
    // Used only by "Report this stream", which writes the current readout into the playback log.
    val reportContext = androidx.compose.ui.platform.LocalContext.current
    val reportResources = androidx.compose.ui.platform.LocalResources.current
    var wakeTick by remember { mutableIntStateOf(0) }
    val forceShow = error != null || dialog != HudDialog.NONE
    // First Back hides the controls (instead of leaving the channel); with the controls already hidden
    // this handler is disabled, so Back falls through to the shell, which exits the player. Also disabled
    // while an error/dialog is up (a dialog handles its own Back; an error should exit).
    BackHandler(enabled = controlsVisible && !forceShow) { controlsVisible = false }
    // Channel zap (live only): a brief "now watching" card on up/down without revealing the full HUD.
    val canZap = onChannelUp != null && onChannelDown != null
    var zapFrom by remember { mutableStateOf<DirectTuneChannelInfo?>(null) }
    var zapStep by remember { mutableIntStateOf(0) }
    var channelFlash by remember { mutableIntStateOf(0) }
    var showFlash by remember { mutableStateOf(false) }
    LaunchedEffect(channelFlash) { if (channelFlash > 0) { showFlash = true; delay(3000); showFlash = false } }

    // Engine-switch confirmation toast: a brief "Switched to MPV/ExoPlayer" at the bottom-center when the
    // user flips the engine via the HUD toggle. Mirrors the channel-flash pattern above.
    var engineMsg by remember { mutableStateOf<String?>(null) }
    var engineFlash by remember { mutableIntStateOf(0) }
    LaunchedEffect(engineFlash) { if (engineFlash > 0) { delay(1800); engineMsg = null } }

    // The skip button: for its first seconds (and whenever the controls are up), or the whole part.
    val skipWindowOpen by remember(activeSkip, skipButtonShow) {
        derivedStateOf {
            val a = activeSkip
            a != null && skipButtonShow.showsAt(position.value - a.enteredAtMs)
        }
    }
    val showSkipPill = activeSkip != null && !isLive && error == null && !showNextCard && !showNextNotice &&
        (skipWindowOpen || controlsVisible)    // An automatic skip says so, in the same short toast the engine switch uses.
    val skippedTexts = mapOf(
        tv.own.owntv.core.skip.SkipKind.INTRO to stringResource(R.string.player_skipped_intro),
        tv.own.owntv.core.skip.SkipKind.RECAP to stringResource(R.string.player_skipped_recap),
        tv.own.owntv.core.skip.SkipKind.CREDITS to stringResource(R.string.player_skipped_credits),
        tv.own.owntv.core.skip.SkipKind.PREVIEW to stringResource(R.string.player_skipped_preview),
    )
    LaunchedEffect(skip) {
        skip.skipped.collect { kind -> engineMsg = skippedTexts[kind]; engineFlash++ }
    }
    // A channel juddering on ExoPlayer: say once that the other engine may play it smoothly. Longer than
    // the switch confirmation — this one has to be read.
    val smoothnessHint by player.smoothnessHint.collectAsStateWithLifecycle()
    val smoothnessHintText = stringResource(R.string.player_smoothness_hint)
    LaunchedEffect(smoothnessHint) {
        if (smoothnessHint) {
            engineMsg = smoothnessHintText
            delay(6_000)
            if (engineMsg == smoothnessHintText) engineMsg = null
        }
    }
    // Wrap the engine toggles so a click also surfaces the toast naming the engine we're switching TO.
    val toggleCompat: (() -> Unit)? = onToggleCompatMode?.let { cb -> {
        engineMsg = if (compatMode == true) switchedToExo else switchedToMpv; engineFlash++; cb()
    } }
    val toggleVod: (() -> Unit)? = onToggleVodEngine?.let { cb -> {
        engineMsg = if (vodOnExo == true) switchedToMpv else switchedToExo; engineFlash++; cb()
    } }

    // ---- Direct tune (channel-number entry) ----
    var digitBuffer by remember { mutableStateOf("") }
    var submissionRequest by remember { mutableStateOf<Int?>(null) }
    var submissionTick by remember { mutableIntStateOf(0) }

    var lookupInFlight by remember { mutableStateOf(false) }

    var tuneOsd by remember { mutableStateOf<TuneOsd?>(null) }
    var tuneOsdTick by remember { mutableIntStateOf(0) }

    val digitsActive = digitBuffer.isNotEmpty()
    val heldDigitKeys = remember { mutableSetOf<Key>() }

    val cancelDirectTune: () -> Unit = {
        digitBuffer = ""
        submissionRequest = null
        tuneOsd = null
        heldDigitKeys.clear()
        submissionTick++
        tuneOsdTick++
    }

    val zap: (Int) -> Unit = { d ->
        cancelDirectTune()
        zapFrom = zapChannel
        zapStep = d
        (if (d < 0) onChannelUp else onChannelDown)?.invoke(); channelFlash++
    }

    // Restartable timeout: each new digit restarts the ~2 s window. On expiry, submit.
    LaunchedEffect(digitBuffer) {
        if (digitBuffer.isEmpty()) return@LaunchedEffect
        delay(DIRECT_TUNE_TIMEOUT_MS)
        val num = digitBuffer.toIntOrNull()
        digitBuffer = ""
        if (num != null) { submissionRequest = num; submissionTick++ }
        else tuneOsd = null
    }
    // Submission: keyed on the immutable tick so setting submissionRequest=null doesn't cancel us.
    // lookupInFlight covers only the suspend callback, not the result-display period.
    LaunchedEffect(submissionTick) {
        val num = submissionRequest ?: return@LaunchedEffect
        submissionRequest = null
        lookupInFlight = true
        val result = try {
            onTuneToNumber?.invoke(num)
        } finally {
            lookupInFlight = false
            // A KeyUp can be lost when focus or the window changes mid-entry (dialog, PiP, app switch),
            // which would strand that digit in the held set and make the key dead until the next KeyUp.
            // A completed submission ends the entry, so no held state can legitimately survive it.
            heldDigitKeys.clear()
        }
        tuneOsd = when (result) {
            is DirectTuneResult.Found -> TuneOsd.Tuned(result.channel)
            is DirectTuneResult.NotFound -> TuneOsd.Message(num.toString(), tuneNotFound)
            is DirectTuneResult.Ambiguous -> TuneOsd.Message(num.toString(), multipleChannels)
            is DirectTuneResult.Failed -> TuneOsd.Message(num.toString(), tuneFailed)
            is DirectTuneResult.Cancelled -> null
            null -> null
        }
        if (tuneOsd != null) tuneOsdTick++
    }
    // Result-feedback expiry, keyed on tuneOsdTick so a new entry invalidates the old timer. A tuned
    // channel holds the OSD until the new stream is actually on screen (the lookup returns the moment
    // playback is KICKED OFF, not when it starts) and then DIRECT_TUNE_FEEDBACK_MS longer.
    LaunchedEffect(tuneOsdTick) {
        when (val osd = tuneOsd) {
            is TuneOsd.Tuned -> {
                if (osd.info.restarted) {
                    withTimeoutOrNull(DIRECT_TUNE_PLAYBACK_WAIT_MS) {
                        // Two phases: the outgoing stream can still report playing for a beat (Stalker/mpv
                        // resolve their URL asynchronously), so wait for the teardown before the start.
                        snapshotFlow { isPlaying && !buffering && error == null }.first { !it }
                        snapshotFlow { (isPlaying && !buffering) || error != null }.first { it }
                    }
                }
                delay(DIRECT_TUNE_FEEDBACK_MS)
                tuneOsd = null
            }
            is TuneOsd.Message -> { delay(DIRECT_TUNE_FEEDBACK_MS); tuneOsd = null }
            is TuneOsd.Entry, null -> Unit
        }
    }
    // Cancellation triggers (CH+/-, D-pad, overlay open, HUD dialog open).
    LaunchedEffect(inert) { if (inert) cancelDirectTune() }
    LaunchedEffect(dialog) { if (dialog != HudDialog.NONE) cancelDirectTune() }
    // Channel-key cleanup: narrow to pending entry state only. Do not clear timed result feedback
    // from a successful tune that changed the playing channel.
    LaunchedEffect(directTuneContextKey) {
        if (digitBuffer.isNotEmpty() || submissionRequest != null) {
            digitBuffer = ""
            submissionRequest = null
            heldDigitKeys.clear()
            submissionTick++
            // Abandoned digits have no timer of their own — drop the card with the entry it belonged to.
            if (tuneOsd is TuneOsd.Entry) tuneOsd = null
        }
    }
    // Back cancels digit entry before it hides/exits controls.
    BackHandler(enabled = digitsActive) { digitBuffer = ""; tuneOsd = null }

    // Only for the "report this stream" button, whose readout is now gathered off the main thread.
    val hudScope = androidx.compose.runtime.rememberCoroutineScope()

    LaunchedEffect(forceShow) { if (forceShow) controlsVisible = true }
    // The More panel belongs to the sheet, which an error replaces.
    LaunchedEffect(error) { if (error != null && dialog == HudDialog.MORE) dialog = HudDialog.NONE }
    LaunchedEffect(controlsVisible, player) { if (controlsVisible) player.refreshStreamChips() }
    DisposableEffect(showInfo, player) {
        if (showInfo) player.refreshStreamChips()
        player.setBitrateTrackingEnabled(showInfo)
        onDispose { player.setBitrateTrackingEnabled(false) }
    }
    LaunchedEffect(controlsVisible, forceShow, inert) {
        // Don't auto-hide under an overlay — hiding is what triggers the catch-all focus grab below.
        // Observing wakeTick in snapshotFlow restarts the timer without recomposing the HUD on each key.
        if (!controlsVisible || forceShow || inert) return@LaunchedEffect
        snapshotFlow { wakeTick }.collectLatest {
            delay(4500)
            controlsVisible = false
        }
    }
    // Keyed on the button only while the controls are hidden: with them up, the button appearing or going
    // must not move focus — it would pull a scrub on the timeline back to Play.
    val skipPillTakesFocus = showSkipPill && !controlsVisible
    LaunchedEffect(controlsVisible, error, dialog, inert, showNextCard, skipPillTakesFocus) {
        // Never steal focus while a dialog is open (its rows own it) or while a shell overlay is up
        // (inert — the overlay owns the D-pad); when either closes this re-runs and hands focus back.
        if (dialog != HudDialog.NONE || inert) return@LaunchedEffect
        // The next-episode countdown card owns focus while it's up so Play now / Cancel are reachable.
        if (showNextCard) { runCatching { nextFocus.requestFocus() }; return@LaunchedEffect }
        if (controlsVisible) {
            if (error != null) {
                runCatching { (if (backToSources) sourcesFocus else retryFocus).requestFocus() }
                backToSources = false
            } else {
                // The sheet opens on Pause. After a panel it returns to the button that opened the panel.
                if (focusSeekOnShow) hudFocus.spot = HudSpot.Timeline
                focusSeekOnShow = false
                hudFocus.restore()
            }
        // With the controls hidden the skip button takes focus, so OK skips; the controls keep theirs.
        } else if (skipPillTakesFocus) {
            hudFocus.spot = HudSpot.Button(HudAction.PLAY_PAUSE)
            runCatching { skipFocus.requestFocus() }.onFailure { runCatching { catchFocus.requestFocus() } }
        } else {
            hudFocus.spot = HudSpot.Button(HudAction.PLAY_PAUSE)
            runCatching { catchFocus.requestFocus() }
        }
    }

    val remoteShortcuts = LocalRemoteShortcuts.current
    var shortcutKeyCode by remember { mutableIntStateOf(android.view.KeyEvent.KEYCODE_UNKNOWN) }
    var shortcutPressedAt by remember { mutableLongStateOf(0L) }
    val okPress = remember { PlayerOkPressTracker() }
    val dispatchPlayerShortcut: (RemoteShortcutAction) -> Unit = { action ->
        openedFromMore = false
        when (action) {
            RemoteShortcutAction.OPEN_SUBTITLE_CONTROLS -> { controlsVisible = true; dialog = HudDialog.SUBS }
            RemoteShortcutAction.OPEN_AUDIO_CONTROLS -> { controlsVisible = true; dialog = HudDialog.AUDIO }
            RemoteShortcutAction.OPEN_ASPECT_CONTROLS -> { controlsVisible = true; dialog = HudDialog.ZOOM }
            RemoteShortcutAction.TOGGLE_PLAYBACK_INFO -> showInfo = !showInfo
            else -> remoteShortcuts.dispatch(action)
        }
    }
    Box(
        modifier = modifier.fillMaxSize()
            .onPreviewKeyEvent { e ->
            // The 3-second "Next episode" notice at the end credits: any key stays on the credits.
            if (showNextNotice && !inert && dialog == HudDialog.NONE) {
                if (e.type == KeyEventType.KeyDown) { autoNextDismissed = true; player.cancelAutoNext() }
                return@onPreviewKeyEvent true
            }
            // ---- Direct-tune digit capture (before the existing KeyDown guard) ----
            // Number keys are consumed globally here, HUD visible or not: on a TV remote a digit press
            // during live playback can only mean "tune to this channel", and swallowing both KeyDown and
            // KeyUp keeps a half-typed number from leaking into whatever else is focused underneath.
            // onTuneToNumber is null outside fullscreen live (see OwnTVShell), so nothing else is affected.
            if (onTuneToNumber != null && !inert && dialog == HudDialog.NONE) {
                val digit = keyToDigit(e.key)
                if (digit != null) {
                    if (e.type == KeyEventType.KeyUp) {
                        heldDigitKeys.remove(e.key)
                        return@onPreviewKeyEvent true
                    }
                    if (e.type == KeyEventType.KeyDown) {
                        if (lookupInFlight || !heldDigitKeys.add(e.key)) {
                            return@onPreviewKeyEvent true
                        }
                        val enteredDigits = digitBuffer + digit
                        tuneOsd = TuneOsd.Entry(enteredDigits)
                        tuneOsdTick++
                        if (enteredDigits.length == MAX_DIRECT_TUNE_DIGITS) {
                            digitBuffer = ""
                            submissionRequest = enteredDigits.toIntOrNull()
                            submissionTick++
                        } else {
                            digitBuffer = enteredDigits
                        }
                        return@onPreviewKeyEvent true
                    }
                }
                // Enter/Center/NumpadEnter: submit immediately while digits are pending.
                if (e.type == KeyEventType.KeyDown && !lookupInFlight && digitsActive &&
                    (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter)
                ) {
                    val num = digitBuffer.toIntOrNull()
                    digitBuffer = ""
                    if (num != null) { submissionRequest = num; submissionTick++ }
                    okPress.finish()
                    return@onPreviewKeyEvent true
                }
            }
            // A dedicated TV channel key belongs to the channel player for the whole session. Handle it
            // before configurable browse shortcuts so an OSD button, an engine handoff, or a paging binding
            // cannot temporarily claim it. KeyUp is swallowed too, keeping the complete press inside the HUD.
            if (canZap && (e.key == Key.ChannelUp || e.key == Key.ChannelDown)) {
                if (e.type == KeyEventType.KeyDown) {
                    zap(zapDirection(up = e.key == Key.ChannelUp, remoteOptions))
                }
                return@onPreviewKeyEvent true
            }
            // Configured player shortcuts run inside this original, stable preview handler. Direct
            // tune above has first priority, so number keys keep changing live channels fullscreen.
            if (remoteShortcuts.enabled && !inert && dialog == HudDialog.NONE && !digitsActive) {
                val keyCode = e.nativeKeyEvent.keyCode
                val keyBindings = remoteShortcuts.bindings.filter {
                    it.keyCode == keyCode &&
                        it.action != RemoteShortcutAction.PAGE_TOWARD_FIRST &&
                        it.action != RemoteShortcutAction.PAGE_TOWARD_LAST &&
                        it.action != RemoteShortcutAction.JUMP_TO_FIRST &&
                        it.action != RemoteShortcutAction.JUMP_TO_LAST
                }
                if (keyBindings.isNotEmpty()) {
                    when (e.type) {
                        KeyEventType.KeyDown -> {
                            if (shortcutKeyCode != keyCode) {
                                shortcutKeyCode = keyCode
                                shortcutPressedAt = e.nativeKeyEvent.eventTime
                            }
                            return@onPreviewKeyEvent true
                        }
                        KeyEventType.KeyUp -> if (shortcutKeyCode == keyCode) {
                            val heldLong = e.nativeKeyEvent.eventTime - shortcutPressedAt >= PLAYER_SHORTCUT_LONG_PRESS_MS
                            val binding = if (heldLong) {
                                keyBindings.firstOrNull { it.press == RemoteShortcutPress.LONG }
                                    ?: keyBindings.firstOrNull { it.press == RemoteShortcutPress.SHORT }
                            } else {
                                keyBindings.firstOrNull { it.press == RemoteShortcutPress.SHORT }
                            }
                            shortcutKeyCode = android.view.KeyEvent.KEYCODE_UNKNOWN
                            binding?.let { dispatchPlayerShortcut(it.action) }
                            return@onPreviewKeyEvent true
                        }
                    }
                }
            }
            // Player buttons: OK with the controls hidden. No plan (the default) shows the controls at once.
            if (isPlayerOkKey(e.key) && e.type != KeyEventType.Unknown) {
                val onlyPicture = !controlsVisible && !showNextCard && !showSkipPill && !inert && dialog == HudDialog.NONE && !digitsActive
                val okPlan = if (!onlyPicture || onToastOk != null) null
                    else playerOkPlan(remoteOptions, PlayerOkTargets(channelList = onOpenChannelList != null, guide = isLive, programmeInfo = isLive))
                val ok = okPress.onKey(e.type == KeyEventType.KeyDown, e.nativeKeyEvent.repeatCount, e.nativeKeyEvent.eventTime, okPlan)
                if (ok is PlayerOkResult.Fire) when (ok.outcome) {
                    PlayerOkOutcome.SHOW_CONTROLS -> controlsVisible = true
                    PlayerOkOutcome.CHANNEL_LIST -> onOpenChannelList?.invoke()
                    PlayerOkOutcome.GUIDE -> dispatchPlayerShortcut(RemoteShortcutAction.OPEN_GUIDE)
                    PlayerOkOutcome.PROGRAMME_INFO -> { zapStep = 0; channelFlash++ }
                }
                if (ok != PlayerOkResult.Pass) return@onPreviewKeyEvent true
                // No plan, so the press acts as it goes down. The rest of it must not reach the button that gets the
                // focus next: holding OK to bring up the controls would pause, or open More.
                if (onlyPicture && e.type == KeyEventType.KeyDown) {
                    okPress.finish()
                    if (onToastOk != null) onToastOk() else controlsVisible = true
                    return@onPreviewKeyEvent true
                }
            }
            // ---- Existing key handling (unchanged, but skip for digit KeyUp already consumed above) ----
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when {
                // Channel surfing: media prev/next always zap alongside the dedicated CH keys handled
                // above. D-pad Up/Down zap ONLY on live streams while the HUD is hidden (when it's visible,
                // Up/Down navigate the controls) —
                // this is the only way to change channels on remotes without CH keys (e.g. Fire TV).
                //
                // Direction is channel-number order, not list-position order: "up" (CH+, D-pad Up) is
                // the NEXT channel — further down an ascending list, delta +1 — matching the
                // de facto TV convention (Live Channels, YouTube TV, Pluto TV). CH and D-pad keys move together:
                // Swap channel up/down flips both (see zapDirection), never the media keys. Wrapping is
                // intended: CH-/Down from the first channel lands on the last, and vice versa.
                canZap && e.key == Key.MediaNext -> { zap(1); true }
                canZap && e.key == Key.MediaPrevious -> { zap(-1); true }
                //
                // Player buttons can give D-pad Up/Down another job instead: Down shows the controls and
                // Up opens the recently watched channels (the controls when there is no such list), or
                // nothing at all. The CH keys above zap whatever the choice.
                !controlsVisible && isLive && (e.key == Key.DirectionUp || e.key == Key.DirectionDown) -> {
                    val up = e.key == Key.DirectionUp
                    when (remoteOptions.dpadUpDown) {
                        PlayerDpadUpDownAction.ZAP -> { if (canZap) zap(zapDirection(up, remoteOptions)); canZap }
                        PlayerDpadUpDownAction.CONTROLS_AND_HISTORY -> {
                            if (up && onOpenHistoryList != null) onOpenHistoryList() else controlsVisible = true
                            true
                        }
                        PlayerDpadUpDownAction.DISABLED -> true
                    }
                }
                // Left/Right with the controls hidden: reveal them on the timeline and take the first
                // step, so the jump is seen and holding the key goes on scrubbing the bar itself. Physical
                // keys, like the bars: left is back in time in every locale. A film always does this; a
                // live channel only with its archive and the setting on — otherwise the lists below.
                // Decided in the bottom bar's own order: a channel with an archive draws the live timeline
                // even while rewound (when the engine is playing a file and calls it not live), so that
                // is what the keys scrub; only without one does a film's seek bar apply.
                !controlsVisible && error == null && (e.key == Key.DirectionLeft || e.key == Key.DirectionRight) &&
                    (if (onScrubLive != null) liveLeftRightRewinds else !isLive && hasDuration) -> {
                    val back = e.key == Key.DirectionLeft
                    if (onScrubLive != null) {
                        onScrubLive(if (back) LIVE_SCRUB_STEP_SEC else -LIVE_SCRUB_STEP_SEC)
                    } else {
                        val step = player.seekStepMs.value
                        player.seekBy(if (back) -step else step)
                    }
                    focusSeekOnShow = true
                    controlsVisible = true
                    true
                }
                // The category list lives at logical Start; history lives at logical End.
                onOpenChannelList != null && !controlsVisible &&
                    e.key.horizontalDirection(layoutDirection) == HorizontalDirection.START -> { onOpenChannelList(); true }
                onOpenHistoryList != null && !controlsVisible &&
                    e.key.horizontalDirection(layoutDirection) == HorizontalDirection.END -> { onOpenHistoryList(); true }
                onToastOk != null && !controlsVisible &&
                    (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter) -> { onToastOk(); true }
                controlsVisible -> { wakeTick++; false }
                else -> false
            }
        },
    ) {
        if (!controlsVisible && !showNextCard) {
            Box(
                Modifier.fillMaxSize().focusRequester(catchFocus).focusable()
                    .onKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key != Key.Back) { controlsVisible = true; true } else false },
            )
        }

        // Stream technical info — drawn over everything (and kept up even when the controls auto-hide), so
        // you can read live bitrate/buffer while watching. Turned on and off in the More panel.
        PlayerPanel(showInfo) {
            // Under the recording badge, which has the corner.
            StreamInfoOverlay(player, modifier = Modifier.align(Alignment.TopEnd).padding(top = 110.mpx, end = StageFrame.End))
        }

        // Top-left OSD stack: the channel card (briefly on a zap, or the freshly tuned channel) plus the
        // direct-tune card, which pushes down under it. Drawn outside the controls-visible block so both
        // zapping and digit entry stay visible with the HUD hidden. With the controls up the sheet
        // already names the channel, so only a direct tune — whose card names the channel the stream
        // is still switching to — draws here.
        val tuned = (tuneOsd as? TuneOsd.Tuned)?.info
        Column(
            modifier = Modifier.align(Alignment.TopStart)
                .padding(start = StageFrame.End, top = StageFrame.HeadTop),
            verticalArrangement = Arrangement.spacedBy(20.mpx),
        ) {
            PlayerPanel(isLive && (tuned != null || (showFlash && !controlsVisible)), Modifier) {
                // A fresh tune drives the card from the lookup result, not player metadata: the Stalker and
                // mpv paths publish their metadata after an async resolve, which would show the old channel.
                val named = tuned ?: zapChannel
                if (named != null) {
                    val number = if (LocalShowChannelNumbers.current) named.number else null
                    ChannelOsdCard(
                        title = shownChannelName(named.name),
                        subtitle = number?.let { stringResource(R.string.player_channel_number, it) },
                        logoUrl = named.logoUrl,
                        zapStep = if (tuned == null && named != zapFrom) zapStep else 0, guide = zapGuide,
                    )
                } else {
                    ChannelCard(player, guide = zapGuide)
                }
            }
            // On success the channel takes the number's place immediately.
            if (tuned == null) {
                val osd = tuneOsd
                PlayerPanel(osd != null, Modifier) {
                    when (osd) {
                        is TuneOsd.Entry -> ChannelNumberCard(osd.digits)
                        is TuneOsd.Message -> ChannelNumberCard(osd.digits, error = osd.text)
                        is TuneOsd.Tuned, null -> Unit
                    }
                }
            }
        }

        // The REC badge, and it is deliberately OUTSIDE `if (controlsVisible)`.
        //
        // The shell hides the status pill during fullscreen playback, so without this a recording
        // running behind the picture would be completely invisible — which is the one thing that
        // must not happen. It is drawn whenever anything is recording, HUD up or down, and it is not
        // focusable and not interactive: stopping a recording is the Recordings screen's job, and a
        // stop button one stray D-pad press from the middle of a programme is not a kindness.
        RecordingBadge(modifier = Modifier.align(Alignment.TopEnd))

        // A channel, live or replaying its archive: the sheet names it beside the programme.
        val isChannel = isLive || zapChannel != null
        val failure = error
        PlayerPanel(controlsVisible) {
            if (failure != null) {
                PlaybackErrorSheet(
                    player = player, isChannel = isChannel, error = failure, info = errorInfo, currentError = { player.error.value },
                    retryFocus = retryFocus, sourcesFocus = sourcesFocus, onRetry = onRetry, onClose = onBack,
                    onSources = sources?.takeIf { it.onErrorPage }?.let { { openedFromMore = false; backToSources = true; dialog = HudDialog.SOURCES } },
                )
            } else {
                val calls = HudCalls(
                    open = { openedFromMore = false; dialog = it },
                    favourite = onToggleFavorite,
                    goLive = goLive?.let { live -> { if ((timeshiftOffset() ?: 0) > 1) live.leaveRewind() else live.jump() } },
                    // The guide knows when the programme on air began; without an answer the list of moments opens.
                    fromStart = if (onJumpBack != null && jumpBackProgrammeStart != null) {
                        {
                            openedFromMore = false
                            hudScope.launch {
                                val start = jumpBackProgrammeStart()
                                if (start != null) onJumpBack(start.offsetSec(System.currentTimeMillis())) else dialog = HudDialog.JUMP_BACK
                            }
                        }
                    } else null,
                    channels = onOpenChannelList,
                    rewindLive = onRewindLive, forwardLive = onForwardLive,
                    catchUp = onOpenArchive,
                    previousChannel = onPreviousChannel,
                    otherChannels = onOtherChannels,
                    hasSources = sources?.inTools == true,
                    engine = toggleCompat ?: toggleVod,
                    pip = onPip, audioOnly = onAudioMode, multiview = onMultiview, record = onRecordThis,
                    info = { showInfo = !showInfo },
                    report = {
                        // Read at the press. The readout itself is gathered on the player's own thread, so it is
                        // written from a coroutine while the message answers the press at once.
                        val meta = player.currentMeta.value
                        val at = tv.own.owntv.ui.components.formatTimestamp(reportResources, position.value)
                        val total = duration.value.takeIf { it > 0 }?.let { tv.own.owntv.ui.components.formatTimestamp(reportResources, it) }
                        hudScope.launch {
                            val snapshot = buildString {
                                appendLine(player.streamInfo().joinToString("\n") { (k, v) -> "  $k: $v" })
                                appendLine("  position: $at${total?.let { " / $it" }.orEmpty()}")
                            }
                            PlaybackErrorLog.report(context = reportContext, engine = engineChip ?: "?", live = isLive, title = meta.title, snapshot = snapshot)
                        }
                        engineMsg = reportSavedMessage
                        engineFlash++
                    },
                )
                // Only whether it is rewound; the counting offset is read by the timeline.
                val timeshifting by remember(timeshiftOffsetSec) { derivedStateOf { timeshiftOffsetSec?.invoke() != null } }
                val buttons = hudButtons(
                    player, calls,
                    HudShown(
                        favorite = favorite, isLive = isLive, timeshifting = timeshifting,
                        otherChannelsCount = otherChannelsCount, onExo = if (onToggleCompatMode != null) compatMode != true else vodOnExo == true,
                        recording = recordingThis, infoOn = showInfo,
                    ),
                )
                val layout = rememberHudLayout(buttons, measurer)
                val guide = if (isChannel) rememberWatchedGuide() else null
                val positionMs = remember(position) { { position.value } }
                val durationMs = remember(duration) { { duration.value } }
                val watchingMs = remember(watchingWallMs) { { watchingWallMs?.invoke() } }
                val chips = remember(engineChip, streamChips, videoRes) {
                    listOfNotNull(engineChip) + streamChips.ifEmpty { listOfNotNull(videoRes) }
                }
                val timeline = remember(positionMs, durationMs, timeshiftOffset, zapChannel, goLive, onScrubLive, liveProgrammes, liveGaps) {
                    HudTimeline(
                        positionMs = positionMs, durationMs = durationMs, offsetSec = timeshiftOffset, channel = zapChannel, goLive = goLive,
                        onScrubLive = onScrubLive, programmes = liveProgrammes, gaps = liveGaps,
                    )
                }
                HudSheet(
                    player = player, isChannel = isChannel, isLive = isLive,
                    playingCleanly = isPlaying && !buffering && stalledSinceMs == null,
                    chips = chips,
                    guide = guide,
                    timeline = timeline,
                    watchingMs = watchingMs,
                    buttons = buttons, layout = layout, focus = hudFocus,
                    ownsFocus = !inert && dialog == HudDialog.NONE && !showNextCard,
                    skipFocus = if (showSkipPill) skipFocus else null,
                    onMore = openMore, matchLine = matchLine,
                )
                if (dialog == HudDialog.MORE) {
                    val programme = programmeOnScreen(guide, liveProgrammes, System.currentTimeMillis(), 0).takeIf { !timeshifting }
                    HudMoreDialog(
                        programme = programme,
                        items = layout.split.more.mapNotNull { buttons[it] },
                        first = lastInMore,
                        onPick = { button ->
                            lastInMore = button.action
                            if (!button.staysOpen) dialog = HudDialog.NONE
                            button.onClick()
                            openedFromMore = true
                        },
                        onHold = { button -> lastInMore = button.action; button.onHold?.invoke(); openedFromMore = true },
                        onDismiss = closeDialog,
                    )
                }
            }
        }

        // Next-episode countdown card (VOD queue only) — surfaces the automatic advance with Play now /
        // Cancel. Shown independently of the main controls so it appears even after they auto-hide.
        val promptPosition = Modifier.align(Alignment.BottomEnd).padding(end = StageFrame.End, bottom = ABOVE_SHEET)
        // A replacement owns this corner immediately. Fade out only when the corner clears.
        if (!showNextNotice && !showSkipPill) {
            PlayerPanel(showNextCard, promptPosition) {
                NextEpisodeCard(
                    seconds = { ((msToAdvance() + 999L) / 1000L).toInt().coerceIn(0, 30) },
                    title = nextUpTitle ?: "",
                    playFocus = nextFocus,
                    onPlayNow = { autoNextDismissed = true; player.next() },
                    onCancel = { autoNextDismissed = true; player.cancelAutoNext() },
                    atCredits = upNextState.value.coreAdvances,
                )
            }
        }
        if (!showNextCard && !showSkipPill) {
            PlayerPanel(showNextNotice, promptPosition) {
                NextEpisodeNotice(title = nextUpTitle ?: "")
            }
        }
        if (!showNextCard && !showNextNotice) {
            PlayerPanel(showSkipPill, promptPosition) {
                activeSkip?.let { a ->
                    SkipPill(
                        action = a.action,
                        focus = skipFocus,
                        onSkip = { skip.skip() },
                        // With the controls hidden the button holds focus; any key but OK and Back still
                        // brings the controls up, as it would without the button.
                        modifier = Modifier
                            .onKeyEvent { e ->
                                if (!controlsVisible && e.type == KeyEventType.KeyDown && e.key != Key.Back && !isPlayerOkKey(e.key)) {
                                    controlsVisible = true
                                    true
                                } else false
                            },
                    )
                }
            }
        }

        // A short message: the engine switch, a part skipped by itself, a saved report.
        PlayerPanel(
            engineMsg != null,
            Modifier.align(Alignment.BottomCenter).padding(bottom = if (controlsVisible) ABOVE_SHEET else StageFrame.HintBottom),
        ) {
            engineMsg?.let { HudNote(it) }
        }

        // A provider wait looks like loading, because that is what it is: the channel is queued behind
        // the panel's own countdown and the engine re-asks by itself. The line under the spinner says
        // why nothing is happening yet, so nobody reaches for Retry (or thinks the channel is dead).
        if (error == null && buffering) LoadingPanel(providerBackOff, stalledSinceMs, Modifier.align(Alignment.Center))
    }

    when (dialog) {
        // Track lists are SNAPSHOT once when the dialog opens (re-polled only while still empty —
        // heavy HDR/DTS streams report their tracks late). Reading player.xxxTracks() directly in
        // composition handed the dialog a fresh list on every HUD recomposition, endlessly rebuilding
        // the rows and losing/yanking D-pad focus.
        //
        // The re-poll is BOUNDED: a stream that genuinely has no such track (most radio channels have
        // no subtitles) would otherwise wake the CPU every 300 ms for as long as the menu stays open.
        // Tracks that arrive later than TRACK_POLL_TRIES × 300 ms have never been observed.
        HudDialog.AUDIO -> {
            var audioTracks by remember { mutableStateOf(player.audioTracks()) }
            LaunchedEffect(Unit) {
                repeat(TRACK_POLL_TRIES) {
                    if (audioTracks.isNotEmpty()) return@LaunchedEffect
                    delay(TRACK_POLL_MS)
                    audioTracks = player.audioTracks()
                }
            }
            TrackDialog(
                stringResource(R.string.player_audio_track), audioTracks,
                onSelect = { player.selectAudio(it.mpvId); closeDialog() }, onOff = null,
                onDismiss = leaveDialog,
                // A/V-sync nudge wherever the engine can actually shift audio: mpv, VOD *and* live (a live
                // stream can arrive with the provider's own drift baked in), on mpv and ExoPlayer alike.
                audioDelayMs = audioDelayMs,
                audioDelayTunneled = tunneled,
                onAdjustAudioDelay = if (!tunneled && player.audioDelayAvailable()) ({ d -> player.adjustAudioDelay(d) }) else null,
                audioDelayRemembered = audioDelayRemembered,
                onToggleRememberAudioDelay = if (!tunneled && player.audioDelayAvailable()) ({ player.toggleRememberAudioDelay() }) else null,
            )
        }
        HudDialog.SUBS -> {
            var subTracks by remember { mutableStateOf(player.textTracks()) }
            LaunchedEffect(Unit) {
                repeat(TRACK_POLL_TRIES) {
                    if (subTracks.isNotEmpty()) return@LaunchedEffect
                    delay(TRACK_POLL_MS)
                    subTracks = player.textTracks()
                }
            }
            val subDelay by player.subDelayMs.collectAsStateWithLifecycle()
            TrackDialog(
                stringResource(R.string.player_subtitles), subTracks,
                onSelect = { player.selectSubtitle(it.mpvId); closeDialog() },
                onOff = { player.disableSubtitles(); closeDialog() },
                onDismiss = leaveDialog,
                onSearchSubtitles = onSearchSubtitles?.let { open -> { dialog = HudDialog.NONE; open() } },
                onSelectLocalSubtitle = onSelectLocalSubtitle?.let { open -> { dialog = HudDialog.NONE; open() } },
                onFindSubtitleInFolder = onFindSubtitleInFolder?.let { open -> { dialog = HudDialog.NONE; open() } },
                // Subtitle timing: only when adjustment applies to the ACTIVE subtitle on the
                // current engine (any mpv text sub; external side-loads on ExoPlayer).
                subDelayMs = subDelay,
                onAdjustSubDelay = if (player.subtitleTimingAvailable()) player::adjustSubtitleDelay else null,
                onResetSubDelay = player::resetSubtitleDelay,
            )
        }
        HudDialog.SPEED -> SpeedDialog(current = speed, onSelect = { player.setSpeed(it); closeDialog() }, onDismiss = leaveDialog)
        HudDialog.ZOOM -> ZoomDialog(current = zoomMode, onSelect = { player.setZoomModeByUser(it); closeDialog() }, onDismiss = leaveDialog)
        HudDialog.QUALITY -> {
            // Snapshot as it opens, like the track lists above: a live list would rebuild the rows.
            val heights = remember { player.videoQualities.value }
            val pick by player.videoQualityPick.collectAsStateWithLifecycle()
            QualityDialog(heights, pick, onSelect = { player.selectVideoQuality(it); closeDialog() }, onDismiss = leaveDialog)
        }
        HudDialog.VOLUME -> VolumeDialog(player, onDismiss = leaveDialog, onDone = closeDialog)
        HudDialog.SOURCES -> sources?.let { s ->
            SourcesDialog(s, onDismiss = leaveDialog, onDone = closeDialog)
        } ?: run { dialog = HudDialog.NONE }
        HudDialog.SLEEP_TIMER -> SleepTimerDialog(
            timer = org.koin.compose.koinInject(),
            programmeEndMs = remember { sleepProgrammeEndMs?.invoke() },
            onDismiss = leaveDialog,
            onDone = closeDialog,
        )
        // "Go back to…". The options are read here, as the list opens, so the clock times shown are
        // relative to the moment the user asked rather than to when the HUD was first composed.
        HudDialog.JUMP_BACK -> {
            val options = remember { jumpBackOptions?.invoke().orEmpty() }
            val windowSec = remember { jumpBackWindowSec?.invoke() ?: 0 }
            // The list waits for the guide's answer (bounded in core), so the first focus lands on the
            // "Start of …" row when there is one instead of moving there after the user has started to scroll.
            val programmeStart by produceState<Lookup?>(null) {
                value = Lookup(jumpBackProgrammeStart?.invoke())
            }
            val start = programmeStart?.start
            when {
                programmeStart == null -> Unit // still waiting for the guide
                options.isEmpty() && start == null -> dialog = HudDialog.NONE
                else -> tv.own.owntv.features.live.CatchupJumpDialog(
                    title = stringResource(R.string.content_catchup_jump),
                    offsetsSec = options,
                    windowSec = windowSec,
                    programmeStart = start,
                    onPick = { dialog = HudDialog.NONE; onJumpBack?.invoke(it) },
                    onDismiss = leaveDialog,
                )
            }
        }
        // Drawn beside the sheet, which holds its rows.
        HudDialog.MORE, HudDialog.NONE -> Unit
    }
}

/** Playing failed: what went wrong, the technical detail, and what to do about it. */
@Composable
private fun BoxScope.PlaybackErrorSheet(
    player: PlaybackEngine,
    isChannel: Boolean,
    error: PlaybackFailure,
    info: ErrorInfo?,
    currentError: () -> PlaybackFailure?,
    retryFocus: FocusRequester,
    sourcesFocus: FocusRequester,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    onSources: (() -> Unit)?,
) {
    // While a recording is what took the picture away, Retry alone cannot work: the provider's only stream is
    // busy, so trying again just fails again. The default protects the recording, because a live programme is
    // gone forever and a rewatch is not. The first button says what it costs: nobody should stop a recording
    // without being told.
    val recordingConflict = rememberRecordingConflict(error)
    val onScreen = remember { mutableStateOf(true) }
    DisposableEffect(Unit) { onDispose { onScreen.value = false } }
    HudErrorSheet(
        player = player, isChannel = isChannel, title = stringResource(R.string.player_playback_error),
        lines = listOfNotNull(
            error.displayText(), info?.reason?.displayText(),
            recordingConflict?.let { stringResource(R.string.player_recording_conflict) },
        ).distinct(),
        details = listOfNotNull(info?.spec?.displayText(), info?.raw?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.player_raw_error, it) }),
    ) {
        if (recordingConflict != null) {
            StageButton(
                stringResource(R.string.player_keep_watching_stop_recording),
                onClick = {
                    val failed = error
                    // Not when the player was closed, or shows something else, before the recording let go.
                    recordingConflict.stopAndRetry { if (onScreen.value && currentError() == failed) onRetry() }
                },
                modifier = Modifier.focusRequester(retryFocus), icon = OwnTVIcon.PLAY, height = 72.mpx,
            )
        } else {
            StageButton(stringResource(R.string.common_retry), onClick = onRetry, modifier = Modifier.focusRequester(retryFocus), icon = OwnTVIcon.REFRESH, height = 72.mpx)
        }
        onSources?.let {
            StageButton(stringResource(R.string.player_choose_source), onClick = it, modifier = Modifier.focusRequester(sourcesFocus), icon = OwnTVIcon.PLAYLIST, height = 72.mpx)
        }
        StageButton(stringResource(R.string.settings_close), onClick = onClose, icon = OwnTVIcon.CLOSE, height = 72.mpx)
    }
}

/** The loading ring, and why it is still there when the provider asked to wait or the connection is being made again. */
@Composable
private fun LoadingPanel(providerBackOff: ProviderBackOff?, stalledSinceMs: Long?, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(26.mpx)) {
        OwnTVSpinner(sizeDp = 56)
        val reconnecting by produceState(false, stalledSinceMs) {
            value = false
            val since = stalledSinceMs ?: return@produceState
            delay(RECONNECT_NOTICE_AFTER_MS - (android.os.SystemClock.elapsedRealtime() - since))
            value = true
        }
        when {
            providerBackOff != null -> HudNote(
                stringResource(
                    R.string.player_provider_retry_after,
                    providerBackOff.httpCode,
                    providerBackOff.message ?: stringResource(R.string.player_provider_busy),
                    providerBackOff.secondsLeft,
                ),
            )
            reconnecting -> HudNote(stringResource(R.string.player_reconnecting))
        }
    }
}
