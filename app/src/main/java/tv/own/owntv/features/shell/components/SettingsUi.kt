package tv.own.owntv.features.shell.components

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import tv.own.owntv.core.theme.FontCustomization
import tv.own.owntv.core.theme.ThemeMode

/**
 * The pages behind a row of Settings, each with the [group] its row stands in and that row's key, so Back lands
 * on it. The keys are stored in the user's pins, so they never change.
 */
internal enum class SettingsTab(val group: SettingsGroup?, rowKey: String? = null) {
    ROOT(null),
    LANGUAGE(SettingsGroup.APP),
    SOURCES(SettingsGroup.SOURCES),
    EPG(SettingsGroup.SOURCES),
    CUSTOMIZE(SettingsGroup.CONTENT),
    HOME(SettingsGroup.LAYOUT),
    NETWORK(SettingsGroup.APP),
    DNS(SettingsGroup.APP),
    METADATA(SettingsGroup.CONTENT),
    THEINTRODB(SettingsGroup.CONTENT),
    OPEN_SUBTITLES(SettingsGroup.CONTENT),
    WEATHER(SettingsGroup.APPEARANCE),
    CH_NAV(SettingsGroup.LAYOUT),
    CONTENT_MENUS(SettingsGroup.LAYOUT),
    FONTS(SettingsGroup.APPEARANCE, "fonts"),
    BROWSING(SettingsGroup.LAYOUT, "browsing_lists"),
    SUBTITLE_STYLE(SettingsGroup.SOUND),
    SPORTS(SettingsGroup.APP),
    ;

    val rowKey: String = rowKey ?: "tab_$name"
}

/** What a row or a search result opens over the page. One at a time. */
internal enum class SettingsDialog {
    LANGUAGES, THEME, ACCENT, POPUP_SIZE, ZOOM, ANIMATIONS, APP_ICON, EPG_OFFSET, GUIDE_DAYS, CATCHUP,
    CATCHUP_SOURCES, CATCHUP_SOURCE_VALUE, LIVE_OPENS_IN, REMINDERS, REMINDER_LEAD, STARTUP, STARTUP_CHANNEL,
    UPDATE,
}

/** Where focus has to go once the part it belongs to is on screen. */
internal sealed interface SettingsFocus {
    data object Search : SettingsFocus
    data object Column : SettingsFocus
    data object Rows : SettingsFocus

    /** The row (or search result) with this key, with the page scrolled to [scroll] when it was left there. */
    data class Row(val key: String, val scroll: Int? = null) : SettingsFocus
}

/** The key of the Languages item in the column, for the focus to come back to. */
internal const val LANGUAGES_ITEM = "languages"

/** The key of the row on Live TV that opens the same question. */
internal const val LANGUAGES_ROW = "languages_row"

/** The key of the nth search result. */
internal fun resultKey(index: Int) = "result_$index"

/**
 * Where the user is in Settings: the group, the page opened from it, the search, the popup, and the way back
 * from each. Back always goes one level up: popup, page, rows, column, menu.
 */
@Stable
internal class SettingsUi(
    group: SettingsGroup = SettingsGroup.QUICK,
    tab: SettingsTab = SettingsTab.ROOT,
    returnKey: String? = null,
    pinReturnKey: String? = null,
    query: String = "",
    scroll: Int = 0,
) {
    var appearance by mutableStateOf<AppearanceSection?>(null)
    var appearanceIndex = 0
    var advancedApp by mutableStateOf(false)

    fun leaveAppearance() {
        appearance = null
        focus = SettingsFocus.Column
    }

    /** The page that is open, [SettingsTab.ROOT] for the rows of [group]. */
    var tab by mutableStateOf(tab)
        private set
    var group by mutableStateOf(group)
        private set
    var dialog by mutableStateOf<SettingsDialog?>(null)
    var query by mutableStateOf(query)
        private set
    val searching: Boolean get() = query.isNotBlank()

    /** The search field is open for typing. */
    var typing by mutableStateOf(false)

    /** The row Back from the open page goes to. */
    var returnKey: String? = returnKey
        private set

    /** The pin on Quick that jumped to a Video player row: Back goes back to it, not to the column. */
    var pinReturnKey by mutableStateOf(pinReturnKey)
        private set

    /** The Video player row to focus on arrival; one that is picked from a list opens it too. */
    var videoRowKey by mutableStateOf<String?>(null)
        private set

    /** Taken by the screen once it is done. */
    var focus by mutableStateOf<SettingsFocus?>(null)

    /** The group marked in the column; none while the main part lists search results. */
    val markedGroup: SettingsGroup? get() = when {
        !searching -> group
        else -> tab.group
    }

    private var openerKey: String? = null
    private var resultKey: String? = null
    val scroll = ScrollState(scroll)
    private var savedScroll = 0

    val searchField = FocusRequester()
    val rows = FocusRequester()
    private val rowFocus = HashMap<String, FocusRequester>()

    /** The requester of the row, group or result with this key. */
    fun rowFocus(key: String): FocusRequester = rowFocus.getOrPut(key) { FocusRequester() }

    /** The requester the column is entered on. */
    val columnFocus: FocusRequester
        get() = markedGroup.let { if (it == null) searchField else rowFocus(it.itemKey) }

    fun type(text: String) {
        query = text
        if (text.isNotBlank()) appearance = null
        // The results take the main part, so a page that is open gives way to them.
        if (searching && tab != SettingsTab.ROOT) { tab = SettingsTab.ROOT; returnKey = null }
    }

    /** OK or the arrow towards the rows on a group in the column. */
    fun openGroup(to: SettingsGroup) {
        show(to)
        if (to == SettingsGroup.APPEARANCE) {
            appearance = AppearanceSection.PRESETS
            appearanceIndex = -1
        }
        focus = SettingsFocus.Rows
    }

    /** A Video player row on its own page. [fromPin]: Back returns to the pin that jumped here. */
    fun openVideoRow(to: SettingsGroup, key: String, fromPin: Boolean) {
        show(to)
        pinReturnKey = key.takeIf { fromPin }
        if (to == SettingsGroup.APP) advancedApp = true
        videoRowKey = key
    }

    private fun show(to: SettingsGroup) {
        appearance = null
        tab = SettingsTab.ROOT
        query = ""
        savedScroll = 0
        returnKey = null
        pinReturnKey = null
        videoRowKey = null
        group = to
    }

    /** Opens the page of a row, a pin or a search result; Back returns to that one. */
    fun open(to: SettingsTab) {
        if (to == SettingsTab.DNS || to == SettingsTab.NETWORK) advancedApp = true
        returnKey = if (searching) resultKey else to.rowKey
        savedScroll = scroll.value
        videoRowKey = null
        pinReturnKey = null
        tab = to
    }

    /** Opens a page from outside Settings (the Guide's "Add EPG"), as if from its row. */
    fun openFromOutside(to: SettingsTab) {
        show(requireNotNull(to.group))
        open(to)
    }

    fun closeTab() {
        tab = SettingsTab.ROOT
        focus = SettingsFocus.Row(returnKey ?: return, savedScroll)
        returnKey = null
    }

    /** Opens a popup from the row with this key, or from the search result that stands for it. */
    fun open(to: SettingsDialog, key: String = "") {
        remember(key)
        dialog = to
    }

    /** Notes the row that opens something, for the focus to come back to. */
    fun remember(key: String) {
        openerKey = if (searching && key != LANGUAGES_ITEM) resultKey else key.ifEmpty { null }
        savedScroll = scroll.value
    }

    /** For a page that takes the place of Settings, opened from the row with this key or its search result: how to come back. */
    fun placeOf(key: String): SettingsPlace {
        remember(key)
        return SettingsPlace(group, query, pinReturnKey, openerKey.orEmpty(), savedScroll)
    }

    /** Called when the last popup closed. */
    fun returnToOpener() {
        focus = SettingsFocus.Row(openerKey ?: return, savedScroll)
        openerKey = null
    }

    /** OK on the nth search result, before it does what it does. */
    fun pressResult(index: Int) {
        resultKey = resultKey(index)
        savedScroll = scroll.value
    }

    /** Back in the rows. */
    fun backFromRows() {
        val pin = pinReturnKey
        when {
            searching -> focus = SettingsFocus.Search
            pin != null -> { show(SettingsGroup.QUICK); focus = SettingsFocus.Row(pin) }
            else -> focus = SettingsFocus.Column
        }
    }

    /** Back in the column. False: there is nothing left to go back to here, so it goes to the menu. */
    fun backFromColumn(): Boolean {
        if (!searching) return false
        query = ""
        focus = SettingsFocus.Search
        return true
    }

    companion object {
        /** As it was at [place], with the focus on its way to the row. */
        fun at(place: SettingsPlace) = SettingsUi(place.group, pinReturnKey = place.pinReturnKey, query = place.query, scroll = place.scroll).apply {
            appearance = place.appearance
            appearanceIndex = place.index
            focus = if (appearance != null) SettingsFocus.Rows else SettingsFocus.Row(place.key, place.scroll)
        }

        /** A language change recreates the activity; the open page stays open across it. */
        val Saver: Saver<SettingsUi, Any> = listSaver(
            save = { listOf(it.group.name, it.tab.name, it.returnKey, it.pinReturnKey, it.appearance?.name, it.appearanceIndex.toString(), it.advancedApp.toString()) },
            restore = { values ->
                val (group, tab, returnKey, pin) = values
                SettingsUi(SettingsGroup.valueOf(group!!), SettingsTab.valueOf(tab!!), returnKey, pin).apply {
                    appearance = values.getOrNull(4)?.let(AppearanceSection::valueOf)
                    appearanceIndex = values.getOrNull(5)?.toIntOrNull() ?: 0
                    advancedApp = values.getOrNull(6).toBoolean()
                }
            },
        )
    }
}

/** What was on the screen when a row opened a page that takes the place of Settings: its rows or the search, and the row. */
internal class SettingsPlace(val group: SettingsGroup, val query: String, val pinReturnKey: String?, val key: String, val scroll: Int,
    val appearance: AppearanceSection? = null,
    val index: Int = 0,
    val preview: tv.own.owntv.ui.look.LookChoice? = null,
)

/** [start] and [place] open it like that at once: opened after the first frame, Quick was drawn for a moment. */
@Composable
internal fun rememberSettingsUi(start: SettingsStart?, place: SettingsPlace?): SettingsUi = rememberSaveable(saver = SettingsUi.Saver) {
    if (place != null) SettingsUi.at(place) else SettingsUi(group = start?.group?.let(SettingsGroup.entries::getOrNull) ?: SettingsGroup.QUICK)
}

/** The way into this screen from elsewhere: a group to open at, or the search field. */
data class SettingsStart(val group: Int?, val search: Boolean)

/** What the activity owns of the look: Settings shows it and hands changes back. */
internal class SettingsLook(
    val themeMode: ThemeMode,
    val zoomPercent: Int,
    val onSetZoom: (Int) -> Unit,
    val font: FontCustomization,
    val onSetFont: (FontCustomization) -> Unit,
    /** The next key may open that page. */
    val onNearBackground: () -> Unit,
    /** Opens the introduction over the whole app. The focus comes back to its row. */
    val onOpenIntroduction: () -> Unit,
    /** Opens the page that chooses the background, in the place of Settings. */
    val onChooseBackground: (SettingsPlace) -> Unit,
)
