package tv.own.owntv.player

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.features.live.LivePlate
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.StageButton
import tv.own.owntv.ui.stage.pageMotionMs
import tv.own.owntv.ui.stage.stageGlass
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.animationsOn
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/**
 * The cards the player lays over the picture on their own: the channel after a zap, the number being typed,
 * the next episode and the skip button. All of them are the same solid, outlined panel.
 */
@Composable
private fun HudCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.stageGlass(StageRadii.Menu, overContent = true).padding(horizontal = 28.mpx, vertical = 24.mpx), content = content)
}

/** The channel after a zap or a typed number: its logo beside its name and number. */
@Composable
internal fun ChannelOsdCard(
    title: String?,
    subtitle: String?,
    logoUrl: String?,
    modifier: Modifier = Modifier,
    zapStep: Int = 0,
    /** What is on now and next, under the name; null (or a channel with no guide) keeps the name alone. */
    guide: (@Composable () -> Unit)? = null,
) {
    val ms = pageMotionMs(240)
    val entry = remember(title, subtitle, logoUrl, zapStep, ms) {
        Animatable(if (zapStep == 0 || ms == 0) 1f else 0f)
    }
    LaunchedEffect(entry) {
        if (entry.value < 1f) entry.animateTo(1f, tween(ms))
    }
    HudCard(modifier.widthIn(max = 760.mpx)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.mpx)) {
            Box(Modifier.graphicsLayer {
                val t = entry.value
                scaleX = 1f + (1f - t) * (0.54f * t - 0.16f)
                scaleY = scaleX
            }) {
                LivePlate(logoUrl, 128.mpx, 86.mpx, name = title)
            }
            // The new channel arrives before its guide rows. Hold only the previous dimensions
            // during that gap, never the old programme text. The logo stays centred in the row.
            val guideSize = if (guide == null || ms == 0) Modifier else Modifier.animateContentSize(
                animationSpec = tween(durationMillis = ms * 2 / 3, delayMillis = ms / 2),
            )
            Column(guideSize) {
                Text(title.orEmpty(), style = stageText(34, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                subtitle?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it, modifier = Modifier.graphicsLayer {
                            translationY = zapStep * (1f - entry.value) * size.height * 0.55f
                            alpha = 0.4f + 0.6f * entry.value
                        },
                        style = stageText(24, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                guide?.invoke()
            }
        }
    }
}

/** The same card from the player's own metadata, which changes the instant a zap changes the channel. */
@Composable
internal fun ChannelCard(player: PlaybackEngine, modifier: Modifier = Modifier, guide: (@Composable () -> Unit)? = null) {
    val meta by player.currentMeta.collectAsStateWithLifecycle()
    ChannelOsdCard(title = meta.shownTitle(isChannel = true), subtitle = meta.localizedSubtitle(), logoUrl = meta.logoUrl, modifier = modifier, guide = guide)
}

/**
 * The channel number while it is typed, in the card the channel itself then takes. The caret blinks while more
 * digits are welcome, and the line along the bottom runs out with the time left to type them. [error] turns it
 * into the failure for the same number.
 */
@Composable
internal fun ChannelNumberCard(digits: String, modifier: Modifier = Modifier, error: String? = null) {
    // Animations off: a steady caret, with no infinite transition started (never a 0 ms one).
    val caretAlpha = if (!animationsOn) 1f else {
        val caret = rememberInfiniteTransition(label = "tuneCaret")
        val blink by caret.animateFloat(
            initialValue = 1f, targetValue = 0f,
            animationSpec = infiniteRepeatable(tween(600, easing = LinearEasing), RepeatMode.Reverse),
            label = "tuneCaretAlpha",
        )
        blink
    }
    val countdown = remember { Animatable(0f) }
    LaunchedEffect(digits, error) {
        if (error != null) { countdown.snapTo(0f); return@LaunchedEffect }
        countdown.snapTo(1f)
        countdown.animateTo(0f, tween(DIRECT_TUNE_TIMEOUT_MS.toInt(), easing = LinearEasing))
    }
    val left = StageColors.Text
    HudCard(
        // Painted and not laid out: a real bar would stretch the card to its widest.
        modifier.widthIn(min = 280.mpx, max = 620.mpx).drawWithContent {
            drawContent()
            val inset = 28.mpx.toPx()
            drawRect(left, Offset(inset, size.height - 14.mpx.toPx()), Size((size.width - inset * 2f) * countdown.value, 4.mpx.toPx()))
        },
    ) {
        Text(stringResource(R.string.player_channel_number_entry), style = stageText(24, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(digits, style = stageText(64, 700, 4.mpxSp), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (error == null) {
                Box(Modifier.padding(start = 8.mpx).width(4.mpx).height(48.mpx).background(StageColors.Text.copy(alpha = caretAlpha)))
            }
        }
        error?.let { Text(it, style = stageText(26, 600), color = StageColors.Danger, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/**
 * The next episode's countdown, with Play now and Cancel. Cancel keeps this episode from moving on by itself.
 * [seconds] is read inside, so the countdown redraws this card and not the whole player.
 */
@Composable
internal fun NextEpisodeCard(
    seconds: () -> Int,
    title: String,
    playFocus: FocusRequester,
    onPlayNow: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    /** At the start of the end credits, staying means watching them: "Watch credits" instead of Cancel. */
    atCredits: Boolean = false,
) {
    HudCard(modifier.widthIn(max = 760.mpx)) {
        Text(stringResource(R.string.player_next_episode, seconds()), style = stageText(24, 600), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(title, style = stageText(34, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(18.mpx))
        Row(horizontalArrangement = Arrangement.spacedBy(12.mpx)) {
            CardButton(stringResource(R.string.player_play_now), OwnTVIcon.PLAY, onPlayNow, Modifier.focusRequester(playFocus))
            CardButton(stringResource(if (atCredits) R.string.player_watch_credits else R.string.common_cancel), OwnTVIcon.CLOSE, onCancel)
        }
    }
}

/** A button on a card: the card is raised already, so an idle one takes the page colour to stand out on it. */
@Composable
private fun CardButton(label: String, icon: OwnTVIcon, onClick: () -> Unit, modifier: Modifier = Modifier) {
    tv.own.owntv.ui.stage.StageSurface(
        onClick = onClick, radius = StageRadii.Button, modifier = modifier.height(64.mpx),
        idle = Modifier.background(StageColors.Page, androidx.compose.foundation.shape.RoundedCornerShape(StageRadii.Button)),
        contentAlignment = Alignment.Center,
    ) { focused ->
        val ink = if (focused) stageAccent.onAccent else StageColors.Text
        Row(Modifier.padding(horizontal = 26.mpx), horizontalArrangement = Arrangement.spacedBy(12.mpx), verticalAlignment = Alignment.CenterVertically) {
            OwnTVIcon(icon, ink, Modifier.width(26.mpx).height(26.mpx))
            Text(label, style = stageText(26, 600), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The skip button: "Skip intro", "Skip credits", "Next episode". One press does what it says. */
@Composable
internal fun SkipPill(action: SkipAction, focus: FocusRequester, onSkip: () -> Unit, modifier: Modifier = Modifier) {
    StageButton(
        stringResource(
            when (action) {
                SkipAction.SKIP_INTRO -> R.string.player_skip_intro
                SkipAction.SKIP_RECAP -> R.string.player_skip_recap
                SkipAction.SKIP_CREDITS -> R.string.player_skip_credits
                SkipAction.SKIP_PREVIEW -> R.string.player_skip_preview
                SkipAction.NEXT_EPISODE -> R.string.content_action_next_episode
            },
        ),
        onClick = onSkip,
        modifier = modifier.focusRequester(focus),
        icon = OwnTVIcon.SKIP_NEXT,
        height = 72.mpx,
    )
}

/** Three seconds at the end credits when they are skipped by themselves: any key stays with them. */
@Composable
internal fun NextEpisodeNotice(title: String, modifier: Modifier = Modifier) {
    HudCard(modifier.widthIn(max = 760.mpx)) {
        Text(stringResource(R.string.content_action_next_episode), style = stageText(24, 600), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (title.isNotEmpty()) Text(title, style = stageText(34, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.mpx))
        Text(stringResource(R.string.player_keep_credits), style = stageText(24, 500), color = StageColors.Body, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** A short message over the picture, or why it is still loading. */
@Composable
internal fun HudNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = stageText(26, 500), color = StageColors.Text, maxLines = 3, overflow = TextOverflow.Ellipsis,
        modifier = modifier.widthIn(max = 1100.mpx).stageGlass(StageRadii.Button, overContent = true).padding(horizontal = 26.mpx, vertical = 14.mpx),
    )
}
