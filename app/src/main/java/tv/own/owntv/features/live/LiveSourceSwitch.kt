package tv.own.owntv.features.live

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.live.ChannelVersion
import tv.own.owntv.features.sources.LiveSources
import tv.own.owntv.features.sources.SourceChoice
import tv.own.owntv.features.sources.SourceMessage
import tv.own.owntv.features.sources.SourceReach
import tv.own.owntv.features.sources.StopCounter
import tv.own.owntv.features.sources.SwitchReason
import tv.own.owntv.player.LivePreviewEngine
import tv.own.owntv.player.LiveTuneController
import tv.own.owntv.player.OwnTVPlayer
import tv.own.owntv.player.PlaybackFailure
import tv.own.owntv.ui.format.providerName

/**
 * Goes to another version of a live channel when the one on screen really does not work: the engines have given up on
 * it, or it stops again and again. The channel the user chose stays the channel everywhere else. The list, zapping,
 * favourites and history never hear of the version that stands in for it.
 *
 * It only works during a visit: from a full-screen tune ([begin]) until the player is left, or shows something that is
 * not live ([end]). A preview, Multiview and catch-up have none.
 */
class LiveSourceSwitch(
    private val scope: CoroutineScope,
    private val live: LiveTuneController,
    private val exo: LivePreviewEngine,
    private val mpv: OwnTVPlayer,
    private val sources: LiveSources,
    private val host: Host,
) {
    interface Host {
        /** The picture is behind live. Another version could not go on from there. */
        val rewound: Boolean

        /** False once the user has zapped on, also before that channel starts to open. */
        fun isOn(channel: ChannelEntity): Boolean
        suspend fun mayWatch(channel: ChannelEntity): Boolean
        suspend fun sourceOf(channel: ChannelEntity): SourceEntity?
    }

    /** One stay on the channel [chosen] by the user. Each version gets one turn in it. */
    data class Visit(
        val chosen: ChannelEntity,
        val tried: Set<Long>,
        /** What plays instead of it; null while [chosen] itself does. */
        val standIn: ChannelVersion? = null,
        /** The channel watched before this visit. The controller only remembers the version before this one. */
        val previous: ChannelEntity? = null,
        val reason: SwitchReason = SwitchReason.DID_NOT_OPEN,
        /** The user took an engine by hand. What fails then is that engine, so the channel stays. */
        val byHand: Boolean = false,
        /** Nothing more to try: the error is for the user. */
        val settled: Boolean = false,
        /** There are other versions, but none that is certain enough. */
        val offersSources: Boolean = false,
    ) {
        val playing: ChannelEntity get() = standIn?.channel ?: chosen
    }

    private val _visit = MutableStateFlow<Visit?>(null)
    val visit: StateFlow<Visit?> = _visit.asStateFlow()

    private val _switched = MutableSharedFlow<SourceMessage>(extraBufferCapacity = 1)

    /** Another version plays, and this is what to say about it. */
    val switched: SharedFlow<SourceMessage> = _switched.asSharedFlow()

    /** An error now is not the last word yet: the player keeps its waiting ring until this is false. */
    val looking: StateFlow<Boolean> = combine(_visit, sources.gate.enabled) { visit, on -> on && visit != null && !visit.settled && !visit.byHand }
        .stateIn(scope, SharingStarted.Eagerly, false)

    private val stops = StopCounter()
    private var hasPlayed = false
    private var announced = true

    // The versions that stood in, with the channel they stood in for: "previous channel" then finds that one.
    private val stoodInFor = object : LinkedHashMap<Long, ChannelEntity>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ChannelEntity>?) = size > REMEMBERED
    }

    init {
        scope.launch { failures().collectLatest { failed -> if (failed == null) recovered() else onFailure(failed) } }
        scope.launch { stalls().collectLatest { stalled -> if (stalled) onStall() } }
        scope.launch { playing().collectLatest { (_, plays) -> if (plays) onPlaying() } }
    }

    /** The user opened [channel] full screen. [fromSources] is a pick in the Sources list, which goes on with the same visit. */
    fun begin(channel: ChannelEntity, fromSources: Boolean = false) {
        val before = _visit.value
        stoodInFor.remove(channel.id)
        stops.clear()
        hasPlayed = false
        announced = true
        _visit.value = Visit(
            chosen = channel,
            tried = (if (fromSources) before?.tried.orEmpty() else emptySet()) + channel.id,
            previous = before?.previous?.takeIf { before.chosen.id == channel.id },
        )
    }

    fun end() { _visit.value = null }

    fun engineChosenByHand() { _visit.value = _visit.value?.copy(byHand = true) }

    /** The channel the user watched before this one, from what the controller remembers: never a stand-in. */
    fun previousOf(remembered: ChannelEntity?): ChannelEntity? {
        val channel = remembered?.let { stoodInFor[it.id] ?: it }
        val visit = _visit.value ?: return channel
        return if (channel?.id == visit.chosen.id) visit.previous else channel
    }

    /** What went wrong, and with which version: the same failure of the next one is a new one. */
    private data class Failed(val failure: PlaybackFailure, val channelId: Long, val onExo: Boolean)

    private fun failures(): Flow<Failed?> =
        combine(_visit, live.liveOnExo, live.waitingForEngine, exo.error, mpv.error) { visit, onExo, waiting, exoError, mpvError ->
            val failure = if (onExo) exoError else mpvError
            if (visit == null || waiting || failure == null) null else Failed(failure, visit.playing.id, onExo)
        }.distinctUntilChanged()

    private fun stalls(): Flow<Boolean> =
        combine(_visit, live.liveOnExo, live.waitingForEngine, exo.stalledSinceMs, mpv.buffering) { visit, onExo, waiting, since, buffering ->
            visit != null && !waiting && if (onExo) since != null else buffering
        }.distinctUntilChanged()

    private fun playing(): Flow<Pair<Long, Boolean>> =
        combine(_visit, live.liveOnExo, live.waitingForEngine, exoPlays(), mpvPlays()) { visit, onExo, waiting, onExoNow, onMpvNow ->
            (visit?.playing?.id ?: NONE) to (visit != null && !waiting && if (onExo) onExoNow else onMpvNow && mpv.isLiveContent)
        }.distinctUntilChanged()

    // Both engines also call themselves playing while a stream is only wanted. These are the signs of a picture or sound.
    private fun exoPlays(): Flow<Boolean> = combine(exo.state, exo.isPlaying) { state, plays -> plays && state == LivePreviewEngine.State.PLAYING }
    private fun mpvPlays(): Flow<Boolean> = combine(mpv.playbackStarted, mpv.isPlaying) { started, plays -> started && plays }

    /** The error went away: the engine found the channel again by itself, or it is being opened again. */
    private fun recovered() {
        val visit = _visit.value ?: return
        if (visit.settled || visit.offersSources) _visit.value = visit.copy(settled = false, offersSources = false)
    }

    private suspend fun onPlaying() {
        delay(REALLY_PLAYS_MS)
        hasPlayed = true
        val visit = _visit.value ?: return
        val now = visit.standIn ?: return
        if (announced) return
        announced = true
        val before = sources.rankOf(visit.chosen)
        _switched.tryEmit(SourceMessage(providerName(visit.chosen.name).name, visit.reason, SourceMessage.quality(now.qualityRank, before), sources.placeOf(now, visit.chosen)))
    }

    private suspend fun onFailure(failed: Failed) {
        val visit = _visit.value ?: return
        val raw = (if (failed.onExo) exo.errorInfo else mpv.errorInfo).value?.raw
        val reach = SourceChoice.reach(failed.failure, raw)
        if (host.rewound || reach == SourceReach.NOWHERE || !sources.gate.online()) return settle(offer = false)
        if (!sources.gate.enabled.value || visit.byHand) return settle(offer = true)
        // An engine can show an error for a moment on its way to the next attempt.
        delay(SETTLE_MS)
        if (!switch(if (hasPlayed) SwitchReason.KEPT_STOPPING else SwitchReason.DID_NOT_OPEN, reach)) settle(offer = true)
    }

    private suspend fun onStall() {
        if (!hasPlayed || !wantsToPlay()) return
        delay(StopCounter.COUNTS_AFTER_MS)
        if (!stops.tooMany(android.os.SystemClock.elapsedRealtime())) delay(StopCounter.ENDLESS_MS - StopCounter.COUNTS_AFTER_MS)
        val visit = _visit.value ?: return
        val providerAskedToWait = live.liveOnExo.value && exo.providerBackOff.value != null
        if (visit.byHand || !sources.gate.enabled.value || host.rewound || providerAskedToWait || !wantsToPlay() || !sources.gate.online()) return
        // Without another version the engine keeps trying, as it always did.
        if (!switch(SwitchReason.KEPT_STOPPING, SourceReach.ANYWHERE)) stops.clear()
    }

    /** False while the user has paused. */
    private fun wantsToPlay(): Boolean = if (live.liveOnExo.value) exo.playRequested else mpv.playRequested

    private suspend fun settle(offer: Boolean) {
        val visit = _visit.value ?: return
        _visit.value = visit.copy(settled = true, offersSources = false)
        if (!offer) return
        val others = runCatching { withTimeoutOrNull(LOOK_MS) { sources.hasOthers(visit.chosen) } }.getOrNull() == true
        val now = _visit.value ?: return
        if (others && now.settled && now.chosen.id == visit.chosen.id) _visit.value = now.copy(offersSources = true)
    }

    /** Starts the next certain version; false when there is none. */
    private suspend fun switch(reason: SwitchReason, reach: SourceReach): Boolean {
        val visit = _visit.value ?: return false
        val next = withTimeoutOrNull(LOOK_MS) {
            sources.next(visit.chosen, visit.playing, visit.tried, reason, reach)
                .firstOrNull { host.mayWatch(it.channel) && sources.gate.reaches(it.channel.streamUrl, host.sourceOf(it.channel)) }
        } ?: return false
        val source = host.sourceOf(next.channel)
        if (_visit.value != visit || !host.isOn(visit.chosen)) return true // the user went on meanwhile
        // Read before the start below, which makes the version that failed the previous channel.
        val previous = if (visit.standIn == null && visit.previous == null) previousOf(live.previousChannel.value) else visit.previous
        stops.clear()
        hasPlayed = false
        announced = false
        stoodInFor[next.channel.id] = visit.chosen
        _visit.value = visit.copy(standIn = next, tried = visit.tried + next.channel.id, previous = previous, reason = reason)
        // The player keeps showing the name, number and logo of the channel the user chose.
        val shown = next.channel.copy(name = visit.chosen.name, number = visit.chosen.number, logoUrl = visit.chosen.logoUrl)
        live.launch { start(shown, source) }
        return true
    }

    private companion object {
        const val NONE = -1L
        const val REMEMBERED = 32
        const val SETTLE_MS = 1_500L
        const val REALLY_PLAYS_MS = 1_500L

        /** Looking for another version takes a moment. An error is not held back longer than this. */
        const val LOOK_MS = 5_000L
    }
}
