package tv.own.owntv.features.multiview

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.live.displayText
import tv.own.owntv.player.ExoPreviewSurface
import tv.own.owntv.player.PlaybackFailure
import tv.own.owntv.player.describe
import tv.own.owntv.player.LivePreviewEngine
import tv.own.owntv.player.MultiviewGrid
import tv.own.owntv.player.shownChannelName
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/**
 * The Multiview grid: up to four live channels at once, grown from the one already playing.
 *
 * Tile 1 arrives filled — it is the channel the user pressed the button on — and the rest say
 * "+ Add channel" until they are given one. Nothing here decides whether a tile *may* tune; that is
 * [MultiviewGrid] asking core's connection budget, and a refused tile draws the sentence it got
 * back rather than a spinner (the grid never comes down because one tile could not start).
 *
 * | Press | Does |
 * | --- | --- |
 * | D-pad | move between tiles |
 * | OK on a filled tile | give it the sound |
 * | OK on an empty tile | pick a channel ([MultiviewChannelPicker]) |
 * | long OK, or MENU | the tile menu — fullscreen is the first thing in it |
 * | Back | leave, stopping every tile |
 *
 * Long OK opens the menu because that is what a long press does everywhere else in this app — the
 * channel list, the guide, Customize — and because most TV remotes have no MENU key at all, which
 * left the menu unreachable on a real television.
 */
@UnstableApi
@Composable
fun MultiviewScreen(
    state: MultiviewGrid,
    onFullscreen: (ChannelEntity) -> Unit,
    /** Back. Takes no channel: leaving the grid now stops playback rather than promoting a tile. */
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuFor by remember { mutableStateOf<Int?>(null) }
    var pickFor by remember { mutableStateOf<Int?>(null) }
    val focusRequesters = remember(state.tiles.size) { List(state.tiles.size) { FocusRequester() } }

    BackHandler(enabled = menuFor == null && pickFor == null) { onExit() }
    // The picker keeps the focus to itself while it is there, so the tile only gets it back once it is gone.
    var pickedFor by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(pickFor) {
        if (pickFor != null) {
            pickedFor = pickFor
        } else {
            pickedFor?.let { tile ->
                withFrameNanos { }
                runCatching { focusRequesters[tile].requestFocus() }
            }
        }
    }
    // The focus goes to the tile the grid calls focused: when it opens, and after the tile menu, which can add a
    // tile or take away the one that had the focus. The menu is a window, which can hold on to the focus for a moment.
    LaunchedEffect(state.tiles.size, menuFor == null) {
        if (menuFor != null || pickFor != null) return@LaunchedEffect
        val tile = state.focused
        for (attempt in 0 until 3) {
            withFrameNanos { }
            if (runCatching { focusRequesters[tile].requestFocus() }.getOrDefault(false)) break
        }
    }

    Box(modifier.fillMaxSize().background(Color.Black)) {
        // Two rows of two. With two tiles the second row is empty and never drawn, which is the
        // side-by-side layout the plan asks for without a second code path.
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(TileGap)) {
            state.tiles.indices.chunked(2).forEach { row ->
                Row(
                    Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(TileGap),
                ) {
                    row.forEach { index ->
                        Tile(
                            state = state,
                            index = index,
                            focusRequester = focusRequesters[index],
                            onPickChannel = { pickFor = index },
                            onMenu = { menuFor = index },
                            modifier = Modifier.weight(1f).fillMaxSize(),
                        )
                    }
                    // An odd tile count leaves the last cell blank rather than stretching its neighbour
                    // across the screen, so the grid stays a grid.
                    if (row.size == 1) Box(Modifier.weight(1f))
                }
            }
        }
        pickFor?.let { tile ->
            MultiviewChannelPicker(
                current = state.tiles.getOrNull(tile)?.channel,
                onPick = { channel -> pickFor = null; state.fill(tile, channel) },
                onDismiss = { pickFor = null },
            )
        }
    }

    menuFor?.let { tile ->
        MultiviewTileMenu(
            filled = state.tiles[tile].channel != null,
            soundOnly = tile in state.soundOnly,
            onAddTile = if (state.canAddTile) {
                { menuFor = null; state.addTile(); state.focus(state.tiles.lastIndex) }
            } else {
                null
            },
            onChangeChannel = { menuFor = null; pickFor = tile },
            onFullscreen = { menuFor = null; state.tiles[tile].channel?.let(onFullscreen) },
            onSound = { menuFor = null; state.giveSoundTo(tile) },
            onSoundOnly = { menuFor = null; state.setSoundOnly(tile, tile !in state.soundOnly) },
            onRemove = { menuFor = null; state.clear(tile) },
            onDismiss = { menuFor = null },
        )
    }
}

@UnstableApi
@Composable
private fun Tile(
    state: MultiviewGrid,
    index: Int,
    focusRequester: FocusRequester,
    onPickChannel: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tile = state.tiles[index]
    val focused = state.focused == index
    // Long OK is a key-down held past the system's long-press threshold; Compose reports the repeat
    // as another KeyDown, which is what separates "give it the sound" from "open the tile menu".
    var okDownAt by remember { mutableLongStateOf(0L) }

    Box(
        modifier
            .clip(TileShape)
            .background(StageColors.Panel)
            .border(if (focused) 8.mpx else 2.mpx, if (focused) stageAccent.focus else StageColors.Line, TileShape)
            .focusRequester(focusRequester)
            .onFocusChanged { if (it.isFocused) state.focus(index) }
            .focusable()
            .onKeyEvent { event ->
                when {
                    event.key == Key.Menu && event.type == KeyEventType.KeyDown -> { onMenu(); true }
                    event.key != Key.DirectionCenter && event.key != Key.Enter -> false
                    event.type == KeyEventType.KeyDown -> {
                        if (okDownAt == 0L) okDownAt = System.currentTimeMillis()
                        true
                    }
                    event.type == KeyEventType.KeyUp -> {
                        val held = System.currentTimeMillis() - okDownAt
                        okDownAt = 0L
                        when {
                            // Held: the menu, on a filled tile or an empty one, exactly as MENU did.
                            held >= LongPressMs -> onMenu()
                            tile.channel == null -> onPickChannel()
                            else -> state.giveSoundTo(index)
                        }
                        true
                    }
                    else -> false
                }
            },
    ) {
        val channel = tile.channel
        val refusal = tile.refusal
        when {
            channel != null -> {
                // A sound-only tile has no picture to draw by design, so the tile says what it is
                // instead of showing the black rectangle that would otherwise read as a fault.
                val engine = state.pool.engineFor(index)
                val engineState by engine.state.collectAsState()
                val failure by engine.error.collectAsState()
                when {
                    index in state.soundOnly -> Text(
                        text = stringResource(R.string.multiview_sound_only_note),
                        style = stageText(26, 500),
                        color = StageColors.Muted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    )
                    // A tile whose stream died must say so. It used to draw the surface regardless,
                    // which on a provider that quietly cut the stream left a black rectangle and no
                    // explanation — indistinguishable, to the user, from the app being broken.
                    engineState == LivePreviewEngine.State.ERROR -> Text(
                        text = tileFailureText(failure = failure),
                        style = stageText(26, 500),
                        color = StageColors.Muted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    )
                    // Tiles draw through a TextureView, not the hardware video plane a SurfaceView
                    // takes: a television has very few of those and several have one, which is why a
                    // second tile could end up with sound and no picture while the first kept both.
                    else -> ExoPreviewSurface(
                        engine = engine,
                        modifier = Modifier.fillMaxSize(),
                        useTextureView = true,
                        // The grid is watched, not read: without this the screensaver started mid-match.
                        keepAwake = true,
                    )
                }
                TileCaption(name = shownChannelName(channel.name), audible = state.audible == index)
            }
            // The television, not the provider: it had already allowed this stream.
            tile.deviceLimit -> Text(
                text = stringResource(R.string.multiview_decoder_exhausted),
                style = stageText(26, 500),
                color = StageColors.Muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )
            refusal != null -> {
                // The honest reason, in the tile, with the rest of the grid still playing.
                val text = refusal.displayText(LocalResources.current)
                Text(
                    text = text,
                    style = stageText(26, 500),
                    color = StageColors.Muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                )
            }
            else -> {
                Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OwnTVIcon(
                        OwnTVIcon.ADD,
                        tint = StageColors.Muted,
                        modifier = Modifier.size(56.mpx),
                    )
                    Text(
                        text = stringResource(R.string.multiview_add_channel),
                        style = stageText(28, 600),
                        color = StageColors.Text,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/**
 * What a failed tile says: the engine's own diagnosis, and a plain fallback when it has none.
 *
 * It deliberately never invents a number of provider connections. An earlier version did, reading a
 * stopped tile as proof of the provider's limit, and it was wrong every time it fired — including
 * telling the user their provider allowed three streams while three of them played beside the
 * message. Whether the provider allows this is settled before a tile tunes, by a measurement; it is
 * not something to be re-guessed from a stall.
 */
@Composable
private fun tileFailureText(failure: PlaybackFailure?): String = when {
    failure == PlaybackFailure.DecoderExhausted -> stringResource(R.string.multiview_decoder_exhausted)
    failure != null -> {
        LocalConfiguration.current // so a language change recomposes this, as stringResource would
        val resources = LocalResources.current
        failure.describe { id, args -> resources.getString(id, *args.toTypedArray()) }
    }
    else -> stringResource(R.string.player_error_channel)
}

/** The channel's name, and the speaker badge on whichever tile the sound is coming from. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.TileCaption(name: String, audible: Boolean) {
    val audioTileLabel = stringResource(R.string.multiview_audio_tile)
    Row(
        Modifier
            .align(Alignment.BottomStart)
            .padding(18.mpx)
            .background(StageColors.Panel, RoundedCornerShape(StageRadii.Plate))
            .padding(horizontal = 16.mpx, vertical = 8.mpx),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.mpx),
    ) {
        if (audible) {
            OwnTVIcon(
                OwnTVIcon.VOLUME_HIGH,
                tint = stageAccent.accent,
                modifier = Modifier
                    .size(28.mpx)
                    .semantics { contentDescription = audioTileLabel },
            )
        }
        Text(
            text = name,
            style = stageText(26, 600),
            color = StageColors.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val TileGap = 10.mpx
private val TileShape = RoundedCornerShape(StageRadii.Poster)

/** How long OK must be held for "open the tile menu" rather than "give it the sound". */
private const val LongPressMs = 500L
