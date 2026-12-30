package tv.own.owntv.features.epg

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.own.owntv.core.content.providerOrder
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.customize.seals
import tv.own.owntv.core.customize.sealsItemIn
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.nameKeyOf
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.live.hiddenCategoryApplies
import tv.own.owntv.core.settings.SettingsRepository

/**
 * The database reads [readGuideChannels] makes for one guide load. Factored behind a small
 * interface so [EpgViewModel] wires Room DAOs directly and tests can assert exact call counts
 * as well as parity with the old full-list path.
 */
internal interface GuideChannelQueries {
    /** Full playlist read, used only for "All" (or with limit = 1 to distinguish EmptyGroup from MismatchedIds). */
    suspend fun allForGuide(playlistIds: List<Long>, nameKey: String, limit: Int): List<ChannelEntity>
    suspend fun allWithGuide(sourceIds: List<Long>, nameKey: String, limit: Int): List<ChannelEntity>

    /** Direct per-group reads: each returns the rows in manual order when the group supports one. */
    suspend fun folder(categoryId: Long, folderKey: String, alpha: Boolean, limit: Int): List<ChannelEntity>
    suspend fun custom(
        customId: String,
        playlistIds: List<Long>,
        folders: List<Long>,
        sort: SettingsRepository.SortMode,
        limit: Int,
    ): List<ChannelEntity>
    suspend fun favorites(playlistIds: List<Long>, limit: Int): List<ChannelEntity>
    suspend fun historyIds(): Set<Long>
    suspend fun catchup(playlistIds: List<Long>, limit: Int): List<ChannelEntity>
    suspend fun channelsByIds(ids: List<Long>): List<ChannelEntity>

    /** Guide existence and manual-match lookup helpers. */
    suspend fun epgIdsWithProgrammes(epgIds: List<String>): List<String>
    suspend fun findByRemoteIds(playlistIds: List<Long>, remoteIds: List<String>): List<ChannelEntity>
}

@JvmInline
internal value class RawChannelCount(val size: Int)

internal data class GuideGroupReadResult(
    val channels: List<ChannelEntity>,
    val rawChannels: RawChannelCount,
    /**
     * Whether ANY channel of the active playlists appears in the unfiltered guide list.
     * Already known for "All"; null for a non-All group (queried with limit 1 only if empty).
     */
    val hasAnyInGuide: Boolean?,
)

/**
 * Builds the guide's channel list for [filter], reading only that group's rows for folders,
 * custom categories, favourites, history and catch-up, and keeping the full read for "All".
 * Reuses the direct query's rows for manual/Live TV order, applies visibility and group filters
 * before sorting, and keeps manual EPG matches, renames, hidden and moved channels identical to
 * the old full-list path.
 */
internal suspend fun readGuideChannels(
    queries: GuideChannelQueries,
    playlistIds: List<Long>,
    sourceIds: List<Long>,
    filter: LiveKey?,
    folderKey: String?,
    query: String,
    showEmpty: Boolean,
    sortMode: SettingsRepository.GuideSort,
    cust: SectionCustomizations,
    hiddenCatIds: Set<Long>,
    favoriteIds: Set<Long>,
    visit: GuideVisit,
    maxChannels: Int,
    queryChunk: Int,
): GuideGroupReadResult {
    // "Catch-up first" was an order once; those channels have a page of their own now.
    val normalizedSort = if (sortMode == SettingsRepository.GuideSort.CATCHUP) SettingsRepository.GuideSort.PROVIDER else sortMode
    val alphaSort = normalizedSort == SettingsRepository.GuideSort.ALPHA
    val liveTvSort = alphaSort ||
        normalizedSort == SettingsRepository.GuideSort.PROVIDER ||
        normalizedSort == SettingsRepository.GuideSort.LIVE_TV
    val isAll = filter == null || filter == LiveKey.All
    val nameQuery = nameKeyOf(query)

    // A sealed group or a hidden provider folder cannot show any channel; skip all reads.
    if (cust.seals(filter) || (filter is LiveKey.Folder && filter.id in hiddenCatIds)) {
        return GuideGroupReadResult(channels = emptyList(), rawChannels = RawChannelCount(0), hasAnyInGuide = null)
    }

    val playlistSet = playlistIds.toHashSet()
    var liveOrder: Map<Long, Int>? = null
    var memberIds: Set<Long>? = null
    var groupTails: Set<String>? = null
    var hasAnyInGuide: Boolean? = null

    val rawChannels: List<ChannelEntity> = if (isAll) {
        val listed = if (showEmpty) queries.allForGuide(playlistIds, nameQuery, maxChannels)
        else queries.allWithGuide(sourceIds, nameQuery, maxChannels)
        hasAnyInGuide = listed.isNotEmpty()
        listed
    } else {
        val groupRows: List<ChannelEntity> = when (filter) {
            is LiveKey.Folder -> {
                val rows = queries.folder(filter.id, folderKey.orEmpty(), liveTvSort && alphaSort, maxChannels)
                    .filter { it.sourceId in playlistSet }
                if (liveTvSort && folderKey != null) liveOrder = rows.indexById()
                rows
            }
            is LiveKey.Custom -> {
                val sort = if (alphaSort) SettingsRepository.SortMode.ALPHA else SettingsRepository.SortMode.PLAYLIST
                val rows = queries.custom(filter.id, playlistIds, cust.foldersOf(filter.id), sort, maxChannels)
                memberIds = rows.mapTo(HashSet(rows.size)) { it.id }
                if (liveTvSort) liveOrder = rows.indexById()
                rows
            }
            LiveKey.Favorites -> {
                val wanted = visit.listed(favoriteIds)
                memberIds = wanted
                val favRows = queries.favorites(playlistIds, maxChannels)
                if (liveTvSort) liveOrder = visit.keepPlaces(favRows.indexById())
                // A favourite removed during this visit stays in the list until the user leaves (GuideVisit).
                val present = favRows.mapTo(HashSet(favRows.size)) { it.id }
                val removedIds = wanted.filter { it !in present }
                if (removedIds.isEmpty()) favRows
                else favRows + removedIds.chunked(queryChunk).flatMap { queries.channelsByIds(it) }.filter { it.sourceId in playlistSet }
            }
            LiveKey.History -> {
                val ids = queries.historyIds()
                memberIds = ids
                if (ids.isEmpty()) emptyList()
                else ids.chunked(queryChunk).flatMap { queries.channelsByIds(it) }.filter { it.sourceId in playlistSet }
            }
            LiveKey.Catchup -> queries.catchup(playlistIds, maxChannels)
            LiveKey.All -> emptyList()
        }
        // Only tails present in this group can survive the group filter after resolving manual matches.
        if (groupRows.size < maxChannels && cust.epgMatches.isNotEmpty()) {
            groupTails = groupRows.mapTo(HashSet(groupRows.size)) { it.remoteId ?: it.name }
        }
        withContext(Dispatchers.Default) {
            val named = if (nameQuery.isEmpty()) groupRows else groupRows.filter { nameQuery in it.nameKey }
            if (showEmpty) named else channelsWithProgrammes(named) { queries.epgIdsWithProgrammes(it) }
        }
    }

    val channels = withContext(Dispatchers.Default) {
        val hasHiddenItems = cust.hiddenItems.isNotEmpty()
        val hasRenames = cust.itemNames.isNotEmpty()
        val hasMoved = filter is LiveKey.Folder && folderKey != null && cust.movedFromOrigin.isNotEmpty()
        val checkHiddenCat = hiddenCategoryApplies(filter) && hiddenCatIds.isNotEmpty()
        val hasSealedCats = cust.sealedCategoryIds.isNotEmpty()
        val needKey = hasHiddenItems || hasMoved || hasRenames

        fun inGroup(ch: ChannelEntity): Boolean = when (filter) {
            null, LiveKey.All -> true
            LiveKey.Catchup -> ch.catchup
            is LiveKey.Folder -> ch.categoryId == filter.id
            else -> ch.id in memberIds.orEmpty()
        }

        fun passes(ch: ChannelEntity, precomputedKey: String?): Boolean {
            if (!inGroup(ch)) return false
            if (hasSealedCats && cust.sealsItemIn(ch.categoryId)) return false
            if (checkHiddenCat && ch.categoryId != null && ch.categoryId in hiddenCatIds) return false
            if (!hasHiddenItems && !hasMoved) return true
            val key = precomputedKey ?: CustomizeKeys.channel(ch)
            if (hasHiddenItems && key in cust.hiddenItems) return false
            if (hasMoved && cust.movedFromOrigin[key] == folderKey) return false
            return true
        }

        // Filter to visible group members and apply renames before sorting, building the key at most once.
        val auto = ArrayList<ChannelEntity>(rawChannels.size)
        for (ch in rawChannels) {
            val key = if (needKey) CustomizeKeys.channel(ch) else null
            if (!passes(ch, key)) continue
            val renamed = if (hasRenames) cust.itemNames[key!!]?.let { ch.copy(name = it) } ?: ch else ch
            auto.add(renamed)
        }

        val matched = applyGuideEpgMatches(
            auto = auto,
            cust = cust,
            playlistIds = playlistIds,
            query = query,
            groupTails = groupTails,
            queryChunk = queryChunk,
            findByRemoteIds = queries::findByRemoteIds,
            passes = { ch -> passes(ch, null) },
        )

        val byAlpha = byNameIgnoringCase(if (alphaSort) matched else emptyList())
        val byProvider = providerOrder(playlistIds)
        val byLiveTv = liveOrder?.let { order ->
            compareBy<ChannelEntity> { order[it.id] ?: Int.MAX_VALUE }.then(if (alphaSort) byAlpha else byProvider)
        }
        when (normalizedSort) {
            SettingsRepository.GuideSort.ALPHA -> matched.sortedWith(byLiveTv ?: byAlpha)
            SettingsRepository.GuideSort.PROVIDER,
            SettingsRepository.GuideSort.LIVE_TV,
            SettingsRepository.GuideSort.CATCHUP,
            -> matched.sortedWith(byLiveTv ?: byProvider)
            SettingsRepository.GuideSort.FAVORITES ->
                matched.sortedWith(compareByDescending<ChannelEntity> { it.id in visit.favourites }.then(byProvider))
        }
    }

    return GuideGroupReadResult(channels = channels, rawChannels = RawChannelCount(rawChannels.size), hasAnyInGuide = hasAnyInGuide)
}

/**
 * Applies per-channel manual EPG overrides to [auto] and pulls in manually matched channels that
 * did not auto-appear. Skips keys already present in [auto] and (for non-All groups) keys whose
 * tail does not occur in that group, so a group load never resolves matches belonging to other groups.
 */
internal suspend fun applyGuideEpgMatches(
    auto: List<ChannelEntity>,
    cust: SectionCustomizations,
    playlistIds: List<Long>,
    query: String,
    groupTails: Set<String>?,
    queryChunk: Int,
    findByRemoteIds: suspend (List<Long>, List<String>) -> List<ChannelEntity>,
    passes: (ChannelEntity) -> Boolean,
): List<ChannelEntity> {
    val matches = cust.epgMatches
    if (matches.isEmpty()) return auto
    val resolver = cust.epgMatchResolver
    val seenKeys = HashSet<String>(auto.size * 2)
    val seenIds = HashSet<Long>(auto.size * 2)
    val overridden = ArrayList<ChannelEntity>(auto.size)
    for (ch in auto) {
        seenKeys.add(CustomizeKeys.channel(ch))
        seenIds.add(ch.id)
        val matched = resolver.epgIdFor(ch)?.let { ch.copy(epgChannelId = it) } ?: ch
        overridden.add(matched)
    }
    val missingKeys = matches.keys.filter { key ->
        key !in seenKeys &&
            key !in cust.hiddenItems &&
            (groupTails == null || CustomizeKeys.tailOf(key) in groupTails)
    }
    if (missingKeys.isNotEmpty()) {
        val remoteIds = missingKeys.mapNotNull { CustomizeKeys.tailOf(it).takeIf { r -> r.isNotEmpty() } }.distinct()
        val resolved = remoteIds.chunked(queryChunk)
            .flatMap { findByRemoteIds(playlistIds, it) }
            .groupBy { it.remoteId ?: it.name }
        for (key in missingKeys) {
            val epgId = matches[key] ?: continue
            val ch = resolved[CustomizeKeys.tailOf(key)]?.singleOrNull() ?: continue
            if (!passes(ch)) continue
            val chKey = CustomizeKeys.channel(ch)
            if (ch.id in seenIds || chKey in seenKeys) continue
            val name = cust.itemNames[key] ?: ch.name
            if (query.isNotBlank() && !name.contains(query, ignoreCase = true)) continue
            seenKeys.add(chKey)
            seenIds.add(ch.id)
            overridden.add(ch.copy(epgChannelId = epgId, name = name))
        }
    }
    return overridden
}

private fun List<ChannelEntity>.indexById(): Map<Long, Int> {
    val map = HashMap<Long, Int>(size * 2)
    for (i in indices) map[this[i].id] = i
    return map
}

/** Outcome of checking whether stored guide programmes exist or changed since the last load. */
internal data class GuideDataStamp(
    val fullCount: Int?,
    val newestId: Long?,
    val hasProgrammes: Boolean,
    val changed: Boolean,
)

/**
 * Checks whether guide data changed since the last load. Uses the O(1) [newestProgrammeId] for
 * filter, sort and search loads; runs the full [countForSources] only when [needFullCount] is true
 * (first load, source change, sync/prune, or match change), because deletions do not move MAX(id).
 */
internal suspend fun checkGuideDataStamp(
    needFullCount: Boolean,
    lastStored: Int,
    lastNewestId: Long?,
    lastHasProgrammes: Boolean,
    countForSources: suspend () -> Int,
    newestProgrammeId: suspend () -> Long?,
    hasProgrammes: suspend () -> Boolean,
): GuideDataStamp = if (needFullCount) {
    val count = countForSources()
    val newest = newestProgrammeId()
    GuideDataStamp(
        fullCount = count,
        newestId = newest,
        hasProgrammes = count > 0,
        changed = count != lastStored || newest != lastNewestId,
    )
} else {
    val newest = newestProgrammeId()
    val changed = newest != lastNewestId
    val hasAny = if (changed || !lastHasProgrammes) hasProgrammes() else true
    GuideDataStamp(
        fullCount = null,
        newestId = newest,
        hasProgrammes = hasAny,
        changed = changed,
    )
}
