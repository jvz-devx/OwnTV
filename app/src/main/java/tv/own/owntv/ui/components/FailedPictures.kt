package tv.own.owntv.ui.components

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import coil3.intercept.Interceptor
import coil3.network.HttpException
import coil3.request.ErrorResult
import coil3.request.ImageResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.UnknownHostException

/**
 * Picture addresses that failed a moment ago. Large playlists are full of dead logo addresses, and each one
 * was asked for again every time its row came on screen, with a blank tile until the answer was in.
 *
 * Only an answer that will be the same next time is kept: the picture is gone (404, 410), or its server does
 * not exist. A timeout, a refused connection or a server that is busy says nothing about the next try.
 */
internal class FailedPictures(private val now: () -> Long = SystemClock::elapsedRealtime) {

    /** Address to the moment it may be tried again; the one looked at longest ago goes first. */
    private val retryAt = object : LinkedHashMap<String, Long>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, Long>) = size > MAX_ADDRESSES
    }

    operator fun contains(address: String?): Boolean {
        if (address == null) return false
        return synchronized(retryAt) {
            val at = retryAt[address] ?: return false
            (now() < at).also { if (!it) retryAt.remove(address) }
        }
    }

    /** Offline no server can be found, so then nothing is kept; [online] is only asked when it matters. */
    fun note(address: String, error: Throwable, online: () -> Boolean) {
        val keepMs = when {
            error is HttpException && error.response.code in GONE -> GONE_MS
            error is UnknownHostException && online() -> NO_SERVER_MS
            else -> return
        }
        synchronized(retryAt) { retryAt[address] = now() + keepMs }
    }

    fun clear() = synchronized(retryAt) { retryAt.clear() }

    /** Another network, or the same one back: what could not be found before may be there now. */
    fun clearOnReconnect(context: Context) {
        runCatching {
            context.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) = clear()
                },
            )
        }
    }

    companion object {
        /** The app's own. [ChannelLogoTile] reads it, so a dead logo shows its fallback from the first frame. */
        val shared by lazy { FailedPictures() }

        private const val MAX_ADDRESSES = 2_000
        private val GONE = setOf(404, 410)
        private const val GONE_MS = 10 * 60_000L

        /** Short: a name server that stumbles gives the same error as a server that does not exist. */
        private const val NO_SERVER_MS = 60_000L
    }
}

/** Answers for an address in [failed] at once, and notes the ones that fail now. */
internal class FailedPicturesInterceptor(
    private val failed: FailedPictures,
    private val online: () -> Boolean,
) : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val address = (chain.request.data as? String)?.takeIf { it.startsWith("http", ignoreCase = true) }
            ?: return chain.proceed()
        if (address in failed) return ErrorResult(chain.request.error(), chain.request, FailedBefore)
        val result = chain.proceed()
        if (result is ErrorResult) {
            // Requests run on the main thread up to here, and asking for the network is a call to the system.
            withContext(Dispatchers.IO) { failed.note(address, result.throwable, online) }
        }
        return result
    }

    private object FailedBefore : IOException("this picture failed a moment ago") {
        private fun readResolve(): Any = FailedBefore
    }
}
