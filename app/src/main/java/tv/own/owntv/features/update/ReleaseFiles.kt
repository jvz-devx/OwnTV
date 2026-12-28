package tv.own.owntv.features.update

import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

/** What a release has for this device: the address of the APK, and the list of code to compile with it, if there is one. */
internal data class ReleaseFiles(val apk: String, val compileList: CompileList?)

internal data class CompileList(val url: String, val size: Long)

/**
 * The files of a [release] in GitHub's shape. Its APK for another processor is never taken. The list belongs to one APK
 * and has its name: `app.apk` has `app.android9.dm` for Android 9 to 11 and `app.android12.dm` for later ones, because
 * Android 12 reads another format. Android 8 knows no such list.
 */
internal fun releaseFiles(release: JSONObject, x86: Boolean, sdk: Int): ReleaseFiles? {
    val assets = release.optJSONArray("assets") ?: return null
    val files = (0 until assets.length()).mapNotNull(assets::optJSONObject).filter { it.optString("browser_download_url").isNotBlank() }
    val apk = files.firstOrNull { it.optString("name").let { name -> name.endsWith(".apk") && name.contains("x86_64", ignoreCase = true) == x86 } } ?: return null
    val format = when {
        sdk >= 31 -> "android12"
        sdk >= 28 -> "android9"
        else -> null
    }
    val name = apk.optString("name").removeSuffix(".apk")
    val list = format?.let { files.firstOrNull { file -> file.optString("name") == "$name.$it.dm" } }
    return ReleaseFiles(apk.optString("browser_download_url"), list?.let { CompileList(it.optString("browser_download_url"), it.optLong("size", 0)) })
}

/** Whether [file] is a list Android can read: it refuses the whole update for one it cannot. */
internal fun isCompileList(file: File): Boolean =
    runCatching { ZipFile(file).use { zip -> (zip.getEntry("primary.prof")?.size ?: 0) > 0 } }.getOrDefault(false)

/** Compares number by number: "1.10.0" is newer than "1.9.3", and "0.3.4-dev.7" than "0.3.4-dev.6". */
internal fun isNewerVersion(remote: String, local: String): Boolean {
    fun numbers(version: String) = version.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
    val a = numbers(remote)
    val b = numbers(local)
    for (i in 0 until maxOf(a.size, b.size)) {
        val order = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
        if (order != 0) return order > 0
    }
    return false
}
