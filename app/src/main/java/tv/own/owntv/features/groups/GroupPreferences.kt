package tv.own.owntv.features.groups

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import tv.own.owntv.core.model.MediaType

/** What one profile wants first in its group lists: [languages] in order, and favourite groups per section. */
data class GroupPreferences(
    val languages: List<String> = emptyList(),
    val favourites: Map<MediaType, List<String>> = emptyMap(),
    /** The user has answered the question which languages they watch, even with "none". */
    val answered: Boolean = false,
)

/** [favourites] in the order [onScreen] has them now; favourites that are not on screen keep their place at the end. */
internal fun reorderFavourites(favourites: List<String>, onScreen: List<String>): List<String> =
    onScreen.filter { it in favourites } + favourites.filterNot { it in onScreen }

/**
 * Where [GroupPreferences] are kept, per profile. In the app rather than in core's settings, so the TV app
 * needs no change to the shared library; the price is that a backup does not carry them.
 *
 * SharedPreferences, read once per profile and then held: the group lists need the value with their first
 * frame, or they would be drawn in the provider's order and jump.
 */
class GroupPreferencesStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val held = MutableStateFlow<Map<Long, GroupPreferences>>(emptyMap())

    fun observe(profileId: Long): Flow<GroupPreferences> {
        current(profileId)
        return held.map { it[profileId] ?: GroupPreferences() }.distinctUntilChanged()
    }

    fun current(profileId: Long): GroupPreferences {
        held.value[profileId]?.let { return it }
        val read = read(profileId)
        held.update { if (profileId in it) it else it + (profileId to read) }
        return held.value.getValue(profileId)
    }

    fun setLanguages(profileId: Long, languages: List<String>) =
        change(profileId) { it.copy(languages = languages.distinct(), answered = true) }

    /** Adds the group to the favourites or takes it out; true when it is one now. New ones go last. */
    fun toggleFavourite(profileId: Long, type: MediaType, key: String): Boolean {
        val now = key !in current(profileId).favourites[type].orEmpty()
        change(profileId) {
            val before = it.favourites[type].orEmpty()
            it.copy(favourites = it.favourites + (type to if (now) before - key + key else before - key))
        }
        return now
    }

    fun saveFavouriteOrder(profileId: Long, type: MediaType, onScreen: List<String>) =
        change(profileId) { it.copy(favourites = it.favourites + (type to reorderFavourites(it.favourites[type].orEmpty(), onScreen))) }

    private fun change(profileId: Long, edit: (GroupPreferences) -> GroupPreferences) {
        current(profileId)
        held.update { it + (profileId to edit(it.getValue(profileId))) }
        write(profileId, held.value.getValue(profileId))
    }

    private fun read(profileId: Long): GroupPreferences {
        val languages = prefs.getString("$KEY_LANGUAGES$profileId", null)
        return GroupPreferences(
            languages = languages.toEntries(),
            favourites = MediaType.entries.associateWith { prefs.getString("$KEY_FAVOURITES$profileId.${it.name}", null).toEntries() },
            answered = languages != null,
        )
    }

    private fun write(profileId: Long, value: GroupPreferences) = prefs.edit {
        if (value.answered) putString("$KEY_LANGUAGES$profileId", value.languages.joinToString(SEPARATOR))
        value.favourites.forEach { (type, keys) -> putString("$KEY_FAVOURITES$profileId.${type.name}", keys.joinToString(SEPARATOR)) }
    }

    private fun String?.toEntries(): List<String> = orEmpty().split(SEPARATOR).filter { it.isNotEmpty() }

    private companion object {
        const val PREFS = "owntv_groups"
        const val KEY_LANGUAGES = "languages."
        const val KEY_FAVOURITES = "favourites."

        // A group's key holds the provider's own text, which can have any separator but a line break.
        const val SEPARATOR = "\n"
    }
}
