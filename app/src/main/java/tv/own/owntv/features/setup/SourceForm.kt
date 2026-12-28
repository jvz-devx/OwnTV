package tv.own.owntv.features.setup

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.model.SourceType
import tv.own.owntv.core.settings.PlaylistRefresh
import tv.own.owntv.core.sync.SyncScopeChoice

internal enum class SourceKind { XTREAM, M3U, STALKER, JELLYFIN, WEBDAV, SMB }

/**
 * What is filled in on the page of a playlist, starting from [initial] when that one is changed. Setup holds it
 * while the import runs, so that a failed import comes back to the form as it was. Only in memory: it has the
 * password in it.
 */
@Stable
class SourceForm(initial: SourceEntity? = null) {
    private val jellyfin = initial?.type == SourceType.JELLYFIN

    internal var kind by mutableStateOf(
        when (initial?.type) {
            SourceType.M3U -> SourceKind.M3U
            SourceType.STALKER -> SourceKind.STALKER
            SourceType.JELLYFIN -> SourceKind.JELLYFIN
            else -> SourceKind.XTREAM
        },
    )
    var name by mutableStateOf(initial?.name.orEmpty())
    var server by mutableStateOf(initial.urlOf(SourceType.XTREAM, SourceType.JELLYFIN))
    var username by mutableStateOf(initial?.username?.takeUnless { jellyfin }.orEmpty())
    var password by mutableStateOf(initial?.password?.takeUnless { jellyfin }.orEmpty())
    var m3uUrl by mutableStateOf(initial.urlOf(SourceType.M3U))
    var portalUrl by mutableStateOf(initial.urlOf(SourceType.STALKER))
    var mac by mutableStateOf(initial?.mac.orEmpty())
    var stalkerSerialNumber by mutableStateOf(initial?.stalkerSerialNumber.orEmpty())
    var stalkerDeviceId by mutableStateOf(initial?.stalkerDeviceId.orEmpty())
    var stalkerDeviceId2 by mutableStateOf(initial?.stalkerDeviceId2.orEmpty())
    var stalkerSignature by mutableStateOf(initial?.stalkerSignature.orEmpty())
    var epgUrl by mutableStateOf(initial?.epgUrl.orEmpty())
    var userAgent by mutableStateOf(initial?.userAgent.orEmpty())
    var referer by mutableStateOf(initial?.httpReferer.orEmpty())
    var autoRefresh by mutableStateOf(PlaylistRefresh.OFF)
    var isDefault by mutableStateOf(false)
    var preferHls by mutableStateOf(initial?.preferHls == true)
    var catchupPreferHls by mutableStateOf(initial?.catchupPreferHls == true)

    // Changing: on (now) or off, as it is stored. Adding: everything now, except on a portal ([stalkerDefaults]).
    var syncLive by mutableStateOf(if (initial?.syncLive == false) SyncScopeChoice.Off else SyncScopeChoice.Now)
    var syncMovies by mutableStateOf(if (initial?.syncMovies == false) SyncScopeChoice.Off else SyncScopeChoice.Now)
    var syncSeries by mutableStateOf(if (initial?.syncSeries == false) SyncScopeChoice.Off else SyncScopeChoice.Now)

    /** What a portal syncs is settled: the defaults were set once, or the choices came from the phone. */
    var stalkerScopesSet = initial != null

    var serverAddress by mutableStateOf("")
    var serverReadOnly by mutableStateOf(true)

    /**
     * On a portal the films and series come later: it has no way to ask for all of them at once. Once only, so a
     * user who wants them now is not overruled when the form is opened again.
     */
    internal fun stalkerDefaults() {
        if (kind != SourceKind.STALKER || stalkerScopesSet) return
        stalkerScopesSet = true
        if (syncLive == SyncScopeChoice.Now && syncMovies == SyncScopeChoice.Now && syncSeries == SyncScopeChoice.Now) {
            syncMovies = SyncScopeChoice.Later
            syncSeries = SyncScopeChoice.Later
        }
    }
}

private fun SourceEntity?.urlOf(vararg types: SourceType): String = this?.takeIf { it.type in types }?.url.orEmpty()
