package tv.own.owntv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import tv.own.owntv.R
import tv.own.owntv.core.subtitles.SubtitleTrackLabel
import tv.own.owntv.features.subtitles.LANGUAGE_MARK
import tv.own.owntv.player.TrackLabelKind
import tv.own.owntv.player.TrackOption
import java.util.Locale

/**
 * Final player presentation for an engine-owned track row. Engines expose raw labels, language
 * codes and stable ordinals; only this Compose mapper supplies localized fallback and source words.
 */
@Composable
fun TrackOption.displayLabel(): String {
    val configuration = LocalResources.current.configuration
    val locale = if (configuration.locales.isEmpty) Locale.ENGLISH else configuration.locales[0]
    val raw = label.takeIf { it.isNotBlank() }
    val language = lang
        ?.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }
        ?.let { code ->
            runCatching { Locale.forLanguageTag(code).getDisplayLanguage(locale) }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: code.uppercase(locale)
        }
    val fallback = when (labelKind) {
        TrackLabelKind.AUDIO -> stringResource(R.string.player_audio_track_number, displayNumber())
        TrackLabelKind.SUBTITLE -> stringResource(R.string.player_subtitle_track_number, displayNumber())
    }
    val name = raw?.let(::externalSubtitleName) ?: language ?: fallback
    if (!teletext) return name
    // The same language can come twice, once for the hard of hearing.
    val teletextName = stringResource(R.string.player_teletext_track, name)
    return if (!hearingImpaired) teletextName
    else teletextName + stringResource(R.string.player_metadata_separator) + stringResource(R.string.player_subtitles_sdh)
}

private val SUBTITLE_FILE_END = Regex("\\.(srt|vtt|ass|ssa|sub)(?= \\d+$|$)", RegexOption.IGNORE_CASE)

/**
 * A subtitle the app added has a label made for the engine ([SubtitleTrackLabel]): "LOCAL_…ESiR · English.srt".
 * On screen that is "English · …ESiR". Any other label is returned as it is.
 */
internal fun externalSubtitleName(label: String): String {
    val local = label.removePrefix("${SubtitleTrackLabel.PREFIX_LOCAL}_")
    if (local == label) return label.removePrefix("${SubtitleTrackLabel.PREFIX_OPENSUB}_")
    val name = local.replace(SUBTITLE_FILE_END, "")
    if (LANGUAGE_MARK !in name) return name
    return name.substringAfterLast(LANGUAGE_MARK) + LANGUAGE_MARK + name.substringBeforeLast(LANGUAGE_MARK)
}

/** From 1. A teletext subtitle has no place among the other tracks, only mpv's own number. */
private fun TrackOption.displayNumber(): Int = if (teletext) mpvId else (typeIndex.takeIf { it >= 0 } ?: mpvId) + 1
