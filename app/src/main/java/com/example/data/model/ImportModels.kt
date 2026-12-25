package com.example.data.model

import com.squareup.moshi.JsonClass

/**
 * Supported Storage Access Framework (SAF) input types for bulk audio imports.
 */
enum class SourceType {
    FOLDER,
    MULTIPLE_FILES,
    ZIP_ARCHIVE
}

/**
 * Batch chunking cadence for large imports. Smaller chunks yield more frequently
 * and flush intermediate JSON manifest checkpoints more often.
 */
enum class ChunkOption(val size: Int) {
    CHUNK_50(50),
    CHUNK_100(100),
    ALL(Int.MAX_VALUE)
}

/**
 * User-selected import configuration passed into [com.example.service.BulkImportService].
 */
data class ImportJobRequest(
    val batchId: String,
    val sourceType: SourceType,
    val sourceUris: List<String>,
    val sourceDisplayLabel: String,
    val playlistName: String,
    val sanitizedPlaylistName: String,
    val deduplicateBySha256: Boolean,
    val sanitizeFilenames: Boolean,
    val chunkSize: Int
)

/**
 * Lightweight descriptor of a candidate audio file discovered via SAF or inside a ZIP stream.
 */
data class SourceTrackDescriptor(
    val sourceUri: String,
    val originalName: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val zipEntryName: String? = null
)

/**
 * Single imported track entry stored inside a batch's local JSON manifest.
 * Storing the exact [destinationUri] ensures 1-tap rollback never touches unrelated files.
 */
@JsonClass(generateAdapter = true)
data class ImportedTrackRecord(
    val sourceHashSha256: String,
    val originalName: String,
    val storedFileName: String,
    val destinationUri: String,
    val relativePath: String,
    val mimeType: String,
    val sizeBytes: Long,
    val importedAtMillis: Long
)

/**
 * Complete batch record persisted in app-internal storage (`filesDir/import_manifest.json`).
 */
@JsonClass(generateAdapter = true)
data class ImportBatchManifest(
    val batchId: String,
    val playlistName: String,
    val sanitizedPlaylistName: String,
    val sourceType: SourceType,
    val sourceLabel: String,
    val timestampMillis: Long,
    val skippedCount: Int,
    val failedCount: Int,
    val totalBytes: Long,
    val tracks: List<ImportedTrackRecord>
)

/**
 * Root container serialized to JSON by [com.example.data.manifest.ManifestManager].
 */
@JsonClass(generateAdapter = true)
data class ManifestStoreDocument(
    val schemaVersion: Int = 1,
    val batches: List<ImportBatchManifest> = emptyList()
)

/**
 * Lifecycle state of an active or most-recent bulk import job.
 */
enum class ImportJobStatus {
    IDLE,
    SCANNING,
    RUNNING,
    PAUSED,
    COMPLETED,
    CANCELLED,
    FAILED
}

/**
 * Real-time progress snapshot emitted over StateFlow from [com.example.service.ImportController].
 */
data class ImportJobProgress(
    val batchId: String = "",
    val playlistName: String = "",
    val status: ImportJobStatus = ImportJobStatus.IDLE,
    val totalCount: Int = 0,
    val processedCount: Int = 0,
    val skippedCount: Int = 0,
    val failedCount: Int = 0,
    val currentTrackName: String = "",
    val currentChunk: Int = 0,
    val totalChunks: Int = 0,
    val bytesWritten: Long = 0L,
    val lastError: String? = null,
    val startedAtMillis: Long = 0L
) {
    val completedUnits: Int
        get() = processedCount + skippedCount + failedCount

    val fraction: Float
        get() = if (totalCount > 0) {
            (completedUnits.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    val isActive: Boolean
        get() = status == ImportJobStatus.SCANNING ||
            status == ImportJobStatus.RUNNING ||
            status == ImportJobStatus.PAUSED
}

/**
 * Result returned after executing a 1-tap batch rollback.
 */
data class RollbackResult(
    val batchId: String,
    val playlistName: String,
    val deletedCount: Int,
    val missingCount: Int,
    val failedCount: Int
)

/**
 * Device internal/shared storage metrics sourced from Android's [android.os.StatFs].
 */
data class StorageStats(
    val availableBytes: Long = 0L,
    val totalBytes: Long = 0L
) {
    val usedBytes: Long
        get() = (totalBytes - availableBytes).coerceAtLeast(0L)

    val usedFraction: Float
        get() = if (totalBytes > 0L) {
            (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    val usedPercent: Int
        get() = (usedFraction * 100f).toInt()
}
