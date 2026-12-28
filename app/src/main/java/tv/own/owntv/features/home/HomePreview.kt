package tv.own.owntv.features.home

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import org.koin.compose.koinInject
import tv.own.owntv.core.home.HeroItem
import tv.own.owntv.core.home.homeKey
import tv.own.owntv.player.HeroPreviewEngine
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.stageStillBack
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx

/** The preview that plays in a Keep watching tile. [key] is the tile it is for, null while there is none. */
@Stable
internal class HomePreview(val engine: HeroPreviewEngine) {
    var key by mutableStateOf<String?>(null)
}

/**
 * Plays [focused] in its tile after three seconds on it, so moving along the row never starts a video.
 * [enabled] is off while something lies over Home: a second picture nobody sees still costs a decoder.
 * [focused] is read here and not by the screen, which would be drawn again on each step.
 */
@Composable
internal fun rememberHomePreview(vm: HomeViewModel, enabled: Boolean, focused: () -> HeroItem?): HomePreview {
    val engine = koinInject<HeroPreviewEngine>()
    val preview = remember(engine) { HomePreview(engine) }
    val on by vm.previewsOn.collectAsStateWithLifecycle()
    val current by rememberUpdatedState(focused)
    val play = on && enabled
    LaunchedEffect(play) {
        snapshotFlow { current() }.distinctUntilChangedBy { it?.homeKey }.collectLatest { item ->
            engine.stop()
            preview.key = null
            if (item == null || !play) return@collectLatest
            delay(DWELL_MS)
            preview.key = item.homeKey
            // The surface comes with the next frames; the engine needs it when it starts.
            delay(SURFACE_MS)
            vm.startPreview(item)
        }
    }
    // The engine belongs to the app, so it must not play on after Home is gone.
    DisposableEffect(engine) { onDispose { engine.stop() } }
    return preview
}

private const val DWELL_MS = 3_000L
private const val SURFACE_MS = 520L

/** The picture of a Keep watching tile, or its preview while that plays. */
@Composable
internal fun BoxScope.KeepWatchingPicture(item: HeroItem, backdrop: String?, preview: HomePreview) {
    val here = preview.key == item.homeKey
    // The video sits under the still, which goes once there are frames. (A TextureView hidden at alpha 0 is
    // never drawn, so it never gets the surface the engine needs.)
    if (here) PreviewVideo(preview.engine)
    if (here && preview.isPlaying()) return
    if (item is HeroItem.LiveHero) return ChannelPicture(item.channel)
    val still = when (item) {
        is HeroItem.MovieHero -> homeStill(backdrop, item.movie.backdropUrl, item.movie.posterUrl)
        is HeroItem.SeriesHero -> homeStill(backdrop, item.series.backdropUrl, item.series.posterUrl)
        is HeroItem.LiveHero -> null
    }
    if (still != null) {
        AsyncImage(
            model = still, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().background(stageStillBack),
        )
    } else {
        Box(Modifier.fillMaxSize().background(stageStillBack), contentAlignment = Alignment.Center) {
            OwnTVIcon(OwnTVIcon.PLAY_CIRCLE, tint = StageColors.Dim, modifier = Modifier.size(40.mpx))
        }
    }
}

@Composable
private fun HomePreview.isPlaying(): Boolean = engine.state.collectAsStateWithLifecycle().value == HeroPreviewEngine.State.PLAYING

/** The video at its own 16:9, centred; the tile cuts off what is above and below. */
@Composable
private fun BoxScope.PreviewVideo(engine: HeroPreviewEngine) =
    PreviewTexture(engine, Modifier.align(Alignment.Center).requiredSize(PICTURE_WIDTH.mpx, (PICTURE_WIDTH * 9f / 16f).mpx))

/** A TextureView and not a SurfaceView: only a TextureView is cut to the corners of the tile. */
@Composable
private fun PreviewTexture(engine: HeroPreviewEngine, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    private var surface: Surface? = null
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                        surface = Surface(st).also(engine::setSurface)
                    }
                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) = Unit
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        engine.setSurface(null)
                        surface?.release()
                        surface = null
                        return true
                    }
                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                }
            }
        },
    )
}
