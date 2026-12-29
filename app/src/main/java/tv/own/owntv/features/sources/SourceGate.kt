package tv.own.owntv.features.sources

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.EventListener
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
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
    private val http: OkHttpClient,
) {
    val enabled get() = preferences.enabled

    fun online(): Boolean = connectivity.isOnlineNow()

    /**
     * Whether the server of [streamUrl] can be reached now. Android takes a minute or more to see that the internet is
     * gone, and a switch in that time only leaves a channel that would have come back by itself. This opens a
     * connection and closes it without asking for anything, so the provider counts no stream.
     */
    suspend fun reaches(streamUrl: String, source: SourceEntity?): Boolean {
        // A portal's channel has a command and not an address. Then it is the portal that counts.
        val address = streamUrl.toHttpUrlOrNull() ?: source?.url?.toHttpUrlOrNull() ?: return true
        var met = false
        val client = http.newBuilder()
            // A connection kept from before would say yes without looking.
            .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
            .callTimeout(REACH_MS, TimeUnit.MILLISECONDS)
            .eventListener(object : EventListener() {
                override fun secureConnectStart(call: Call) { met = true; call.cancel() }
                override fun connectEnd(call: Call, inetSocketAddress: java.net.InetSocketAddress, proxy: java.net.Proxy, protocol: Protocol?) { met = true; call.cancel() }
            })
            .build()
        return suspendCancellableCoroutine { waiting ->
            val call = client.newCall(Request.Builder().url(address.newBuilder("/")!!.build()).head().build())
            waiting.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = waiting.resume(met)
                override fun onResponse(call: Call, response: Response) { response.close(); waiting.resume(true) }
            })
        }
    }

    /** May a stream from [source] replace one from the playlist [failedSourceId]? */
    fun mayOpen(source: SourceEntity?, failedSourceId: Long): Boolean = source != null && SourceChoice.mayOpen(
        source = source,
        open = streams.openOn(source.id),
        downloadHoldsIt = downloads.holdsOnlyStream(source.id),
        instead = source.id == failedSourceId,
    )

    private companion object {
        const val REACH_MS = 2_500L
    }
}
