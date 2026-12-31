package tv.own.owntv.features.epg

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.content.providerOrder
import tv.own.owntv.core.customize.CustomCategory
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.nameKeyOf
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.live.isChannelVisible
import tv.own.owntv.core.settings.SettingsRepository

class GuideGroupReadTest {

    private fun ch(
        id: Long,
        sourceId: Long,
        categoryId: Long?,
        name: String,
        epgId: String? = null,
        number: Int? = null,
        remoteId: String? = "r$id",
        sortOrder: Int = id.toInt(),
        catchup: Boolean = false,
    ) = ChannelEntity(
        id = id,
        sourceId = sourceId,
        categoryId = categoryId,
        name = name,
        streamUrl = "http://example.invalid/$id.ts",
        epgChannelId = epgId,
        number = number,
        remoteId = remoteId,
        sortOrder = sortOrder,
        catchup = catchup,
    )

    private class FakeGuideQueries(
        val allChannels: List<ChannelEntity>,
        val programmesBySource: Map<Long, Set<String>>,
        val activeSourceIds: Set<Long> = emptySet(),
        val folderManualOrder: Map<Long, List<Long>> = emptyMap(),
        val customExplicitIds: Map<String, List<Long>> = emptyMap(),
        val customManualOrder: Map<String, List<Long>> = emptyMap(),
        var favoriteOrder: List<Long> = emptyList(),
        val history: Set<Long> = emptySet(),
    ) : GuideChannelQueries {
        var allForGuideCalls = 0
        var allWithGuideCalls = 0
        var folderCalls = 0
        var customCalls = 0
        var favoritesCalls = 0
        var historyCalls = 0
        var catchupCalls = 0
        var channelsByIdsCalls = 0
        val findByRemoteIdRequests = mutableListOf<List<String>>()

        fun resetCounts() {
            allForGuideCalls = 0
            allWithGuideCalls = 0
            folderCalls = 0
            customCalls = 0
            favoritesCalls = 0
            historyCalls = 0
            catchupCalls = 0
            channelsByIdsCalls = 0
            findByRemoteIdRequests.clear()
        }

        // Matches SQLite's `ORDER BY number ASC, name ASC`: NULL numbers sort first.
        private fun sortLikeSqlGuide(rows: List<ChannelEntity>): List<ChannelEntity> =
            rows.sortedWith(compareBy<ChannelEntity>({ it.number }, { it.name }))

        override suspend fun allForGuide(playlistIds: List<Long>, nameKey: String, limit: Int): List<ChannelEntity> {
            allForGuideCalls++
            val set = playlistIds.toSet()
            return sortLikeSqlGuide(
                allChannels.filter { it.sourceId in set && matchesSqlLike(it.nameKey, nameKey) },
            ).take(limit)
        }

        override suspend fun allWithGuide(sourceIds: List<Long>, nameKey: String, limit: Int): List<ChannelEntity> {
            allWithGuideCalls++
            val set = sourceIds.toSet()
            val knownEpg = sourceIds.flatMapTo(HashSet()) { programmesBySource[it].orEmpty() }
            return sortLikeSqlGuide(
                allChannels.filter { ch ->
                    ch.sourceId in set &&
                        !ch.epgChannelId.isNullOrBlank() &&
                        ch.epgChannelId!!.trim().lowercase() in knownEpg &&
                        matchesSqlLike(ch.nameKey, nameKey)
                },
            ).take(limit)
        }

        override suspend fun folder(categoryId: Long, folderKey: String, alpha: Boolean, limit: Int): List<ChannelEntity> {
            folderCalls++
            val base = allChannels.filter { it.categoryId == categoryId }
            val pinned = folderManualOrder[categoryId].orEmpty().withIndex().associate { (i, id) -> id to i }
            val comparator = compareBy<ChannelEntity> { pinned[it.id] ?: Int.MAX_VALUE }
                .then(
                    if (alpha) compareBy<ChannelEntity> { it.nameKey }.thenBy { it.sortOrder }.thenBy { it.name }
                    else compareBy<ChannelEntity> { it.sortOrder }.thenBy { it.name },
                )
            return base.sortedWith(comparator).take(limit)
        }

        override suspend fun custom(
            customId: String,
            playlistIds: List<Long>,
            folders: List<Long>,
            sort: SettingsRepository.SortMode,
            limit: Int,
        ): List<ChannelEntity> {
            customCalls++
            val set = playlistIds.toSet()
            val explicit = customExplicitIds[customId].orEmpty()
            val explicitPos = explicit.withIndex().associate { (i, id) -> id to i }
            val folderSet = folders.toSet()
            val members = allChannels.filter { ch ->
                ch.sourceId in set && (ch.id in explicitPos || (ch.categoryId != null && ch.categoryId in folderSet))
            }
            val pinned = customManualOrder[customId].orEmpty().withIndex().associate { (i, id) -> id to i }
            val alpha = sort == SettingsRepository.SortMode.ALPHA
            val comparator = compareBy<ChannelEntity> { pinned[it.id] ?: Int.MAX_VALUE }
                .then(
                    if (alpha) compareBy<ChannelEntity> { it.nameKey }.thenBy { it.sortOrder }.thenBy { it.name }
                    else compareBy<ChannelEntity> { explicitPos[it.id] ?: Int.MAX_VALUE }
                        .thenBy { folders.indexOf(it.categoryId).let { idx -> if (idx < 0) Int.MAX_VALUE else idx } }
                        .thenBy { it.sortOrder }
                        .thenBy { it.name },
                )
            return members.sortedWith(comparator).take(limit)
        }

        override suspend fun customMemberIds(customId: String, folders: List<Long>): Set<Long> =
            allCustomMemberIds(customId, folders)

        fun allCustomMemberIds(customId: String, folders: List<Long>): Set<Long> {
            val out = customExplicitIds[customId].orEmpty().toHashSet()
            if (folders.isNotEmpty()) {
                val fSet = folders.toSet()
                allChannels.filterTo(mutableListOf()) { it.categoryId != null && it.categoryId in fSet }
                    .forEach { out.add(it.id) }
            }
            return out
        }

        override suspend fun favorites(playlistIds: List<Long>, limit: Int): List<ChannelEntity> {
            favoritesCalls++
            val set = playlistIds.toSet()
            val byId = allChannels.filter { it.sourceId in set }.associateBy { it.id }
            return favoriteOrder.mapNotNull(byId::get).take(limit)
        }

        override suspend fun historyIds(): Set<Long> {
            historyCalls++
            return history
        }

        override suspend fun catchup(playlistIds: List<Long>, limit: Int): List<ChannelEntity> {
            catchupCalls++
            val bySource = allChannels.filter { it.catchup }.groupBy { it.sourceId }
            return playlistIds.flatMap { sid ->
                bySource[sid].orEmpty().sortedWith(compareBy<ChannelEntity> { it.sortOrder }.thenBy { it.name })
            }.take(limit)
        }

        override suspend fun channelsByIds(ids: List<Long>): List<ChannelEntity> {
            channelsByIdsCalls++
            val set = ids.toSet()
            return allChannels.filter { it.id in set }
        }

        override suspend fun epgIdsWithProgrammes(epgIds: List<String>): List<String> {
            val known = programmesBySource.values.flatten().toHashSet()
            return epgIds.filter { it in known }
        }

        override suspend fun hasOtherSourceProgrammes(): Boolean =
            programmesBySource.any { (sid, epgs) -> sid !in activeSourceIds && epgs.isNotEmpty() }

        override suspend fun findByRemoteIds(playlistIds: List<Long>, remoteIds: List<String>): List<ChannelEntity> {
            findByRemoteIdRequests += remoteIds
            val pSet = playlistIds.toSet()
            val rSet = remoteIds.toSet()
            return allChannels.filter { it.sourceId in pSet && it.remoteId in rSet }
        }
    }

    /** Faithful copy of the pre-change full-list path in EpgViewModel.runLoad, for parity checks. */
    private suspend fun oldReadGuideChannels(
        queries: FakeGuideQueries,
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
        maxChannels: Int = 20_000,
    ): List<ChannelEntity> {
        val sortGuideMode = if (sortMode == SettingsRepository.GuideSort.CATCHUP) SettingsRepository.GuideSort.PROVIDER else sortMode
        val listed = if (showEmpty) queries.allForGuide(playlistIds, nameKeyOf(query), maxChannels)
        else queries.allWithGuide(sourceIds, nameKeyOf(query), maxChannels)
        val memberIds: Set<Long>? = when (filter) {
            is LiveKey.Custom -> if (filter.id in cust.sealedCategories) emptySet()
            else queries.allCustomMemberIds(filter.id, cust.foldersOf(filter.id))
            LiveKey.Favorites -> visit.listed(favoriteIds)
            LiveKey.History -> queries.historyIds()
            else -> null
        }
        val alphaSort = sortGuideMode == SettingsRepository.GuideSort.ALPHA
        val liveTvSort = alphaSort || sortGuideMode == SettingsRepository.GuideSort.PROVIDER || sortGuideMode == SettingsRepository.GuideSort.LIVE_TV
        val liveOrder: Map<Long, Int>? = if (!liveTvSort) null else when (filter) {
            is LiveKey.Folder -> folderKey?.let { queries.folder(filter.id, it, alphaSort, maxChannels) }
            is LiveKey.Custom -> queries.custom(
                filter.id, playlistIds, cust.foldersOf(filter.id),
                if (alphaSort) SettingsRepository.SortMode.ALPHA else SettingsRepository.SortMode.PLAYLIST, maxChannels,
            )
            LiveKey.Favorites -> queries.favorites(playlistIds, maxChannels)
            else -> null
        }?.withIndex()?.associate { (i, ch) -> ch.id to i }
            ?.let { if (filter == LiveKey.Favorites) visit.keepPlaces(it) else it }

        val shown = { ch: ChannelEntity -> isChannelVisible(ch, cust, hiddenCatIds, filter) }
        val auto = listed
            .filter(shown)
            .map { ch -> cust.itemNames[CustomizeKeys.channel(ch)]?.let { ch.copy(name = it) } ?: ch }
        val matched = oldApplyEpgMatches(auto, cust, playlistIds, query, queries, shown)
        val byAlpha = byNameIgnoringCase(if (alphaSort) matched else emptyList())
        val byProvider = providerOrder(playlistIds)
        val byLiveTv = liveOrder?.let { order ->
            compareBy<ChannelEntity> { order[it.id] ?: Int.MAX_VALUE }.then(if (alphaSort) byAlpha else byProvider)
        }
        return when (sortGuideMode) {
            SettingsRepository.GuideSort.ALPHA -> matched.sortedWith(byLiveTv ?: byAlpha)
            SettingsRepository.GuideSort.PROVIDER,
            SettingsRepository.GuideSort.LIVE_TV,
            SettingsRepository.GuideSort.CATCHUP,
            -> matched.sortedWith(byLiveTv ?: byProvider)
            SettingsRepository.GuideSort.FAVORITES ->
                matched.sortedWith(compareByDescending<ChannelEntity> { it.id in visit.favourites }.then(byProvider))
        }.let { sorted ->
            when (filter) {
                null, LiveKey.All -> sorted
                LiveKey.Catchup -> sorted.filter { it.catchup }
                is LiveKey.Folder -> sorted.filter { ch ->
                    ch.categoryId == filter.id && (folderKey == null || cust.movedFromOrigin[CustomizeKeys.channel(ch)] != folderKey)
                }
                else -> sorted.filter { it.id in memberIds.orEmpty() }
            }
        }
    }

    private suspend fun oldApplyEpgMatches(
        auto: List<ChannelEntity>,
        cust: SectionCustomizations,
        playlistIds: List<Long>,
        query: String,
        queries: FakeGuideQueries,
        shown: (ChannelEntity) -> Boolean,
    ): List<ChannelEntity> {
        val matches = cust.epgMatches
        if (matches.isEmpty()) return auto
        val resolver = cust.epgMatchResolver
        val byKey = auto.associateBy { CustomizeKeys.channel(it) }
        val overridden = auto.map { ch -> resolver.epgIdFor(ch)?.let { ch.copy(epgChannelId = it) } ?: ch }.toMutableList()
        val missingKeys = matches.keys.filter { it !in cust.hiddenItems }
        if (missingKeys.isNotEmpty()) {
            val remoteIds = missingKeys.mapNotNull { CustomizeKeys.tailOf(it).takeIf { r -> r.isNotEmpty() } }.distinct()
            val resolved = queries.findByRemoteIds(playlistIds, remoteIds).groupBy { it.remoteId ?: it.name }
            for (key in missingKeys) {
                val epgId = matches[key] ?: continue
                val ch = resolved[CustomizeKeys.tailOf(key)]?.singleOrNull() ?: continue
                if (!shown(ch)) continue
                if (CustomizeKeys.channel(ch) in byKey) continue
                val name = cust.itemNames[key] ?: ch.name
                if (query.isNotBlank() && !name.contains(query, ignoreCase = true)) continue
                overridden.add(ch.copy(epgChannelId = epgId, name = name))
            }
        }
        return overridden
    }

    private data class Fixture(
        val queries: FakeGuideQueries,
        val playlistIds: List<Long>,
        val sourceIds: List<Long>,
        val cust: SectionCustomizations,
        val hiddenCatIds: Set<Long>,
        val favoriteIds: Set<Long>,
    )

    private fun buildFixture(): Fixture {
        val folder10Key = "1:cat10"
        val channels = listOf(
            // Folder 10 (source 1): normal, overridden guide, manual-matched (no native guide) + renamed,
            // old-source manual match, no guide at all, hidden, moved-out, catch-up, ambiguous remoteId.
            ch(101, 1, 10, "Alpha One", epgId = "EPG.One", number = 1, sortOrder = 30, catchup = true),
            ch(102, 1, 10, "Beta Override", epgId = "epg.two", number = 2, sortOrder = 10),
            ch(103, 1, 10, "Gamma Plain", epgId = null, number = 3, sortOrder = 20, catchup = true),
            ch(104, 1, 10, "Delta Reimported", epgId = null, number = 4, sortOrder = 40),
            ch(105, 1, 10, "Epsilon Empty", epgId = null, number = 5, sortOrder = 50),
            ch(106, 1, 10, "Zeta Hidden", epgId = "epg.one", number = 6, sortOrder = 5),
            ch(107, 1, 10, "Eta MovedOut", epgId = "epg.one", number = 7, sortOrder = 15, catchup = true),
            ch(108, 1, 10, "Theta UnmatchedEpg", epgId = "epg.missing", number = 8, sortOrder = 25),
            ch(109, 1, 10, "Iota SharedTail", epgId = null, number = 9, remoteId = "dupTail", sortOrder = 35),
            // Folder 20 (source 2): linked into custom:mix, plus shared tail and renamed channel.
            ch(201, 2, 20, "Alpha Two", epgId = "epg.two", number = 10, sortOrder = 20, catchup = true),
            ch(202, 2, 20, "Kappa Two", epgId = null, number = 11, sortOrder = 10),
            ch(203, 2, 20, "Lambda SharedTail", epgId = null, number = 12, remoteId = "dupTail", sortOrder = 30),
            // Folder 25 (source 2): only channels without EPG (empty when showEmpty = false).
            ch(251, 2, 25, "Mu NoGuide", epgId = null, number = 13, sortOrder = 10),
            // Folder 30 (source 1): hidden provider folder (hidden in All/Folder/Catchup, shown in Custom/Fav/History).
            ch(301, 1, 30, "Nu HiddenFolder", epgId = "epg.one", number = 14, sortOrder = 10, catchup = true),
            // Folder 40 (source 1): sealed/locked folder (hidden everywhere).
            ch(401, 1, 40, "Xi SealedFolder", epgId = "epg.one", number = 15, sortOrder = 10, catchup = true),
            // Inactive playlist 3 (must never appear in any group).
            ch(901, 3, 10, "Omega OtherPlaylist", epgId = "epg.one", number = 16, sortOrder = 1, catchup = true),
        )
        val playlistIds = listOf(2L, 1L) // reversed order checks providerOrder(playlistIds)
        val epgIds = listOf(-1L)
        val sourceIds = playlistIds + epgIds
        val queries = FakeGuideQueries(
            allChannels = channels,
            programmesBySource = mapOf(
                1L to setOf("epg.one"),
                -1L to setOf("epg.two", "epg.manual"),
            ),
            activeSourceIds = sourceIds.toSet(),
            folderManualOrder = mapOf(10L to listOf(104L, 101L)),
            customExplicitIds = mapOf("custom:mix" to listOf(107L, 301L, 401L, 103L)),
            customManualOrder = mapOf("custom:mix" to listOf(301L, 201L)),
            favoriteOrder = listOf(201L, 103L, 301L, 401L, 101L),
            history = setOf(101L, 201L, 301L, 401L, 107L, 901L),
        )
        val cust = SectionCustomizations(
            hiddenCategories = setOf("1:cat30", "1:cat40", "custom:sealed"),
            hiddenItems = mapOf("1:r106" to "Zeta Hidden"),
            itemNames = mapOf(
                "1:r103" to "Renamed Gamma",
                "2:r201" to "Alpha Renamed Two",
            ),
            epgMatches = mapOf(
                "1:r102" to "epg.manual", // overrides existing auto channel
                "1:r103" to "epg.manual", // pulls in channel without native EPG + rename
                "99:r104" to "epg.manual", // re-import match under old source id
                "1:r106" to "epg.manual", // hidden channel must still stay hidden
                "1:dupTail" to "epg.manual", // ambiguous across playlists 1 and 2 -> singleOrNull skips
                "2:r202" to "epg.manual", // belongs to folder 20 / custom:mix
            ),
            customCategories = listOf(
                CustomCategory("custom:mix", "Mix", folders = setOf("2:cat20")),
                CustomCategory("custom:sealed", "Locked Mix"),
            ),
            movedFromOrigin = mapOf("1:r107" to folder10Key),
            lockedCategories = setOf("1:cat40", "custom:sealed"),
            sealedCategories = setOf("1:cat40", "custom:sealed"),
            sealedCategoryIds = setOf(40L),
            linkedFolderIds = mapOf("custom:mix" to listOf(20L)),
        )
        return Fixture(
            queries = queries,
            playlistIds = playlistIds,
            sourceIds = sourceIds,
            cust = cust,
            hiddenCatIds = setOf(30L, 40L),
            favoriteIds = setOf(201L, 103L, 301L, 401L, 101L),
        )
    }

    private fun ChannelEntity.signature() = Triple(id, name, epgChannelId)

    @Test
    fun `old and new paths return identical channel ids, order, names and guide ids for every group and sort`() = runBlocking {
        val fx = buildFixture()
        val filters: List<Pair<LiveKey?, String?>> = listOf(
            null to null,
            LiveKey.All to null,
            LiveKey.Folder(10L) to "1:cat10",
            LiveKey.Folder(10L) to null,
            LiveKey.Folder(20L) to "2:cat20",
            LiveKey.Folder(25L) to "2:cat25",
            LiveKey.Folder(30L) to "1:cat30",
            LiveKey.Folder(40L) to "1:cat40",
            LiveKey.Custom("custom:mix") to null,
            LiveKey.Custom("custom:sealed") to null,
            LiveKey.Favorites to null,
            LiveKey.History to null,
            LiveKey.Catchup to null,
        )
        val queries = listOf("", "alpha", "renamed")

        for ((filter, folderKey) in filters) {
            for (sort in SettingsRepository.GuideSort.entries) {
                for (showEmpty in listOf(false, true)) {
                    for (q in queries) {
                        val oldVisit = GuideVisit("case", fx.favoriteIds)
                        val newVisit = GuideVisit("case", fx.favoriteIds)
                        val oldList = oldReadGuideChannels(
                            queries = fx.queries,
                            playlistIds = fx.playlistIds,
                            sourceIds = fx.sourceIds,
                            filter = filter,
                            folderKey = folderKey,
                            query = q,
                            showEmpty = showEmpty,
                            sortMode = sort,
                            cust = fx.cust,
                            hiddenCatIds = fx.hiddenCatIds,
                            favoriteIds = fx.favoriteIds,
                            visit = oldVisit,
                        )
                        val newRes = readGuideChannels(
                            queries = fx.queries,
                            playlistIds = fx.playlistIds,
                            sourceIds = fx.sourceIds,
                            filter = filter,
                            folderKey = folderKey,
                            query = q,
                            showEmpty = showEmpty,
                            sortMode = sort,
                            cust = fx.cust,
                            hiddenCatIds = fx.hiddenCatIds,
                            favoriteIds = fx.favoriteIds,
                            visit = newVisit,
                            maxChannels = 20_000,
                            queryChunk = 500,
                        )
                        assertEquals(
                            "Mismatch for filter=$filter folderKey=$folderKey sort=$sort showEmpty=$showEmpty q='$q'",
                            oldList.map { it.signature() },
                            newRes.channels.map { it.signature() },
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `a removed favourite stays in its place on the direct path too`() = runBlocking {
        val fx = buildFixture()
        val oldVisit = GuideVisit("fav", fx.favoriteIds)
        val newVisit = GuideVisit("fav", fx.favoriteIds)

        // Initial load populates GuideVisit places.
        oldReadGuideChannels(
            fx.queries, fx.playlistIds, fx.sourceIds, LiveKey.Favorites, null, "", false,
            SettingsRepository.GuideSort.PROVIDER, fx.cust, fx.hiddenCatIds, fx.favoriteIds, oldVisit,
        )
        readGuideChannels(
            fx.queries, fx.playlistIds, fx.sourceIds, LiveKey.Favorites, null, "", false,
            SettingsRepository.GuideSort.PROVIDER, fx.cust, fx.hiddenCatIds, fx.favoriteIds, newVisit, 20_000, 500,
        )

        // User unfavourites channel 103 (which is also manually matched) while still on the Favorites list.
        val afterUnfav = fx.favoriteIds - 103L
        fx.queries.favoriteOrder = fx.queries.favoriteOrder - 103L

        val oldAfter = oldReadGuideChannels(
            fx.queries, fx.playlistIds, fx.sourceIds, LiveKey.Favorites, null, "", false,
            SettingsRepository.GuideSort.PROVIDER, fx.cust, fx.hiddenCatIds, afterUnfav, oldVisit,
        )
        val newAfter = readGuideChannels(
            fx.queries, fx.playlistIds, fx.sourceIds, LiveKey.Favorites, null, "", false,
            SettingsRepository.GuideSort.PROVIDER, fx.cust, fx.hiddenCatIds, afterUnfav, newVisit, 20_000, 500,
        )

        assertEquals(oldAfter.map { it.signature() }, newAfter.channels.map { it.signature() })
        assertTrue(103L in newAfter.channels.map { it.id })
    }

    @Test
    fun `non-All groups skip the full guide query, reuse one read for order, and narrow match lookups`() = runBlocking {
        val fx = buildFixture()

        suspend fun runDirect(filter: LiveKey, folderKey: String? = null, sort: SettingsRepository.GuideSort = SettingsRepository.GuideSort.PROVIDER) {
            fx.queries.resetCounts()
            readGuideChannels(
                queries = fx.queries,
                playlistIds = fx.playlistIds,
                sourceIds = fx.sourceIds,
                filter = filter,
                folderKey = folderKey,
                query = "",
                showEmpty = false,
                sortMode = sort,
                cust = fx.cust,
                hiddenCatIds = fx.hiddenCatIds,
                favoriteIds = fx.favoriteIds,
                visit = GuideVisit("perf", fx.favoriteIds),
                maxChannels = 20_000,
                queryChunk = 500,
            )
        }

        // Folder: 0 full reads, 1 folder read (reused for order), and folder 20's manual match ("r202") is NOT queried.
        runDirect(LiveKey.Folder(10L), "1:cat10", SettingsRepository.GuideSort.ALPHA)
        assertEquals(0, fx.queries.allForGuideCalls)
        assertEquals(0, fx.queries.allWithGuideCalls)
        assertEquals(1, fx.queries.folderCalls)
        val folderRequestedTails = fx.queries.findByRemoteIdRequests.flatten().toSet()
        assertFalse("r202" in folderRequestedTails)
        assertFalse("r102" in folderRequestedTails) // already in auto, so skipped

        // Custom: 0 full reads, 1 custom read (reused for order).
        runDirect(LiveKey.Custom("custom:mix"), sort = SettingsRepository.GuideSort.PROVIDER)
        assertEquals(0, fx.queries.allForGuideCalls)
        assertEquals(0, fx.queries.allWithGuideCalls)
        assertEquals(1, fx.queries.customCalls)

        // Favorites: 0 full reads, 1 favorites read (reused for order).
        runDirect(LiveKey.Favorites, sort = SettingsRepository.GuideSort.PROVIDER)
        assertEquals(0, fx.queries.allForGuideCalls)
        assertEquals(0, fx.queries.allWithGuideCalls)
        assertEquals(1, fx.queries.favoritesCalls)

        // History & Catchup: 0 full reads.
        runDirect(LiveKey.History)
        assertEquals(0, fx.queries.allForGuideCalls)
        assertEquals(0, fx.queries.allWithGuideCalls)
        assertEquals(1, fx.queries.historyCalls)

        runDirect(LiveKey.Catchup)
        assertEquals(0, fx.queries.allForGuideCalls)
        assertEquals(0, fx.queries.allWithGuideCalls)
        assertEquals(1, fx.queries.catchupCalls)

        // Sealed or hidden group: 0 DB queries of any kind.
        runDirect(LiveKey.Custom("custom:sealed"))
        assertEquals(0, fx.queries.allForGuideCalls + fx.queries.allWithGuideCalls + fx.queries.customCalls)
        runDirect(LiveKey.Folder(30L), "1:cat30")
        assertEquals(0, fx.queries.allForGuideCalls + fx.queries.allWithGuideCalls + fx.queries.folderCalls)
        runDirect(LiveKey.Folder(40L), "1:cat40")
        assertEquals(0, fx.queries.allForGuideCalls + fx.queries.allWithGuideCalls + fx.queries.folderCalls)
    }

    @Test
    fun `All reports hasAnyInGuide directly while empty non-All groups defer it`() = runBlocking {
        val fx = buildFixture()

        val allRes = readGuideChannels(
            fx.queries, fx.playlistIds, fx.sourceIds, LiveKey.All, null, "", false,
            SettingsRepository.GuideSort.PROVIDER, fx.cust, fx.hiddenCatIds, fx.favoriteIds,
            GuideVisit("all", fx.favoriteIds), 20_000, 500,
        )
        assertEquals(true, allRes.hasAnyInGuide)

        // Folder 25 has no channels with guide data -> channels empty, hasAnyInGuide is null so caller checks with limit 1.
        val emptyFolderRes = readGuideChannels(
            fx.queries, fx.playlistIds, fx.sourceIds, LiveKey.Folder(25L), "2:cat25", "", false,
            SettingsRepository.GuideSort.PROVIDER, fx.cust, fx.hiddenCatIds, fx.favoriteIds,
            GuideVisit("f25", fx.favoriteIds), 20_000, 500,
        )
        assertTrue(emptyFolderRes.channels.isEmpty())
        assertNull(emptyFolderRes.hasAnyInGuide)
        // Same playlists have guide channels -> EmptyGroup; an unrelated playlist without guide data -> MismatchedIds.
        assertTrue(fx.queries.allWithGuide(fx.sourceIds, "", 1).isNotEmpty())
        assertTrue(fx.queries.allWithGuide(listOf(999L), "", 1).isEmpty())
    }

    @Test
    fun `guide data stamp skips full count on filter, sort and search loads and detects syncs and prunes`() = runBlocking {
        var countCalls = 0
        var newestCalls = 0
        var hasCalls = 0
        var storedCount = 42_000
        var newestId: Long? = 900_001L
        var hasAny = true

        suspend fun check(needFull: Boolean, lastStored: Int, lastNewest: Long?, lastHas: Boolean) = checkGuideDataStamp(
            needFullCount = needFull,
            lastStored = lastStored,
            lastNewestId = lastNewest,
            lastHasProgrammes = lastHas,
            countForSources = { countCalls++; storedCount },
            newestProgrammeId = { newestCalls++; newestId },
            hasProgrammes = { hasCalls++; hasAny },
        )

        // 1. First load: runs full count + newest id.
        val first = check(needFull = true, lastStored = -1, lastNewest = null, lastHas = false)
        assertEquals(42_000, first.fullCount)
        assertEquals(900_001L, first.newestId)
        assertTrue(first.hasProgrammes)
        assertTrue(first.changed)
        assertEquals(1, countCalls)
        assertEquals(1, newestCalls)
        assertEquals(0, hasCalls)

        // 2. Filter/sort/search load with unchanged guide: only newestProgrammeId runs.
        val filterLoad = check(needFull = false, lastStored = 42_000, lastNewest = 900_001L, lastHas = true)
        assertNull(filterLoad.fullCount)
        assertEquals(900_001L, filterLoad.newestId)
        assertTrue(filterLoad.hasProgrammes)
        assertFalse(filterLoad.changed)
        assertEquals(1, countCalls)
        assertEquals(2, newestCalls)
        assertEquals(0, hasCalls)

        // 3. New programmes inserted before a filter load: newestProgrammeId moves, checks EXISTS instead of full count.
        newestId = 900_500L
        val inserted = check(needFull = false, lastStored = 42_000, lastNewest = 900_001L, lastHas = true)
        assertNull(inserted.fullCount)
        assertTrue(inserted.changed)
        assertTrue(inserted.hasProgrammes)
        assertEquals(1, countCalls)
        assertEquals(3, newestCalls)
        assertEquals(1, hasCalls)

        // 4. Prune deletes older programmes without moving MAX(id): post-sync full check detects the drop.
        storedCount = 30_000
        val pruned = check(needFull = true, lastStored = 42_000, lastNewest = 900_500L, lastHas = true)
        assertEquals(30_000, pruned.fullCount)
        assertTrue(pruned.changed)
        assertEquals(2, countCalls)
        assertEquals(4, newestCalls)
    }

    @Test
    fun `group excludes channels whose guide ID only exists under an inactive playlist`() = runBlocking {
        val activePlaylist = 1L
        val inactivePlaylist = 2L
        val channels = listOf(
            ch(1, activePlaylist, 10, "Valid Channel", epgId = "epg.active", catchup = true),
            ch(2, activePlaylist, 20, "Inactive Guide Only", epgId = "epg.only.inactive", catchup = true),
            ch(3, inactivePlaylist, 30, "Other Playlist", epgId = "epg.only.inactive", catchup = true),
        )
        val playlistIds = listOf(activePlaylist)
        val sourceIds = listOf(activePlaylist, -1L)
        val queries = FakeGuideQueries(
            allChannels = channels,
            programmesBySource = mapOf(
                activePlaylist to setOf("epg.active"),
                inactivePlaylist to setOf("epg.only.inactive"),
            ),
            activeSourceIds = sourceIds.toSet(),
            favoriteOrder = listOf(1L, 2L),
            history = setOf(1L, 2L),
        )
        val cust = SectionCustomizations()
        val favs = setOf(1L, 2L)

        for (filter in listOf(LiveKey.All, LiveKey.Folder(20L), LiveKey.Favorites, LiveKey.History, LiveKey.Catchup)) {
            val folderKey = if (filter is LiveKey.Folder) "1:cat20" else null
            val oldRes = oldReadGuideChannels(
                queries, playlistIds, sourceIds, filter, folderKey, "", false,
                SettingsRepository.GuideSort.PROVIDER, cust, emptySet(), favs, GuideVisit("old", favs),
            )
            val newRes = readGuideChannels(
                queries, playlistIds, sourceIds, filter, folderKey, "", false,
                SettingsRepository.GuideSort.PROVIDER, cust, emptySet(), favs, GuideVisit("new", favs), 20_000, 500,
            )
            assertEquals("Mismatch for $filter", oldRes.map { it.signature() }, newRes.channels.map { it.signature() })
            assertFalse("Inactive-only guide channel leaked into $filter", newRes.channels.any { it.id == 2L })
        }
        // Folder 20 has only the inactive-guide channel, so it stays empty while All has channel 1 (EmptyGroup).
        val folder20 = readGuideChannels(
            queries, playlistIds, sourceIds, LiveKey.Folder(20L), "1:cat20", "", false,
            SettingsRepository.GuideSort.PROVIDER, cust, emptySet(), favs, GuideVisit("f20", favs), 20_000, 500,
        )
        assertTrue(folder20.channels.isEmpty())
        assertEquals(true, folder20.hasAnyInGuide)
    }

    @Test
    fun `search and sparse guide still find channels past the group cap`() = runBlocking {
        val channels = listOf(
            ch(1, 1, 10, "Alpha 1", epgId = null, sortOrder = 1, catchup = true),
            ch(2, 1, 10, "Alpha 2", epgId = null, sortOrder = 2, catchup = true),
            ch(3, 1, 10, "Alpha 3", epgId = null, sortOrder = 3, catchup = true),
            ch(4, 1, 10, "Alpha 4", epgId = null, sortOrder = 4, catchup = true),
            ch(5, 1, 10, "Unique Tail", epgId = "epg.tail", sortOrder = 5, catchup = true),
        )
        val playlistIds = listOf(1L)
        val sourceIds = listOf(1L)
        val queries = FakeGuideQueries(
            allChannels = channels,
            programmesBySource = mapOf(1L to setOf("epg.tail")),
            activeSourceIds = sourceIds.toSet(),
            customExplicitIds = mapOf("custom:big" to listOf(1L, 2L, 3L, 4L, 5L)),
        )
        val cust = SectionCustomizations(customCategories = listOf(CustomCategory("custom:big", "Big")))

        for ((filter, folderKey) in listOf(
            LiveKey.Folder(10L) to "1:cat10",
            LiveKey.Custom("custom:big") to null,
            LiveKey.Catchup to null,
        )) {
            // 1. Search with showEmpty = true for channel #5 beyond maxChannels = 3.
            val searchOld = oldReadGuideChannels(
                queries, playlistIds, sourceIds, filter, folderKey, "Unique Tail", true,
                SettingsRepository.GuideSort.PROVIDER, cust, emptySet(), emptySet(), GuideVisit("s", emptySet()), maxChannels = 3,
            )
            val searchNew = readGuideChannels(
                queries, playlistIds, sourceIds, filter, folderKey, "Unique Tail", true,
                SettingsRepository.GuideSort.PROVIDER, cust, emptySet(), emptySet(), GuideVisit("s", emptySet()), maxChannels = 3, queryChunk = 500,
            )
            assertEquals(listOf(5L), searchNew.channels.map { it.id })
            assertEquals(searchOld.map { it.signature() }, searchNew.channels.map { it.signature() })

            // 2. Sparse guide with showEmpty = false where only channel #5 has programmes.
            val sparseOld = oldReadGuideChannels(
                queries, playlistIds, sourceIds, filter, folderKey, "", false,
                SettingsRepository.GuideSort.PROVIDER, cust, emptySet(), emptySet(), GuideVisit("sp", emptySet()), maxChannels = 3,
            )
            val sparseNew = readGuideChannels(
                queries, playlistIds, sourceIds, filter, folderKey, "", false,
                SettingsRepository.GuideSort.PROVIDER, cust, emptySet(), emptySet(), GuideVisit("sp", emptySet()), maxChannels = 3, queryChunk = 500,
            )
            assertEquals(listOf(5L), sparseNew.channels.map { it.id })
            assertEquals(sparseOld.map { it.signature() }, sparseNew.channels.map { it.signature() })
        }
    }

    @Test
    fun `equal displayed names preserve SQLite number-then-name tie order in History, Catchup and renames`() = runBlocking {
        // Provider sortOrder is opposite to SQLite's `ORDER BY number ASC, name ASC` (NULL first, then 2, then 10).
        val channels = listOf(
            ch(1, 1, 10, "News", epgId = "epg.n", number = 10, sortOrder = 1, catchup = true),
            ch(2, 1, 10, "News", epgId = "epg.n", number = 2, sortOrder = 2, catchup = true),
            ch(3, 1, 10, "News", epgId = "epg.n", number = null, sortOrder = 3, catchup = true),
            ch(4, 1, 10, "Zeta Orig", epgId = "epg.n", number = 5, sortOrder = 1, catchup = true),
            ch(5, 1, 10, "Alpha Orig", epgId = "epg.n", number = 5, sortOrder = 2, catchup = true),
        )
        val playlistIds = listOf(1L)
        val sourceIds = listOf(1L)
        val queries = FakeGuideQueries(
            allChannels = channels,
            programmesBySource = mapOf(1L to setOf("epg.n")),
            activeSourceIds = sourceIds.toSet(),
            history = setOf(1L, 2L, 3L, 4L, 5L),
        )
        val cust = SectionCustomizations(
            itemNames = mapOf("1:r4" to "Renamed Tie", "1:r5" to "Renamed Tie"),
        )

        for (filter in listOf(LiveKey.History, LiveKey.Catchup)) {
            val oldRes = oldReadGuideChannels(
                queries, playlistIds, sourceIds, filter, null, "", false,
                SettingsRepository.GuideSort.ALPHA, cust, emptySet(), emptySet(), GuideVisit("t", emptySet()),
            )
            val newRes = readGuideChannels(
                queries, playlistIds, sourceIds, filter, null, "", false,
                SettingsRepository.GuideSort.ALPHA, cust, emptySet(), emptySet(), GuideVisit("t", emptySet()), 20_000, 500,
            )
            // NULL number (3) -> 2 (2) -> 10 (1), then "Alpha Orig" (5) before "Zeta Orig" (4).
            assertEquals(listOf(3L, 2L, 1L, 5L, 4L), newRes.channels.map { it.id })
            assertEquals(oldRes.map { it.signature() }, newRes.channels.map { it.signature() })
        }
    }

    @Test
    fun `SQL LIKE wildcards match identically in All and in groups`() = runBlocking {
        val channels = listOf(
            ch(1, 1, 10, "BBC 1", epgId = "epg.1", catchup = true),
            ch(2, 1, 10, "BBC News 1", epgId = "epg.1", catchup = true),
            ch(3, 1, 10, "CNN", epgId = "epg.1", catchup = true),
        )
        val queries = FakeGuideQueries(
            allChannels = channels,
            programmesBySource = mapOf(1L to setOf("epg.1")),
            activeSourceIds = setOf(1L),
        )
        val cust = SectionCustomizations()
        for (q in listOf("BBC_1", "BBC%1")) {
            val allRes = readGuideChannels(
                queries, listOf(1L), listOf(1L), LiveKey.All, null, q, false,
                SettingsRepository.GuideSort.PROVIDER, cust, emptySet(), emptySet(), GuideVisit("w", emptySet()), 20_000, 500,
            )
            val folderRes = readGuideChannels(
                queries, listOf(1L), listOf(1L), LiveKey.Folder(10L), "1:cat10", q, false,
                SettingsRepository.GuideSort.PROVIDER, cust, emptySet(), emptySet(), GuideVisit("w", emptySet()), 20_000, 500,
            )
            assertEquals("Wildcard '$q' mismatch", allRes.channels.map { it.id }, folderRes.channels.map { it.id })
            assertTrue("Expected match for '$q'", folderRes.channels.isNotEmpty())
        }
        assertEquals(listOf(1L), listOf("bbc 1", "bbc news 1", "cnn").mapIndexedNotNull { i, s -> if (matchesSqlLike(s, "bbc_1")) i + 1L else null })
        assertEquals(listOf(1L, 2L), listOf("bbc 1", "bbc news 1", "cnn").mapIndexedNotNull { i, s -> if (matchesSqlLike(s, "bbc%1")) i + 1L else null })
    }

    @Test
    fun `favourites on inactive playlists do not trigger channelsByIds lookups`() = runBlocking {
        val fx = buildFixture()
        val favsWithInactive = fx.favoriteIds + 901L // 901 belongs to inactive playlist 3
        fx.queries.resetCounts()
        val res = readGuideChannels(
            fx.queries, fx.playlistIds, fx.sourceIds, LiveKey.Favorites, null, "", false,
            SettingsRepository.GuideSort.PROVIDER, fx.cust, fx.hiddenCatIds, favsWithInactive,
            GuideVisit("fav-inactive", favsWithInactive), 20_000, 500,
        )
        assertEquals(0, fx.queries.channelsByIdsCalls)
        assertFalse(901L in res.channels.map { it.id })
    }
}
