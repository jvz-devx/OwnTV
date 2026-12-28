package tv.own.owntv.features.files

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import tv.own.owntv.core.files.FilePlaceKind
import tv.own.owntv.core.jellyfin.JellyfinMusicFolder

/**
 * Where one profile is in My files. The screen is dropped while a file plays, so this lives as long as the app.
 * One per profile, so that nobody lands in the folder somebody else left open.
 */
internal class FilesSpots {
    var tab by mutableStateOf(FilePlaceKind.DEVICE)
    val music = MusicSpot()
    private val remote = FilePlaceKind.entries.associateWith { RemoteSpot() }
    fun remote(kind: FilePlaceKind): RemoteSpot = remote.getValue(kind)

    companion object {
        private val held = HashMap<Long, FilesSpots>()
        fun of(profile: Long): FilesSpots = held.getOrPut(profile) { FilesSpots() }
    }
}

/** Where a server tab is: the starting point it is in, and the folders opened inside that one (id, name). */
internal class RemoteSpot {
    /**
     * [RemoteRoot.key] of the starting point, or null in the list of them. Not its place in the list: another
     * server stands there once a folder is added or taken away.
     */
    var rootKey by mutableStateOf<String?>(null)
    var trail by mutableStateOf(listOf<Pair<String, String>>())
    var focusedPath by mutableStateOf<String?>(null)

    /** The starting point it is in. Null as well when that one is no longer there. */
    fun rootIn(roots: List<RemoteRoot>): RemoteRoot? = roots.firstOrNull { it.key == rootKey }
}

/** Where the Jellyfin music is: whether it is open, on which server, and where in its library. */
internal class MusicSpot {
    var isOpen by mutableStateOf(false)
        private set

    /** The server picked from more than one; null shows the choice. */
    var server by mutableStateOf<Long?>(null)
        private set
    var lastServer: Long? = null
        private set
    private val libraries = HashMap<Long, MusicLibrarySpot>()

    fun library(server: Long): MusicLibrarySpot = libraries.getOrPut(server) { MusicLibrarySpot() }

    fun open() { isOpen = true }

    /** A library starts at the top each time it is picked. */
    fun pick(id: Long) {
        libraries.remove(id)
        lastServer = id
        server = id
    }

    fun toServers() { server = null }

    fun close() {
        isOpen = false
        server = null
        lastServer = null
        libraries.clear()
    }
}

internal class MusicLibrarySpot {
    var tab by mutableStateOf(MusicTab.ARTISTS)
    val stack = mutableStateListOf(MusicLevel(JellyfinMusicFolder.Artists))
    var query by mutableStateOf("")
    private var search: MusicLevel? = null

    /** The results for [text], the same ones as before when the text is still the same. Null without a text. */
    fun searchFor(text: String): MusicLevel? {
        val wanted = text.takeIf { it.isNotEmpty() }?.let { JellyfinMusicFolder.Search(it) }
        if (search?.folder != wanted) search = wanted?.let { MusicLevel(it) }
        return search
    }
}
