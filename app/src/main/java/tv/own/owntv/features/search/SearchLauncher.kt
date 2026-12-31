package tv.own.owntv.features.search

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.size
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.core.content.SearchIntent
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.StageRow
import tv.own.owntv.ui.stage.StageTool
import tv.own.owntv.ui.stage.inTurns
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageText

@Composable
internal fun SearchIntent.displayLabel(): String = stringResource(
    when (this) {
        SearchIntent.CONTINUE -> R.string.search_continue
        SearchIntent.UNWATCHED -> R.string.search_unwatched
        SearchIntent.CHANNELS -> R.string.search_channels
    },
)

/** The page before anything is typed: the three lists to jump to, and the recent searches with Clear under them. */
@Composable
internal fun SearchLauncher(
    firstFocus: FocusRequester,
    recent: List<String>,
    onIntent: (SearchIntent) -> Unit,
    onRecent: (String) -> Unit,
    onClearRecent: () -> Unit,
    modifier: Modifier = Modifier,
    /** The searches come in the frames after the buttons. */
    inTurns: Boolean = false,
) {
    val list = rememberLazyListState()
    LazyColumn(
        state = list,
        modifier = modifier.focusGroup().inTurns(list, first = 120.mpx, step = 64.mpx, enabled = inTurns && recent.isNotEmpty()),
        verticalArrangement = Arrangement.spacedBy(4.mpx),
    ) {
        item {
            SearchHeading(stringResource(R.string.search_jump_to), null, Modifier.padding(bottom = 14.mpx))
            Row(Modifier.padding(start = 12.mpx), horizontalArrangement = Arrangement.spacedBy(14.mpx)) {
                SearchIntent.entries.forEach { i ->
                    StageTool(
                        text = null, value = i.displayLabel(), boxed = true, onClick = { onIntent(i) },
                        icon = when (i) {
                            SearchIntent.CONTINUE -> OwnTVIcon.PLAY
                            SearchIntent.UNWATCHED -> OwnTVIcon.SPARKLE
                            SearchIntent.CHANNELS -> OwnTVIcon.LIVE_TV
                        },
                        modifier = if (i == SearchIntent.entries.first()) Modifier.focusRequester(firstFocus) else Modifier,
                    )
                }
            }
        }
        if (recent.isNotEmpty()) {
            item { SearchHeading(stringResource(R.string.search_recent), null, Modifier.padding(top = 40.mpx, bottom = 8.mpx)) }
            items(recent) { term ->
                StageRow(
                    onClick = { onRecent(term) }, height = 60.mpx, horizontalPadding = 12.mpx, gap = 18.mpx,
                    modifier = Modifier.widthIn(max = SearchFit.ROW_WIDTH.mpx).fillMaxWidth(),
                ) {
                    OwnTVIcon(OwnTVIcon.HISTORY, StageColors.Muted, Modifier.size(30.mpx))
                    Text(term, style = stageText(28, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
            }
            item {
                StageTool(
                    text = stringResource(R.string.search_clear_recent), icon = OwnTVIcon.TRASH, onClick = onClearRecent,
                    modifier = Modifier.padding(top = 10.mpx),
                )
            }
        }
    }
}

/** What Search does, beside the empty page. */
@Composable
internal fun SearchAbout(modifier: Modifier = Modifier) {
    Column(modifier.background(StageColors.Panel, RoundedCornerShape(16.mpx)).padding(horizontal = 28.mpx, vertical = 26.mpx)) {
        Text(stringResource(R.string.search_card_title), style = stageText(30, 700), color = StageColors.Text)
        Text(stringResource(R.string.search_card_body), style = stageText(24, 400).copy(lineHeight = 34.mpxSp), color = StageColors.Body, modifier = Modifier.padding(top = 14.mpx))
    }
}

/** No results: what was looked for, and where Search looks. */
@Composable
internal fun NothingFound(title: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(title, style = stageText(34, 700), color = StageColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            stringResource(R.string.search_nothing_found_body), style = stageText(26, 400).copy(lineHeight = 38.mpxSp),
            color = StageColors.Body, modifier = Modifier.padding(top = 14.mpx),
        )
    }
}
