package tv.own.owntv.features.home

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.MetadataCacheEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.home.HeroItem
import tv.own.owntv.core.home.TrendingHomeItem
import tv.own.owntv.core.home.homeKey
import tv.own.owntv.core.launcher.LauncherContinuationItem
import tv.own.owntv.core.launcher.LauncherContinuationKind
import tv.own.owntv.core.metadata.MetadataImages
import tv.own.owntv.core.sports.model.Match
import tv.own.owntv.features.movies.movieTitleInfo
import tv.own.owntv.features.series.seriesTitleInfo
import tv.own.owntv.features.shell.components.VodTitleInfo
import tv.own.owntv.features.vod.factParts
import tv.own.owntv.player.HeroPreviewEngine
import tv.own.owntv.ui.components.HeldKeys
import tv.own.owntv.ui.components.rememberShownTitles
import tv.own.owntv.ui.stage.ScenePicture
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageTitleArt
import tv.own.owntv.ui.stage.glide
import tv.own.owntv.ui.stage.pageMotionMs
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageText

/** What the stage of Home, its upper half, can show: whatever has the focus in the rows under it. */
@Immutable
internal sealed interface StageItem {
    /** What makes it another item. The rest may change while it is on the stage. */
    val key: String

    /** What plays on the stage after a moment. Null for what has nothing to play. */
    val hero: HeroItem? get() = null

    data class Channel(val channel: ChannelEntity) : StageItem {
        override val key = "channel:${channel.id}"
        override val hero: HeroItem = HeroItem.LiveHero(channel, 0L)
    }

    data class Title(
        /** The film or show it is about. An episode is another item, but has the picture of its show. */
        val about: String,
        val name: String,
        val movie: MovieEntity? = null,
        val series: SeriesEntity? = null,
        /** For a title of Trending or another list of TMDB. */
        val listed: TrendingHomeItem? = null,
        /** For a title to go on with. */
        val item: LauncherContinuationItem? = null,
        val season: Int? = null,
        val episode: Int? = null,
        override val hero: HeroItem? = null,
    ) : StageItem {
        override val key = "$about:$season:$episode"
    }

    data class Game(val match: Match) : StageItem {
        override val key = "match:${match.key}"
    }
}

/** The item in place [index] for the stage. Null for the welcome card, and when there is no such place. */
internal fun HomeSection.stageItem(index: Int): StageItem? = when (this) {
    is HomeSection.Welcome -> null
    is HomeSection.Channels -> channels.getOrNull(index)?.let { StageItem.Channel(it) }
    is HomeSection.Group -> channels.getOrNull(index)?.let { StageItem.Channel(it) }
    is HomeSection.KeepWatching -> when (val hero = items.getOrNull(index)) {
        is HeroItem.LiveHero -> StageItem.Channel(hero.channel)
        is HeroItem.MovieHero -> StageItem.Title(aboutMovie(hero.movie.id), hero.item.title, movie = hero.movie, item = hero.item, hero = hero)
        is HeroItem.SeriesHero -> StageItem.Title(
            aboutSeries(hero.series.id), hero.series.name, series = hero.series, item = hero.item,
            season = hero.episode.seasonNumber, episode = hero.episode.episodeNumber, hero = hero,
        )
        null -> null
    }
    is HomeSection.NewEpisodes -> items.getOrNull(index)?.let {
        StageItem.Title(aboutSeries(it.series.id), it.series.name, series = it.series, season = it.season, episode = it.number)
    }
    is HomeSection.Sports -> matches.getOrNull(index)?.let { StageItem.Game(it) }
    is HomeSection.Continue -> items.getOrNull(index)?.let {
        val isMovie = it.kind == LauncherContinuationKind.MOVIE
        StageItem.Title(if (isMovie) aboutMovie(it.sourceItemId) else it.stableKey, it.title, item = it, season = it.seasonNumber, episode = it.episodeNumber)
    }
    is HomeSection.Movies -> items.getOrNull(index)?.let { StageItem.Title(aboutMovie(it.id), it.name, movie = it) }
    is HomeSection.Series -> items.getOrNull(index)?.let { StageItem.Title(aboutSeries(it.id), it.name, series = it) }
    is HomeSection.Titles -> when (val title = items.getOrNull(index)) {
        is TrendingHomeItem.Movie -> StageItem.Title(aboutMovie(title.movie.id), title.movie.name, movie = title.movie, listed = title)
        is TrendingHomeItem.Series -> StageItem.Title(aboutSeries(title.series.id), title.series.name, series = title.series, listed = title)
        null -> null
    }
}

internal fun aboutMovie(id: Long) = "movie:$id"
internal fun aboutSeries(id: Long) = "series:$id"

/** What is known of the title with [meta] of TMDB. Null while its film or show has not been read. */
internal fun StageItem.Title.info(meta: MetadataCacheEntity?, tmdbWins: Boolean): VodTitleInfo? {
    val own = movie?.let { movieTitleInfo(it, meta, tmdbWins) } ?: series?.let { seriesTitleInfo(it, meta, tmdbWins) } ?: return null
    // The lists of TMDB come with most of it.
    val list = listed?.snapshot ?: return own
    return own.copy(
        backdropUrl = own.backdropUrl ?: MetadataImages.backdrop(list.backdropPath, size = "w1280"),
        year = own.year ?: list.year,
        rating = own.rating ?: list.rating,
        plot = own.plot ?: list.overview,
    )
}

/** What is on the stage now. Only [rememberHomeStage] changes it. */
@Stable
internal class HomeStage(val engine: HeroPreviewEngine) {
    var item by mutableStateOf<StageItem?>(null)
    var info by mutableStateOf<VodTitleInfo?>(null)

    /** The title as art. Set once the picture is there, so the name in letters stands until then. */
    var logo by mutableStateOf<String?>(null)
    var picture by mutableStateOf<String?>(null)

    /** How far the text has come, 0 to 1. Only read when it is drawn. */
    var text by mutableFloatStateOf(1f)

    /** There is a place for the video. It is seen as far as [video], 0 to 1. */
    var hasVideo by mutableStateOf(false)
    var video by mutableFloatStateOf(0f)

    /** The title art that was loaded recently: bounded so long sessions cannot grow it without limit. */
    val logos = BoundedLogoUrls()
}

/** Bounded LRU set of title-art URLs already decoded into Coil's cache. */
internal class BoundedLogoUrls(private val limit: Int = MAX_LOGOS) {
    private val entries = LinkedHashSet<String>()

    operator fun contains(url: String): Boolean {
        if (url !in entries) return false
        entries.remove(url)
        entries.add(url)
        return true
    }

    fun add(url: String) {
        entries.remove(url)
        entries.add(url)
        while (entries.size > limit) {
            val it = entries.iterator()
            if (!it.hasNext()) break
            it.next()
            it.remove()
        }
    }

    val size: Int get() = entries.size
}

private const val MAX_LOGOS = 100

/**
 * Returns [logoUrl] immediately without waiting for the 350 ms picture delay when the logo is in
 * [logos], recorded on the bounded metadata cache, or present in the image cache.
 */
internal fun immediateStageLogo(
    logoUrl: String?,
    logos: BoundedLogoUrls,
    knownInMetadata: Boolean,
    inImageCache: () -> Boolean,
): String? {
    if (logoUrl.isNullOrBlank()) return null
    if (logoUrl in logos || knownInMetadata || inImageCache()) {
        logos.add(logoUrl)
        return logoUrl
    }
    return null
}

/**
 * The stage, which follows [target]: the text at once, the picture after a short rest and the video after a longer one.
 * Nothing changes while a key is held. Null from [target] leaves everything as it is.
 *
 * [plays] says whether the focus is on the item, so it may play; [enabled] is off while something lies over Home: a
 * second picture nobody sees still costs a decoder. Both and [target] are read here and not by the screen, which would
 * be drawn again on each step.
 */
@Composable
internal fun rememberHomeStage(vm: HomeViewModel, enabled: Boolean, plays: () -> Boolean, target: () -> StageItem?): HomeStage {
    val engine = koinInject<HeroPreviewEngine>()
    val stage = remember(engine) { HomeStage(engine) }
    val wanted by rememberUpdatedState(target)
    val mayPlay by rememberUpdatedState(plays)
    val textMs = pageMotionMs(TEXT_MS)
    val videoMs = pageMotionMs(VIDEO_MS)
    val context = LocalContext.current
    val art = with(LocalDensity.current) { ART_WIDTH.mpx.roundToPx() to ART_HEIGHT.mpx.roundToPx() }

    LaunchedEffect(stage, textMs) {
        /** True once the art at [url] can be drawn without waiting. */
        suspend fun load(url: String): Boolean = url in stage.logos ||
            (SingletonImageLoader.get(context).execute(ImageRequest.Builder(context).data(url).size(art.first, art.second).build()) is SuccessResult)
                .also { if (it) stage.logos.add(url) }

        // False while the picture and the rest of an item are still on their way.
        var isSettled = false
        // A new request can wait for held keys. Let the visible title finish until its replacement arrives.
        var entrance: Job? = null
        stage.text = 1f
        // Without the null: a window that opens must not stop the text halfway.
        snapshotFlow { wanted() }.filterNotNull().distinctUntilChanged().collectLatest { next ->
            while (HeldKeys.isHeld && HeldKeys.quietMs < HELD_MS) delay((HELD_MS - HeldKeys.quietMs).coerceAtLeast(1))
            val isFirst = stage.item == null
            if (stage.item?.key == next.key) {
                stage.item = next
                if (isSettled) return@collectLatest
            }
            isSettled = false
            val title = next as? StageItem.Title
            val known = title?.let(vm::knownInfo)
            val isOther = stage.item?.key != next.key
            stage.item = next
            stage.info = known
            val knownLogo = known?.logoUrl
            stage.logo = immediateStageLogo(
                logoUrl = knownLogo,
                logos = stage.logos,
                knownInMetadata = title != null && knownLogo != null && vm.hasLoadedLogo(title.about, knownLogo),
                inImageCache = {
                    knownLogo != null && SingletonImageLoader.get(context).memoryCache?.keys?.any { it.key == knownLogo } == true
                },
            )
            if (isOther && !isFirst && textMs > 0) {
                entrance?.cancel()
                stage.text = 0f
                entrance = this@LaunchedEffect.launch { glide(textMs) { stage.text = it } }
            }
            coroutineScope {
                if (!isFirst) delay(PICTURE_MS)
                if (next !is StageItem.Title) {
                    stage.picture = null
                    isSettled = true
                    return@coroutineScope
                }
                val finding = async {
                    // A title nobody asked about yet costs a question, so it waits until the user really stays on it.
                    if (!vm.isKnown(next)) delay(QUESTION_MS)
                    vm.findInfo(next)
                }
                // The picture before it stays a little while the new one is looked up: dark in between would blink.
                stage.picture = known?.backdropUrl ?: withTimeoutOrNull(LOOK_UP_MS) { finding.await() }?.backdropUrl
                val info = finding.await()
                isSettled = true
                if (info == null) return@coroutineScope
                stage.info = info
                stage.picture = info.backdropUrl
                info.logoUrl?.let { url ->
                    if (load(url)) {
                        vm.markLogoLoaded(next.about, url)
                        stage.logo = url
                    }
                }
            }
        }
    }

    val on by vm.previewsOn.collectAsStateWithLifecycle()
    val canPlay = on && enabled
    LaunchedEffect(stage, canPlay, videoMs) {
        suspend fun fadeOut() {
            if (!stage.hasVideo) return
            val from = stage.video
            if (from > 0f) glide(videoMs / 2) { stage.video = from * (1f - it) }
            stage.video = 0f
            stage.hasVideo = false
        }
        // Not from what is on the stage: that waits while a key is held, and a video must not play on until then.
        snapshotFlow { if (mayPlay()) wanted()?.hero else null }.distinctUntilChangedBy { it?.homeKey }.collectLatest { hero ->
            engine.stop()
            // The last picture of the video stays on its surface, so it can go softly.
            fadeOut()
            if (hero == null || !canPlay) return@collectLatest
            delay(if (hero is HeroItem.LiveHero) CHANNEL_REST_MS else TITLE_REST_MS)
            stage.hasVideo = true
            // The surface comes with the next frames; the engine needs it when it starts.
            delay(SURFACE_MS)
            vm.startPreview(hero)
            engine.state.first { it == HeroPreviewEngine.State.PLAYING }
            glide(videoMs) { stage.video = it }
            engine.state.first { it != HeroPreviewEngine.State.PLAYING }
            fadeOut()
        }
    }
    // The engine belongs to the app, so it must not play on after Home is gone.
    DisposableEffect(engine) { onDispose { engine.stop() } }
    return stage
}

private const val TEXT_MS = 180
private const val VIDEO_MS = 400
private const val PICTURE_MS = 350L
private const val QUESTION_MS = 350L
private const val LOOK_UP_MS = 900L
private const val CHANNEL_REST_MS = 800L
private const val TITLE_REST_MS = 2_600L
private const val SURFACE_MS = 400L

/** So long after the last step of a held key the stage goes on. */
private const val HELD_MS = 250L

/** Where the rows of Home begin under the stage. Lower on the screen there would be no room for two of them. */
@Composable
internal fun homeRowsTop(): Dp {
    val height = LocalWindowInfo.current.containerSize.height
    return if (height <= 0) ROWS_TOP.mpx else with(LocalDensity.current) { min(ROWS_TOP.mpx, height.toDp() * ROWS_SHARE) }
}

private const val ROWS_TOP = 542f
private const val ROWS_SHARE = ROWS_TOP / 1080f

/**
 * The wide picture or the video, behind the page: from the column to the end of the screen, and faded out towards the
 * text and the rows. It stands still, so rows that scroll over it draw nothing of it again.
 */
@Composable
internal fun BoxScope.HomeScene(stage: HomeStage) {
    val fadeMs = pageMotionMs(FADE_MS)
    val hasPicture = stage.picture != null || stage.hasVideo
    val shade = animateFloatAsState(if (hasPicture) 1f else 0f, tween(fadeMs), label = "shade")
    val page = StageColors.Page
    val window = LocalWindowInfo.current.containerSize.width
    val width = if (window <= 0) SCENE_WIDTH.mpx else with(LocalDensity.current) { min(SCENE_WIDTH.mpx, window.toDp() * (SCENE_WIDTH / 1920f)) }
    val height = width * (9f / 16f)
    // The picture is wider than this place. What goes under the column is cut off, or it would lie on the panel.
    Box(Modifier.align(Alignment.TopEnd).padding(start = StageFrame.Column).fillMaxWidth().height(height * SCENE_SEEN).clipToBounds()) {
        val scene = Modifier.wrapContentSize(Alignment.TopEnd, unbounded = true).size(width, height)
        // Skip drawing the wide still behind an opaque preview video; reading stage.video here invalidates draw only.
        ScenePicture(stage.picture, scene.drawWithContent { if (!stage.hasVideo || stage.video < 1f) drawContent() }, FADE_MS)
        if (stage.hasVideo) PreviewTexture(
            stage.engine, scene,
            // Not 0: a view that is never drawn never gets the surface the engine needs.
            seen = { HIDDEN + (1f - HIDDEN) * ((stage.video - EDGES_FIRST) / (1f - EDGES_FIRST)).coerceAtLeast(0f) },
            // The edges are there before the picture. Coming together, half a video had none and lay over the page as a dark block.
            edges = { (stage.video / EDGES_FIRST).coerceAtMost(1f) },
        )
        // The day and the clock stand on the picture.
        Box(
            Modifier.fillMaxWidth().height(SHADE_HEIGHT.mpx).drawBehind {
                if (shade.value > 0f) drawRect(Brush.verticalGradient(listOf(page.copy(alpha = 0.6f), page.copy(alpha = 0f))), alpha = shade.value)
            },
        )
    }
}

private const val FADE_MS = 400
private const val HIDDEN = 0.01f
private const val EDGES_FIRST = 0.25f

/** The picture on the 1920 of the design, as wide as in the drawing of it. */
private const val SCENE_WIDTH = 1640f
private const val SHADE_HEIGHT = 170f

/** Under this the edges cover everything. Cut off, or the last line of the video shines through under the rows. */
private const val SCENE_SEEN = 0.97f

/** A TextureView and not a SurfaceView: only over a TextureView the edges can be drawn, and only that can fade. */
@Composable
private fun PreviewTexture(engine: HeroPreviewEngine, modifier: Modifier, seen: () -> Float, edges: () -> Float) {
    val page = StageColors.Page
    Box(modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = seen(); compositingStrategy = CompositingStrategy.ModulateAlpha },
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
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = edges(); compositingStrategy = CompositingStrategy.ModulateAlpha }.sceneEdges(page))
    }
}

/** The edges of [ScenePicture], for a picture that keeps changing. */
private fun Modifier.sceneEdges(page: Color): Modifier = drawWithCache {
    val clear = page.copy(alpha = 0f)
    val stops = arrayOf(0.14f to page, 0.4f to page.copy(alpha = 0.6f), 0.74f to clear)
    val aside =
        if (layoutDirection == LayoutDirection.Rtl) Brush.horizontalGradient(*stops, startX = size.width, endX = 0f)
        else Brush.horizontalGradient(*stops)
    val down = Brush.verticalGradient(0.38f to clear, 0.88f to page)
    onDrawBehind {
        drawRect(aside)
        drawRect(down)
    }
}

/** What the stage says of its item: it stands still while the rows under it scroll. */
@Composable
internal fun HomeStageText(stage: HomeStage, facts: HomeChannelFacts, modifier: Modifier = Modifier) {
    val item = stage.item ?: return
    StagePlace(
        modifier.graphicsLayer {
            alpha = stage.text
            translationY = (1f - stage.text) * RISE.mpx.toPx()
            compositingStrategy = CompositingStrategy.ModulateAlpha
        },
    ) {
        when (item) {
            is StageItem.Channel -> {
                val programme = facts.onNow(item.channel)
                ChannelStageFace(
                    item.channel.shownName(), programme?.title,
                    programme?.let { timeLeftText(((it.stopMs - facts.now).coerceAtLeast(0L) + 59_999L) / 60_000L) },
                ) { ChannelPlate(item.channel, it) }
            }
            is StageItem.Title -> key(item.key) { TitleStageFace(item, stage) }
            is StageItem.Game -> {
                val sides = listOfNotNull(item.match.home, item.match.away).map { it.team.name }
                HeadStageFace(if (sides.size == 2) sides.joinToString(" – ") else item.match.title, item.match.leagueName, item.match.venue)
            }
        }
    }
}

/** The place of the text on the stage, under the day and above the rows. */
@Composable
internal fun StagePlace(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val top = StageFrame.HeadTop + StageFrame.HeadHeight
    Box(
        modifier.padding(top = top, end = StageFrame.End).widthIn(max = TEXT_WIDTH.mpx).fillMaxWidth()
            .height((homeRowsTop() - top - ABOVE_ROWS.mpx).coerceAtLeast(0.dp)),
    ) { content() }
}

private const val RISE = 12f
private const val TEXT_WIDTH = 760f
private const val ABOVE_ROWS = 50f
private const val ART_WIDTH = 420f
private const val ART_HEIGHT = 168f

/** "Dune: Part Two (2024)" without the year, which has its own place on the stage. */
internal fun String.withoutYear(): String = YearAtEnd.find(this)?.let { take(it.range.first) }?.ifBlank { null } ?: this

private val YearAtEnd = Regex("""\s*[(\[](?:19|20)\d{2}[)\]]\s*$""")

/** A film or show: its name, what is known of it and the start of its plot. The place of each is kept until it is there. */
@Composable
private fun TitleStageFace(item: StageItem.Title, stage: HomeStage) {
    val info = stage.info
    val name = rememberShownTitles().headline(item.name).withoutYear()
    val going = item.item
    val left = if (going != null && going.durationMs > 0 && going.positionMs > 0) {
        timeLeftText(((going.durationMs - going.positionMs).coerceAtLeast(0L) + 59_999L) / 60_000L)
    } else null
    val number = if (item.season != null && item.episode != null) stringResource(R.string.content_season_episode, item.season, item.episode) else null
    val facts = listOfNotNull(number) + (info?.let { factParts(it.year, it.runtimeSecs, it.rating) } ?: emptyList())
    val more = listOfNotNull(left) + info?.genres.orEmpty().take(if (left == null) 2 else 1)
    val ms = pageMotionMs(TEXT_MS)
    val plot = animateFloatAsState(if (info?.plot.isNullOrBlank()) 0f else 1f, tween(ms), label = "home plot")
    val metadata = animateFloatAsState(if (info == null) 0f else 1f, tween(ms), label = "home metadata")
    // Episode numbers and remaining time can already be visible before the lookup.
    val factsModifier = if (number != null || left != null) Modifier else Modifier.graphicsLayer { alpha = metadata.value }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomStart) {
            val logo = stage.logo
            if (logo == null) StageHead(name)
            else key(logo) {
                var ready by remember { mutableStateOf(false) }
                val art = animateFloatAsState(if (ready) 1f else 0f, tween(ms), label = "home title art")
                StageHead(name, Modifier.graphicsLayer { alpha = 1f - art.value })
                StageTitleArt(
                    logo, null, Modifier.width(ART_WIDTH.mpx).heightIn(max = ART_HEIGHT.mpx).fillMaxSize().graphicsLayer { alpha = art.value },
                    alignment = Alignment.BottomStart, onShown = { ready = true }, onFailed = { stage.logo = null },
                )
            }
        }
        StageFacts(facts.joinToString(DOT), more.joinToString(DOT), factsModifier.padding(top = 20.mpx))
        Text(
            info?.plot.orEmpty().trim(), style = stageText(26, 500).copy(lineHeight = 37.mpxSp), color = StageColors.Body,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.mpx).graphicsLayer { alpha = plot.value },
        )
    }
}

/** A channel: its logo and what is on, or its name when that is not known. */
@Composable
internal fun ChannelStageFace(name: String, programme: String?, left: String?, plate: @Composable (Modifier) -> Unit) {
    Column(Modifier.fillMaxSize().padding(bottom = 36.mpx), verticalArrangement = Arrangement.Bottom) {
        plate(Modifier.size(144.mpx, 94.mpx))
        StageHead(programme ?: name, Modifier.padding(top = 22.mpx))
        if (programme != null) StageFacts(name, left.orEmpty(), Modifier.padding(top = 10.mpx))
    }
}

@Composable
private fun HeadStageFace(head: String, line: String, more: String?) {
    Column(Modifier.fillMaxSize().padding(bottom = 36.mpx), verticalArrangement = Arrangement.Bottom) {
        StageHead(head)
        StageFacts(line, more.orEmpty(), Modifier.padding(top = 10.mpx))
    }
}

@Composable
private fun StageHead(text: String, modifier: Modifier = Modifier) = Text(
    text, style = stageText(52, 700, (-1).mpxSp).copy(lineHeight = 60.mpxSp), color = StageColors.Text,
    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = modifier,
)

@Composable
private fun StageFacts(facts: String, more: String, modifier: Modifier = Modifier) {
    Row(modifier.heightIn(min = 36.mpx), horizontalArrangement = Arrangement.spacedBy(20.mpx), verticalAlignment = Alignment.CenterVertically) {
        if (facts.isNotEmpty()) Text(
            facts, style = stageText(26, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
        if (more.isNotEmpty()) Text(
            more, style = stageText(26, 500), color = StageColors.Body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
    }
}

private const val DOT = " · "
