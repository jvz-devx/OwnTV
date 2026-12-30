package tv.own.owntv.features.vod

import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import tv.own.owntv.core.customize.CategoryMove
import tv.own.owntv.core.customize.CategoryRestorePlan
import tv.own.owntv.core.database.entity.MetadataCacheEntity
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.metadata.MetadataMode
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.features.customize.MoveTarget
import tv.own.owntv.features.live.LiveRailItem
import tv.own.owntv.features.search.Reveal
import tv.own.owntv.ui.stage.PlaylistMark

/** What a list needs to know of a film or a series to draw it. */
data class VodCard(
    val id: Long,
    val name: String,
    val sourceId: Long,
    val categoryId: Long?,
    val posterUrl: String?,
    val year: Int?,
    val rating: Double?,
    /** Null for a series. */
    val runtimeSecs: Int?,
)

/** How far a title has been watched, 0 to 1, or that it has been seen to the end. */
data class VodProgress(val fraction: Float, val finished: Boolean = false)

/** TMDB's details with the title they belong to: they arrive later, when the focus may be on another title. */
data class TitleMeta(val titleId: Long, val cache: MetadataCacheEntity?)

/** The list being put in order, with the title that is carried at [activeIndex]. */
data class VodMoveState<T>(val items: List<T>, val activeIndex: Int, val contextKey: String, val carried: Set<Long> = emptySet())

/** What the "Set TMDB name" dialog starts with: the name the user gave before, else the cleaned name of the playlist. */
data class TmdbNamePrefill(val title: String, val year: Int?, val hasOverride: Boolean)

/** The title the user was on in a group: where it stood, and which one, as the list can change around it. */
data class VodPlace(val id: Long, val index: Int)

private val NoReveal = MutableStateFlow<Reveal?>(null)
private val NothingNew = MutableStateFlow<Map<Long, Int>>(emptyMap())

/** What Movies and Series have in common, so [VodBrowse] can show either. */
interface VodBrowseModel<T : Any> {
    // The titles of the open group.
    val titles: Flow<PagingData<T>>
    val count: StateFlow<Int>
    val searchQuery: StateFlow<String>
    val sortMode: StateFlow<SettingsRepository.SortMode>
    val viewMode: StateFlow<SettingsRepository.VodViewMode>
    val favoriteIds: StateFlow<Set<Long>>
    val titleProgress: StateFlow<Map<Long, VodProgress>>
    /** Posters of the film database, for titles without one of the playlist that works. */
    val cachedPosters: StateFlow<Map<Long, String>>
    val playlistMarks: StateFlow<Map<Long, PlaylistMark>>
    /** How many new episodes a title has. Only a series can have any. */
    val newEpisodes: StateFlow<Map<Long, Int>> get() = NothingNew
    fun card(title: T): VodCard
    /** Avoids building a [VodCard] when scrolling only needs to know if a title has a poster URL. */
    fun hasPoster(title: T): Boolean = !card(title).posterUrl.isNullOrBlank()
    fun setSearchQuery(query: String)
    fun setSort(mode: SettingsRepository.SortMode)
    fun toggleViewMode()
    /** These titles are on screen and their playlist has no poster for them. */
    fun onPosterlessVisible(titles: List<T>)
    /** There is no picture at the address the playlist gives for the poster of [title]. */
    fun onPosterFailed(title: T)
    /** The user comes to this section, and does not return from the player or a page. */
    fun onOpened()

    // The title in focus.
    val selectedTitle: StateFlow<T?>
    val selectedMeta: StateFlow<TitleMeta?>
    val metadataMode: StateFlow<MetadataMode>
    fun onTitleFocused(title: T)

    /** Per group, where the user was. Kept here because the player takes the screen away. */
    val places: MutableMap<LiveKey, VodPlace>

    /** A title another screen wants shown here. */
    val reveal: StateFlow<Reveal?> get() = NoReveal
    fun revealDone() = Unit

    // What the menu of a title does.
    suspend fun isInHistory(title: T): Boolean
    fun toggleFavorite(title: T)
    fun removeFromHistory(id: Long)
    fun hide(title: T)
    fun refetchMeta(title: T)
    suspend fun tmdbNamePrefill(title: T): TmdbNamePrefill
    fun setTmdbName(title: T, name: String, year: Int?)
    fun clearTmdbName(title: T)

    // Putting titles in order, and in another group.
    val moveState: StateFlow<VodMoveState<T>?>
    val moveTargets: StateFlow<List<MoveTarget>>
    fun enterMoveMode(title: T, key: LiveKey)
    fun move(from: Int, to: Int)
    fun commitMove()
    fun cancelMove()
    fun customizeKey(title: T): String
    fun folderKey(id: Long): String?
    fun moveToCategory(itemKey: String, itemId: Long, originKey: String, targetId: String, keepInOrigin: Boolean)
    fun createCustomCategory(name: String)

    // The groups.
    val railItems: StateFlow<List<LiveRailItem>>
    val railCounts: StateFlow<Map<LiveKey, Int>>
    val selectedKey: StateFlow<LiveKey>
    val categoryQuery: StateFlow<String>
    val categoryMoveState: StateFlow<CategoryMove?>
    fun select(key: LiveKey)
    fun setCategoryQuery(query: String)
    fun hideCategory(key: LiveKey)
    fun toggleFavouriteGroup(key: LiveKey, onDone: (Boolean) -> Unit)
    fun linkFolder(folder: LiveKey.Folder, customId: String)
    suspend fun categoryRestorePlan(key: LiveKey): CategoryRestorePlan
    fun restoreCategory(key: LiveKey)
    fun enterCategoryMoveMode(key: LiveKey)
    fun moveCategory(from: Int, to: Int)
    fun commitCategoryMove()
    fun cancelCategoryMove()
}
