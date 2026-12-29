package tv.own.owntv.features.episodes

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * What the app keeps about new episodes, per profile: the news itself, whether Home shows its row, and which episodes
 * of a followed series the profile knows. In the app and not in core's settings, like the favourite groups, so a
 * backup does not carry it. After a restore every series starts again with nothing new.
 *
 * Two files. The news is a few lines and Home asks for it. What is known can be a hundred kilobytes, and only the
 * work in the background reads that. Not for the main thread: the first question reads a file.
 */
class NewEpisodesStore(context: Context) {

    private val app = context.applicationContext
    private val prefs by lazy { app.getSharedPreferences("owntv_new_episodes", Context.MODE_PRIVATE) }
    private val known by lazy { app.getSharedPreferences("owntv_known_episodes", Context.MODE_PRIVATE) }

    /** What Home needs of a profile. */
    internal data class Shown(val news: List<StoredNews>, val rowOn: Boolean)

    private val held = MutableStateFlow<Map<Long, Shown>>(emptyMap())

    internal fun observe(profileId: Long): Flow<Shown> = held.map { it[profileId] ?: current(profileId) }.distinctUntilChanged()

    internal fun current(profileId: Long): Shown {
        held.value[profileId]?.let { return it }
        val read = Shown(decodeNews(prefs.getString("$NEWS$profileId", null).orEmpty()), prefs.getBoolean("$ROW$profileId", true))
        held.update { if (profileId in it) it else it + (profileId to read) }
        return held.value.getValue(profileId)
    }

    fun setRowOn(profileId: Long, on: Boolean) {
        change(profileId) { it.copy(rowOn = on) }
        prefs.edit { putBoolean("$ROW$profileId", on) }
    }

    /** Puts [news] in the place of what there was about the series [key]. Null: there is none. */
    internal fun setNews(profileId: Long, key: String, news: StoredNews?) =
        saveNews(profileId) { all -> all.filterNot { it.key == key } + listOfNotNull(news) }

    internal fun record(profileId: Long, key: String): EpisodeRecord? =
        known.getString("$profileId/$key", null)?.let(::decodeRecord)

    internal fun saveRecord(profileId: Long, key: String, record: EpisodeRecord) =
        known.edit { putString("$profileId/$key", record.encode()) }

    /** Forgets the series of [profileId] that are not in [followed], and everything of profiles that are not in [profiles]. */
    internal fun keepOnly(profileId: Long, followed: Set<String>, profiles: Set<Long>) {
        val gone = known.all.keys.filter { name ->
            val profile = name.substringBefore('/').toLongOrNull()
            if (profile == profileId) name.substringAfter('/') !in followed else profile !in profiles
        }
        if (gone.isNotEmpty()) known.edit { gone.forEach(::remove) }
        saveNews(profileId) { all -> all.filter { it.key in followed } }
        val left = prefs.all.keys.filter { it.substringAfter('.').toLongOrNull() !in profiles }
        if (left.isNotEmpty()) prefs.edit { left.forEach(::remove) }
    }

    private fun saveNews(profileId: Long, edit: (List<StoredNews>) -> List<StoredNews>) {
        val before = current(profileId).news
        change(profileId) { it.copy(news = edit(it.news)) }
        val now = current(profileId).news
        if (now != before) prefs.edit { putString("$NEWS$profileId", encodeNews(now)) }
    }

    private fun change(profileId: Long, edit: (Shown) -> Shown) {
        current(profileId)
        held.update { it + (profileId to edit(it.getValue(profileId))) }
    }

    private companion object {
        const val NEWS = "news."
        const val ROW = "row."
    }
}
