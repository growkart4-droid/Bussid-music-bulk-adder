package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.SourceType
import com.example.data.model.StorageStats
import com.example.ui.theme.BussidThemeTokens
import com.example.ui.theme.PillShape
import com.example.ui.theme.tabular
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Formats byte counts cleanly for dashboard gauges and batch manifest cards.
 */
fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt()
        .coerceIn(0, units.lastIndex)
    val value = bytes / Math.pow(1024.0, digitGroups.toDouble())
    val pattern = if (digitGroups >= 3) "0.0" else "0.#"
    return "${DecimalFormat(pattern).format(value)} ${units[digitGroups]}"
}

fun formatTimestamp(millis: Long): String {
    if (millis <= 0L) return ""
    val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
    return fmt.format(Date(millis))
}

/**
 * Subtle tactile press-scale micro-interaction paired with Material ripples.
 */
fun Modifier.cockpitPressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.97f
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessHigh
        ),
        label = "cockpitPressScale"
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Bento-style automotive stat card with a crisp 1dp border, soft tinted icon badge,
 * and bold tabular numeral readout.
 */
@Composable
fun StatCard(
    label: String,
    value: String,
    icon: ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier,
    supportingText: String? = null
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, BussidThemeTokens.status.border)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = accentColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.28f))
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = accentColor,
                        modifier = Modifier
                            .padding(9.dp)
                            .size(18.dp)
                    )
                }
                if (!supportingText.isNullOrBlank()) {
                    Text(
                        text = supportingText,
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = accentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.displaySmall.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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
}

/** Backwards-compatible alias delegating to [StatCard]. */
@Composable
fun MetricCard(
    label: String,
    value: String,
    icon: ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    StatCard(
        label = label,
        value = value,
        icon = icon,
        accentColor = accentColor,
        modifier = modifier
    )
}

/**
 * Compact circular Storage Health Ring showing used space vs. imported BUSSID library share.
 */
@Composable
fun StorageGauge(
    storageStats: StorageStats,
    importedBytes: Long,
    modifier: Modifier = Modifier,
    ringSize: Dp = 54.dp,
    strokeWidth: Dp = 5.5.dp
) {
    val usedFraction by animateFloatAsState(
        targetValue = storageStats.usedFraction,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "compactStorageUsed"
    )
    val importedFraction = if (storageStats.totalBytes > 0L) {
        (importedBytes.toFloat() / storageStats.totalBytes.toFloat()).coerceIn(0f, usedFraction)
    } else 0f

    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val usedColor = MaterialTheme.colorScheme.primary
    val libraryColor = BussidThemeTokens.status.verified

    Box(
        modifier = modifier.size(ringSize),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(ringSize)) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            val topLeft = Offset(inset, inset)
            val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)

            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = stroke
            )
            if (usedFraction > 0f) {
                drawArc(
                    color = usedColor,
                    startAngle = -90f,
                    sweepAngle = (usedFraction * 360f).coerceAtLeast(6f),
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = stroke
                )
            }
            if (importedFraction > 0f) {
                drawArc(
                    color = libraryColor,
                    startAngle = -90f,
                    sweepAngle = (importedFraction * 360f).coerceAtLeast(6f),
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = stroke
                )
            }
        }
        Text(
            text = "${storageStats.usedPercent}%",
            style = MaterialTheme.typography.labelSmall.tabular(),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
    }
}

/**
 * Full-width segmented Storage Health Gauge card displaying real device storage from [android.os.StatFs].
 */
@Composable
fun StorageGaugeCard(
    storageStats: StorageStats,
    importedBytes: Long,
    modifier: Modifier = Modifier
) {
    val usedFraction by animateFloatAsState(
        targetValue = storageStats.usedFraction,
        animationSpec = spring(stiffness = 240f),
        label = "storageUsedFraction"
    )
    val importedFraction = if (storageStats.totalBytes > 0L) {
        (importedBytes.toFloat() / storageStats.totalBytes.toFloat()).coerceIn(0f, usedFraction)
    } else 0f

    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val usedColor = MaterialTheme.colorScheme.primary
    val libraryColor = BussidThemeTokens.status.verified

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, BussidThemeTokens.status.border)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = usedColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, usedColor.copy(alpha = 0.28f))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SdStorage,
                            contentDescription = stringResource(R.string.dashboard_storage_title),
                            tint = usedColor,
                            modifier = Modifier
                                .padding(9.dp)
                                .size(18.dp)
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.dashboard_storage_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(
                                R.string.dashboard_storage_available,
                                formatBytes(storageStats.availableBytes),
                                formatBytes(storageStats.totalBytes)
                            ),
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                StatusPill(
                    text = stringResource(R.string.dashboard_storage_used, storageStats.usedPercent),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    borderColor = BussidThemeTokens.status.border
                )
            }

            // Segmented dashboard-style horizontal bar
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
            ) {
                val radius = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(
                    color = trackColor,
                    size = size,
                    cornerRadius = radius
                )
                val usedWidth = (size.width * usedFraction).coerceAtLeast(if (usedFraction > 0f) 10f else 0f)
                if (usedWidth > 0f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(usedColor.copy(alpha = 0.78f), usedColor)
                        ),
                        topLeft = Offset.Zero,
                        size = Size(usedWidth, size.height),
                        cornerRadius = radius
                    )
                }
                val musicWidth = (size.width * importedFraction).coerceAtLeast(if (importedBytes > 0L) 12f else 0f)
                if (musicWidth > 0f) {
                    drawRoundRect(
                        color = libraryColor,
                        topLeft = Offset.Zero,
                        size = Size(musicWidth.coerceAtMost(size.width), size.height),
                        cornerRadius = radius
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendDot(color = usedColor, label = "System & apps")
                LegendDot(
                    color = libraryColor,
                    label = "BUSSID packs (${formatBytes(importedBytes)})"
                )
            }
        }
    }
}

/**
 * Animated circular progress ring used in the live import progress card.
 */
@Composable
fun AnimatedProgressRing(
    progress: Float,
    color: Color,
    modifier: Modifier = Modifier,
    ringSize: Dp = 76.dp,
    strokeWidth: Dp = 7.dp
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = 220f),
        label = "importProgressRing"
    )
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val percent = (animatedProgress * 100f).toInt()

    Box(
        modifier = modifier.size(ringSize),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(ringSize)) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            val topLeft = Offset(inset, inset)
            val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)

            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = stroke
            )
            if (animatedProgress > 0f) {
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = animatedProgress * 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = stroke
                )
            }
        }
        Text(
            text = "$percent%",
            style = MaterialTheme.typography.titleMedium.tabular(),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(modifier = Modifier.size(8.dp)) {
            drawCircle(color = color)
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.tabular(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    borderColor: Color? = null
) {
    Surface(
        modifier = modifier,
        shape = PillShape,
        color = containerColor,
        border = borderColor?.let { BorderStroke(1.dp, it) }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(13.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.tabular(),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

fun sourceTypeIcon(sourceType: SourceType): ImageVector = when (sourceType) {
    SourceType.FOLDER -> Icons.Rounded.FolderCopy
    SourceType.MULTIPLE_FILES -> Icons.Rounded.AudioFile
    SourceType.ZIP_ARCHIVE -> Icons.Rounded.FolderZip
}

fun sourceTypeLabel(sourceType: SourceType): String = when (sourceType) {
    SourceType.FOLDER -> "Folder"
    SourceType.MULTIPLE_FILES -> "Files"
    SourceType.ZIP_ARCHIVE -> "ZIP"
}
