package tv.own.owntv.features.shell.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.BuildConfig
import tv.own.owntv.R
import tv.own.owntv.core.model.HomeRow
import tv.own.owntv.core.settings.SettingsRepository
import tv.own.owntv.features.home.displayTitle
import tv.own.owntv.features.home.homeRowOrder
import tv.own.owntv.features.look.ExampleDrawings
import tv.own.owntv.features.look.ExamplePicture
import tv.own.owntv.features.look.rememberLookExampleArt
import tv.own.owntv.features.settings.EpgSourcesViewModel
import tv.own.owntv.features.settings.HomeSettingsViewModel
import tv.own.owntv.features.settings.SettingsViewModel
import tv.own.owntv.ui.components.BrandMark
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.Wordmark
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

@Composable
internal fun LibrarySettingsPreview(group: SettingsGroup, vm: SettingsViewModel, rowKey: String?, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        when (group) {
            SettingsGroup.SOURCES -> SourceSummary(vm, rowKey)
            SettingsGroup.LAYOUT -> if (rowKey == SettingsTab.HOME.rowKey) HomeMiniature() else LiveMiniature(vm)
            SettingsGroup.CONTENT -> FilmMiniature(vm)
            SettingsGroup.APP -> StartupMiniature(vm)
            else -> Unit
        }
    }
}

@Composable
private fun Caption(text: String, size: Int, color: Color = StageColors.Text, lines: Int = 1) {
    Text(text, style = stageText(size, 600), color = color, maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun SourceSummary(vm: SettingsViewModel, key: String?) {
    val playlists by vm.loadedSources.collectAsStateWithLifecycle()
    val feeds by koinViewModel<EpgSourcesViewModel>().sources.collectAsStateWithLifecycle()
    val days by vm.guideDaysToKeep.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(10.mpx)) {
        SourceLine(OwnTVIcon.PLAYLIST, playlists?.let {
            pluralStringResource(R.plurals.more_playlist_count, it.size, it.size)
        } ?: "…", key == SettingsTab.SOURCES.rowKey)
        SourceLine(OwnTVIcon.EPG, pluralStringResource(R.plurals.settings_epg_feed_count, feeds.size, feeds.size), key == SettingsTab.EPG.rowKey)
        SourceLine(OwnTVIcon.CLOCK, pluralStringResource(R.plurals.settings_epg_guide_days_value, days, days), key == "guide_days")
    }
}

@Composable
private fun SourceLine(icon: OwnTVIcon, label: String, selected: Boolean) {
    val accent = stageAccent.accent
    Row(
        Modifier.fillMaxWidth().height(64.mpx)
            .background(if (selected) accent.copy(alpha = 0.15f) else StageColors.Raised, RoundedCornerShape(StageRadii.Row))
            .padding(horizontal = 18.mpx),
        horizontalArrangement = Arrangement.spacedBy(18.mpx), verticalAlignment = Alignment.CenterVertically,
    ) {
        OwnTVIcon(icon, accent, Modifier.size(32.mpx))
        Caption(label, 23)
    }
}

@Composable
private fun LiveMiniature(vm: SettingsViewModel) {
    val view by vm.liveView.collectAsStateWithLifecycle()
    val art = rememberLookExampleArt()
    val logos = listOf(ExampleDrawings.kanaal1, ExampleDrawings.kanaal2, ExampleDrawings.kanaal3)
    val titles = listOf(R.string.ap_title, R.string.ap_cook, R.string.ap_quiz, R.string.ap_nature)
    Column(verticalArrangement = Arrangement.spacedBy(9.mpx)) {
        Caption(stringResource(liveViewLabelRes(view)), 21, StageColors.Muted)
        logos.forEachIndexed { index, logo ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.mpx), verticalAlignment = Alignment.CenterVertically) {
                ExamplePicture(art, logo, Modifier.size(72.mpx, 45.mpx))
                if (view == SettingsRepository.LiveView.GUIDE) {
                    repeat(2) { slot ->
                        val current = index == 0 && slot == 0
                        Box(
                            Modifier.weight(if (index == slot) 1.3f else 1f).height(52.mpx)
                                .background(if (current) stageAccent.accent else StageColors.Raised, RoundedCornerShape(8.mpx))
                                .padding(horizontal = 9.mpx),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Caption(stringResource(titles[index + slot]), 17, if (current) stageAccent.onAccent else StageColors.Text, 2)
                        }
                    }
                } else {
                    Column(Modifier.weight(1f).height(52.mpx), verticalArrangement = Arrangement.SpaceEvenly) {
                        Caption(stringResource(titles[index]), 20)
                        StageProgress(when (index) { 0 -> 0.47f; 1 -> 0.72f; else -> 0.18f }, Modifier.fillMaxWidth(), flat = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeMiniature() {
    val config by koinViewModel<HomeSettingsViewModel>().config.collectAsStateWithLifecycle()
    val rows = homeRowOrder(config).take(2)
    val art = rememberLookExampleArt()
    Column(verticalArrangement = Arrangement.spacedBy(10.mpx)) {
        if (rows.isEmpty()) Caption(stringResource(R.string.library_preview_hidden), 21, StageColors.Muted)
        rows.forEachIndexed { index, row ->
            Caption(row.displayTitle(), 20)
            val pictures = when (row) {
                HomeRow.FAVORITE_CHANNELS, HomeRow.RECENT_CHANNELS -> listOf(ExampleDrawings.kanaal1, ExampleDrawings.kanaal2, ExampleDrawings.polder4)
                else -> listOf(ExampleDrawings.haven, ExampleDrawings.polder, ExampleDrawings.natuur)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(9.mpx)) {
                repeat(pictures.size) { i ->
                    ExamplePicture(art, pictures[(i + index) % pictures.size], Modifier.weight(1f).height(74.mpx).clip(RoundedCornerShape(8.mpx)))
                }
            }
        }
    }
}

@Composable
private fun FilmMiniature(vm: SettingsViewModel) {
    val mode by vm.metadataMode.collectAsStateWithLifecycle()
    val title = stringResource(R.string.ap_film)
    Row(horizontalArrangement = Arrangement.spacedBy(20.mpx), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(148.mpx, 222.mpx).clip(RoundedCornerShape(StageRadii.Poster))) {
            ExamplePicture(rememberLookExampleArt(), ExampleDrawings.poster, Modifier.matchParentSize())
            Box(Modifier.padding(10.mpx)) { Caption(title, 21, Color(0xff2a1a08), 2) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.mpx)) {
            Caption(title, 27, lines = 2)
            Caption("2025" + stringResource(R.string.content_metadata_separator) + stringResource(R.string.player_duration_minutes, 112), 19, StageColors.Muted)
            if (mode.enrich) {
                Caption(stringResource(R.string.look_example_plot), 19, StageColors.Body, 4)
            } else {
                Caption(stringResource(R.string.library_preview_playlist), 19, StageColors.Muted, 2)
            }
        }
    }
}

@Composable
private fun StartupMiniature(vm: SettingsViewModel) {
    val icon by vm.appIcon.collectAsStateWithLifecycle()
    val followAccent by vm.brandAccentTriangle.collectAsStateWithLifecycle()
    val mode by vm.startupMode.collectAsStateWithLifecycle()
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.mpx)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.mpx)) {
            BrandMark(icon, 80.mpx, followAccent = followAccent)
            Wordmark(176.mpx, own = StageColors.Text)
        }
        Caption("v${BuildConfig.VERSION_NAME}", 20, StageColors.Muted)
        Box(Modifier.fillMaxWidth().height(1.mpx).background(StageColors.Line))
        Caption(stringResource(R.string.settings_app_startup), 18, StageColors.Muted)
        Caption(startupLabel(mode), 23)
    }
}
