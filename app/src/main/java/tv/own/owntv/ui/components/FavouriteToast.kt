package tv.own.owntv.ui.components

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import tv.own.owntv.R
import tv.own.owntv.core.live.ProviderTags

/** The key of the favourite item in every long-press menu; it leads the menu and has the focus. */
const val FAVOURITE_ACTION = "favourite"

/** Says a favourite was added or removed, for a screen that has the name and what it is now. */
@Composable
fun rememberFavouriteToast(toast: InAppToastState): (name: String, added: Boolean) -> Unit {
    val resources = LocalResources.current
    return remember(toast, resources) { { name, added -> toast.showFavourite(resources, name, added) } }
}

/** "Added to Favorites: Name", or removed: what every way to mark a favourite says. */
fun InAppToastState.showFavourite(resources: Resources, name: String, added: Boolean) = show(
    resources.getString(
        if (added) R.string.content_favourite_added_named else R.string.content_favourite_removed_named,
        ProviderTags.parse(name).name,
    ),
)

/**
 * The menu with the favourite item first, above the group headings. Only in the shipped order: a menu the
 * user arranged keeps the order they gave it.
 */
fun ArrangedMenu.favouriteFirst(): ArrangedMenu {
    if (!headings) return this
    val (favourite, rest) = actions.partition { it.key == FAVOURITE_ACTION }
    return copy(actions = favourite + rest)
}
