package tv.own.owntv.features.shell.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.update.UpdateManager
import tv.own.owntv.features.update.updateFailureText
import tv.own.owntv.ui.components.OwnTVSpinner
import tv.own.owntv.ui.components.trapAllFocusExit
import tv.own.owntv.ui.stage.StageButton
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.stageGlass
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/**
 * What the update check after the start found, at the top end below the line of the clock. "Checking" and "up
 * to date" pass by themselves and never touch focus.
 *
 * A found update asks a question: What's new, or Later (Back says Later too). It holds the focus until it has
 * its answer. The card floats over the page, so once focus had left it no arrow led back to it.
 */
@Composable
internal fun UpdateCard(
    /** Nothing to ask: it went by itself. */
    onDone: () -> Unit,
    /** Later, or Back: the focus has to go back to the page. */
    onLater: () -> Unit,
    onViewChangelog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val manager: UpdateManager = koinInject()
    val state by manager.state.collectAsStateWithLifecycle()
    LaunchedEffect(state) {
        when (state) {
            UpdateManager.State.UpToDate -> { delay(2_000); manager.reset(); onDone() }
            is UpdateManager.State.Failed -> { delay(2_500); manager.reset(); onDone() }
            UpdateManager.State.Idle -> onDone()
            else -> Unit
        }
    }
    Column(
        modifier
            .padding(top = StageFrame.BodyTop, end = StageFrame.End)
            .widthIn(min = 460.mpx, max = 760.mpx)
            .stageGlass(StageRadii.Sheet, overContent = true)
            .padding(horizontal = 30.mpx, vertical = 24.mpx),
    ) {
        when (val s = state) {
            UpdateManager.State.Idle, UpdateManager.State.Checking -> Busy(stringResource(R.string.update_checking))
            is UpdateManager.State.Downloading -> Busy(stringResource(R.string.update_downloading, s.percent))
            UpdateManager.State.UpToDate -> Line(stringResource(R.string.update_latest, manager.currentVersion))
            is UpdateManager.State.Failed -> Line(updateFailureText(s.failure))
            is UpdateManager.State.Available -> Question(stringResource(R.string.update_ready, s.info.version, manager.currentVersion), onLater, onViewChangelog)
        }
    }
}

@Composable
private fun Question(line: String, onLater: () -> Unit, onViewChangelog: () -> Unit) {
    val first = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    BackHandler { onLater() }
    // Asked again until it has it: a screen that is still loading can take focus back a moment later.
    LaunchedEffect(focused) { while (!focused) { runCatching { first.requestFocus() }; delay(300) } }
    Text(stringResource(R.string.update_available), style = stageText(30, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Line(line, Modifier.padding(top = 6.mpx, bottom = 20.mpx))
    Row(
        Modifier.onFocusChanged { focused = it.hasFocus }.trapAllFocusExit().focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(12.mpx),
    ) {
        StageButton(stringResource(R.string.update_whats_new), onClick = onViewChangelog, tinted = true, modifier = Modifier.focusRequester(first))
        StageButton(stringResource(R.string.update_later), onClick = onLater)
    }
}

@Composable
private fun Busy(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.mpx), verticalAlignment = Alignment.CenterVertically) {
        OwnTVSpinner(sizeDp = 18)
        Line(text)
    }
}

@Composable
private fun Line(text: String, modifier: Modifier = Modifier) {
    Text(text, style = stageText(24, 500), color = StageColors.Muted, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = modifier)
}
