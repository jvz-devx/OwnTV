package tv.own.owntv.ui.format

import android.content.Context
import android.text.format.DateFormat
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import tv.own.owntv.core.content.AirDate
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal data class DateFormatterKey(
    val locale: Locale,
    /** Null for the time as the device writes it. */
    val skeleton: String?,
    val timeZoneId: String,
    val is24Hour: Boolean = false,
)

/**
 * Writes times, and keeps the last ones: a guide asks for the same few again and again. One is shared by everything on
 * screen, because a format takes long to make, and it can be asked from any thread.
 */
internal class TimeWriter(private val format: java.text.DateFormat) : (Long) -> String {
    private val date = Date(0L)
    private val written = object : LinkedHashMap<Long, String>(WRITTEN * 2, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, String>) = size > WRITTEN
    }

    override fun invoke(ms: Long): String = synchronized(this) {
        written.getOrPut(ms) {
            date.time = ms
            format.format(date)
        }
    }

    private companion object {
        const val WRITTEN = 128
    }
}

/** The writers in use, by what they depend on: another language, time zone or hour cycle gets another one. */
private val writers = LruCache<DateFormatterKey, TimeWriter>(12)

private fun writer(key: DateFormatterKey, format: () -> java.text.DateFormat): TimeWriter =
    writers[key] ?: TimeWriter(format()).also { writers.put(key, it) }

private fun timeWriter(context: Context): TimeWriter {
    val locale = context.resources.configuration.locales[0]
    val key = DateFormatterKey(locale, skeleton = null, TimeZone.getDefault().id, DateFormat.is24HourFormat(context))
    return writer(key) { DateFormat.getTimeFormat(context) }
}

private fun dateWriter(locale: Locale, skeleton: String, timeZone: TimeZone = TimeZone.getDefault()): TimeWriter =
    writer(DateFormatterKey(locale, skeleton, timeZone.id)) { bestDateFormatter(locale, skeleton, timeZone) }

/**
 * Makes what the first pages would make while they are composed: the format of the time, of the [day] on Home and of
 * the day an episode was on. The first number loads how the language writes numbers. For any thread.
 */
internal fun warmFormats(context: Context, day: String) {
    val locale = context.resources.configuration.locales[0]
    dateWriter(locale, day)
    timeWriter(context)
    dateWriter(locale, AIR_DATE_SKELETON, AirDate.UTC)
    NumberFormat.getIntegerInstance(locale)
}

@Composable
fun rememberSystemTimeFormatter(): (Long) -> String {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration) { timeWriter(context) }
}

fun formatSystemTime(context: Context, ms: Long): String {
    return DateFormat.getTimeFormat(context).format(Date(ms))
}

@Composable
fun rememberBestDateFormatter(
    skeleton: String,
): (Long) -> String {
    val configuration = LocalConfiguration.current
    val locale = configuration.locales[0]
    return remember(locale, skeleton, TimeZone.getDefault().id) { dateWriter(locale, skeleton) }
}

/**
 * A localized day for an episode's air date, formatted **in UTC** — see `AirDate` in core. An air
 * date is a calendar day rather than an instant, and formatting UTC midnight in the device's own
 * zone would show the day before to everyone west of it.
 */
@Composable
fun rememberAirDateFormatter(): (Long) -> String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale) { dateWriter(locale, AIR_DATE_SKELETON, AirDate.UTC) }
}

/** Year, abbreviated month, day — the shortest form that still identifies a specific broadcast. */
private const val AIR_DATE_SKELETON = "yMMMd"

fun formatBestDate(
    context: Context,
    skeleton: String,
    ms: Long,
): String {
    val locale = context.resources.configuration.locales[0]
    return bestDateFormatter(locale, skeleton, TimeZone.getDefault()).format(Date(ms))
}

fun formatBestDateTime(
    context: Context,
    dateSkeleton: String,
    ms: Long,
): String {
    val skeleton = combinedDateTimeSkeleton(dateSkeleton, DateFormat.is24HourFormat(context))
    return formatBestDate(context, skeleton, ms)
}

/** The date part of [dateSkeleton] plus the time in the device's own hour cycle. Any time fields the
 *  caller left in are dropped first: two hour fields ("jm" + "Hm") make getBestDateTimePattern throw. */
internal fun combinedDateTimeSkeleton(dateSkeleton: String, is24Hour: Boolean): String =
    dateSkeleton.filterNot { it in TIME_FIELDS } + if (is24Hour) "Hm" else "hm"

/** Skeleton letters for hour, minute, second and day period. */
private const val TIME_FIELDS = "hHkKjJCmsabB"

private fun bestDateFormatter(
    locale: Locale,
    skeleton: String,
    timeZone: TimeZone,
): SimpleDateFormat {
    val pattern = DateFormat.getBestDateTimePattern(locale, skeleton)
    return SimpleDateFormat(pattern, locale).apply { this.timeZone = timeZone }
}
