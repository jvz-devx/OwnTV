package tv.own.owntv.features.groups

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.R
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.OwnTVPopup
import tv.own.owntv.ui.components.formatCount
import tv.own.owntv.ui.components.longPressMenuGuard
import tv.own.owntv.ui.components.trapAllFocusExit
import tv.own.owntv.ui.stage.StageButton
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.stageBackground
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** Asks once per profile, over whatever screen is open, as soon as the playlist's groups are in. */
@Composable
internal fun GroupLanguagesQuestion(enabled: Boolean, onClosed: () -> Unit) {
    val vm: GroupLanguagesViewModel = koinViewModel()
    val ask by vm.ask.collectAsStateWithLifecycle()
    // Held open once shown: the answer itself makes [ask] false, and that must not close it half way.
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(ask, enabled) { if (ask && enabled) open = true }
    if (open) GroupLanguagesPage(onDismiss = { open = false; onClosed() })
}

/**
 * "Which languages do you watch?": the languages found in the playlist's own group names, most groups first.
 * OK picks one or takes it out; the order of picking is the order in the group lists. Back and Done both
 * keep what is picked, also when that is nothing: then the lists stay in the provider's order.
 */
@Composable
internal fun GroupLanguagesPage(onDismiss: () -> Unit) {
    val vm: GroupLanguagesViewModel = koinViewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val locale = androidx.compose.ui.text.intl.Locale.current.platformLocale
    // Unanswered, the language the app is in is picked already when the playlist has it: one press to confirm.
    var picked by rememberSaveable(state.profileId) {
        mutableStateOf(if (state.answered) state.chosen else listOf(locale.language).filter { code -> state.found.any { it.first == code } })
    }
    val close = { vm.save(state.profileId, picked); onDismiss() }
    val done = remember { FocusRequester() }
    val list = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { (if (state.answered || picked.isEmpty()) list else done).requestFocus() } }
    BackHandler { close() }
    OwnTVPopup(onDismissRequest = close, stageLayout = true) {
        Row(
            Modifier.fillMaxSize().stageBackground(stageAccent.accent).longPressMenuGuard().trapAllFocusExit()
                .padding(start = 120.mpx, end = 120.mpx),
            horizontalArrangement = Arrangement.spacedBy(96.mpx),
        ) {
            Column(Modifier.weight(1f).fillMaxHeight().padding(vertical = 120.mpx), verticalArrangement = Arrangement.Center) {
                Text(stringResource(R.string.groups_languages_title), style = stageText(52, 800), color = StageColors.Text)
                Text(
                    stringResource(R.string.groups_languages_body), style = stageText(26, 500), color = StageColors.Muted,
                    modifier = Modifier.padding(top = 20.mpx),
                )
                Text(
                    if (picked.isEmpty()) stringResource(R.string.groups_languages_none)
                    else stringResource(R.string.groups_languages_order, picked.joinToString(" › ") { GroupLanguage.label(it, locale) }),
                    style = stageText(28, 700), color = if (picked.isEmpty()) StageColors.Muted else stageAccent.accent,
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 44.mpx, bottom = 36.mpx),
                )
                StageButton(stringResource(R.string.common_done), onClick = close, height = 72.mpx, textSize = 26, modifier = Modifier.focusRequester(done))
            }
            LazyColumn(
                Modifier.width(760.mpx).fillMaxHeight().focusRequester(list).focusGroup(),
                contentPadding = PaddingValues(horizontal = 6.mpx, vertical = 120.mpx),
                verticalArrangement = Arrangement.spacedBy(6.mpx),
            ) {
                itemsIndexed(state.found, key = { _, it -> it.first }) { _, (code, groups) ->
                    LanguageRow(
                        name = GroupLanguage.label(code, locale),
                        groups = groups,
                        place = picked.indexOf(code).takeIf { it >= 0 }?.plus(1),
                        onClick = { picked = if (code in picked) picked - code else picked + code },
                    )
                }
            }
        }
    }
}

@Composable
private fun LanguageRow(name: String, groups: Int, place: Int?, onClick: () -> Unit) {
    val a = stageAccent
    StageSurface(onClick = onClick, radius = 18.mpx, modifier = Modifier.fillMaxWidth().height(80.mpx)) { focused ->
        val on = if (focused) a.onAccent else null
        Row(
            Modifier.fillMaxSize().padding(horizontal = 26.mpx),
            horizontalArrangement = Arrangement.spacedBy(22.mpx),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                place?.let { formatCount(it) }.orEmpty(), style = stageText(26, 800), color = on ?: a.accent,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(34.mpx),
            )
            Text(name, style = stageText(30, 700), color = on ?: StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(pluralStringResource(R.plurals.groups_count, groups, formatCount(groups)), style = stageText(22, 500), color = on ?: StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (place != null) OwnTVIcon(OwnTVIcon.CHECK, on ?: a.accent, Modifier.size(28.mpx))
        }
    }
}
