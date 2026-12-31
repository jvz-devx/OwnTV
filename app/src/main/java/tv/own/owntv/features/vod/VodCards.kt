package tv.own.owntv.features.vod

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import org.json.JSONArray
import tv.own.owntv.R
import tv.own.owntv.features.shell.components.MediaDetailsUi
import tv.own.owntv.features.shell.components.VodTitleInfo
import tv.own.owntv.features.shell.components.vodRating
import tv.own.owntv.features.shell.components.vodRuntime
import tv.own.owntv.ui.components.FailedPictures
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.TitleCover
import tv.own.owntv.ui.components.rememberShownTitles
import tv.own.owntv.ui.format.forOneLine
import tv.own.owntv.ui.format.localizedInteger
import tv.own.owntv.ui.stage.LocalPictureFocus
import tv.own.owntv.ui.stage.PlaylistMark
import tv.own.owntv.ui.stage.PosterLabel
import tv.own.owntv.ui.stage.PosterSpot
import tv.own.owntv.ui.stage.StageHeart
import tv.own.owntv.ui.stage.StagePlaylistMark
import tv.own.owntv.ui.stage.StagePosterLabel
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.StageRow
import tv.own.owntv.ui.stage.placeholderIconColor
import tv.own.owntv.ui.stage.posterSpot
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/** "136 titles" / "32 series". */
@Composable
internal fun vodCount(series: Boolean, count: Int): String =
    pluralStringResource(if (series) R.plurals.content_vod_series_count else R.plurals.content_vod_title_count, count, count)

/**
 * The artwork of a poster. Without one, or when there is no picture at [url] ([onFailed]), a cover drawn from [title];
 * only what has no title gets the glyph of its section.
 * [spot] knows what is shown here, for a poster that can fly to the page of its title.
 */
@Composable
internal fun VodPosterArt(url: String?, placeholder: OwnTVIcon, title: String? = null, spot: PosterSpot? = null, onFailed: () -> Unit = {}) {
    var failed by remember(url) { mutableStateOf(url in FailedPictures.shared) }
    if (failed) LaunchedEffect(url) { onFailed() }
    // The cover stays under a picture that is found later, until that is there.
    var hadCover by remember { mutableStateOf(false) }
    var isLoaded by remember(url) { mutableStateOf(false) }
    Box((if (spot != null) Modifier.posterSpot(spot) else Modifier).fillMaxSize().background(StageColors.Raised), contentAlignment = Alignment.Center) {
        if (!url.isNullOrBlank() && !failed) {
            if (hadCover && !isLoaded && !title.isNullOrBlank()) TitleCover(title)
            AsyncImage(
                model = url, contentDescription = null, contentScale = ContentScale.Crop,
                onLoading = { spot?.lost() }, onSuccess = { spot?.loaded(url, it); if (hadCover) isLoaded = true }, onError = { spot?.lost(); failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        } else if (!title.isNullOrBlank()) {
            SideEffect { hadCover = true }
            TitleCover(title)
        } else {
            UntitledPlaceholderIcon(placeholder)
        }
    }
}

/** Isolated so reading [LocalPictureFocus] on focus moves only recomposes untitled fallback glyphs. */
@Composable
private fun UntitledPlaceholderIcon(placeholder: OwnTVIcon) {
    val tint = placeholderIconColor(LocalStagePalette.current, LocalPictureFocus.current.value)
    OwnTVIcon(placeholder, tint, Modifier.size(56.mpx))
}

/** The empty heart of a title taken out of the favourites, where the red one was. */
@Composable
internal fun BoxScope.RemovedHeart() {
    Box(
        Modifier.align(Alignment.BottomEnd).padding(start = 8.mpx, top = 8.mpx, end = 8.mpx, bottom = 14.mpx).size(44.mpx)
            .background(Color(10, 13, 13).copy(alpha = 0.92f), RoundedCornerShape(StageRadii.Poster)),
        contentAlignment = Alignment.Center,
    ) { OwnTVIcon(OwnTVIcon.FAVORITE, Color.White, Modifier.size(28.mpx)) }
}

/** "2026 · 1 h 42 min · 8.4", as far as it is known. */
@Composable
internal fun factParts(year: Int?, runtimeSecs: Int?, rating: Double?): List<String> = listOfNotNull(
    year?.let { localizedInteger(it, grouping = false) },
    runtimeSecs?.takeIf { it > 0 }?.let { vodRuntime(it) },
    rating?.takeIf { it > 0 }?.let { "★ " + vodRating(it) },
)

/** The details page of [info]. */
@Composable
internal fun vodDetails(info: VodTitleInfo) = MediaDetailsUi(
    title = rememberShownTitles().of(info.title),
    backdropUrl = info.backdropUrl,
    posterUrl = info.posterUrl,
    metaLine = (factParts(info.year, info.runtimeSecs, info.rating) + info.tags).joinToString(" · "),
    genres = info.genres,
    plot = info.plot,
    cast = info.cast,
    logoUrl = info.logoUrl,
    asScene = true,
)

/** The strings of a stored JSON list, such as the genres. Empty when there is none or it cannot be read. */
internal fun jsonStrings(json: String?): List<String> {
    if (json.isNullOrBlank()) return emptyList()
    return runCatching {
        val list = JSONArray(json)
        (0 until list.length()).mapNotNull { list.optString(it).takeIf(String::isNotBlank) }
    }.getOrDefault(emptyList())
}

/** One line about the title in focus: the facts, the genres and the start of the plot. */
@Composable
internal fun VodTitleLine(info: VodTitleInfo, modifier: Modifier = Modifier) {
    val facts = (factParts(info.year, info.runtimeSecs, info.rating) + info.genres.take(2)).joinToString(" · ")
    val plot = remember(info.plot) { info.plot?.trim()?.forOneLine()?.replace('\n', ' ').orEmpty() }
    val factInk = StageColors.ItemText
    val text: AnnotatedString = buildAnnotatedString {
        withStyle(SpanStyle(color = factInk)) { append(facts) }
        if (facts.isNotEmpty() && plot.isNotEmpty()) append("   ")
        append(plot)
    }
    if (text.isNotEmpty()) {
        Text(text, style = stageText(24, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier.fillMaxWidth())
    }
}

/** How high a row of the list view is. */
internal val VodRowHeight = 118.mpx

/** A title in the list view: the poster small, the name, the facts, and the heart at the end. */
@Composable
internal fun VodListRow(
    card: VodCard,
    /** The name of [card] as it is shown. */
    name: String,
    posterUrl: String?,
    onPosterFailed: () -> Unit,
    placeholder: OwnTVIcon,
    progress: VodProgress?,
    mark: PlaylistMark?,
    /** Null where no heart is drawn; false for a title taken out of the favourites a moment ago. */
    heart: Boolean?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: PosterLabel? = null,
) {
    StageRow(
        onClick = onClick, onLongClick = onLongClick, height = VodRowHeight, horizontalPadding = 12.mpx, gap = 20.mpx, modifier = modifier.fillMaxWidth(),
        picture = { Box(Modifier.size(66.mpx, 94.mpx).clip(RoundedCornerShape(StageRadii.Plate))) { VodPosterArt(posterUrl, placeholder, title = name, onFailed = onPosterFailed) } },
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.mpx)) {
            Text(name, style = stageText(28, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val line = factParts(card.year, card.runtimeSecs, card.rating).joinToString(" · ")
            if (line.isNotEmpty()) Text(line, style = stageText(24, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (progress != null && !progress.finished && progress.fraction > 0f) StageProgress(progress.fraction, Modifier.padding(top = 4.mpx).width(260.mpx), flat = true)
        }
        label?.let { StagePosterLabel(it) }
        if (progress?.finished == true) OwnTVIcon(OwnTVIcon.CHECK, StageColors.Muted, Modifier.size(28.mpx))
        mark?.let { StagePlaylistMark(it) }
        if (heart != null) StageHeart(heart, 30)
    }
}
