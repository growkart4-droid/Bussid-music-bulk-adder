package com.example.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.BussidImporterApp
import com.example.MainActivity
import com.example.R
import com.example.data.model.ImportBatchManifest
import com.example.data.model.ImportJobProgress
import com.example.data.model.ImportJobRequest
import com.example.data.model.ImportJobStatus
import com.example.data.model.ImportedTrackRecord
import com.example.data.model.SourceType
import com.example.data.storage.SingleTrackImportOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.util.zip.ZipInputStream

/**
 * Foreground Service executing BUSSID v4.8 Scoped Storage bulk audio imports with:
 * - Persistent progress notification (`dataSync` foregroundServiceType)
 * - Pause / Resume / Cancel controls
 * - Verified / Converted / Collision-skipped / Unverified counters for the post-import summary
 */
class BulkImportService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private val container get() = (application as BussidImporterApp).container
    private val notificationManager by lazy {
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                container.importController.pause()
                postNotification(container.importController.progress.value, ongoing = true)
            }

            ACTION_RESUME -> {
                container.importController.resume()
                postNotification(container.importController.progress.value, ongoing = true)
            }

            ACTION_CANCEL -> {
                container.importController.requestCancel()
                activeJob?.cancel()
            }

            ACTION_START -> {
                val request = container.importController.consumePendingRequest()
                if (request == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundSafe(
                    buildNotification(
                        ImportJobProgress(
                            batchId = request.batchId,
                            playlistName = request.playlistName,
                            sanitizedPlaylistName = request.sanitizedPlaylistName,
                            status = ImportJobStatus.SCANNING
                        ),
                        ongoing = true
                    )
                )
                acquireWakeLock()
                launchImportJob(request)
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundSafe(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun launchImportJob(request: ImportJobRequest) {
        activeJob?.cancel()
        activeJob = serviceScope.launch {
            val controller = container.importController
            val manifestManager = container.manifestManager
            val storageRepo = container.storageRepository

            val startedAt = System.currentTimeMillis()
            val importedRecords = mutableListOf<ImportedTrackRecord>()
            var processed = 0
            var verifiedCount = 0
            var convertedCount = 0
            var skipped = 0
            var collisionSkipped = 0
            var unverifiedWarnings = 0
            var failed = 0
            var totalBytes = 0L
            var totalCount = 0
            var firstFailureReason: String? = null
            var firstUnverifiedReason: String? = null

            val effectiveChunkSize = request.chunkSize.coerceAtLeast(1)

            fun currentSnapshot(
                status: ImportJobStatus,
                currentTrack: String = "",
                chunkIdx: Int = 1,
                totalChunks: Int = 1,
                error: String? = null
            ): ImportJobProgress = ImportJobProgress(
                batchId = request.batchId,
                playlistName = request.playlistName,
                sanitizedPlaylistName = request.sanitizedPlaylistName,
                status = status,
                totalCount = totalCount,
                processedCount = processed,
                verifiedCount = verifiedCount,
                convertedCount = convertedCount,
                skippedCount = skipped,
                collisionSkippedCount = collisionSkipped,
                unverifiedCount = unverifiedWarnings,
                failedCount = failed,
                currentTrackName = currentTrack,
                currentChunk = chunkIdx,
                totalChunks = totalChunks,
                bytesWritten = totalBytes,
                lastError = error,
                startedAtMillis = startedAt
            )

            suspend fun flushManifestCheckpoint() {
                if (importedRecords.isEmpty()) return
                manifestManager.upsertBatch(
                    ImportBatchManifest(
                        batchId = request.batchId,
                        playlistName = request.playlistName,
                        sanitizedPlaylistName = request.sanitizedPlaylistName,
                        sourceType = request.sourceType,
                        sourceLabel = request.sourceDisplayLabel,
                        timestampMillis = startedAt,
                        skippedCount = skipped,
                        failedCount = failed,
                        totalBytes = totalBytes,
                        tracks = importedRecords.toList(),
                        convertedCount = convertedCount,
                        unverifiedWarningCount = unverifiedWarnings,
                        collisionSkippedCount = collisionSkipped
                    )
                )
            }

            fun recordOutcome(label: String, outcome: SingleTrackImportOutcome) {
                when (outcome) {
                    is SingleTrackImportOutcome.Imported -> {
                        processed++
                        if (outcome.record.wasConverted) convertedCount++ else verifiedCount++
                        totalBytes += outcome.record.sizeBytes
                        importedRecords.add(outcome.record)
                    }

                    is SingleTrackImportOutcome.Skipped -> {
                        skipped++
                        if (outcome.isCollisionSkip) collisionSkipped++
                        if (outcome.isUnverifiedWarning) {
                            unverifiedWarnings++
                            if (firstUnverifiedReason == null) firstUnverifiedReason = outcome.reason
                        }
                    }

                    is SingleTrackImportOutcome.Failed -> {
                        failed++
                        if (firstFailureReason == null) firstFailureReason = outcome.reason
                        Log.w(TAG, "Track failed ($label): ${outcome.reason}")
                    }
                }
            }

            suspend fun waitIfPaused(trackName: String, chunkIdx: Int, totalChunks: Int) {
                while (controller.isPaused.value && !controller.isCancelRequested()) {
                    val pausedSnap = currentSnapshot(ImportJobStatus.PAUSED, trackName, chunkIdx, totalChunks)
                    controller.updateProgress(pausedSnap)
                    postNotification(pausedSnap, ongoing = true)
                    controller.isPaused.first { !it }
                }
            }

            try {
                val seenHashes = if (request.deduplicateBySha256) {
                    manifestManager.getAllImportedHashes().toMutableSet()
                } else mutableSetOf()

                val existingNames = storageRepo.queryExistingPlaylistFileNames(request.sanitizedPlaylistName)
                val ownedUriByFileName = manifestManager.getOwnedUriIndexForPlaylist(request.sanitizedPlaylistName)

                when (request.sourceType) {
                    SourceType.FOLDER,
                    SourceType.MULTIPLE_FILES -> {
                        val candidates = if (request.sourceType == SourceType.FOLDER) {
                            val treeUri = request.sourceUris.firstOrNull()?.let(Uri::parse)
                                ?: error("No SAF folder selected")
                            storageRepo.scanFolderTree(treeUri)
                        } else {
                            storageRepo.describeDocumentUris(request.sourceUris.map(Uri::parse))
                        }

                        totalCount = candidates.size
                        if (totalCount == 0) {
                            val emptySnap = currentSnapshot(
                                status = ImportJobStatus.FAILED,
                                error = "No supported audio files found (verified: MP3, OGG, WAV, AIF, AIFF)."
                            )
                            controller.updateProgress(emptySnap)
                            postNotification(emptySnap, ongoing = false)
                            return@launch
                        }

                        val chunks = candidates.chunked(effectiveChunkSize)
                        val totalChunks = chunks.size
                        var trackIndex = 1

                        chunks.forEachIndexed { chunkPos, chunkItems ->
                            val chunkNumber = chunkPos + 1
                            for (descriptor in chunkItems) {
                                if (controller.isCancelRequested()) throw CancellationException("User cancelled")
                                waitIfPaused(descriptor.originalName, chunkNumber, totalChunks)

                                val runningSnap = currentSnapshot(
                                    status = ImportJobStatus.RUNNING,
                                    currentTrack = descriptor.originalName,
                                    chunkIdx = chunkNumber,
                                    totalChunks = totalChunks
                                )
                                controller.updateProgress(runningSnap)
                                postNotification(runningSnap, ongoing = true)

                                val outcome = storageRepo.importSafTrack(
                                    descriptor = descriptor,
                                    sanitizedPlaylist = request.sanitizedPlaylistName,
                                    sanitizeFilenames = request.sanitizeFilenames,
                                    deduplicateBySha256 = request.deduplicateBySha256,
                                    collisionPolicy = request.collisionPolicy,
                                    seenHashes = seenHashes,
                                    existingNamesLowercase = existingNames,
                                    ownedUriByFileName = ownedUriByFileName,
                                    index = trackIndex++
                                )
                                recordOutcome(descriptor.originalName, outcome)
                            }

                            flushManifestCheckpoint()
                            if (chunkNumber < totalChunks) delay(CHUNK_YIELD_MS)
                        }
                    }

                    SourceType.ZIP_ARCHIVE -> {
                        val zipUri = request.sourceUris.firstOrNull()?.let(Uri::parse)
                            ?: error("No ZIP archive selected")

                        totalCount = storageRepo.scanZipAudioEntries(zipUri).size
                        if (totalCount == 0) {
                            val emptySnap = currentSnapshot(
                                status = ImportJobStatus.FAILED,
                                error = "No recognized audio entries found inside the ZIP pack."
                            )
                            controller.updateProgress(emptySnap)
                            postNotification(emptySnap, ongoing = false)
                            return@launch
                        }

                        val totalChunks = ((totalCount + effectiveChunkSize - 1) / effectiveChunkSize).coerceAtLeast(1)
                        var processedInZip = 0

                        contentResolver.openInputStream(zipUri)?.use { rawStream ->
                            ZipInputStream(BufferedInputStream(rawStream), Charsets.UTF_8).use { zis ->
                                while (true) {
                                    if (controller.isCancelRequested()) throw CancellationException("User cancelled")
                                    val entry = zis.nextEntry ?: break
                                    if (entry.isDirectory || !storageRepo.isAllowedZipAudioEntry(entry.name)) {
                                        zis.closeEntry()
                                        continue
                                    }

                                    val entryBase = entry.name.substringAfterLast('/').substringAfterLast('\\')
                                    val chunkNumber = (processedInZip / effectiveChunkSize) + 1
                                    waitIfPaused(entryBase, chunkNumber, totalChunks)

                                    val runningSnap = currentSnapshot(
                                        status = ImportJobStatus.RUNNING,
                                        currentTrack = entryBase,
                                        chunkIdx = chunkNumber,
                                        totalChunks = totalChunks
                                    )
                                    controller.updateProgress(runningSnap)
                                    postNotification(runningSnap, ongoing = true)

                                    val outcome = storageRepo.importZipEntryStream(
                                        rawEntryName = entry.name,
                                        entryStream = zis,
                                        sanitizedPlaylist = request.sanitizedPlaylistName,
                                        sanitizeFilenames = request.sanitizeFilenames,
                                        deduplicateBySha256 = request.deduplicateBySha256,
                                        collisionPolicy = request.collisionPolicy,
                                        seenHashes = seenHashes,
                                        existingNamesLowercase = existingNames,
                                        ownedUriByFileName = ownedUriByFileName,
                                        index = processedInZip + 1
                                    )
                                    zis.closeEntry()
                                    processedInZip++
                                    recordOutcome(entryBase, outcome)

                                    if (processedInZip % effectiveChunkSize == 0) {
                                        flushManifestCheckpoint()
                                        delay(CHUNK_YIELD_MS)
                                    }
                                }
                            }
                        } ?: error("Unable to open ZIP archive stream")

                        flushManifestCheckpoint()
                    }
                }

                flushManifestCheckpoint()
                val finalStatus = if (processed == 0 && failed > 0) {
                    ImportJobStatus.FAILED
                } else {
                    ImportJobStatus.COMPLETED
                }
                val summaryMessage = when {
                    processed == 0 && failed > 0 ->
                        "No music was added ($failed failed). First error: ${firstFailureReason ?: "Unknown error"}"
                    processed == 0 && unverifiedWarnings > 0 ->
                        firstUnverifiedReason ?: "Skipped $unverifiedWarnings unverified file(s) requiring MP3 transcoding."
                    processed == 0 && collisionSkipped > 0 ->
                        "Skipped $collisionSkipped file(s) to prevent BUSSID err_file_exists collisions."
                    processed == 0 && skipped > 0 ->
                        "All $skipped track(s) skipped due to SHA-256 deduplication."
                    failed > 0 ->
                        "$failed track(s) failed. First error: ${firstFailureReason ?: "Unknown error"}"
                    unverifiedWarnings > 0 ->
                        "$unverifiedWarnings unverified track(s) skipped (.m4a/.aac/.flac require MP3 44.1 kHz, 128–192 kbps transcoding)."
                    else -> null
                }
                val totalChunks = ((totalCount + effectiveChunkSize - 1) / effectiveChunkSize).coerceAtLeast(1)
                val finalSnap = currentSnapshot(
                    status = finalStatus,
                    chunkIdx = totalChunks,
                    totalChunks = totalChunks,
                    error = summaryMessage
                )
                controller.updateProgress(finalSnap)
                postNotification(finalSnap, ongoing = false)
            } catch (_: CancellationException) {
                flushManifestCheckpoint()
                val cancelledSnap = currentSnapshot(status = ImportJobStatus.CANCELLED)
                controller.updateProgress(cancelledSnap)
                postNotification(cancelledSnap, ongoing = false)
            } catch (t: Throwable) {
                Log.e(TAG, "Bulk import failed", t)
                flushManifestCheckpoint()
                val failedSnap = currentSnapshot(
                    status = ImportJobStatus.FAILED,
                    error = t.message ?: "Unexpected error during bulk import."
                )
                controller.updateProgress(failedSnap)
                postNotification(failedSnap, ongoing = false)
            } finally {
                storageRepo.cleanupTempStage()
                releaseWakeLock()
                ServiceCompat.stopForeground(this@BulkImportService, ServiceCompat.STOP_FOREGROUND_DETACH)
                stopSelf()
            }
        }
    }

    private fun buildNotification(progress: ImportJobProgress, ongoing: Boolean): Notification {
        val openHistoryIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_HISTORY, true)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            REQ_CONTENT,
            openHistoryIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val playlist = progress.playlistName.ifBlank { "BUSSID" }
        val title = when (progress.status) {
            ImportJobStatus.SCANNING -> getString(R.string.notif_title_scanning, playlist)
            ImportJobStatus.RUNNING -> getString(R.string.notif_title_importing, playlist)
            ImportJobStatus.PAUSED -> getString(R.string.notif_title_paused, playlist)
            ImportJobStatus.COMPLETED -> getString(R.string.notif_title_done, progress.processedCount, playlist)
            ImportJobStatus.CANCELLED -> getString(R.string.notif_title_cancelled, playlist)
            ImportJobStatus.FAILED -> getString(R.string.notif_title_failed, playlist)
            ImportJobStatus.IDLE -> getString(R.string.app_name)
        }

        val bodyText = when {
            progress.status == ImportJobStatus.SCANNING -> getString(R.string.import_scanning_source)
            !progress.lastError.isNullOrBlank() && !ongoing -> progress.lastError
            else -> getString(
                R.string.notif_progress_body,
                progress.processedCount,
                progress.totalCount,
                progress.skippedCount,
                progress.failedCount
            )
        }

        val builder = NotificationCompat.Builder(this, BussidImporterApp.IMPORT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bussid_import)
            .setContentTitle(title)
            .setContentText(bodyText)
            .setContentIntent(contentPendingIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        if (progress.status == ImportJobStatus.SCANNING) {
            builder.setProgress(0, 0, true)
        } else if (ongoing && progress.totalCount > 0) {
            builder.setProgress(progress.totalCount, progress.completedUnits, false)
            if (progress.currentTrackName.isNotBlank()) {
                builder.setSubText(progress.currentTrackName)
            }
        }

        if (ongoing) {
            if (progress.status == ImportJobStatus.PAUSED) {
                builder.addAction(
                    android.R.drawable.ic_media_play,
                    getString(R.string.history_action_resume),
                    serviceActionPendingIntent(ACTION_RESUME, REQ_RESUME)
                )
            } else {
                builder.addAction(
                    android.R.drawable.ic_media_pause,
                    getString(R.string.history_action_pause),
                    serviceActionPendingIntent(ACTION_PAUSE, REQ_PAUSE)
                )
            }
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.history_action_cancel),
                serviceActionPendingIntent(ACTION_CANCEL, REQ_CANCEL)
            )
        }

        return builder.build()
    }

    private fun postNotification(progress: ImportJobProgress, ongoing: Boolean) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    this,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                if (!granted && !ongoing) return
            }
            notificationManager.notify(NOTIFICATION_ID, buildNotification(progress, ongoing))
        } catch (se: SecurityException) {
            Log.w(TAG, "Notification suppressed (POST_NOTIFICATIONS not granted)", se)
        }
    }

    private fun serviceActionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, BulkImportService::class.java).apply { this.action = action }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun acquireWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:BulkImportWakeLock").apply {
                setReferenceCounted(false)
                acquire(30 * 60 * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "BulkImportService"
        private const val NOTIFICATION_ID = 4201
        private const val REQ_CONTENT = 100
        private const val REQ_PAUSE = 101
        private const val REQ_RESUME = 102
        private const val REQ_CANCEL = 103
        private const val CHUNK_YIELD_MS = 25L

        const val EXTRA_OPEN_HISTORY = "extra_open_history"

        const val ACTION_START = "com.example.action.BULK_IMPORT_START"
        const val ACTION_PAUSE = "com.example.action.BULK_IMPORT_PAUSE"
        const val ACTION_RESUME = "com.example.action.BULK_IMPORT_RESUME"
        const val ACTION_CANCEL = "com.example.action.BULK_IMPORT_CANCEL"

        fun startImport(context: Context): Result<Unit> = runCatching {
            val intent = Intent(context, BulkImportService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, BulkImportService::class.java).apply {
                this.action = action
            }
            runCatching { context.startService(intent) }
        }
    }
}
