package tv.own.owntv.features.shell.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceAtMost
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import tv.own.owntv.R
import tv.own.owntv.features.shell.MainSection
import tv.own.owntv.ui.components.BrandMark
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.rememberAppliedIcon
import tv.own.owntv.ui.look.LocalLook
import tv.own.owntv.ui.look.LookPattern
import tv.own.owntv.ui.stage.LocalFocusTrail
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.focusTrail
import tv.own.owntv.ui.stage.rememberFocusTrail
import tv.own.owntv.ui.stage.pageMotionMs
import tv.own.owntv.ui.stage.stageSelectedBar
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/**
 * What the menu's "Now Playing" item stands for: the docked channel, or the equalizer while Audio Mode is
 * running (there is no picture then).
 */
data class NowPlayingRail(val logoUrl: String?, val audioMode: Boolean, val playing: Boolean)

/** The menu from top to bottom. Library and Settings follow, and are always there. */
private val StageRailOrder = listOf(
    MainSection.SEARCH, MainSection.HOME, MainSection.LIVE_TV, MainSection.EPG, MainSection.WATCH_BACK,
    MainSection.MOVIES, MainSection.SERIES, MainSection.SPORTS,
)

/** Where content starts on Settings pages that still draw no header of their own: below the clock's line. */
val StageContentTop = 110.mpx

/** The item a section belongs to. Downloads and My Files live in the Library. */
internal fun railItemOf(selected: MainSection, visible: Set<MainSection>): MainSection = when (selected) {
    MainSection.MORE, MainSection.DOWNLOADS, MainSection.FILES -> MainSection.MORE
    MainSection.SEARCH, MainSection.SETTINGS -> selected
    in visible -> selected
    else -> StageRailOrder.firstOrNull { it in visible } ?: MainSection.MORE
}

/** How far down the menu the item of a section stands. */
internal fun menuPlace(section: MainSection): Int = when (section) {
    MainSection.MORE, MainSection.DOWNLOADS, MainSection.FILES -> StageRailOrder.size
    MainSection.SETTINGS -> StageRailOrder.size + 1
    else -> StageRailOrder.indexOf(section)
}

/**
 * The menu: one fixed column at the start of every screen, each item an icon with its name under it. It never
 * opens, closes or covers anything, so every screen begins at the same place and the way back is always the
 * same. Entering it from the content lands on the open section; ▶ returns to exactly where the content was
 * ([contentFocusRequester]).
 */
@Composable
fun StageRail(
    selected: MainSection,
    visibleSections: Set<MainSection>,
    onSelect: (MainSection) -> Unit,
    profileName: String,
    onSwitchProfile: () -> Unit,
    onPickAvatar: () -> Unit,
    /** A section got the focus, or lost it. */
    onItemFocus: (MainSection, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** The profile's drawn avatar (-1 = none) and its own picture (blank = none). */
    avatarId: Int = -1,
    avatarPath: String = "",
    selectedItemFocusRequester: FocusRequester,
    contentFocusRequester: FocusRequester,
    /** A screen's own way in, when it has one (Home returns to the exact control left from). Asked at the key. */
    enterContent: () -> (() -> Boolean)?,
    onFocused: () -> Unit,
    nowPlaying: NowPlayingRail?,
    onNowPlaying: () -> Unit,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    var hasFocus by remember { mutableStateOf(false) }
    val open = railItemOf(selected, visibleSections)
    val items = railSections(visibleSections)
    val trail = rememberFocusTrail()
    val motion = remember(scope) { RailMotion(scope) }
    val selectionMs = pageMotionMs(425)

    BoxWithConstraints(modifier.width(StageFrame.Nav).fillMaxHeight()) {
        val itemHeight = railItemHeight(maxHeight, rows = items.size + 1 + (if (nowPlaying != null) 1 else 0))
        BrandMark(rememberAppliedIcon(), 60.mpx, Modifier.align(Alignment.TopCenter).offset(y = 44.mpx))
        CompositionLocalProvider(LocalFocusTrail provides trail) {
        Column(
            Modifier
                .fillMaxSize()
                .focusTrail(trail)
                .padding(top = RailTop, bottom = RailBottom)
                .onFocusChanged {
                    // Every entry from the content lands on the open section, not on whatever item happens to
                    // line up; moves inside the menu do not re-trigger this.
                    val entered = it.hasFocus && !hasFocus
                    hasFocus = it.hasFocus
                    if (it.hasFocus) onFocused()
                    if (entered) scope.launch { runCatching { selectedItemFocusRequester.requestFocus() } }
                }
                .focusProperties {
                    onExit = {
                        val out = if (rtl) FocusDirection.Left else FocusDirection.Right
                        val enter = enterContent()
                        if (requestedFocusDirection == out && enter != null) {
                            // Focus cannot be moved from inside a focus change: stop this one, and let
                            // the screen place focus itself on the next frame.
                            cancelFocusChange()
                            scope.launch {
                                withFrameNanos { }
                                if (!enter()) runCatching { contentFocusRequester.requestFocus() }
                            }
                        } else if (requestedFocusDirection == out && runCatching { contentFocusRequester.requestFocus() }.getOrDefault(false)) {
                            cancelFocusChange()
                        }
                    }
                }
                .onKeyEvent { e ->
                    val out = if (rtl) Key.DirectionLeft else Key.DirectionRight
                    if (e.key != out) return@onKeyEvent false
                    if (e.type == KeyEventType.KeyDown) scope.launch {
                        if (enterContent()?.invoke() != true) runCatching { contentFocusRequester.requestFocus() }
                    }
                    true
                }
                .focusGroup(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (nowPlaying != null) {
                RailItem(
                    icon = if (nowPlaying.audioMode) OwnTVIcon.EQ else OwnTVIcon.PLAY,
                    label = stringResource(R.string.shell_now_playing),
                    active = false,
                    onClick = onNowPlaying,
                    modifier = Modifier.height(itemHeight),
                )
            }
            // By name: Watch back comes and goes with the playlist, and must not take the focus from the item below it.
            items.forEach { section -> key(section) {
                RailItem(
                    icon = section.stageIcon,
                    label = stringResource(section.railLabelRes),
                    active = section == open,
                    onClick = {
                        if (section != open) motion.select(section, selectionMs)
                        onSelect(section)
                    },
                    iconMotion = if (motion.section == section) Modifier.railKick(motion, rtl) else Modifier,
                    modifier = Modifier.height(itemHeight).onFocusChanged { onItemFocus(section, it.isFocused) }.then(if (section == open) Modifier.focusRequester(selectedItemFocusRequester) else Modifier),
                )
            } }
            Spacer(Modifier.weight(1f))
            RailProfile(profileName, avatarId, avatarPath, onSwitchProfile, onPickAvatar, Modifier.height(itemHeight))
        }
        }
        motion.section?.let { destination ->
            val index = items.indexOf(destination)
            if (selectionMs > 0 && index >= 0 && destination == open) {
                val row = index + if (nowPlaying == null) 0 else 1
                RailStroke(motion, RailTop + itemHeight * (row + 0.5f), Modifier.matchParentSize())
            }
        }
    }
}

/** Where the items begin under the mark, and end above the edge of the screen. */
internal val RailTop = 128.mpx
internal val RailBottom = 28.mpx
internal val RailItemWidth = 132.mpx

/** The items of the menu, without the profile. */
internal fun railSections(visible: Set<MainSection>): List<MainSection> =
    StageRailOrder.filter { it == MainSection.SEARCH || it in visible } + MainSection.MORE + MainSection.SETTINGS

/** Full height when there is room; with every section on, and something playing, the items move closer. */
internal fun railItemHeight(menu: Dp, rows: Int): Dp = ((menu - RailTop - RailBottom) / rows).coerceAtMost(94.mpx)

@get:StringRes
internal val MainSection.railLabelRes: Int get() = if (this == MainSection.MORE) R.string.nav_library else labelRes

internal val MainSection.stageIcon: OwnTVIcon
    get() = when (this) {
        MainSection.SEARCH -> OwnTVIcon.SEARCH
        MainSection.HOME -> OwnTVIcon.HOME
        MainSection.LIVE_TV -> OwnTVIcon.LIVE_TV
        MainSection.EPG -> OwnTVIcon.EPG
        MainSection.WATCH_BACK -> OwnTVIcon.REWIND
        MainSection.SPORTS -> OwnTVIcon.SPORTS
        MainSection.MOVIES -> OwnTVIcon.MOVIES
        MainSection.SERIES -> OwnTVIcon.SERIES
        MainSection.DOWNLOADS -> OwnTVIcon.DOWNLOADS
        MainSection.FILES -> OwnTVIcon.FOLDER
        MainSection.MORE -> OwnTVIcon.TILES
        MainSection.SETTINGS -> OwnTVIcon.GEAR
    }

/** An icon with its name under it. The open section is in the accent, with the bar at its start. */
@Composable
private fun RailItem(icon: OwnTVIcon, label: String, active: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, iconMotion: Modifier = Modifier) {
    val a = stageAccent
    StageSurface(
        onClick = onClick,
        radius = StageRadii.Nav,
        // Isolated in its own layer so OK-press animation does not redraw all menu items on every frame.
        modifier = modifier.width(RailItemWidth).graphicsLayer { },
        idle = if (active) Modifier.railOpenMark() else Modifier,
        contentAlignment = Alignment.Center,
    ) { focused -> RailItemFace(icon, label, if (focused) a.onAccent else if (active) a.accent else StageColors.NavText, iconMotion) }
}

/** What marks the open item. On ribbed glass the accent needs the flat page behind it to be read. */
@Composable
internal fun Modifier.railOpenMark(): Modifier {
    val onGlass = if (LocalLook.current.pattern == LookPattern.RIBBED) background(StageColors.Page, RoundedCornerShape(StageRadii.Nav)) else this
    return onGlass.stageSelectedBar(stageAccent.accent, 18.mpx)
}

@Composable
internal fun RailItemFace(icon: OwnTVIcon, label: String, color: Color, iconMotion: Modifier = Modifier) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        OwnTVIcon(icon, color, Modifier.size(36.mpx).then(iconMotion))
        Spacer(Modifier.height(5.mpx))
        // A long name ("Einstellungen") gets a little smaller and the full width rather than being cut.
        BasicText(
            label,
            style = stageText(22, 600).copy(color = color, textAlign = TextAlign.Center),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = 20.mpxSp, maxFontSize = 22.mpxSp, stepSize = 0.5.mpxSp),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** The profile at the bottom. OK switches profile; a long press changes the picture. */
@Composable
private fun RailProfile(name: String, avatarId: Int, avatarPath: String, onSwitchProfile: () -> Unit, onPickAvatar: () -> Unit, modifier: Modifier) {
    StageSurface(
        onClick = onSwitchProfile,
        onLongClick = onPickAvatar,
        radius = StageRadii.Nav,
        modifier = modifier.width(RailItemWidth),
        contentAlignment = Alignment.Center,
    ) { focused -> RailProfileFace(name, avatarId, avatarPath, if (focused) stageAccent.onAccent else StageColors.NavText) }
}

@Composable
internal fun RailProfileFace(name: String, avatarId: Int, avatarPath: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        RailAvatar(name.trim().take(1).uppercase().ifEmpty { "?" }, size = 40, textSize = 22, avatarId = avatarId, imagePath = avatarPath)
        Spacer(Modifier.height(4.mpx))
        Text(
            name, style = stageText(22, 600), color = color,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.mpx),
        )
    }
}

/** The profile's avatar or own picture in a circle; with neither, its initial. */
@Composable
internal fun RailAvatar(initial: String, size: Int = 46, textSize: Int = 22, avatarId: Int = -1, imagePath: String = "") {
    if (avatarId != -1 || imagePath.isNotBlank()) {
        tv.own.owntv.ui.components.OwnTVAvatar(avatarId = avatarId, imagePath = imagePath, modifier = Modifier.size(size.mpx).clip(CircleShape))
        return
    }
    // On the focus fill the letter turns dark, so the disc under it turns as well, as in a ProfilePicture.
    val palette = LocalStagePalette.current
    val disc = if (palette.focused) palette.focusInk else StageColors.LineStrong
    val ink = if (palette.focused) palette.focusFill else StageColors.Text
    Box(Modifier.size(size.mpx).background(disc, CircleShape), contentAlignment = Alignment.Center) {
        Text(initial, style = stageText(textSize, 700), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
