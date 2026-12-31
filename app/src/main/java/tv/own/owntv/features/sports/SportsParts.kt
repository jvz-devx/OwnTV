package tv.own.owntv.features.sports

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import tv.own.owntv.R
import tv.own.owntv.core.sports.GuideSport
import tv.own.owntv.core.sports.GuideSportItem
import tv.own.owntv.core.sports.SportsCatalog
import tv.own.owntv.core.sports.model.League
import tv.own.owntv.core.sports.model.Match
import tv.own.owntv.core.sports.model.MatchState
import tv.own.owntv.core.sports.model.RaceSession
import tv.own.owntv.core.sports.model.Score
import tv.own.owntv.core.sports.model.Sport
import tv.own.owntv.core.sports.model.Team
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText
import tv.own.owntv.ui.theme.stageTone

/** The star of a team or league the user follows. Darker where the surface under it is light. */
internal val SportsStar: Color
    @Composable @ReadOnlyComposable
    get() = stageTone(Color(0xFFFFD166), Color(0xFF9A5A08))

/** The live red: the LIVE dot, a running minute. */
internal val SportsLive = Color(0xFFFF4D4D)

/**
 * Focus requesters per item key plus the currently focused key (read without snapshot observation so
 * focus moves do not recompose the screen). Row modifiers live inside keyed item composition so
 * departing lazy rows release them, and [retain] prunes stale requesters.
 */
internal class KeyFocus {
    private val requesters = HashMap<String, FocusRequester>()
    private var focusedOwner: Any? = null
    var focused: String? = null
        private set

    internal val requesterCount: Int get() = requesters.size

    fun requester(key: String): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    fun requesterModifier(key: String): Modifier = Modifier.focusRequester(requester(key))

    internal fun onItemFocusChanged(key: String, owner: Any, isFocused: Boolean) {
        if (isFocused) {
            focused = key
            focusedOwner = owner
        } else if (focusedOwner === owner) {
            focused = null
            focusedOwner = null
        }
    }

    fun trackingModifier(key: String): Modifier {
        val owner = Any()
        return Modifier.focusRequester(requester(key)).onFocusChanged {
            onItemFocusChanged(key, owner, it.isFocused)
        }
    }

    /** Drops requesters that do not satisfy [shouldKeep], keeping [keep] while focus restoration is pending. */
    fun retainWhere(keep: String? = null, shouldKeep: (String) -> Boolean) {
        if (requesters.isEmpty()) return
        val it = requesters.entries.iterator()
        while (it.hasNext()) {
            val k = it.next().key
            if (k != keep && !shouldKeep(k)) it.remove()
        }
    }

    /** Drops requesters no longer in [keys], keeping [keep] while focus restoration is pending. */
    fun retain(keys: Set<String>, keep: String? = null) = retainWhere(keep) { it in keys }
}

/**
 * New scores can take the card under the focus away ([focusedKey] is not in [keys] any more). [refocus] then
 * gives the focus a new place, before it falls back to the menu.
 */
@Composable
internal fun RefocusWhenGone(focusedKey: () -> String?, keys: Collection<String>, refocus: () -> Unit) {
    // Read while the new list is composed without subscribing to focus moves: by the time the card
    // is gone, nothing knows it had the focus.
    val gone = remember(keys) { Snapshot.withoutReadObservation { focusedKey()?.takeIf { it !in keys } } }
    val latest by rememberUpdatedState(refocus)
    LaunchedEffect(gone, keys) {
        if (gone == null) return@LaunchedEffect
        withFrameNanos { }
        latest()
    }
}

/** `.cr`: a team's crest (ESPN's 96 px logo) in a circle, or its abbreviation when there is none. */
@Composable
internal fun Crest(team: Team?, size: Int) {
    Box(
        Modifier.size(size.mpx).clip(CircleShape).background(StageColors.Ink.copy(alpha = 0.08f)),
        contentAlignment = Alignment.Center,
    ) {
        val url = team?.logoUrl
        if (url.isNullOrBlank()) {
            Text(
                crestLetters(team?.abbreviation.orEmpty(), team?.shortName.orEmpty(), size),
                style = stageText(maxOf(18f, size * 0.3f), 700), color = StageColors.Text, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            )
        } else {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding((size * 0.1f).mpx))
        }
    }
}

/** "J. Sinner" → "JS": an athlete has no crest and no abbreviation, so the crest shows the initials. */
private fun initials(name: String): String {
    val words = name.split(' ', '.', '-').filter { it.isNotBlank() }
    return (words.firstOrNull()?.take(1).orEmpty() + words.drop(1).lastOrNull()?.take(1).orEmpty()).uppercase(Locale.ROOT)
}

/** What a crest without a logo shows: the abbreviation, else the initials. A small crest has room for two letters at a readable size. */
internal fun crestLetters(abbreviation: String, shortName: String, size: Int): String =
    abbreviation.ifBlank { initials(shortName) }.take(if (size < 60) 2 else 3)

/**
 * Where [key] stands in a list drawn as groups with a heading above each, headings counted; 0 when it is not there.
 * A list that opens there has that row on screen, so it can take the focus.
 */
internal fun <T> indexUnderHeadings(groups: List<List<T>>, isIt: (T) -> Boolean): Int {
    var index = 0
    for (group in groups) {
        val at = group.indexOfFirst(isIt)
        if (at >= 0) return index + 1 + at
        index += 1 + group.size
    }
    return 0
}

/** `.pill-live`: the red dot and a white caps label ("LIVE", "LIVE · 63'"). */
@Composable
internal fun LiveMark(text: String, textSize: Int = 22) {
    Row(horizontalArrangement = Arrangement.spacedBy(7.mpx), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(11.mpx).background(SportsLive, CircleShape))
        Text(text, style = stageText(textSize, 700), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
@ReadOnlyComposable
internal fun sportLabel(sport: Sport): String = stringResource(
    when (sport) {
        Sport.SOCCER -> R.string.sports_sport_soccer
        Sport.BASKETBALL -> R.string.sports_sport_basketball
        Sport.TENNIS -> R.string.sports_sport_tennis
        Sport.CRICKET -> R.string.sports_sport_cricket
        Sport.RACING -> R.string.sports_sport_motorsport
        Sport.HOCKEY -> R.string.sports_sport_hockey
        Sport.FOOTBALL -> R.string.sports_sport_football
        Sport.MMA -> R.string.sports_sport_mma
        Sport.BASEBALL -> R.string.sports_sport_baseball
        Sport.GOLF -> R.string.sports_sport_golf
        Sport.RUGBY -> R.string.sports_sport_rugby
        Sport.RUGBY_LEAGUE -> R.string.sports_sport_rugby_league
        Sport.AUSSIE_RULES -> R.string.sports_sport_aussie_rules
        Sport.VOLLEYBALL -> R.string.sports_sport_volleyball
        Sport.LACROSSE -> R.string.sports_sport_lacrosse
    },
)

/** A racing session's name ("Practice 1", "Qualifying"), from ESPN's code on the match; null when it has none. */
@Composable
@ReadOnlyComposable
internal fun sessionLabel(m: Match): String? = RaceSession.of(m.subtitle)?.let { s ->
    stringResource(
        when (s) {
            RaceSession.PRACTICE_1 -> R.string.sports_session_practice_1
            RaceSession.PRACTICE_2 -> R.string.sports_session_practice_2
            RaceSession.PRACTICE_3 -> R.string.sports_session_practice_3
            RaceSession.SPRINT_QUALIFYING -> R.string.sports_session_sprint_qualifying
            RaceSession.SPRINT -> R.string.sports_session_sprint
            RaceSession.QUALIFYING -> R.string.sports_session_qualifying
            RaceSession.RACE -> R.string.sports_session_race
        },
    )
}

/** The chip emoji per sport. */
internal fun sportEmoji(sport: Sport): String = when (sport) {
    Sport.SOCCER -> "⚽"
    Sport.BASKETBALL -> "🏀"
    Sport.TENNIS -> "🎾"
    Sport.CRICKET -> "🏏"
    Sport.RACING -> "🏎"
    Sport.HOCKEY -> "🏒"
    Sport.FOOTBALL -> "🏈"
    Sport.MMA -> "🥊"
    Sport.BASEBALL -> "⚾"
    Sport.GOLF -> "⛳"
    Sport.RUGBY, Sport.RUGBY_LEAGUE, Sport.AUSSIE_RULES -> "🏉"
    Sport.VOLLEYBALL -> "🏐"
    Sport.LACROSSE -> "🥍"
}

/** How many programmes "Sport on your channels now" shows: four rows of three. */
internal const val ON_CHANNELS_MAX = 12

/**
 * The programmes in that row: the first of every sport, then the second of every sport, and so on. In the
 * guide's own order a busy football day filled the row, and the sports ESPN has no scores for (darts, snooker,
 * handball), which are on this row alone, were never seen.
 */
internal fun onChannelsShown(bySport: Map<GuideSport, List<GuideSportItem>>): List<GuideSportItem> {
    val longest = bySport.values.maxOfOrNull { it.size } ?: 0
    return (0 until longest).flatMap { i -> bySport.values.mapNotNull { it.getOrNull(i) } }.take(ON_CHANNELS_MAX)
}

@Composable
@ReadOnlyComposable
internal fun guideSportLabel(sport: GuideSport): String = stringResource(
    when (sport) {
        GuideSport.FOOTBALL -> R.string.sports_sport_soccer
        GuideSport.HANDBALL -> R.string.sports_sport_handball
        GuideSport.BASKETBALL -> R.string.sports_sport_basketball
        GuideSport.TENNIS -> R.string.sports_sport_tennis
        GuideSport.ICE_HOCKEY -> R.string.sports_sport_hockey
        GuideSport.MOTORSPORT -> R.string.sports_sport_motorsport
        GuideSport.DARTS -> R.string.sports_sport_darts
        GuideSport.SNOOKER -> R.string.sports_sport_snooker
        GuideSport.CYCLING -> R.string.sports_sport_cycling
        GuideSport.CRICKET -> R.string.sports_sport_cricket
        GuideSport.COMBAT -> R.string.sports_sport_combat
        GuideSport.AMERICAN_FOOTBALL -> R.string.sports_sport_american_football
        GuideSport.BASEBALL -> R.string.sports_sport_baseball
        GuideSport.GOLF -> R.string.sports_sport_golf
        GuideSport.RUGBY -> R.string.sports_sport_rugby
        GuideSport.VOLLEYBALL -> R.string.sports_sport_volleyball
        GuideSport.ATHLETICS -> R.string.sports_sport_athletics
        GuideSport.WINTER -> R.string.sports_sport_winter
        GuideSport.OTHER -> R.string.sports_sport_other
    },
)

/** The competition's brand name from the catalogue ("Bundesliga"), else ESPN's ("German Bundesliga"). */
internal fun leagueName(m: Match): String = SportsCatalog.league(League.keyOf(m.sport, m.leagueSlug))?.name ?: m.leagueName

/** A side's score as shown: tennis as its set games ("6 3"), everything else as ESPN's text. */
internal fun scoreText(sport: Sport, score: Score?): String = when {
    score == null -> ""
    sport == Sport.TENNIS && score.periods.isNotEmpty() -> score.periods.joinToString(" ") { it.value.toString() }
    else -> score.text
}

/** The state on a card's top line: the minute in red while live ("63'", "Set 2", "38.2 ov"), else the kick-off. */
@Composable
internal fun clockText(m: Match): String {
    val clock = m.clock
    return when {
        m.sport == Sport.TENNIS && clock != null && clock.period > 0 -> stringResource(R.string.sports_set, clock.period)
        m.sport == Sport.CRICKET && clock?.overs != null -> stringResource(R.string.sports_overs, clock.overs!!)
        clock != null && clock.display.isNotBlank() -> clock.display
        else -> m.statusText
    }
}

private data class SportsTimeFormatterKey(
    val locale: Locale,
    val zoneId: String,
    val is24Hour: Boolean,
)

private class ZoneTimeFormatter(private val format: java.text.DateFormat) {
    private val date = java.util.Date(0L)

    fun format(ms: Long): String = synchronized(this) {
        date.time = ms
        format.format(date)
    }
}

private val sportsTimeFormatters = object : LinkedHashMap<SportsTimeFormatterKey, ZoneTimeFormatter>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<SportsTimeFormatterKey, ZoneTimeFormatter>) = size > 16
}

/**
 * Formats [ms] as a local clock time in [zone] using the device's 12/24-hour setting.
 * Keying the cache by (locale, zone, is24Hour) and setting [zone] on the formatter itself keeps
 * visible and newly composed rows aligned with dates across device time-zone changes.
 */
internal fun formatTimeInZone(
    ms: Long,
    locale: Locale,
    zone: ZoneId,
    is24Hour: Boolean,
    formatFactory: () -> java.text.DateFormat = {
        java.text.SimpleDateFormat(if (is24Hour) "HH:mm" else "h:mm a", locale)
    },
): String {
    val key = SportsTimeFormatterKey(locale, zone.id, is24Hour)
    val writer = synchronized(sportsTimeFormatters) {
        sportsTimeFormatters[key] ?: ZoneTimeFormatter(
            formatFactory().apply { timeZone = java.util.TimeZone.getTimeZone(zone) },
        ).also { sportsTimeFormatters[key] = it }
    }
    return writer.format(ms)
}

/** "13:30" in the clock format the rest of the app uses (the device's 12/24-hour setting), in [zone]. */
@Composable
internal fun timeText(ms: Long, zone: ZoneId? = null): String {
    if (zone == null) return tv.own.owntv.ui.format.rememberSystemTimeFormatter()(ms)
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val locale = configuration.locales[0]
    val is24Hour = remember(context, configuration, zone) { android.text.format.DateFormat.is24HourFormat(context) }
    return remember(ms, locale, zone, is24Hour) {
        formatTimeInZone(ms, locale, zone, is24Hour) {
            android.text.format.DateFormat.getTimeFormat(context)
        }
    }
}

private data class SportsFormatterKey(val skeleton: String, val locale: Locale, val literal: Boolean)

private val sportsFormatters = object : LinkedHashMap<SportsFormatterKey, DateTimeFormatter>(32, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<SportsFormatterKey, DateTimeFormatter>) = size > 32
}

/** One immutable [DateTimeFormatter] per pattern and locale, avoiding ICU pattern lookups per row. */
internal fun sportsDateFormatter(skeleton: String, locale: Locale, literal: Boolean = false): DateTimeFormatter {
    val key = SportsFormatterKey(skeleton, locale, literal)
    synchronized(sportsFormatters) {
        sportsFormatters[key]?.let { return it }
    }
    val pattern = if (literal) skeleton else android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton)
    val created = DateTimeFormatter.ofPattern(pattern, locale)
    return synchronized(sportsFormatters) {
        sportsFormatters.getOrPut(key) { created }
    }
}

/**
 * Current device [ZoneId], refreshed on time-zone broadcasts and lifecycle resume so remembered
 * day groupings, headings and rows always agree on the same local zone.
 */
@Composable
internal fun rememberTimeZone(): ZoneId {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var zone by remember { mutableStateOf(ZoneId.systemDefault()) }
    DisposableEffect(context, lifecycle) {
        fun refresh() {
            val now = ZoneId.systemDefault()
            if (zone != now) zone = now
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) = refresh()
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(Intent.ACTION_TIMEZONE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        lifecycle.addObserver(observer)
        refresh()
        onDispose {
            lifecycle.removeObserver(observer)
            runCatching { context.unregisterReceiver(receiver) }
        }
    }
    return zone
}

/** One [LocalDate] instance for the whole calendar day so screens passing [today] can skip. */
@Composable
internal fun rememberToday(refreshKey: Long, zone: ZoneId = rememberTimeZone()): LocalDate {
    val kept = remember { arrayOfNulls<LocalDate>(1) }
    return remember(refreshKey, zone) {
        val now = LocalDate.now(zone)
        val prev = kept[0]
        if (prev != null && prev == now) prev else now.also { kept[0] = it }
    }
}

/** The day a match falls on, when it is not today: "Sat" within a week, "Fri 23" beyond it. Null for today. */
internal fun dayOf(
    ms: Long,
    locale: Locale,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
): String? {
    val date = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    if (date == today) return null
    val fmt = if (date.isBefore(today.plusDays(7))) {
        sportsDateFormatter("EEE", locale, literal = true)
    } else {
        sportsDateFormatter("EEEd", locale)
    }
    return fmt.format(date)
}

internal fun isToday(ms: Long): Boolean = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate() == LocalDate.now()

/** Postponed or cancelled: the match will not be played as listed. */
internal val Match.off: Boolean get() = state == MatchState.POSTPONED || state == MatchState.CANCELLED
