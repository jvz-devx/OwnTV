package tv.own.owntv.features.shell

import android.util.Log
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tv.own.owntv.core.categorylock.lockAwareCount
import tv.own.owntv.core.customize.CategoryUnlockSession
import tv.own.owntv.core.customize.CustomizationStore
import tv.own.owntv.core.network.ConnectivityObserver
import tv.own.owntv.core.weather.WeatherInfo
import tv.own.owntv.features.profiles.onProfileSwitch
import tv.own.owntv.features.settings.isServerOnly
import tv.own.owntv.features.settings.repairAddresses
import tv.own.owntv.core.weather.WeatherRepository
import tv.own.owntv.core.database.dao.resolveExistingProfileId
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.repository.SourceRepository
import tv.own.owntv.core.repository.activeProfileSources
import tv.own.owntv.core.launcher.LauncherIntegrationRepository
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.theme.AccentColor
import tv.own.owntv.core.theme.FontCustomization
import tv.own.owntv.core.theme.ThemeMode
import tv.own.owntv.core.theme.UiFontScale
import tv.own.owntv.core.theme.UiZoom
import tv.own.owntv.core.categorylock.CategoryRelock
import tv.own.owntv.core.categorylock.SealedPlaybackGuard

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ShellViewModel(
    private val settings: SettingsRepository,
    private val sourceRepository: SourceRepository,
    private val profileDao: tv.own.owntv.core.database.dao.ProfileDao,
    connectivity: ConnectivityObserver,
    private val launcherIntegrationRepository: LauncherIntegrationRepository,
    private val epgMigration: tv.own.owntv.core.epg.EpgMigration,
    private val autoRefresh: tv.own.owntv.core.sync.AutoRefresh,
    private val weatherRepository: WeatherRepository,
    private val profiles: tv.own.owntv.core.profile.ProfileManager,
    private val catalogSyncScheduler: tv.own.owntv.core.sync.work.CatalogSyncScheduler,
    private val importFinalizer: tv.own.owntv.core.sync.ImportFinalizer,
    private val categoryUnlocks: CategoryUnlockSession,
    private val customize: CustomizationStore,
    private val epgSources: tv.own.owntv.core.epg.EpgSourceStore,
    private val epgRepository: tv.own.owntv.core.repository.EpgRepository,
    private val epgSyncScheduler: tv.own.owntv.core.sync.work.EpgSyncScheduler,
    private val sourceDao: tv.own.owntv.core.database.dao.SourceDao,
    private val channelDao: tv.own.owntv.core.database.dao.ChannelDao,
) : ViewModel() {

    companion object {
        private const val TAG = "OwnTVHome"

        /** The launcher's rows wait this long after a start, as Sports does: the first screen goes first. */
        private const val LAUNCHER_ROWS_START_DELAY_MS = 15_000L
    }

    /** Which player presentation is on screen, and which section armed it. Held here rather than in
     *  the composition so a recreation of the Activity (a script-family language switch) does not
     *  close a film that is playing. */
    internal val playerMode = mutableStateOf(PlayerMode.NONE)
    internal val zapSource = mutableStateOf<MainSection?>(null)

    /** The startup update check runs once per launch, not once per shell composition. */
    var startupUpdateCheckDone = false

    /** Relocks the categories the PIN opened when the app leaves the screen or the profile changes. */
    private val relock = CategoryRelock(viewModelScope, settings, customize, categoryUnlocks)

    init {
        // One-time: move any existing playlist EPG into the new standalone EPG sources (v2.2.0).
        viewModelScope.launch { runCatching { epgMigration.run() } }
        // The one-shot settings migrations run from core at process start (PlaybackStartup).
        viewModelScope.launch {
            settings.activeProfileId
                .distinctUntilChanged()
                .collect { pid ->
                    // What the PIN opened belongs to the profile that entered it.
                    relock.profileChanged(pid)
                    Log.d(TAG, "activeProfileChanged profile=$pid androidTvHomeEnabled=${settings.androidTvHomeEnabled.first()}")
                }
        }
        viewModelScope.launch {
            settings.activeProfileId.publishLauncherRows(LAUNCHER_ROWS_START_DELAY_MS) { pid ->
                if (settings.androidTvHomeEnabled.first()) {
                    runCatching { launcherIntegrationRepository.refreshProfile(pid, allowBrowsableRequest = true) }
                }
            }
        }
    }

    /**
     * Set by the shell while it is up: leaves the player and Multiview and stops the preview. The profile
     * gate calls it before it takes the screen, because the player's state lives here and outlives the
     * shell — the profile would otherwise come back to a player whose stream the gate already freed.
     */
    internal var leavePlayback: (() -> Unit)? = null

    /** Set by the shell while it is up: stops what plays from a category a relock seals. */
    internal var sealedPlayback: SealedPlaybackGuard?
        get() = relock.guard
        set(value) { relock.guard = value }

    /**
     * Closes every category the PIN opened; the app does this whenever it leaves the screen. Call it
     * before the engines free their streams: what is playing is read first, then stopped if now sealed.
     */
    fun relockCategories() = relock.leftApp()

    /** Back in front: [resume] what was freed only once the relock check has stopped what it sealed. */
    fun afterSealCheck(resume: () -> Unit) = relock.afterSealCheck(resume)

    /** Whether the device currently has internet (drives the offline banner). */
    val isOnline: StateFlow<Boolean> = connectivity.isOnline
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), connectivity.isOnlineNow())

    /** The Auto refresh settings — core's [tv.own.owntv.core.sync.AutoRefresh], shared with the phone. */
    fun checkAutoRefresh(includeStartup: Boolean) {
        viewModelScope.launch {
            if (includeStartup) runCatching { fetchRepairedGuides() }
            autoRefresh.check(includeStartup)
        }
    }

    /** A guide that had only its server's address could never come in. With its full address it is fetched once. */
    private suspend fun fetchRepairedGuides() {
        if (epgSources.getAll().none { isServerOnly(it.url) }) return
        val pid = settings.activeProfileId.first()
        if (pid < 0) return
        epgSources.repairAddresses(sourceRepository.observeSources(pid).first(), epgRepository).forEach {
            epgSyncScheduler.enqueueSync(it.id, reason = tv.own.owntv.core.sync.AutoRefresh.REASON)
        }
    }

    /**
     * The playlist menu's "Resync now": the same sync as Settings › Sources › Resync now, for
     * [sources]. KEEP, so a playlist already syncing carries on instead of starting over.
     */
    fun resync(sources: List<tv.own.owntv.core.database.entity.SourceEntity>) {
        viewModelScope.launch {
            sources.forEach { source ->
                Log.d(TAG, "resync enqueue sourceId=${source.id} from=playlist_menu")
                val counts = importFinalizer.contentCounts(source.id)
                catalogSyncScheduler.enqueueSync(
                    source.id,
                    reason = "manual_resync",
                    contentTypes = tv.own.owntv.core.sync.SyncContentTypes.enabledOf(source),
                    baseItemCount = counts.channels + counts.movies + counts.series,
                    policy = androidx.work.ExistingWorkPolicy.KEEP,
                )
            }
        }
    }

    val themeMode: StateFlow<ThemeMode> = settings.themeMode
        .stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.DARK)

    val uiZoomPercent: StateFlow<Int> = settings.uiZoomPercent
        .stateIn(viewModelScope, SharingStarted.Eagerly, UiZoom.DEFAULT)

    val fontCustomization: StateFlow<FontCustomization> = settings.fontCustomization
        .stateIn(viewModelScope, SharingStarted.Eagerly, FontCustomization())

    val animationLevel: StateFlow<tv.own.owntv.core.theme.AnimationLevel> = settings.animationLevel
        .stateIn(viewModelScope, SharingStarted.Eagerly, tv.own.owntv.core.theme.AnimationLevel.FULL)

    val accent: StateFlow<AccentColor> = settings.accent
        .stateIn(viewModelScope, SharingStarted.Eagerly, AccentColor.TEAL)

    /** Custom accent hex ("#52DBC8"); blank = the preset above is in effect. */
    val customAccent: StateFlow<String> = settings.customAccent
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    /** The active profile's avatar (so the sidebar reflects profile edits, not a separate setting). */
    val avatarId: StateFlow<Int> = settings.activeProfileId
        .flatMapLatest { pid -> if (pid < 0) flowOf(0) else profileDao.observeById(pid).map { it?.avatarId ?: 0 } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /**
     * The active profile's own picture, when it has one — blank means the drawn tile named by
     * [avatarId]. Every surface that draws an avatar reads this alongside the id, so a picture set
     * here shows up in the sidebar, the profile gate and the profile list without any of them
     * knowing where it came from.
     */
    val avatarPath: StateFlow<String> = settings.activeProfileId
        .flatMapLatest { pid -> if (pid < 0) flowOf("") else profileDao.observeById(pid).map { it?.avatarPath.orEmpty() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    /** The active profile's name, shown in the sidebar profile card. */
    val profileName: StateFlow<String> = settings.activeProfileId
        .flatMapLatest { pid -> if (pid < 0) flowOf("") else profileDao.observeById(pid).map { it?.name ?: "" } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    /** The active (default) source's name for the sidebar; null means the profile has none. */
    val sourceSummary: StateFlow<String?> = settings.activeProfileId
        .flatMapLatest { pid -> if (pid < 0) flowOf(emptyList<tv.own.owntv.core.database.entity.SourceEntity>()) else sourceRepository.observeSources(pid) }
        .combine(settings.defaultSourceId) { sources, defaultId ->
            when {
                sources.isEmpty() -> null
                else -> (sources.firstOrNull { it.id == defaultId } ?: sources.first()).name
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The active profile's playlists, for the top-bar quick switcher (empty when the profile has none). */
    val playlists: StateFlow<List<tv.own.owntv.core.database.entity.SourceEntity>> = settings.activeProfileId
        .flatMapLatest { pid -> if (pid < 0) flowOf(emptyList()) else sourceRepository.observeSources(pid) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The chosen active-playlist filter: -1 = All playlists (merged view), else a single playlist id. */
    // Eagerly, so the shell opens with the stored one: seeing "all" first, Home would read its rows twice.
    val activePlaylistId: StateFlow<Long> = settings.defaultSourceId
        .stateIn(viewModelScope, SharingStarted.Eagerly, -1L)

    /** Switch the active-playlist filter from the top-bar picker. Persists (survives restart). */
    fun setActivePlaylist(id: Long) {
        viewModelScope.launch { settings.setDefaultSource(id) }
    }

    /**
     * Weather chip. Refreshes when connectivity returns, cached 30 min by repository.
     * Gated by the "Show weather" setting (OFF hides the chip) and honouring a manual location
     * override so users on a VPN get their real city instead of the VPN server's.
     */
    val weather: StateFlow<WeatherInfo?> =
        combine(connectivity.isOnline, settings.weatherEnabled, settings.weatherLocation) { online, enabled, loc ->
            Triple(online, enabled, loc)
        }.flatMapLatest { (online, enabled, loc) ->
            if (!online || !enabled) flowOf(null as WeatherInfo?)
            else flow { emit(weatherRepository.get(loc)) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null as WeatherInfo?)

    /** °F display for the weather chip (default °C). */
    val weatherFahrenheit: StateFlow<Boolean> = settings.weatherFahrenheit
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** null = still loading; < 0 = first run (show setup wizard); >= 0 = active profile (show shell). */
    val activeProfileId: StateFlow<Long?> = settings.activeProfileId
        .map<Long, Long?> { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _selectedSection = MutableStateFlow(MainSection.HOME)
    val selectedSection: StateFlow<MainSection> = _selectedSection.asStateFlow()

    // The section Settings was opened from, for Back out of its PIN prompt.
    private var sectionBeforeSettings = MainSection.HOME

    fun selectSection(section: MainSection) {
        if (section == MainSection.SETTINGS && _selectedSection.value != MainSection.SETTINGS) {
            sectionBeforeSettings = _selectedSection.value
        }
        _selectedSection.value = section
    }

    /** Where to go when Settings stays locked: see [sectionAfterLockedSettings]. */
    fun sectionToLeaveLockedSettings(): MainSection =
        sectionAfterLockedSettings(sectionBeforeSettings, visibleSections.value)

    /** Whether a channel of the playlists in use can go back, not counting what the PIN still locks. */
    private val canWatchBack = activeProfileSources(settings, sourceDao)
        .map { it.profileId to it.liveSourceIds }
        .distinctUntilChanged()
        .flatMapLatest { (profileId, sources) ->
            if (profileId < 0 || sources.isEmpty()) flowOf(false)
            else channelDao.anyCatchup(
                sources,
                customize.observeVisible(profileId, MediaType.LIVE).map { it.sealedCategoryIds }.flowOn(Dispatchers.Default).distinctUntilChanged(),
            )
        }
        .distinctUntilChanged()

    /** The sections the menu has room for. Watch back stays while it is open: a playlist can be empty for a moment. */
    val visibleSections: StateFlow<Set<MainSection>> = combine(
        settings.navMenuHidden,
        canWatchBack.onStart { emit(false) },
        _selectedSection.map { it == MainSection.WATCH_BACK }.distinctUntilChanged(),
    ) { hidden, canWatchBack, isOpen -> menuSections(hidden, canWatchBack || isOpen) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MainSection.allBrowse)

    init {
        // Whoever comes next starts at Home, not on the page the last viewer left open.
        viewModelScope.onProfileSwitch(settings.activeProfileId) { _selectedSection.value = MainSection.HOME }
        // Sports hidden while it is open (from another profile's screen, or a restored backup): go Home.
        visibleSections
            .onEach { visible ->
                if (_selectedSection.value == MainSection.SPORTS && MainSection.SPORTS !in visible) _selectedSection.value = MainSection.HOME
            }
            .launchIn(viewModelScope)
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settings.setThemeMode(mode) }
    }

    fun setUiZoom(percent: Int) {
        viewModelScope.launch { settings.setUiZoomPercent(UiZoom.clamp(percent)) }
    }

    fun setFontCustomization(value: FontCustomization) {
        viewModelScope.launch {
            settings.setFontCustomization(
                value.copy(
                    sizePercent = UiFontScale.clamp(value.sizePercent),
                    popupFontSizePercent = tv.own.owntv.core.theme.PopupFontScale.clamp(value.popupFontSizePercent),
                    popupSizePercent = tv.own.owntv.core.theme.PopupSizeScale.clamp(value.popupSizePercent),
                ),
            )
        }
    }

    fun setAccent(accent: AccentColor) {
        viewModelScope.launch { settings.setAccent(accent) }
    }

    fun setAvatar(id: Int) {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            profileDao.setAvatar(pid, id)
        }
    }

    /**
     * Give the active profile a picture of its own, from a file the user picked on this device or
     * one a phone sent over the local network. [onResult] reports whether the file was a readable
     * image, so the caller can say so rather than leaving a dialog that appears to have done nothing.
     */
    fun setCustomAvatar(source: java.io.File, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val pid = currentProfileId()
            val profile = pid?.let { profileDao.getById(it) }
            onResult(profile != null && profiles.setCustomAvatar(profile, source))
        }
    }

    /** Drop the active profile's own picture; the drawn tile it already had comes back. */
    fun clearCustomAvatar() {
        viewModelScope.launch {
            val pid = currentProfileId() ?: return@launch
            profileDao.getById(pid)?.let { profiles.clearCustomAvatar(it) }
        }
    }

    private suspend fun currentProfileId(): Long? {
        val preferred = settings.activeProfileId.first()
        return profileDao.resolveExistingProfileId(preferred)
    }
}

/** Whether [sources] have a channel with an archive outside the [sealed] categories. Counted only while one of those is closed. */
internal fun tv.own.owntv.core.database.dao.ChannelDao.anyCatchup(sources: List<Long>, sealed: Flow<Set<Long>>): Flow<Boolean> =
    lockAwareCount(sealed, { hasCatchup(sources) }) { closed -> observeCatchupCountExcluding(sources, closed).map { it > 0 } }

/**
 * The sections in the menu when the user hid [hidden], and Watch back only where there is something to watch back.
 * Only Sports can be hidden, on its own page. Older versions could hide more; those choices are ignored, because
 * nothing is left to undo them with.
 */
internal fun menuSections(hidden: Set<String>, watchBack: Boolean = false): Set<MainSection> {
    val shown = if (MainSection.SPORTS.name in hidden) MainSection.allBrowse - MainSection.SPORTS else MainSection.allBrowse
    return if (watchBack) shown + MainSection.WATCH_BACK else shown
}
