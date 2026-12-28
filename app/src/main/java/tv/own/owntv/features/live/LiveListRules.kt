package tv.own.owntv.features.live

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import tv.own.owntv.core.categorylock.visibleOnceRead
import tv.own.owntv.core.content.AdultCategoryClassifier
import tv.own.owntv.core.customize.CustomizationStore
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.database.entity.CategoryEntity
import tv.own.owntv.core.model.MediaType

/**
 * The user's edits with the ids of the groups they hide, so the list pipeline takes one flow. The two are worked out
 * together: a list never gets new edits with the hidden groups of the old ones, or of another profile.
 */
internal data class ListRules(val cust: SectionCustomizations, val hiddenCats: Set<Long>)

/**
 * Null until the groups and the edits are read, so no list starts with the channels of a hidden group in it. Works
 * away from the main thread, because it looks at the name of every group and a large playlist has thousands. The
 * null comes at once, on the thread of the collector, so after a switch nobody reads the rules of before it.
 */
internal fun listRules(groups: Flow<List<CategoryEntity>>, edits: Flow<SectionCustomizations>, kids: Flow<Boolean>): Flow<ListRules?> {
    val rules = combine(groups, edits, kids) { cats, cust, isKids ->
        ListRules(cust, AdultCategoryClassifier.hiddenCategoryIds(cats, cust.hiddenCategories, isKids))
    }.flowOn(Dispatchers.Default)
    return flow {
        emit(null)
        emitAll(rules)
    }
}

/** [visibleOnceRead] that reads the stored text away from the main thread: with many edits that text is long. */
internal fun CustomizationStore.visibleOffMain(profileId: Long, type: MediaType): Flow<SectionCustomizations?> =
    if (profileId < 0) visibleOnceRead(profileId, type)
    else flow {
        emit(null)
        emitAll(observeVisible(profileId, type).flowOn(Dispatchers.Default))
    }
