package tv.own.owntv.features.shell.components

import tv.own.owntv.R
import tv.own.owntv.features.settings.VideoGroup
import tv.own.owntv.ui.components.OwnTVIcon

/**
 * The twelve groups in the column of Settings, in its order; other screens open one by its index.
 * [video] marks the five groups whose rows are the Video player's.
 */
internal enum class SettingsGroup(val titleRes: Int, val icon: OwnTVIcon, val video: VideoGroup? = null) {
    QUICK(R.string.settings_group_quick, OwnTVIcon.SPARKLE),
    PROFILE(R.string.settings_group_profile, OwnTVIcon.PERSON),
    SOURCES(R.string.settings_group_sources, OwnTVIcon.PLAYLIST),
    APPEARANCE(R.string.settings_group_appearance, OwnTVIcon.PALETTE),
    LAYOUT(R.string.settings_group_layout, OwnTVIcon.LIST_GRID),
    CONTENT(R.string.settings_group_content_metadata, OwnTVIcon.IMAGE),
    PLAYER(R.string.settings_vp_cat_player, OwnTVIcon.PLAY, VideoGroup.PLAYER),
    PICTURE(R.string.settings_vp_cat_picture, OwnTVIcon.VIDEO, VideoGroup.PICTURE),
    SOUND(R.string.settings_group_sound_subtitles, OwnTVIcon.HEADPHONES, VideoGroup.SOUND),
    LIVE(R.string.settings_live_tv, OwnTVIcon.LIVE_TV, VideoGroup.LIVE),
    WATCHING(R.string.settings_group_watching_recording, OwnTVIcon.REC, VideoGroup.WATCHING),
    APP(R.string.settings_group_app, OwnTVIcon.INFO),
    ;

    /** The key of its item in the column. */
    val itemKey: String get() = "group_$name"

    companion object {
        /** The group a Video player row lives in; Diagnostics sits at the end of App. */
        fun of(group: VideoGroup): SettingsGroup = entries.firstOrNull { it.video == group } ?: APP
    }
}
