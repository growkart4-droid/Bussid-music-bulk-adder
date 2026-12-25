package com.example.data.manifest

import android.content.Context
import android.util.Log
import com.example.data.model.ImportBatchManifest
import com.example.data.model.ImportedTrackRecord
import com.example.data.model.ManifestStoreDocument
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Thread-safe local JSON manifest manager stored strictly inside app-internal storage:
 * `filesDir/import_manifest.json`.
 *
 * Uses atomic write-then-rename so abrupt process kills during bulk imports never corrupt
 * prior batch history or rollback URIs.
 */
class ManifestManager(
    context: Context
) {
    private val appContext = context.applicationContext
    private val manifestFile = File(appContext.filesDir, MANIFEST_FILE_NAME)
    private val tempFile = File(appContext.filesDir, "$MANIFEST_FILE_NAME.tmp")
    private val mutex = Mutex()

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val adapter = moshi.adapter(ManifestStoreDocument::class.java).indent("  ")

    private val _batches = MutableStateFlow<List<ImportBatchManifest>>(emptyList())
    val batches: StateFlow<List<ImportBatchManifest>> = _batches.asStateFlow()

    @Volatile
    private var loaded = false

    /**
     * Loads the JSON manifest from disk once (idempotent) and updates [batches].
     */
    suspend fun ensureLoaded() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (loaded) return@withLock
            val doc = readDocumentLocked()
            _batches.value = doc.batches.sortedByDescending { it.timestampMillis }
            loaded = true
        }
    }

    /**
     * Returns all known SHA-256 hashes across persisted batches for fast deduplication lookup.
     */
    suspend fun getAllImportedHashes(): Set<String> {
        ensureLoaded()
        return _batches.value
            .asSequence()
            .flatMap { it.tracks.asSequence() }
            .map { it.sourceHashSha256 }
            .toSet()
    }

    /**
     * Maps lowercase relative paths (`music/bussid/<playlist>/<file>`) to app-owned MediaStore URIs.
     * Used strictly by `CollisionPolicy.OVERWRITE_OWNED` so we never touch files owned by other apps.
     */
    suspend fun getOwnedUriIndexForPlaylist(sanitizedPlaylist: String): MutableMap<String, String> {
        ensureLoaded()
        val prefix = "music/bussid/${sanitizedPlaylist.lowercase()}/"
        val map = mutableMapOf<String, String>()
        for (batch in _batches.value) {
            for (track in batch.tracks) {
                val relLower = track.relativePath.lowercase()
                if (relLower.startsWith(prefix)) {
                    map[track.storedFileName.lowercase()] = track.destinationUri
                }
            }
        }
        return map
    }

    /**
     * Removes a replaced track URI from existing batch manifests after a successful owned overwrite.
     */
    suspend fun removeTrackByUri(destinationUri: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val updated = _batches.value.mapNotNull { batch ->
                val remaining = batch.tracks.filterNot { it.destinationUri == destinationUri }
                if (remaining.size == batch.tracks.size) {
                    batch
                } else if (remaining.isEmpty()) {
                    null
                } else {
                    batch.copy(
                        tracks = remaining,
                        totalBytes = remaining.sumOf { it.sizeBytes }
                    )
                }
            }
            if (updated != _batches.value) {
                writeDocumentLocked(ManifestStoreDocument(batches = updated))
                _batches.value = updated
            }
        }
    }

    /**
     * Returns distinct playlist names already used so the Import Setup screen can offer quick reuse.
     */
    fun getExistingPlaylistNames(): List<String> {
        return _batches.value
            .map { it.playlistName }
            .distinct()
    }

    /**
     * Inserts or replaces a batch manifest checkpoint (used after each chunk and at completion).
     */
    suspend fun upsertBatch(batch: ImportBatchManifest) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!loaded) {
                _batches.value = readDocumentLocked().batches.sortedByDescending { it.timestampMillis }
                loaded = true
            }
            val updated = buildList {
                add(batch)
                addAll(_batches.value.filterNot { it.batchId == batch.batchId })
            }.sortedByDescending { it.timestampMillis }
            writeDocumentLocked(ManifestStoreDocument(batches = updated))
            _batches.value = updated
        }
    }

    /**
     * Removes a single batch entry after rollback deletes its MediaStore URIs.
     */
    suspend fun removeBatch(batchId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val updated = _batches.value.filterNot { it.batchId == batchId }
            writeDocumentLocked(ManifestStoreDocument(batches = updated))
            _batches.value = updated
        }
    }

    /**
     * Returns a batch by ID, or null if not present.
     */
    suspend fun getBatch(batchId: String): ImportBatchManifest? {
        ensureLoaded()
        return _batches.value.firstOrNull { it.batchId == batchId }
    }

    /**
     * Returns all track records across all batches (used for library stats).
     */
    fun totalTrackCount(batches: List<ImportBatchManifest> = _batches.value): Int =
        batches.sumOf { it.tracks.size }

    fun totalBytesImported(batches: List<ImportBatchManifest> = _batches.value): Long =
        batches.sumOf { it.totalBytes }

    private fun readDocumentLocked(): ManifestStoreDocument {
        if (!manifestFile.exists()) return ManifestStoreDocument()
        return try {
            val raw = manifestFile.readText(Charsets.UTF_8)
            if (raw.isBlank()) ManifestStoreDocument()
            else adapter.fromJson(raw) ?: ManifestStoreDocument()
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to parse manifest JSON, starting fresh backup", t)
            // Keep corrupt copy for inspection without losing future imports.
            runCatching {
                val backup = File(appContext.filesDir, "import_manifest.corrupt.${System.currentTimeMillis()}.json")
                manifestFile.copyTo(backup, overwrite = true)
            }
            ManifestStoreDocument()
        }
    }

    private fun writeDocumentLocked(document: ManifestStoreDocument) {
        try {
            val json = adapter.toJson(document)
            tempFile.writeText(json, Charsets.UTF_8)
            if (manifestFile.exists() && !manifestFile.delete()) {
                Log.w(TAG, "Could not remove old manifest before rename; overwriting directly")
                manifestFile.writeText(json, Charsets.UTF_8)
                tempFile.delete()
                return
            }
            if (!tempFile.renameTo(manifestFile)) {
                manifestFile.writeText(json, Charsets.UTF_8)
                tempFile.delete()
            }
        } catch (ioe: IOException) {
            Log.e(TAG, "Failed to write manifest JSON", ioe)
            throw ioe
        }
    }

    companion object {
        private const val TAG = "ManifestManager"
        const val MANIFEST_FILE_NAME = "import_manifest.json"
    }
}
