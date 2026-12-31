package tv.own.owntv.player

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.Surface
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import java.lang.ref.WeakReference
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.epg.displayLogoUrl
import tv.own.owntv.features.live.LivePlate
import tv.own.owntv.ui.stage.PageMotion
import tv.own.owntv.ui.stage.ScenePicture
import tv.own.owntv.ui.stage.StageTitleArt
import tv.own.owntv.ui.stage.forgetScenes
import tv.own.owntv.ui.stage.glide
import tv.own.owntv.ui.stage.pageMotionMs
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/**
 * What the player shows instead of a black screen while something [opens]: a calm page that says what is coming. With
 * the first picture of the video ([sign]) it fades and is then really gone: a television can only show a video in its
 * fastest way when nothing at all lies over it.
 *
 * TalkBack skips it, because the controls of the player say the same.
 */
@Composable
internal fun OpeningPage(opens: MutableState<Boolean>, sign: Flow<PictureSign>, content: @Composable BoxScope.() -> Unit) {
    val ms by rememberUpdatedState(pageMotionMs(GOES_MS))
    var strength by remember { mutableFloatStateOf(if (opens.value) 1f else 0f) }
    val isThere by remember { derivedStateOf { strength > 0f } }
    if (opens.value) LaunchedEffect(sign) {
        sign.awaitPicture(seen = { awaitSeen() })
        opens.value = false
    }
    LaunchedEffect(opens.value) {
        if (opens.value) {
            strength = 1f
        } else if (strength > 0f) {
            val from = strength
            // Evenly: with a fast start most of it would be gone in the first frame, and that is a cut.
            glide(ms, LinearEasing) { strength = from * (1f - it) }
        }
    }
    if (!isThere) return
    // From here on the memory is for the video.
    DisposableEffect(Unit) { onDispose { forgetScenes() } }
    Box(
        Modifier.fillMaxSize().clearAndSetSemantics { }.graphicsLayer {
            alpha = strength
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }.background(StageColors.Page),
        content = content,
    )
}

/** The channel that opens: its logo, its name and what is on now. */
@Composable
internal fun BoxScope.OpeningChannel(channel: ChannelEntity, programme: String?) {
    OverTheRing {
        val name = shownChannelName(channel.name)
        LivePlate(channel.displayLogoUrl, 288.mpx, 180.mpx, StageRadii.Button, name)
        Text(
            name, style = stageText(48, 700), color = StageColors.Text, textAlign = TextAlign.Center,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 26.mpx),
        )
        OpeningLine(programme.orEmpty())
    }
}

/** What [OpeningTitle] shows of a film or a show: its wide picture and its name as art. */
internal class OpeningArt(val pictureUrl: String?, val logoUrl: String?)

/**
 * The film or the show that opens: its [title], with its wide picture where the page of the title has it, so coming from
 * there the picture just stays. [about] says which title it is, and [art] looks up what is known of it.
 */
@Composable
internal fun BoxScope.OpeningTitle(title: String, line: String?, about: Any?, art: suspend () -> OpeningArt?) {
    var picture by remember(about) { mutableStateOf<String?>(null) }
    var logo by remember(about) { mutableStateOf<String?>(null) }
    var isNamed by remember(about) { mutableStateOf(about == null) }
    if (about != null) LaunchedEffect(about) {
        val found = async { runCatching { art() }.getOrNull() }
        // The name does not change into art halfway: what is not known by now stays text.
        logo = withTimeoutOrNull(NAME_WAITS_MS) { found.await() }?.logoUrl
        isNamed = true
        picture = found.await()?.pictureUrl
    }
    ScenePicture(
        picture,
        Modifier.align(Alignment.TopEnd).size(1640.mpx, 922.mpx).graphicsLayer {
            alpha = DIMMED
            compositingStrategy = CompositingStrategy.ModulateAlpha
        },
        fadeMs = PICTURE_MS,
    )
    OverTheRing(isNamed) {
        val shownLogo = logo
        when {
            !isNamed -> Unit
            shownLogo != null -> StageTitleArt(
                url = shownLogo, contentDescription = null, onFailed = { logo = null },
                modifier = Modifier.size(720.mpx, 220.mpx), alignment = Alignment.BottomCenter,
            )
            else -> Text(
                title, style = stageText(64, 700), color = StageColors.Text, textAlign = TextAlign.Center,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        OpeningLine(line.orEmpty())
    }
}

/** The second line, which keeps its room when it is still empty: it may come later, and then nothing jumps. */
@Composable
private fun OpeningLine(text: String) {
    Text(
        text, style = stageText(30, 500), color = StageColors.Muted, textAlign = TextAlign.Center,
        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.mpx),
    )
}

/** The loading ring of the player is in the middle of the screen. This stands on it. */
@Composable
private fun BoxScope.OverTheRing(isKnown: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val ms = pageMotionMs(COMES_MS)
    val openedAt = remember { SystemClock.uptimeMillis() }
    val come = remember { mutableFloatStateOf(if (ms > 0) 0f else 1f) }
    LaunchedEffect(isKnown, ms) {
        if (ms <= 0) {
            come.floatValue = 1f
        } else if (isKnown && come.floatValue < 1f) {
            // It comes from under the page that goes, once the words of that are gone.
            val wait = openingWaitMs(SystemClock.uptimeMillis() - openedAt)
            val whole = wait + ms
            glide(whole, LinearEasing, SLOW_COMES) { come.floatValue = PageMotion.Ease.transform(((it * whole - wait) / ms).coerceIn(0f, 1f)) }
        }
    }
    Column(
        Modifier.align(Alignment.TopCenter).fillMaxWidth().height(452.mpx)
            .graphicsLayer {
                alpha = come.floatValue
                translationY = (1f - come.floatValue) * COMES_FROM.toPx()
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .padding(horizontal = 240.mpx),
        verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally, content = content,
    )
}

/** How much of [COMES_AFTER_MS] is still left once the title is known after [elapsedMs]. */
internal fun openingWaitMs(elapsedMs: Long): Int = (COMES_AFTER_MS - elapsedMs.coerceAtLeast(0L)).coerceAtLeast(0L).toInt()

/** What a player says about its picture. */
internal enum class PictureSign {
    NONE,

    /** It plays, but does not say that there is a picture. */
    MAYBE,

    /** It has started, and the picture may still need a moment. */
    SOON,
    FAILED,

    /** There is a picture, or there will be none because this is only sound. */
    THERE,
}

internal fun LivePreviewEngine.pictureSign(): Flow<PictureSign> = combine(state, videoSize, audioOnlyMedia, error) { now, size, isSound, failed ->
    val plays = now == LivePreviewEngine.State.PLAYING
    when {
        failed != null -> PictureSign.FAILED
        isSound || (plays && size != null) -> PictureSign.THERE
        plays -> PictureSign.MAYBE
        else -> PictureSign.NONE
    }
}

/** Whether there is a picture now, so that the video can go on in another place. */
internal val LivePreviewEngine.hasPicture: Boolean get() = state.value == LivePreviewEngine.State.PLAYING && videoSize.value != null

internal fun OwnTVPlayer.pictureSign(): Flow<PictureSign> {
    // ExoPlayer has its first picture when nothing is left to load. mpv tells only later, from the first second on, or
    // for a film that goes on where it was much too early. One that comes back paused after Home has a picture too, and
    // never says that it started.
    val shows = combine(playbackStarted, exoActiveState, videoSize, buffering) { started, onExo, size, loads ->
        if (size == null) null else if (onExo) PictureSign.THERE.takeIf { !loads } else PictureSign.SOON.takeIf { started } ?: PictureSign.MAYBE.takeIf { !loads }
    }
    val couldShow = combine(isPlaying, videoSize, buffering) { plays, size, loads -> !loads && (plays || size != null) }
    return combine(shows, couldShow, audioOnlyMedia, error) { shown, could, isSound, failed ->
        when {
            failed != null -> PictureSign.FAILED
            isSound -> PictureSign.THERE
            shown != null -> shown
            // A film that comes back paused after Home has a picture too, and never says that it started.
            could -> PictureSign.MAYBE
            else -> PictureSign.NONE
        }
    }
}

/**
 * Waits for the first picture of what is being opened. A player may still tell about what it played before, so a picture
 * only counts at once when there was none first, and otherwise after [oldMs]. [lateMs] is the longest wait for a player
 * that seems to play: a page must never stay over a video, but a large film can take seconds to its first picture. An
 * error gets [failedMs], because another engine often takes over. [seen] returns as soon as the picture is on the screen.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun Flow<PictureSign>.awaitPicture(
    oldMs: Long = OLD_MS,
    lateMs: Long = LATE_MS,
    failedMs: Long = FAILED_MS,
    seen: suspend () -> Unit = { awaitCancellation() },
) {
    var isNew = false
    distinctUntilChanged().transformLatest { sign ->
        when (sign) {
            PictureSign.NONE -> {
                isNew = true
                return@transformLatest
            }
            PictureSign.THERE -> if (!isNew) delay(oldMs)
            PictureSign.MAYBE -> withTimeoutOrNull(lateMs) { seen() }
            PictureSign.SOON -> withTimeoutOrNull(oldMs) { seen() }
            PictureSign.FAILED -> delay(failedMs)
        }
        emit(Unit)
    }.first()
}

/**
 * Tracks the currently attached mpv surface with a monotonic generation token so a copy that
 * finishes after destruction or replacement cannot dismiss the opening page.
 * All mutations and checks run on the main thread.
 */
internal class SurfaceSlot<T : Any> {
    internal data class Snapshot<T : Any>(val surface: T, val generation: Long)

    private var currentRef: WeakReference<T>? = null
    private var generation = 0L

    fun attach(surface: T) {
        generation++
        currentRef = WeakReference(surface)
    }

    fun detach(surface: T?) {
        val current = currentRef?.get()
        if (surface == null || current === surface || current == null) {
            generation++
            currentRef = null
        }
    }

    fun snapshot(): Snapshot<T>? {
        val surface = currentRef?.get() ?: return null
        return Snapshot(surface, generation)
    }

    fun isCurrent(generation: Long): Boolean = this.generation == generation && currentRef?.get() != null
}

/** The video surface of mpv, which has no word for its first picture. */
internal val mpvSurface = SurfaceSlot<Surface>()

/** Looks at [mpvSurface] a few times a second until there is something in it. Protected video cannot be looked at. */
private suspend fun awaitSeen() {
    // Capture the Surface and generation on Main, run PixelCopy on IO with one reused Handler
    // (before Android 14 PixelCopy copies on the calling thread while the opening page animates),
    // and accept the sample on Main only if that generation is still attached and valid.
    val small = Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888)
    val pixels = IntArray(16 * 9)
    val handler = Handler(Looper.getMainLooper())
    awaitSurfaceSeen(
        slot = mpvSurface,
        isValid = { it.isValid },
        copyOnWorker = { surface -> copy(surface, small, handler) },
        hasPicture = {
            small.getPixels(pixels, 0, 16, 0, 0, 16, 9)
            hasLitPixel(pixels)
        },
        mainDispatcher = Dispatchers.Main.immediate,
        workerDispatcher = Dispatchers.IO,
    )
}

internal suspend fun <T : Any> awaitSurfaceSeen(
    slot: SurfaceSlot<T>,
    isValid: (T) -> Boolean,
    copyOnWorker: suspend (T) -> Boolean,
    hasPicture: () -> Boolean,
    mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    workerDispatcher: CoroutineDispatcher = Dispatchers.IO,
    pollDelayMs: Long = LOOK_AGAIN_MS,
) {
    while (true) {
        val snap = withContext(mainDispatcher) {
            slot.snapshot()?.takeIf { isValid(it.surface) }
        }
        if (snap != null) {
            val lit = withContext(workerDispatcher) {
                copyOnWorker(snap.surface) && hasPicture()
            }
            if (lit) {
                val accepted = withContext(mainDispatcher) {
                    slot.isCurrent(snap.generation) && isValid(snap.surface)
                }
                if (accepted) return
            }
        }
        delay(pollDelayMs)
    }
}

internal fun hasLitPixel(pixels: IntArray): Boolean {
    for (p in pixels) {
        if ((p shr 16 and 255) > DARK || (p shr 8 and 255) > DARK || (p and 255) > DARK) return true
    }
    return false
}

private suspend fun copy(surface: Surface, to: Bitmap, handler: Handler): Boolean = suspendCancellableCoroutine { next ->
    runCatching {
        PixelCopy.request(surface, to, { if (next.isActive) next.resume(it == PixelCopy.SUCCESS) }, handler)
    }.onFailure { if (next.isActive) next.resume(false) }
}

private const val DARK = 20
private const val LOOK_AGAIN_MS = 80L
private const val OLD_MS = 2_500L
private const val LATE_MS = 6_000L
private const val FAILED_MS = 600L
private const val GOES_MS = 200
private const val PICTURE_MS = 240

/** The name of what opens comes up a little, after the words of the page before it. */
private const val COMES_MS = 280
private const val COMES_AFTER_MS = 120
private const val SLOW_COMES = 3f
private val COMES_FROM = 40.mpx
private const val NAME_WAITS_MS = 400L

/** The picture is only behind the name and the loading ring here. */
private const val DIMMED = 0.6f
