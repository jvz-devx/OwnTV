@file:OptIn(ExperimentalCoroutinesApi::class)

package tv.own.owntv.features.live

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.player.LiveProgramme

/** The programmes on the rewind bar, with the channel they are of. */
data class LiveTimeline(val channelId: Long, val programmes: List<LiveProgramme>)

/** The marks for [channel]: none while the timeline is still the one of the channel before it. */
fun LiveTimeline?.marksOf(channel: ChannelEntity?): List<LiveProgramme> =
    this?.takeIf { it.channelId == channel?.id }?.programmes.orEmpty()

/** The timeline of [channel], read again when [refresh] changes. A channel left within [restMs] is never read, so a held
 *  channel key reads only the one it stops on. Forgotten [keptMs] after the player closed. */
internal fun liveTimeline(
    scope: CoroutineScope,
    channel: Flow<ChannelEntity?>,
    refresh: Flow<Int>,
    restMs: Long,
    keptMs: Long = 5_000,
    read: suspend (ChannelEntity) -> List<LiveProgramme>,
): StateFlow<LiveTimeline?> =
    combine(channel, refresh) { ch, tick -> ch to tick }
        .distinctUntilChanged { a, b -> a.first?.id == b.first?.id && a.second == b.second }
        .mapLatest { (ch, _) ->
            ch?.let {
                delay(restMs)
                LiveTimeline(it.id, read(it))
            }
        }
        .stateIn(scope, SharingStarted.WhileSubscribed(keptMs, replayExpirationMillis = 0), null)
