package tv.own.owntv.ui.components

import coil3.ComponentRegistry
import coil3.PlatformContext
import coil3.network.CacheStrategy
import coil3.network.ConnectivityChecker
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.Options
import okhttp3.Call

/** How every picture of the app is asked for: one after another on the screen, not again when it just [failed], over [client]. */
internal fun ComponentRegistry.Builder.addPictureLoading(
    failed: FailedPictures,
    online: () -> Boolean,
    connectivityChecker: (PlatformContext) -> ConnectivityChecker = ::ConnectivityChecker,
    client: () -> Call.Factory,
) {
    add(PictureTurnsInterceptor())
    add(FailedPicturesInterceptor(failed, online))
    add(OkHttpNetworkFetcherFactory(callFactory = client, cacheStrategy = { PicturesFromDisk }, connectivityChecker = connectivityChecker))
}

/**
 * Coil also keeps the answer "there is no picture here" (404, 410) on the disk. Dead logos are then known at once after
 * a start, but for as long as it is there a picture that came back stays hidden. So after a few days the server is asked
 * again, and also when the clock was wrong when the answer came in.
 */
private object PicturesFromDisk : CacheStrategy by CacheStrategy.DEFAULT {
    private const val NOT_MODIFIED = 304

    /** Not one day: who watches every evening would then wait for every dead logo again nearly every evening. */
    private const val FAILURE_COUNTS_MS = 3 * 24 * 60 * 60_000L

    override suspend fun read(cacheResponse: NetworkResponse, networkRequest: NetworkRequest, options: Options): CacheStrategy.ReadResult {
        val isPicture = cacheResponse.code in 200..299 || cacheResponse.code == NOT_MODIFIED
        val age = System.currentTimeMillis() - cacheResponse.responseMillis
        return if (isPicture || age in 0..FAILURE_COUNTS_MS) CacheStrategy.DEFAULT.read(cacheResponse, networkRequest, options)
        else CacheStrategy.ReadResult(networkRequest)
    }
}
