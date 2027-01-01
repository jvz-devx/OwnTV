package tv.own.owntv

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.room.useWriterConnection
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.first
import org.koin.android.ext.android.get
import org.koin.android.ext.android.inject
import org.koin.androidx.compose.koinViewModel
import org.koin.androidx.viewmodel.ext.android.viewModel
import tv.own.owntv.core.database.DatabaseUpgrade
import tv.own.owntv.core.util.Perf
import tv.own.owntv.core.launcher.LauncherDeepLink
import tv.own.owntv.features.profiles.ProfileGate
import tv.own.owntv.features.profiles.ProfileGateSessionViewModel
import tv.own.owntv.features.profiles.ProfilesViewModel
import tv.own.owntv.features.setup.Onboarding
import tv.own.owntv.features.shell.OwnTVShell
import tv.own.owntv.features.shell.ShellViewModel
import tv.own.owntv.ui.look.lookKeys
import tv.own.owntv.features.look.ExamplePerson
import tv.own.owntv.features.look.intro.IntroApp
import tv.own.owntv.features.look.intro.IntroBehind
import tv.own.owntv.features.look.intro.LOOK_INTRODUCTION
import tv.own.owntv.features.look.intro.IntroEnd
import tv.own.owntv.features.look.intro.IntroGate
import tv.own.owntv.features.look.intro.IntroGoals
import tv.own.owntv.features.look.intro.IntroKeys
import tv.own.owntv.features.look.intro.IntroLaunch
import tv.own.owntv.features.look.intro.IntroSituation
import tv.own.owntv.features.look.intro.Introduction
import tv.own.owntv.features.look.intro.IntroductionScreen
import tv.own.owntv.features.look.intro.LocalIntroGoals
import tv.own.owntv.features.look.intro.introductionOpens
import tv.own.owntv.features.look.intro.rememberIntroduction
import tv.own.owntv.features.look.intro.rememberProfileEnd
import tv.own.owntv.features.shell.PlayerMode
import tv.own.owntv.ui.components.PageLayer
import tv.own.owntv.ui.components.PagesOver
import tv.own.owntv.ui.stage.PageMotion
import tv.own.owntv.ui.stage.glide
import tv.own.owntv.ui.stage.pageMotionMs
import tv.own.owntv.ui.stage.stageBackground
import tv.own.owntv.ui.theme.LocalUiFontScaleFactor
import tv.own.owntv.ui.theme.OwnTVTheme
import tv.own.owntv.core.theme.UiFontScale
import tv.own.owntv.core.theme.UiZoom

open class MainActivity : ComponentActivity() {
    companion object {
        private const val TAG = "OwnTVHome"

        /** Bounded wait for the startup database probe (see [probeDatabase]). */
        private const val DB_PROBE_TIMEOUT_MS = 5_000L

        /**
         * Hard ceiling on the splash. A stuck DataStore/profile read must never leave the user
         * staring at a static logo — past this the splash dismisses whatever the state is.
         *
         * Kept short deliberately: the old build drew its (blank) first frame at ~1.1s, so anything
         * beyond ~2s of splash is a perceived-responsiveness regression even though the app is doing
         * strictly less work than before.
         */
        private const val SPLASH_TIMEOUT_MS = 2_000L

        /**
         * How much longer, once the profile is known, the splash waits for the start-up screen. Home settles
         * at once, so only a start on the last channel ever waits; on a 55k-channel playlist on the TCL that
         * took 2.2–3.3 s from launch, and a shorter wait showed Home for a moment before Live TV or the Guide.
         */
        private const val STARTUP_SETTLE_TIMEOUT_MS = 3_000L

        /** How long the icon of the launch image moves. */
        private const val LAUNCH_ICON_MS = 800L

        /** So long after the first picture of the app the launch image is gone, with the fade Android gives it. */
        private const val LAUNCH_LEAVES_MS = 200L
    }

    /**
     * False while the app has no destination to draw yet (active profile id unknown, or the
     * profile query has not returned on a cold start) — exactly the two `when` branches that used to
     * render a blank window. Latched true and never cleared, so a mid-session empty-profile window
     * during backup restore cannot bring the splash back; the foreground gate still refuses to
     * compose the shell until the loaded list and active-id check are valid.
     */
    @Volatile
    private var contentReady = false

    /**
     * Whether the shell has opened where the profile's start-up choice says (the TV Guide, Live TV, the
     * player...). The shell first composes on Home and applies that choice a moment later, so the splash
     * stays up until then and Home never flashes on the way. Owned by this activity, so a relaunch in a
     * process that is still alive waits again.
     */
    @Volatile
    private var startupSettled = false

    private val player: tv.own.owntv.player.OwnTVPlayer by inject()
    private val engines: tv.own.owntv.player.PlaybackEngines by inject()
    private val visibility: tv.own.owntv.core.player.PlaybackVisibilityWatch by inject()
    private val handOff: tv.own.owntv.features.pip.AppHandOff by inject()
    // Activity-scoped: the same instance Compose retrieves via koinViewModel() inside setContent.
    private val shellViewModel: ShellViewModel by viewModel()
    private val profilesViewModel: ProfilesViewModel by viewModel()
    // The sole locale authority (SharedPreferences-backed; see docs/internationalization.md 0b).
    private val localeStore: tv.own.owntv.core.i18n.LocaleStore by inject()
    private var pendingDeepLink by mutableStateOf<LauncherDeepLink?>(null)

    /** The introduction, which gets every key before the pages of the app while it is open. */
    private var introduction: IntroGate? = null
    private val introKeys = IntroKeys(
        intro = { introduction?.open },
        isRtl = { resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL },
        press = { key, isHeld -> introduction?.clock?.press(key, isHeld) },
    )

    /** Whether Android still shows its launch image; the introduction goes on from that. */
    private val launch = IntroLaunch()

    /** The pages over the app. While one is open every key is for that, and none gets to the app under it. */
    private val pages = PageLayer(this)

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val isDown = event.action == android.view.KeyEvent.ACTION_DOWN
        tv.own.owntv.ui.components.HeldKeys.seen(event)
        if (!introKeys.take(event.keyCode, isDown, event.repeatCount)) return giveKey(event)
        if (isDown) get<tv.own.owntv.ui.look.LookMotion>().keyPressed(window)
        return true
    }

    private fun giveKey(event: android.view.KeyEvent): Boolean = pages.take(event) ?: super.dispatchKeyEvent(event)

    /** The key that ended the introduction early does its work on the page that has the focus now. */
    private fun giveKeyToPage() {
        val code = introKeys.takePending() ?: return
        giveKey(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
        giveKey(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
    }

    /**
     * The launch image stays until its icon has come to rest, and then goes at once: the introduction has the same picture.
     * Android asks for this while the activity starts, so before it is known whether the introduction opens. From Android 12
     * on many televisions never call this and take the image away by themselves: see [launchImageGoes].
     */
    private fun leaveLaunchImageTo(splash: androidx.core.splashscreen.SplashScreen) = splash.setOnExitAnimationListener { image ->
        isLaunchImageOurs = true
        // From Android 12 on this is a time of the clock; before it there is no animation.
        val rest = if (introduction?.open == null || image.iconAnimationDurationMillis <= 0) 0L
        else image.iconAnimationStartMillis + image.iconAnimationDurationMillis - System.currentTimeMillis()
        image.view.postDelayed({
            image.remove()
            launch.left = introduction?.open != null
        }, rest.coerceIn(0L, LAUNCH_ICON_MS))
    }

    private var isLaunchImageOurs = false

    /** The window is drawn from here on. When the image is not handed over within a moment, Android has taken it away. */
    private fun launchImageGoes() {
        window.decorView.postDelayed({ if (!isLaunchImageOurs && launch.left == null) launch.left = introduction?.open != null }, LAUNCH_LEAVES_MS)
    }

    /**
     * Wrap the Activity base with the selected locale so its own `Resources` resolve correctly —
     * Application wrapping alone leaves the Activity wrong, because
     * `ActivityThread.createBaseContextForActivity` never derives from the Application object
     * (see docs/internationalization.md 0b, "Both Application and Activity must wrap").
     */
    override fun attachBaseContext(newBase: android.content.Context) {
        val tag = tv.own.owntv.core.i18n.LocaleStore.from(newBase).readBlocking()
        super.attachBaseContext(tv.own.owntv.core.i18n.AppLocale.wrap(newBase, tag))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingDeepLink = LauncherDeepLink.parse(intent.data)
        Log.d(TAG, "onNewIntent deepLinkHost=${intent.data?.host} deepLinkType=${pendingDeepLink?.javaClass?.simpleName ?: "none"}")
    }

    /**
     * Left the app — Home, another app, exited, logged out, the picture-in-picture window closed, or the
     * television switched off while this activity kept running: stop playback and free the demuxer cache +
     * decoder buffers — holding them while invisible got the process LMK-killed on real TVs. Every engine:
     * mpv, the Live engine (its audio must stop too), each Multiview tile and the hero. The relock first: it
     * reads what is playing before the engines free it.
     *
     * Back: bring back what was freed — a VOD restored paused at its position, a live channel re-tuned to
     * the live edge — so Play resumes instead of sitting on a dead stream. No-op on a fresh launch. Not
     * before the relock check is done: what it found sealed must not come back first.
     */
    private val onVisibility: (Boolean) -> Unit = { visible ->
        if (visible) shellViewModel.afterSealCheck { engines.onAppForegrounded() }
        else { shellViewModel.relockCategories(); engines.onAppBackgrounded() }
    }

    override fun onStop() {
        super.onStop()
        // A picture-in-picture window only pauses the activity, so playback there never reaches this.
        if (!isChangingConfigurations) visibility.activityStopped()
        handOff.onActivityStopped()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onDestroy() {
        visibility.removeListener(onVisibility)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        handOff.onActivityResumed()
    }

    /** Every screen this activity opens (a trailer in YouTube, a system settings page) is a hand-off. */
    override fun startActivity(intent: Intent, options: Bundle?) {
        tv.own.owntv.features.pip.startAsHandOff(intent) { super.startActivity(it, options) }
    }

    override fun onStart() {
        super.onStart()
        // Paired with onStop (see [onVisibility]); notably the TV screensaver, which kicks in during a long pause.
        visibility.activityStarted()
        // Staleness-based auto refresh on resume (interval modes only — STARTUP is cold-start only). The
        // ViewModel throttles this internally so a quick toggle doesn't re-run the check.
        shellViewModel.checkAutoRefresh(includeStartup = false)
    }

    /**
     * Probe the database before anything touches it. Room opens lazily, so a failed migration would
     * otherwise surface as a random crash inside whichever coroutine queried first — and with the
     * destructive fallback gone that crash would repeat on every launch. Opening it here, on a
     * worker thread with a bounded wait, turns that into a deterministic recovery screen.
     *
     * On a healthy install this is a version check on an already-migrated file: milliseconds, and it
     * is work the first query would have done anyway. A timeout is treated as "healthy" so a slow
     * device never sits on a blank window.
     */
    private fun probeDatabase(): String? {
        var error: String? = null
        val worker = Thread {
            // Core configures a SQLiteDriver, and `openHelper` throws outright
            // once one is set. Opening a connection is what this probe was always really doing —
            // forcing Room to run the migration chain now rather than inside the first query.
            runCatching {
                kotlinx.coroutines.runBlocking {
                    get<tv.own.owntv.core.database.OwnTVDatabase>().useWriterConnection { }
                }
            }.onFailure { error = it.message ?: it.javaClass.simpleName }
        }
        worker.start()
        worker.join(DB_PROBE_TIMEOUT_MS)
        if (error != null) Log.e(TAG, "database probe failed: $error")
        return error
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Must be installed BEFORE super.onCreate() per the library's contract. It also applies
        // postSplashScreenTheme (Theme.OwnTV), so the activity ends up in the same theme as before.
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        tv.own.owntv.features.pip.PictureInPictureWindow.attach(this, get())
        // The window only pauses the activity, so onStop's relock never runs while it is open: going into
        // it is leaving the app, and a channel from a category the PIN opened stops there too.
        addOnPictureInPictureModeChangedListener {
            if (it.isInPictureInPictureMode) shellViewModel.relockCategories()
            pages.isHidden = it.isInPictureInPictureMode
        }
        visibility.addListener(onVisibility)
        val createdAt = SystemClock.uptimeMillis()
        val splashDeadline = createdAt + SPLASH_TIMEOUT_MS
        var readyAt = 0L
        @Suppress("DEPRECATION")
        val isMadeAgain = lastNonConfigurationInstance != null
        splash.setKeepOnScreenCondition {
            val now = SystemClock.uptimeMillis()
            // A database migration can run for a minute or more; its own screen explains the wait.
            val keeps = when {
                DatabaseUpgrade.running.value -> false
                !contentReady -> now < splashDeadline
                // The introduction goes on from the icon as it is when that has come to rest.
                introduction?.open != null -> now < createdAt + LAUNCH_ICON_MS
                else -> {
                    if (readyAt == 0L) readyAt = now
                    // Then until the shell is on the start-up screen, so Home does not flash first.
                    !startupSettled && now < readyAt + STARTUP_SETTLE_TIMEOUT_MS
                }
            }
            if (!keeps) launchImageGoes()
            keeps
        }
        pendingDeepLink = LauncherDeepLink.parse(intent.data)
        val mayIntroduce = pendingDeepLink == null && get<tv.own.owntv.ui.look.LookPreferences>().introductionSeen < LOOK_INTRODUCTION
        if (mayIntroduce && !isMadeAgain) leaveLaunchImageTo(splash) else launch.left = false
        Log.d(TAG, "onCreate deepLinkHost=${intent.data?.host} deepLinkType=${pendingDeepLink?.javaClass?.simpleName ?: "none"}")
        val dbError = probeDatabase()
        if (dbError != null) {
            contentReady = true // the recovery screen IS the destination — don't hold the splash over it
            startupSettled = true
            setContent {
                tv.own.owntv.features.recovery.DatabaseRecoveryScreen(
                    message = dbError,
                    onRetry = { recreate() },
                    onResetData = {
                        // Explicit, twice-confirmed user choice — the only thing that clears a
                        // database SQLite refuses to open. Never automatic: automatic deletion was a real bug once.
                        runCatching { deleteDatabase(tv.own.owntv.core.database.OwnTVDatabase.NAME) }
                        finishAffinity()
                    },
                )
            }
            return
        }
        Perf.stamp("db-probed") // main thread was blocked here: everything above is pre-composition
        // Made here and not in the first composition, so the list of profiles is asked for while that is still to come.
        // Not before the probe: a database that does not open would crash the app in that question.
        val viewModel = shellViewModel
        val profilesVm = profilesViewModel
        setContent {
            // First composition pass — splits "process start → Compose is running" from
            // "Compose is running → the destination's data arrived".
            // Deliberately a Unit-returning remember: the point is the side effect happening DURING
            // the first composition pass. LaunchedEffect/SideEffect would run after it and measure
            // something else.
            @Suppress("RememberReturnType")
            remember { Perf.stamp("first-composition"); Unit }

            // Only a migration still running after a second gets the screen, so a quick one does not flash it.
            val migrating by DatabaseUpgrade.running.collectAsState()
            val showMigration by produceState(false, migrating) { value = false; if (migrating) { kotlinx.coroutines.delay(1_000); value = true } }
            if (migrating && showMigration) {
                tv.own.owntv.features.recovery.DatabaseMigrationScreen()
                return@setContent
            }

            // Hold the screen on while video is actually playing, so the TV screensaver doesn't
            // start mid-channel/episode; released when paused/stopped (then the screensaver is fine).
            // Buffering counts as playing: the screensaver timer runs from the last remote press, so
            // releasing for a one-second rebuffer deep into a film started the screensaver at once.
            val playing by player.isPlaying.collectAsStateWithLifecycle()
            val buffering by player.buffering.collectAsStateWithLifecycle()
            val failed by player.error.collectAsStateWithLifecycle()
            val keepAwake = (playing || buffering) && failed == null
            LaunchedEffect(keepAwake) {
                if (keepAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }

            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val accent by viewModel.accent.collectAsStateWithLifecycle()
            val customAccent by viewModel.customAccent.collectAsStateWithLifecycle()
            val look by org.koin.compose.koinInject<tv.own.owntv.ui.look.LookPreferences>().choice.collectAsStateWithLifecycle()
            val uiZoomPercent by viewModel.uiZoomPercent.collectAsStateWithLifecycle()
            val fontCustomization by viewModel.fontCustomization.collectAsStateWithLifecycle()
            val animationLevel by viewModel.animationLevel.collectAsStateWithLifecycle()
            // Animations Off also stills the launch screen. Android shows it before the app runs, so the
            // choice can only be handed over for the next launch, and only from Android 13 on.
            LaunchedEffect(animationLevel) {
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    val still = animationLevel == tv.own.owntv.core.theme.AnimationLevel.OFF
                    splashScreen.setSplashScreenTheme(
                        if (still) stillLaunchTheme(tv.own.owntv.core.brand.AppIconSwitcher.applied(this@MainActivity)) else 0,
                    )
                }
            }
            val avatarId by viewModel.avatarId.collectAsStateWithLifecycle()
            val avatarPath by viewModel.avatarPath.collectAsStateWithLifecycle()
            val profileName by viewModel.profileName.collectAsStateWithLifecycle()
            val sourceSummary by viewModel.sourceSummary.collectAsStateWithLifecycle()
            val playlists by viewModel.playlists.collectAsStateWithLifecycle()
            val activePlaylistId by viewModel.activePlaylistId.collectAsStateWithLifecycle()
            val weather by viewModel.weather.collectAsStateWithLifecycle()
            val weatherFahrenheit by viewModel.weatherFahrenheit.collectAsStateWithLifecycle()
            // Not read here: another section is the business of the shell, and of the parts of it that show the section.
            val selectedSection = viewModel.selectedSection.collectAsStateWithLifecycle()
            val visibleSections by viewModel.visibleSections.collectAsStateWithLifecycle()
            val activeProfileId by viewModel.activeProfileId.collectAsStateWithLifecycle()
            val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()

            val profileState by profilesVm.profileState.collectAsStateWithLifecycle()
            val profiles = (profileState as? tv.own.owntv.features.profiles.ProfileLoadState.Loaded)?.profiles.orEmpty()
            val profilesLoaded = profileState is tv.own.owntv.features.profiles.ProfileLoadState.Loaded
            // Activity-scoped gate/session state: configuration-only retention through the Activity's
            // ViewModelStore. Survives recreation (font scale, dark mode, a script-family language
            // switch) but is cleared on process death — an authentication result must never be restored
            // after a kill-and-restore, so there is deliberately no SavedStateHandle / rememberSaveable
            // (see docs/internationalization.md, "The profile gate: configuration-only retention").
            val gateSession: ProfileGateSessionViewModel = koinViewModel()
            val authenticatedProfileId = gateSession.authenticatedProfileId
            val addingProfile = gateSession.addingProfile
            val switchProfileRequested = gateSession.switchProfileRequested
            // The active id and the Room list are separate asynchronous streams. Neither one is a
            // launch decision by itself: an id >= 0 can point at a locked profile that Room has not
            // emitted yet, and a loaded empty list can be a restore/recovery window. The shell stays
            // out of the composition until the list is Loaded and the gate decision is complete.
            val loadedProfileId = activeProfileId
            val activeProfileKnown = loadedProfileId != null &&
                (loadedProfileId < 0L || profiles.any { it.id == loadedProfileId })
            // Authentication is profile-bound. Invalidate the old session before a changed active id
            // can become a shell destination (profile deletion, backup restore, or another writer).
            LaunchedEffect(loadedProfileId) {
                gateSession.invalidateIfNotProfile(loadedProfileId)
            }
            LaunchedEffect(loadedProfileId != null) {
                if (loadedProfileId != null) Perf.stamp("profile-id-loaded")
            }
            val shouldShowProfileGate = profilesLoaded && tv.own.owntv.features.profiles.profileGateRequired(profiles)
            // Keep the pure launch policy in the actual composition path as well as in its unit
            // tests. The policy checks the Room list, active-id membership, and authentication as
            // one decision; a future branch must not accidentally make the shell depend on only
            // one of the asynchronous inputs again.
            val gateRequired = shouldShowProfileGate || switchProfileRequested
            val authenticatedForActiveProfile = loadedProfileId != null &&
                authenticatedProfileId == loadedProfileId
            val shellReady = tv.own.owntv.features.profiles.shellMayCompose(
                profileState = profileState,
                activeProfileId = loadedProfileId,
                authenticatedProfileId = authenticatedProfileId,
                gateRequired = gateRequired,
            )
            // Back from a user-requested switch returns to the shell (the cold-start gate exits the app).
            BackHandler(enabled = switchProfileRequested && !addingProfile) {
                gateSession.cancelSwitchProfileRequest(loadedProfileId)
            }
            LaunchedEffect(profilesLoaded) {
                if (profilesLoaded) Perf.stamp("profiles-loaded")
            }
            val destinationReady = loadedProfileId != null && profilesLoaded
            // The introduction goes before all of that: the background is of the television, not of a profile.
            val lookPreferences = org.koin.compose.koinInject<tv.own.owntv.ui.look.LookPreferences>()
            val autoAccent by lookPreferences.automaticAccent.collectAsStateWithLifecycle()
            val introGate = rememberSaveable(saver = IntroGate.Saver) { IntroGate() }
            introduction = introGate
            if (destinationReady) introGate.decide(isFirst = loadedProfileId < 0L && profiles.isEmpty()) {
                introductionOpens(
                    lookPreferences.introductionSeen, isUpgrading = DatabaseUpgrade.running.value, hasLink = pendingDeepLink != null,
                    isPlaying = shellViewModel.playerMode.value != PlayerMode.NONE || get<tv.own.owntv.features.pip.PictureInPicture>().inWindow.value,
                )
            }
            val introSituation = introGate.situation
            val opensWithIntro = introSituation == IntroSituation.UPDATE || introSituation == IntroSituation.FIRST
            var introReady by remember { mutableStateOf(false) }
            // Who follows a link wants that, and not a question. It comes back at the next start.
            LaunchedEffect(pendingDeepLink) {
                if (pendingDeepLink != null) {
                    introGate.open?.leave()
                    introGate.clock?.wake()
                }
            }
            // A profile or PIN gate is the destination itself; the shell's start-up choice comes after it.
            LaunchedEffect(destinationReady, shellReady, opensWithIntro) {
                if (destinationReady && (!shellReady || opensWithIntro)) startupSettled = true
            }
            LaunchedEffect(destinationReady, opensWithIntro, introReady) {
                if (destinationReady && !contentReady && (!opensWithIntro || introReady)) {
                    contentReady = true
                    Perf.stamp("destination-ready") // splash hand-off — the number startup work moves
                }
            }

            // "Refresh on startup" — re-sync sources once the active profile is known.
            LaunchedEffect(activeProfileId) {
                if ((activeProfileId ?: -1L) >= 0L) viewModel.checkAutoRefresh(includeStartup = true)
            }

            OwnTVTheme(
                themeMode = themeMode,
                accent = accent,
                systemInDarkTheme = isSystemInDarkTheme(),
                customAccent = customAccent,
                automaticAccent = autoAccent,
                animationLevel = animationLevel,
                mainFontFamily = fontCustomization.mainFamily,
                popupFontFamily = fontCustomization.popupFamily,
                popupFontSizePercent = fontCustomization.popupFontSizePercent,
                popupSizePercent = fontCustomization.popupSizePercent,
                look = look,
            ) {
                val base = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(
                        base.density * UiZoom.factor(uiZoomPercent),
                        base.fontScale * UiFontScale.factor(fontCustomization.sizePercent),
                    ),
                    LocalUiFontScaleFactor provides UiFontScale.factor(fontCustomization.sizePercent),
                ) {
                    // Wrap the shell in the locale locals (LocalResources/LocalContext/
                    // LocalConfiguration/LocalLayoutDirection) for the currently selected locale, and
                    // trigger the single documented Activity.recreate() across a script-family switch.
                    // Same-script switches apply instantly here. See docs/internationalization.md 0b.
                    tv.own.owntv.core.i18n.LocalizedContent(localeStore) {
                    // No page color here: every branch paints the page itself, once, so the moving picture is not covered.
                    val introGoals = remember { IntroGoals() }
                    val intro = introSituation?.let {
                        val end = when {
                            it == IntroSituation.SETTINGS -> IntroEnd.SETTINGS
                            loadedProfileId == null || loadedProfileId < 0L || !activeProfileKnown -> IntroEnd.SETUP
                            gateRequired && !authenticatedForActiveProfile -> IntroEnd.PROFILES
                            else -> rememberProfileEnd(loadedProfileId)
                        }
                        rememberIntroduction(introGate, introGoals, end, visibleSections)
                    }
                    PagesOver(pages) { Box(Modifier.fillMaxSize().lookKeys().onPlaced { introGoals.root = it }) {
                        // First, so everything else lies on top of it.
                        tv.own.owntv.ui.look.LookMotionSurface()
                        if (intro != null) IntroBehind(intro)
                        val profile = activeProfileId
                        CompositionLocalProvider(LocalIntroGoals provides introGoals) {
                        IntroApp(intro) {
                        when {
                            // The active id or the list of profiles is still loading.
                            profile == null || !profilesLoaded -> Box(Modifier.fillMaxSize().stageBackground())
                            // Adding a profile from the gate → onboard the new profile.
                            addingProfile -> Onboarding(
                                firstRun = false,
                                onDone = { profileId -> gateSession.completeAddingProfile(profileId) },
                                onCancel = { gateSession.cancelAddingProfile() },
                                modifier = Modifier.fillMaxSize().profileArrival(startupSettled && intro == null),
                            )
                            // First run (no profile yet) → full onboarding.
                            profile < 0L -> Onboarding(
                                firstRun = true,
                                onDone = { profileId -> gateSession.authenticateProfile(profileId) },
                                onCancel = {},
                                modifier = Modifier.fillMaxSize(),
                            )
                            // A loaded list that does not contain the persisted active id is also
                            // recovery/onboarding, never permission to enter OwnTVShell. This covers
                            // both an empty restore window and a stale id left by an interrupted restore.
                            !activeProfileKnown -> Onboarding(
                                firstRun = false,
                                onDone = { profileId -> gateSession.authenticateProfile(profileId) },
                                onCancel = {},
                                modifier = Modifier.fillMaxSize(),
                            )
                            // Run 2+ (or a single locked profile): "Who's watching?" — choose a profile or add one.
                            // Also opens when the sidebar avatar is single-clicked (switchProfileRequested),
                            // which is the only way to switch when there's a single unpinned profile.
                            gateRequired && !authenticatedForActiveProfile -> ProfileGate(
                                onEnter = { profileId -> gateSession.authenticateProfile(profileId) },
                                onAddProfile = { gateSession.startAddingProfile() },
                                modifier = Modifier.fillMaxSize().profileArrival(startupSettled && intro == null),
                            )
                            shellReady -> OwnTVShell(
                                section = selectedSection,
                                visibleSections = visibleSections,
                                onSelectSection = viewModel::selectSection,
                                themeMode = themeMode,
                                uiZoomPercent = uiZoomPercent,
                                onSetZoom = viewModel::setUiZoom,
                                fontCustomization = fontCustomization,
                                onSetFontCustomization = viewModel::setFontCustomization,
                                avatarId = avatarId,
                                onSetAvatar = viewModel::setAvatar,
                                avatarPath = avatarPath,
                                onSetCustomAvatar = { file -> viewModel.setCustomAvatar(file) },
                                onClearCustomAvatar = viewModel::clearCustomAvatar,
                                profileName = profileName,
                                sourceSummary = sourceSummary,
                                playlists = playlists,
                                activePlaylistId = activePlaylistId,
                                onSelectPlaylist = viewModel::setActivePlaylist,
                                weatherInfo = weather,
                                weatherFahrenheit = weatherFahrenheit,
                                activeProfileId = activeProfileId,
                                pendingDeepLink = pendingDeepLink,
                                onDeepLinkConsumed = { pendingDeepLink = null },
                                isOffline = !isOnline,
                                onExitApp = { finish() },
                                onStartupSettled = {
                                    startupSettled = true
                                    introGate.open?.appIsReady()
                                    introGate.clock?.wake()
                                },
                                onOpenIntroduction = introGate::openFromSettings,
                                onSwitchProfile = {
                                    // Stop playback and return to the "Who's watching?" gate — no app restart.
                                    tv.own.owntv.features.profiles.stopPlaybackForProfileGate(shellViewModel, engines)
                                    // Force the gate open even with a single unpinned profile (cold-start gate would
                                    // skip it). requestSwitchProfile() clears the active profile
                                    // authentication and raises the request.
                                    gateSession.requestSwitchProfile()
                                },
                                modifier = Modifier.fillMaxSize().profileArrival(startupSettled && intro == null),
                            )
                            // No unexpected combination of asynchronous state may fall through to
                            // the shell. The known loading/onboarding/gate cases are above; a blank
                            // frame is safer than rendering protected content if a new state is added.
                            else -> Box(Modifier.fillMaxSize().stageBackground())
                        }
                        } // end IntroApp
                        }
                        if (intro != null) {
                            IntroductionScreen(
                                intro, introGoals, launch,
                                remember(profileName, avatarId, avatarPath, opensWithIntro) {
                                    if (introSituation == IntroSituation.FIRST) ExamplePerson() else ExamplePerson(profileName, avatarId, avatarPath)
                                },
                                onReady = { introReady = true },
                            )
                            LaunchedEffect(intro.intro) {
                                snapshotFlow { intro.intro.mode == Introduction.Mode.OVER }.first { it }
                                // The page has the focus from this picture on.
                                withFrameNanos { }
                                giveKeyToPage()
                                snapshotFlow { intro.intro.isGone }.first { it }
                                introGate.close()
                            }
                        }
                    } }
                    } // end LocalizedContent
                }
            }
        }
    }
}

/** Only draw the incoming screen. A profile switch must never retain a picture of the previous profile. */
@Composable
private fun Modifier.profileArrival(enabled: Boolean): Modifier {
    val ms = pageMotionMs(PageMotion.LIST_MS)
    var arriving by remember { mutableStateOf(enabled && ms > 0) }
    if (!arriving) return this
    val progress = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(ms) {
        glide(ms) { progress.floatValue = it }
        arriving = false
    }
    return graphicsLayer {
        alpha = PageMotion.START + (1f - PageMotion.START) * progress.floatValue
    }
}
