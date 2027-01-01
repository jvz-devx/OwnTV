package tv.own.owntv.features.look

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.features.shell.MainSection
import tv.own.owntv.features.shell.components.RailBottom
import tv.own.owntv.features.shell.components.RailItemFace
import tv.own.owntv.features.shell.components.RailItemWidth
import tv.own.owntv.features.shell.components.RailProfileFace
import tv.own.owntv.features.shell.components.RailTop
import tv.own.owntv.features.shell.components.railItemHeight
import tv.own.owntv.features.shell.components.railLabelRes
import tv.own.owntv.features.shell.components.railOpenMark
import tv.own.owntv.features.shell.components.railSections
import tv.own.owntv.features.shell.components.stageIcon
import tv.own.owntv.ui.components.BrandMark
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.formatCount
import tv.own.owntv.ui.components.rememberAppliedIcon
import tv.own.owntv.ui.format.rememberSystemTimeFormatter
import tv.own.owntv.ui.stage.StageColumn
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageHeart
import tv.own.owntv.ui.stage.stageSelectedBar
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText
import java.util.Calendar

/** Everything is in its place. */
internal val Arrived: () -> Float = { 1f }

/** The parts of an example in the order they come in. */
internal enum class ExamplePart { MENU, COLUMN, CONTENT }

/** Each part starts this much of the way after the one before it. */
private const val PART_DELAY = 0.2f
private val PartEase = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

/** How far [part] has come, when the whole example is at [progress]. */
internal fun arrivalOf(part: ExamplePart, progress: Float): Float {
    val length = 1f - PART_DELAY * (ExamplePart.entries.size - 1)
    return PartEase.transform(((progress - part.ordinal * PART_DELAY) / length).coerceIn(0f, 1f))
}

/** Moves and fades [part] in by the properties of a layer. [arrive] is read when that is drawn, and nowhere else. */
@Composable
internal fun Modifier.arrives(part: ExamplePart, arrive: () -> Float): Modifier = if (arrive === Arrived) this else then(
    remember(part, arrive) {
        Modifier.graphicsLayer {
            val here = arrivalOf(part, arrive())
            alpha = here
            translationY = (1f - here) * 28.mpx.toPx()
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }
    },
)

/**
 * What lies over an example from the bottom of the screen up to [height]. A line that its edge would cut through is not
 * shown at all. [share] goes from 1 to 0 when it leaves; it is only read when that is drawn.
 */
class LookCover(val height: Dp, val share: () -> Float)

/** [cover] on a screen, which is only as high as the example is made. */
internal class ExampleCut(private val cover: LookCover) {
    private var height by mutableIntStateOf(0)

    /** Goes on the example as a whole. */
    val screen = Modifier.layout { measurable, constraints ->
        height = constraints.maxHeight
        val all = measurable.measure(constraints)
        layout(all.width, all.height) { all.place(0, 0) }
    }

    /** How visible something is that comes down to [bottom], in pixels of the design. */
    fun Density.shows(bottom: Float): Float = if (bottom.mpx.toPx() > height - cover.height.toPx()) 1f - cover.share() else 1f
}

/** It comes down to [bottom] and goes when the cover would cut it. */
internal fun Modifier.givesWay(cut: ExampleCut?, bottom: Float): Modifier = if (cut == null) this else graphicsLayer {
    alpha = with(cut) { shows(bottom) }
    compositingStrategy = CompositingStrategy.ModulateAlpha
}

/** Something that can have the focus in the app: here it only looks like it, when [on]. */
@Composable
internal fun ExampleItem(
    on: Boolean,
    radius: Dp,
    modifier: Modifier = Modifier,
    idle: Modifier = Modifier,
    alignment: Alignment = Alignment.CenterStart,
    /** False when something else draws the fill of the focus under it. */
    hasFill: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val palette = LocalStagePalette.current
    Box(modifier.then(if (on && hasFill) Modifier.background(palette.focusFill, RoundedCornerShape(radius)) else idle), contentAlignment = alignment) {
        CompositionLocalProvider(LocalStagePalette provides if (on) palette.onFocus else palette) { content() }
    }
}

/** The parts of the film page that can come in one by one. */
internal enum class FilmPart { POSTER, TITLE, YEAR, GENRE, BUTTON_1, BUTTON_2, BUTTON_3, PLOT, CAST, CAST_1, CAST_2, CAST_3, CAST_4, CAST_5 }

/**
 * Lets the parts of an example move by themselves: each of these goes on one part and can make it a layer. This one adds
 * nothing, so the example simply stands there.
 */
internal open class ExampleLayers {
    /** False when the menu is drawn by who shows the example, because it stays when the page changes. */
    open val hasMenu: Boolean get() = true

    /** False for Home of somebody who has no favorites: a group stands in their place then. */
    open val hasFavorites: Boolean get() = true

    /** The text of the first item is that of the focus; the fill under it is drawn by who shows the example. */
    open val isFirstOn: Boolean get() = false

    /** On the item that gets the focus first in the app. */
    open val first: Modifier get() = Modifier
    open val column: Modifier get() = Modifier

    /** The heading of the page is 0, and the rest follows from the top. */
    open fun row(place: Int): Modifier = Modifier
    open fun film(part: FilmPart): Modifier = Modifier

    companion object {
        val None = ExampleLayers()
    }
}

/** The evening the examples show: always the same one, so the programmes fit the clock. */
@Composable
internal fun exampleTime(hour: Int, minute: Int): String = rememberSystemTimeFormatter()(remember(hour, minute) { exampleMoment(hour, minute) })

internal fun exampleMoment(hour: Int, minute: Int): Long =
    Calendar.getInstance().apply { clear(); set(2026, Calendar.DECEMBER, 28, hour, minute) }.timeInMillis

@Composable
internal fun BoxScope.ExampleClock(modifier: Modifier = Modifier) = Box(
    modifier.align(Alignment.TopEnd).padding(top = StageFrame.HeadTop, end = StageFrame.End).height(StageFrame.HeadHeight),
    contentAlignment = Alignment.CenterEnd,
) { ExampleClockText() }

@Composable
internal fun ExampleClockText() = Text(
    exampleTime(20, 41), style = stageText(32, 600).copy(fontFeatureSettings = "tnum"), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
)

/** Who has the profile at the bottom of the menu. */
internal class ExamplePerson(val name: String = EXAMPLE_PROFILE, val avatarId: Int = -1, val avatarPath: String = "")

private val EVERY_SECTION = railSections(MainSection.allBrowse)

/** The menu, with [open] marked. [icon] goes on the icon at the top and [layer] on each item, with its place. */
@Composable
internal fun ExampleMenu(
    open: MainSection,
    modifier: Modifier = Modifier,
    sections: List<MainSection> = EVERY_SECTION,
    person: ExamplePerson = remember { ExamplePerson() },
    icon: Modifier = Modifier,
    layer: (Int) -> Modifier = { Modifier },
) {
    BoxWithConstraints(modifier.width(StageFrame.Nav).fillMaxHeight()) {
        val item = Modifier.size(RailItemWidth, railItemHeight(maxHeight, sections.size + 1))
        BrandMark(rememberAppliedIcon(), 60.mpx, Modifier.align(Alignment.TopCenter).offset(y = 44.mpx).then(icon))
        Column(Modifier.fillMaxSize().padding(top = RailTop, bottom = RailBottom), horizontalAlignment = Alignment.CenterHorizontally) {
            sections.forEachIndexed { i, section ->
                Box(layer(i).then(if (section == open) item.railOpenMark() else item), contentAlignment = Alignment.Center) {
                    RailItemFace(section.stageIcon, stringResource(section.railLabelRes), if (section == open) stageAccent.accent else StageColors.NavText)
                }
            }
            Spacer(Modifier.weight(1f))
            Box(layer(sections.size).then(item), contentAlignment = Alignment.Center) { RailProfileFace(person.name, person.avatarId, person.avatarPath, StageColors.NavText) }
        }
    }
}

/** How low the last line of the column comes, in pixels of the design. */
private const val GROUPS_BOTTOM = 876f

private enum class GroupKind { GROUP, OPEN, HEADING, SHUT, QUIET }

/** The column with the groups of Live TV. A favorite group stands at the top, also when it is [open]. */
@Composable
internal fun ExampleGroups(title: String, open: Boolean, cut: ExampleCut?, modifier: Modifier = Modifier) {
    val locale = LocalConfiguration.current.locales[0]
    StageColumn(title, modifier) {
        // What does not fit goes off the bottom, as in a list.
        Column(Modifier.wrapContentHeight(Alignment.Top, unbounded = true), verticalArrangement = Arrangement.spacedBy(2.mpx)) {
            GroupLine(stringResource(R.string.content_category_favorites), formatCount(FAVORITE_COUNT)) { StageHeart(true, 32) }
            GroupLine(exampleGroup(), formatCount(10), if (open) GroupKind.OPEN else GroupKind.GROUP) { StageHeart(true, 24, Modifier.padding(start = 3.mpx)) }
            GroupLine(stringResource(R.string.content_category_recently_watched), formatCount(6), icon = OwnTVIcon.CLOCK)
            GroupLine(stringResource(R.string.content_category_all_channels), formatCount(91), icon = OwnTVIcon.LIVE_TV)
            GroupLine(locale.getDisplayLanguage(locale), groups(3), GroupKind.HEADING)
            GroupLine(stringResource(R.string.content_genre_news).uppercase(locale), formatCount(4))
            GroupLine(stringResource(R.string.content_genre_sport).uppercase(locale), formatCount(4))
            GroupLine(stringResource(R.string.content_genre_kids).uppercase(locale), formatCount(2))
            GroupLine(stringResource(R.string.groups_general), groups(1), GroupKind.HEADING)
            GroupLine(stringResource(R.string.content_genre_music).uppercase(locale), formatCount(4))
            GroupLine(stringResource(R.string.groups_search), null, GroupKind.QUIET, OwnTVIcon.SEARCH)
            GroupLine(stringResource(R.string.groups_languages_change), null, GroupKind.QUIET, OwnTVIcon.LANGUAGE)
            GroupLine(stringResource(R.string.groups_others), groups(10), GroupKind.SHUT, modifier = Modifier.givesWay(cut, GROUPS_BOTTOM))
        }
    }
}

/** With large text there is only room for the number, as in the real column. */
@Composable
private fun groups(count: Int) =
    if (LocalDensity.current.fontScale > 1.1f) formatCount(count) else pluralStringResource(R.plurals.groups_count, count, formatCount(count))

@Composable
private fun GroupLine(name: String, count: String?, kind: GroupKind = GroupKind.GROUP, icon: OwnTVIcon? = null, modifier: Modifier = Modifier, mark: (@Composable () -> Unit)? = null) {
    val accent = stageAccent.accent
    val isHeading = kind == GroupKind.HEADING || kind == GroupKind.SHUT
    val color = if (kind == GroupKind.OPEN) accent else if (kind == GroupKind.QUIET) StageColors.Muted else StageColors.Text
    val quiet = if (kind == GroupKind.OPEN) accent else StageColors.Muted
    Row(
        modifier.padding(top = if (isHeading) 12.mpx else 0.mpx).fillMaxWidth().height(52.mpx)
            .then(if (kind == GroupKind.OPEN) Modifier.stageSelectedBar(accent, 9.mpx) else Modifier)
            .padding(start = 26.mpx, end = 28.mpx),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!isHeading) Box(Modifier.width(46.mpx)) {
            if (mark != null) mark() else if (icon != null) OwnTVIcon(icon, quiet, Modifier.size(30.mpx))
        }
        Text(
            name, style = stageText(28, if (isHeading) 700 else 600), color = color,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        if (count != null) Text(
            count, style = stageText(if (isHeading) 22 else 24, 500), color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.mpx, end = if (isHeading) 10.mpx else 0.mpx),
        )
        if (isHeading) OwnTVIcon(if (kind == GroupKind.SHUT) OwnTVIcon.CHEVRON else OwnTVIcon.CHEVRON_DOWN, quiet, Modifier.size(28.mpx))
    }
}

/** A button as [tv.own.owntv.ui.stage.StageButton] and the player draw it. */
@Composable
internal fun ExampleButton(icon: OwnTVIcon, text: String, on: Boolean, modifier: Modifier = Modifier, trailing: String? = null, size: Int = 28, iconSize: Int = 28, gap: Int = 12, shrinks: Boolean = false) {
    ExampleItem(
        on, StageRadii.Button, modifier.height(72.mpx),
        idle = Modifier.background(StageColors.Raised, RoundedCornerShape(StageRadii.Button)), alignment = Alignment.Center,
    ) {
        Row(Modifier.padding(horizontal = 26.mpx), horizontalArrangement = Arrangement.spacedBy(gap.mpx), verticalAlignment = Alignment.CenterVertically) {
            OwnTVIcon(icon, StageColors.Text, Modifier.size(iconSize.mpx))
            Text(text, style = stageText(size, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = if (shrinks) Modifier.weight(1f, fill = false) else Modifier)
            if (trailing != null) Text(trailing, style = stageText(size, 600), color = if (on) StageColors.Text else StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun exampleGroup(): String {
    val locale = LocalConfiguration.current.locales[0]
    return androidx.compose.runtime.remember(locale) {
        val region = android.icu.util.ULocale.addLikelySubtags(android.icu.util.ULocale.forLocale(locale))
        region.toLocale().getDisplayCountry(locale).ifBlank { locale.getDisplayLanguage(locale) }.uppercase(locale)
    }
}
