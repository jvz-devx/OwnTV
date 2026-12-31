package tv.own.owntv.features.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.epg.displayLogoUrl
import tv.own.owntv.core.live.EpgNowNext
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.features.home.timeLeftText
import tv.own.owntv.features.live.minutesLeft
import tv.own.owntv.features.live.PicturePlate
import tv.own.owntv.features.live.progressOf
import tv.own.owntv.features.settings.dotSeparator
import tv.own.owntv.features.shell.components.VodTitleInfo
import tv.own.owntv.features.shell.components.vodRating
import tv.own.owntv.features.shell.components.vodRuntime
import tv.own.owntv.player.ExoPreviewSurface
import tv.own.owntv.player.LivePreviewEngine
import tv.own.owntv.ui.components.ChannelLogoTile
import tv.own.owntv.ui.components.ChannelNamePlate
import tv.own.owntv.ui.components.FailedPictures
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.OwnTVSpinner
import tv.own.owntv.ui.components.TitleCover
import tv.own.owntv.ui.components.isResizablePictureUrl
import tv.own.owntv.ui.components.rememberShownTitles
import tv.own.owntv.ui.format.localizedInteger
import tv.own.owntv.ui.format.rememberSystemTimeFormatter
import tv.own.owntv.ui.stage.PlaylistMark
import tv.own.owntv.ui.stage.StagePlaylistMark
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.StageTag
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageText

/*
 * What is beside the results: more about the one in focus. Only to read, the focus never goes there.
 */

/** A channel: the live preview, and what is on it now and next. */
@Composable
internal fun SearchChannelDetails(
    channel: ChannelEntity,
    category: String?,
    nowNext: EpgNowNext?,
    engine: LivePreviewEngine,
    showVideo: Boolean,
    singleSessionBlocked: Boolean,
    nowMs: Long,
    modifier: Modifier = Modifier,
) {
    val state by engine.state.collectAsStateWithLifecycle()
    val playing = showVideo && state != LivePreviewEngine.State.ERROR && state != LivePreviewEngine.State.IDLE
    val formatTime = rememberSystemTimeFormatter()
    val sep = dotSeparator()
    Column(modifier) {
        Box(DetailsPicture, contentAlignment = Alignment.Center) {
            ChannelLogoTile(logoUrl = channel.displayLogoUrl, modifier = Modifier.size(224.mpx, 170.mpx), fill = Color.Transparent) {
                ChannelNamePlate(channel.name, PicturePlate)
            }
            if (playing) ExoPreviewSurface(engine = engine, modifier = Modifier.fillMaxSize())
            if (showVideo && state == LivePreviewEngine.State.LOADING) OwnTVSpinner(sizeDp = 28)
            if (singleSessionBlocked && !playing) {
                Text(
                    stringResource(R.string.content_preview_single_stream), style = stageText(22, 500), color = Color.White,
                    modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.8f)).padding(horizontal = 16.mpx, vertical = 8.mpx),
                )
            }
        }
        DetailsTitle(ProviderTags.parse(channel.name).name)
        category?.takeIf { it.isNotBlank() }?.let { DetailsLine(ProviderTags.parse(it).name) }
        val now = nowNext?.now
        if (now != null) {
            Text(
                now.title, style = stageText(28, 600), color = StageColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 22.mpx),
            )
            val details = nowNext.nowDetails
            DetailsLine(
                (
                    listOf(stringResource(R.string.content_live_time_range_plain, formatTime(now.startMs), formatTime(now.stopMs))) +
                        details?.categoryList.orEmpty() +
                        listOfNotNull(details?.year?.let { localizedInteger(it, grouping = false) }, details?.rating)
                    ).joinToString(sep),
            )
            Row(Modifier.padding(top = 14.mpx), horizontalArrangement = Arrangement.spacedBy(16.mpx), verticalAlignment = Alignment.CenterVertically) {
                StageProgress(progressOf(now, nowMs), Modifier.weight(1f))
                Text(timeLeftText(minutesLeft(now, nowMs)), style = stageText(24, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            DetailsText(now.description, lines = 4)
        }
        nowNext?.next?.let { next ->
            Text(
                formatTime(next.startMs) + "  " + next.title, style = stageText(24, 500), color = StageColors.Muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 18.mpx),
            )
        }
    }
}

/** A film or a series: its picture, year, length and rating, where it comes from, the story and who is in it. */
@Composable
internal fun SearchTitleDetails(info: VodTitleInfo, category: String?, mark: PlaylistMark?, series: Boolean, modifier: Modifier = Modifier) {
    val sep = dotSeparator()
    Column(modifier) {
        val backdrop = info.backdropUrl?.takeIf { it.isNotBlank() }
        val picture = backdrop ?: info.posterUrl?.takeIf { it.isNotBlank() }
        Box(DetailsPicture, contentAlignment = Alignment.Center) {
            var failed by remember(picture) {
                mutableStateOf(!isResizablePictureUrl(picture) && picture in FailedPictures.shared)
            }
            if (picture == null || failed) TitleCover(rememberShownTitles().headline(info.title))
            else AsyncImage(
                model = picture, contentDescription = null, modifier = Modifier.fillMaxSize(), onError = { failed = true },
                // A poster is taller than this place: show all of it rather than a strip from its middle.
                contentScale = if (backdrop != null) ContentScale.Crop else ContentScale.Fit,
            )
        }
        DetailsTitle(rememberShownTitles().headline(info.title))
        val kind = stringResource(if (series) R.string.search_series else R.string.search_movie)
        val parts = listOfNotNull(kind, info.year?.let { localizedInteger(it, grouping = false) }, info.runtimeSecs?.let { vodRuntime(it) })
        val star = StageColors.RatingStar
        Text(
            buildAnnotatedString {
                append(parts.joinToString(sep))
                info.rating?.let { rating ->
                    append(sep)
                    withStyle(SpanStyle(color = star)) { append("★") }
                    append(" " + vodRating(rating))
                }
            },
            style = stageText(24, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.mpx),
        )
        if (info.genres.isNotEmpty()) DetailsLine(info.genres.joinToString(", "))
        if (!category.isNullOrBlank() || mark != null || info.tags.isNotEmpty()) {
            Row(Modifier.padding(top = 4.mpx), horizontalArrangement = Arrangement.spacedBy(14.mpx), verticalAlignment = Alignment.CenterVertically) {
                if (!category.isNullOrBlank()) Text(
                    ProviderTags.parse(category).name, style = stageText(24, 500), color = StageColors.Muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                info.tags.forEach { StageTag(it) }
                mark?.let { StagePlaylistMark(it) }
            }
        }
        DetailsText(info.plot, lines = 6)
        if (info.cast.isNotEmpty()) {
            Text(
                info.cast.take(5).joinToString(", ") { it.name }, style = stageText(24, 500).copy(lineHeight = 34.mpxSp), color = StageColors.Muted,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 16.mpx),
            )
        }
    }
}

private val DetailsPicture: Modifier
    @Composable get() = Modifier
        .fillMaxWidth()
        .aspectRatio(16f / 9f)
        .clip(RoundedCornerShape(StageRadii.Poster))
        .background(StageColors.Panel)

@Composable
private fun DetailsTitle(text: String) = Text(
    text, style = stageText(34, 700), color = StageColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 20.mpx),
)

@Composable
private fun DetailsLine(text: String) = Text(
    text, style = stageText(24, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.mpx),
)

@Composable
private fun DetailsText(text: String?, lines: Int) {
    if (text.isNullOrBlank()) return
    Text(
        text, style = stageText(24, 400).copy(lineHeight = 34.mpxSp), color = StageColors.Body,
        maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 18.mpx),
    )
}
