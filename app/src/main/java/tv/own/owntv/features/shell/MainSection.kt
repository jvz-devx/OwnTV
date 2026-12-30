package tv.own.owntv.features.shell

import androidx.annotation.StringRes
import tv.own.owntv.R

/**
 * The pages of the menu. The TV app's own list: core has one for both apps, without Watch back. The names are stored
 * (`navMenuHidden` holds them), so they stay as core has them.
 */
enum class MainSection(@param:StringRes val labelRes: Int) {
    SEARCH(R.string.common_nav_search),
    HOME(R.string.common_nav_home),
    LIVE_TV(R.string.common_nav_live_tv),
    SPORTS(R.string.sports_title),
    MOVIES(R.string.common_nav_movies),
    SERIES(R.string.common_nav_series),
    DOWNLOADS(R.string.common_nav_downloads),
    FILES(R.string.files_title),

    /** What is on now and later. */
    EPG(R.string.common_nav_guide),

    /** What was on. In the menu only when a playlist has channels that can go back. */
    WATCH_BACK(R.string.nav_watch_back),
    SETTINGS(R.string.common_nav_settings),

    /** The Library: favourites, history, downloads and own files. */
    MORE(R.string.common_nav_more);

    companion object {
        /** What every playlist gets. */
        val allBrowse: Set<MainSection> = linkedSetOf(HOME, LIVE_TV, SPORTS, MOVIES, SERIES, DOWNLOADS, FILES, EPG)
    }
}
