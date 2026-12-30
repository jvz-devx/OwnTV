package tv.own.owntv.player

import tv.own.owntv.core.player.PlayerControl

/**
 * Everything the player's sheet can do. [core] is the same control in core's shared list, which gives the
 * order the two apps have in common; the ones without it only exist here.
 */
internal enum class HudAction(val core: PlayerControl? = null) {
    PLAY_PAUSE,
    FAVOURITE(PlayerControl.FAVOURITE),
    GO_LIVE(PlayerControl.GO_LIVE),
    FROM_START,
    CHANNELS(PlayerControl.CHANNEL_LIST),
    REWIND,
    FORWARD,
    PREVIOUS_ITEM,
    NEXT_ITEM,
    VOLUME(PlayerControl.VOLUME),
    SPEED(PlayerControl.SPEED),
    SUBTITLES(PlayerControl.SUBTITLES),
    AUDIO(PlayerControl.AUDIO),
    CATCH_UP(PlayerControl.CATCH_UP),
    PREVIOUS_CHANNEL(PlayerControl.PREVIOUS_CHANNEL),
    OTHER_CHANNELS(PlayerControl.OTHER_CHANNELS),
    SOURCES(PlayerControl.SOURCES),
    ENGINE(PlayerControl.ENGINE),
    ASPECT(PlayerControl.ASPECT),
    QUALITY(PlayerControl.QUALITY),
    MINI_PLAYER(PlayerControl.MINI_PLAYER),
    AUDIO_ONLY(PlayerControl.AUDIO_ONLY),
    MULTIVIEW(PlayerControl.MULTIVIEW),
    RECORD(PlayerControl.RECORD),
    SLEEP_TIMER(PlayerControl.SLEEP_TIMER),
    INFO(PlayerControl.INFO),
    REPORT(PlayerControl.REPORT),
}

/**
 * What may stand in the row of buttons, most wanted first: Pause, the heart one press to its right, and then
 * as many of the rest as the row has room for. The others are always in the More panel, so a button never
 * wanders between the two because its own text changed.
 */
private val BAR_ORDER = listOf(
    HudAction.PLAY_PAUSE,
    HudAction.FAVOURITE,
    HudAction.GO_LIVE,
    // Before "From the start": it opens on what is on now, so OK twice is the same.
    HudAction.CATCH_UP,
    HudAction.FROM_START,
    HudAction.SUBTITLES,
    HudAction.CHANNELS,
    HudAction.AUDIO,
    HudAction.NEXT_ITEM,
    HudAction.REWIND,
    HudAction.FORWARD,
    HudAction.PREVIOUS_ITEM,
)

/** These stay in the row whatever their names measure: the sheet opens on the first, the heart is beside it. */
private const val ALWAYS_IN_BAR = 2

/** The sheet's controls, split over the row of buttons and the More panel. */
internal data class HudSplit(val bar: List<HudAction>, val more: List<HudAction>)

/**
 * Splits [available] by width: [widthOf] is a button's own width and [room] what the row has, with [gap]
 * between two buttons and [moreWidth] kept free for the More button. The More panel lists what did not fit
 * first, then the tools in core's order.
 */
internal fun splitHudActions(
    available: Set<HudAction>,
    room: Int,
    gap: Int,
    moreWidth: Int,
    widthOf: (HudAction) -> Int,
): HudSplit {
    val candidates = BAR_ORDER.filter { it in available }
    var used = moreWidth
    val bar = mutableListOf<HudAction>()
    for (action in candidates) {
        used += gap + widthOf(action)
        if (used > room && bar.size >= ALWAYS_IN_BAR) break
        bar += action
    }
    val tools = PlayerControl.orderFor(tv = true).mapNotNull { control -> HudAction.entries.firstOrNull { it.core == control } }
    val more = (candidates + tools).distinct().filter { it in available && it !in bar }
    return HudSplit(bar, more)
}
