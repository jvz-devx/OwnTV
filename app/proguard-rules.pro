# OwnTV release keep rules (R8). Each rule guards a runtime lookup that R8 can't see
# statically — trim only with a full on-device regression (sync, both engines, backup).

# --- Crash reports: keep readable stack traces (mapping.txt still needed for names) ---
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# --- libmpv JNI: native code resolves MPVLib and its event callbacks by name ---
-keep class dev.jdtech.mpv.** { *; }

# --- WorkManager: workers are re-instantiated by FQCN string (KoinWorkerFactory matches
#     workerClassName against ::class.java.name, and WorkManager persists the name in its DB
#     across app updates) ---
-keep class * extends androidx.work.ListenableWorker

# --- Room: Room.getGeneratedImplementation() derives this exact class name and loads it
#     reflectively. Keep the generated database entry point in optimized release builds. ---
-keep class tv.own.owntv.core.database.OwnTVDatabase_Impl { *; }

# --- Enums: kept by name, except the ones listed here. ---
#     DataStore prefs, the database, backup JSON ("t" = MediaType.name), the companion page, WorkManager
#     data and saved screen state round-trip through Enum.name, valueOf and entries. Renaming one of
#     those would silently reset settings and break old backups, so a new enum is kept without anyone
#     having to think of it.
#     The ones below only say what the app is doing right now. In the compiled code nothing asks for
#     their name, valueOf, toString or ordinal (a `when` aside), and none is put in a Bundle. R8 may turn
#     them into plain numbers. Take a line out when an enum starts to be stored, sent or put in
#     rememberSaveable (that is why setup.Step and SportsSettingsPage are not here).
-keep enum !tv.own.owntv.core.backup.BackupContainer$Kind,
    !tv.own.owntv.core.backup.BackupManager$ImportMode,
    !tv.own.owntv.core.backup.UserDataResolver$Resolution,
    !tv.own.owntv.core.brand.PixelMark$Kind,
    !tv.own.owntv.core.categorylock.PinDoor,
    !tv.own.owntv.core.categorylock.SealedCategoryAction,
    !tv.own.owntv.core.companion.CompanionMode,
    !tv.own.owntv.core.content.MergedSort,
    !tv.own.owntv.core.content.SearchIntent,
    !tv.own.owntv.core.content.SearchKind,
    !tv.own.owntv.core.customize.BulkRenameSession$Screen,
    !tv.own.owntv.core.customize.MoveKind,
    !tv.own.owntv.core.customize.RenameRules$AutoLabel,
    !tv.own.owntv.core.customize.SpanSelector$Mode,
    !tv.own.owntv.core.download.DownloadStripKind,
    !tv.own.owntv.core.drm.DrmConfig$Scheme,
    !tv.own.owntv.core.files.FilePlaceKind,
    !tv.own.owntv.core.files.LocalFileKind,
    !tv.own.owntv.core.files.LyricsSource,
    !tv.own.owntv.core.i18n.HorizontalDirection,
    !tv.own.owntv.core.jellyfin.JellyfinProgressKind,
    !tv.own.owntv.core.launcher.LauncherContinuationKind,
    !tv.own.owntv.core.launcher.LauncherWatchNextType,
    !tv.own.owntv.core.live.CatchupPlayback$External,
    !tv.own.owntv.core.live.StreamPurpose,
    !tv.own.owntv.core.live.StreamRefusal,
    !tv.own.owntv.core.metadata.MetadataConfig$Tier,
    !tv.own.owntv.core.metadata.TmdbList,
    !tv.own.owntv.core.model.HeroKind,
    !tv.own.owntv.core.model.HlsSupport,
    !tv.own.owntv.core.player.ControlCluster,
    !tv.own.owntv.core.player.ControlHost,
    !tv.own.owntv.core.player.ManifestType,
    !tv.own.owntv.core.player.PlaybackVisibility$Change,
    !tv.own.owntv.core.player.PlayerControl,
    !tv.own.owntv.core.recording.HlsUnsupported$Reason,
    !tv.own.owntv.core.recording.RecordingJoin$Outcome,
    !tv.own.owntv.core.settings.ClockPart,
    !tv.own.owntv.core.settings.PanelSection,
    !tv.own.owntv.core.settings.SettingsRepository$ExternalPlayerSection,
    !tv.own.owntv.core.sports.StandingsColumn,
    !tv.own.owntv.core.sports.WatchMatcher$Hit,
    !tv.own.owntv.core.sports.model.RaceSession,
    !tv.own.owntv.core.storage.PickedFolder,
    !tv.own.owntv.core.storage.StorageAccess$RootKind,
    !tv.own.owntv.core.sync.SyncProgressPhase,
    !tv.own.owntv.core.sync.SyncScopeChoice,
    !tv.own.owntv.core.sync.TrendingActivityTracker$Stage,
    !tv.own.owntv.core.sync.local.AutoSyncRefusal,
    !tv.own.owntv.core.sync.local.LocalAutoSyncAuth$Verdict,
    !tv.own.owntv.core.sync.local.LocalAutoSyncServer$Route,
    !tv.own.owntv.core.sync.local.SyncDirection,
    !tv.own.owntv.core.timeshift.TimeshiftSession$Container,
    !tv.own.owntv.core.trending.AdvertisedQuality,
    !tv.own.owntv.features.autostart.AutoStartTrigger,
    !tv.own.owntv.features.customize.CustomizeOption,
    !tv.own.owntv.features.customize.RuleField,
    !tv.own.owntv.features.epg.PageAction,
    !tv.own.owntv.features.epg.ProgrammeTime,
    !tv.own.owntv.features.live.OkAction,
    !tv.own.owntv.features.live.RowMove,
    !tv.own.owntv.features.live.RowPart,
    !tv.own.owntv.features.live.SearchTool,
    !tv.own.owntv.features.look.GroupKind,
    !tv.own.owntv.features.look.LookKey,
    !tv.own.owntv.features.look.intro.IntroEnd,
    !tv.own.owntv.features.look.intro.IntroPage,
    !tv.own.owntv.features.look.intro.Introduction$Mode,
    !tv.own.owntv.features.look.intro.Introduction$Wait,
    !tv.own.owntv.features.more.LibraryPage,
    !tv.own.owntv.features.profiles.Source,
    !tv.own.owntv.features.settings.AddMode,
    !tv.own.owntv.features.settings.BackupError,
    !tv.own.owntv.features.settings.ChNavDialog,
    !tv.own.owntv.features.settings.DeleteSubtitlesViewModel$Section,
    !tv.own.owntv.features.settings.Dialog,
    !tv.own.owntv.features.settings.DoneKind,
    !tv.own.owntv.features.settings.FontEdit,
    !tv.own.owntv.features.settings.HomeSettingsViewModel$DevRebuildState,
    !tv.own.owntv.features.settings.PlayerButtonsDialog,
    !tv.own.owntv.features.settings.RecordingDialog,
    !tv.own.owntv.features.settings.SubEdit,
    !tv.own.owntv.features.settings.VideoGroup,
    !tv.own.owntv.features.setup.SourceKind,
    !tv.own.owntv.features.shell.MainSection,
    !tv.own.owntv.features.shell.components.SettingsDialog,
    !tv.own.owntv.features.sources.SameChannel$Kind,
    !tv.own.owntv.features.sources.SourceReach,
    !tv.own.owntv.features.sources.SwitchReason,
    !tv.own.owntv.features.subtitles.SubtitleSearchViewModel$UiState$ErrorKind,
    !tv.own.owntv.features.vod.GridMove,
    !tv.own.owntv.features.vod.WatchNextPace$Stage,
    !tv.own.owntv.features.watchback.DayPart,
    !tv.own.owntv.features.watchback.WatchbackColumn,
    !tv.own.owntv.player.ArchiveDropCheck$Action,
    !tv.own.owntv.player.AudioOutputKind,
    !tv.own.owntv.player.AudioRescue$Step,
    !tv.own.owntv.player.ExternalSubtitleSource,
    !tv.own.owntv.player.FilmWatchdog$Step,
    !tv.own.owntv.player.FrozenPictureLadder$Rung,
    !tv.own.owntv.player.HeroPreviewEngine$State,
    !tv.own.owntv.player.InterlaceState,
    !tv.own.owntv.player.LiveLadder$Rung,
    !tv.own.owntv.player.LiveStartRungs$Rung,
    !tv.own.owntv.player.LiveStreamQuirks$ResponseStart,
    !tv.own.owntv.player.LiveTuneController$TimeshiftStart,
    !tv.own.owntv.player.MediaKind,
    !tv.own.owntv.player.OwnTVPlayer$HttpRefusal,
    !tv.own.owntv.player.OwnTVPlayer$LadderRung,
    !tv.own.owntv.player.PlaybackSession$FocusPolicy,
    !tv.own.owntv.player.PlaybackSession$FocusReaction,
    !tv.own.owntv.player.PlayerOkOutcome,
    !tv.own.owntv.player.SkipAction,
    !tv.own.owntv.player.SleepTimer$EndKind,
    !tv.own.owntv.player.StartFailureLadder$Rung,
    !tv.own.owntv.player.StreamEngine,
    !tv.own.owntv.player.StreamEngineMode,
    !tv.own.owntv.player.StreamHdrMode,
    !tv.own.owntv.player.StreamInfoLabel,
    !tv.own.owntv.player.StreamRoute,
    !tv.own.owntv.player.TrackLabelKind,
    !tv.own.owntv.ui.components.BrowseMode,
    !tv.own.owntv.ui.components.UnwantedKey,
    !tv.own.owntv.ui.look.LookLightState,
    !tv.own.owntv.ui.look.LookPace,
    !tv.own.owntv.ui.look.LookScreen,
    !tv.own.owntv.ui.look.LookStillness,
    !tv.own.owntv.ui.theme.ThemeMode,
    tv.own.owntv.** { *; }

# --- Kotlin checks every parameter that may not be null, again at every call. Kotlin itself never
#     passes a null there. Java and native code that call in (media3, mpv, SMB, WebView, Android) were
#     gone through one by one; a null from there still ends in the same NullPointerException, one line
#     later. Only this check: `!!` and what Java gives back are still checked, because code catches those.
#     -processkotlinnullchecks remove would take them away as well. ---
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    public static void checkNotNullParameter(java.lang.Object, java.lang.String);
}
