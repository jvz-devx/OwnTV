package tv.own.owntv.features.shell.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import java.util.Locale
import tv.own.owntv.R
import tv.own.owntv.core.metadata.CastMember
import tv.own.owntv.core.metadata.MetadataImages
import tv.own.owntv.core.model.ContentMenu
import tv.own.owntv.features.epg.GuideMenuHost
import tv.own.owntv.ui.components.FAVOURITE_ACTION
import tv.own.owntv.ui.components.MenuAction
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.arranged
import tv.own.owntv.ui.components.favouriteFirst
import tv.own.owntv.ui.stage.StageGroupLabel
import tv.own.owntv.ui.stage.StageMenuHeader
import tv.own.owntv.ui.stage.StageMenuItem
import tv.own.owntv.ui.stage.StageTag
import tv.own.owntv.ui.stage.drawInnerRing
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText
import tv.own.owntv.ui.theme.stageTone

/*
 * What Movies, Series, Home, Search and Downloads share about a title: its facts as text, its cast, and the menu
 * with its options.
 */

/** What is known about a title, for its page, the line above the grid and Search. Every part is optional. */
internal data class VodTitleInfo(
    val title: String,
    val logoUrl: String?,
    /** A wide picture, never a poster. */
    val backdropUrl: String?,
    val posterUrl: String?,
    val year: Int?,
    val genres: List<String>,
    val runtimeSecs: Int?,
    val rating: Double?,
    val tags: List<String>,
    val plot: String?,
    val cast: List<CastMember>,
)

/** A rating as the design writes it: one decimal, in the user's number format ("8.4", "8,4"). */
internal fun vodRating(rating: Double): String = String.format(Locale.getDefault(), "%.1f", rating)

/** "1 h 42 min", or "48 min" under an hour. */
@Composable
internal fun vodRuntime(secs: Int): String {
    val h = secs / 3600
    val m = (secs % 3600) / 60
    return if (h > 0) stringResource(R.string.home_duration_hours_minutes, h, m) else stringResource(R.string.player_duration_minutes, m)
}

/**
 * The outlined quality badges of a title: "4K", "HDR10", "5.1" and the like.
 *
 * Both halves come from what the provider advertised in the item's own name, parsed at sync time:
 * [qualityRank] is the resolution ladder core assigns, and [advertisedCapabilities] is its
 * "•"-joined list of HDR and audio markers. They are technical tokens: "4K" is "4K" in
 * every language, so nothing here is translated.
 */
fun cinematicQualityBadges(qualityRank: Int, advertisedCapabilities: String?): List<String> = buildList {
    when (qualityRank) {
        5 -> add("8K")
        4 -> add("4K")
        3 -> add("1080p")
        2 -> add("720p")
        1 -> add("SD")
    }
    advertisedCapabilities?.split("•")?.forEach { it.trim().takeIf(String::isNotEmpty)?.let(::add) }
}

/** "Movies" 46/800, then the crumb "‹ **Disney+ Kids Movies** · 136 titles" (no ‹ when the column is on screen). */
@Composable
internal fun VodHeader(section: String, category: String, count: String?, showChevron: Boolean, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(22.mpx), verticalAlignment = Alignment.Bottom) {
        Text(section, style = stageText(46, 800, (-1).mpxSp), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(
            Modifier.padding(bottom = 3.mpx),
            horizontalArrangement = Arrangement.spacedBy(12.mpx),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showChevron) OwnTVIcon(OwnTVIcon.CHEVRON_LEFT, StageColors.Muted, Modifier.size(20.mpx))
            Text(
                category, style = stageText(20, 700), color = stageAccent.accent,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            if (count != null) Text("· $count", style = stageText(20, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** `metaHtml`: "2026 • Animation, Family • 1 h 42 min • ★ 8.4 [4K] [HDR]", 600 weight, dots at 40%. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VodMeta(parts: List<String>, rating: Double?, tags: List<String>, size: Int, modifier: Modifier = Modifier) {
    val text = stageTone(Color(0xFFD3DCD8), StageColors.Body)
    val items = parts + listOfNotNull(rating?.let { "★" })
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(14.mpx),
        verticalArrangement = Arrangement.spacedBy(6.mpx),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { i, part ->
            if (i > 0) Text("•", style = stageText(size, 600), color = text.copy(alpha = 0.4f))
            if (part == "★" && i == items.lastIndex && rating != null) {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = StageColors.RatingStar)) { append("★") }
                        append(" " + vodRating(rating))
                    },
                    style = stageText(size, 600), color = text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(part, style = stageText(size, 600), color = text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        tags.forEach { StageTag(it) }
    }
}

/** `.cast`: photos 64 round with a 2 px white-14% ring, the initials when there is no photo. */
@Composable
internal fun VodCast(cast: List<CastMember>, count: Int, modifier: Modifier = Modifier) {
    val castRing = StageColors.Ink.copy(alpha = 0.14f)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(20.mpx)) {
        cast.take(count).forEach { member ->
            Column(Modifier.width(84.mpx), horizontalAlignment = Alignment.CenterHorizontally) {
                val photo = MetadataImages.profile(member.profilePath)
                Box(
                    Modifier
                        .size(64.mpx)
                        .drawBehind { drawInnerRing(castRing, 2.mpx.toPx(), size.minDimension / 2f) }
                        .padding(2.mpx)
                        .clip(CircleShape)
                        .background(StageColors.Raised),
                    contentAlignment = Alignment.Center,
                ) {
                    if (photo != null) {
                        AsyncImage(
                            model = photo, contentDescription = null, contentScale = ContentScale.Crop,
                            alignment = BiasAlignment(0f, -0.6f), modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            member.name.split(' ').mapNotNull { it.firstOrNull() }.take(2).joinToString("").uppercase(),
                            style = stageText(22, 800), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.height(8.mpx))
                Text(
                    member.name, style = stageText(14.5f, 600).copy(lineHeight = (14.5f * 1.25f).mpxSp), color = StageColors.Muted,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** Group ids of a title's options menu, in order: WATCH, LIBRARY, ORGANISE, DETAILS. */
internal const val VodGroupWatch = 0
internal const val VodGroupLibrary = 1
internal const val VodGroupOrganise = 2
internal const val VodGroupDetails = 3

/**
 * ☰ Title options, 540 wide at the right: the poster 52×78, the title and "2026 ·
 * Disney+ Kids Movies", then the actions in the order the user set in Settings › Long-press menus,
 * under their group labels while that is the shipped order. Keys in [disabled] are drawn at 45% and do nothing ("Remove from history"
 * for a title never watched); [values] are the dim right-hand values. Focus starts on the favourite.
 */
@Composable
internal fun VodOptionsMenu(
    title: String,
    subtitle: String?,
    posterUrl: String?,
    x: Float,
    menu: ContentMenu,
    actions: List<MenuAction>,
    disabled: Set<String>,
    onDismiss: () -> Unit,
    values: Map<String, String> = emptyMap(),
    /** For an episode: 250 down, a 112×63 still, focus starting on Download. */
    top: Dp = 60.mpx,
    artWidth: Dp = 52.mpx,
    artHeight: Dp = 78.mpx,
    firstFocusKey: String = FAVOURITE_ACTION,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val locale = androidx.compose.ui.text.intl.Locale.current.platformLocale
    val labels = listOf(
        R.string.content_menu_group_watch, R.string.content_menu_group_library,
        R.string.content_menu_group_organise, R.string.content_menu_group_details,
    ).map { stringResource(it).uppercase(locale) }
    val arrangedMenu = arranged(menu, actions).favouriteFirst()
    val ordered = arrangedMenu.actions
    val focusKey = ordered.firstOrNull { it.key == firstFocusKey && it.key !in disabled }?.key ?: ordered.firstOrNull { it.key !in disabled }?.key
    GuideMenuHost(x = x, top = top, width = 540.mpx, onDismiss = onDismiss) {
        StageMenuHeader(
            title = title, subtitle = subtitle,
            leading = {
                Box(Modifier.size(artWidth, artHeight).clip(RoundedCornerShape(9.mpx)).background(StageColors.Ink.copy(alpha = 0.06f))) {
                    if (!posterUrl.isNullOrBlank()) AsyncImage(model = posterUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            },
        )
        var previousGroup: Int? = null
        ordered.forEach { action ->
            if (arrangedMenu.headings && action.key != FAVOURITE_ACTION) {
                if (action.group != previousGroup) StageGroupLabel(labels[action.group])
                previousGroup = action.group
            }
            StageMenuItem(
                text = action.label, icon = action.icon, value = values[action.key],
                enabled = action.key !in disabled, onClick = action.onClick,
                modifier = if (action.key == focusKey) Modifier.focusRequester(focus) else Modifier,
            )
        }
    }
}
