package tv.own.owntv.features.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import tv.own.owntv.core.CoreBuildInfo
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.core.update.UpdateManager
import tv.own.owntv.core.update.UpdateManager.Failure
import tv.own.owntv.core.update.UpdateManager.State
import tv.own.owntv.core.update.UpdateManager.UpdateInfo
import java.io.File
import java.io.IOException

/**
 * Checks GitHub for a new version and installs it. It works as core's [UpdateManager], whose states it shares, and adds
 * one thing: with the APK it hands Android the list of code to compile (a .dm file beside the APK in the release).
 *
 * Without that list Android installs the app uncompiled and only compiles it days later, while the TV is idle. Until
 * then every page that opens for the first time stutters. With the list the app is compiled when it starts.
 * The list is a bonus: when it is missing, cannot be loaded or is refused, the update goes on without it.
 */
class AppUpdater(private val context: Context, private val client: OkHttpClient, private val settings: SettingsRepository) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()
    val currentVersion: String = CoreBuildInfo.versionName

    /** Of the release that was found last. */
    @Volatile private var files: ReleaseFiles? = null

    /** Android refused an update with the list in it. This session it goes without. */
    @Volatile private var listRefused = false
    @Volatile private var listSent = false
    private var isListening = false

    private class Refused(val failure: Failure, cause: Throwable? = null) : IOException(cause)

    fun check() {
        if (_state.value is State.Checking || _state.value is State.Downloading) return
        _state.value = State.Checking
        scope.launch {
            _state.value = try {
                val release = runCatching { JSONObject(latestRelease()) }.getOrElse { throw if (it is Refused || it is IOException) it else Refused(Failure.InvalidReleaseResponse, it) }
                val version = release.optString("tag_name").removePrefix("v")
                if (version.isBlank() || release.optJSONArray("assets") == null) throw Refused(Failure.InvalidReleaseResponse)
                val found = releaseFiles(release, x86 = Build.SUPPORTED_ABIS.firstOrNull() == "x86_64", sdk = Build.VERSION.SDK_INT) ?: throw Refused(Failure.NoCompatibleApk)
                files = found
                settings.recordUpdateCheck(System.currentTimeMillis())
                if (isNewerVersion(version, currentVersion)) State.Available(UpdateInfo(version, release.optString("body").take(NOTES_MAX), found.apk)) else State.UpToDate
            } catch (e: Exception) {
                Log.w(TAG, "update check failed: ${e.message}", e)
                State.Failed((e as? Refused)?.failure ?: Failure.CheckNetwork)
            }
        }
    }

    /** GitHub fails for a few seconds at a time with a 5xx; then it is asked again. Any other code would come back the same. */
    private suspend fun latestRelease(): String {
        val url = "https://api.github.com/repos/${CoreBuildInfo.releaseRepo}/releases/latest"
        var attempt = 0
        while (true) {
            val code = get(url, "application/vnd.github+json").use { if (it.isSuccessful) return it.body.string() else it.code }
            if (code !in 500..599 || attempt >= CHECK_RETRIES) throw Refused(Failure.CheckHttp(code))
            delay(CHECK_RETRY_MS * ++attempt)
        }
    }

    private fun get(url: String, accept: String? = null): Response =
        client.newCall(Request.Builder().url(url).header("User-Agent", "OwnTV").apply { accept?.let { header("Accept", it) } }.build()).execute()

    fun downloadAndInstall() {
        val info = (_state.value as? State.Available)?.info ?: return
        _state.value = State.Downloading(0)
        scope.launch {
            val folder = File(context.filesDir, "updates").apply { mkdirs() }
            val apk = File(folder, "owntv-update.apk")
            val list = File(folder, "owntv-update.dm")
            _state.value = try {
                download(info.apkUrl, apk)
                verify(apk)
                val hasList = !listRefused && files?.takeIf { it.apk == info.apkUrl }?.compileList?.let { downloadList(it, list) } == true
                install(apk, list.takeIf { hasList })
                State.Available(info) // so the question is still right when the user cancels
            } catch (e: Exception) {
                Log.w(TAG, "update failed: ${e.message}", e)
                State.Failed((e as? Refused)?.failure ?: Failure.DownloadNetwork, retryInfo = info)
            } finally {
                apk.delete()
                list.delete()
            }
        }
    }

    private fun download(url: String, to: File) {
        to.delete()
        get(url).use { response ->
            if (!response.isSuccessful) throw Refused(Failure.DownloadHttp(response.code))
            val total = response.body.contentLength()
            // Android makes its own copy, so there has to be room for two. A short write is otherwise refused without a reason.
            if (total > 0 && to.parentFile!!.usableSpace < total * 2) throw Refused(Failure.NotEnoughSpace(total * 2))
            var copied = 0L
            response.body.byteStream().use { input ->
                to.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        copied += n
                        if (total > 0) _state.value = State.Downloading((copied * 100 / total).toInt())
                    }
                }
            }
            if (copied == 0L) throw Refused(Failure.EmptyDownload)
            if (total > 0 && copied != total) throw Refused(Failure.DamagedDownload)
        }
    }

    /** True when the whole list is there. */
    private fun downloadList(file: CompileList, to: File): Boolean = runCatching {
        get(file.url).use { response ->
            if (!response.isSuccessful) return false
            to.outputStream().use { response.body.byteStream().copyTo(it) }
        }
        to.length() > 0 && (file.size <= 0 || to.length() == file.size) && isCompileList(to)
    }.onFailure { Log.w(TAG, "no list to compile: ${it.message}") }.getOrDefault(false)

    /** A damaged file, or that of another app, is refused by Android without a reason. */
    private fun verify(apk: File) {
        if (context.packageManager.getPackageArchiveInfo(apk.absolutePath, 0)?.packageName != context.packageName) throw Refused(Failure.DamagedDownload)
    }

    private fun install(apk: File, list: File?) {
        listen()
        listSent = list != null
        val installer = context.packageManager.packageInstaller
        try {
            val id = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
            installer.openSession(id).use { session ->
                // Android takes the list as that of the APK with the same name.
                session.add(apk, "base.apk")
                if (list != null) session.add(list, "base.dm")
                val answer = Intent(INSTALL_STATUS).setPackage(context.packageName)
                session.commit(PendingIntent.getBroadcast(context, 0, answer, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender)
            }
        } catch (e: IOException) {
            throw Refused(Failure.Install, e)
        }
    }

    private fun PackageInstaller.Session.add(file: File, name: String) = openWrite(name, 0, file.length()).use { output ->
        file.inputStream().use { it.copyTo(output) }
        fsync(output)
    }

    /** Once, for as long as the app runs: the answer comes after the user has said yes to Android. */
    private fun listen() {
        if (isListening) return
        isListening = true
        ContextCompat.registerReceiver(context, answers, IntentFilter(INSTALL_STATUS), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private val answers = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
            when (status) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    val question = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { question?.let(context::startActivity) }.onFailure { _state.value = State.Failed(Failure.Install) }
                }
                PackageInstaller.STATUS_SUCCESS -> Log.i(TAG, "update installed")
                PackageInstaller.STATUS_FAILURE_ABORTED -> Log.i(TAG, "install cancelled by user")
                else -> {
                    Log.w(TAG, "install refused status=$status message=$message")
                    if (listSent && _state.value is State.Available) {
                        listRefused = true
                        downloadAndInstall()
                    } else {
                        _state.value = State.Failed(Failure.InstallRejected(message?.takeIf { it.isNotBlank() }))
                    }
                }
            }
        }
    }

    /** Again from where it went wrong: a release that was found is not looked for again. */
    fun retry() {
        val failed = _state.value as? State.Failed ?: return
        val info = failed.retryInfo ?: return check()
        _state.value = State.Available(info)
        downloadAndInstall()
    }

    fun reset() {
        if (_state.value !is State.Downloading) _state.value = State.Idle
    }

    private companion object {
        const val TAG = "AppUpdater"
        const val INSTALL_STATUS = "tv.own.owntv.UPDATE_INSTALL_STATUS"
        const val NOTES_MAX = 16_000
        const val CHECK_RETRIES = 2
        const val CHECK_RETRY_MS = 1_500L
    }
}
