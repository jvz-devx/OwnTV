package tv.own.owntv.features.episodes

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import tv.own.owntv.core.network.ConnectivityObserver
import tv.own.owntv.core.player.PlaybackVisibilityWatch
import tv.own.owntv.core.sync.EpgActivityTracker
import tv.own.owntv.core.sync.LibraryLoading
import tv.own.owntv.core.sync.SyncActivityTracker
import tv.own.owntv.player.LiveEnginePool
import tv.own.owntv.player.LivePreviewEngine
import tv.own.owntv.player.OwnTVPlayer

/**
 * When there is room for small work in the background: the app is on screen and online, no playlist or guide is being
 * read, and nothing is loading in a player. A film or channel that plays is no reason to wait, or it would never come
 * to anything on a television. A film that has yet to start, or that stalled, is.
 */
class QuietMoments(
    private val catalog: SyncActivityTracker,
    private val guide: EpgActivityTracker,
    private val library: LibraryLoading,
    private val connectivity: ConnectivityObserver,
    private val visibility: PlaybackVisibilityWatch,
    private val player: OwnTVPlayer,
    private val live: LivePreviewEngine,
    private val multiview: LiveEnginePool,
) {
    /** Comes back at the first such moment. */
    suspend fun await() {
        while (!isQuiet()) delay(RETRY_MS)
    }

    private suspend fun isQuiet(): Boolean =
        visibility.visible && catalog.active.value.isEmpty() && guide.active.value.isEmpty() &&
            !(player.hasActiveStream && player.buffering.value) && !live.buffering.value &&
            live.state.value != LivePreviewEngine.State.LOADING && !multiview.inUse.value &&
            connectivity.isOnlineNow() && library.titles.first() == 0

    private companion object {
        const val RETRY_MS = 10_000L
    }
}
