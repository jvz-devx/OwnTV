package tv.own.owntv.features.settings

import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import tv.own.owntv.features.profiles.ProfilePicture
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ProfileEntity
import tv.own.owntv.features.profiles.ProfileEditorDialog
import tv.own.owntv.features.profiles.ProfileGateSessionViewModel
import tv.own.owntv.features.profiles.ProfilesViewModel
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.longPressMenuGuard
import tv.own.owntv.ui.stage.StageTag
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx

private const val ADD_ROW = -1L

/** How many profiles Settings › Profile lists, for the page's count. */
@Composable
internal fun profileCount(): Int {
    val vm: ProfilesViewModel = koinViewModel()
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    return profiles.size
}

/**
 * Settings › Profile: the profiles themselves, then Add a profile. OK edits a profile (the profile
 * editor), a held OK offers to delete it while more than one exists. The panel explains
 * profiles as a whole.
 */
@Composable
internal fun ProfileSettingsRows() {
    val vm: ProfilesViewModel = koinViewModel()
    val gateSession: ProfileGateSessionViewModel = koinViewModel()
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val activeProfileId by vm.activeProfileId.collectAsStateWithLifecycle()
    val defaultProfileName = stringResource(R.string.profiles_default_name)
    var editing by remember { mutableStateOf<ProfileEntity?>(null) }
    var creating by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<ProfileEntity?>(null) }
    // Editing or deleting a protected profile from another one asks one of its PINs first:
    // the profile and what opens once it is right.
    var pinFirst by remember { mutableStateOf<Pair<ProfileEntity, () -> Unit>?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val guarded: (ProfileEntity, () -> Unit) -> Unit = { p, open ->
        scope.launch { if (vm.changeNeedsPin(p, activeProfileId)) pinFirst = p to open else open() }
    }
    // A closing editor or confirmation hands focus back to the row it came from (Add a profile, or the
    // profile — its neighbour when it was deleted).
    val rowFocus = remember { HashMap<Long, FocusRequester>() }
    val addFocus = remember { FocusRequester() }
    var returnTo by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(editing, creating, confirmDelete, pinFirst, profiles) {
        if (editing != null || creating || confirmDelete != null || pinFirst != null) return@LaunchedEffect
        val id = returnTo ?: return@LaunchedEffect
        withFrameNanos { }
        val target = rowFocus[id].takeIf { profiles.any { it.id == id } } ?: profiles.lastOrNull()?.let { rowFocus[it.id] } ?: addFocus
        if (id == ADD_ROW) runCatching { addFocus.requestFocus() } else runCatching { target.requestFocus() }
        returnTo = null
    }

    val help = SettingHelp(
        title = stringResource(R.string.profiles_title),
        text = stringResource(R.string.settings_help_profiles),
        hints = listOfNotNull(
            stringResource(R.string.common_ok) to stringResource(R.string.common_edit),
            // The only way to delete a profile, so it has to be shown; never for the last one.
            if (profiles.size > 1) stringResource(R.string.content_key_hold_ok) to stringResource(R.string.common_delete) else null,
            stringResource(R.string.common_back) to stringResource(R.string.common_nav_settings),
        ),
    )
    val sep = stringResource(R.string.content_epg_bits_separator)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = StageFrame.RowInset, vertical = 10.mpx)) {
        val gap = 18.mpx
        val columns = ((maxWidth + gap) / (280.mpx + gap)).toInt().coerceIn(1, 3)
        // Leave room for pixel rounding so the last tile stays on its row.
        val tile = Modifier.width((maxWidth - gap * (columns - 1)) / columns - 1.mpx)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(gap),
            maxItemsInEachRow = columns,
        ) {
            profiles.forEach { p ->
                key(p.id) {
                    val status = listOfNotNull(
                        if (p.isKids) stringResource(R.string.settings_profile_kids) else null,
                        stringResource(if (p.pinHash != null) R.string.settings_profile_pin_lock else R.string.settings_profile_no_lock),
                    ).joinToString(sep)
                    ProfileTile(
                        name = p.name,
                        detail = status,
                        active = p.id == activeProfileId,
                        focus = rowFocus.getOrPut(p.id) { FocusRequester() },
                        help = help,
                        modifier = tile,
                        onClick = { returnTo = p.id; guarded(p) { editing = p } },
                        onLongClick = if (profiles.size > 1) ({ returnTo = p.id; guarded(p) { confirmDelete = p } }) else null,
                    ) { ProfilePicture(p.avatarId, p.avatarPath.orEmpty(), p.name, 94) }
                }
            }
            ProfileTile(
                name = stringResource(R.string.settings_profile_add),
                detail = stringResource(R.string.settings_profile_add_line),
                active = false,
                focus = addFocus,
                help = help.copy(hints = listOf(
                    stringResource(R.string.common_ok) to stringResource(R.string.settings_profile_add),
                    stringResource(R.string.common_back) to stringResource(R.string.common_nav_settings),
                )),
                modifier = tile,
                onClick = { returnTo = ADD_ROW; creating = true },
            ) { OwnTVIcon(OwnTVIcon.ADD, StageColors.Text, Modifier.size(72.mpx)) }
        }
    }

    if (creating) {
        ProfileEditorDialog(
            initial = null,
            onConfirm = { name, avatarId, isKids, pin, picture -> vm.create(name, avatarId, isKids, pin, defaultProfileName, picture); creating = false },
            onDismiss = { creating = false },
            // Names must stay unique (backup restore matches profiles by name).
            takenNames = profiles.map { it.name.trim().lowercase() }.toSet(),
        )
    }
    editing?.let { p ->
        ProfileEditorDialog(
            initial = p,
            onConfirm = { name, avatarId, isKids, pin, _ -> vm.edit(p, name, avatarId, isKids, pin); editing = null },
            onDismiss = { editing = null },
            takenNames = profiles.filter { it.id != p.id }.map { it.name.trim().lowercase() }.toSet(),
            // From the live list, not [p]: [p] is the row as it was when the dialog opened, and a
            // picture chosen here applies at once.
            customPath = profiles.firstOrNull { it.id == p.id }?.avatarPath.orEmpty(),
            onPickPicture = { file -> vm.setPicture(p.id, file) },
            onClearPicture = { vm.clearPicture(p.id) },
        )
    }
    pinFirst?.let { (p, open) ->
        tv.own.owntv.features.profiles.ProtectedProfilePinDialog(
            profileName = p.name,
            body = stringResource(R.string.profiles_protected_edit),
            verify = { pin -> vm.verifyProtected(p, pin) },
            onUnlocked = { pinFirst = null; open() },
            onDismiss = { pinFirst = null },
        )
    }
    confirmDelete?.let { p ->
        ConfirmDialog(
            title = stringResource(R.string.profiles_delete_title, p.name),
            message = stringResource(R.string.profiles_delete_message),
            onConfirm = {
                // Only an active-profile deletion changes the identity this Activity authenticated.
                gateSession.invalidateIfDeletingActiveProfile(p.id, activeProfileId)
                // The database can emit the removal after the dialog has already closed.
                val index = profiles.indexOfFirst { it.id == p.id }
                returnTo = (profiles.getOrNull(index + 1) ?: profiles.getOrNull(index - 1))?.id ?: ADD_ROW
                vm.delete(p)
                confirmDelete = null
            },
            onDismiss = { confirmDelete = null },
            // Opened by a held OK: without the guard its repeats press Cancel, so the confirmation
            // closed the moment it appeared and a profile could never be deleted.
            modifier = Modifier.longPressMenuGuard(),
        )
    }
}

@Composable
private fun ProfileTile(
    name: String,
    detail: String,
    active: Boolean,
    focus: FocusRequester,
    help: SettingHelp,
    modifier: Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    picture: @Composable () -> Unit,
) {
    val panel = LocalSettingsPanel.current
    val accent = stageAccent.accent
    var longAt by remember { mutableLongStateOf(0L) }
    StageSurface(
        modifier = modifier.height(280.mpx).focusRequester(focus),
        radius = StageRadii.Row,
        idle = Modifier.background(if (active) accent.copy(alpha = 0.14f) else StageColors.Raised, RoundedCornerShape(StageRadii.Row)),
        contentAlignment = Alignment.Center,
        onClick = {
            // A held OK must not also open the editor on release.
            if (android.os.SystemClock.uptimeMillis() - longAt > 800) {
                panel?.opener = focus
                onClick()
            }
        },
        onLongClick = onLongClick?.let { delete -> { longAt = android.os.SystemClock.uptimeMillis(); delete() } },
    ) { focused ->
        if (focused && panel != null) SideEffect { panel.show(help, detail, focus) }
        if (active) {
            Box(Modifier.align(Alignment.TopCenter).padding(top = 10.mpx)) {
                StageTag(stringResource(R.string.settings_profile_in_use), tint = if (focused) StageColors.Text else accent)
            }
        }
        Column(
            Modifier.padding(start = 12.mpx, end = 12.mpx, top = 32.mpx),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.mpx),
        ) {
            picture()
            Text(name, style = stageText(28, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = stageText(20, 500), color = StageColors.Muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
