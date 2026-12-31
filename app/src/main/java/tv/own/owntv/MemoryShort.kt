package tv.own.owntv

import android.os.Build
import kotlinx.coroutines.flow.filter
import tv.own.owntv.core.player.MemoryAlarm
import tv.own.owntv.core.player.MemoryPressure

/** Android 14 and later no longer send the RUNNING_* levels to onTrimMemory: the player side asks the system instead. */
internal val memoryIsAsked: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

/**
 * [onCritical] when memory has run out with the app in front, on Android 14 and later. On older Android the levels of
 * onTrimMemory say it, so who listens there hears it once. Only the last stage: what goes has to be made again.
 */
internal suspend fun whenMemoryIsCritical(onCritical: () -> Unit) {
    if (memoryIsAsked) MemoryAlarm.raised.filter { it == MemoryPressure.CRITICAL }.collect { onCritical() }
}
