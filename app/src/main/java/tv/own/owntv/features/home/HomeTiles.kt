package tv.own.owntv.features.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.epg.displayLogoUrl
import tv.own.owntv.core.home.HeroItem
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.ui.components.ChannelLogoTile
import tv.own.owntv.ui.components.ChannelNamePlate
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.ShownTitles
import tv.own.owntv.ui.components.TitleCover
import tv.own.owntv.ui.format.providerName
import tv.own.owntv.ui.stage.StageButton
import tv.own.owntv.ui.stage.StageFocus
import tv.own.owntv.ui.stage.StageFocusPalette
import tv.own.owntv.ui.stage.StageHeart
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.posterFrame
import tv.own.owntv.ui.stage.rememberPictureLift
import tv.own.owntv.ui.stage.stageStillBack
import tv.own.owntv.ui.stage.stageStillBackground
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StagePalette
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageText
import tv.own.owntv.ui.theme.stageTone

/** Sizes of Home's sections, in design pixels. The D-pad works with the same numbers ([HomeShape]). */
internal object HomeSize {
    const val HEADING = 38f
    const val SECTION_GAP = 14f
    const val TILE = 328f
    const val TILE_GAP = 4f

    /** A tile with a wide picture and its name. */
    const val TILE_HEIGHT = 230f

    /** A channel: its logo, name and programme, and how far that is. */
    const val CHANNEL_HEIGHT = 110f
    const val CELL = 410.6f
    const val CELL_HEIGHT = 78f
    const val CELL_GAP = 6f
    const val CELL_LINE_GAP = 4f
    const val POSTER = 180f
    const val POSTER_PICTURE = 246f
    const val POSTER_GAP = 28f

    /** A poster with its title, and the room its focus fill takes round it. */
    const val POSTER_HEIGHT = 336f
    const val MATCH = 380f
    const val MATCH_HEIGHT = 240f
    const val MATCH_GAP = 14f
    const val WELCOME = 228f

    /** From where a heading's text starts to where the focus fill of a tile does. */
    const val INSET = 12f

    /** Free space after the last item in view. */
    const val ROW_END = 56f
}

/** The line above a section. */
@Composable
internal fun HomeHeading(title: String) {
    Text(
        title,
        style = stageText(28, 700).copy(lineHeight = 36.mpxSp),
        color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = HomeSize.INSET.mpx, end = HomeSize.ROW_END.mpx, bottom = 2.mpx),
    )
}

/** A name on one line, with the heart of a favourite after it: empty for one that was just taken away. */
@Composable
private fun NameLine(name: String, favorite: Boolean?, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.mpx), verticalAlignment = Alignment.CenterVertically) {
        Text(
            name, style = stageText(30, 600).copy(lineHeight = 36.mpxSp), color = StageColors.Text,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
        if (favorite != null) StageHeart(favorite, 24)
    }
}

@Composable
private fun QuietLine(text: String, modifier: Modifier = Modifier) = Text(
    text, style = stageText(24, 500).copy(lineHeight = 30.mpxSp), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier,
)

/** The tile of something to go on with: a wide picture with how far it is, and the name. The stage says the rest. */
@Composable
internal fun HomeTile(
    name: String,
    /** Said by a screen reader after the name. */
    line: String?,
    progress: Float?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    picture: @Composable BoxScope.() -> Unit,
) {
    StageSurface(
        onClick = onClick,
        radius = 16.mpx,
        focusStyle = StageFocus.FX,
        contentAlignment = Alignment.TopStart,
        modifier = modifier.width(HomeSize.TILE.mpx).heightIn(min = HomeSize.TILE_HEIGHT.mpx).semantics { if (line != null) stateDescription = line },
        providePalette = false,
    ) { focused -> HomeTileFace(name, progress, focused = focused, picture = picture) }
}

@Composable
internal fun HomeTileFace(name: String, progress: Float?, nameModifier: Modifier = Modifier, focused: Boolean = false, picture: @Composable BoxScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 12.mpx, end = 12.mpx, top = 10.mpx, bottom = 6.mpx)) {
        val lift = rememberPictureLift(focused)
        val shape = RoundedCornerShape(StageRadii.Poster)
        val frame = if (!lift.isTouched) Modifier.clip(shape) else remember(lift, shape) {
            Modifier.posterFrame(lift, shape, growth = 0.03f)
        }
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).then(frame)) {
            picture()
            if (progress != null && progress > 0f) PictureProgress(progress)
        }
        Spacer(Modifier.height(6.mpx))
        StageFocusPalette(focused) { NameLine(name, null, nameModifier) }
    }
}

/** How far a title is, on its picture: light on a dark bar in both themes, because the picture is what is behind it. */
@Composable
private fun BoxScope.PictureProgress(progress: Float) {
    val fill = StagePalette.Dark.text
    Box(
        Modifier.align(Alignment.BottomStart).padding(horizontal = 14.mpx, vertical = 12.mpx).fillMaxWidth().height(6.mpx).drawBehind {
            val round = CornerRadius(size.height / 2f)
            drawRoundRect(Color.Black.copy(alpha = 0.55f), cornerRadius = round)
            val width = size.width * progress.coerceIn(0f, 1f)
            val start = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
            drawRoundRect(fill, topLeft = Offset(start, 0f), size = Size(width, size.height), cornerRadius = round)
        },
    )
}

/**
 * A channel in its row: low, because the stage shows it large. The text keeps its place when there is no [line] or
 * [progress], so a row stays level.
 */
@Composable
internal fun ChannelTile(
    channel: ChannelEntity,
    line: String?,
    progress: Float?,
    favorite: Boolean?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val name = channel.shownName()
    val plate: @Composable (Modifier) -> Unit = { ChannelPlate(channel, it) }
    StageSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        radius = 16.mpx,
        focusStyle = StageFocus.FX,
        contentAlignment = Alignment.TopStart,
        modifier = modifier.width(HomeSize.TILE.mpx).heightIn(min = HomeSize.CHANNEL_HEIGHT.mpx),
        providePalette = false,
    ) { focused -> ChannelTileFace(name, line, progress, favorite, focused = focused, plate = plate) }
}

@Composable
internal fun ChannelTileFace(name: String, line: String?, progress: Float?, favorite: Boolean?, focused: Boolean = false, plate: @Composable (Modifier) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 12.mpx, end = 12.mpx, top = 10.mpx, bottom = 9.mpx)) {
        Row(horizontalArrangement = Arrangement.spacedBy(18.mpx), verticalAlignment = Alignment.CenterVertically) {
            plate(Modifier.size(112.mpx, 76.mpx))
            Column(Modifier.weight(1f)) {
                StageFocusPalette(focused) {
                    NameLine(name, favorite)
                    if (line != null) QuietLine(line)
                }
            }
        }
        if (progress != null) {
            StageFocusPalette(focused) {
                Spacer(Modifier.height(10.mpx))
                StageProgress(progress, Modifier.fillMaxWidth(), flat = true)
            }
        }
    }
}

/** The picture of a Keep watching tile, the best there is. One that cannot be loaded makes place for the next. */
@Composable
internal fun BoxScope.KeepWatchingPicture(item: HeroItem, backdrop: String?, titles: ShownTitles) {
    val (provider, poster) = when (item) {
        is HeroItem.LiveHero -> return ChannelPicture(item.channel)
        is HeroItem.MovieHero -> item.movie.backdropUrl to item.movie.posterUrl
        is HeroItem.SeriesHero -> item.series.backdropUrl to item.series.posterUrl
    }
    var failed by remember(backdrop, provider, poster) { mutableStateOf(emptySet<String>()) }
    fun String?.orNull() = takeIf { it !in failed }
    val still = homeStill(backdrop.orNull(), provider.orNull(), poster.orNull())
    if (still != null) {
        AsyncImage(
            model = still, contentDescription = null, contentScale = ContentScale.Crop, onError = { failed = failed + still },
            modifier = Modifier.fillMaxSize().stageStillBackground(),
        )
    } else {
        val name = if (item is HeroItem.MovieHero) item.movie.name else (item as HeroItem.SeriesHero).series.name
        TitleCover(titles.of(name))
    }
}

/** The logo of a channel on a plain tile, whatever its shape; its name in short when it has none. */
@Composable
internal fun ChannelPicture(channel: ChannelEntity, modifier: Modifier = Modifier) {
    ChannelLogoTile(
        logoUrl = channel.displayLogoUrl,
        modifier = modifier.fillMaxSize(),
        imageModifier = Modifier.fillMaxSize().padding(horizontal = 48.mpx, vertical = 32.mpx),
        fill = stageStillBack,
    ) { ChannelNamePlate(channel.name, Modifier.fillMaxSize()) }
}

/** A channel in the grid: its logo, name and programme on one low row. */
@Composable
internal fun ChannelCell(
    channel: ChannelEntity,
    line: String?,
    favorite: Boolean?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val name = channel.shownName()
    val plate: @Composable (Modifier) -> Unit = { ChannelPlate(channel, it) }
    StageSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        radius = 14.mpx,
        focusStyle = StageFocus.FX,
        // Higher with large text, or the programme is cut in half.
        modifier = modifier.width(HomeSize.CELL.mpx).heightIn(min = HomeSize.CELL_HEIGHT.mpx),
        providePalette = false,
    ) { focused -> ChannelCellFace(name, line, favorite, focused = focused, plate = plate) }
}

@Composable
internal fun ChannelCellFace(name: String, line: String?, favorite: Boolean?, focused: Boolean = false, plate: @Composable (Modifier) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = HomeSize.CELL_HEIGHT.mpx).padding(horizontal = 12.mpx, vertical = 4.mpx),
        horizontalArrangement = Arrangement.spacedBy(18.mpx),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        plate(Modifier.size(96.mpx, 60.mpx))
        Column(Modifier.weight(1f)) {
            StageFocusPalette(focused) {
                NameLine(name, favorite)
                if (line != null) QuietLine(line)
            }
        }
    }
}

/** The name without the marks of the provider ("NL| ... HD"). */
@Composable
internal fun ChannelEntity.shownName(): String = remember(name) { providerName(name).name }

/**
 * In place of the favourites while there are none: what the row is for and how to fill it, with the two keys
 * drawn on an example, and a button to a group to choose from. [group] is null when the button opens Live TV
 * on everything.
 */
@Composable
internal fun WelcomeCard(group: String?, onChoose: () -> Unit, buttonModifier: Modifier, modifier: Modifier = Modifier) {
    val body = stageTone(Color(0xFFC9DAD5), StageColors.Body)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = HomeSize.WELCOME.mpx)
            .background(stageTone(Color(0xFF173A37), Color(0xFFD3E6DF)), RoundedCornerShape(StageRadii.Sheet))
            .padding(horizontal = 44.mpx, vertical = 14.mpx),
        horizontalArrangement = Arrangement.spacedBy(52.mpx),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.home_welcome_title), style = stageText(36, 700, (-0.4).mpxSp), color = StageColors.Text,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.mpx))
            Text(
                stringResource(R.string.home_welcome_body), style = stageText(26, 500).copy(lineHeight = 36.mpxSp), color = body,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(16.mpx))
            StageButton(
                text = if (group != null) stringResource(R.string.home_welcome_choose, group) else stringResource(R.string.home_welcome_open),
                onClick = onChoose,
                height = 62.mpx,
                textSize = 28,
                modifier = buttonModifier,
            )
        }
        WelcomeExample(body)
    }
}

/** A channel row with the focus on its heart, and the keys that get it there. */
@Composable
private fun WelcomeExample(body: Color) {
    val palette = LocalStagePalette.current
    Column(Modifier.width(470.mpx), verticalArrangement = Arrangement.spacedBy(20.mpx)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.mpx)) {
            Row(
                Modifier
                    .size(372.mpx, 88.mpx)
                    .background(stageTone(Color(0xFF0E1413), Color.White), RoundedCornerShape(StageRadii.Row))
                    .padding(horizontal = 14.mpx),
                horizontalArrangement = Arrangement.spacedBy(18.mpx),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val channel = stringResource(R.string.home_welcome_channel)
                ChannelNamePlate(channel, Modifier.size(96.mpx, 60.mpx).clip(RoundedCornerShape(StageRadii.Plate)))
                Column(Modifier.weight(1f)) {
                    NameLine(channel, null)
                    QuietLine(stringResource(R.string.home_welcome_programme))
                }
            }
            Box(
                Modifier.size(88.mpx).background(palette.focusFill, RoundedCornerShape(StageRadii.Row)),
                contentAlignment = Alignment.Center,
            ) {
                CompositionLocalProvider(LocalStagePalette provides palette.onFocus) { StageHeart(true, 44) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.width(382.mpx).padding(end = 24.mpx),
                horizontalArrangement = Arrangement.spacedBy(12.mpx, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExampleKey(HorizontalDirection.END.arrow(LocalLayoutDirection.current))
                Text(stringResource(R.string.home_welcome_heart), style = stageText(24, 500), color = body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.width(88.mpx), contentAlignment = Alignment.Center) { ExampleKey(stringResource(R.string.common_ok)) }
        }
    }
}

@Composable
private fun ExampleKey(key: String) {
    Box(
        Modifier
            .defaultMinSize(minWidth = 38.mpx)
            .height(38.mpx)
            .border(2.mpx, stageTone(Color(0xFF5E8A83), Color(0xFF6F9A90)), RoundedCornerShape(StageRadii.Plate))
            .padding(horizontal = 9.mpx),
        contentAlignment = Alignment.Center,
    ) { Text(key, style = stageText(22, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}
