package com.example.ui.state

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.manifest.ManifestManager
import com.example.data.model.ChunkOption
import com.example.data.model.ImportBatchManifest
import com.example.data.model.ImportJobProgress
import com.example.data.model.ImportJobRequest
import com.example.data.model.RollbackResult
import com.example.data.model.SourceType
import com.example.data.model.StorageStats
import com.example.data.preferences.ThemePreferences
import com.example.data.storage.FilenameSanitizer
import com.example.data.storage.StorageRepository
import com.example.service.BulkImportService
import com.example.service.ImportController
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * UI state for the Import Setup screen.
 */
data class ImportSetupUiState(
    val sourceType: SourceType = SourceType.FOLDER,
    val selectedUris: List<String> = emptyList(),
    val sourceLabel: String = "",
    val detectedTrackCount: Int = 0,
    val isScanningSelection: Boolean = false,
    val playlistInput: String = "Highway Mix",
    val deduplicateBySha256: Boolean = true,
    val sanitizeFilenames: Boolean = true,
    val chunkOption: ChunkOption = ChunkOption.CHUNK_50,
    val existingPlaylists: List<String> = emptyList(),
    val notificationPermissionDenied: Boolean = false,
    val validationMessage: String? = null
) {
    val sanitizedPlaylistName: String
        get() = FilenameSanitizer.sanitizePlaylistName(playlistInput)

    val canStartImport: Boolean
        get() = selectedUris.isNotEmpty() &&
            !isScanningSelection &&
            (sourceType == SourceType.ZIP_ARCHIVE || detectedTrackCount > 0)
}

/**
 * Aggregated Dashboard UI state backed by real Manifest + StatFs values.
 */
data class DashboardUiState(
    val totalPacks: Int = 0,
    val totalTracks: Int = 0,
    val totalImportedBytes: Long = 0L,
    val storageStats: StorageStats = StorageStats(),
    val recentBatches: List<ImportBatchManifest> = emptyList(),
    val activeProgress: ImportJobProgress = ImportJobProgress()
)

/**
 * One-shot UI feedback events (e.g., snackbars and post-start navigation).
 */
sealed class UiEvent {
    data class ShowMessage(val message: String) : UiEvent()
    data class RollbackCompleted(val result: RollbackResult) : UiEvent()
    data object NavigateToHistory : UiEvent()
}

class MainViewModel(
    private val manifestManager: ManifestManager,
    private val storageRepository: StorageRepository,
    private val importController: ImportController,
    private val themePreferences: ThemePreferences,
    val processorName: String
) : ViewModel() {

    private val _storageStats = MutableStateFlow(StorageStats())
    private val _setupState = MutableStateFlow(ImportSetupUiState())
    val setupState: StateFlow<ImportSetupUiState> = _setupState.asStateFlow()

    private val _rollingBackBatchId = MutableStateFlow<String?>(null)
    val rollingBackBatchId: StateFlow<String?> = _rollingBackBatchId.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    val isDarkTheme: StateFlow<Boolean> = themePreferences.isDarkTheme
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val batches: StateFlow<List<ImportBatchManifest>> = manifestManager.batches

    val activeProgress: StateFlow<ImportJobProgress> = importController.progress

    val dashboardState: StateFlow<DashboardUiState> = combine(
        manifestManager.batches,
        _storageStats,
        importController.progress
    ) { batchList, storage, progress ->
        DashboardUiState(
            totalPacks = batchList.size,
            totalTracks = batchList.sumOf { it.tracks.size },
            totalImportedBytes = batchList.sumOf { it.totalBytes },
            storageStats = storage,
            recentBatches = batchList.take(3),
            activeProgress = progress
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUiState())

    init {
        viewModelScope.launch {
            manifestManager.ensureLoaded()
            refreshStorageStats()
            manifestManager.batches.collect { list ->
                _setupState.update { state ->
                    state.copy(existingPlaylists = list.map { it.playlistName }.distinct())
                }
            }
        }
        viewModelScope.launch {
            // Refresh device storage whenever an import finishes.
            importController.progress.collect { progress ->
                if (progress.status == com.example.data.model.ImportJobStatus.COMPLETED ||
                    progress.status == com.example.data.model.ImportJobStatus.CANCELLED
                ) {
                    refreshStorageStats()
                }
            }
        }
    }

    fun refreshStorageStats() {
        viewModelScope.launch {
            _storageStats.value = storageRepository.getStorageStats()
        }
    }

    fun toggleTheme() {
        viewModelScope.launch {
            themePreferences.setDarkTheme(!isDarkTheme.value)
        }
    }

    fun selectSourceType(type: SourceType) {
        if (_setupState.value.sourceType == type) return
        _setupState.update {
            it.copy(
                sourceType = type,
                selectedUris = emptyList(),
                sourceLabel = "",
                detectedTrackCount = 0,
                isScanningSelection = false,
                validationMessage = null
            )
        }
    }

    fun onFolderSelected(context: Context, treeUri: Uri) {
        // Request persistable read grant so the foreground service stays authorized across pauses.
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        val label = docId?.substringAfter(':')?.substringAfterLast('/')?.ifBlank { "Selected Folder" }
            ?: "Selected Folder"

        _setupState.update {
            it.copy(
                sourceType = SourceType.FOLDER,
                selectedUris = listOf(treeUri.toString()),
                sourceLabel = label,
                detectedTrackCount = 0,
                isScanningSelection = true,
                validationMessage = null
            )
        }

        viewModelScope.launch {
            val found = storageRepository.scanFolderTree(treeUri)
            _setupState.update {
                it.copy(
                    detectedTrackCount = found.size,
                    isScanningSelection = false,
                    validationMessage = if (found.isEmpty()) {
                        "No .mp3 or .m4a files found in this folder."
                    } else null
                )
            }
        }
    }

    fun onMultipleFilesSelected(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        uris.forEach { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        _setupState.update {
            it.copy(
                sourceType = SourceType.MULTIPLE_FILES,
                selectedUris = uris.map(Uri::toString),
                sourceLabel = "${uris.size} selected file(s)",
                detectedTrackCount = uris.size,
                isScanningSelection = false,
                validationMessage = null
            )
        }
    }

    fun onZipSelected(context: Context, zipUri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                zipUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val desc = storageRepository.describeSingleDocument(zipUri)
        val label = desc?.originalName ?: "music_pack.zip"
        _setupState.update {
            it.copy(
                sourceType = SourceType.ZIP_ARCHIVE,
                selectedUris = listOf(zipUri.toString()),
                sourceLabel = label,
                detectedTrackCount = 0,
                isScanningSelection = true,
                validationMessage = null
            )
        }
        viewModelScope.launch {
            val count = storageRepository.countAudioEntriesInZip(zipUri)
            _setupState.update {
                it.copy(
                    detectedTrackCount = count,
                    isScanningSelection = false,
                    validationMessage = if (count == 0) {
                        "No .mp3 or .m4a entries detected inside this ZIP archive."
                    } else null
                )
            }
        }
    }

    fun updatePlaylistName(value: String) {
        _setupState.update { it.copy(playlistInput = value) }
    }

    fun setDeduplicateBySha256(enabled: Boolean) {
        _setupState.update { it.copy(deduplicateBySha256 = enabled) }
    }

    fun setSanitizeFilenames(enabled: Boolean) {
        _setupState.update { it.copy(sanitizeFilenames = enabled) }
    }

    fun setChunkOption(option: ChunkOption) {
        _setupState.update { it.copy(chunkOption = option) }
    }

    fun setNotificationPermissionDenied(denied: Boolean) {
        _setupState.update { it.copy(notificationPermissionDenied = denied) }
    }

    /**
     * Enqueues the configured [ImportJobRequest] and starts [BulkImportService].
     */
    fun startBulkImport(context: Context) {
        val state = _setupState.value
        if (importController.progress.value.isActive) {
            _events.tryEmit(UiEvent.ShowMessage("An import is already running."))
            return
        }
        if (state.selectedUris.isEmpty()) {
            _setupState.update { it.copy(validationMessage = "Select a folder, audio files, or a ZIP pack first.") }
            return
        }
        val cleanPlaylist = state.sanitizedPlaylistName
        val request = ImportJobRequest(
            batchId = UUID.randomUUID().toString(),
            sourceType = state.sourceType,
            sourceUris = state.selectedUris,
            sourceDisplayLabel = state.sourceLabel.ifBlank { state.sourceType.name },
            playlistName = state.playlistInput.trim().ifBlank { cleanPlaylist },
            sanitizedPlaylistName = cleanPlaylist,
            deduplicateBySha256 = state.deduplicateBySha256,
            sanitizeFilenames = state.sanitizeFilenames,
            chunkSize = state.chunkOption.size
        )

        importController.enqueueRequest(request)
        val result = BulkImportService.startImport(context.applicationContext)
        if (result.isFailure) {
            importController.resetIfIdleOrFinished()
            _events.tryEmit(
                UiEvent.ShowMessage(
                    result.exceptionOrNull()?.message ?: "Unable to start foreground import service."
                )
            )
            return
        }

        // Clear selection gently while keeping user's preferred options intact.
        _setupState.update {
            it.copy(
                selectedUris = emptyList(),
                sourceLabel = "",
                detectedTrackCount = 0,
                validationMessage = null
            )
        }
        _events.tryEmit(UiEvent.NavigateToHistory)
    }

    fun pauseImport(context: Context) {
        BulkImportService.sendAction(context.applicationContext, BulkImportService.ACTION_PAUSE)
    }

    fun resumeImport(context: Context) {
        BulkImportService.sendAction(context.applicationContext, BulkImportService.ACTION_RESUME)
    }

    fun cancelImport(context: Context) {
        BulkImportService.sendAction(context.applicationContext, BulkImportService.ACTION_CANCEL)
    }

    fun dismissCompletedProgress() {
        importController.resetIfIdleOrFinished()
    }

    fun rollbackBatch(batch: ImportBatchManifest) {
        if (_rollingBackBatchId.value != null) return
        _rollingBackBatchId.value = batch.batchId
        viewModelScope.launch {
            try {
                val result = storageRepository.rollbackBatch(batch)
                refreshStorageStats()
                _events.emit(UiEvent.RollbackCompleted(result))
            } catch (t: Throwable) {
                _events.emit(UiEvent.ShowMessage(t.message ?: "Rollback failed."))
            } finally {
                _rollingBackBatchId.value = null
            }
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return MainViewModel(
                        manifestManager = container.manifestManager,
                        storageRepository = container.storageRepository,
                        importController = container.importController,
                        themePreferences = container.themePreferences,
                        processorName = container.audioProcessor.processorName
                    ) as T
                }
            }
    }
}
