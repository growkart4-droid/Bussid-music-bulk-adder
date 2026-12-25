package com.example.ui.state

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.export.BussidBundleExporter
import com.example.data.manifest.ManifestManager
import com.example.data.model.BundleExportResult
import com.example.data.model.ChunkOption
import com.example.data.model.CollisionPolicy
import com.example.data.model.CollisionRiskReport
import com.example.data.model.ImportBatchManifest
import com.example.data.model.ImportJobProgress
import com.example.data.model.ImportJobRequest
import com.example.data.model.RollbackResult
import com.example.data.model.SourceType
import com.example.data.model.StorageStats
import com.example.data.preferences.ThemePreferences
import com.example.BuildConfig
import com.example.data.storage.FilenameSanitizer
import com.example.data.storage.StorageRepository
import com.example.data.update.AppUpdateChecker
import com.example.data.update.AvailableUpdate
import com.example.data.update.UpdateCheckResult
import com.example.data.update.UpdateSettings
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
    val collisionPolicy: CollisionPolicy = CollisionPolicy.RENAME_SUFFIX,
    val riskReport: CollisionRiskReport? = null,
    val chunkOption: ChunkOption = ChunkOption.CHUNK_50,
    val existingPlaylists: List<String> = emptyList(),
    val notificationPermissionDenied: Boolean = false,
    val sharedAudioReadGranted: Boolean = false,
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
    private val bundleExporter: BussidBundleExporter,
    private val importController: ImportController,
    private val themePreferences: ThemePreferences,
    private val appUpdateChecker: AppUpdateChecker,
    val processorName: String
) : ViewModel() {

    val currentVersionName: String = BuildConfig.VERSION_NAME

    private val _storageStats = MutableStateFlow(StorageStats())
    private val _setupState = MutableStateFlow(ImportSetupUiState())
    val setupState: StateFlow<ImportSetupUiState> = _setupState.asStateFlow()

    // Cached candidate (displayName, mimeType) pairs for instant re-evaluation when playlist/toggle changes.
    private var lastCandidates: List<Pair<String, String?>> = emptyList()

    private val _updateResult = MutableStateFlow<UpdateCheckResult>(UpdateCheckResult.Idle)
    val updateResult: StateFlow<UpdateCheckResult> = _updateResult.asStateFlow()

    private val _activeUpdateDialog = MutableStateFlow<AvailableUpdate?>(null)
    val activeUpdateDialog: StateFlow<AvailableUpdate?> = _activeUpdateDialog.asStateFlow()

    val updateSettings: StateFlow<UpdateSettings> = appUpdateChecker.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, UpdateSettings())

    private var didAutoCheckThisSession = false

    private val _rollingBackBatchId = MutableStateFlow<String?>(null)
    val rollingBackBatchId: StateFlow<String?> = _rollingBackBatchId.asStateFlow()

    private val _isExportingBundle = MutableStateFlow(false)
    val isExportingBundle: StateFlow<Boolean> = _isExportingBundle.asStateFlow()

    private val _bundleExportResult = MutableStateFlow<BundleExportResult?>(null)
    val bundleExportResult: StateFlow<BundleExportResult?> = _bundleExportResult.asStateFlow()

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
        viewModelScope.launch {
            // Auto-check GitHub Releases once per app session when configured and enabled.
            appUpdateChecker.settings.collect { settings ->
                if (!didAutoCheckThisSession && settings.autoCheckEnabled && settings.githubRepo.isNotBlank()) {
                    didAutoCheckThisSession = true
                    checkForUpdates(autoPrompt = true)
                }
            }
        }
    }

    fun checkForUpdates(autoPrompt: Boolean = false) {
        val repo = updateSettings.value.githubRepo
        if (repo.isBlank()) {
            _updateResult.value = UpdateCheckResult.NotConfigured
            return
        }
        if (_updateResult.value is UpdateCheckResult.Checking) return
        _updateResult.value = UpdateCheckResult.Checking
        viewModelScope.launch {
            val result = appUpdateChecker.checkLatestRelease(repo, currentVersionName)
            _updateResult.value = result
            if (result is UpdateCheckResult.UpdateFound) {
                if (autoPrompt || _activeUpdateDialog.value == null) {
                    _activeUpdateDialog.value = result.update
                }
            }
        }
    }

    fun saveUpdateSettings(repo: String, autoCheck: Boolean) {
        viewModelScope.launch {
            val res = appUpdateChecker.saveSettings(repo, autoCheck)
            if (res.isFailure) {
                _events.emit(UiEvent.ShowMessage(res.exceptionOrNull()?.message ?: "Invalid repository."))
                return@launch
            }
            val savedRepo = res.getOrDefault("")
            if (savedRepo.isBlank()) {
                _updateResult.value = UpdateCheckResult.NotConfigured
                _events.emit(UiEvent.ShowMessage("Update check repo cleared."))
            } else {
                checkForUpdates(autoPrompt = true)
            }
        }
    }

    fun openUpdateDialog(update: AvailableUpdate) {
        _activeUpdateDialog.value = update
    }

    fun dismissUpdateDialog() {
        _activeUpdateDialog.value = null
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
        lastCandidates = emptyList()
        _setupState.update {
            it.copy(
                sourceType = type,
                selectedUris = emptyList(),
                sourceLabel = "",
                detectedTrackCount = 0,
                riskReport = null,
                isScanningSelection = false,
                validationMessage = null
            )
        }
    }

    fun onFolderSelected(context: Context, treeUri: Uri) {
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
                riskReport = null,
                isScanningSelection = true,
                validationMessage = null
            )
        }

        viewModelScope.launch {
            val found = storageRepository.scanFolderTree(treeUri)
            lastCandidates = found.map { it.originalName to it.mimeType }
            val report = if (found.isNotEmpty()) {
                storageRepository.buildCollisionRiskReport(
                    candidates = lastCandidates,
                    sanitizedPlaylist = _setupState.value.sanitizedPlaylistName,
                    sanitizeFilenames = _setupState.value.sanitizeFilenames,
                    hasSharedAudioReadPermission = _setupState.value.sharedAudioReadGranted
                )
            } else null

            _setupState.update {
                it.copy(
                    detectedTrackCount = found.size,
                    riskReport = report,
                    isScanningSelection = false,
                    validationMessage = if (found.isEmpty()) {
                        "No supported audio files found (verified: .mp3, .ogg, .wav, .aif, .aiff)."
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
                riskReport = null,
                isScanningSelection = true,
                validationMessage = null
            )
        }
        viewModelScope.launch {
            val described = storageRepository.describeDocumentUris(uris)
            lastCandidates = described.map { it.originalName to it.mimeType }
            val report = storageRepository.buildCollisionRiskReport(
                candidates = lastCandidates,
                sanitizedPlaylist = _setupState.value.sanitizedPlaylistName,
                sanitizeFilenames = _setupState.value.sanitizeFilenames,
                hasSharedAudioReadPermission = _setupState.value.sharedAudioReadGranted
            )
            _setupState.update {
                it.copy(
                    riskReport = report,
                    isScanningSelection = false
                )
            }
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
                riskReport = null,
                isScanningSelection = true,
                validationMessage = null
            )
        }
        viewModelScope.launch {
            val names = storageRepository.scanZipAudioEntries(zipUri)
            lastCandidates = names.map { it to FilenameSanitizer.canonicalMimeType(it, null) }
            val report = if (names.isNotEmpty()) {
                storageRepository.buildCollisionRiskReport(
                    candidates = lastCandidates,
                    sanitizedPlaylist = _setupState.value.sanitizedPlaylistName,
                    sanitizeFilenames = _setupState.value.sanitizeFilenames,
                    hasSharedAudioReadPermission = _setupState.value.sharedAudioReadGranted
                )
            } else null

            _setupState.update {
                it.copy(
                    detectedTrackCount = names.size,
                    riskReport = report,
                    isScanningSelection = false,
                    validationMessage = if (names.isEmpty()) {
                        "No recognized audio entries detected inside this ZIP archive."
                    } else null
                )
            }
        }
    }

    private fun refreshRiskReport() {
        if (lastCandidates.isEmpty()) return
        val snapshot = _setupState.value
        viewModelScope.launch {
            val report = storageRepository.buildCollisionRiskReport(
                candidates = lastCandidates,
                sanitizedPlaylist = snapshot.sanitizedPlaylistName,
                sanitizeFilenames = snapshot.sanitizeFilenames,
                hasSharedAudioReadPermission = snapshot.sharedAudioReadGranted
            )
            _setupState.update { it.copy(riskReport = report) }
        }
    }

    fun updatePlaylistName(value: String) {
        _setupState.update { it.copy(playlistInput = value) }
        refreshRiskReport()
    }

    fun setDeduplicateBySha256(enabled: Boolean) {
        _setupState.update { it.copy(deduplicateBySha256 = enabled) }
    }

    fun setSanitizeFilenames(enabled: Boolean) {
        _setupState.update { it.copy(sanitizeFilenames = enabled) }
        refreshRiskReport()
    }

    fun setCollisionPolicy(policy: CollisionPolicy) {
        _setupState.update { it.copy(collisionPolicy = policy) }
    }

    fun setChunkOption(option: ChunkOption) {
        _setupState.update { it.copy(chunkOption = option) }
    }

    fun setNotificationPermissionDenied(denied: Boolean) {
        _setupState.update { it.copy(notificationPermissionDenied = denied) }
    }

    fun setSharedAudioReadGranted(granted: Boolean) {
        _setupState.update { it.copy(sharedAudioReadGranted = granted) }
        refreshRiskReport()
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
            collisionPolicy = state.collisionPolicy,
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

        lastCandidates = emptyList()
        _setupState.update {
            it.copy(
                selectedUris = emptyList(),
                sourceLabel = "",
                detectedTrackCount = 0,
                riskReport = null,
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

    fun exportBundle(destinationUri: Uri, targetBatch: ImportBatchManifest?, suggestedFileName: String) {
        if (_isExportingBundle.value) return
        val sourceBatches = if (targetBatch != null) {
            listOf(targetBatch)
        } else {
            manifestManager.batches.value
        }
        if (sourceBatches.isEmpty()) {
            _events.tryEmit(UiEvent.ShowMessage("No imported batches available to export."))
            return
        }
        _isExportingBundle.value = true
        viewModelScope.launch {
            try {
                val result = bundleExporter.exportBundleToZip(
                    destinationUri = destinationUri,
                    batches = sourceBatches,
                    suggestedFileName = suggestedFileName,
                    activePlaylistName = targetBatch?.playlistName
                        ?: importController.progress.value.playlistName.takeIf { it.isNotBlank() }
                )
                _bundleExportResult.value = result
            } catch (t: Throwable) {
                _events.emit(UiEvent.ShowMessage(t.message ?: "Bundle export failed."))
            } finally {
                _isExportingBundle.value = false
            }
        }
    }

    fun dismissBundleExportResult() {
        _bundleExportResult.value = null
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return MainViewModel(
                        manifestManager = container.manifestManager,
                        storageRepository = container.storageRepository,
                        bundleExporter = container.bundleExporter,
                        importController = container.importController,
                        themePreferences = container.themePreferences,
                        appUpdateChecker = container.appUpdateChecker,
                        processorName = container.audioProcessor.processorName
                    ) as T
                }
            }
    }
}
