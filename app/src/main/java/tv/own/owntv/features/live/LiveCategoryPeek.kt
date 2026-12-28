package tv.own.owntv.features.live

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.live.LiveKey

/**
 * The right-hand list of the full-screen channel browser (categories on the left, a category's
 * channels on the right). Browsing here is only looking: nothing tunes and CH± keeps the list it had
 * until a channel is actually picked, so walking through categories never changes what CH+ does.
 *
 * It opens on the list CH± already holds, so there is something to see at once, and then loads the whole
 * group: the CH± list is often only a part of it (the pages Live TV had read, the first channels on Home, the
 * window around a typed number). Resting on a category loads that category; a newer pick cancels an older
 * load, and a load that still lands late (it was not cancellable in time) is dropped by its generation. An
 * empty category shows as empty: the focus is in the groups at that moment and stays there. A folder locked
 * while it is shown is dropped for the CH± list.
 */
class LiveCategoryPeek(private val scope: CoroutineScope) {

    private val _channels = MutableStateFlow<List<ChannelEntity>>(emptyList())
    val channels: StateFlow<List<ChannelEntity>> = _channels.asStateFlow()

    /** The category shown on the right; null when it is the CH± list of no named category. */
    private val _key = MutableStateFlow<LiveKey?>(null)
    val key: StateFlow<LiveKey?> = _key.asStateFlow()

    /** The channel last focused in each category this session, so coming back lands where it was. */
    private val lastFocused = HashMap<LiveKey?, Long>()

    private var generation = 0
    private var loadJob: Job? = null
    private var zapChannels: List<ChannelEntity> = emptyList()
    private var zapKey: LiveKey? = null
    private var loadingKey: LiveKey? = null

    /** Whether the shown list was read as the group [key]. False for the CH± list it opened on, or a part of that. */
    var whole = false
        private set

    /**
     * Opens on the CH± list [zap], and has [load] read the group it stands for. A [zap] without a [zapKey] is no
     * list of Live TV, such as the channels of one match: the group is then the one of the channel that plays
     * ([playingFolder]), and only its own channels stand under its name until the group is here. When [load]
     * finds nothing, what is shown stays.
     */
    fun open(zap: List<ChannelEntity>, zapKey: LiveKey?, playingFolder: Long?, load: suspend (LiveKey) -> List<ChannelEntity>) {
        val key = zapKey ?: playingFolder?.let { LiveKey.Folder(it) }
        start(if (zapKey == null && playingFolder != null) zap.filter { it.categoryId == playingFolder } else zap, key)
        if (key != null) read(key, keepWhenEmpty = true) { load(key) }
    }

    /** Open on the list CH± zaps in ([key] its category, when it has one). */
    fun start(channels: List<ChannelEntity>, key: LiveKey?) {
        cancelLoad()
        zapChannels = channels
        zapKey = key
        _channels.value = channels
        _key.value = key
        whole = false
    }

    /**
     * The browser closed. The CH± list can hold 20,000 channels when it comes from the guide, and is not to stay in
     * memory for this once CH± has another one. A group that was read stays: it is short, and the picker of
     * Multiview may open on it.
     */
    fun close() {
        zapChannels = emptyList()
        zapKey = null
        if (whole || loadingKey != null) return
        _channels.value = emptyList()
        _key.value = null
    }

    /** The user is on category [key]: show its channels once [load] returns them. */
    fun load(key: LiveKey, load: suspend () -> List<ChannelEntity>) = read(key, keepWhenEmpty = false, load)

    /**
     * The user goes into [key]. True when there is nothing to load for that: the whole group is shown or on its
     * way. A load of another group they only passed is dropped, so it does not take the place of this one.
     */
    fun staysOn(key: LiveKey): Boolean {
        if (key == loadingKey) return true
        if (key != _key.value || !whole) return false
        cancelLoad()
        return true
    }

    private fun read(key: LiveKey, keepWhenEmpty: Boolean, load: suspend () -> List<ChannelEntity>) {
        cancelLoad()
        val mine = generation
        loadingKey = key
        loadJob = scope.launch {
            val loaded = load()
            if (mine != generation) return@launch
            loadingKey = null
            if (loaded.isEmpty() && keepWhenEmpty) return@launch
            _channels.value = loaded
            _key.value = key
            whole = true
        }
    }

    fun rememberFocus(channelId: Long) { lastFocused[_key.value] = channelId }

    /** Where the list is entered: the channel last focused in this category, else [playingId]. */
    fun entryChannel(playingId: Long?): Long? = lastFocused[_key.value] ?: playingId

    /** Locked folders not open this session: a shown folder among them goes back to the CH± list;
     *  any other list loses just those channels. */
    fun dropCategories(sealed: Set<Long>) {
        if (sealed.isEmpty()) return
        val key = _key.value
        if (key is LiveKey.Folder && key.id in sealed) {
            cancelLoad()
            _channels.value = zapChannels.filterNot { it.categoryId in sealed }
            _key.value = zapKey
            whole = false
            return
        }
        val list = _channels.value
        if (list.any { it.categoryId in sealed }) _channels.value = list.filterNot { it.categoryId in sealed }
    }

    private fun cancelLoad() {
        generation++
        loadJob?.cancel()
        loadJob = null
        loadingKey = null
    }
}
