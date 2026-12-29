package tv.own.owntv.features.episodes

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import tv.own.owntv.core.customize.CustomizationStore
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.core.database.dao.CategoryDao
import tv.own.owntv.core.database.dao.ProfileDao
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.live.ListRules
import tv.own.owntv.features.live.listRules

/** Which series a profile may see: read here once for the search for new episodes and for what is shown of it. */
class SeriesRules(
    private val categoryDao: CategoryDao,
    private val profileDao: ProfileDao,
    private val customize: CustomizationStore,
) {
    /** Null until read. The groups are those of the playlists [sourceIds]. */
    internal fun observe(profileId: Long, sourceIds: List<Long>): Flow<ListRules?> = listRules(
        categoryDao.observe(sourceIds, MediaType.SERIES).distinctUntilChanged(),
        customize.observeVisible(profileId, MediaType.SERIES),
        profileDao.observeById(profileId).map { it?.isKids == true }.distinctUntilChanged(),
    )
}

/** Hidden by the user, behind a lock that is closed, or not for a Kids profile: then nothing is said about it. */
internal fun ListRules.shows(series: SeriesEntity): Boolean {
    if (CustomizeKeys.series(series) in cust.hiddenItems) return false
    // A folder the user hid but follows in a category of their own still counts, as on the rest of Home.
    val folder = series.categoryId ?: return true
    return folder !in hiddenCats || folder in cust.shownLinkedFolderIds
}
