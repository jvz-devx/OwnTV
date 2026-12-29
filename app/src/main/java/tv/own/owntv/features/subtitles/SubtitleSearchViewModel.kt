package tv.own.owntv.features.subtitles

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.own.owntv.core.metadata.MetadataRepository
import tv.own.owntv.core.metadata.MetadataType
import tv.own.owntv.core.metadata.TitleNormalizer
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.subtitles.SubtitleController

/**
 * Finds subtitles online for the film or episode playing, and loads the one picked. The file goes through
 * [SubtitleController.applyLocal], so it is kept, offered again next time and deletable like any other.
 */
class SubtitleSearchViewModel(
    context: Context,
    private val controller: SubtitleController,
    private val client: OnlineSubtitlesClient,
    private val metadata: MetadataRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    sealed interface UiState {
        data object Loading : UiState
        /** [title] is what the subtitles are for, so a wrong match shows. [moreLanguages]: there are others than these. */
        data class Results(val title: ImdbTitle, val results: List<OnlineSubtitle>, val moreLanguages: Boolean) : UiState
        /** The languages there are, with how many of each. [noneOfOwn]: the search found nothing in the user's own. */
        data class Languages(val title: ImdbTitle, val counts: Map<String, Int>, val noneOfOwn: Boolean) : UiState
        data object Empty : UiState
        enum class ErrorKind { NETWORK, DOWNLOAD }
        data class Error(val kind: ErrorKind) : UiState
    }

    private val cacheDir = File(context.applicationContext.cacheDir, "online_subtitles")

    private val _state = MutableStateFlow<UiState>(UiState.Loading)
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** The title in the "Edit search" field: the cleaned one the search itself uses. */
    val initialQuery: String get() = editedTitle ?: controller.searchTitle

    /** The subtitle being loaded, or null. */
    private val _applying = MutableStateFlow<String?>(null)
    val applying: StateFlow<String?> = _applying.asStateFlow()

    /** One event per loaded subtitle, so an overlay opened again never sees an old one. */
    private val _applied = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val applied: SharedFlow<Unit> = _applied.asSharedFlow()

    private var editedTitle: String? = null
    /** The last answer, every language in it, and the film or episode it was for. */
    private var found: Pair<ImdbTitle, List<OnlineSubtitle>>? = null
    private var foundFor: SubtitleController.Context? = null
    /** The last list, which Back and a failed download go back to: results, or the languages when none were the user's. */
    private var shown: UiState? = null
    private var searching: Job? = null
    private var applyingJob: Job? = null

    /** Each time the overlay opens; this ViewModel outlives it. A second look at the same title asks nothing again. */
    fun start() {
        applyingJob?.cancel()
        _applying.value = null
        val list = shown?.takeIf { foundFor != null && foundFor == controller.current.value }
        if (list != null) {
            _state.value = list
            return
        }
        editedTitle = null
        search()
    }

    /** From an error: back to the list when there is one, else the search again. */
    fun retry() {
        shown?.let { _state.value = it } ?: search()
    }

    fun editSearch(title: String) {
        editedTitle = title.takeIf { it.isNotBlank() }
        search()
    }

    fun chooseLanguage() {
        found?.let { (title, all) -> _state.value = UiState.Languages(title, languageCounts(all), noneOfOwn = false) }
    }

    fun showLanguage(language: String) {
        val (title, all) = found ?: return
        val results = all.filter { it.language == language }
        UiState.Results(title, results, moreLanguages = results.size < all.size).let { shown = it; _state.value = it }
    }

    /** Back from the list of languages to the results it was opened from; false when there are none. */
    fun leaveLanguages(): Boolean {
        val results = shown as? UiState.Results ?: return false
        if (_state.value !is UiState.Languages) return false
        _state.value = results
        return true
    }

    fun search() {
        searching?.cancel()
        found = null
        shown = null
        foundFor = controller.current.value
        _state.value = UiState.Loading
        searching = viewModelScope.launch {
            _state.value = try {
                val hit = find()
                found = hit
                if (hit == null) UiState.Empty else {
                    val own = inLanguages(hit.second, languages())
                    val list = if (own.isEmpty()) UiState.Languages(hit.first, languageCounts(hit.second), noneOfOwn = true)
                    else UiState.Results(hit.first, own, moreLanguages = own.size < hit.second.size)
                    list.also { shown = it }
                }
            } catch (_: IOException) {
                UiState.Error(UiState.ErrorKind.NETWORK)
            }
        }
    }

    /** By the IMDb id TMDB gives for the match the app already has, then by title. */
    private suspend fun find(): Pair<ImdbTitle, List<OnlineSubtitle>>? {
        val playing = controller.current.value ?: return null
        val known = if (editedTitle == null) knownTitle(playing) else null
        known?.let { title -> subtitles(title, playing).let { if (it.isNotEmpty()) return title to it } }

        val query = TitleNormalizer.normalize(editedTitle ?: playing.title)
        val name = query.query.ifBlank { initialQuery }
        val year = query.year ?: playing.year.takeIf { editedTitle == null }
        val title = client.findTitle(name, year, playing.isEpisode)?.takeIf { it.id != known?.id } ?: return null
        return subtitles(title, playing).takeIf { it.isNotEmpty() }?.let { title to it }
    }

    private suspend fun knownTitle(playing: SubtitleController.Context): ImdbTitle? {
        val tmdbId = playing.tmdbId?.toInt() ?: return null
        val type = if (playing.isEpisode) MetadataType.TV else MetadataType.MOVIE
        val details = metadata.cachedDetails(tmdbId, type, allowNetwork = true) ?: return null
        return details.imdbId?.takeIf(::isImdbId)?.let { ImdbTitle(it, details.title, details.year) }
    }

    private suspend fun subtitles(title: ImdbTitle, playing: SubtitleController.Context): List<OnlineSubtitle> {
        if (!playing.isEpisode) return client.subtitles(title.id, null, null)
        val season = playing.season ?: return emptyList()
        val episode = playing.episode ?: return emptyList()
        return client.subtitles(title.id, season, episode)
    }

    private suspend fun languages(): List<String> =
        startLanguages(controller.preferredLanguages(), settings.preferredSubLang.first(), Locale.getDefault())

    fun select(subtitle: OnlineSubtitle) {
        if (_applying.value != null) return
        val playing = controller.current.value ?: return
        _applying.value = subtitle.id
        applyingJob = viewModelScope.launch {
            try {
                val bytes = client.download(subtitle)
                // The next episode may have started meanwhile; this subtitle is not its.
                if (controller.current.value != playing) return@launch
                val file = File(cacheDir, subtitleFileName(subtitle, subtitleFormat(bytes), Locale.getDefault()))
                try {
                    withContext(Dispatchers.IO) { cacheDir.mkdirs(); file.writeBytes(bytes) }
                    controller.applyLocal(file)
                } finally {
                    // The controller keeps its own copy.
                    file.delete()
                }
                _applied.tryEmit(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.value = UiState.Error(UiState.ErrorKind.DOWNLOAD)
            } finally {
                if (_applying.value == subtitle.id) _applying.value = null
            }
        }
    }
}

/** Between the release and the language in a file name; the player's list puts the language first again. */
internal const val LANGUAGE_MARK = " · "

/** The name the subtitle is kept under. The player keeps the end of a long name, so the language is last. */
internal fun subtitleFileName(subtitle: OnlineSubtitle, format: String, display: Locale): String {
    val language = subtitleLanguageName(subtitle.language, display)
    val name = listOf(subtitle.releaseName.takeLast(80).trim(), language).filter { it.isNotEmpty() }.joinToString(LANGUAGE_MARK)
        .map { if (it.isISOControl() || it in "/\\:*?\"<>|") '_' else it }.joinToString("")
    return "$name.$format"
}
