package tv.own.owntv.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import coil3.decode.DataSource
import tv.own.owntv.ui.stage.pageMotionMs
import coil3.compose.AsyncImagePainter
import org.koin.compose.koinInject
import tv.own.owntv.posters.PosterResolver
import tv.own.owntv.posters.PosterTitle

/**
 * The poster of a film or a series. [url] is the one the playlist or TMDB gave. Only when there is none, or it
 * does not load, is one looked up for [title], if the user turned that on. Until there is a picture
 * [placeholder] is drawn.
 *
 * Without a [title] nothing is ever looked up: for an episode, whose picture is not a poster.
 * [modifier] has to give it a size, or it is never on screen and nothing is looked up.
 */
@Composable
internal fun PosterImage(
    url: String?,
    title: PosterTitle?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    onSuccess: ((AsyncImagePainter.State.Success) -> Unit)? = null,
    onLost: () -> Unit = {},
    onSourceFailed: () -> Unit = {},
    placeholder: @Composable BoxScope.() -> Unit = {},
) {
    val own = url?.takeIf { it.isNotBlank() }
    var failed by remember(own) { mutableStateOf(own in FailedPictures.shared) }
    if (failed || own == null) LaunchedEffect(own, failed) {
        onLost()
        if (failed && own != null) onSourceFailed()
    }
    when {
        own != null && !failed -> PosterLayer(
            own, modifier, contentScale, onSuccess, { failed = true }, placeholder,
        )
        title == null -> Box(modifier, contentAlignment = Alignment.Center, content = placeholder)
        else -> LookedUpPoster(title, own, modifier, contentScale, onSuccess, onLost, placeholder)
    }
}

private enum class Artwork { WAITING, REVEALING, SHOWN }

@Composable
private fun PosterLayer(
    picture: String,
    modifier: Modifier,
    scale: ContentScale,
    success: ((AsyncImagePainter.State.Success) -> Unit)?,
    error: () -> Unit,
    placeholder: @Composable BoxScope.() -> Unit,
) {
    val duration = pageMotionMs(520)
    var state by remember(picture) { mutableStateOf(Artwork.WAITING) }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (state != Artwork.SHOWN) placeholder()
        val image = Modifier.fillMaxSize()
        AsyncImage(
            model = picture, contentDescription = null, contentScale = scale,
            modifier = when (state) {
                Artwork.WAITING -> image.drawWithContent { /* Do not flash the unmasked bitmap on its first draw. */ }
                Artwork.REVEALING -> image.posterReveal(duration) { state = Artwork.SHOWN }
                Artwork.SHOWN -> image
            },
            onSuccess = {
                if (state == Artwork.WAITING) {
                    state = if (duration == 0 || it.result.dataSource == DataSource.MEMORY_CACHE ||
                        (HeldKeys.isHeld && HeldKeys.quietMs < 120L)
                    ) Artwork.SHOWN else Artwork.REVEALING
                }
                success?.invoke(it)
            },
            onError = { error() },
        )
    }
}

/** Apart from [PosterImage], so a title that has its poster does not follow the setting. */
@Composable
private fun LookedUpPoster(
    title: PosterTitle,
    failedUrl: String?,
    modifier: Modifier,
    contentScale: ContentScale,
    onSuccess: ((AsyncImagePainter.State.Success) -> Unit)?,
    onLost: () -> Unit,
    placeholder: @Composable BoxScope.() -> Unit,
) {
    val resolver = koinInject<PosterResolver>()
    val profile = resolver.allowedProfile.collectAsStateWithLifecycle().value
    if (profile == null) {
        LaunchedEffect(title) { onLost() }
        Box(modifier, contentAlignment = Alignment.Center, content = placeholder)
        return
    }
    val found = remember(title, failedUrl, profile) { FoundPoster(failedUrl, PosterResolver.Companion::isCachedMetadata) }
    // A list composes the items it is about to show. Those wait until they really are on screen.
    var onScreen by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(found, found.deadSaved, onScreen, lifecycle) {
        if (onScreen) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            found.look(
                find = { resolver.find(title, profile, failedUrl) },
                findOnline = { dead -> resolver.findOnline(title, profile, dead) },
            )
        }
    }
    Box(modifier.onVisibilityChanged(minFractionVisible = 0f) { onScreen = it }, contentAlignment = Alignment.Center) {
        val picture = found.picture
        if (picture == null) placeholder()
        else PosterLayer(
            picture, Modifier.fillMaxSize(), contentScale,
            { found.onLoaded(); onSuccess?.invoke(it) },
            { onLost(); found.onFailed(picture) }, placeholder,
        )
    }
}

/**
 * The poster looked up in place of [failedUrl]. The first answer can be one TMDB gave before, which [isSaved]
 * tells. When that one is gone as well there is one more search, online. Any other poster that does not load is
 * the end of it.
 */
@Stable
internal class FoundPoster(private val failedUrl: String?, private val isSaved: (String) -> Boolean) {
    private var done = false

    /** The poster to draw, until it turns out not to load. */
    var picture by mutableStateOf<String?>(null)
        private set

    /** True while [picture] is on screen; before that the placeholder is. */
    var loaded by mutableStateOf(false)
        private set

    /** The saved poster that did not load: from then on the search is online. */
    var deadSaved by mutableStateOf<String?>(null)
        private set

    /** Does nothing while there is a picture, or after the last one failed. Without an answer it can be asked again. */
    suspend fun look(find: suspend () -> String?, findOnline: suspend (dead: String) -> String?) {
        if (done || picture != null) return
        val dead = deadSaved
        val answer = if (dead == null) find() else findOnline(dead)
        picture = answer?.takeIf { it.isNotBlank() && it != failedUrl && it != dead }
    }

    fun onLoaded() { loaded = true }

    fun onFailed(url: String) {
        if (url != picture) return
        if (deadSaved == null && isSaved(url)) deadSaved = url else done = true
        picture = null
        loaded = false
    }
}
