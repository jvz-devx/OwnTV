package tv.own.owntv.features.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.R
import tv.own.owntv.core.categorylock.PinDoor
import tv.own.owntv.core.database.entity.ProfileEntity
import tv.own.owntv.features.look.intro.LocalFocusHeld
import tv.own.owntv.features.look.intro.introGoal
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.look.LookScreen
import tv.own.owntv.ui.look.lookBackdrop
import tv.own.owntv.ui.stage.StageFocus
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/**
 * The "Who's watching?" launch gate. Shown when more than one profile exists. Picking a
 * profile makes it active (and prompts for a PIN if it's locked); [onEnter] records the selected
 * profile id and proceeds into the shell.
 */
@Composable
fun ProfileGate(onEnter: (Long) -> Unit, onAddProfile: () -> Unit, modifier: Modifier = Modifier) {
    val vm: ProfilesViewModel = koinViewModel()
    val profiles by vm.profiles.collectAsStateWithLifecycle()

    var pinFor by remember { mutableStateOf<ProfileEntity?>(null) }
    val firstFocus = remember { FocusRequester() }

    val focusHeld = LocalFocusHeld.current
    LaunchedEffect(profiles.isNotEmpty(), focusHeld) {
        if (profiles.isEmpty() || focusHeld) return@LaunchedEffect
        // At a start the window has no size yet and refuses it, so ask again until it is given.
        repeat(FOCUS_FRAMES) {
            if (runCatching { firstFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            withFrameNanos { }
        }
    }

    fun choose(p: ProfileEntity) {
        if (p.pinHash != null) {
            pinFor = p
        } else {
            vm.switchTo(p) { onEnter(p.id) }
        }
    }

    Column(
        modifier = modifier.fillMaxSize().lookBackdrop(LookScreen.PROFILES),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.profiles_gate_title), style = stageText(54, 700), color = StageColors.Text,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 64.mpx),
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(40.mpx),
            contentPadding = PaddingValues(horizontal = 64.mpx),
            modifier = Modifier.padding(top = 64.mpx).focusGroup(),
        ) {
            items(profiles, key = { it.id }) { p ->
                GateTile(
                    name = p.name,
                    note = if (p.isKids) stringResource(R.string.profiles_kids_badge) else null,
                    onClick = { choose(p) },
                    modifier = if (p.id == profiles.first().id) Modifier.focusRequester(firstFocus).introGoal(TILE_CORNER.mpx) else Modifier,
                ) {
                    ProfilePicture(p.avatarId, p.avatarPath.orEmpty(), p.name, AVATAR_SIZE)
                    if (p.pinHash != null) LockBadge(Modifier.align(Alignment.BottomEnd))
                }
            }
            item {
                GateTile(stringResource(R.string.profiles_add), note = null, onClick = onAddProfile) {
                    OwnTVIcon(OwnTVIcon.ADD, StageColors.Muted, Modifier.align(Alignment.Center).size(76.mpx))
                }
            }
        }
    }

    pinFor?.let { p ->
        PinPrompt(
            door = PinDoor.PROFILE,
            check = { vm.verifyPin(p, it) },
            onUnlock = { vm.switchTo(p) { onEnter(p.id) } },
            onDismiss = { pinFor = null },
            title = stringResource(R.string.profiles_enter_pin, p.name),
            compact = false,
        )
    }
}

/** One profile to choose: its picture on the focus fill, and its name under it. */
@Composable
private fun GateTile(name: String, note: String?, onClick: () -> Unit, modifier: Modifier = Modifier, picture: @Composable BoxScope.() -> Unit) {
    Column(Modifier.width(TILE_SIZE.mpx), horizontalAlignment = Alignment.CenterHorizontally) {
        StageSurface(
            onClick = onClick,
            radius = TILE_CORNER.mpx,
            modifier = modifier.size(TILE_SIZE.mpx),
            focusStyle = StageFocus.FX,
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.size(AVATAR_SIZE.mpx), content = picture) }
        Text(
            name, style = stageText(28, 600), color = StageColors.Text, textAlign = TextAlign.Center,
            // Two lines: "Add profile" is longer than a tile in several languages.
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 16.mpx),
        )
        if (note != null) Text(note, style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The lock on the picture of a profile that asks for a PIN. Opaque, so it reads on any picture. */
@Composable
private fun LockBadge(modifier: Modifier) {
    val palette = LocalStagePalette.current
    val disc = if (palette.focused) palette.focusInk else StageColors.Raised
    Box(modifier.size(48.mpx).background(disc, CircleShape), contentAlignment = Alignment.Center) {
        OwnTVIcon(OwnTVIcon.LOCK, if (palette.focused) palette.focusFill else StageColors.Text, Modifier.size(26.mpx))
    }
}

private const val FOCUS_FRAMES = 60
private const val TILE_SIZE = 236
private const val TILE_CORNER = 28
private const val AVATAR_SIZE = 180
