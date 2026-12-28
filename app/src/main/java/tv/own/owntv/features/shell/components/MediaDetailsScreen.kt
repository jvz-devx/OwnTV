package tv.own.owntv.features.shell.components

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.own.owntv.R
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.OwnTVPopup
import tv.own.owntv.ui.components.trapAllFocusExit
import tv.own.owntv.ui.look.LocalLook
import tv.own.owntv.ui.look.LookScreen
import tv.own.owntv.ui.look.coversColumn
import tv.own.owntv.ui.look.lookBackdrop
import tv.own.owntv.ui.stage.StageButton
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageHintLine
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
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
    val metaLine: String = "",          // "2026 · ★ 7.6 · 2h 10m"
    val genres: List<String> = emptyList(),
    val plot: String? = null,
    val cast: List<tv.own.owntv.core.metadata.CastMember> = emptyList(),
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
 * A title on a page of its own, in the frame of the other screens: the poster in the column, and beside it the
 * title, the facts, the buttons and the text. The focus stays on the buttons and starts on the first. Up and
 * Down scroll the text, Back closes the page. Without [actions] the page is there to read.
 */
@Composable
fun MediaDetailsScreen(details: MediaDetailsUi, onExit: () -> Unit, modifier: Modifier = Modifier, actions: List<DetailsAction> = emptyList()) {
    val scroll = rememberScrollState()
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { 260.mpx.toPx() }
    val onKey: (KeyEvent) -> Boolean = onKey@{ e ->
        // Back is taken here: on the page's own focus node it would otherwise be spent as a focus exit,
        // which the trap cancels, and the window would never close. Closed on release.
        if (e.key == Key.Back) {
            if (e.type == KeyEventType.KeyUp) onExit()
            return@onKey true
        }
        if (e.type != KeyEventType.KeyDown) return@onKey false
        when (e.key) {
            Key.DirectionDown -> { scope.launch { scroll.animateScrollBy(step) }; true }
            Key.DirectionUp -> { scope.launch { scroll.animateScrollBy(-step) }; true }
            else -> false
        }
    }
    OwnTVPopup(onDismissRequest = onExit, stageLayout = true, stageScaled = false, page = true) {
        LaunchedEffect(Unit) {
            // The window can take a few frames before it accepts the focus.
            repeat(20) {
                delay(50)
                if (runCatching { focus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            }
        }
        val reading = if (actions.isEmpty()) Modifier.focusRequester(focus).focusable() else Modifier
        Box(modifier.fillMaxSize().lookBackdrop(LookScreen.DETAILS).trapAllFocusExit().onPreviewKeyEvent(onKey).then(reading)) {
            val inPicture = LocalLook.current.pattern.coversColumn(LookScreen.DETAILS)
            Box(Modifier.width(StageFrame.Nav + StageFrame.Column).fillMaxHeight().then(if (inPicture) Modifier else Modifier.background(StageColors.Panel))) {
                DetailsArt(details.posterUrl?.takeIf { it.isNotBlank() } ?: details.backdropUrl)
            }
            Column(Modifier.padding(start = StageFrame.Nav + StageFrame.Main, end = StageFrame.End, top = StageFrame.HeadTop, bottom = StageFrame.BodyBottom).fillMaxSize()) {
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
                if (actions.isNotEmpty()) {
                    Row(Modifier.padding(top = 30.mpx).fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(16.mpx)) {
                        actions.forEachIndexed { i, action ->
                            StageButton(
                                text = action.label, icon = action.icon, iconFilled = action.iconFilled, trailing = action.trailing, tinted = action.tinted,
                                onClick = action.onClick, height = 72.mpx, textSize = 28,
                                modifier = if (i == 0) Modifier.focusRequester(focus) else Modifier,
                            )
                        }
                    }
                }
                Column(Modifier.padding(top = 36.mpx).weight(1f).fillMaxWidth().verticalScroll(scroll)) {
                    if (!details.plot.isNullOrBlank()) {
                        Text(details.plot, style = stageText(28, 400).copy(lineHeight = 42.mpxSp), color = StageColors.Body)
                    }
                    if (details.cast.isNotEmpty()) {
                        DetailsLabel(stringResource(R.string.content_media_cast))
                        CastGrid(details.cast)
                    }
                }
            }
            StageHintLine(
                listOfNotNull(
                    (stringResource(R.string.common_ok) to stringResource(R.string.content_key_select)).takeIf { actions.isNotEmpty() },
                    ("▲▼" to stringResource(R.string.vod_key_scroll)).takeIf { scroll.maxValue > 0 },
                    stringResource(R.string.common_back) to stringResource(R.string.content_close),
                ),
                Modifier.padding(start = StageFrame.Nav + StageFrame.Main),
            )
        }
    }
}

/** The poster in the column of the page. A still of an episode or a backdrop is wide and keeps that shape. */
@Composable
private fun DetailsArt(url: String?) {
    if (url.isNullOrBlank()) return
    var wide by remember(url) { mutableStateOf(false) }
    AsyncImage(
        model = url, contentDescription = null, contentScale = ContentScale.Crop,
        onSuccess = { wide = it.painter.intrinsicSize.run { width > height } },
        modifier = Modifier.padding(start = StageFrame.Nav + 28.mpx, top = StageFrame.HeadTop).width(392.mpx)
            .aspectRatio(if (wide) 16f / 9f else 2f / 3f).clip(RoundedCornerShape(StageRadii.Poster)),
    )
}

/** A label above a part of the page ("Cast"). */
@Composable
private fun DetailsLabel(text: String) {
    Text(text, style = stageText(26, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 36.mpx, bottom = 14.mpx))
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
    FlowRow(horizontalArrangement = Arrangement.spacedBy(28.mpx), verticalArrangement = Arrangement.spacedBy(24.mpx)) {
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
