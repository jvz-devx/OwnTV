package tv.own.owntv.player

import tv.own.owntv.ui.theme.LocalStagePalette
import androidx.activity.compose.BackHandler
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import androidx.tv.material3.Text
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import tv.own.owntv.ui.stage.LocalHeadLineTaken
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.stageGlass
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText
import tv.own.owntv.R
import org.koin.compose.koinInject
import tv.own.owntv.core.files.AudioTags
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.ui.components.DANCE_STEP_MS
import tv.own.owntv.ui.components.MARK_STEP_MS
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.rememberSteppedMillis
import tv.own.owntv.ui.components.swing
import tv.own.owntv.ui.theme.animationsOn

/** How much of the header line the bar may take while it does not have the focus. */
enum class AudioBarRoom {
    /** Home has no header: the title with "Now playing", and music as a card. */
    FREE,

    /** Files is where music is played from, so that stays a card there. Anything else is small. */
    MUSIC,

    /** The page has its own tools on the line, which stop before the bar. */
    SMALL,
}

/**
 * The wide "now-playing" bar shown in the top bar (left of the weather chip) while [PlayerMode.AUDIO]
 * is active. Video is stopped; only audio plays.
 *
 * **Two-stage focus:**
 *  1. **Collapsed** — no D-pad focus: equaliser cover + title + a static play/pause glyph.
 *  2. **Stage 1 — pill focused:** focus lands on the WHOLE bar as one target (highlighted, expanded to
 *     show the full row). The inner buttons are NOT individually navigable yet.
 *  3. **Stage 2 — activated:** press OK on the focused pill → focus moves inside and is **trapped**
 *     there: D-pad left/right only step between the buttons (never escaping the bar), OK runs the
 *     focused button, and **Back** is the only way out — it returns to Stage 1.
 *
 * The trap is enforced manually with [onPreviewKeyEvent] because Compose's default 2D focus search
 * would let left/right leak out to the neighbouring top-bar chips.
 *
 * The equaliser animates only while playing and freezes flat when paused, on every state. prev/next are
 * context-wired by the shell (channel zap / episode queue / disabled for a standalone movie).
 */
@Composable
fun AudioNowPlayingBar(
    player: PlaybackEngine,
    /** The mpv player behind [player], which reads tags and cover art; null while ExoPlayer plays. */
    tagSource: OwnTVPlayer?,
    isLive: Boolean,
    canPrev: Boolean,
    canNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onExpand: () -> Unit,
    onClose: () -> Unit,
    focusable: Boolean,
    modifier: Modifier = Modifier,
    room: AudioBarRoom = AudioBarRoom.FREE,
    /** Focus target for "enter the audio session" from the sidebar's Now Playing item. Lands on stage 1. */
    entryFocusRequester: FocusRequester? = null,
    /** The favourite state of whatever is playing — the same channel/movie/series the fullscreen HUD toggles. */
    favorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
) {
    val accent = stageAccent
    val layoutDirection = LocalLayoutDirection.current
    val isPlaying by player.isPlaying.collectAsStateWithLifecycle()
    val meta by player.currentMeta.collectAsStateWithLifecycle()
    val volume by player.volume.collectAsStateWithLifecycle()
    val audioFile = meta.localFile?.takeIf { meta.kind == MediaKind.AUDIO }
    val track = meta.jellyfinTrack
    val localAudio = audioFile != null || track != null
    val http = koinInject<okhttp3.OkHttpClient>()
    val onlineCovers by koinInject<SettingsRepository>().onlineCovers.collectAsStateWithLifecycle(null)
    val details by produceState<AudioTags?>(null, audioFile, track) {
        value = tagSource?.audioTags(meta)
    }
    val artwork by produceState<Bitmap?>(null, audioFile, track, details, onlineCovers) {
        value = null
        value = tagSource?.audioArtwork(meta, details, onlineCovers == true, http)
    }
    val palette = LocalStagePalette.current
    val muted = volume <= 0
    // Held as State and read only by the time label and the hairline's draw lambda, so the
    // once-a-second tick does not recompose the whole bar.
    val positionState = player.position.collectAsStateWithLifecycle()
    val duration by player.duration.collectAsStateWithLifecycle()
    val seekStep by player.seekStepMs.collectAsStateWithLifecycle()

    var hasFocus by remember { mutableStateOf(false) } // any part of the bar holds focus (stage 1 or 2)
    var active by remember { mutableStateOf(false) }    // stage 2 — inner buttons live and trapped
    var pendingReturn by remember { mutableStateOf(false) } // Back pressed → hand focus back to the pill

    val pillFocus = remember { FocusRequester() }

    // Button slots, fixed order: 0=back 1=play 2=forward 3=favourite 4=volume 5=fullscreen 6=close.
    // Slots 0 and 2 are prev/next channel on a live stream and seek on a recording — same place, same
    // shape, different verb, because seeking a live stream means nothing. Both are only focusable when
    // there is somewhere to go; favourite only when the shell knows what to favourite.
    val slotCount = 7
    val requesters = remember { List(slotCount) { FocusRequester() } }
    val seekable = !isLive && duration > 0L
    val skipsTracks = isLive || localAudio
    val canBack = if (skipsTracks) canPrev else seekable
    val canForward = if (skipsTracks) canNext else seekable
    val enabled = booleanArrayOf(canBack, true, canForward, !localAudio && onToggleFavorite != null, true, true, true)
    val navSlots = (0 until slotCount).filter { enabled[it] }
    var focusedSlot by remember { mutableIntStateOf(1) } // play by default

    val playRequested = rememberPlayRequested(player)
    // The buttons are pictures only, so the second line says what the focused one does.
    val names = listOf(
        stringResource(if (skipsTracks) R.string.settings_remote_button_previous else R.string.settings_remote_button_rewind),
        stringResource(if (playRequested) R.string.content_downloads_pause else R.string.content_play),
        stringResource(if (skipsTracks) R.string.settings_remote_button_next else R.string.settings_remote_button_fast_forward),
        stringResource(if (favorite) R.string.content_epg_remove_favourite else R.string.content_epg_add_favourite),
        stringResource(if (muted) R.string.player_unmute else R.string.player_mute),
        stringResource(R.string.player_pip_expand),
        stringResource(R.string.content_close),
    )

    val isCard = localAudio && room != AudioBarRoom.SMALL
    val expanded = isCard || (hasFocus || active) && focusable
    // The header of the page stops before the bar at rest. The card in focus lies over it for as long as it has the focus,
    // as a menu does, so nothing on the page moves for that.
    val taken = LocalHeadLineTaken.current
    if (!isCard && room != AudioBarRoom.FREE) DisposableEffect(taken) { onDispose { taken.sound = 0 } }
    val hasTime = !isLive && duration > 0L

    fun moveFocus(dir: Int) {
        val pos = navSlots.indexOf(focusedSlot)
        val next = pos + dir
        if (pos >= 0 && next in navSlots.indices) {
            val slot = navSlots[next]
            focusedSlot = slot
            runCatching { requesters[slot].requestFocus() }
        }
        // out of range → do nothing: focus stays inside (trapped).
    }

    // Enter/exit stage 2: drop focus onto the play button (trapped), or hand it back to the whole pill.
    LaunchedEffect(active) {
        if (active) {
            focusedSlot = if (1 in navSlots) 1 else navSlots.first()
            runCatching { requesters[focusedSlot].requestFocus() }
        } else if (pendingReturn) {
            pendingReturn = false
            runCatching { pillFocus.requestFocus() }
        }
    }
    // Losing focusability (bar dismissed / mode left) collapses back to a single target.
    LaunchedEffect(focusable) { if (!focusable) { active = false; pendingReturn = false } }
    // Back while activated → return to the whole-pill focus (stage 1). This is the ONLY exit from stage 2.
    if (active) BackHandler { pendingReturn = true; active = false }

    Box(
        modifier = modifier
            // Just track focus. We never reset `active` here: while activated the trap below keeps focus
            // inside, so the only "focus lost" events are the transient drops during the stage-1↔2
            // hand-off — resetting on those is exactly what used to collapse the bar on OK. Real exits go
            // through Back (→ stage 1) or losing [focusable] (→ collapsed), handled explicitly below.
            .onFocusChanged { hasFocus = it.hasFocus }
            // Trap the D-pad while activated: left/right only step between buttons, up/down are swallowed,
            // and OK falls through so the focused button's own click handler runs it.
            .onPreviewKeyEvent { ev ->
                if (!active || ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key.horizontalDirection(layoutDirection)) {
                    HorizontalDirection.START -> { moveFocus(-1); true }
                    HorizontalDirection.END -> { moveFocus(1); true }
                    null -> when (ev.key) {
                        Key.DirectionUp, Key.DirectionDown -> true // swallow: never escape vertically
                        else -> false
                    }
                }
            }
            .focusGroup(),
    ) {
        if (!expanded) {
            // Rest: a small solid bar with the equaliser, "Now playing" and the title. Beside a header without the words:
            // the bars that dance say it too.
            val free = room == AudioBarRoom.FREE
            Row(
                Modifier.onSizeChanged { taken.sound = if (free) 0 else it.width }.height(56.mpx).widthIn(max = if (free) 560.mpx else 300.mpx).stageGlass(StageRadii.Pill, overContent = true).padding(horizontal = 18.mpx),
                horizontalArrangement = Arrangement.spacedBy(12.mpx),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Equalizer(playing = isPlaying, color = accent.accent, modifier = Modifier.size(24.mpx, 20.mpx))
                if (free) Text(stringResource(R.string.shell_now_playing), style = stageText(22, 600), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(meta.shownTitle(isLive).orEmpty(), style = stageText(24, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            // Focused: the whole card is one target, filled like every other focused thing, and its content
            // turns with it. OK moves the focus into the buttons, and then only the button is filled.
            val whole = hasFocus && !active
            val r = StageRadii.Menu
            CompositionLocalProvider(LocalStagePalette provides if (whole) palette.onFocus else palette) {
                val inner = stageAccent
                Row(
                    Modifier
                        .height(96.mpx)
                        .then(if (whole) Modifier.background(accent.focus, RoundedCornerShape(r)) else Modifier.stageGlass(r, overContent = true))
                        .padding(horizontal = 16.mpx),
                    horizontalArrangement = Arrangement.spacedBy(16.mpx),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // The art tile: the cover, the station logo on its plate, or the equaliser. It is never empty.
                    val logo = meta.logoUrl
                    Box(
                        Modifier.size(64.mpx).clip(RoundedCornerShape(StageRadii.Plate))
                            .background(if (logo.isNullOrBlank()) StageColors.Line else Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        val cover = artwork
                        if (cover != null && localAudio) {
                            Image(cover.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        } else if (!logo.isNullOrBlank()) {
                            AsyncImage(model = logo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(6.mpx))
                        } else {
                            Equalizer(playing = isPlaying, color = inner.accent, modifier = Modifier.size(28.mpx, 24.mpx))
                        }
                    }
                    Column(Modifier.width(300.mpx)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.mpx)) {
                            Text(
                                details?.title ?: meta.shownTitle(isLive).orEmpty(), style = stageText(26, 700),
                                color = StageColors.Text,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false).then(
                                    if (hasFocus) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier,
                                ),
                            )
                            if (localAudio) Equalizer(isPlaying, inner.accent, Modifier.size(20.mpx, 16.mpx))
                        }
                        Spacer(Modifier.height(3.mpx))
                        // The station line: what is playing, then LIVE; or how far through a recording you are.
                        // The dot between them is drawn, not typed, so it needs no separator string.
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.mpx)) {
                            if (active) {
                                Text(names[focusedSlot], style = stageText(22, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            } else if (isLive) {
                                meta.localizedSubtitle()?.let { station ->
                                    Text(station, style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                    StationDot(StageColors.Muted)
                                }
                                LiveRow()
                            } else if (hasTime) {
                                if (localAudio) details?.artist?.let { artist ->
                                    Text(artist, style = stageText(22, 500), color = StageColors.Muted,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                    StationDot(StageColors.Muted)
                                }
                                TimeLabel({ positionState.value }, duration)
                            }
                        }
                        if (localAudio && hasTime) {
                            val trackColor = StageColors.Ink.copy(alpha = 0.16f)
                            Canvas(Modifier.padding(top = 5.mpx).fillMaxWidth().height(5.mpx)) {
                                val fraction = (positionState.value.toFloat() / duration).coerceIn(0f, 1f)
                                val corners = CornerRadius(size.height / 2)
                                drawRoundRect(trackColor, cornerRadius = corners)
                                drawRoundRect(inner.accent, size = Size(size.width * fraction, size.height), cornerRadius = corners)
                            }
                        }
                    }
                    Row(
                        Modifier.padding(start = 10.mpx),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.mpx),
                    ) {
                        AudioBtn(0, if (skipsTracks) OwnTVIcon.SKIP_PREVIOUS else OwnTVIcon.SEEK_BACK, names[0], active && enabled[0], enabled[0], requesters, { focusedSlot = it }) {
                            if (skipsTracks) onPrev() else player.seekBy(-seekStep)
                        }
                        AudioBtn(1, if (playRequested) OwnTVIcon.PAUSE else OwnTVIcon.PLAY, names[1], active, true, requesters, { focusedSlot = it }, onClick = player::togglePlayPause)
                        AudioBtn(2, if (skipsTracks) OwnTVIcon.SKIP_NEXT else OwnTVIcon.SEEK_FORWARD, names[2], active && enabled[2], enabled[2], requesters, { focusedSlot = it }) {
                            if (skipsTracks) onNext() else player.seekBy(seekStep)
                        }
                        if (!localAudio) AudioBtn(3, OwnTVIcon.FAVORITE, names[3], active && enabled[3], enabled[3], requesters, { focusedSlot = it }, favorite = favorite) {
                            onToggleFavorite?.invoke()
                        }
                        AudioBtn(4, if (muted) OwnTVIcon.VOLUME_MUTE else OwnTVIcon.VOLUME_HIGH, names[4], active, true, requesters, { focusedSlot = it }, onClick = player::toggleMute)
                        AudioBtn(5, OwnTVIcon.EXPAND, names[5], active, true, requesters, { focusedSlot = it }, onClick = onExpand)
                        // Close ends audio only playback altogether. Back only leaves the buttons: the two used to
                        // be the same key, so there was no way to end a session here.
                        AudioBtn(6, OwnTVIcon.CLOSE, names[6], active, true, requesters, { focusedSlot = it }, onClick = onClose)
                    }
                }
                // The progress line along the card's bottom edge (recordings only), inset 22.
                if (hasTime && !localAudio) {
                    val lineColor = inner.accent
                    val track = StageColors.Ink.copy(alpha = 0.16f)
                    Box(
                        Modifier.matchParentSize().drawBehind {
                            val inset = 22.mpx.toPx()
                            val h = 5.mpx.toPx()
                            val w = size.width - 2 * inset
                            val frac = (positionState.value.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                            val top = size.height - h
                            val corner = CornerRadius(2.mpx.toPx())
                            drawRoundRect(track, Offset(inset, top), Size(w, h), corner)
                            val x = if (layoutDirection == LayoutDirection.Rtl) inset + w * (1 - frac) else inset
                            drawRoundRect(lineColor, Offset(x, top), Size(w * frac, h), corner)
                        },
                    )
                }
            }
        }

        // --- Stage 1 focus catcher: the whole bar as one target. Focusable only until activated; once
        // activated it steps aside so the trapped buttons own focus. OK enters stage 2. ---
        Box(
            Modifier
                .matchParentSize()
                .focusRequester(pillFocus)
                .then(entryFocusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
                .focusProperties { canFocus = focusable && !active }
                .clickable(remember { MutableInteractionSource() }, null) { active = true },
        )
    }
}

/** The elapsed/total label, its own scope so only it recomposes as the position ticks. */
@Composable
private fun TimeLabel(position: () -> Long, duration: Long) {
    Text(
        stringResource(R.string.player_time_progress, fmtTime(position()), fmtTime(duration)),
        style = stageText(22, 500).copy(fontFeatureSettings = "tnum"),
        color = StageColors.Muted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** The separator in the station line, drawn rather than typed so it needs no string in 24 languages. */
@Composable
private fun StationDot(color: Color) {
    Box(Modifier.size(5.mpx).clip(CircleShape).background(color))
}

/** A red dot and the word Live. */
@Composable
private fun LiveRow() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.mpx)) {
        // Animations Off: a steady dot. The pulse is not run at all.
        val elapsed = if (animationsOn) rememberSteppedMillis(MARK_STEP_MS) else null
        Box(
            Modifier.size(10.mpx)
                .graphicsLayer { alpha = elapsed?.let { lerp(0.35f, 1f, swing(it.longValue, 700)) } ?: 1f }
                .clip(CircleShape).background(LiveRed),
        )
        Text(stringResource(R.string.player_live), style = stageText(22, 700), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Bars that dance while [playing] and freeze flat when paused. Also stands in
 * for the missing picture on the sidebar's Now Playing item while Audio Mode is running.
 */
@Composable
internal fun Equalizer(playing: Boolean, color: Color, modifier: Modifier) {
    // Paused, or Animations Off: flat bars and nothing running at all.
    if (playing && animationsOn) DancingEqualizer(color, modifier) else EqualizerBars(color, modifier) { 0.18f }
}

@Composable
private fun DancingEqualizer(color: Color, modifier: Modifier) {
    val elapsed = rememberSteppedMillis(DANCE_STEP_MS)
    EqualizerBars(color, modifier) { bar -> lerp(0.25f, 1f, swing(elapsed.longValue, 420 + bar * 90)) }
}

private const val EQ_BARS = 5

@Composable
private fun EqualizerBars(color: Color, modifier: Modifier, heightOf: (Int) -> Float) {
    val bars = EQ_BARS
    Canvas(modifier) {
        val gap = size.width * 0.12f
        val barW = (size.width - gap * (bars - 1)) / bars
        for (i in 0 until bars) {
            val h = heightOf(i)
            val bh = size.height * h
            drawRoundRect(
                color = color,
                topLeft = Offset(i * (barW + gap), size.height - bh),
                size = Size(barW, bh),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}

/**
 * One square button. It only takes the focus once the bar is activated, so the first OK is always the bar's.
 */
@Composable
private fun AudioBtn(
    slot: Int,
    icon: OwnTVIcon,
    description: String,
    focusable: Boolean,
    enabled: Boolean,
    requesters: List<FocusRequester>,
    onFocused: (Int) -> Unit,
    /** The favourite heart: coral and solid while the item is a favourite. */
    favorite: Boolean = false,
    onClick: () -> Unit,
) {
    StageSurface(
        onClick = { if (enabled) onClick() },
        radius = StageRadii.Pill,
        modifier = Modifier
            .size(60.mpx)
            .alpha(if (enabled) 1f else 0.35f)
            .semantics { contentDescription = description }
            .focusRequester(requesters[slot])
            .onFocusChanged { if (it.isFocused) onFocused(slot) }
            .focusProperties { canFocus = focusable && enabled },
        contentAlignment = Alignment.Center,
    ) {
        OwnTVIcon(
            icon,
            tint = if (favorite) StageColors.Favorite else StageColors.Text,
            filled = favorite || icon == OwnTVIcon.PLAY,
            modifier = Modifier.size(30.mpx),
        )
    }
}

@Composable
private fun fmtTime(ms: Long): String = tv.own.owntv.ui.components.formatTimestamp(ms)
