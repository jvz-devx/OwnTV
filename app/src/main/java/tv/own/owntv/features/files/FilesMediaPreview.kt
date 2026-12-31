package tv.own.owntv.features.files

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.ThumbnailUtils
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.collection.LruCache
import java.io.File
import java.io.IOException
import java.util.Collections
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
 * The pictures and details already read, for as long as the page is there. Only what could be read:
 * what failed is remembered by [FilesMediaPreview], for one reading of a folder.
 */
internal class KeptPreviews {
    val pictures = object : LruCache<LocalFile, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: LocalFile, value: Bitmap): Int = value.allocationByteCount
    }
    val details = LruCache<LocalFile, FilesMediaDetails>(64)
}

/**
 * Reads the pictures and details of the visible tiles. There is a new one each time a folder is read, so what
 * failed is tried once per reading and again when the folder is opened anew; [kept] stays with the page.
 *
 * [http] is the app's shared client, so online cover lookups follow the user's proxy and DNS.
 * [serverArtwork] loads a server's picture of a remote entry (Jellyfin); a remote file is never opened for a thumbnail.
 */
internal class FilesMediaPreview(
    private val http: okhttp3.OkHttpClient,
    private val kept: KeptPreviews,
    private val serverArtwork: suspend (String) -> Bitmap? = { null },
) {
    private val folderArtwork = Mutex()
    private val onlineArtwork = Mutex()
    private val failedPictures = Collections.synchronizedSet(HashSet<LocalFile>())
    private val failedDetails = Collections.synchronizedSet(HashSet<LocalFile>())

    private fun keep(file: LocalFile, picture: Bitmap?): Bitmap? {
        if (picture != null) kept.pictures.put(file, picture) else failedPictures += file
        return picture
    }

    suspend fun audioArtwork(
        context: Context,
        tags: AudioTags,
        folderCover: LocalFile?,
        online: Boolean,
    ): Bitmap? {
        val local = tags.artwork ?: folderCover?.let { cover ->
            folderArtwork.withLock {
                kept.pictures.get(cover)?.let { return@withLock it }
                if (cover in failedPictures) return@withLock null
                keep(cover, AudioDetails.artwork(context, tags, cover.location, online = false, http = http))
            }
        }
        if (local != null || !online || tags.artist == null || tags.album == null) return local
        // Skip briefly visible tiles and let a preceding tile populate the shared cache.
        delay(350)
        return onlineArtwork.withLock { AudioDetails.artwork(context, tags, null, online = true, http = http) }
    }

    suspend fun thumbnail(file: LocalFile): Bitmap? {
        file.artworkUrl?.let { url ->
            kept.pictures.get(file)?.let { return it }
            return if (file in failedPictures) null else keep(file, serverArtwork(url))
        }
        if (file.remote || (file.kind != LocalFileKind.VIDEO && file.kind != LocalFileKind.AUDIO)) return null
        kept.pictures.get(file)?.let { return it }
        if (file in failedPictures) return null
        return withContext(reader) {
            kept.pictures.get(file)?.let { return@withContext it }
            if (file in failedPictures) return@withContext null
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
            keep(file, bitmap)
        }
    }

    suspend fun details(file: LocalFile): FilesMediaDetails? {
        if (file.kind != LocalFileKind.VIDEO && file.kind != LocalFileKind.AUDIO) return null
        if (file.remote) return FilesMediaDetails(file.durationMs, null, null, false)
        kept.details.get(file)?.let { return it }
        if (file in failedDetails) return NoDetails
        return withContext(reader) {
            kept.details.get(file)?.let { return@withContext it }
            if (file in failedDetails) return@withContext NoDetails
            val details = readDetails(file)
            if (details != null) kept.details.put(file, details) else failedDetails += file
            details ?: NoDetails
        }
    }

    private companion object {
        /** Shared, so a folder read again never has more than two files open at once. */
        val reader = Dispatchers.IO.limitedParallelism(2)
        val NoDetails = FilesMediaDetails(null, null, null, false)
    }
}

private fun readDetails(file: LocalFile): FilesMediaDetails? = readOrNull {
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
