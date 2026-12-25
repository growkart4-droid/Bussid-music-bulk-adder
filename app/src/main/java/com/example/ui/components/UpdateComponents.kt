package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.update.AppUpdateChecker
import com.example.data.update.AvailableUpdate
import com.example.data.update.UpdateCheckResult
import com.example.data.update.UpdateSettings

/**
 * Opens a verified GitHub HTTPS URL in the user's browser / download handler.
 * Complies with Google Play policy by avoiding `REQUEST_INSTALL_PACKAGES`.
 */
fun openTrustedUpdateUrl(context: Context, rawUrl: String) {
    val safeUrl = AppUpdateChecker.sanitizeGitHubHttpsUrl(rawUrl) ?: return
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

@Composable
fun UpdateStatusCard(
    currentVersion: String,
    settings: UpdateSettings,
    checkResult: UpdateCheckResult,
    onCheckNow: () -> Unit,
    onConfigureClick: () -> Unit,
    onViewUpdateClick: (AvailableUpdate) -> Unit,
    modifier: Modifier = Modifier
) {
    val isChecking = checkResult is UpdateCheckResult.Checking
    val foundUpdate = (checkResult as? UpdateCheckResult.UpdateFound)?.update

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (foundUpdate != null) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = androidx.compose.foundation.BorderStroke(
            width = 1.dp,
            color = if (foundUpdate != null) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
            } else {
                com.example.ui.theme.BussidThemeTokens.status.border
            }
        )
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
                    shape = RoundedCornerShape(10.dp),
                    color = if (foundUpdate != null) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                ) {
                    Icon(
                        imageVector = when {
                            foundUpdate != null -> Icons.Rounded.SystemUpdate
                            checkResult is UpdateCheckResult.UpToDate -> Icons.Rounded.CheckCircle
                            else -> Icons.Rounded.SystemUpdate
                        },
                        contentDescription = "App updates",
                        tint = when {
                            foundUpdate != null -> MaterialTheme.colorScheme.primary
                            checkResult is UpdateCheckResult.UpToDate -> MaterialTheme.colorScheme.secondary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier
                            .padding(8.dp)
                            .size(20.dp)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = if (foundUpdate != null) {
                            "Update available: v${foundUpdate.latestVersion}"
                        } else {
                            "App Updates (v$currentVersion)"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = when (checkResult) {
                        UpdateCheckResult.Checking -> "Checking GitHub Releases…"
                        UpdateCheckResult.NotConfigured -> "Set your GitHub repo to auto-check on launch"
                        is UpdateCheckResult.UpToDate -> "You're on the latest version (${settings.githubRepo})"
                        is UpdateCheckResult.UpdateFound -> "Tap to view release notes and open download"
                        is UpdateCheckResult.Error -> checkResult.message
                        UpdateCheckResult.Idle -> {
                            if (settings.githubRepo.isBlank()) {
                                "Set your GitHub repo to auto-check on launch"
                            } else {
                                "Auto-check ${if (settings.autoCheckEnabled) "ON" else "OFF"} • ${settings.githubRepo}"
                            }
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (checkResult is UpdateCheckResult.Error) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onConfigureClick,
                    modifier = Modifier.testTag("update_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Configure update source",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (foundUpdate != null) {
                    Button(
                        onClick = { onViewUpdateClick(foundUpdate) },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("view_update_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Update v${foundUpdate.latestVersion}")
                    }
                } else {
                    TextButton(
                        onClick = {
                            if (settings.githubRepo.isBlank()) onConfigureClick() else onCheckNow()
                        },
                        enabled = !isChecking,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("check_updates_button")
                    ) {
                        if (isChecking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (settings.githubRepo.isBlank()) "Set Repo" else "Check Now")
                    }
                }
            }
        }
    }
}

@Composable
fun UpdateSettingsDialog(
    settings: UpdateSettings,
    onDismiss: () -> Unit,
    onSave: (repo: String, autoCheck: Boolean) -> Unit
) {
    var repoText by remember(settings.githubRepo) { mutableStateOf(settings.githubRepo) }
    var autoCheck by remember(settings.autoCheckEnabled) { mutableStateOf(settings.autoCheckEnabled) }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Auto-Update Source") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Checks GitHub Releases automatically when the app opens and prompts you with a one-tap download link.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = repoText,
                    onValueChange = {
                        repoText = it
                        localError = null
                    },
                    label = { Text("GitHub repository") },
                    placeholder = { Text("username/bussid-music") },
                    singleLine = true,
                    isError = localError != null,
                    supportingText = localError?.let { msg -> { Text(msg) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("update_repo_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Check automatically on launch",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Switch(
                        checked = autoCheck,
                        onCheckedChange = { autoCheck = it },
                        modifier = Modifier.testTag("auto_check_updates_switch")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val normalized = AppUpdateChecker.normalizeRepoInput(repoText)
                    if (normalized.isNotEmpty() && !Regex("""^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$""").matches(normalized)) {
                        localError = "Use format: owner/repo"
                    } else {
                        onSave(normalized, autoCheck)
                    }
                },
                modifier = Modifier.testTag("save_update_settings_button")
            ) {
                Text("Save & Check")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun UpdateAvailableDialog(
    update: AvailableUpdate,
    onDismiss: () -> Unit,
    onOpenDownload: (String) -> Unit
) {
    val targetUrl = update.apkDownloadUrl ?: update.releasePageUrl
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.SystemUpdate,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = { Text("New Version Available") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "v${update.currentVersion} → v${update.latestVersion}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                if (update.releaseNotes.isNotBlank()) {
                    Text(
                        text = update.releaseNotes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "Tapping Download opens the verified GitHub Release link in your browser so you can install the latest APK safely.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onOpenDownload(targetUrl) },
                modifier = Modifier.testTag("open_update_download_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Download APK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Later")
            }
        }
    )
}
