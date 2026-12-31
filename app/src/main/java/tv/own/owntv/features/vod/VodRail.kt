package tv.own.owntv.features.vod

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.util.throttleLatest
import tv.own.owntv.features.groups.ArrangedRail
import tv.own.owntv.features.live.ListRules
import tv.own.owntv.features.live.LiveRailItem

/** The groups of Movies or Series with the numbers behind them. One value: a group never shows what another profile had in it. */
data class VodRail(val items: List<LiveRailItem>, val counts: Map<LiveKey, Int>)

/** What a profile may see of its playlists. */
internal data class RailRules(val profileId: Long, val sourceIds: List<Long>, val rules: ListRules)

private class RailCounts(val profileId: Long, val sourceIds: List<Long>, val counts: Map<LiveKey, Int>)

private fun ArrangedRail.isOf(profileId: Long, sourceIds: List<Long>) = this.profileId == profileId && this.sourceIds == sourceIds

/**
 * The groups of [rail], or [noRail] until those are known, each with its number. The provider's folders are counted in
 * one go by [folders] and only again when the playlists change; the other groups one by one by [total]. After a switch
 * the numbers stay away until those of the new groups are in. [kept] says how long the last value stays without a page.
 * Nothing is counted before [isOpen]: the groups can be read ahead for little, but not the numbers of a large playlist.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun vodRail(
    scope: CoroutineScope,
    rail: Flow<ArrangedRail?>,
    noRail: List<LiveRailItem>,
    rules: Flow<RailRules?>,
    folders: (List<Long>) -> Flow<Map<LiveKey, Int>>,
    kept: SharingStarted = SharingStarted.WhileSubscribed(5_000),
    isOpen: Flow<Boolean> = flowOf(true),
    total: (LiveKey, RailRules) -> Flow<Int>,
): StateFlow<VodRail> {
    // Both are throttled, as a sync changes the tables many times a second.
    val inFolders = rail.mapNotNull { it?.sourceIds }.distinctUntilChanged()
        .flatMapLatest { ids -> folders(ids).throttleLatest().map { ids to it } }
    val inOthers = combine(rail, rules) { shown, of ->
        if (shown == null || of == null || !shown.isOf(of.profileId, of.sourceIds)) null
        else of to shown.items.map { it.key }.filter { it !is LiveKey.Folder }
    }.filterNotNull().distinctUntilChanged().flatMapLatest { (of, keys) ->
        combine(keys.map { key -> total(key, of).map { key to it } }) { of to it.toMap() }.throttleLatest()
    }
    val counts = combine(inFolders, inOthers) { (ids, folderCounts), (of, otherCounts) ->
        if (ids == of.sourceIds) RailCounts(of.profileId, ids, folderCounts + otherCounts) else null
    }
    val counted = flow { isOpen.first { it }; emitAll(counts) }.filterNotNull().flowOn(Dispatchers.Default).stateIn(scope, kept, null)

    return combine(rail, counted) { shown, numbers ->
        val counts = numbers?.takeIf { shown?.isOf(it.profileId, it.sourceIds) == true }?.counts
        VodRail(shown?.items ?: noRail, counts.orEmpty())
    }.stateIn(scope, kept, VodRail(noRail, emptyMap()))
}
