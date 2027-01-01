package tv.own.owntv.features.shell.components

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import tv.own.owntv.R
import tv.own.owntv.ui.components.LocalPageScene
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.OwnTVPopup
import tv.own.owntv.ui.components.PageScene
import tv.own.owntv.ui.components.TitleCover
import tv.own.owntv.ui.components.focusWhenThere
import coil3.compose.AsyncImagePainter
import tv.own.owntv.posters.PosterTitle
import tv.own.owntv.ui.components.PosterImage
import tv.own.owntv.ui.components.trapAllFocusExit
import tv.own.owntv.ui.look.LocalLook
import tv.own.owntv.ui.look.LookScreen
import tv.own.owntv.ui.look.LookTint
import tv.own.owntv.ui.look.coversColumn
import tv.own.owntv.ui.look.lookBackdrop
import tv.own.owntv.ui.stage.PosterSpot
import tv.own.owntv.ui.stage.ScenePicture
import tv.own.owntv.ui.stage.StageButton
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageHintLine
import tv.own.owntv.ui.stage.StageTitleArt
import tv.own.owntv.ui.stage.drawnAt
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.ownTvTween
import tv.own.owntv.ui.theme.stageText

/**
 * Read-only, already-merged data for the [MediaDetailsScreen] window. The caller applies the
 * provider/TMDB merge and builds image.tmdb.org URLs, so this window is source-agnostic and reused for
 * movie / series / episode.
 */
@Immutable
data class MediaDetailsUi(
    val title: String,
    val subtitle: String? = null,       // e.g. "S2 · E5 · aired 2019-04-14"
    val backdropUrl: String? = null,    // 16:9, shown where there is no poster
    val posterUrl: String? = null,      // 2:3 poster (or 16:9 still for episodes)
    val posterTitle: PosterTitle? = null, // what a missing poster is looked up with; null for episodes
    val metaLine: String = "",          // "2026 · ★ 7.6 · 2h 10m"
    val genres: List<String> = emptyList(),
    val plot: String? = null,
    val cast: List<tv.own.owntv.core.metadata.CastMember> = emptyList(),
    val logoUrl: String? = null,        // the title in the film's own lettering
    /** A film or a show, not an episode: the page is a scene with the wide picture behind it, also while that is not known. */
    val asScene: Boolean = false,
)

/** A button of the details page. */
class DetailsAction(
    val label: String,
    val icon: OwnTVIcon,
    val iconFilled: Boolean = false,
    /** After the label: what is left to watch. */
    val trailing: String? = null,
    /** The one the page is for, in the accent colour. */
    val tinted: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * A title on a page of its own: the poster, and beside it the title, the facts, the buttons and the text. The focus stays
 * on the buttons and starts on the first. Up and Down scroll the text, Back closes the page. Without [actions] the page is
 * there to read.
 *
 * A film or a show is a scene: its wide picture behind everything, and the title in its own lettering, as far as there are any.
 * An episode is in the frame of the other screens.
 *
 * [from] is the card it was opened from. Its poster flies to the page, unless [fliesIn] is off, and home again with Back.
 */
@Composable
fun MediaDetailsScreen(
    details: MediaDetailsUi,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    actions: List<DetailsAction> = emptyList(),
    from: PosterSpot? = null,
    fliesIn: Boolean = true,
) {
    val scene = remember { PageScene(from, fliesIn = from != null && fliesIn) }
    val isScene = remember { details.asScene }
    // The poster of the page is the one that was pressed: another one would jump when it lands.
    val poster = remember(details.posterUrl) { from?.url ?: details.posterUrl?.takeIf { it.isNotBlank() } }
    val goBack = {
        scene.goesBack = true
        onExit()
    }
    var hue by remember { mutableStateOf<Color?>(null) }
    LookTint(hue)
    val scroll = rememberScrollState()
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { 260.mpx.toPx() }
    val onKey: (KeyEvent) -> Boolean = onKey@{ e ->
        // Back is taken here: on the page's own focus node it would otherwise be spent as a focus exit,
        // which the trap cancels, and the window would never close. Closed on release.
        if (e.key == Key.Back) {
            if (e.type == KeyEventType.KeyUp) goBack()
            return@onKey true
        }
        if (e.type != KeyEventType.KeyDown) return@onKey false
        when (e.key) {
            Key.DirectionDown -> { scope.launch { scroll.animateScrollBy(step) }; true }
            Key.DirectionUp -> { scope.launch { scroll.animateScrollBy(-step) }; true }
            else -> false
        }
    }
    CompositionLocalProvider(LocalPageScene provides scene) {
        OwnTVPopup(onDismissRequest = goBack, stageLayout = true, stageScaled = false, page = details.title) {
            LaunchedEffect(Unit) { focusWhenThere(focus) }
            val reading = if (actions.isEmpty()) Modifier.focusRequester(focus).focusable() else Modifier
            Box(modifier.fillMaxSize().trapAllFocusExit().onPreviewKeyEvent(onKey).then(reading)) {
                val inPicture = isScene || LocalLook.current.pattern.coversColumn(LookScreen.DETAILS)
                Box(Modifier.fillMaxSize().appears { scene.cover }.lookBackdrop(LookScreen.DETAILS)) {
                    if (!inPicture) Box(Modifier.width(StageFrame.Nav + StageFrame.Column).fillMaxHeight().background(StageColors.Panel))
                    if (isScene) {
                        // On top of the fade of the background: a bright sky goes first, and does not lie over the list as a mist.
                        ScenePicture(details.backdropUrl, Modifier.align(Alignment.TopEnd).appears { scene.cover }.size(1640.mpx, 922.mpx), fadeMs = 480, onHue = { hue = it })
                    }
                }
                // An episode has no cover of its own: its still comes a moment later, or the place stays empty.
                if (isScene || details.posterTitle != null || !details.backdropUrl.isNullOrBlank()) DetailsArt(details.posterTitle, poster ?: details.backdropUrl.takeIf { !isScene }, details.title, from?.picture, scene, isScene)
                val textStart = if (isScene) SceneText else StageFrame.Nav + StageFrame.Main
                Box(Modifier.fillMaxSize().drawnAt { Offset(0f, scene.rise * 24.mpx.toPx()) }.appears { scene.text }) {
                    Column(Modifier.padding(start = textStart, end = StageFrame.End, top = StageFrame.HeadTop, bottom = StageFrame.BodyBottom).fillMaxSize()) {
                        if (isScene) SceneHead(details) else PlainHead(details)
                        if (actions.isNotEmpty()) {
                            Row(Modifier.padding(top = if (isScene) 24.mpx else 30.mpx).fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(16.mpx)) {
                                actions.forEachIndexed { i, action ->
                                    StageButton(
                                        text = action.label, icon = action.icon, iconFilled = action.iconFilled, trailing = action.trailing, tinted = action.tinted,
                                        onClick = action.onClick, height = 72.mpx, textSize = 28,
                                        modifier = if (i == 0) Modifier.focusRequester(focus) else Modifier,
                                    )
                                }
                            }
                        }
                        Column(Modifier.padding(top = if (isScene) 30.mpx else 36.mpx).weight(1f).fillMaxWidth().verticalScroll(scroll)) {
                            val plotFade = animateFloatAsState(
                                if (isScene && details.plot.isNullOrBlank()) 0f else 1f, ownTvTween(180), label = "details plot",
                            )
                            if (!details.plot.isNullOrBlank()) {
                                Text(
                                    details.plot, style = stageText(28, 400).copy(lineHeight = 42.mpxSp), color = StageColors.Body,
                                    // Short lines, so that they end where the picture is still faint.
                                    modifier = if (isScene) Modifier.widthIn(max = 940.mpx).appears { plotFade.value } else Modifier,
                                )
                            }
                            if (details.cast.isNotEmpty()) LateCast(details.cast, scene)
                        }
                    }
                    StageHintLine(
                        listOfNotNull(
                            (stringResource(R.string.common_ok) to stringResource(R.string.content_key_select)).takeIf { actions.isNotEmpty() },
                            ("▲▼" to stringResource(R.string.vod_key_scroll)).takeIf { scroll.maxValue > 0 },
                            stringResource(R.string.common_back) to stringResource(R.string.content_close),
                        ),
                        Modifier.padding(start = textStart),
                    )
                }
            }
        }
    }
}

/** Where the poster of the scene starts, and the text beside it. */
private val SceneStart = 176.mpx
private val SceneText = 612.mpx

/** As visible as [share] says. Each part fades by itself, so no picture of all of it has to be made first. */
private fun Modifier.appears(share: () -> Float) = graphicsLayer {
    alpha = share()
    compositingStrategy = CompositingStrategy.ModulateAlpha
}

/** The title and the facts in the frame of the other screens. */
@Composable
private fun PlainHead(details: MediaDetailsUi) {
    if (!details.subtitle.isNullOrBlank()) {
        Text(details.subtitle, style = stageText(26, 600), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 6.mpx))
    }
    Text(details.title, style = stageText(48, 700, (-0.9).mpxSp), color = StageColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (details.metaLine.isNotBlank()) {
        Text(details.metaLine, style = stageText(26, 500), color = StageColors.ItemText, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.mpx))
    }
    if (details.genres.isNotEmpty()) {
        Text(details.genres.joinToString(", "), style = stageText(26, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.mpx))
    }
}

/**
 * The same over the wide picture, in stronger colors. The title is there as text until its lettering has come, and stays
 * when there is none. Both stand on the same line in the same room, so nothing under it moves.
 */
@Composable
private fun SceneHead(details: MediaDetailsUi) {
    var hasArt by remember(details.logoUrl) { mutableStateOf(false) }
    var failed by remember(details.logoUrl) { mutableStateOf(false) }
    val fade = animateFloatAsState(if (hasArt) 1f else 0f, ownTvTween(180), label = "title art")
    // Until there is something of the lettering: without animations there would be a frame without a title.
    val isText by remember(fade) { derivedStateOf { fade.value < 1f } }
    Box(Modifier.padding(top = 68.mpx).heightIn(min = 190.mpx).fillMaxWidth(), contentAlignment = Alignment.BottomStart) {
        if (isText) {
            // Some playlists have half a sentence as the title.
            val isLong = details.title.length > 56
            val type = if (isLong) stageText(46, 700, (-0.9).mpxSp).copy(lineHeight = 56.mpxSp) else stageText(60, 700, (-1.2).mpxSp).copy(lineHeight = 68.mpxSp)
            Text(details.title, style = type, color = StageColors.Text, maxLines = if (isLong) 3 else 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 940.mpx).appears { 1f - fade.value })
        }
        if (details.logoUrl != null && !failed) {
            StageTitleArt(
                url = details.logoUrl, contentDescription = details.title, alignment = Alignment.BottomStart,
                modifier = Modifier.size(560.mpx, 176.mpx).graphicsLayer { alpha = fade.value },
                onShown = { hasArt = true }, onFailed = { failed = true },
            )
        }
    }
    val facts = listOfNotNull(details.subtitle, details.metaLine).filter { it.isNotBlank() }.joinToString(" · ")
    if (facts.isNotEmpty()) {
        Text(facts, style = stageText(28, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 24.mpx))
    }
    if (details.genres.isNotEmpty()) {
        Text(details.genres.joinToString(" · "), style = stageText(26, 500), color = StageColors.Body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.mpx))
    }
}

/**
 * The poster of the page. A still of an episode or a backdrop is wide and keeps that shape. [known] is the picture of the
 * card: it is there from the first frame, and the sharper one takes its place. Without any, a cover is drawn from the [title].
 */
@Composable
private fun DetailsArt(lookup: PosterTitle?, url: String?, title: String, known: Bitmap?, scene: PageScene, isScene: Boolean) {
    var wide by remember(url) { mutableStateOf(false) }
    val place = if (isScene) Modifier.padding(start = SceneStart, top = 192.mpx).width(380.mpx) else Modifier.padding(start = StageFrame.Nav + 28.mpx, top = StageFrame.HeadTop).width(392.mpx)
    Box(
        place.aspectRatio(if (wide && !isScene) 16f / 9f else 2f / 3f)
            .onPlaced { scene.place = it }
            .graphicsLayer { alpha = scene.art }
            .clip(RoundedCornerShape(StageRadii.Poster))
            .then(if (isScene) Modifier.background(StageColors.Raised) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        PosterImage(url, lookup, Modifier.fillMaxSize(), onSuccess = { wide = it.isWide }) {
            if (known != null) {
                Image(remember(known) { known.asImageBitmap() }, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else TitleCover(title)
        }
    }
}

/** The cast. A dozen photos and names are the most work of the page, so it comes when nothing moves any more. */
@Composable
private fun LateCast(cast: List<tv.own.owntv.core.metadata.CastMember>, scene: PageScene) {
    if (!scene.isIn) return
    var isThere by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { isThere = true }
    val fade = animateFloatAsState(if (isThere) 1f else 0f, ownTvTween(200), label = "cast")
    Column(Modifier.appears { fade.value }) {
        // Close to the text: with a plot of five lines the first row of names is then still whole.
        DetailsLabel(stringResource(R.string.content_media_cast), top = 22.mpx)
        CastGrid(cast)
    }
}

private val AsyncImagePainter.State.Success.isWide: Boolean get() = painter.intrinsicSize.run { width > height }

/** A label above a part of the page ("Cast"). */
@Composable
private fun DetailsLabel(text: String, top: Dp) {
    Text(text, style = stageText(26, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = top, bottom = 14.mpx))
}

/**
 * Cast as photo + name cards that wrap onto as many lines as needed.
 *
 * It cannot take the focus: Up and Down scroll the page. Wrapping instead of scrolling
 * sideways keeps every credited actor reachable with the same Up/Down that scrolls the rest.
 *
 * The photos come straight from TMDB's image CDN, which needs no API key and does not touch the metadata
 * service, so showing them costs nothing against anyone's allowance.
 */
@Composable
private fun CastGrid(cast: List<tv.own.owntv.core.metadata.CastMember>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(28.mpx), verticalArrangement = Arrangement.spacedBy(36.mpx)) {
        cast.forEach { member ->
            Column(Modifier.width(150.mpx), horizontalAlignment = Alignment.CenterHorizontally) {
                val photo = tv.own.owntv.core.metadata.MetadataImages.profile(member.profilePath)
                Box(
                    Modifier.size(112.mpx).clip(RoundedCornerShape(56.mpx)).background(StageColors.Raised),
                    contentAlignment = Alignment.Center,
                ) {
                    if (photo != null) {
                        AsyncImage(model = photo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else {
                        // Plenty of credited actors have no TMDB photo; initials read better than a gap.
                        Text(
                            member.name.split(' ').mapNotNull { it.firstOrNull() }.take(2).joinToString("").uppercase(),
                            style = stageText(26, 800), color = StageColors.Muted,
                        )
                    }
                }
                Text(
                    member.name, style = stageText(22, 500), color = StageColors.ItemText,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 10.mpx),
                )
            }
        }
    }
}
