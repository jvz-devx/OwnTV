package tv.own.owntv.features.settings.lock

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.core.settings.SettingsPinLock
import tv.own.owntv.core.settings.requiresPin
import tv.own.owntv.features.profiles.PinLockedScreen
import tv.own.owntv.features.shell.MainSection
import tv.own.owntv.ui.stage.RowsAreComing

/** Whether a visit to Settings starts without the PIN: there is none, or this is the visit it was entered for. */
internal fun SettingsPinLock.opensAtOnce(comesBack: Boolean): Boolean = comesBack || !requiresPin(unlocked = false)

/**
 * Shows [content] (Settings) only once the profile's Settings PIN has been entered, when its
 * Settings lock is on. Back from the PIN prompt calls [onDismiss] without opening Settings.
 * [comesBack]: from a page that Settings opened, so this is the same visit and the PIN was entered.
 */
@Composable
fun SettingsPinGate(onDismiss: () -> Unit, comesBack: Boolean = false, content: @Composable () -> Unit) {
    val vm = koinViewModel<SettingsPinViewModel>()
    val lock by vm.lock.collectAsState()
    // Not known yet counts as locked. The page before this one stays until it is.
    if (!lock.loaded) return RowsAreComing()
    // Decided when the visit starts, per profile: leaving Settings or switching profile locks it
    // again, and turning the lock on from inside Settings does not throw the user out.
    var unlocked by remember(lock.profileId) { mutableStateOf(lock.opensAtOnce(comesBack)) }
    val pin = lock.pin
    if (pin != null && lock.requiresPin(unlocked)) {
        PinLockedScreen(
            title = stringResource(MainSection.SETTINGS.labelRes),
            pin = pin,
            door = tv.own.owntv.core.categorylock.PinDoor.SETTINGS,
            onUnlock = { unlocked = true },
            onDismiss = onDismiss,
        )
        return
    }
    content()
}
