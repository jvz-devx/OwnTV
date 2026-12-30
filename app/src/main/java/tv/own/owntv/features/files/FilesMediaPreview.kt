package tv.own.owntv.features.files

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.ThumbnailUtils
import android.os.Build
import android.provider.MediaStore
import androidx.collection.LruCache
import android.util.Size
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tv.own.owntv.core.files.AudioDetails
import tv.own.owntv.core.files.AudioTags
import tv.own.owntv.core.files.LocalFile
import tv.own.owntv.core.files.LocalFileKind

internal data class FilesMediaDetails(
    val durationMs: Long?,
    val width: Int?,
    val height: Int?,
    val hasSubtitles: Boolean,
)

/**
 * App-wide bounded cache for My Files thumbnails (12 MB) and probed media details, kept across
 * screen teardown while a video plays. Cleared on memory pressure via [forgetFilesMediaPreviews].
 */
internal class FilesMediaPreviewStore(maxBytes: Int = MAX_THUMBNAIL_BYTES) {
    internal class Thumbnail(val bitmap: Bitmap?)

    internal val thumbnails = object : LruCache<LocalFile, Thumbnail>(maxBytes) {
        override fun sizeOf(key: LocalFile, value: Thumbnail): Int = value.bitmap?.allocationByteCount ?: 4096
    }
    internal val details = LruCache<LocalFile, FilesMediaDetails>(64)

    fun clear() {
        thumbnails.evictAll()
        details.evictAll()
    }

    fun trimToHalf() {
        thumbnails.trimToSize(thumbnails.maxSize() / 2)
    }

    companion object {
        const val MAX_THUMBNAIL_BYTES = 12 * 1024 * 1024
        val shared = FilesMediaPreviewStore()
    }
}

/** Lets go of cached My Files thumbnails and media details when the system is short of memory. */
internal fun forgetFilesMediaPreviews(half: Boolean = false) {
    if (half) FilesMediaPreviewStore.shared.trimToHalf() else FilesMediaPreviewStore.shared.clear()
}

/** Thumbnail reads are limited to visible tiles and share the app's bounded cache. */
/** [http] is the app's shared client, so online cover lookups follow the user's proxy and DNS. */
/** [serverArtwork] loads a server's picture of a remote entry (Jellyfin); a remote file is never opened for a thumbnail. */
internal class FilesMediaPreview(
    private val http: okhttp3.OkHttpClient,
    private val store: FilesMediaPreviewStore = FilesMediaPreviewStore.shared,
    private val serverArtwork: suspend (String) -> Bitmap? = { null },
) {
    private val folderArtwork = Mutex()
    private val onlineArtwork = Mutex()

    suspend fun audioArtwork(
        context: Context,
        tags: AudioTags,
        folderCover: LocalFile?,
        online: Boolean,
    ): Bitmap? {
        val local = tags.artwork ?: folderCover?.let { cover ->
            folderArtwork.withLock {
                val cached = store.thumbnails.get(cover)
                if (cached != null) cached.bitmap else {
                    AudioDetails.artwork(context, tags, cover.location, online = false, http = http)
                        .also { store.thumbnails.put(cover, FilesMediaPreviewStore.Thumbnail(it)) }
                }
            }
        }
        if (local != null || !online || tags.artist == null || tags.album == null) return local
        // Skip briefly visible tiles and let a preceding tile populate the shared cache.
        delay(350)
        return onlineArtwork.withLock { AudioDetails.artwork(context, tags, null, online = true, http = http) }
    }

    suspend fun thumbnail(file: LocalFile): Bitmap? {
        file.artworkUrl?.let { url ->
            store.thumbnails.get(file)?.let { return it.bitmap }
            return serverArtwork(url).also { store.thumbnails.put(file, FilesMediaPreviewStore.Thumbnail(it)) }
        }
        if (file.remote || (file.kind != LocalFileKind.VIDEO && file.kind != LocalFileKind.AUDIO)) return null
        store.thumbnails.get(file)?.let { return it.bitmap }
        return withContext(reader) {
            store.thumbnails.get(file)?.let { return@withContext it.bitmap }
            val bitmap = readOrNull {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val dimensions = Size(400, 225)
                    if (file.kind == LocalFileKind.VIDEO) {
                        ThumbnailUtils.createVideoThumbnail(File(file.location), dimensions, null)
                    } else {
                        ThumbnailUtils.createAudioThumbnail(File(file.location), dimensions, null)
                    }
                } else if (file.kind == LocalFileKind.VIDEO) {
                    @Suppress("DEPRECATION")
                    ThumbnailUtils.createVideoThumbnail(file.location, MediaStore.Video.Thumbnails.MINI_KIND)
                } else {
                    null
                }
            }
            store.thumbnails.put(file, FilesMediaPreviewStore.Thumbnail(bitmap))
            bitmap
        }
    }

    suspend fun details(file: LocalFile): FilesMediaDetails? {
        if (file.kind != LocalFileKind.VIDEO && file.kind != LocalFileKind.AUDIO) return null
        if (file.remote) return FilesMediaDetails(file.durationMs, null, null, false)
        store.details.get(file)?.let { return it }
        return withContext(reader) {
            val result = readOrNull {
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(file.location)
                    val tracks = List(extractor.trackCount, extractor::getTrackFormat)
                    val video = tracks.firstOrNull {
                        it.containsKey(MediaFormat.KEY_WIDTH) && it.containsKey(MediaFormat.KEY_HEIGHT)
                    }
                    val duration = tracks.filter { it.containsKey(MediaFormat.KEY_DURATION) }
                        .maxOfOrNull { it.getLong(MediaFormat.KEY_DURATION) }
                    FilesMediaDetails(
                        duration?.takeIf { it > 0 }?.div(1000),
                        video?.getInteger(MediaFormat.KEY_WIDTH),
                        video?.getInteger(MediaFormat.KEY_HEIGHT),
                        tracks.any {
                            when (it.getString(MediaFormat.KEY_MIME)) {
                                MediaFormat.MIMETYPE_TEXT_CEA_608, MediaFormat.MIMETYPE_TEXT_CEA_708,
                                MediaFormat.MIMETYPE_TEXT_SUBRIP, MediaFormat.MIMETYPE_TEXT_VTT -> true
                                else -> false
                            }
                        },
                    )
                } finally {
                    extractor.release()
                }
            } ?: FilesMediaDetails(null, null, null, false)
            store.details.put(file, result)
            result
        }
    }

    private companion object {
        val reader = Dispatchers.IO.limitedParallelism(2)
    }

    private inline fun <T> readOrNull(read: () -> T): T? = try {
        read()
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IllegalStateException) {
        null
    } catch (_: SecurityException) {
        null
    }
}
