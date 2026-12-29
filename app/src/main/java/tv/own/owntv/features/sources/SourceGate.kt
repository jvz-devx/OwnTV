package tv.own.owntv.features.sources

import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.download.DownloadWatchGuard
import tv.own.owntv.core.live.OpenStreamRegistry
import tv.own.owntv.core.network.ConnectivityObserver

/** What a switch to another source depends on besides the names: the setting, the internet and the connections. */
class SourceGate(
    private val preferences: SourceSwitchPreferences,
    private val connectivity: ConnectivityObserver,
    private val streams: OpenStreamRegistry,
    private val downloads: DownloadWatchGuard,
) {
    val enabled get() = preferences.enabled

    fun online(): Boolean = connectivity.isOnlineNow()

    /** May a stream from [source] replace one from the playlist [failedSourceId]? */
    fun mayOpen(source: SourceEntity?, failedSourceId: Long): Boolean = source != null && SourceChoice.mayOpen(
        source = source,
        open = streams.openOn(source.id),
        downloadHoldsIt = downloads.holdsOnlyStream(source.id),
        instead = source.id == failedSourceId,
    )
}
