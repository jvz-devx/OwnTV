package tv.own.owntv.features.files

import android.graphics.Bitmap
import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import tv.own.owntv.R
import tv.own.owntv.core.files.AudioDetails
import tv.own.owntv.core.files.AudioTags
import tv.own.owntv.core.files.LocalFile
import tv.own.owntv.core.files.LocalFileKind
import tv.own.owntv.features.more.LibraryFrame
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.StageButton
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.stageStillBack
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

@Composable
internal fun FilesCard(
    file: LocalFile,
    media: FilesMediaPreview,
    grid: Boolean,
    selected: Boolean,
    folderCover: LocalFile?,
    onlineCovers: Boolean,
    badge: String?,
    onSelectedArtwork: (Bitmap) -> Unit,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val coverPx = if (grid) AudioDetails.COVER_PX else coverPxFor(with(density) { 96.mpx.roundToPx() })
    val bitmap = key(file, folderCover, onlineCovers, coverPx) {
        // A folder read again brings a new [media]: only what is still missing is tried again.
        produceState<Bitmap?>(null, media) {
            if (value == null) value = if (file.kind == LocalFileKind.AUDIO) {
                val tags = AudioDetails.tags(context, file, coverPx = coverPx)
                media.audioArtwork(context, tags, folderCover, onlineCovers)
                    ?: media.thumbnail(file)
            } else {
                media.thumbnail(file)
            }
        }
    }.value
    if (selected && file.kind == LocalFileKind.AUDIO && bitmap != null) {
        SideEffect { onSelectedArtwork(bitmap) }
    }
    StageSurface(
        onClick = onClick,
        radius = StageRadii.Row,
        modifier = modifier.fillMaxWidth(),
        // The entry the panel is about, while focus is in the panel or on the tools.
        idle = if (selected) Modifier.background(StageColors.ControlFill, RoundedCornerShape(StageRadii.Row)) else Modifier,
        onLongClick = onLongClick,
    ) {
        val detail = badge ?: file.sizeBytes?.takeIf { !grid }?.let { Formatter.formatFileSize(context, it) }
        if (grid) {
            Column(Modifier.fillMaxWidth().padding(StageFrame.RowInset)) {
                FilesArtwork(file, bitmap, Modifier.fillMaxWidth().aspectRatio(16f / 9f), showFormat = true)
                Row(Modifier.fillMaxWidth().padding(top = 10.mpx), horizontalArrangement = Arrangement.spacedBy(10.mpx), verticalAlignment = Alignment.CenterVertically) {
                    Text(file.name, Modifier.weight(1f), color = StageColors.Text, style = stageText(26, 600), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    detail?.let {
                        Text(it, color = StageColors.Muted, style = stageText(22, 500), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().height(LibraryFrame.RowHeight).padding(horizontal = StageFrame.RowInset),
                horizontalArrangement = Arrangement.spacedBy(20.mpx),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilesArtwork(file, bitmap, Modifier.width(96.mpx).height(60.mpx), compact = true)
                Text(file.name, Modifier.weight(1f), color = StageColors.Text, style = stageText(30, 600), maxLines = 1, overflow = TextOverflow.Ellipsis)
                detail?.let {
                    Text(it, color = StageColors.Muted, style = stageText(24, 500), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** The panel about the entry in focus: its picture, what it is, and what can be done with it. */
@Composable
internal fun FilesDetails(
    file: LocalFile,
    media: FilesMediaPreview,
    sidecarSubtitles: Boolean,
    audioArtwork: Bitmap?,
    onOpen: () -> Unit,
    onActions: () -> Unit,
    openFocus: FocusRequester,
    fileFocus: FocusRequester,
    checkSidecarSubtitles: (suspend () -> Boolean)? = null,
) = key(file) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val directory = file.kind == LocalFileKind.FOLDER
    val audio = file.kind == LocalFileKind.AUDIO
    val panelDrawnPx = with(density) { 140.mpx.roundToPx() }
    val panelCoverPx = coverPxFor(panelDrawnPx)
    val latestAudioArtwork by rememberUpdatedState(audioArtwork)
    val details by produceState<FilesMediaDetails?>(null, file, media) {
        if (!directory && !audio) {
            delay(150)
            value = media.details(file)
        }
    }
    val asyncSidecarSubtitles by produceState(sidecarSubtitles, file, sidecarSubtitles, checkSidecarSubtitles) {
        if (!sidecarSubtitles && checkSidecarSubtitles != null && file.kind == LocalFileKind.VIDEO) {
            delay(150)
            value = checkSidecarSubtitles()
        } else {
            value = sidecarSubtitles
        }
    }
    val tags by produceState<AudioTags?>(null, file, panelCoverPx) {
        if (audio) {
            delay(150)
            // Decode a panel-sized cover when the row bitmap is smaller than the 140 mpx panel box.
            val currentArt = latestAudioArtwork
            val needsLargerArt = currentArt == null || maxOf(currentArt.width, currentArt.height) < panelDrawnPx
            value = AudioDetails.tags(context, file, coverPx = if (needsLargerArt) panelCoverPx else 0)
        }
    }
    val resolution = details?.let {
        val width = it.width ?: return@let null
        val height = it.height ?: return@let null
        buildString {
            append(width)
            append('×')
            append(height)
        }
    }
    val fields = listOfNotNull(
        file.extension.uppercase().takeIf { !directory && it.isNotEmpty() },
        resolution,
        (tags?.durationMs ?: details?.durationMs)?.let { android.text.format.DateUtils.formatElapsedTime(it / 1000) },
        file.sizeBytes?.let { Formatter.formatFileSize(context, it) },
    )
    val kindLabel = when (file.kind) {
        LocalFileKind.VIDEO -> R.string.player_stream_video
        LocalFileKind.AUDIO -> R.string.player_stream_audio
        else -> null
    }
    val separator = stringResource(R.string.sync_counts_separator)
    val title = tags?.title ?: file.name
    val artistAlbum = listOfNotNull(tags?.artist, tags?.album).joinToString(separator)
    Column(verticalArrangement = Arrangement.spacedBy(12.mpx)) {
        if (directory || audio) FilesArtwork(file, tags?.artwork ?: audioArtwork, Modifier.size(140.mpx))
        else FilesArtwork(file, media, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        Text(title, color = StageColors.Text, style = stageText(32, 700), maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (artistAlbum.isNotEmpty()) {
            Text(artistAlbum, color = StageColors.Body, style = stageText(24, 500), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val facts = listOfNotNull(kindLabel?.let { stringResource(it) }) + fields
        if (facts.isNotEmpty()) {
            Text(facts.joinToString(separator), color = StageColors.Muted, style = stageText(24, 500), maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (title != file.name) {
            Text(file.name, color = StageColors.Dim, style = stageText(22, 500), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (asyncSidecarSubtitles || details?.hasSubtitles == true) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.mpx), verticalAlignment = Alignment.CenterVertically) {
                OwnTVIcon(OwnTVIcon.SUBTITLE, StageColors.Muted, Modifier.size(24.mpx))
                Text(stringResource(R.string.player_tool_subtitles), color = StageColors.Muted, style = stageText(24, 500), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Column(Modifier.padding(top = 8.mpx).focusGroup(), verticalArrangement = Arrangement.spacedBy(10.mpx)) {
            StageButton(
                stringResource(if (directory) R.string.settings_key_open else R.string.content_play), onOpen,
                modifier = Modifier.fillMaxWidth().focusRequester(openFocus).focusProperties { start = fileFocus },
                icon = if (directory) OwnTVIcon.FOLDER else OwnTVIcon.PLAY,
            )
            if (!directory) {
                StageButton(
                    stringResource(R.string.settings_key_actions), onActions,
                    modifier = Modifier.fillMaxWidth().focusProperties { start = fileFocus }, icon = OwnTVIcon.MORE,
                )
            }
        }
    }
}

@Composable
private fun FilesArtwork(
    file: LocalFile,
    media: FilesMediaPreview,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    showFormat: Boolean = false,
) = key(file) {
    val bitmap by produceState<Bitmap?>(null, file, media) { if (value == null) value = media.thumbnail(file) }
    FilesArtwork(file, bitmap, modifier, compact, showFormat)
}

@Composable
private fun FilesArtwork(
    file: LocalFile,
    bitmap: Bitmap?,
    modifier: Modifier,
    compact: Boolean = false,
    showFormat: Boolean = false,
) {
    val icon = when (file.kind) {
        LocalFileKind.FOLDER -> OwnTVIcon.FOLDER
        LocalFileKind.AUDIO -> OwnTVIcon.EQ
        else -> OwnTVIcon.VIDEO
    }
    Box(modifier.clip(RoundedCornerShape(StageRadii.Plate)).background(stageStillBack), contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            val image = remember(bitmap) { bitmap.asImageBitmap() }
            Image(image, contentDescription = null, modifier = Modifier.matchParentSize(),
                contentScale = if (file.kind == LocalFileKind.AUDIO) ContentScale.Fit else ContentScale.Crop)
        } else {
            OwnTVIcon(icon, StageColors.Muted, Modifier.size(if (compact) 32.mpx else 56.mpx))
        }
        if (showFormat && file.kind != LocalFileKind.FOLDER && file.extension.isNotEmpty()) {
            Box(
                Modifier.align(Alignment.BottomEnd).padding(8.mpx)
                    .background(Color.Black.copy(alpha = .74f), RoundedCornerShape(6.mpx))
                    .padding(horizontal = 8.mpx, vertical = 4.mpx),
            ) {
                Text(file.extension.uppercase(), color = Color.White, style = stageText(22, 600), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Ceiling passed to [AudioDetails.tags] so power-of-two halving never produces fewer than [drawnPx]
 * pixels (capped at [AudioDetails.COVER_PX], the previous full ceiling).
 */
internal fun coverPxFor(drawnPx: Int): Int = (drawnPx.coerceAtLeast(1) * 2).coerceAtMost(AudioDetails.COVER_PX)
