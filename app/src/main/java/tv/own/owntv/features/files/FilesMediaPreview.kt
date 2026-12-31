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
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tv.own.owntv.core.files.AudioDetails
import tv.own.owntv.core.files.AudioTags
import tv.own.owntv.core.files.FilePlaceKind
import tv.own.owntv.core.files.LocalFile
import tv.own.owntv.core.files.LocalFileKind

internal data class FilesMediaDetails(
    val durationMs: Long?,
    val width: Int?,
    val height: Int?,
    val hasSubtitles: Boolean,
)

/**
 * Bounded LRU cache with a monotonic generation counter so an in-flight read started before
 * [clear], [remove], or [removeMatching] cannot repopulate stale entries after invalidation.
 */
internal class VersionedPreviewCache<K : Any, V : Any>(
    maxSize: Int,
    private val sizeOfValue: (V) -> Int = { 1 },
) {
    private val lock = Any()
    private val gen = AtomicLong(0L)
    private val lru = object : LruCache<K, V>(maxSize) {
        override fun sizeOf(key: K, value: V): Int = sizeOfValue(value).coerceAtLeast(1)
    }

    val generation: Long get() = gen.get()

    fun get(key: K): V? = synchronized(lock) { lru.get(key) }

    /** Stores [value] only if no invalidation occurred since [expectedGeneration] was read. */
    fun putIfCurrent(expectedGeneration: Long, key: K, value: V): Boolean = synchronized(lock) {
        if (gen.get() != expectedGeneration) return false
        lru.put(key, value)
        true
    }

    fun remove(key: K) = synchronized(lock) {
        gen.incrementAndGet()
        lru.remove(key)
    }

    fun removeMatching(predicate: (K) -> Boolean) = synchronized(lock) {
        gen.incrementAndGet()
        val snapshot = lru.snapshot()
        for (key in snapshot.keys) {
            if (predicate(key)) lru.remove(key)
        }
    }

    fun clear() = synchronized(lock) {
        gen.incrementAndGet()
        lru.evictAll()
    }

    fun trimToHalf() = synchronized(lock) {
        lru.trimToSize(lru.maxSize() / 2)
    }
}

/**
 * App-wide bounded cache for successful My Files thumbnails (12 MB) and probed media details, kept
 * across screen teardown while a video plays. Failures are never stored here; entries are cleared
 * on memory pressure, file deletion, volume removal, profile switch, or server changes.
 */
internal class FilesMediaPreviewStore(maxBytes: Int = MAX_THUMBNAIL_BYTES) {
    internal val thumbnails = VersionedPreviewCache<LocalFile, Bitmap>(maxBytes) { it.allocationByteCount }
    internal val details = VersionedPreviewCache<LocalFile, FilesMediaDetails>(64)

    private val scopeLock = Any()
    private var lastProfileId: Long? = null
    private val remoteSignatures = HashMap<FilePlaceKind, Set<String>>()

    fun clear() {
        thumbnails.clear()
        details.clear()
    }

    fun trimToHalf() {
        thumbnails.trimToHalf()
    }

    fun invalidate(file: LocalFile) {
        thumbnails.remove(file)
        details.remove(file)
    }

    fun invalidateWhere(predicate: (LocalFile) -> Boolean) {
        thumbnails.removeMatching(predicate)
        details.removeMatching(predicate)
    }

    fun invalidateUnder(prefix: String) {
        val normalized = prefix.trimEnd('/')
        if (normalized.isEmpty()) return
        val slash = normalized + '/'
        invalidateWhere { file ->
            file.location == normalized || file.location.startsWith(slash)
        }
    }

    /** Clears cached previews whenever the active profile changes, even across screen teardown. */
    fun syncProfile(profileId: Long) {
        val changed = synchronized(scopeLock) {
            val prev = lastProfileId
            lastProfileId = profileId
            if (prev != null && prev != profileId) {
                remoteSignatures.clear()
                true
            } else {
                false
            }
        }
        if (changed) clear()
    }

    /** Invalidates remote previews for [kind] when a server is removed or its endpoint changes. */
    fun syncRemoteServers(kind: FilePlaceKind, signature: Set<String>) {
        val changed = synchronized(scopeLock) {
            val prev = remoteSignatures[kind]
            remoteSignatures[kind] = signature
            prev != null && prev != signature
        }
        if (changed) {
            invalidateWhere { file ->
                when (kind) {
                    FilePlaceKind.JELLYFIN -> file.isJellyfin
                    FilePlaceKind.WEBDAV -> file.remote && !file.isJellyfin
                    FilePlaceKind.DEVICE -> !file.remote
                }
            }
        }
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

/** Drops cached preview and details for one deleted or replaced file. */
internal fun forgetFilesMediaPreview(file: LocalFile) = FilesMediaPreviewStore.shared.invalidate(file)

/** Drops cached previews and details under a removed storage volume or folder prefix. */
internal fun forgetFilesMediaPreviewsUnder(prefix: String) = FilesMediaPreviewStore.shared.invalidateUnder(prefix)

/**
 * Thumbnail and media-details reader limited to visible tiles. Shares successful results in [store]
 * and keeps failures local to one screen visit so reopening or retrying after reconnect reads fresh.
 *
 * [http] is the app's shared client, so online cover lookups follow the user's proxy and DNS.
 * [serverArtwork] loads a server's picture of a remote entry (Jellyfin); a remote file is never
 * opened for a thumbnail.
 */
internal class FilesMediaPreview(
    private val http: okhttp3.OkHttpClient,
    private val store: FilesMediaPreviewStore = FilesMediaPreviewStore.shared,
    private val probeDetails: suspend (LocalFile) -> FilesMediaDetails? = ::probeLocalMediaDetails,
    private val serverArtwork: suspend (String) -> Bitmap? = { null },
) {
    private val folderArtwork = Mutex()
    private val onlineArtwork = Mutex()
    private val failedThumbnails = Collections.synchronizedSet(HashSet<LocalFile>())
    private val failedFolderArt = Collections.synchronizedSet(HashSet<LocalFile>())
    private val failedDetails = Collections.synchronizedSet(HashSet<LocalFile>())

    /** Clears per-visit failure markers (e.g. on Retry or folder refresh). */
    fun clearVisitFailures() {
        failedThumbnails.clear()
        failedFolderArt.clear()
        failedDetails.clear()
    }

    suspend fun audioArtwork(
        context: Context,
        tags: AudioTags,
        folderCover: LocalFile?,
        online: Boolean,
    ): Bitmap? {
        val local = tags.artwork ?: folderCover?.let { cover ->
            folderArtwork.withLock {
                store.thumbnails.get(cover)?.let { return@withLock it }
                if (cover in failedFolderArt) return@withLock null
                val gen = store.thumbnails.generation
                val decoded = AudioDetails.artwork(context, tags, cover.location, online = false, http = http)
                if (decoded != null) store.thumbnails.putIfCurrent(gen, cover, decoded)
                else failedFolderArt += cover
                decoded
            }
        }
        if (local != null || !online || tags.artist == null || tags.album == null) return local
        // Skip briefly visible tiles and let a preceding tile populate the shared cache.
        delay(350)
        return onlineArtwork.withLock { AudioDetails.artwork(context, tags, null, online = true, http = http) }
    }

    suspend fun thumbnail(file: LocalFile): Bitmap? {
        file.artworkUrl?.let { url ->
            store.thumbnails.get(file)?.let { return it }
            if (file in failedThumbnails) return null
            val gen = store.thumbnails.generation
            val bitmap = serverArtwork(url)
            if (bitmap != null) store.thumbnails.putIfCurrent(gen, file, bitmap)
            else failedThumbnails += file
            return bitmap
        }
        if (file.remote || (file.kind != LocalFileKind.VIDEO && file.kind != LocalFileKind.AUDIO)) return null
        store.thumbnails.get(file)?.let { return it }
        if (file in failedThumbnails) return null
        return withContext(reader) {
            store.thumbnails.get(file)?.let { return@withContext it }
            if (file in failedThumbnails) return@withContext null
            val gen = store.thumbnails.generation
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
            if (bitmap != null) store.thumbnails.putIfCurrent(gen, file, bitmap)
            else failedThumbnails += file
            bitmap
        }
    }

    suspend fun details(file: LocalFile): FilesMediaDetails? {
        if (file.kind != LocalFileKind.VIDEO && file.kind != LocalFileKind.AUDIO) return null
        if (file.remote) return FilesMediaDetails(file.durationMs, null, null, false)
        store.details.get(file)?.let { return it }
        if (file in failedDetails) return EmptyDetails
        return withContext(reader) {
            store.details.get(file)?.let { return@withContext it }
            if (file in failedDetails) return@withContext EmptyDetails
            val gen = store.details.generation
            val probed = probeDetails(file)
            if (probed != null) {
                store.details.putIfCurrent(gen, file, probed)
                probed
            } else {
                failedDetails += file
                EmptyDetails
            }
        }
    }

    private companion object {
        val reader = Dispatchers.IO.limitedParallelism(2)
        val EmptyDetails = FilesMediaDetails(null, null, null, false)
    }
}

private fun probeLocalMediaDetails(file: LocalFile): FilesMediaDetails? = readOrNull {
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
