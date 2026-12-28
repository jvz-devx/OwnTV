package tv.own.owntv.features.more

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import org.koin.compose.koinInject
import tv.own.owntv.BuildConfig
import tv.own.owntv.R
import tv.own.owntv.core.i18n.SupportedLocales
import tv.own.owntv.core.update.UpdateManager
import tv.own.owntv.features.update.AppUpdater
import tv.own.owntv.features.downloads.recordingWhen
import tv.own.owntv.features.shell.components.GITHUB_REPO
import tv.own.owntv.features.shell.components.TELEGRAM_LINK
import tv.own.owntv.features.update.UpdateDialog
import tv.own.owntv.ui.components.BrandMark
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.Wordmark
import tv.own.owntv.ui.components.rememberAppliedIcon
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageTool
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageText

/** The app itself: its version, where it comes from, and the check for a newer one. */
@Composable
internal fun AboutPage(vm: MoreCountsViewModel, entry: FocusRequester) {
    val manager: AppUpdater = koinInject()
    val updateState by manager.state.collectAsStateWithLifecycle()
    val checkedAt by vm.lastUpdateCheckAt.collectAsStateWithLifecycle()
    var showUpdate by remember { mutableStateOf(false) }
    val languages = remember { SupportedLocales.all.count { it.packaged } }
    val sep = stringResource(R.string.content_epg_bits_separator)

    LibraryPageFrame(
        title = stringResource(R.string.settings_about),
        hints = listOf(
            stringResource(R.string.common_ok) to stringResource(R.string.settings_check_updates),
            stringResource(R.string.common_back) to stringResource(R.string.nav_library),
        ),
        tools = {
            StageTool(stringResource(R.string.settings_check_updates), onClick = { showUpdate = true }, icon = OwnTVIcon.REFRESH, boxed = true, modifier = Modifier.focusRequester(entry))
            // Only what a real check said: nothing before one has run.
            val status = listOfNotNull(
                when (updateState) {
                    UpdateManager.State.UpToDate -> stringResource(R.string.more_about_up_to_date)
                    is UpdateManager.State.Available -> stringResource(R.string.update_available)
                    else -> null
                },
                checkedAt?.let { stringResource(R.string.more_about_checked, recordingWhen(it)) },
            )
            if (status.isNotEmpty()) Text(status.joinToString(sep), style = stageText(24, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
    ) {
        Column(Modifier.padding(start = StageFrame.RowInset, top = 20.mpx)) {
            Row(horizontalArrangement = Arrangement.spacedBy(32.mpx), verticalAlignment = Alignment.CenterVertically) {
                BrandMark(rememberAppliedIcon(), 130.mpx)
                Column {
                    Wordmark(280.mpx)
                    Text(
                        stringResource(R.string.settings_about_version, BuildConfig.VERSION_NAME) + sep +
                            pluralStringResource(R.plurals.more_about_languages, languages, languages),
                        style = stageText(26, 500), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 14.mpx),
                    )
                }
            }
            Text(
                stringResource(R.string.more_about_description), style = stageText(26, 500).copy(lineHeight = 37.mpxSp), color = StageColors.Body,
                maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 28.mpx).widthIn(max = 1040.mpx),
            )
            Text(
                listOf(stringResource(R.string.more_about_license), GITHUB_REPO).joinToString(sep), style = stageText(24, 500), color = StageColors.Muted,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 18.mpx),
            )
            Text(
                stringResource(R.string.audio_service_credits), style = stageText(22, 500), color = StageColors.Dim,
                maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.mpx).widthIn(max = 1040.mpx),
            )
            Text(
                stringResource(R.string.settings_contributions), style = stageText(22, 500), color = StageColors.Dim,
                maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.mpx).widthIn(max = 1040.mpx),
            )
            Row(Modifier.padding(top = 30.mpx), horizontalArrangement = Arrangement.spacedBy(24.mpx), verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.drawable.telegram_qr),
                    contentDescription = stringResource(R.string.settings_telegram_qr),
                    modifier = Modifier.size(170.mpx).clip(RoundedCornerShape(StageRadii.Plate)).background(Color.White),
                )
                Column {
                    Text(stringResource(R.string.settings_join_telegram), style = stageText(28, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(TELEGRAM_LINK, style = stageText(24, 500), color = StageColors.Body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.mpx))
                    Text(stringResource(R.string.more_about_scan), style = stageText(24, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.mpx))
                }
            }
        }
    }
    if (showUpdate) UpdateDialog(onDismiss = { showUpdate = false }, checkOnOpen = true)
}
