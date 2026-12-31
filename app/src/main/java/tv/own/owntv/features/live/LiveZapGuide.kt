@file:OptIn(ExperimentalCoroutinesApi::class)

package tv.own.owntv.features.live

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.live.EpgNowNext

/**
 * Now/next of [channel] itself: null until there is an answer for it, never that of the channel before.
 *
 * [answers] come with the id of their channel, some time after it was reached. A channel that is [atOnce] does not wait
 * for that: what is [stored] for it is shown first. For every other one nothing is read here and nothing is told
 * earlier, so walking through a list costs no more than the [answers] do.
 */
internal fun zapGuideOf(
    answers: Flow<Pair<Long?, EpgNowNext?>>,
    channel: Flow<ChannelEntity?>,
    atOnce: (ChannelEntity) -> Boolean,
    stored: suspend (ChannelEntity) -> EpgNowNext?,
): Flow<EpgNowNext?> {
    val early: Flow<Pair<Long, EpgNowNext?>?> = channel
        .mapLatest { ch -> if (ch != null && atOnce(ch)) ch.id to stored(ch) else null }
        .onStart { emit(null) }
        .distinctUntilChanged()
    return combine(answers, early, channel) { answer, first, ch ->
        when {
            ch == null -> null
            answer.first == ch.id -> answer.second
            first != null && first.first == ch.id -> first.second
            else -> null
        }
    }
}

/** Whether a CH+/- press at [nowMs] has none within [restMs] before it, so it is no step of a held key. */
internal fun isFirstZap(lastPressMs: Long?, nowMs: Long, restMs: Long): Boolean =
    lastPressMs == null || nowMs - lastPressMs !in 0 until restMs
