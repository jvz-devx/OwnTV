package tv.own.owntv.features.search

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.core.content.SearchKind
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.epg.displayLogoUrl
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.features.home.timeLeftText
import tv.own.owntv.features.live.LivePlate
import tv.own.owntv.features.shell.components.vodRating
import tv.own.owntv.posters.PosterTitle
import tv.own.owntv.ui.components.PosterImage
import tv.own.owntv.ui.components.formatCount
import tv.own.owntv.ui.components.rememberShownTitles
import tv.own.owntv.ui.stage.PlaylistMark
import tv.own.owntv.ui.stage.StageHeartCell
import tv.own.owntv.ui.stage.StagePlaylistMark
import tv.own.owntv.ui.stage.StagePoster
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.StageRow
import tv.own.owntv.ui.stage.StageTag
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

@Composable
internal fun SearchKind.label(): String = stringResource(
    when (this) {
        SearchKind.LIVE -> R.string.search_channels
        SearchKind.TV_SHOWS -> R.string.search_on_tv
        SearchKind.MOVIES -> R.string.common_nav_movies
        SearchKind.SERIES -> R.string.common_nav_series
    },
)

/** "Channels 9" above a kind of results. */
@Composable
internal fun SearchHeading(text: String, count: Int?, modifier: Modifier = Modifier) {
    Row(modifier.padding(start = 12.mpx), horizontalArrangement = Arrangement.spacedBy(14.mpx)) {
        Text(text, style = stageText(28, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.alignByBaseline())
        if (count != null) Text(formatCount(count), style = stageText(24, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.alignByBaseline())
    }
}

/** How far a programme is: minutes left and how much of it has passed. */
internal data class OnNow(val minutesLeft: Long, val progress: Float)

/**
 * A channel found, with its heart beside it. The arrow towards the end goes to the heart, OK there adds or
 * takes away the favourite; the row stays marked meanwhile, so it is clear whose heart it is.
 */
@Composable
internal fun SearchChannelRow(
    channel: ChannelEntity,
    line: String?,
    now: OnNow?,
    showNumber: Boolean,
    mark: PlaylistMark?,
    favorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    row: FocusRequester,
    onFocus: (onHeart: Boolean) -> Unit,
) {
    val name = remember(channel.name) { ProviderTags.parse(channel.name) }
    val heart = remember { FocusRequester() }
    var rowFocused by remember { mutableStateOf(false) }
    var heartFocused by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(ROW_HEIGHT.mpx), horizontalArrangement = Arrangement.spacedBy(8.mpx)) {
        SearchLine(
            title = name.name, line = line, now = now, logoUrl = channel.displayLogoUrl, channelName = channel.name, onClick = onClick,
            tags = name.tags, mark = mark,
            number = if (showNumber) channel.number?.let { formatChannelNumber(it) }.orEmpty() else null,
            held = heartFocused,
            modifier = Modifier
                .weight(1f, fill = false)
                .focusRequester(row)
                .focusProperties { end = heart }
                .onFocusChanged { rowFocused = it.isFocused; if (it.isFocused) onFocus(false) },
        )
        StageHeartCell(
            favorite = favorite,
            label = stringResource(if (favorite) R.string.content_remove_favourite else R.string.content_add_favourite),
            onToggle = onToggleFavorite,
            visible = favorite || rowFocused,
            modifier = Modifier
                .focusRequester(heart)
                .focusProperties { start = row }
                .onFocusChanged { heartFocused = it.isFocused; if (it.isFocused) onFocus(true) },
        )
    }
}

/** One channel or programme: number, logo, name with a line under it, and at the end how long it still runs. */
@Composable
internal fun SearchLine(
    title: String,
    line: String?,
    now: OnNow?,
    logoUrl: String?,
    /** Whose logo that is, for when there is none. */
    channelName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tags: List<String> = emptyList(),
    mark: PlaylistMark? = null,
    /** Null leaves the number's place out. */
    number: String? = null,
    /** The focus is on this row's heart. */
    held: Boolean = false,
) {
    // Hold OK does nothing here: the options of an item are where OK takes you.
    StageRow(
        onClick = onClick, onLongClick = {}, height = ROW_HEIGHT.mpx, horizontalPadding = 12.mpx, gap = 18.mpx,
        modifier = modifier
            .widthIn(max = SearchFit.ROW_WIDTH.mpx)
            .fillMaxWidth()
            .then(if (held) Modifier.background(StageColors.Raised, RoundedCornerShape(StageRadii.Row)) else Modifier),
    ) { focused ->
        if (number != null) {
            Text(
                number, style = stageText(24, 500).copy(textAlign = androidx.compose.ui.text.style.TextAlign.End, fontFeatureSettings = "tnum"),
                color = if (focused) StageColors.Muted else StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(56.mpx),
            )
        }
        LivePlate(logoUrl, 96.mpx, 60.mpx, name = channelName)
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.mpx), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title, style = stageText(31, 600), color = if (held) stageAccent.accent else StageColors.Text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                tags.forEach { StageTag(it) }
                mark?.let { StagePlaylistMark(it) }
            }
            if (!line.isNullOrBlank()) Text(line, style = stageText(24, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (now != null) {
            // As wide as the time is long. It is measured before the names, which get what is left and end in dots.
            Column(Modifier.widthIn(min = 150.mpx).width(IntrinsicSize.Max), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.mpx)) {
                Text(timeLeftText(now.minutesLeft), style = stageText(24, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                StageProgress(now.progress, Modifier.fillMaxWidth(), flat = true)
            }
        }
    }
}

/**
 * Films or series side by side. A line that scrolls keeps its place: Up and Down come back to the poster
 * they left from. In a grid they stay in their column.
 */
@Composable
internal fun SearchPosters(
    entry: SearchEntry.Posters,
    state: LazyListState,
    requesterFor: (String) -> FocusRequester,
    onFocus: (SearchItem) -> Unit,
    onClick: (SearchItem) -> Unit,
) {
    val titles = rememberShownTitles()
    var last by remember { mutableStateOf(entry.items.first().key) }
    LazyRow(
        state = state,
        // The focus fill reaches outside the picture.
        contentPadding = PaddingValues(start = 12.mpx, end = 12.mpx, top = 12.mpx, bottom = 12.mpx),
        horizontalArrangement = Arrangement.spacedBy(SearchFit.POSTER_GAP.mpx),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (entry.grid) Modifier else Modifier.focusProperties {
                    onEnter = {
                        if (requestedFocusDirection == FocusDirection.Down || requestedFocusDirection == FocusDirection.Up) {
                            // After an update the film that had the focus can be gone.
                            val to = entry.items.firstOrNull { it.key == last } ?: entry.items.first()
                            runCatching { requesterFor(to.key).requestFocus() }
                        }
                    }
                },
            )
            .focusGroup(),
    ) {
        items(entry.items, key = { it.key }) { item ->
            val poster = when (item) {
                is SearchItem.Movie -> PosterArt(titles.of(item.movie.name), item.movie.posterUrl, PosterTitle.movie(item.movie), item.movie.rating)
                is SearchItem.Series -> PosterArt(titles.of(item.series.name), item.series.posterUrl, PosterTitle.series(item.series), item.series.rating)
                else -> return@items
            }
            StagePoster(
                title = poster.title,
                onClick = { onClick(item) },
                width = SearchFit.POSTER_WIDTH.mpx,
                height = 246.mpx,
                compact = true,
                rating = poster.rating?.takeIf { it > 0 }?.let { vodRating(it) },
                onLongClick = {},
                artworkUsesFocusPalette = false,
                modifier = Modifier
                    .focusRequester(requesterFor(item.key))
                    .onFocusChanged { if (it.isFocused) { last = item.key; onFocus(item) } },
            ) {
                PosterImage(poster.url, poster.lookUp, Modifier.fillMaxSize().background(StageColors.Raised)) {
                    tv.own.owntv.ui.components.TitleCover(poster.title)
                }
            }
        }
    }
}

private class PosterArt(val title: String, val url: String?, val lookUp: PosterTitle, val rating: Double?)

private fun formatChannelNumber(number: Int): String = String.format(java.util.Locale.getDefault(), "%d", number)

/** The height of a channel or programme row. */
private const val ROW_HEIGHT = 78
