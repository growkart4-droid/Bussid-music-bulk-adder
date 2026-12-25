package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.TextFormat
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.model.ChunkOption
import com.example.data.model.CollisionPolicy
import com.example.data.model.CollisionRiskReport
import com.example.data.model.SourceType
import com.example.ui.components.StatusPill
import com.example.ui.components.cockpitPressScale
import com.example.ui.state.ImportSetupUiState
import com.example.ui.theme.BussidThemeTokens
import com.example.ui.theme.PillShape
import com.example.ui.theme.tabular

@Composable
fun ImportSetupScreen(
    state: ImportSetupUiState,
    isImportRunning: Boolean,
    processorName: String,
    onSelectSourceType: (SourceType) -> Unit,
    onFolderPicked: (android.net.Uri) -> Unit,
    onFilesPicked: (List<android.net.Uri>) -> Unit,
    onZipPicked: (android.net.Uri) -> Unit,
    onPlaylistNameChange: (String) -> Unit,
    onDedupeToggle: (Boolean) -> Unit,
    onSanitizeToggle: (Boolean) -> Unit,
    onCollisionPolicyChange: (CollisionPolicy) -> Unit,
    onChunkOptionChange: (ChunkOption) -> Unit,
    onNotificationDeniedChange: (Boolean) -> Unit,
    onSharedAudioPermissionChanged: (Boolean) -> Unit,
    onStartImport: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val status = BussidThemeTokens.status
    var showNotifRationale by remember { mutableStateOf(false) }

    // SDK-gated optional read permission for pre-import Music/BUSSID/ collision scanning.
    val audioReadPermission = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    LaunchedEffect(audioReadPermission) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            audioReadPermission
        ) == PackageManager.PERMISSION_GRANTED
        onSharedAudioPermissionChanged(granted)
    }

    val audioReadPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onSharedAudioPermissionChanged(granted)
    }

    // Storage Access Framework launchers (zero broad storage permissions required).
    val folderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri -> if (uri != null) onFolderPicked(uri) }

    val multiAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> if (uris.isNotEmpty()) onFilesPicked(uris) }

    val zipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onZipPicked(uri) }

    // Graceful Android 13+ POST_NOTIFICATIONS runtime request.
    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onNotificationDeniedChange(!granted)
        onStartImport()
    }

    fun launchPickerFor(type: SourceType) {
        onSelectSourceType(type)
        when (type) {
            SourceType.FOLDER -> folderLauncher.launch(null)
            SourceType.MULTIPLE_FILES -> multiAudioLauncher.launch(
                arrayOf(
                    "audio/mpeg",
                    "audio/ogg",
                    "audio/wav",
                    "audio/x-wav",
                    "audio/aiff",
                    "audio/x-aiff",
                    "audio/mp4",
                    "audio/x-m4a",
                    "audio/aac",
                    "audio/flac",
                    "audio/*"
                )
            )
            SourceType.ZIP_ARCHIVE -> zipLauncher.launch(
                arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
            )
        }
    }

    fun handleStartClicked() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted && !state.notificationPermissionDenied) {
                showNotifRationale = true
                return
            }
        }
        onStartImport()
    }

    val presetPlaylists = remember(state.existingPlaylists) {
        (state.existingPlaylists + listOf("Highway Mix", "Night Cruise", "Dangdut", "Slow Bass"))
            .distinct()
            .take(6)
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.import_screen_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = stringResource(R.string.dashboard_hero_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Explicit Unrooted vs Root/ADB Scoped Storage notice
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = status.convertedContainer.copy(alpha = 0.42f),
                    border = BorderStroke(1.dp, status.converted.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("scoped_storage_mode_notice")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = status.converted,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(18.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.import_scoped_mode_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = status.onConvertedContainer
                            )
                            Text(
                                text = stringResource(R.string.import_scoped_mode_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = status.onConvertedContainer.copy(alpha = 0.88f)
                            )
                        }
                    }
                }
            }

            // Section 1: Segmented Source Selector Cards
            item {
                SectionLabel(stringResource(R.string.import_section_source))
                Spacer(modifier = Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SourceOptionCard(
                        title = stringResource(R.string.import_source_folder),
                        description = stringResource(R.string.import_source_folder_desc),
                        icon = Icons.Rounded.FolderCopy,
                        selected = state.sourceType == SourceType.FOLDER,
                        onClick = { launchPickerFor(SourceType.FOLDER) },
                        testTag = "source_folder_card"
                    )
                    SourceOptionCard(
                        title = stringResource(R.string.import_source_files),
                        description = stringResource(R.string.import_source_files_desc),
                        icon = Icons.Rounded.AudioFile,
                        selected = state.sourceType == SourceType.MULTIPLE_FILES,
                        onClick = { launchPickerFor(SourceType.MULTIPLE_FILES) },
                        testTag = "source_files_card"
                    )
                    SourceOptionCard(
                        title = stringResource(R.string.import_source_zip),
                        description = stringResource(R.string.import_source_zip_desc),
                        icon = Icons.Rounded.FolderZip,
                        selected = state.sourceType == SourceType.ZIP_ARCHIVE,
                        onClick = { launchPickerFor(SourceType.ZIP_ARCHIVE) },
                        testTag = "source_zip_card"
                    )
                }
            }

            // Selected Source Summary
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (state.selectedUris.isNotEmpty()) {
                        status.verifiedContainer.copy(alpha = 0.35f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    border = BorderStroke(
                        1.dp,
                        if (state.selectedUris.isNotEmpty()) status.verified.copy(alpha = 0.45f)
                        else status.border
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        when {
                            state.isScanningSelection -> CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.5.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            state.selectedUris.isNotEmpty() -> Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = stringResource(R.string.import_source_ready),
                                tint = status.verified,
                                modifier = Modifier.size(22.dp)
                            )
                            else -> Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = state.sourceLabel.ifBlank {
                                    stringResource(R.string.import_source_none)
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (state.isScanningSelection) {
                                Text(
                                    text = stringResource(R.string.import_scanning_source),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else if (state.selectedUris.isNotEmpty()) {
                                val detailText = if (state.sourceType == SourceType.ZIP_ARCHIVE && state.detectedTrackCount == 0) {
                                    stringResource(R.string.import_zip_ready, state.sourceLabel)
                                } else {
                                    stringResource(R.string.import_found_tracks, state.detectedTrackCount)
                                }
                                Text(
                                    text = detailText,
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (state.selectedUris.isNotEmpty()) {
                            TextButton(
                                onClick = { launchPickerFor(state.sourceType) },
                                modifier = Modifier.testTag("change_source_button")
                            ) {
                                Text(stringResource(R.string.import_change_source))
                            }
                        }
                    }
                }
            }

            // Format Breakdown Pill Bar & Collision Check
            state.riskReport?.let { report ->
                item {
                    FormatAndCollisionRiskCard(
                        report = report,
                        sharedAudioReadGranted = state.sharedAudioReadGranted,
                        onRequestSharedAudioRead = {
                            audioReadPermLauncher.launch(audioReadPermission)
                        }
                    )
                }
            }

            // Validation notice if empty/unsupported
            if (!state.validationMessage.isNullOrBlank()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = status.dangerContainer,
                        border = BorderStroke(1.dp, status.danger.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = status.danger,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = state.validationMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = status.onDangerContainer
                            )
                        }
                    }
                }
            }

            // Section 2: Playlist Folder Name + Live Sanitized Pill Preview
            item {
                SectionLabel(stringResource(R.string.import_section_playlist))
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, status.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedTextField(
                            value = state.playlistInput,
                            onValueChange = onPlaylistNameChange,
                            label = { Text(stringResource(R.string.import_playlist_label)) },
                            placeholder = { Text(stringResource(R.string.import_playlist_placeholder)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("playlist_name_input"),
                            shape = MaterialTheme.shapes.small,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = status.border
                            )
                        )

                        // Live sanitized relative path preview pill
                        Surface(
                            shape = PillShape,
                            color = status.verifiedContainer.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, status.verified.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FolderOpen,
                                    contentDescription = null,
                                    tint = status.verified,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = stringResource(
                                        R.string.import_playlist_preview,
                                        state.sanitizedPlaylistName
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = status.onVerifiedContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Preset & existing playlist quick chips
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            presetPlaylists.forEach { preset ->
                                val selected = state.playlistInput.equals(preset, ignoreCase = true)
                                FilterChip(
                                    selected = selected,
                                    onClick = { onPlaylistNameChange(preset) },
                                    label = { Text(preset, maxLines = 1) },
                                    shape = PillShape,
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = status.border,
                                        selectedBorderColor = MaterialTheme.colorScheme.primary
                                    ),
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    ),
                                    modifier = Modifier.testTag("playlist_chip_${preset.lowercase().replace(' ', '_')}")
                                )
                            }
                        }
                    }
                }
            }

            // Section 3: Pipeline Options & Segmented Pills
            item {
                SectionLabel(stringResource(R.string.import_section_options))
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, status.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        ToggleOptionRow(
                            icon = Icons.Rounded.Fingerprint,
                            title = stringResource(R.string.import_opt_dedupe_title),
                            description = stringResource(R.string.import_opt_dedupe_desc),
                            checked = state.deduplicateBySha256,
                            onCheckedChange = onDedupeToggle,
                            testTag = "dedupe_sha256_switch"
                        )
                        HorizontalDivider(color = status.borderSubtle)
                        ToggleOptionRow(
                            icon = Icons.Rounded.TextFormat,
                            title = stringResource(R.string.import_opt_sanitize_title),
                            description = stringResource(R.string.import_opt_sanitize_desc),
                            checked = state.sanitizeFilenames,
                            onCheckedChange = onSanitizeToggle,
                            testTag = "sanitize_filenames_switch"
                        )
                        HorizontalDivider(color = status.borderSubtle)

                        // Collision Policy Segmented Pills
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FileCopy,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.import_opt_collision_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = stringResource(R.string.import_opt_collision_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            PillSegmentedRow(
                                options = listOf(
                                    CollisionPolicy.SKIP to stringResource(R.string.import_collision_skip),
                                    CollisionPolicy.RENAME_SUFFIX to stringResource(R.string.import_collision_rename),
                                    CollisionPolicy.OVERWRITE_OWNED to stringResource(R.string.import_collision_overwrite)
                                ),
                                selected = state.collisionPolicy,
                                onSelect = onCollisionPolicyChange,
                                tagPrefix = "collision_policy_"
                            )
                            val policyHint = when (state.collisionPolicy) {
                                CollisionPolicy.SKIP -> stringResource(R.string.import_collision_skip_hint)
                                CollisionPolicy.RENAME_SUFFIX -> stringResource(R.string.import_collision_rename_hint)
                                CollisionPolicy.OVERWRITE_OWNED -> stringResource(R.string.import_collision_overwrite_hint)
                            }
                            Text(
                                text = policyHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HorizontalDivider(color = status.borderSubtle)

                        // Chunking Segmented Pills
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Layers,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.import_opt_chunk_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = stringResource(R.string.import_opt_chunk_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            PillSegmentedRow(
                                options = listOf(
                                    ChunkOption.CHUNK_50 to stringResource(R.string.import_chunk_50),
                                    ChunkOption.CHUNK_100 to stringResource(R.string.import_chunk_100),
                                    ChunkOption.ALL to stringResource(R.string.import_chunk_all)
                                ),
                                selected = state.chunkOption,
                                onSelect = onChunkOptionChange,
                                tagPrefix = "chunk_option_"
                            )
                        }
                    }
                }
            }

            // Notification permission denied inline notice
            item {
                AnimatedVisibility(visible = state.notificationPermissionDenied) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, status.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.import_notif_denied_notice),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Pipeline processor disclosure
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Memory,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.import_pipeline_note, processorName),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Primary Start CTA
            item {
                val ctaInteraction = remember { MutableInteractionSource() }
                val canRun = state.canStartImport && !isImportRunning
                Button(
                    onClick = ::handleStartClicked,
                    enabled = canRun,
                    interactionSource = ctaInteraction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .cockpitPressScale(ctaInteraction)
                        .then(
                            if (canRun) {
                                Modifier.shadow(
                                    elevation = 14.dp,
                                    shape = PillShape,
                                    ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                    spotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                                )
                            } else Modifier
                        )
                        .testTag("start_bulk_import_button"),
                    shape = PillShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RocketLaunch,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isImportRunning) {
                            stringResource(R.string.import_busy_cta)
                        } else {
                            stringResource(R.string.import_start_cta)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(14.dp)) }
        }
    }

    if (showNotifRationale) {
        AlertDialog(
            onDismissRequest = { showNotifRationale = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(stringResource(R.string.import_notif_rationale_title)) },
            text = { Text(stringResource(R.string.import_notif_rationale_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showNotifRationale = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            onStartImport()
                        }
                    },
                    shape = PillShape,
                    modifier = Modifier.testTag("allow_notifications_button")
                ) {
                    Text(stringResource(R.string.import_notif_allow))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showNotifRationale = false
                        onNotificationDeniedChange(true)
                        onStartImport()
                    },
                    modifier = Modifier.testTag("skip_notifications_button")
                ) {
                    Text(stringResource(R.string.import_notif_skip))
                }
            }
        )
    }
}

@Composable
private fun <T : Enum<T>> PillSegmentedRow(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    tagPrefix: String
) {
    val status = BussidThemeTokens.status
    Surface(
        shape = PillShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, status.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            options.forEach { (item, label) ->
                val isSelected = item == selected
                Surface(
                    shape = PillShape,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(PillShape)
                        .clickable { onSelect(item) }
                        .testTag("$tagPrefix${item.name.lowercase()}")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onBackground
    )
}

@Composable
private fun SourceOptionCard(
    title: String,
    description: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val status = BussidThemeTokens.status
    val interactionSource = remember { MutableInteractionSource() }
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        status.border
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .cockpitPressScale(interactionSource)
            .clip(MaterialTheme.shapes.medium)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = onClick
            )
            .testTag(testTag),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                border = if (selected) null else BorderStroke(1.dp, status.border)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = if (selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier
                        .padding(11.dp)
                        .size(22.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun ToggleOptionRow(
    icon: ImageVector,
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun FormatAndCollisionRiskCard(
    report: CollisionRiskReport,
    sharedAudioReadGranted: Boolean,
    onRequestSharedAudioRead: () -> Unit
) {
    val status = BussidThemeTokens.status
    val hasWarnings = report.hasRisks
    val borderColor = if (hasWarnings) {
        status.unverified.copy(alpha = 0.55f)
    } else {
        status.verified.copy(alpha = 0.45f)
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("format_collision_risk_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (hasWarnings) Icons.Rounded.WarningAmber else Icons.Rounded.Verified,
                    contentDescription = null,
                    tint = if (hasWarnings) status.unverified else status.verified,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.import_risk_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            // Format breakdown pill bar (Emerald Verified • Amber Unverified • Coral Collisions)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPill(
                    text = "${report.verifiedCount} Verified",
                    containerColor = status.verifiedContainer,
                    contentColor = status.onVerifiedContainer,
                    borderColor = status.verified.copy(alpha = 0.35f),
                    leadingIcon = Icons.Rounded.Verified
                )
                StatusPill(
                    text = "${report.unverifiedCount} Unverified",
                    containerColor = if (report.unverifiedCount > 0) {
                        status.unverifiedContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    contentColor = if (report.unverifiedCount > 0) {
                        status.onUnverifiedContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    borderColor = if (report.unverifiedCount > 0) {
                        status.unverified.copy(alpha = 0.45f)
                    } else {
                        status.border
                    },
                    leadingIcon = if (report.unverifiedCount > 0) Icons.Rounded.WarningAmber else null
                )
                if (report.nameCollisionCount > 0) {
                    StatusPill(
                        text = "${report.nameCollisionCount} Collisions",
                        containerColor = status.dangerContainer,
                        contentColor = status.onDangerContainer,
                        borderColor = status.danger.copy(alpha = 0.45f)
                    )
                }
            }

            // Unverified format banner (.m4a, .aac, .flac)
            if (report.unverifiedCount > 0) {
                val extList = report.unverifiedExtensions
                    .sorted()
                    .joinToString(", ") { ".$it" }
                    .ifBlank { ".m4a/.aac/.flac" }
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = status.unverifiedContainer,
                    border = BorderStroke(1.dp, status.unverified.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("unverified_format_warning_banner")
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
                                R.string.import_risk_unverified_warning,
                                report.unverifiedCount,
                                extList
                            ),
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = status.onUnverifiedContainer
                        )
                    }
                }
            }

            // Collision risk banner (err_file_exists / duplicate tracks)
            if (report.nameCollisionCount > 0) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = status.dangerContainer,
                    border = BorderStroke(1.dp, status.danger.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("collision_warning_banner")
                ) {
                    Text(
                        text = stringResource(
                            R.string.import_risk_collision_warning,
                            report.nameCollisionCount
                        ),
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = status.onDangerContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            } else if (report.existingPlaylistFiles > 0) {
                Text(
                    text = stringResource(
                        R.string.import_risk_no_collisions,
                        report.existingPlaylistFiles
                    ),
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Shared storage scan status & optional SDK-gated permission CTA
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (report.scannedSharedStorage) {
                        stringResource(R.string.import_risk_scan_shared)
                    } else {
                        stringResource(R.string.import_risk_scan_manifest_only)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (!sharedAudioReadGranted && !report.scannedSharedStorage) {
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = onRequestSharedAudioRead,
                        shape = PillShape,
                        border = BorderStroke(1.dp, status.border),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("scan_shared_audio_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.import_risk_grant_audio_read),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}
