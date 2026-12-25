package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.BundleExportResult
import com.example.data.model.ImportBatchManifest
import com.example.data.model.ImportJobProgress
import com.example.data.model.ImportJobStatus
import com.example.ui.components.AnimatedProgressRing
import com.example.ui.components.StatusPill
import com.example.ui.components.formatBytes
import com.example.ui.components.formatTimestamp
import com.example.ui.components.sourceTypeIcon
import com.example.ui.components.sourceTypeLabel
import com.example.ui.theme.BussidThemeTokens
import com.example.ui.theme.PillShape
import com.example.ui.theme.tabular
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    progress: ImportJobProgress,
    batches: List<ImportBatchManifest>,
    rollingBackBatchId: String?,
    isExportingBundle: Boolean,
    bundleExportResult: BundleExportResult?,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onDismissProgress: () -> Unit,
    onConfirmRollback: (ImportBatchManifest) -> Unit,
    onExportBundle: (Uri, ImportBatchManifest?, String) -> Unit,
    onDismissBundleResult: () -> Unit,
    modifier: Modifier = Modifier
) {
    val status = BussidThemeTokens.status
    var pendingRollbackBatch by remember { mutableStateOf<ImportBatchManifest?>(null) }
    var pendingExportBatch by remember { mutableStateOf<ImportBatchManifest?>(null) }
    var pendingExportFileName by remember { mutableStateOf("bussid_v48_bundle.zip") }

    val createBundleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            onExportBundle(uri, pendingExportBatch, pendingExportFileName)
        }
    }

    fun requestBundleExport(batch: ImportBatchManifest?) {
        pendingExportBatch = batch
        pendingExportFileName = if (batch != null) {
            "bussid_${batch.sanitizedPlaylistName.lowercase().replace(' ', '_')}_bundle.zip"
        } else {
            "bussid_v48_bundle.zip"
        }
        createBundleLauncher.launch(pendingExportFileName)
    }

    val previewEmpty = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_empty_library)
    } else null

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.history_screen_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Live foreground import deck & manifest-tracked URI rollback",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Live Import Progress Deck + Post-Import "Ready for BUSSID Picker" Card
            item {
                AnimatedVisibility(
                    visible = progress.status != ImportJobStatus.IDLE,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        LiveProgressCard(
                            progress = progress,
                            onPause = onPause,
                            onResume = onResume,
                            onCancel = onCancel,
                            onDismiss = onDismissProgress
                        )
                        val showPickerSummary = progress.status == ImportJobStatus.COMPLETED ||
                            ((progress.status == ImportJobStatus.CANCELLED || progress.status == ImportJobStatus.FAILED) &&
                                progress.processedCount > 0)
                        if (showPickerSummary) {
                            val matchingBatch = batches.firstOrNull { it.batchId == progress.batchId }
                            ReadyForBussidPickerCard(
                                progress = progress,
                                isExportingBundle = isExportingBundle,
                                canExportBundle = batches.isNotEmpty(),
                                onExportBundleClick = { requestBundleExport(matchingBatch) }
                            )
                        }
                    }
                }
            }

            // Secondary Backup / ADB / Root Bundle Export Deck
            if (batches.isNotEmpty()) {
                item {
                    BundleExportCard(
                        batchCount = batches.size,
                        trackCount = batches.sumOf { it.tracks.size },
                        isExporting = isExportingBundle,
                        disabled = progress.isActive || isExportingBundle,
                        onExportAllClick = { requestBundleExport(null) }
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.history_manifest_heading),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (batches.isNotEmpty()) {
                        StatusPill(
                            text = "${batches.size} saved",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            borderColor = status.border
                        )
                    }
                }
            }

            if (batches.isEmpty()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, status.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            AsyncImage(
                                model = R.drawable.img_empty_library,
                                contentDescription = stringResource(R.string.cd_empty_illustration),
                                placeholder = previewEmpty,
                                error = previewEmpty,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(4f / 3f)
                                    .clip(MaterialTheme.shapes.medium)
                            )
                            Text(
                                text = stringResource(R.string.history_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.history_empty_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(batches, key = { _, b -> b.batchId }) { index, batch ->
                    TimelineBatchItem(
                        batch = batch,
                        isFirst = index == 0,
                        isLast = index == batches.lastIndex,
                        isRollingBack = rollingBackBatchId == batch.batchId,
                        rollbackDisabled = rollingBackBatchId != null || progress.isActive || isExportingBundle,
                        exportDisabled = progress.isActive || isExportingBundle,
                        onExportClick = { requestBundleExport(batch) },
                        onRollbackClick = { pendingRollbackBatch = batch }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(14.dp)) }
        }
    }

    // Sleek Confirmation ModalBottomSheet for Manifest Rollback
    pendingRollbackBatch?.let { batch ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { pendingRollbackBatch = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = status.dangerContainer,
                        border = BorderStroke(1.dp, status.danger.copy(alpha = 0.4f))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestoreFromTrash,
                            contentDescription = null,
                            tint = status.danger,
                            modifier = Modifier
                                .padding(12.dp)
                                .size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.rollback_dialog_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Music/BUSSID/${batch.sanitizedPlaylistName}/",
                            style = MaterialTheme.typography.labelSmall,
                            color = status.danger,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, status.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(
                            R.string.rollback_dialog_body,
                            batch.tracks.size,
                            batch.playlistName
                        ),
                        style = MaterialTheme.typography.bodyMedium.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { pendingRollbackBatch = null },
                        shape = PillShape,
                        border = BorderStroke(1.dp, status.border),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("cancel_rollback_button")
                    ) {
                        Text(stringResource(R.string.rollback_cancel))
                    }
                    Button(
                        onClick = {
                            pendingRollbackBatch = null
                            onConfirmRollback(batch)
                        },
                        shape = PillShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = status.danger,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("confirm_rollback_button")
                    ) {
                        Text(
                            text = stringResource(R.string.rollback_confirm, batch.tracks.size),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    // Verified BUSSID v4.8 Bundle Export Result Bottom Sheet
    bundleExportResult?.let { result ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissBundleResult,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (result.integrityVerified) status.verifiedContainer else status.unverifiedContainer,
                        border = BorderStroke(
                            1.dp,
                            (if (result.integrityVerified) status.verified else status.unverified).copy(alpha = 0.45f)
                        )
                    ) {
                        Icon(
                            imageVector = if (result.integrityVerified) Icons.Rounded.Verified else Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = if (result.integrityVerified) status.verified else status.unverified,
                            modifier = Modifier
                                .padding(12.dp)
                                .size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.bundle_result_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = result.fileName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                StatusPill(
                    text = if (result.integrityVerified) {
                        stringResource(R.string.bundle_result_verified)
                    } else {
                        stringResource(R.string.bundle_result_warnings)
                    },
                    containerColor = if (result.integrityVerified) status.verifiedContainer else status.unverifiedContainer,
                    contentColor = if (result.integrityVerified) status.onVerifiedContainer else status.onUnverifiedContainer,
                    borderColor = (if (result.integrityVerified) status.verified else status.unverified).copy(alpha = 0.4f),
                    leadingIcon = if (result.integrityVerified) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CountChip(
                        label = "Playlists",
                        value = result.playlistCount,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    CountChip(
                        label = "Track IDs",
                        value = result.trackCount,
                        color = status.verified,
                        modifier = Modifier.weight(1f)
                    )
                    CountChip(
                        label = "Bundled",
                        value = result.audioFilesBundled,
                        color = status.converted,
                        modifier = Modifier.weight(1f)
                    )
                    CountChip(
                        label = "Missing",
                        value = result.missingAudioCount,
                        color = if (result.missingAudioCount > 0) status.danger else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text(
                    text = "${stringResource(R.string.bundle_result_contents)} (${formatBytes(result.totalBytes)})",
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (result.nonMp3WarningCount > 0) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = status.unverifiedContainer,
                        border = BorderStroke(1.dp, status.unverified.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "${result.nonMp3WarningCount} non-MP3 track(s) kept their original extension to avoid corrupting headers. Transcode to .mp3 (44.1 kHz, 128–192 kbps) for best BUSSID compatibility.",
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = status.onUnverifiedContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (result.integrityErrors.isNotEmpty()) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = status.dangerContainer,
                        border = BorderStroke(1.dp, status.danger.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = result.integrityErrors.joinToString("\n"),
                            style = MaterialTheme.typography.bodySmall,
                            color = status.onDangerContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Button(
                    onClick = onDismissBundleResult,
                    shape = PillShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("dismiss_bundle_result_button")
                ) {
                    Text("Done", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun LiveProgressCard(
    progress: ImportJobProgress,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    val statusColors = BussidThemeTokens.status
    val animatedFraction by animateFloatAsState(
        targetValue = progress.fraction,
        animationSpec = spring(stiffness = 240f),
        label = "liveLinearFraction"
    )

    val (statusText, statusColor, statusContainer, statusIcon) = when (progress.status) {
        ImportJobStatus.SCANNING -> Quad(
            stringResource(R.string.history_status_scanning),
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.primaryContainer,
            Icons.Rounded.Folder
        )
        ImportJobStatus.RUNNING -> Quad(
            stringResource(R.string.history_status_running),
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.primaryContainer,
            Icons.Rounded.PlayArrow
        )
        ImportJobStatus.PAUSED -> Quad(
            stringResource(R.string.history_status_paused),
            statusColors.unverified,
            MaterialTheme.colorScheme.surfaceContainerHighest,
            Icons.Rounded.Pause
        )
        ImportJobStatus.COMPLETED -> Quad(
            stringResource(R.string.history_status_completed),
            statusColors.verified,
            statusColors.verifiedContainer,
            Icons.Rounded.CheckCircle
        )
        ImportJobStatus.CANCELLED -> Quad(
            stringResource(R.string.history_status_cancelled),
            MaterialTheme.colorScheme.onSurfaceVariant,
            MaterialTheme.colorScheme.surfaceContainerHigh,
            Icons.Rounded.Cancel
        )
        ImportJobStatus.FAILED -> Quad(
            stringResource(R.string.history_status_failed),
            statusColors.danger,
            statusColors.dangerContainer,
            Icons.Rounded.ErrorOutline
        )
        ImportJobStatus.IDLE -> Quad("", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer, Icons.Rounded.Folder)
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            width = 1.dp,
            color = if (progress.isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
            else statusColors.border
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("live_progress_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top Row: Animated Circular Progress Ring + Playlist Title & Status Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AnimatedProgressRing(
                    progress = if (progress.totalCount > 0) progress.fraction else 0f,
                    color = statusColor,
                    ringSize = 72.dp,
                    strokeWidth = 6.5.dp
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            text = statusText,
                            containerColor = statusContainer,
                            contentColor = statusColor,
                            borderColor = statusColor.copy(alpha = 0.35f),
                            leadingIcon = statusIcon
                        )
                        if (progress.totalChunks > 0 && progress.isActive) {
                            Text(
                                text = stringResource(
                                    R.string.history_chunk_label,
                                    progress.currentChunk.coerceAtLeast(1),
                                    progress.totalChunks
                                ),
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Text(
                        text = progress.playlistName.ifBlank { stringResource(R.string.history_active_title) },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    // Smooth animated track name ticker
                    if (progress.isActive && progress.currentTrackName.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp)
                            )
                            AnimatedContent(
                                targetState = progress.currentTrackName,
                                transitionSpec = {
                                    (fadeIn() + slideInVertically { it / 2 }) togetherWith
                                        (fadeOut() + slideOutVertically { -it / 2 })
                                },
                                label = "currentTrackTicker"
                            ) { trackName ->
                                Text(
                                    text = trackName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else if (progress.bytesWritten > 0L) {
                        Text(
                            text = "${formatBytes(progress.bytesWritten)} written",
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Linear progress rail
            if (progress.status == ImportJobStatus.SCANNING || (progress.isActive && progress.totalCount == 0)) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(PillShape),
                    color = statusColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            } else {
                LinearProgressIndicator(
                    progress = { animatedFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(PillShape),
                    color = statusColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            }

            if (!progress.lastError.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (progress.status == ImportJobStatus.FAILED) {
                        statusColors.dangerContainer
                    } else {
                        statusColors.unverifiedContainer
                    },
                    border = BorderStroke(
                        1.dp,
                        if (progress.status == ImportJobStatus.FAILED) statusColors.danger.copy(alpha = 0.35f)
                        else statusColors.unverified.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = progress.lastError,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (progress.status == ImportJobStatus.FAILED) {
                            statusColors.onDangerContainer
                        } else {
                            statusColors.onUnverifiedContainer
                        },
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            // Live Tabular Counter Tiles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CountChip(
                    label = stringResource(R.string.history_stat_processed),
                    value = progress.processedCount,
                    color = statusColors.verified,
                    modifier = Modifier.weight(1f)
                )
                CountChip(
                    label = stringResource(R.string.history_stat_skipped),
                    value = progress.skippedCount,
                    color = statusColors.unverified,
                    modifier = Modifier.weight(1f)
                )
                CountChip(
                    label = stringResource(R.string.history_stat_failed),
                    value = progress.failedCount,
                    color = statusColors.danger,
                    modifier = Modifier.weight(1f)
                )
                CountChip(
                    label = stringResource(R.string.history_stat_total),
                    value = progress.totalCount,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }

            // Control Buttons
            if (progress.isActive) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (progress.status == ImportJobStatus.PAUSED) {
                        Button(
                            onClick = onResume,
                            shape = PillShape,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("resume_import_button")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.history_action_resume))
                        }
                    } else {
                        OutlinedButton(
                            onClick = onPause,
                            shape = PillShape,
                            border = BorderStroke(1.dp, statusColors.border),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("pause_import_button")
                        ) {
                            Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.history_action_pause))
                        }
                    }
                    OutlinedButton(
                        onClick = onCancel,
                        shape = PillShape,
                        border = BorderStroke(1.dp, statusColors.danger.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("cancel_import_button"),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = statusColors.danger
                        )
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.history_action_cancel))
                    }
                }
            } else {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("dismiss_progress_button")
                    ) {
                        Text(stringResource(R.string.history_action_dismiss))
                    }
                }
            }
        }
    }
}

@Composable
private fun CountChip(
    label: String,
    value: Int,
    color: Color,
    modifier: Modifier = Modifier
) {
    val status = BussidThemeTokens.status
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, status.borderSubtle)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.titleMedium.tabular(),
                fontWeight = FontWeight.Bold,
                color = color,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TimelineBatchItem(
    batch: ImportBatchManifest,
    isFirst: Boolean,
    isLast: Boolean,
    isRollingBack: Boolean,
    rollbackDisabled: Boolean,
    exportDisabled: Boolean,
    onExportClick: () -> Unit,
    onRollbackClick: () -> Unit
) {
    val status = BussidThemeTokens.status
    val nodeColor = when {
        batch.failedCount > 0 -> status.danger
        batch.unverifiedWarningCount > 0 -> status.unverified
        else -> status.verified
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Vertical timeline rail with status dot
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .width(16.dp)
                .fillMaxHeight()
        ) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(22.dp)
                    .background(if (isFirst) Color.Transparent else status.border)
            )
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(nodeColor)
            )
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .weight(1f)
                    .background(if (isLast) Color.Transparent else status.border)
            )
        }

        BatchManifestCard(
            batch = batch,
            isRollingBack = isRollingBack,
            rollbackDisabled = rollbackDisabled,
            exportDisabled = exportDisabled,
            onExportClick = onExportClick,
            onRollbackClick = onRollbackClick,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun BatchManifestCard(
    batch: ImportBatchManifest,
    isRollingBack: Boolean,
    rollbackDisabled: Boolean,
    exportDisabled: Boolean,
    onExportClick: () -> Unit,
    onRollbackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val status = BussidThemeTokens.status
    var expanded by remember(batch.batchId) { mutableStateOf(false) }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, status.border),
        modifier = modifier
            .fillMaxWidth()
            .testTag("manifest_batch_card_${batch.batchId}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
                ) {
                    Icon(
                        imageVector = sourceTypeIcon(batch.sourceType),
                        contentDescription = sourceTypeLabel(batch.sourceType),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(9.dp)
                            .size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = batch.playlistName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = formatTimestamp(batch.timestampMillis),
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Playlist folder pill
            StatusPill(
                text = stringResource(R.string.history_manifest_path, batch.sanitizedPlaylistName),
                containerColor = status.verifiedContainer.copy(alpha = 0.55f),
                contentColor = status.onVerifiedContainer,
                borderColor = status.verified.copy(alpha = 0.3f),
                leadingIcon = Icons.Rounded.FolderOpen
            )

            // Stats pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPill(
                    text = stringResource(
                        R.string.history_track_count,
                        batch.tracks.size,
                        formatBytes(batch.totalBytes)
                    ),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    borderColor = status.border
                )
                if (batch.convertedCount > 0) {
                    StatusPill(
                        text = "${batch.convertedCount} conv",
                        containerColor = status.convertedContainer,
                        contentColor = status.onConvertedContainer
                    )
                }
                if (batch.skippedCount > 0) {
                    StatusPill(
                        text = "${batch.skippedCount} skip",
                        containerColor = status.unverifiedContainer,
                        contentColor = status.onUnverifiedContainer
                    )
                }
                if (batch.failedCount > 0) {
                    StatusPill(
                        text = "${batch.failedCount} fail",
                        containerColor = status.dangerContainer,
                        contentColor = status.onDangerContainer
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.testTag("toggle_manifest_tracks_${batch.batchId}")
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (expanded) {
                            stringResource(R.string.history_hide_tracks)
                        } else {
                            stringResource(R.string.history_show_tracks)
                        }
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onExportClick,
                        enabled = !exportDisabled,
                        shape = PillShape,
                        border = BorderStroke(1.dp, status.converted.copy(alpha = 0.45f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("export_batch_bundle_${batch.batchId}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderZip,
                            contentDescription = "Export bundle",
                            tint = status.converted,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    // Subtle outlined Coral Rollback button
                    OutlinedButton(
                        onClick = onRollbackClick,
                        enabled = !rollbackDisabled,
                        shape = PillShape,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = status.danger
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (rollbackDisabled) status.border
                            else status.danger.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("rollback_button_${batch.batchId}")
                    ) {
                        if (isRollingBack) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = status.danger
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.history_action_rollback))
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = status.borderSubtle)
                    batch.tracks.take(25).forEach { track ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            val displayName = if (track.wasConverted) {
                                "${track.storedFileName} (converted)"
                            } else {
                                track.storedFileName
                            }
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${track.sourceHashSha256.take(12)}… • ${formatBytes(track.sizeBytes)} • ${track.destinationUri}",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (batch.tracks.size > 25) {
                        Text(
                            text = "+ ${batch.tracks.size - 25} more track(s) logged in import_manifest.json",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BundleExportCard(
    batchCount: Int,
    trackCount: Int,
    isExporting: Boolean,
    disabled: Boolean,
    onExportAllClick: () -> Unit
) {
    val status = BussidThemeTokens.status
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = status.convertedContainer.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, status.converted.copy(alpha = 0.42f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("bundle_export_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = status.converted.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, status.converted.copy(alpha = 0.35f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderZip,
                        contentDescription = null,
                        tint = status.converted,
                        modifier = Modifier
                            .padding(9.dp)
                            .size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.bundle_export_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "$batchCount pack(s) • $trackCount track(s) • tracks.txt + playlists.txt + .m3u",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = status.converted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = stringResource(R.string.bundle_export_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = onExportAllClick,
                enabled = !disabled,
                shape = PillShape,
                border = BorderStroke(1.dp, status.converted.copy(alpha = 0.55f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = status.converted),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("export_all_bundle_button")
            ) {
                if (isExporting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = status.converted
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.bundle_export_working))
                } else {
                    Icon(
                        imageVector = Icons.Rounded.FolderZip,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.bundle_export_action))
                }
            }
        }
    }
}

@Composable
private fun ReadyForBussidPickerCard(
    progress: ImportJobProgress,
    isExportingBundle: Boolean,
    canExportBundle: Boolean,
    onExportBundleClick: () -> Unit
) {
    val status = BussidThemeTokens.status
    val clipboard = LocalClipboardManager.current
    var pathCopied by remember(progress.targetFolderPath) { mutableStateOf(false) }

    LaunchedEffect(pathCopied) {
        if (pathCopied) {
            delay(2000)
            pathCopied = false
        }
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = status.verifiedContainer.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, status.verified.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ready_for_bussid_picker_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = status.verified.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, status.verified.copy(alpha = 0.35f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = status.verified,
                        modifier = Modifier
                            .padding(9.dp)
                            .size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.history_picker_ready_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = progress.targetFolderPath,
                        style = MaterialTheme.typography.labelSmall,
                        color = status.verified,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(progress.targetFolderPath))
                        pathCopied = true
                    },
                    shape = PillShape,
                    border = BorderStroke(1.dp, status.verified.copy(alpha = 0.5f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("copy_path_button")
                ) {
                    AnimatedContent(
                        targetState = pathCopied,
                        label = "copyPathState"
                    ) { copied ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = if (copied) "Path copied" else "Copy folder path",
                                tint = status.verified,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (copied) "Copied" else "Copy",
                                style = MaterialTheme.typography.labelSmall,
                                color = status.verified
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CountChip(
                    label = stringResource(R.string.history_picker_verified),
                    value = progress.verifiedCount,
                    color = status.verified,
                    modifier = Modifier.weight(1f)
                )
                CountChip(
                    label = stringResource(R.string.history_picker_converted),
                    value = progress.convertedCount,
                    color = status.converted,
                    modifier = Modifier.weight(1f)
                )
                CountChip(
                    label = stringResource(R.string.history_picker_skipped),
                    value = progress.skippedCount,
                    color = status.unverified,
                    modifier = Modifier.weight(1f)
                )
                CountChip(
                    label = stringResource(R.string.history_picker_unverified),
                    value = progress.unverifiedCount,
                    color = if (progress.unverifiedCount > 0) status.danger else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            }

            if (progress.collisionSkippedCount > 0) {
                Text(
                    text = stringResource(
                        R.string.history_picker_collision_note,
                        progress.collisionSkippedCount
                    ),
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (progress.unverifiedCount > 0) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = status.unverifiedContainer,
                    border = BorderStroke(1.dp, status.unverified.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = status.unverified,
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(16.dp)
                        )
                        Text(
                            text = stringResource(
                                R.string.history_picker_unverified_note,
                                progress.unverifiedCount
                            ),
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = status.onUnverifiedContainer
                        )
                    }
                }
            }

            Text(
                text = stringResource(R.string.history_picker_ownership_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (canExportBundle) {
                OutlinedButton(
                    onClick = onExportBundleClick,
                    enabled = !isExportingBundle,
                    shape = PillShape,
                    border = BorderStroke(1.dp, status.converted.copy(alpha = 0.55f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = status.converted),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("picker_export_bundle_button")
                ) {
                    if (isExportingBundle) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = status.converted
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.bundle_export_working))
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.FolderZip,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.bundle_export_action))
                    }
                }
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
