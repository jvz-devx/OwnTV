package tv.own.owntv.features.vod

import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.own.owntv.core.database.entity.MetadataCacheEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.metadata.MetadataRepository

/** Only codes that hardly ever begin a title: "DE", "IT" and "US" are words of their own. */
private val LeadingLanguage = Regex("""^(?:NL|EN|FR|PL|PT|RU|TR)\s+(?=\S{2})""")

/** "NL THE MOVIE": the film database does not know it with the language of the playlist in front. */
internal fun lookUpName(name: String): String = name.replace(LeadingLanguage, "")

// What is found has to be stored under the title itself, and one without a number of its playlist goes by its name.
internal fun MovieEntity.toLookUp(): MovieEntity =
    lookUpName(name).let { if (it == name) this else copy(name = it, remoteId = remoteId ?: name) }

internal fun SeriesEntity.toLookUp(): SeriesEntity =
    lookUpName(name).let { if (it == name) this else copy(name = it, remoteId = remoteId ?: name) }

// Asked for with the language in front, a title was not found, and that answer is kept for a week.
private val askedAgain: MutableSet<String> = Collections.synchronizedSet(HashSet())

private fun isFirstTime(key: String): Boolean = askedAgain.size < 2_000 && askedAgain.add(key)

/** What the film database knows about [movie], without the language some playlists put in front of its name. */
internal suspend fun MetadataRepository.lookUp(movie: MovieEntity): MetadataCacheEntity? {
    val asked = movie.toLookUp()
    resolveMovie(asked)?.let { return it }
    if (asked === movie || !isFirstTime(MetadataRepository.movieLocalKey(asked))) return null
    clearMovie(asked)
    return resolveMovie(asked)
}

/** The same for a series. */
internal suspend fun MetadataRepository.lookUp(series: SeriesEntity): MetadataCacheEntity? {
    val asked = series.toLookUp()
    resolveSeries(asked)?.let { return it }
    if (asked === series || !isFirstTime(MetadataRepository.seriesLocalKey(asked))) return null
    clearSeries(asked)
    return resolveSeries(asked)
}

/**
 * Finds a poster for titles whose playlist gives none ([visible]), or an address where there is no picture any more
 * ([failed]). The film database may know the title already, and is asked when it does not: one title at a time, the
 * ones on screen first.
 * All calls come on the thread of [scope].
 */
internal class StandInPosters<T : Any>(
    private val scope: CoroutineScope,
    private val id: (T) -> Long,
    /** What is known without asking anybody. */
    private val stored: suspend (List<T>) -> Map<Long, String>,
    private val lookUp: suspend (T) -> String?,
    private val onFound: (Map<Long, String>) -> Unit,
) {
    // The one to ask for first is at the end.
    private val waiting = LinkedHashMap<Long, T>()
    private val asked = HashSet<Long>()
    private val news = Channel<Unit>(1, BufferOverflow.DROP_OLDEST)
    private val onScreen = HashSet<Long>()
    private var settling: Job? = null

    init {
        scope.launch { for (new in news) work() }
    }

    fun failed(title: T) {
        val key = id(title)
        if (key in asked || waiting.put(key, title) != null) return
        // The first ones are off the screen by now.
        if (waiting.size > MOST_WAITING) waiting.remove(waiting.keys.first())
        news.trySend(Unit)
    }

    /**
     * [titles] without an address are what is on screen now, from the top. Those that left the screen are not asked for
     * any more, and while the list still scrolls nobody is.
     */
    fun visible(titles: List<T>) {
        settling?.cancel()
        waiting.keys.removeAll(onScreen)
        onScreen.clear()
        val new = titles.filter { id(it) !in asked }
        if (new.isEmpty()) return
        settling = scope.launch {
            delay(SETTLED_MS)
            for (title in new.asReversed()) {
                val key = id(title)
                if (key in asked) continue
                onScreen += key
                // Put in again, or it would keep its old place behind the others.
                waiting.remove(key)
                waiting[key] = title
            }
            news.trySend(Unit)
        }
    }

    /** [key] may be asked for again. */
    fun forget(key: Long) { asked.remove(key) }

    private suspend fun work() {
        delay(TOGETHER_MS)
        val known = stored(waiting.values.toList())
        if (known.isNotEmpty()) {
            done(known.keys)
            onFound(known)
        }
        while (waiting.isNotEmpty()) {
            val (key, title) = waiting.entries.last().let { it.key to it.value }
            done(listOf(key))
            lookUp(title)?.let { onFound(mapOf(key to it)) }
        }
    }

    private fun done(keys: Collection<Long>) {
        if (asked.size > MOST_ASKED) asked.clear()
        asked.addAll(keys)
        waiting.keys.removeAll(keys.toSet())
    }

    private companion object {
        const val TOGETHER_MS = 250L
        const val SETTLED_MS = 500L
        const val MOST_WAITING = 20
        const val MOST_ASKED = 2_000
    }
}
