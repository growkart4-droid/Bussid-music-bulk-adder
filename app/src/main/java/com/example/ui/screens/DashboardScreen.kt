package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.ImportBatchManifest
import com.example.data.model.ImportJobStatus
import com.example.data.update.AvailableUpdate
import com.example.data.update.UpdateCheckResult
import com.example.data.update.UpdateSettings
import com.example.ui.components.StatCard
import com.example.ui.components.StatusPill
import com.example.ui.components.StorageGauge
import com.example.ui.components.StorageGaugeCard
import com.example.ui.components.UpdateStatusCard
import com.example.ui.components.cockpitPressScale
import com.example.ui.components.formatBytes
import com.example.ui.components.formatTimestamp
import com.example.ui.components.sourceTypeIcon
import com.example.ui.components.sourceTypeLabel
import com.example.ui.state.DashboardUiState
import com.example.ui.theme.BussidThemeTokens
import com.example.ui.theme.PillShape
import com.example.ui.theme.tabular

@Composable
fun DashboardScreen(
    state: DashboardUiState,
    isDarkTheme: Boolean,
    currentVersion: String,
    updateSettings: UpdateSettings,
    updateCheckResult: UpdateCheckResult,
    onToggleTheme: () -> Unit,
    onNewImportClick: () -> Unit,
    onOpenHistoryClick: () -> Unit,
    onCheckUpdatesClick: () -> Unit,
    onConfigureUpdatesClick: () -> Unit,
    onViewUpdateClick: (AvailableUpdate) -> Unit,
    modifier: Modifier = Modifier
) {
    val previewHero = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_bussid_hero)
    } else null
    val previewEmpty = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_empty_library)
    } else null

    val status = BussidThemeTokens.status
    val ctaInteractionSource = remember { MutableInteractionSource() }

    Box(modifier = modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
                contentPadding = PaddingValues(
                    start = 18.dp,
                    end = 18.dp,
                    top = 14.dp,
                    bottom = 104.dp
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Top Cockpit Header: App Badge + Compact Storage Health Ring + Theme Toggle
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DirectionsBus,
                                contentDescription = stringResource(R.string.app_name),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(22.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                StatusPill(
                                    text = "v$currentVersion",
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    borderColor = status.border
                                )
                            }
                            Text(
                                text = "${formatBytes(state.storageStats.availableBytes)} free • ${formatBytes(state.totalImportedBytes)} library",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        StorageGauge(
                            storageStats = state.storageStats,
                            importedBytes = state.totalImportedBytes,
                            ringSize = 46.dp,
                            strokeWidth = 4.5.dp
                        )
                        IconButton(
                            onClick = onToggleTheme,
                            modifier = Modifier.testTag("toggle_theme_button")
                        ) {
                            Icon(
                                imageVector = if (isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = stringResource(R.string.cd_toggle_theme),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // Automotive Hero Banner Card
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, status.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                        ) {
                            AsyncImage(
                                model = R.drawable.img_bussid_hero,
                                contentDescription = stringResource(R.string.cd_hero_banner),
                                placeholder = previewHero,
                                error = previewHero,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                Color(0x550D0F12),
                                                Color(0x990D0F12),
                                                Color(0xF20D0F12)
                                            )
                                        )
                                    )
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    StatusPill(
                                        text = stringResource(R.string.dashboard_badge_scoped),
                                        containerColor = status.verifiedContainer.copy(alpha = 0.92f),
                                        contentColor = status.onVerifiedContainer,
                                        borderColor = status.verified.copy(alpha = 0.45f),
                                        leadingIcon = Icons.Rounded.VerifiedUser
                                    )
                                    StatusPill(
                                        text = "BUSSID 4.8",
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                                        contentColor = MaterialTheme.colorScheme.primary,
                                        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                                    )
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = stringResource(R.string.dashboard_hero_title),
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = stringResource(R.string.dashboard_hero_subtitle),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color(0xFFD1D7E2),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // Live Import Shortcut Banner when a foreground job is active
                item {
                    AnimatedVisibility(
                        visible = state.activeProgress.isActive,
                        enter = fadeIn() + expandVertically()
                    ) {
                        val prog = state.activeProgress
                        val animatedFraction by animateFloatAsState(
                            targetValue = prog.fraction,
                            animationSpec = spring(stiffness = 260f),
                            label = "dashboardActiveFraction"
                        )
                        val bannerInteraction = remember { MutableInteractionSource() }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .cockpitPressScale(bannerInteraction)
                                .clip(MaterialTheme.shapes.medium)
                                .clickable(
                                    interactionSource = bannerInteraction,
                                    indication = androidx.compose.material3.ripple(),
                                    onClick = onOpenHistoryClick
                                )
                                .testTag("active_import_banner"),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = if (prog.status == ImportJobStatus.PAUSED) {
                                                "Paused: ${prog.playlistName}"
                                            } else {
                                                "Importing: ${prog.playlistName}"
                                            },
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = "${prog.processedCount}/${prog.totalCount}",
                                        style = MaterialTheme.typography.labelSmall.tabular(),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (prog.status == ImportJobStatus.SCANNING || prog.totalCount == 0) {
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(PillShape),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.16f)
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        progress = { animatedFraction },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(PillShape),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.16f)
                                    )
                                }
                            }
                        }
                    }
                }

                // Bento 2-column Stat Cards (Total Tracks & Total Packs)
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        StatCard(
                            label = stringResource(R.string.dashboard_stat_tracks),
                            value = state.totalTracks.toString(),
                            icon = Icons.Rounded.LibraryMusic,
                            accentColor = status.verified,
                            supportingText = formatBytes(state.totalImportedBytes),
                            modifier = Modifier.weight(1f)
                        )
                        StatCard(
                            label = stringResource(R.string.dashboard_stat_packs),
                            value = state.totalPacks.toString(),
                            icon = Icons.Rounded.FolderSpecial,
                            accentColor = MaterialTheme.colorScheme.primary,
                            supportingText = if (state.totalPacks == 1) "pack" else "packs",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Detailed Storage Health Bar Card
                item {
                    StorageGaugeCard(
                        storageStats = state.storageStats,
                        importedBytes = state.totalImportedBytes
                    )
                }

                // Scoped Storage Guarantee Strip
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = status.verifiedContainer.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, status.verified.copy(alpha = 0.28f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = status.verified,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = stringResource(R.string.dashboard_guardrail_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = status.onVerifiedContainer
                                )
                                Text(
                                    text = stringResource(R.string.dashboard_guardrail_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = status.onVerifiedContainer.copy(alpha = 0.82f)
                                )
                            }
                        }
                    }
                }

                // App Updates (GitHub Releases auto-checker)
                item {
                    UpdateStatusCard(
                        currentVersion = currentVersion,
                        settings = updateSettings,
                        checkResult = updateCheckResult,
                        onCheckNow = onCheckUpdatesClick,
                        onConfigureClick = onConfigureUpdatesClick,
                        onViewUpdateClick = onViewUpdateClick
                    )
                }

                // Recent Imported Packs Header
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.dashboard_recent_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        if (state.recentBatches.isNotEmpty()) {
                            TextButton(
                                onClick = onOpenHistoryClick,
                                modifier = Modifier.testTag("view_all_history_button")
                            ) {
                                Text(stringResource(R.string.dashboard_view_all))
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                if (state.recentBatches.isEmpty()) {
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
                                    text = stringResource(R.string.dashboard_empty_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.dashboard_empty_body),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(state.recentBatches, key = { it.batchId }) { batch ->
                        RecentBatchCompactCard(
                            batch = batch,
                            onClick = onOpenHistoryClick
                        )
                    }
                }
            }
        }

        // Anchored Glowing Primary CTA ("New Bulk Import")
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            MaterialTheme.colorScheme.background.copy(alpha = 0.88f),
                            MaterialTheme.colorScheme.background
                        )
                    )
                )
                .padding(horizontal = 18.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Button(
                onClick = onNewImportClick,
                interactionSource = ctaInteractionSource,
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .height(54.dp)
                    .cockpitPressScale(ctaInteractionSource)
                    .shadow(
                        elevation = 16.dp,
                        shape = PillShape,
                        ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                        spotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                    )
                    .testTag("new_bulk_import_button"),
                shape = PillShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.dashboard_cta_new_import),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun RecentBatchCompactCard(
    batch: ImportBatchManifest,
    onClick: () -> Unit
) {
    val status = BussidThemeTokens.status
    val hasWarning = batch.failedCount > 0 || batch.unverifiedWarningCount > 0
    val interactionSource = remember { MutableInteractionSource() }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .cockpitPressScale(interactionSource)
            .clip(MaterialTheme.shapes.medium)
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(),
                onClick = onClick
            )
            .testTag("recent_batch_card_${batch.batchId}"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, status.border)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
            ) {
                Icon(
                    imageVector = sourceTypeIcon(batch.sourceType),
                    contentDescription = sourceTypeLabel(batch.sourceType),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(10.dp)
                        .size(20.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = batch.playlistName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(
                            R.string.history_track_count,
                            batch.tracks.size,
                            formatBytes(batch.totalBytes)
                        ),
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "• ${formatTimestamp(batch.timestampMillis)}",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 1
                    )
                }
            }
            StatusPill(
                text = when {
                    batch.failedCount > 0 -> "${batch.failedCount} fail"
                    batch.unverifiedWarningCount > 0 -> "${batch.unverifiedWarningCount} unv"
                    else -> "Ready"
                },
                containerColor = when {
                    batch.failedCount > 0 -> status.dangerContainer
                    hasWarning -> status.unverifiedContainer
                    else -> status.verifiedContainer
                },
                contentColor = when {
                    batch.failedCount > 0 -> status.onDangerContainer
                    hasWarning -> status.onUnverifiedContainer
                    else -> status.onVerifiedContainer
                }
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Open batch history",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
