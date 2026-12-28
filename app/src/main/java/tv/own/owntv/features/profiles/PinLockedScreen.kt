package tv.own.owntv.features.profiles

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.util.Pin
import tv.own.owntv.core.categorylock.PinAttempt
import tv.own.owntv.core.categorylock.PinAttemptLimiters
import tv.own.owntv.core.categorylock.PinDoor
import tv.own.owntv.features.categorylock.pinEntryTitle
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageHeader
import tv.own.owntv.ui.theme.mpx

/**
 * Stands in for a PIN-locked screen until the PIN is entered: the screen's [title], a "PIN-locked"
 * note, and the PIN prompt over them (see [PinPrompt]); Back or Cancel calls [onDismiss]. [pin] is the
 * stored value — a salted hash, or a PIN saved before hashing — of the lock on [door].
 */
@Composable
internal fun PinLockedScreen(
    title: String,
    pin: String,
    door: PinDoor,
    onUnlock: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(start = StageFrame.Start),
    ) {
        StageHeader(title, large = true)
        Text(
            stringResource(R.string.settings_customize_pin_locked),
            style = tv.own.owntv.ui.theme.stageText(27, 400),
            color = tv.own.owntv.ui.theme.StageColors.Body,
            modifier = Modifier.padding(top = 10.mpx),
        )
    }
    PinPrompt(pin = pin, door = door, onUnlock = onUnlock, onDismiss = onDismiss)
}

/**
 * The PIN prompt on its own, for a door that stays on screen behind it. A wrong PIN keeps the prompt
 * up and says so; Back or Cancel calls [onDismiss]. Wrong entries count only against [door]'s own
 * limit, so guessing at one lock never makes another wait.
 */
@Composable
internal fun PinPrompt(pin: String, door: PinDoor, onUnlock: () -> Unit, onDismiss: () -> Unit) =
    PinPrompt(door, check = { Pin.verifyCustomize(it, pin) }, onUnlock = onUnlock, onDismiss = onDismiss)

/** The same for a PIN that [check] knows. [title] is the first thing it says; without one it asks for the PIN. */
@Composable
internal fun PinPrompt(
    door: PinDoor,
    check: (String) -> Boolean,
    onUnlock: () -> Unit,
    onDismiss: () -> Unit,
    title: String? = null,
    compact: Boolean = true,
) {
    val limiter = koinInject<PinAttemptLimiters>().of(door)
    var wrong by remember { mutableStateOf(false) }
    var waitSeconds by remember { mutableIntStateOf(limiter.waitSeconds()) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(waitSeconds > 0) {
        while (waitSeconds > 0) {
            delay(1_000)
            waitSeconds = limiter.waitSeconds()
        }
    }
    key(attempt) {
        PinDialog(
            title = title?.takeIf { !wrong && waitSeconds == 0 } ?: pinEntryTitle(wrong = wrong, waitSeconds = waitSeconds),
            onSubmit = { entered ->
                when (val result = limiter.attempt { check(entered) }) {
                    PinAttempt.Accepted -> onUnlock()
                    PinAttempt.Wrong -> { wrong = true; attempt++ }
                    is PinAttempt.Wait -> { wrong = false; waitSeconds = result.seconds; attempt++ }
                }
            },
            onDismiss = onDismiss,
            compact = compact,
        )
    }
}
