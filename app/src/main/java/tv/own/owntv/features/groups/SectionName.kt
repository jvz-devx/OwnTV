package tv.own.owntv.features.groups

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import tv.own.owntv.R

/** What stands above the groups of [section]. */
@Composable
internal fun sectionName(section: GroupSection): String {
    val locale = androidx.compose.ui.text.intl.Locale.current.platformLocale
    return when (section) {
        GroupSection.Favourites -> stringResource(R.string.groups_favourites)
        GroupSection.Own -> stringResource(R.string.groups_own)
        is GroupSection.Language -> GroupLanguage.label(section.code, locale)
        is GroupSection.OtherLanguage -> GroupLanguage.label(section.code, locale)
        GroupSection.General -> stringResource(R.string.groups_general)
        GroupSection.Others -> stringResource(R.string.groups_others)
    }
}
