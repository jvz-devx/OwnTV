package tv.own.owntv.features.shell

import tv.own.owntv.core.nav.MainSection

/**
 * Where to go when the Settings PIN prompt is dismissed: back to the section Settings was opened from, or
 * to Home when there is none or it has left the menu. Library is only the answer for someone who came from
 * there: Settings has its own place in the menu now.
 */
internal fun sectionAfterLockedSettings(previous: MainSection, visible: Set<MainSection>): MainSection =
    when (previous) {
        MainSection.SETTINGS -> MainSection.HOME
        MainSection.SEARCH, MainSection.MORE -> previous
        else -> if (previous in visible) previous else MainSection.HOME
    }
