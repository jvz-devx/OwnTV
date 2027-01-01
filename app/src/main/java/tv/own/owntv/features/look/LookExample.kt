package tv.own.owntv.features.look

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.features.home.ChannelCellFace
import tv.own.owntv.features.home.ChannelStageFace
import tv.own.owntv.features.home.ChannelTileFace
import tv.own.owntv.features.home.HomeHeading
import tv.own.owntv.features.home.HomeSize
import tv.own.owntv.features.home.HomeTileFace
import tv.own.owntv.features.home.StagePlace
import tv.own.owntv.features.home.homeRowsTop
import tv.own.owntv.features.live.channelCount
import tv.own.owntv.features.profiles.ProfilePicture
import tv.own.owntv.features.shell.MainSection
import tv.own.owntv.player.HUD_SHEET_HEIGHT
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.format.rememberBestDateFormatter
import tv.own.owntv.ui.look.LocalLook
import tv.own.owntv.ui.look.LocalLookOnSurface
import tv.own.owntv.ui.look.LocalLookScreen
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.LookColumnLeaves
import tv.own.owntv.ui.look.LookPage
import tv.own.owntv.ui.look.LookScreen
import tv.own.owntv.ui.look.coversColumn
import tv.own.owntv.ui.look.lookBackdrop
import tv.own.owntv.ui.look.lookPanelIsInLight
import tv.own.owntv.ui.stage.HeadLineTaken
import tv.own.owntv.ui.stage.LocalHeadLineTaken
import tv.own.owntv.ui.stage.LocalHintLineTaken
import tv.own.owntv.ui.stage.LocalMenuHints
import tv.own.owntv.ui.stage.LocalPageArrival
import tv.own.owntv.ui.stage.LocalPageColumn
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageHeader
import tv.own.owntv.ui.stage.StageHeart
import tv.own.owntv.ui.stage.StageHintLine
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.StageSpecChip
import tv.own.owntv.ui.stage.stageStillBack
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageText

/** The screens of the app that show what a look is like, in the order they come after each other. */
enum class LookExample(val screen: LookScreen, @get:StringRes val nameRes: Int) {
    HOME(LookScreen.HOME, R.string.look_example_home),
    LIVE(LookScreen.LIVE, R.string.look_example_live),
    DETAILS(LookScreen.DETAILS, R.string.look_example_details),
    PLAYER(LookScreen.PLAYER, R.string.look_example_player),
    PROFILES(LookScreen.PROFILES, R.string.look_example_profiles);

    /** The one so many places on; null past the first or the last. */
    fun next(by: Int): LookExample? = entries.getOrNull(ordinal + by)

    companion object {
        /** The one for this kind of screen; Home where there is none. */
        fun of(screen: LookScreen): LookExample = entries.firstOrNull { it.screen == screen } ?: HOME
    }
}

/**
 * The page behind [example]. It belongs on the root of the window, under everything: there the picture can move, and
 * change into that of the next example. The player has a film picture there and its own picture in its control panel,
 * which [LookExampleScreen] draws.
 */
@Composable
fun Modifier.lookExampleBackdrop(example: LookExample, look: LookChoice = LocalLook.current): Modifier =
    if (example == LookExample.PLAYER) lookBackdrop(LookScreen.LISTS, LookChoice())
    else lookBackdrop(
        example.screen,
        look,
        LookPage(
            screen = example.screen,
            id = 100 + example.ordinal,
            place = example.ordinal,
            originY = (200f + example.ordinal * 110f).coerceIn(180f, 920f),
        ),
    )

/**
 * A made-up screen of the app, drawn with the parts of the real ones. It has no page behind it (see
 * [lookExampleBackdrop]), knows nothing of what is around it, and takes no focus and no keys. It fills the place it gets
 * and is laid out for a whole screen, so to show it smaller, scale it with one layer.
 *
 * [focus]: one item looks as if it has the focus. [keys]: the line with the keys is there. [arrive] goes from 0 to 1
 * while the menu, the column and the content come in one after the other; it is only read when that is drawn, so nothing
 * is composed or measured for a step. Without it everything is there. [cover]: something lies over the lower part.
 *
 * [layers] can let every part of it come and go by itself.
 *
 * With an [art] that has [LookExampleArt.prepare]d this example, its drawings are there from the first frame.
 */
@Composable
internal fun LookExampleScreen(
    example: LookExample,
    modifier: Modifier = Modifier,
    focus: Boolean = false,
    keys: Boolean = false,
    art: LookExampleArt = rememberLookExampleArt(),
    arrive: () -> Float = Arrived,
    cover: LookCover? = null,
    layers: ExampleLayers = ExampleLayers.None,
) {
    val cut = remember(cover) { cover?.let(::ExampleCut) }
    val nothingTaken = remember { mutableIntStateOf(0) }
    val onlyClock = remember { HeadLineTaken() }
    CompositionLocalProvider(
        LocalLookScreen provides example.screen,
        LocalPageColumn provides null,
        LocalPageArrival provides null,
        LocalMenuHints provides null,
        LocalHintLineTaken provides nothingTaken,
        LocalHeadLineTaken provides onlyClock,
    ) {
        Box(modifier.fillMaxSize().then(cut?.screen ?: Modifier).clipToBounds().clearAndSetSemantics {}) {
            when (example) {
                LookExample.HOME -> Home(focus, keys, art, arrive, cut, layers)
                LookExample.LIVE -> Live(focus, keys, art, arrive, cut, layers)
                LookExample.DETAILS -> Details(focus, keys, art, arrive, layers)
                LookExample.PLAYER -> Player(focus, keys, art, arrive)
                LookExample.PROFILES -> Profiles(focus, arrive, layers)
            }
        }
    }
}

private class Coming(val hour: Int, val minute: Int, val title: String)

private class Channel(val name: String, val programme: String, val logo: ExampleDrawing, val left: Int, val at: Float, val isFavorite: Boolean = false)

private const val FIRST_NUMBER = 58
internal const val FAVORITE_COUNT = 5

/** Recreate the sample catalogue only when the app locale changes. */
@Composable
private fun exampleChannels(): List<Channel> {
    val resources = LocalResources.current
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    return androidx.compose.runtime.remember(resources, locale) {
        fun channel(number: Int, @StringRes programme: Int, logo: ExampleDrawing, left: Int, at: Float, favourite: Boolean = false) =
            Channel(resources.getString(R.string.content_menu_group_channel) + " " + String.format(locale, "%d", number),
                resources.getString(programme), logo, left, at, favourite)
        listOf(
            channel(1, R.string.ap_title, ExampleDrawings.kanaal1, 24, 0.47f, true),
            channel(2, R.string.ap_cook, ExampleDrawings.kanaal2, 9, 0.78f),
            channel(3, R.string.ap_football, ExampleDrawings.kanaal3, 34, 0.43f),
            channel(4, R.string.ap_nature, ExampleDrawings.polder4, 19, 0.62f, true),
            channel(5, R.string.ap_quiz, ExampleDrawings.polder5, 49, 0.18f),
            channel(6, R.string.ap_harbour, ExampleDrawings.noordzee6, 74, 0.27f),
            channel(7, R.string.ap_evening, ExampleDrawings.dijk7, 14, 0.80f, true),
            channel(8, R.string.content_genre_news, ExampleDrawings.molen8, 4, 0.86f),
            channel(9, R.string.ap_film, ExampleDrawings.tulpTv, 29, 0.52f, true),
            channel(10, R.string.content_genre_comedy, ExampleDrawings.grachtTv, 4, 0.90f),
            channel(11, R.string.content_genre_music, ExampleDrawings.duinTv, 41, 0.32f, true),
        )
    }
}

/** The two who watch. The first one is watching now. */
internal const val EXAMPLE_PROFILE = "Fleur"
private const val OTHER_PROFILE = "Daan"

/** The film that is half seen, on its own page and in the player. */
@Composable
private fun exampleFilm() = stringResource(R.string.ap_film) + " (2025)"
private const val FILM_AT = 0.34f

@Composable
private fun minutes(count: Int) = stringResource(R.string.player_duration_minutes, count)

@Composable
private fun timeLeft(minutes: Int) = stringResource(R.string.home_time_left, minutes(minutes))

@Composable
private fun towards(direction: HorizontalDirection) = direction.arrow(LocalLayoutDirection.current)

@Composable
private fun BoxScope.Home(focus: Boolean, keys: Boolean, art: LookExampleArt, arrive: () -> Float, cut: ExampleCut?, layers: ExampleLayers) {
    val channels = exampleChannels()
    if (layers.hasMenu) ExampleMenu(MainSection.HOME, Modifier.arrives(ExamplePart.MENU, arrive))
    ExampleGroups(stringResource(R.string.common_nav_home), open = false, cut, Modifier.padding(start = StageFrame.Nav).then(layers.column).arrives(ExamplePart.COLUMN, arrive))
    Box(Modifier.padding(start = StageFrame.Nav + StageFrame.Main).fillMaxSize().then(layers.row(0)).arrives(ExamplePart.CONTENT, arrive)) {
        StageHeader(rememberBestDateFormatter("EEEEdMMMM")(remember { exampleMoment(20, 41) }))
        ExampleClock()
        // A channel and not a film: the picture of a film would lie over what is chosen here, the one behind the page.
        val channel = channels[0]
        StagePlace {
            ChannelStageFace(channel.name, channel.programme, timeLeft(channel.left)) { ExamplePicture(art, channel.logo, it.clip(RoundedCornerShape(StageRadii.Plate))) }
        }
        if (keys) StageHintLine(
            listOf(
                stringResource(R.string.common_ok) to stringResource(R.string.home_row_keep_watching),
                towards(HorizontalDirection.START) to stringResource(R.string.content_live_groups),
            ),
        )
    }
    val top = homeRowsTop()
    // The rows begin left of the headings, by the room the focus fill takes, and go on past the edge of the screen. What
    // does not fit above the keys is cut off, as in a list.
    Column(
        Modifier.padding(start = StageFrame.Nav + StageFrame.Main - StageFrame.RowInset, top = top, bottom = StageFrame.BodyBottom)
            .fillMaxSize().arrives(ExamplePart.CONTENT, arrive).clipToBounds()
            .wrapContentSize(Alignment.TopStart, unbounded = true),
    ) {
        val heading = 36f * LocalDensity.current.fontScale + 2f
        val seenBottom = top / 1.mpx + heading + HomeSize.TILE_HEIGHT
        Column(layers.row(1).givesWay(cut, seenBottom)) {
            HomeHeading(stringResource(R.string.home_row_keep_watching))
            Row(horizontalArrangement = Arrangement.spacedBy(HomeSize.TILE_GAP.mpx)) {
                val last = channels[0]
                SeenTile(focus || layers.isFirstOn, last.name, null, layers.first, hasFill = focus) {
                    Box(Modifier.fillMaxSize().background(stageStillBack), contentAlignment = Alignment.Center) {
                        ExamplePicture(art, last.logo, Modifier.size(176.mpx, 110.mpx).clip(RoundedCornerShape(StageRadii.Plate)))
                    }
                }
                @Composable fun seen(picture: ExampleDrawing, name: String, at: Float) = SeenTile(false, name, at) { ExamplePicture(art, picture, Modifier.fillMaxSize()) }
                seen(ExampleDrawings.haven, stringResource(R.string.ap_harbour), 0.56f)
                seen(ExampleDrawings.polder, stringResource(R.string.ap_film), FILM_AT)
                seen(ExampleDrawings.koken, stringResource(R.string.ap_cook), 0.38f)
                seen(ExampleDrawings.natuur, stringResource(R.string.ap_nature), 0.42f)
                seen(ExampleDrawings.quiz, stringResource(R.string.ap_quiz), 0.82f)
            }
            Spacer(Modifier.height(HomeSize.SECTION_GAP.mpx))
        }
        Column(layers.row(2).givesWay(cut, seenBottom + HomeSize.SECTION_GAP + heading + HomeSize.CHANNEL_HEIGHT)) {
            if (layers.hasFavorites) {
                HomeHeading(stringResource(R.string.home_favorites_on_now))
                Row(horizontalArrangement = Arrangement.spacedBy(HomeSize.TILE_GAP.mpx)) {
                    channels.filter { it.isFavorite }.forEach { channel ->
                        Box(Modifier.width(HomeSize.TILE.mpx)) {
                            ChannelTileFace(channel.name, channel.programme, channel.at, favorite = null) {
                                ExamplePicture(art, channel.logo, it.clip(RoundedCornerShape(StageRadii.Plate)))
                            }
                        }
                    }
                }
            } else {
                HomeHeading(stringResource(R.string.home_group_on_now, exampleGroup()))
                Row(horizontalArrangement = Arrangement.spacedBy(HomeSize.CELL_GAP.mpx)) {
                    channels.filter { !it.isFavorite }.take(4).forEach { channel ->
                        Box(Modifier.size(HomeSize.CELL.mpx, HomeSize.CELL_HEIGHT.mpx)) {
                            ChannelCellFace(channel.name, channel.programme, favorite = null) {
                                ExamplePicture(art, channel.logo, it.clip(RoundedCornerShape(StageRadii.Plate)))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SeenTile(on: Boolean, name: String, at: Float?, modifier: Modifier = Modifier, hasFill: Boolean = true, picture: @Composable BoxScope.() -> Unit) {
    ExampleItem(
        on, 16.mpx, Modifier.width(HomeSize.TILE.mpx).heightIn(min = HomeSize.TILE_HEIGHT.mpx).then(modifier), alignment = Alignment.TopStart, hasFill = hasFill,
    ) { HomeTileFace(name, at, picture = picture) }
}

@Composable
private fun BoxScope.Live(focus: Boolean, keys: Boolean, art: LookExampleArt, arrive: () -> Float, cut: ExampleCut?, layers: ExampleLayers) {
    val channels = exampleChannels().take(10)
    if (layers.hasMenu) ExampleMenu(MainSection.LIVE_TV, Modifier.arrives(ExamplePart.MENU, arrive))
    ExampleGroups(stringResource(R.string.common_nav_live_tv), open = true, cut, Modifier.padding(start = StageFrame.Nav).then(layers.column).arrives(ExamplePart.COLUMN, arrive))
    Box(Modifier.padding(start = StageFrame.Nav + StageFrame.Main).fillMaxSize().then(layers.row(0)).arrives(ExamplePart.CONTENT, arrive)) {
        StageHeader(exampleGroup(), count = LocalResources.current.channelCount(channels.size), tools = {
            Tool(OwnTVIcon.SEARCH)
            Tool(OwnTVIcon.SORT, stringResource(R.string.content_epg_sort_provider), isValue = true)
            Tool(OwnTVIcon.GRID, stringResource(R.string.content_live_guide_view))
        })
        ExampleClock()
        if (keys) StageHintLine(
            listOf(
                stringResource(R.string.common_ok) to stringResource(R.string.content_key_watch),
                towards(HorizontalDirection.END) to stringResource(R.string.live_key_to_heart),
                stringResource(R.string.content_key_hold_ok) to stringResource(R.string.live_key_menu),
                towards(HorizontalDirection.START) to stringResource(R.string.content_live_groups),
            ),
        )
    }
    BoxWithConstraints(
        Modifier.padding(start = StageFrame.Nav + StageFrame.Main - StageFrame.RowInset, end = StageFrame.End, top = StageFrame.BodyTop, bottom = StageFrame.BodyBottom)
            .fillMaxSize().arrives(ExamplePart.CONTENT, arrive),
    ) {
        // An interface that is made much larger has no room for it.
        val hasPreview = maxWidth > 900.mpx
        Row(horizontalArrangement = Arrangement.spacedBy(44.mpx)) {
            Column(Modifier.weight(1f).fillMaxHeight().then(layers.row(1)).clipToBounds().wrapContentHeight(Alignment.Top, unbounded = true), verticalArrangement = Arrangement.spacedBy(ROW_GAP.mpx)) {
                channels.forEachIndexed { i, channel ->
                    val isFirst = i == 0
                    ChannelRow(
                        FIRST_NUMBER + i, channel, isFirst && (focus || layers.isFirstOn), art, Modifier.givesWay(cut, LIVE_TOP + i * (ROW_HEIGHT + ROW_GAP) + ROW_HEIGHT - ROW_FREE),
                        item = if (isFirst) layers.first else Modifier, hasFill = focus,
                    )
                }
            }
            if (hasPreview) Preview(channels[0], art, Modifier.width(364.mpx).then(layers.row(2)))
        }
    }
}

@Composable
private fun Tool(icon: OwnTVIcon, text: String? = null, isValue: Boolean = false) {
    Row(Modifier.height(52.mpx).padding(horizontal = 16.mpx), horizontalArrangement = Arrangement.spacedBy(9.mpx), verticalAlignment = Alignment.CenterVertically) {
        OwnTVIcon(icon, StageColors.Muted, Modifier.size(24.mpx))
        if (text != null) Text(
            text, style = stageText(24, if (isValue) 600 else 500), color = if (isValue) StageColors.Text else StageColors.Muted,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The rows of Live TV: where they begin and how they follow each other. */
private const val LIVE_TOP = 140f
private const val ROW_HEIGHT = 78f
private const val ROW_GAP = 8f

/** Under the text of a row. */
private const val ROW_FREE = 5f

@Composable
private fun ChannelRow(number: Int, channel: Channel, on: Boolean, art: LookExampleArt, modifier: Modifier, item: Modifier, hasFill: Boolean) {
    Row(modifier.height(ROW_HEIGHT.mpx), horizontalArrangement = Arrangement.spacedBy(8.mpx)) {
        ExampleItem(on, StageRadii.Row, Modifier.weight(1f).fillMaxHeight().then(item), hasFill = hasFill) {
            Row(Modifier.fillMaxWidth().padding(end = 20.mpx), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tv.own.owntv.ui.components.formatCount(number), style = stageText(24, 500).copy(fontFeatureSettings = "tnum"), color = StageColors.Dim, textAlign = TextAlign.Center,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(56.mpx),
                )
                ExamplePicture(art, channel.logo, Modifier.size(96.mpx, 60.mpx).clip(RoundedCornerShape(StageRadii.Plate)))
                Column(Modifier.weight(1f).padding(start = 18.mpx)) {
                    Text(channel.name, style = stageText(31, 600).copy(lineHeight = 38.mpxSp), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(channel.programme, style = stageText(24, 500).copy(lineHeight = 30.mpxSp), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Column(Modifier.padding(start = 20.mpx).width(150.mpx)) {
                    Text(timeLeft(channel.left), style = stageText(24, 500).copy(lineHeight = 28.mpxSp), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(7.mpx))
                    StageProgress(channel.at, Modifier.fillMaxWidth(), flat = true)
                }
            }
        }
        Box(Modifier.width(80.mpx).fillMaxHeight(), contentAlignment = Alignment.Center) { if (channel.isFavorite || on) StageHeart(channel.isFavorite, 38) }
    }
}

@Composable
private fun Preview(channel: Channel, art: LookExampleArt, modifier: Modifier) {
    Column(modifier) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(StageRadii.Row))) {
            ExamplePicture(art, ExampleDrawings.friesland, Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.TopEnd).padding(10.mpx)) { StageSpecChip("1080p") }
        }
        Text(
            channel.programme, style = stageText(32, 700, (-0.3).mpxSp).copy(lineHeight = 40.mpxSp), color = StageColors.Text,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 20.mpx),
        )
        Text(
            stringResource(R.string.content_live_time_range_plain, exampleTime(20, 20), exampleTime(21, 5)),
            style = stageText(24, 500).copy(fontFeatureSettings = "tnum"), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.mpx),
        )
        StageProgress(channel.at, Modifier.padding(top = 16.mpx, bottom = 18.mpx).fillMaxWidth())
        Text(
            stringResource(R.string.look_example_programme_about), style = stageText(24, 500).copy(lineHeight = 33.mpxSp), color = StageColors.Body,
            maxLines = 3, overflow = TextOverflow.Ellipsis,
        )
        val line = StageColors.Line
        Column(
            Modifier.padding(top = 24.mpx).fillMaxWidth().drawBehind { drawRect(line, size = Size(size.width, 2.mpx.toPx())) }.padding(top = 20.mpx),
            verticalArrangement = Arrangement.spacedBy(12.mpx),
        ) {
            listOf(Coming(21, 5, stringResource(R.string.content_genre_news)), Coming(21, 30, stringResource(R.string.ap_evening))).forEach {
                Row(horizontalArrangement = Arrangement.spacedBy(12.mpx)) {
                    Text(
                        exampleTime(it.hour, it.minute), style = stageText(24, 500).copy(fontFeatureSettings = "tnum"), color = StageColors.Muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(min = 70.mpx),
                    )
                    Text(it.title, style = stageText(24, 500), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun BoxScope.Details(focus: Boolean, keys: Boolean, art: LookExampleArt, arrive: () -> Float, layers: ExampleLayers) {
    val inPicture = LocalLook.current.pattern.coversColumn(LookScreen.DETAILS)
    val inLight = lookPanelIsInLight()
    Box(
        Modifier.width(StageFrame.Nav + StageFrame.Column).fillMaxHeight().arrives(ExamplePart.COLUMN, arrive)
            .then(if (inPicture || inLight) Modifier else Modifier.background(StageColors.Panel)),
    ) {
        if (inPicture && !inLight && LocalLookOnSurface.current) LookColumnLeaves()
        Box(
            Modifier.padding(start = StageFrame.Nav + 28.mpx, top = StageFrame.HeadTop).width(392.mpx)
                .aspectRatio(2f / 3f).then(layers.film(FilmPart.POSTER)).clip(RoundedCornerShape(StageRadii.Poster)),
        ) {
            ExamplePicture(art, ExampleDrawings.poster, Modifier.matchParentSize())
            BasicText(
                text = stringResource(R.string.ap_film),
                style = stageText(54, 700).copy(color = androidx.compose.ui.graphics.Color(0xff2a1a08)),
                modifier = Modifier.padding(horizontal = 28.mpx, vertical = 25.mpx).fillMaxWidth().heightIn(max = 158.mpx),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = 22.mpxSp, maxFontSize = 54.mpxSp, stepSize = 1.mpxSp),
            )
        }
    }
    val content = Modifier.arrives(ExamplePart.CONTENT, arrive)
    Column(Modifier.padding(start = StageFrame.Nav + StageFrame.Main, end = StageFrame.End, top = StageFrame.HeadTop, bottom = StageFrame.BodyBottom).fillMaxSize().then(content)) {
        Text(
            exampleFilm(), style = stageText(48, 700, (-0.9).mpxSp), color = StageColors.Text,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = layers.film(FilmPart.TITLE),
        )
        Text(
            "2025" + stringResource(R.string.content_metadata_separator) + minutes(112), style = stageText(26, 500), color = StageColors.ItemText,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = layers.film(FilmPart.YEAR).padding(top = 12.mpx),
        )
        Text(
            stringResource(R.string.content_genre_drama), style = stageText(26, 500), color = StageColors.Muted,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = layers.film(FilmPart.GENRE).padding(top = 6.mpx),
        )
        Row(Modifier.padding(top = 30.mpx).wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(16.mpx)) {
            ExampleButton(OwnTVIcon.PLAY, stringResource(R.string.common_resume), focus, layers.film(FilmPart.BUTTON_1), trailing = "· " + timeLeft(74))
            ExampleButton(OwnTVIcon.FAVORITE, stringResource(R.string.content_favorite), on = false, layers.film(FilmPart.BUTTON_2))
            ExampleButton(OwnTVIcon.REFRESH, stringResource(R.string.content_play_from_start), on = false, layers.film(FilmPart.BUTTON_3))
        }
        Text(
            stringResource(R.string.look_example_plot), style = stageText(28, 400).copy(lineHeight = 42.mpxSp), color = StageColors.Body,
            maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = layers.film(FilmPart.PLOT).padding(top = 36.mpx),
        )
        Text(
            stringResource(R.string.content_media_cast), style = stageText(26, 600), color = StageColors.Text,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = layers.film(FilmPart.CAST).padding(top = 36.mpx, bottom = 14.mpx),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(28.mpx)) {
            listOf("Wout Berk", "Lise Veen", "Tijn Duin", "Noor Mees", "Sanne Brink").forEachIndexed { i, name ->
                Column(layers.film(FilmPart.entries[FilmPart.CAST_1.ordinal + i]).width(150.mpx), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(112.mpx).background(StageColors.Raised, CircleShape), contentAlignment = Alignment.Center) {
                        Text(name.split(' ').joinToString("") { it.take(1) }, style = stageText(26, 800), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(
                        name, style = stageText(22, 500), color = StageColors.ItemText, textAlign = TextAlign.Center,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.mpx),
                    )
                }
            }
        }
    }
    if (keys) StageHintLine(
        listOf(
            stringResource(R.string.common_ok) to stringResource(R.string.content_key_select),
            stringResource(R.string.common_back) to stringResource(R.string.content_close),
        ),
        Modifier.padding(start = StageFrame.Nav + StageFrame.Main).then(content),
    )
}

@Composable
private fun BoxScope.Player(focus: Boolean, keys: Boolean, art: LookExampleArt, arrive: () -> Float) {
    ExamplePicture(art, ExampleDrawings.film, Modifier.fillMaxSize().arrives(ExamplePart.MENU, arrive))
    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(HUD_SHEET_HEIGHT).arrives(ExamplePart.COLUMN, arrive).lookBackdrop(LookScreen.PLAYER)) {
        val content = Modifier.arrives(ExamplePart.CONTENT, arrive)
        Column(Modifier.padding(start = 176.mpx, top = 36.mpx).width(392.mpx).then(content), verticalArrangement = Arrangement.spacedBy(14.mpx)) {
            Box(Modifier.size(240.mpx, 150.mpx).background(StageColors.Raised, RoundedCornerShape(StageRadii.Button)), contentAlignment = Alignment.Center) {
                OwnTVIcon(OwnTVIcon.MOVIES, StageColors.Dim, Modifier.size(64.mpx))
            }
            val dot = stringResource(R.string.content_metadata_separator)
            Text(
                listOf(minutes(112), "16:9", "1080p", "25 FPS").joinToString(dot), style = stageText(22, 500).copy(lineHeight = 30.mpxSp), color = StageColors.Muted,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        Column(Modifier.padding(start = 636.mpx, end = StageFrame.End, top = 20.mpx).fillMaxWidth().then(content)) {
            Row(Modifier.fillMaxWidth().height(60.mpx), horizontalArrangement = Arrangement.spacedBy(28.mpx), verticalAlignment = Alignment.CenterVertically) {
                Text(exampleFilm(), style = stageText(48, 700, (-0.96).mpxSp), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                ExampleClockText()
            }
            Row(
                Modifier.padding(top = 12.mpx, bottom = 22.mpx).fillMaxWidth().height(40.mpx),
                horizontalArrangement = Arrangement.spacedBy(20.mpx), verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("38:04", style = stageText(26, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                StageProgress(FILM_AT, Modifier.weight(1f))
                Text("−1:13:56", style = stageText(26, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.mpx)) {
                @Composable fun button(icon: OwnTVIcon, text: String, weight: Float, on: Boolean = false) =
                    ExampleButton(icon, text, on, Modifier.weight(weight), size = 27, iconSize = 34, gap = 14, shrinks = true)
                button(OwnTVIcon.PAUSE, stringResource(R.string.content_downloads_pause), 246f, focus)
                button(OwnTVIcon.FAVORITE, stringResource(R.string.content_add_favourite), 470f)
                button(OwnTVIcon.SUBTITLE, stringResource(R.string.player_tool_subtitles), 279f)
                button(OwnTVIcon.MORE, stringResource(R.string.common_nav_more), 195f)
            }
        }
        if (keys) StageHintLine(
            listOf(
                stringResource(R.string.common_ok) to stringResource(R.string.content_downloads_pause),
                stringResource(R.string.content_key_hold_ok) to stringResource(R.string.player_bar_more_options),
                stringResource(R.string.common_back) to stringResource(R.string.content_close),
            ),
            Modifier.padding(start = 636.mpx).then(content),
        )
    }
}

@Composable
private fun BoxScope.Profiles(focus: Boolean, arrive: () -> Float, layers: ExampleLayers) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            stringResource(R.string.profiles_gate_title), style = stageText(54, 700), color = StageColors.Text,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 64.mpx).then(layers.row(0)).arrives(ExamplePart.COLUMN, arrive),
        )
        Row(Modifier.padding(top = 64.mpx).arrives(ExamplePart.CONTENT, arrive), horizontalArrangement = Arrangement.spacedBy(40.mpx)) {
            Profile(EXAMPLE_PROFILE, focus, layers.row(1)) { ProfilePicture(avatarId = -1, imagePath = "", name = EXAMPLE_PROFILE, size = 180) }
            Profile(OTHER_PROFILE, on = false, layers.row(2)) { ProfilePicture(avatarId = -1, imagePath = "", name = OTHER_PROFILE, size = 180) }
            Profile(stringResource(R.string.profiles_add), on = false, layers.row(3)) { OwnTVIcon(OwnTVIcon.ADD, StageColors.Muted, Modifier.size(76.mpx)) }
        }
    }
}

@Composable
private fun Profile(name: String, on: Boolean, modifier: Modifier, picture: @Composable BoxScope.() -> Unit) {
    Column(modifier.width(236.mpx), horizontalAlignment = Alignment.CenterHorizontally) {
        ExampleItem(on, 28.mpx, Modifier.size(236.mpx), alignment = Alignment.Center, content = picture)
        Text(
            name, style = stageText(28, 600), color = StageColors.Text, textAlign = TextAlign.Center,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 16.mpx),
        )
    }
}
