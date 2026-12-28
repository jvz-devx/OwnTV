package tv.own.owntv.features.groups

import kotlinx.coroutines.flow.first
import tv.own.owntv.core.customize.CategoryMove
import tv.own.owntv.core.customize.CategoryRailEditor
import tv.own.owntv.core.customize.CustomizationStore
import tv.own.owntv.core.database.dao.CategoryDao
import tv.own.owntv.core.database.dao.ProfileDao
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.model.MediaType

/**
 * What a group's menu does in the Live TV, Movies and Series lists: hide, move and favourite. Hiding is
 * core's [CategoryRailEditor]; moving is done here, because a move has to walk the list on screen and that
 * one is in the order of [arrangedRail].
 */
internal class GroupRailEditor(
    private val prefs: GroupPreferencesStore,
    private val customize: CustomizationStore,
    private val categoryDao: CategoryDao,
    private val profileDao: ProfileDao,
    private val type: MediaType,
) {
    private val core = CategoryRailEditor(customize, categoryDao, profileDao)

    suspend fun hide(profileId: Long, key: LiveKey) = core.hide(profileId, type, key)

    suspend fun beginMove(profileId: Long, sourceIds: List<Long>, alphabetical: Boolean, key: LiveKey): CategoryMove? {
        val target = core.customizationKey(key) ?: return null
        return categoryDao.observe(sourceIds, type).first().arrangedRail(
            customize.observe(profileId, type).first(),
            kids = profileDao.getById(profileId)?.isKids == true,
            alphabetical = alphabetical,
            type = type,
            prefs = prefs.current(profileId),
        ).beginMove(target)
    }

    suspend fun commitMove(profileId: Long, move: CategoryMove) {
        if (move.targetKey in prefs.current(profileId).favourites[type].orEmpty()) prefs.saveFavouriteOrder(profileId, type, move.keys)
        else customize.saveCategoryMove(profileId, type, move.keys, move.carried)
    }

    /** True when the group is a favourite now, false when it no longer is, null for a list that is no group. */
    suspend fun toggleFavourite(profileId: Long, key: LiveKey): Boolean? =
        core.customizationKey(key)?.let { prefs.toggleFavourite(profileId, type, it) }
}
