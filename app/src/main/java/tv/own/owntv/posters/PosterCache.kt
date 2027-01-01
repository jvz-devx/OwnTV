package tv.own.owntv.posters

import coil3.disk.DiskCache
import java.io.File
import java.io.IOException
import okio.Path.Companion.toOkioPath

/** A successful search with no unique match has a null URL. No entry means we should try again. */
internal data class PosterMatch(val url: String?, val savedAt: Long) {
    fun fresh(now: Long): Boolean {
        val days = if (url == null) 7 else 30
        return now - savedAt in 0 until days * 86_400_000L
    }
}

/**
 * Small, disposable index of search answers. Coil's existing image cache owns the actual pictures.
 * Keep this index out of the catalogue, backups and the TMDB cache. DiskCache hashes the keys.
 */
internal class PosterCache(directory: File, private val now: () -> Long = System::currentTimeMillis) {
    private val disk = DiskCache.Builder().directory(directory.toOkioPath()).maxSizeBytes(192L * 1024).build()
    private val recent = object : LinkedHashMap<String, PosterMatch>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, PosterMatch>) = size > 256
    }

    @Synchronized
    operator fun get(query: PosterQuery): PosterMatch? {
        val key = query.key
        recent[key]?.let { if (it.fresh(now())) return it else recent.remove(key) }
        return try {
            disk.openSnapshot(key)?.use { snapshot ->
                val savedAt = disk.fileSystem.read(snapshot.metadata) { readLong() }
                val raw = disk.fileSystem.read(snapshot.data) { readUtf8() }
                val url = if (raw.isEmpty()) null else query.type.posterUrl(raw) ?: return null
                PosterMatch(url, savedAt).takeIf { it.fresh(now()) }?.also { recent[key] = it }
            }
        } catch (_: IOException) {
            null
        }
    }

    @Synchronized
    operator fun set(query: PosterQuery, url: String?) {
        val match = PosterMatch(url, now())
        recent[query.key] = match
        try {
            val edit = disk.openEditor(query.key) ?: return
            try {
                disk.fileSystem.write(edit.metadata) { writeLong(match.savedAt) }
                disk.fileSystem.write(edit.data) { writeUtf8(url.orEmpty()) }
                edit.commit()
            } catch (e: IOException) {
                runCatching { edit.abort() }
                throw e
            }
        } catch (_: IOException) {
            // A full cache partition must not hide a poster we just found.
        }
    }

    fun close() = disk.shutdown()
}
