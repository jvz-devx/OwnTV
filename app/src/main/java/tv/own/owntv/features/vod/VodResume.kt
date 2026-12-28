package tv.own.owntv.features.vod

import tv.own.owntv.core.settings.SettingsRepository.ResumeMode

/** Where Resume starts a title, or 0 when there is too little to go back to or the user never wants to resume. */
internal fun resumePosition(savedMs: Long, mode: ResumeMode): Long = if (mode == ResumeMode.NEVER || savedMs < 10_000) 0 else savedMs
