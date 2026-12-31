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
 * Coil also keeps the answer "there is no picture here" (404, 410) on the disk, and then gives that for as long as it is
 * there. [FailedPictures] decides when such an address may be tried again, so then the server is really asked.
 */
private object PicturesFromDisk : CacheStrategy by CacheStrategy.DEFAULT {
    private const val NOT_MODIFIED = 304

    override suspend fun read(cacheResponse: NetworkResponse, networkRequest: NetworkRequest, options: Options): CacheStrategy.ReadResult =
        if (cacheResponse.code in 200..299 || cacheResponse.code == NOT_MODIFIED) CacheStrategy.DEFAULT.read(cacheResponse, networkRequest, options)
        else CacheStrategy.ReadResult(networkRequest)
}
