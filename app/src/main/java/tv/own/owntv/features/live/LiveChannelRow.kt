package tv.own.owntv.features.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.epg.displayLogoUrl
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.core.live.ProviderName
import tv.own.owntv.core.parser.XtEpgEntry
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.drawStageGlyph
import tv.own.owntv.ui.stage.drawnAt
import tv.own.owntv.ui.stage.LocalPictureFocus
import tv.own.owntv.ui.stage.PlaylistMark
import tv.own.owntv.ui.stage.StageHeartCell
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.drawPlaylistMarkRing
import tv.own.owntv.ui.stage.drawStageProgress
import tv.own.owntv.ui.stage.flatProgressColors
import tv.own.owntv.ui.stage.fromStart
import tv.own.owntv.ui.stage.line
import tv.own.owntv.ui.stage.middle
import tv.own.owntv.ui.stage.rememberKeptMeasurer
import tv.own.owntv.ui.stage.shownOn
import tv.own.owntv.ui.stage.spokenAs
import tv.own.owntv.ui.stage.stageSelectedBar
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** The size of a channel list: the row with its heart is this wide, and the rows are this far apart. */
internal val ChannelRowWidth = 824.mpx
internal val ChannelRowHeight = 78.mpx
internal val ChannelRowGap = 8.mpx

/**
 * A channel in Live TV and in the lists over the player, with its heart beside it.
 *
 * The channel and the heart are two stops of the focus. The arrows to the side go from one to the other here
 * ([rowMove]). Past them the list decides: [onStart] and [onEnd]. Those two need a new press, so a held arrow
 * stops at the channel or the heart and does not run out of the list. [rowModifier] and [heartModifier] take
 * the list's focus requesters, [modifier] the keys that mean the same on both.
 *
 * While the heart has the focus the channel's name is in the accent, so it stays clear whose heart it is.
 * [playing] marks the channel on screen in the lists over the player. [trailing] replaces the time left.
 */
@Composable
internal fun LiveChannelRow(
    channel: ChannelEntity,
    name: ProviderName,
    now: XtEpgEntry?,
    nowMs: Long = 0L,
    favorite: Boolean,
    showNumber: Boolean,
    mark: PlaylistMark?,
    onFocus: (RowPart) -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onStart: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
    rowModifier: Modifier = Modifier,
    heartModifier: Modifier = Modifier,
    /** Null leaves the heart out. */
    onToggleFavorite: (() -> Unit)?,
    playing: Boolean = false,
    trailing: String? = null,
    /** Optional minute clock read inside the row only when a live programme needs time left / progress. */
    clock: State<Long>? = null,
    channelStep: ChannelStep? = null,
) {
    val layoutDirection = LocalLayoutDirection.current
    val rowFocus = remember { FocusRequester() }
    val heartFocus = remember { FocusRequester() }
    var onChannel by remember { mutableStateOf(false) }
    var onHeart by remember { mutableStateOf(false) }
    val accent = stageAccent.accent
    val shape = RoundedCornerShape(StageRadii.Row)
    Row(
        modifier.fillMaxWidth().height(ChannelRowHeight).onPreviewKeyEvent { e ->
            val direction = e.key.horizontalDirection(layoutDirection) ?: return@onPreviewKeyEvent false
            if (e.type == KeyEventType.KeyDown) {
                val again = e.nativeKeyEvent.repeatCount > 0
                when (rowMove(direction, if (onHeart) RowPart.HEART else RowPart.CHANNEL, onToggleFavorite != null)) {
                    RowMove.TO_HEART -> runCatching { heartFocus.requestFocus() }
                    RowMove.TO_CHANNEL -> runCatching { rowFocus.requestFocus() }
                    RowMove.OUT_START -> if (!again) onStart()
                    RowMove.OUT_END -> if (!again) onEnd()
                }
            }
            true
        },
        horizontalArrangement = Arrangement.spacedBy(8.mpx),
    ) {
        StageSurface(
            onClick = onClick,
            onLongClick = onLongClick,
            radius = StageRadii.Row,
            idle = Modifier
                .then(if (onHeart) Modifier.background(StageColors.Raised, shape) else Modifier)
                .then(if (playing) Modifier.stageSelectedBar(accent, 18.mpx) else Modifier),
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .then(rowModifier)
                .focusRequester(rowFocus)
                .onFocusChanged {
                    onChannel = it.hasFocus
                    if (it.hasFocus) onFocus(RowPart.CHANNEL)
                },
            // The words and the logo look at the focus themselves, so a step through the list does not compose them again.
            providePalette = false,
        ) {
            val number = if (showNumber) channel.number?.toString().orEmpty() else null
            val atMs = if (trailing == null && now != null) (clock?.value ?: nowMs) else 0L
            LiveChannelRowBody(
                channel = channel,
                name = name,
                line = now?.title,
                mark = mark,
                number = number,
                channelStep = channelStep,
                catchup = channel.catchup,
                end = trailing ?: now?.let { timeLeftInRowText(minutesLeft(it, atMs)) },
                progress = if (trailing == null && now != null) progressOf(now, atMs) else null,
                marked = onHeart || playing,
                endMarked = trailing != null && playing,
            )
        }
        if (onToggleFavorite != null) StageHeartCell(
            favorite = favorite,
            label = stringResource(if (favorite) R.string.content_remove_favourite else R.string.content_add_favourite),
            onToggle = onToggleFavorite,
            visible = onChannel || favorite,
            modifier = heartModifier
                .focusRequester(heartFocus)
                .onFocusChanged {
                    onHeart = it.hasFocus
                    if (it.hasFocus) onFocus(RowPart.HEART)
                },
        )
    }
}

private const val PLATE_WIDTH = 96
private const val PLATE_HEIGHT = 60

/**
 * The inside of a channel row: the logo plate, the name with its tags and marks, and [line] under it.
 * Reused by Live TV (with what is on now) and Watch back (with how far back it goes).
 */
@Composable
internal fun LiveChannelRowBody(
    channel: ChannelEntity,
    name: ProviderName,
    line: String?,
    mark: PlaylistMark?,
    number: String? = null,
    catchup: Boolean = channel.catchup,
    end: String? = null,
    progress: Float? = null,
    marked: Boolean = false,
    endMarked: Boolean = false,
    channelStep: ChannelStep? = null,
) {
    ChannelWords(
        channelStep = channelStep,
        channelId = channel.id,
        number = number,
        name = name,
        catchup = catchup,
        mark = mark,
        now = line,
        end = end,
        progress = progress,
        marked = marked,
        endMarked = endMarked,
    )
    val plate = Modifier.padding(start = numberRoom(number).mpx)
    Box(if (channelStep == null) plate else plate.drawnAt { Offset(0f, channelStep.offset(channel.id) * 9.mpx.toPx()) }) {
        LivePlate(channel.displayLogoUrl, PLATE_WIDTH.mpx, PLATE_HEIGHT.mpx, StageRadii.Plate, channel.name)
    }
}

/** The place of the number. Five digits take a wider one, so they do not touch the logo. */
private fun numberRoom(number: String?): Int = when {
    number == null -> 14
    number.length > 4 -> 78
    else -> 56
}

/**
 * What a row says: the number in the middle of its place, then around the logo the name with its tags and marks, the
 * programme below it, and at the end [end] with the bar of [progress] below that. What is marked is in the accent. The
 * colors are chosen while drawing: the focus only draws a row again.
 */
@Composable
private fun ChannelWords(
    channelStep: ChannelStep?,
    channelId: Long,
    number: String?,
    name: ProviderName,
    catchup: Boolean,
    mark: PlaylistMark?,
    now: String?,
    end: String?,
    /** Null: no bar, and [end] is as wide as it needs. */
    progress: Float?,
    marked: Boolean,
    endMarked: Boolean,
) {
    val measurer = rememberKeptMeasurer()
    val numberStyle = stageText(if (number.orEmpty().length > 3) 22 else 24, 500).copy(fontFeatureSettings = "tnum")
    val nameStyle = stageText(31, 600).copy(lineHeight = 38.mpxSp)
    val tagStyle = stageText(22, 500)
    val markStyle = stageText(20, 700)
    val nowStyle = stageText(24, 500).copy(lineHeight = 30.mpxSp)
    val endStyle = if (progress == null) stageText(24, 500) else stageText(24, 500).copy(lineHeight = 28.mpxSp)
    val pagePalette = LocalStagePalette.current
    val pageAccent = stageAccent.accent
    val focused = LocalPictureFocus.current
    Spacer(
        Modifier
            .fillMaxSize()
            .spokenAs(listOf(number, name.name) + name.tags + listOf(mark?.text, now, end))
            .drawWithCache {
                val gap = 12.mpx.roundToPx()
                val numberPlace = numberRoom(number).mpx.roundToPx()
                val start = numberPlace + PLATE_WIDTH.mpx.roundToPx() + 18.mpx.roundToPx()
                val rowEnd = size.width.toInt() - 20.mpx.roundToPx()

                val numberText = number?.let { measurer.line(it, numberStyle, numberPlace) }
                val endRoom = (if (progress == null) 260 else 150).mpx.roundToPx()
                val endText = end?.let { measurer.line(it, endStyle, endRoom) }
                val endWidth = if (progress == null) endText?.size?.width ?: 0 else endRoom
                val endStart = rowEnd - endWidth
                val barTop = (endText?.size?.height ?: 0) + 7.mpx.roundToPx()
                val barHeight = 5.mpx.roundToPx()
                val endHeight = if (progress == null) endText?.size?.height ?: 0 else barTop + barHeight

                val room = (if (endText == null) rowEnd else endStart - 20.mpx.roundToPx()) - start
                val tagTexts = name.tags.map { measurer.line(it, tagStyle, room) }
                val catchupSize = if (catchup) 22.mpx.roundToPx() else 0
                val markText = mark?.let { measurer.line(it.text, markStyle, room) }
                val markWidth = if (markText == null) 0 else maxOf(34.mpx.roundToPx(), markText.size.width + 2 * 6.mpx.roundToPx())
                val markHeight = 28.mpx.roundToPx()
                val behindName = tagTexts.sumOf { it.size.width + gap } + (if (catchup) catchupSize + gap else 0) + (if (markText != null) markWidth + gap else 0)
                val nameText = measurer.line(name.name, nameStyle, room - behindName)
                val nowText = now?.let { measurer.line(it, nowStyle, room) }

                val lineHeight = maxOf(nameText.size.height, tagTexts.maxOfOrNull { it.size.height } ?: 0, if (markText != null) markHeight else 0)
                val wordsHeight = lineHeight + (nowText?.size?.height ?: 0)
                val rowHeight = maxOf(PLATE_HEIGHT.mpx.roundToPx(), wordsHeight, endHeight)
                val rowTop = middle(size.height.toInt(), rowHeight)
                val lineTop = rowTop + middle(rowHeight, wordsHeight)
                val endTop = rowTop + middle(rowHeight, endHeight)
                fun inLine(from: Int, width: Int, height: Int) = fromStart(from, lineTop + middle(lineHeight, height), width)
                onDrawBehind {
                    val palette = if (focused.value) pagePalette.onFocus else pagePalette
                    val accent = if (focused.value) palette.focusInk else pageAccent
                    if (numberText != null) {
                        val at = fromStart(middle(numberPlace, numberText.size.width), rowTop + middle(rowHeight, numberText.size.height), numberText.size.width)
                        val shift = (channelStep?.offset(channelId) ?: 0f) * 13.mpx.toPx()
                        drawText(numberText, if (marked) accent else palette.dim, at + Offset(0f, shift))
                    }
                    drawText(nameText, if (marked) accent else palette.text, inLine(start, nameText.size.width, nameText.size.height))
                    var next = start + nameText.size.width + gap
                    for (tag in tagTexts) {
                        drawText(tag, palette.tagText, inLine(next, tag.size.width, tag.size.height))
                        next += tag.size.width + gap
                    }
                    if (catchup) {
                        drawStageGlyph(OwnTVIcon.REWIND, palette.dim, inLine(next, catchupSize, catchupSize), catchupSize.toFloat())
                        next += catchupSize + gap
                    }
                    if (markText != null && mark != null) {
                        val markColor = mark.shownOn(palette)
                        val at = inLine(next, markWidth, markHeight)
                        inset(at.x, at.y, size.width - at.x - markWidth, size.height - at.y - markHeight) {
                            drawPlaylistMarkRing(markColor)
                            val left = middle(markWidth, markText.size.width)
                            drawText(markText, markColor, Offset(left.toFloat(), middle(markHeight, markText.size.height).toFloat()))
                        }
                    }
                    if (nowText != null) drawText(nowText, palette.muted, fromStart(start, lineTop + lineHeight, nowText.size.width))
                    if (endText != null) drawText(endText, if (endMarked) accent else palette.muted, fromStart(endStart, endTop, endText.size.width))
                    if (progress != null) {
                        val at = fromStart(endStart, endTop + barTop, endWidth)
                        inset(at.x, at.y, size.width - at.x - endWidth, size.height - at.y - barHeight) { drawStageProgress(flatProgressColors(palette), progress) }
                    }
                }
            },
    )
}

/** "31 min left", "4 h left". */
@Composable
private fun timeLeftInRowText(minutes: Long): String = when (val left = timeLeftInRow(minutes)) {
    is TimeLeft.Minutes -> stringResource(R.string.home_time_left, stringResource(R.string.player_duration_minutes, left.minutes))
    is TimeLeft.Hours -> stringResource(R.string.live_hours_left, left.hours)
}

/** What an empty Favorites list says: how a channel gets there. */
@Composable
internal fun NoFavorites(modifier: Modifier = Modifier) {
    Column(modifier.widthIn(max = 660.mpx), verticalArrangement = Arrangement.spacedBy(14.mpx)) {
        Text(
            stringResource(R.string.live_favorites_empty_title), style = stageText(36, 700), color = StageColors.Text,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Text(
            stringResource(R.string.live_favorites_empty_text), style = stageText(28, 500).copy(lineHeight = 40.mpxSp), color = StageColors.Muted,
            maxLines = 6, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The keys on a channel's row or on its heart, for the hint line. */
@Composable
internal fun channelRowHints(
    part: RowPart,
    favorite: Boolean,
    /** What the arrow towards the start does on the channel, and the one towards the end on the heart. */
    start: String?,
    end: String?,
    back: String,
    hold: String? = null,
    /** What OK does on the channel, where that is not watching it. */
    okOnChannel: String? = null,
): List<Pair<String, String>> {
    val layoutDirection = LocalLayoutDirection.current
    val toStart = HorizontalDirection.START.arrow(layoutDirection)
    val toEnd = HorizontalDirection.END.arrow(layoutDirection)
    val ok = stringResource(R.string.common_ok)
    return if (part == RowPart.CHANNEL) listOfNotNull(
        ok to (okOnChannel ?: stringResource(R.string.content_key_watch)),
        toEnd to stringResource(R.string.live_key_to_heart),
        hold?.let { stringResource(R.string.content_key_hold_ok) to it },
        start?.let { toStart to it },
    ) else listOfNotNull(
        ok to stringResource(if (favorite) R.string.content_remove_favourite else R.string.content_add_favourite),
        end?.let { toEnd to it },
        toStart to back,
    )
}
