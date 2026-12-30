package tv.own.owntv.features.settings

import java.net.URI
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.epg.EpgSource
import tv.own.owntv.core.epg.EpgSourceStore
import tv.own.owntv.core.model.SourceType
import tv.own.owntv.core.repository.EpgRepository

/*
 * A guide address that is only the address of the server. People type it in the phone form's guide field, next
 * to the same address of the playlist. A server answers it with a refusal, because the guide itself is at
 * `xmltv.php` with the login behind it. The playlist has that login, so the app can write the address itself.
 */

/** Whether [url] names a server and nothing on it: `https://tv.example.org`, with or without a port or a last slash. */
internal fun isServerOnly(url: String): Boolean {
    val address = serverUri(url) ?: return false
    return address.path.orEmpty().trim('/').isEmpty() && address.rawQuery == null && address.rawFragment == null && address.rawUserInfo == null
}

private fun serverUri(url: String): URI? {
    val text = url.trim()
    val full = if ("://" in text) text else "http://$text"
    return runCatching { URI(full) }.getOrNull()?.takeIf { it.host != null && it.scheme.lowercase() in setOf("http", "https") }
}

private fun sameServer(a: String, b: String): Boolean {
    val host = serverUri(a)?.host ?: return false
    return host.equals(serverUri(b)?.host, ignoreCase = true)
}

/**
 * The guide address made of [playlist]'s own login, on [playlist]'s own server; null when it has no such login.
 * [own] is [EpgRepository.guideUrl], which writes it for an Xtream playlist without a guide address.
 */
internal fun loginGuideAddress(playlist: SourceEntity, own: (SourceEntity) -> String?): String? = when (playlist.type) {
    SourceType.XTREAM -> if (playlist.username.isNullOrBlank() || playlist.password.isNullOrBlank()) null else own(playlist.copy(epgUrl = null))
    // The same server as an M3U link: get.php?username=…&password=…
    SourceType.M3U -> {
        val login = LIST_LOGIN.find(playlist.url.trim())
        val query = login?.groupValues?.get(2)?.split('&').orEmpty()
        val user = query.firstOrNull { it.startsWith("username=", ignoreCase = true) && it.length > "username=".length }
        val pass = query.firstOrNull { it.startsWith("password=", ignoreCase = true) && it.length > "password=".length }
        if (login == null || user == null || pass == null) null else "${login.groupValues[1]}/xmltv.php?$user&$pass"
    }
    else -> null
}

private val LIST_LOGIN = Regex("(?i)^(https?://.+)/get\\.php\\?(.+)$")

/** [playlist]'s guide addresses, [urls], with the full address where one is only [playlist]'s own server. */
internal fun fullGuideAddresses(playlist: SourceEntity, urls: List<String>, own: (SourceEntity) -> String?): List<String> =
    urls.map { url -> if (isServerOnly(url) && sameServer(url, playlist.url)) loginGuideAddress(playlist, own) ?: url else url }.distinct()

/**
 * The full address for [guide] when it has only a server's, or null to leave it as it is. The playlist it belongs
 * to is on the same server; with more of those, the one with the guide's name. On another server only the playlist
 * that has this very address in its guide field counts, and only when the guide never came in. A guide that works
 * is left alone, whatever its address.
 */
internal fun repairedGuideAddress(guide: EpgSource, playlists: List<SourceEntity>, own: (SourceEntity) -> String?): String? {
    if (!isServerOnly(guide.url) || (guide.lastSyncAt != null && guide.lastError == null)) return null
    val able = playlists.filter { loginGuideAddress(it, own) != null }.sortedByDescending { it.name == guide.name }
    val playlist = able.firstOrNull { sameServer(it.url, guide.url) }
        ?: able.firstOrNull { guide.lastSyncAt == null && it.epgUrl?.trim() == guide.url.trim() }
    return playlist?.let { loginGuideAddress(it, own) }
}

/** [EpgRepository.guideUrls] of [playlist], each a full address. */
fun EpgRepository.fullGuideUrls(playlist: SourceEntity): List<String> = fullGuideAddresses(playlist, guideUrls(playlist), ::guideUrl)

/**
 * Gives every guide in the list that has only a server's address its full one, and returns those. A guide whose
 * full address is in the list already stays as it is.
 */
suspend fun EpgSourceStore.repairAddresses(playlists: List<SourceEntity>, epgRepository: EpgRepository): List<EpgSource> {
    val guides = getAll()
    val known = guides.mapTo(mutableSetOf()) { it.url }
    return guides.mapNotNull { guide ->
        val url = repairedGuideAddress(guide, playlists, epgRepository::guideUrl)?.takeIf { known.add(it) } ?: return@mapNotNull null
        guide.copy(url = url, lastError = null).also { update(it) }
    }
}
