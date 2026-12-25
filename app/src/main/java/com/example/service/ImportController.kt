package com.example.service

import com.example.data.model.ImportJobProgress
import com.example.data.model.ImportJobRequest
import com.example.data.model.ImportJobStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Process-scoped controller bridging [BulkImportService] and Compose UI ViewModels.
 *
 * Holds the pending [ImportJobRequest] cleanly in memory (avoiding Intent parcel size limits
 * when hundreds of SAF URIs are selected), exposes live [progress] via StateFlow, and
 * coordinates Pause / Resume / Cancel signals atomically.
 */
class ImportController {

    private val pendingRequest = AtomicReference<ImportJobRequest?>(null)
    private val cancelRequested = AtomicBoolean(false)

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    private val _progress = MutableStateFlow(ImportJobProgress())
    val progress: StateFlow<ImportJobProgress> = _progress.asStateFlow()

    fun enqueueRequest(request: ImportJobRequest) {
        pendingRequest.set(request)
        cancelRequested.set(false)
        _isPaused.value = false
        _progress.value = ImportJobProgress(
            batchId = request.batchId,
            playlistName = request.playlistName,
            sanitizedPlaylistName = request.sanitizedPlaylistName,
            status = ImportJobStatus.SCANNING,
            startedAtMillis = System.currentTimeMillis()
        )
    }

    fun consumePendingRequest(): ImportJobRequest? = pendingRequest.getAndSet(null)

    fun updateProgress(progress: ImportJobProgress) {
        _progress.value = progress
    }

    fun pause() {
        if (_progress.value.isActive) {
            _isPaused.value = true
            _progress.value = _progress.value.copy(status = ImportJobStatus.PAUSED)
        }
    }

    fun resume() {
        if (_isPaused.value) {
            _isPaused.value = false
            if (_progress.value.status == ImportJobStatus.PAUSED) {
                _progress.value = _progress.value.copy(status = ImportJobStatus.RUNNING)
            }
        }
    }

    fun requestCancel() {
        cancelRequested.set(true)
        _isPaused.value = false
    }

    fun isCancelRequested(): Boolean = cancelRequested.get()

    fun resetIfIdleOrFinished() {
        if (!_progress.value.isActive) {
            _progress.value = ImportJobProgress()
            _isPaused.value = false
            cancelRequested.set(false)
        }
    }
}
