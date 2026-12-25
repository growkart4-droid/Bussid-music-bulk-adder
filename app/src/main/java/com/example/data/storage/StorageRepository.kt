package com.example.data.storage

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import com.example.data.manifest.ManifestManager
import com.example.data.model.CollisionPolicy
import com.example.data.model.CollisionRiskReport
import com.example.data.model.FormatSupportTier
import com.example.data.model.ImportBatchManifest
import com.example.data.model.ImportedTrackRecord
import com.example.data.model.RollbackResult
import com.example.data.model.SourceTrackDescriptor
import com.example.data.model.StorageStats
import com.example.data.pipeline.AudioProcessingRequest
import com.example.data.pipeline.AudioProcessingResult
import com.example.data.pipeline.AudioProcessor
import com.example.data.pipeline.AudioValidationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Outcome of importing one candidate track through the SAF -> [AudioProcessor] -> MediaStore pipeline.
 */
sealed class SingleTrackImportOutcome {
    data class Imported(val record: ImportedTrackRecord) : SingleTrackImportOutcome()
    data class Skipped(
        val reason: String,
        val isCollisionSkip: Boolean = false,
        val isUnverifiedWarning: Boolean = false,
        val sha256: String? = null
    ) : SingleTrackImportOutcome()

    data class Failed(val reason: String) : SingleTrackImportOutcome()
}

/**
 * Scoped Storage compliant repository aligned with BUSSID v4.8 rules:
 * - Reads exclusively via SAF (`DocumentsContract` / `OpenDocument` / `ZipInputStream`)
 * - Writes strictly to `MediaStore.Audio.Media.EXTERNAL_CONTENT_URI` under `Music/BUSSID/<SanitizedPlaylist>/`
 *   with `IS_MUSIC = 1`, `RELATIVE_PATH`, and `IS_PENDING = 1 -> 0`
 * - Never writes to `BUSSID/Musics/`, `tracks.txt`, `playlists.txt`, `ingame_playlist.m3u`, or `stream.txt`
 * - Classifies verified (`.mp3`, `.ogg`, `.wav`, `.aif`, `.aiff`) vs unverified (`.m4a`, `.aac`, `.flac`) formats
 * - Enforces explicit collision policy (`SKIP`, `RENAME_SUFFIX`, `OVERWRITE_OWNED`)
 * - Exact-URI rollback scoped strictly to our own logged MediaStore URIs
 */
class StorageRepository(
    context: Context,
    private val manifestManager: ManifestManager,
    private val audioProcessor: AudioProcessor
) {
    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver

    suspend fun getStorageStats(): StorageStats = withContext(Dispatchers.IO) {
        try {
            val stat = StatFs(Environment.getDataDirectory().path)
            StorageStats(
                availableBytes = stat.availableBytes,
                totalBytes = stat.totalBytes
            )
        } catch (t: Throwable) {
            Log.e(TAG, "Unable to read StatFs storage stats", t)
            StorageStats()
        }
    }

    /**
     * Recursively discovers all recognized audio files (verified + unverified so UI can warn clearly)
     * inside a user-selected SAF directory tree.
     */
    suspend fun scanFolderTree(treeUri: Uri): List<SourceTrackDescriptor> = withContext(Dispatchers.IO) {
        val results = mutableListOf<SourceTrackDescriptor>()
        val rootDocId = try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (t: Throwable) {
            Log.e(TAG, "Invalid SAF tree URI: $treeUri", t)
            return@withContext emptyList()
        }

        val visitedDirs = mutableSetOf<String>()
        traverseDirectory(treeUri, rootDocId, depth = 0, visitedDirs = visitedDirs, out = results)
        results.sortedBy { it.originalName.lowercase(Locale.US) }
    }

    private suspend fun traverseDirectory(
        treeUri: Uri,
        parentDocId: String,
        depth: Int,
        visitedDirs: MutableSet<String>,
        out: MutableList<SourceTrackDescriptor>
    ) {
        if (depth > MAX_FOLDER_DEPTH || !visitedDirs.add(parentDocId)) return
        currentCoroutineContext().ensureActive()

        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )

        var cursor: Cursor? = null
        try {
            cursor = resolver.query(childrenUri, projection, null, null, null)
            while (cursor != null && cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                val docId = cursor.getString(0) ?: continue
                val displayName = cursor.getString(1) ?: continue
                val mimeType = cursor.getString(2)
                val size = if (cursor.isNull(3)) -1L else cursor.getLong(3)

                if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                    traverseDirectory(treeUri, docId, depth + 1, visitedDirs, out)
                } else if (!displayName.startsWith("._") && FilenameSanitizer.isRecognizedAudio(displayName, mimeType)) {
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    out.add(
                        SourceTrackDescriptor(
                            sourceUri = docUri.toString(),
                            originalName = displayName,
                            mimeType = mimeType,
                            sizeBytes = size
                        )
                    )
                }
            }
        } catch (se: SecurityException) {
            Log.w(TAG, "SAF permission lost reading $childrenUri", se)
        } catch (t: Throwable) {
            Log.w(TAG, "Error traversing folder $parentDocId", t)
        } finally {
            cursor?.close()
        }
    }

    suspend fun describeDocumentUris(uris: List<Uri>): List<SourceTrackDescriptor> =
        withContext(Dispatchers.IO) {
            uris.mapNotNull { uri ->
                currentCoroutineContext().ensureActive()
                describeSingleDocument(uri)
            }
        }

    fun describeSingleDocument(uri: Uri): SourceTrackDescriptor? {
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "audio_track"
        var size = -1L
        val mimeType = runCatching { resolver.getType(uri) }.getOrNull()

        var cursor: Cursor? = null
        try {
            cursor = resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )
            if (cursor != null && cursor.moveToFirst()) {
                if (!cursor.isNull(0)) displayName = cursor.getString(0)
                if (!cursor.isNull(1)) size = cursor.getLong(1)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not query document metadata for $uri", t)
        } finally {
            cursor?.close()
        }

        return SourceTrackDescriptor(
            sourceUri = uri.toString(),
            originalName = displayName,
            mimeType = mimeType,
            sizeBytes = size
        )
    }

    /**
     * Scans ZIP audio entry names (UTF-8 safe) without inflating payloads.
     */
    suspend fun scanZipAudioEntries(zipUri: Uri): List<String> = withContext(Dispatchers.IO) {
        val entries = mutableListOf<String>()
        try {
            resolver.openInputStream(zipUri)?.use { raw ->
                ZipInputStream(BufferedInputStream(raw), Charsets.UTF_8).use { zis ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val entry = zis.nextEntry ?: break
                        if (!entry.isDirectory && isAllowedZipAudioEntry(entry.name)) {
                            entries.add(entry.name.substringAfterLast('/').substringAfterLast('\\'))
                        }
                        zis.closeEntry()
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed pre-scanning ZIP entries for $zipUri", t)
        }
        entries
    }

    /**
     * Builds a pre-import collision & BUSSID 4.8 format risk report before writing to MediaStore.
     */
    suspend fun buildCollisionRiskReport(
        candidates: List<Pair<String, String?>>,
        sanitizedPlaylist: String,
        sanitizeFilenames: Boolean,
        hasSharedAudioReadPermission: Boolean
    ): CollisionRiskReport = withContext(Dispatchers.IO) {
        val existingNames = queryExistingPlaylistFileNames(sanitizedPlaylist)
        val ownedIndex = manifestManager.getOwnedUriIndexForPlaylist(sanitizedPlaylist)
        val knownNames = (existingNames + ownedIndex.keys).toSet()

        var verified = 0
        var unverified = 0
        var collisions = 0
        val unverifiedExts = mutableSetOf<String>()
        val seenBatchNames = mutableSetOf<String>()

        candidates.forEachIndexed { idx, (name, mime) ->
            val tier = FilenameSanitizer.classifyFormat(name, mime)
            val ext = FilenameSanitizer.canonicalExtension(name, mime)
            when (tier) {
                FormatSupportTier.VERIFIED_BUSSID_48 -> verified++
                FormatSupportTier.UNVERIFIED_REQUIRES_TRANSCODE -> {
                    unverified++
                    unverifiedExts.add(".$ext")
                }
                FormatSupportTier.UNSUPPORTED -> Unit
            }

            val sanitized = FilenameSanitizer.sanitizeAudioFileName(
                rawName = name,
                asciiFriendly = sanitizeFilenames,
                fallbackIndex = idx + 1,
                defaultExtension = ext
            ).lowercase(Locale.US)

            if (sanitized in knownNames || !seenBatchNames.add(sanitized)) {
                collisions++
            }
        }

        CollisionRiskReport(
            existingPlaylistFiles = knownNames.size,
            nameCollisionCount = collisions,
            verifiedCount = verified,
            unverifiedCount = unverified,
            unverifiedExtensions = unverifiedExts,
            scannedSharedStorage = hasSharedAudioReadPermission
        )
    }

    suspend fun queryExistingPlaylistFileNames(sanitizedPlaylist: String): MutableSet<String> =
        withContext(Dispatchers.IO) {
            val existing = mutableSetOf<String>()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext existing

            val relativePath = buildRelativeMusicPath(sanitizedPlaylist)
            val projection = arrayOf(MediaStore.Audio.Media.DISPLAY_NAME)
            val selection = "${MediaStore.Audio.Media.RELATIVE_PATH} = ?"
            val args = arrayOf(relativePath)

            try {
                resolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    args,
                    null
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(0)
                        if (!name.isNullOrBlank()) {
                            existing.add(name.lowercase(Locale.US))
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to list existing playlist files for $relativePath", t)
            }
            existing
        }

    suspend fun importSafTrack(
        descriptor: SourceTrackDescriptor,
        sanitizedPlaylist: String,
        sanitizeFilenames: Boolean,
        deduplicateBySha256: Boolean,
        collisionPolicy: CollisionPolicy,
        seenHashes: MutableSet<String>,
        existingNamesLowercase: MutableSet<String>,
        ownedUriByFileName: MutableMap<String, String>,
        index: Int
    ): SingleTrackImportOutcome = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext SingleTrackImportOutcome.Failed(
                "Scoped Storage MediaStore writes require Android 10 (API 29) or higher."
            )
        }

        val request = AudioProcessingRequest(
            sourceDisplayName = descriptor.originalName,
            sourceMimeType = descriptor.mimeType,
            expectedSizeBytes = descriptor.sizeBytes
        )

        val validation = audioProcessor.validateMetadata(request)
        if (validation is AudioValidationResult.Invalid) {
            return@withContext SingleTrackImportOutcome.Failed(validation.reason)
        }
        if (validation is AudioValidationResult.NeedsTranscode && !audioProcessor.transcodeHook.isAvailable) {
            val profile = validation.targetProfile
            return@withContext SingleTrackImportOutcome.Skipped(
                reason = ".${validation.sourceExtension} is unverified in BUSSID 4.8 — transcode to .mp3 (${profile.sampleRateHz / 1000.0} kHz, ${profile.minBitrateKbps}–${profile.maxBitrateKbps} kbps) before import.",
                isUnverifiedWarning = true
            )
        }

        val targetExt = when (validation) {
            is AudioValidationResult.ValidPassThrough -> validation.resolvedExtension
            is AudioValidationResult.NeedsTranscode -> validation.targetProfile.targetExtension
            is AudioValidationResult.Invalid -> "mp3"
        }
        val targetMime = when (validation) {
            is AudioValidationResult.ValidPassThrough -> validation.resolvedMimeType
            is AudioValidationResult.NeedsTranscode -> validation.targetProfile.targetMimeType
            is AudioValidationResult.Invalid -> "audio/mpeg"
        }
        val sourceUri = Uri.parse(descriptor.sourceUri)

        // Pre-hash before inserting a MediaStore row so duplicate tracks never clutter BUSSID.
        if (deduplicateBySha256) {
            val hash = try {
                resolver.openInputStream(sourceUri)?.use { stream -> computeSha256(stream) }
            } catch (t: Throwable) {
                return@withContext SingleTrackImportOutcome.Failed(
                    t.message ?: "Unable to open '${descriptor.originalName}'"
                )
            } ?: return@withContext SingleTrackImportOutcome.Failed(
                "Source stream unavailable for '${descriptor.originalName}'"
            )

            if (hash in seenHashes) {
                return@withContext SingleTrackImportOutcome.Skipped(
                    reason = "Duplicate SHA-256 hash",
                    sha256 = hash
                )
            }
        }

        val inputStream = try {
            resolver.openInputStream(sourceUri)
        } catch (t: Throwable) {
            return@withContext SingleTrackImportOutcome.Failed(
                t.message ?: "Cannot read '${descriptor.originalName}'"
            )
        } ?: return@withContext SingleTrackImportOutcome.Failed(
            "Unable to open '${descriptor.originalName}'"
        )

        inputStream.use { stream ->
            writeStreamToMediaStore(
                request = request,
                resolvedMimeType = targetMime,
                resolvedExtension = targetExt,
                inputStream = stream,
                sanitizedPlaylist = sanitizedPlaylist,
                sanitizeFilenames = sanitizeFilenames,
                deduplicateBySha256 = deduplicateBySha256,
                collisionPolicy = collisionPolicy,
                seenHashes = seenHashes,
                existingNamesLowercase = existingNamesLowercase,
                ownedUriByFileName = ownedUriByFileName,
                index = index
            )
        }
    }

    suspend fun importZipEntryStream(
        rawEntryName: String,
        entryStream: InputStream,
        sanitizedPlaylist: String,
        sanitizeFilenames: Boolean,
        deduplicateBySha256: Boolean,
        collisionPolicy: CollisionPolicy,
        seenHashes: MutableSet<String>,
        existingNamesLowercase: MutableSet<String>,
        ownedUriByFileName: MutableMap<String, String>,
        index: Int
    ): SingleTrackImportOutcome = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext SingleTrackImportOutcome.Failed(
                "Scoped Storage MediaStore writes require Android 10 (API 29) or higher."
            )
        }

        val baseName = rawEntryName.substringAfterLast('/').substringAfterLast('\\').trim()
        if (baseName.isBlank()) {
            return@withContext SingleTrackImportOutcome.Skipped("Empty ZIP entry name")
        }

        val guessedMime = FilenameSanitizer.canonicalMimeType(baseName, null)
        val preRequest = AudioProcessingRequest(baseName, guessedMime, -1L)
        val preValidation = audioProcessor.validateMetadata(preRequest)
        if (preValidation is AudioValidationResult.Invalid) {
            return@withContext SingleTrackImportOutcome.Failed(preValidation.reason)
        }
        if (preValidation is AudioValidationResult.NeedsTranscode && !audioProcessor.transcodeHook.isAvailable) {
            val profile = preValidation.targetProfile
            return@withContext SingleTrackImportOutcome.Skipped(
                reason = ".${preValidation.sourceExtension} is unverified in BUSSID 4.8 — transcode to .mp3 (${profile.sampleRateHz / 1000.0} kHz, ${profile.minBitrateKbps}–${profile.maxBitrateKbps} kbps) before import.",
                isUnverifiedWarning = true
            )
        }

        val tempDir = File(appContext.cacheDir, "zip_stage").apply { mkdirs() }
        val tempFile = File.createTempFile("bussid_stage_", ".tmp", tempDir)

        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var copiedBytes = 0L
            val buffer = ByteArray(64 * 1024)

            FileOutputStream(tempFile).use { fos ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = entryStream.read(buffer)
                    if (read <= 0) break
                    copiedBytes += read
                    if (copiedBytes > MAX_ZIP_ENTRY_BYTES) {
                        return@withContext SingleTrackImportOutcome.Failed(
                            "ZIP entry '$baseName' exceeded 250 MB safety cap"
                        )
                    }
                    digest.update(buffer, 0, read)
                    fos.write(buffer, 0, read)
                }
                fos.flush()
            }

            if (copiedBytes <= 0L) {
                return@withContext SingleTrackImportOutcome.Failed("Zero-byte ZIP entry '$baseName'")
            }

            val entryHash = digest.digest().toHexString()
            if (deduplicateBySha256 && entryHash in seenHashes) {
                return@withContext SingleTrackImportOutcome.Skipped(
                    reason = "Duplicate SHA-256 hash",
                    sha256 = entryHash
                )
            }

            val request = AudioProcessingRequest(baseName, guessedMime, copiedBytes)
            val targetExt = when (preValidation) {
                is AudioValidationResult.ValidPassThrough -> preValidation.resolvedExtension
                is AudioValidationResult.NeedsTranscode -> preValidation.targetProfile.targetExtension
                is AudioValidationResult.Invalid -> "mp3"
            }
            val targetMime = when (preValidation) {
                is AudioValidationResult.ValidPassThrough -> preValidation.resolvedMimeType
                is AudioValidationResult.NeedsTranscode -> preValidation.targetProfile.targetMimeType
                is AudioValidationResult.Invalid -> "audio/mpeg"
            }

            FileInputStream(tempFile).use { fis ->
                writeStreamToMediaStore(
                    request = request,
                    resolvedMimeType = targetMime,
                    resolvedExtension = targetExt,
                    inputStream = fis,
                    sanitizedPlaylist = sanitizedPlaylist,
                    sanitizeFilenames = sanitizeFilenames,
                    deduplicateBySha256 = deduplicateBySha256,
                    collisionPolicy = collisionPolicy,
                    seenHashes = seenHashes,
                    existingNamesLowercase = existingNamesLowercase,
                    ownedUriByFileName = ownedUriByFileName,
                    index = index
                )
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            SingleTrackImportOutcome.Failed(t.message ?: "Failed extracting '$baseName'")
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    /**
     * Publishes an audio track strictly into `MediaStore.Audio.Media.EXTERNAL_CONTENT_URI` under
     * `Music/BUSSID/<sanitizedPlaylist>/` with `IS_MUSIC = 1`, `RELATIVE_PATH`, and `IS_PENDING`.
     */
    private suspend fun writeStreamToMediaStore(
        request: AudioProcessingRequest,
        resolvedMimeType: String,
        resolvedExtension: String,
        inputStream: InputStream,
        sanitizedPlaylist: String,
        sanitizeFilenames: Boolean,
        deduplicateBySha256: Boolean,
        collisionPolicy: CollisionPolicy,
        seenHashes: MutableSet<String>,
        existingNamesLowercase: MutableSet<String>,
        ownedUriByFileName: MutableMap<String, String>,
        index: Int
    ): SingleTrackImportOutcome {
        val relativePath = buildRelativeMusicPath(sanitizedPlaylist)
        FilenameSanitizer.assertSafeRelativeMusicPath(relativePath)

        val candidateName = FilenameSanitizer.sanitizeAudioFileName(
            rawName = request.sourceDisplayName,
            asciiFriendly = sanitizeFilenames,
            fallbackIndex = index,
            defaultExtension = resolvedExtension,
            overrideExtension = resolvedExtension
        )
        val candidateKey = candidateName.lowercase(Locale.US)
        val alreadyExists = candidateKey in existingNamesLowercase || candidateKey in ownedUriByFileName

        var overwrittenOwnedUri: String? = null
        val finalFileName = when {
            !alreadyExists -> {
                existingNamesLowercase.add(candidateKey)
                candidateName
            }

            collisionPolicy == CollisionPolicy.SKIP -> {
                return SingleTrackImportOutcome.Skipped(
                    reason = "Skipped '$candidateName' to prevent BUSSID err_file_exists collision",
                    isCollisionSkip = true
                )
            }

            collisionPolicy == CollisionPolicy.RENAME_SUFFIX -> {
                FilenameSanitizer.makeUniqueFileName(candidateName, existingNamesLowercase)
            }

            collisionPolicy == CollisionPolicy.OVERWRITE_OWNED -> {
                val ownedUriStr = ownedUriByFileName[candidateKey]
                if (ownedUriStr != null) {
                    val deletedOwned = runCatching {
                        val rows = resolver.delete(Uri.parse(ownedUriStr), null, null)
                        rows > 0
                    }.getOrDefault(false)
                    if (deletedOwned) {
                        overwrittenOwnedUri = ownedUriStr
                        manifestManager.removeTrackByUri(ownedUriStr)
                        ownedUriByFileName.remove(candidateKey)
                        existingNamesLowercase.add(candidateKey)
                        candidateName
                    } else {
                        FilenameSanitizer.makeUniqueFileName(candidateName, existingNamesLowercase)
                    }
                } else {
                    // Existing file is NOT owned by this app; refuse to clobber and rename safely.
                    FilenameSanitizer.makeUniqueFileName(candidateName, existingNamesLowercase)
                }
            }

            else -> FilenameSanitizer.makeUniqueFileName(candidateName, existingNamesLowercase)
        }

        val title = finalFileName.substringBeforeLast('.')
        val contentValues = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, finalFileName)
            put(MediaStore.Audio.Media.TITLE, title)
            put(MediaStore.Audio.Media.MIME_TYPE, resolvedMimeType)
            put(MediaStore.Audio.Media.IS_MUSIC, 1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Audio.Media.RELATIVE_PATH, relativePath)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
        }

        val audioCollection: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val insertedUri: Uri = try {
            resolver.insert(audioCollection, contentValues)
                ?: if (audioCollection != MediaStore.Audio.Media.EXTERNAL_CONTENT_URI) {
                    resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, contentValues)
                } else null
        } catch (t: Throwable) {
            Log.e(TAG, "MediaStore insert failed for $finalFileName", t)
            return SingleTrackImportOutcome.Failed("MediaStore insert failed: ${t.message ?: finalFileName}")
        } ?: return SingleTrackImportOutcome.Failed("MediaStore rejected '$finalFileName' in $relativePath")

        var committed = false
        return try {
            val outStream = resolver.openOutputStream(insertedUri, "w")
                ?: resolver.openOutputStream(insertedUri)
                ?: return SingleTrackImportOutcome.Failed("Could not open MediaStore stream for '$finalFileName'")

            val processResult = outStream.use { os ->
                audioProcessor.process(request, inputStream, os)
            }

            when (processResult) {
                is AudioProcessingResult.TranscodeRequired -> {
                    SingleTrackImportOutcome.Skipped(
                        reason = processResult.reason,
                        isUnverifiedWarning = true
                    )
                }

                is AudioProcessingResult.Failure -> {
                    SingleTrackImportOutcome.Failed(processResult.reason)
                }

                is AudioProcessingResult.Success -> {
                    if (deduplicateBySha256 && processResult.sha256Hex in seenHashes) {
                        return SingleTrackImportOutcome.Skipped(
                            reason = "Duplicate SHA-256 hash",
                            sha256 = processResult.sha256Hex
                        )
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val commitValues = ContentValues().apply {
                            put(MediaStore.Audio.Media.IS_PENDING, 0)
                            put(MediaStore.Audio.Media.SIZE, processResult.bytesWritten)
                        }
                        val updatedRows = resolver.update(insertedUri, commitValues, null, null)
                        if (updatedRows == 0) {
                            val fallbackCommit = ContentValues().apply {
                                put(MediaStore.Audio.Media.IS_PENDING, 0)
                            }
                            resolver.update(insertedUri, fallbackCommit, null, null)
                        }
                    }
                    committed = true
                    seenHashes.add(processResult.sha256Hex)
                    ownedUriByFileName[finalFileName.lowercase(Locale.US)] = insertedUri.toString()

                    triggerMediaScanner(insertedUri, relativePath, finalFileName, processResult.mimeType)

                    SingleTrackImportOutcome.Imported(
                        ImportedTrackRecord(
                            sourceHashSha256 = processResult.sha256Hex,
                            originalName = request.sourceDisplayName,
                            storedFileName = finalFileName,
                            destinationUri = insertedUri.toString(),
                            relativePath = "$relativePath$finalFileName",
                            mimeType = processResult.mimeType,
                            sizeBytes = processResult.bytesWritten,
                            importedAtMillis = System.currentTimeMillis(),
                            wasConverted = processResult.wasConverted
                        )
                    )
                }
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            SingleTrackImportOutcome.Failed(t.message ?: "Write error for '$finalFileName'")
        } finally {
            if (!committed) {
                runCatching { resolver.delete(insertedUri, null, null) }
                if (overwrittenOwnedUri == null) {
                    existingNamesLowercase.remove(finalFileName.lowercase(Locale.US))
                }
            }
        }
    }

    private fun triggerMediaScanner(
        uri: Uri,
        relativePath: String,
        fileName: String,
        mimeType: String
    ) {
        try {
            val resolvedPath = queryDataPath(uri) ?: buildFallbackPublicPath(relativePath, fileName)
            if (resolvedPath != null) {
                MediaScannerConnection.scanFile(
                    appContext,
                    arrayOf(resolvedPath),
                    arrayOf(mimeType),
                    null
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "MediaScanner trigger skipped for $uri", t)
        }
    }

    @Suppress("DEPRECATION")
    private fun queryDataPath(uri: Uri): String? {
        return runCatching {
            resolver.query(uri, arrayOf(MediaStore.Audio.Media.DATA), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
            }
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun buildFallbackPublicPath(relativePath: String, fileName: String): String? {
        return runCatching {
            val root = Environment.getExternalStorageDirectory()
            File(root, "$relativePath$fileName").absolutePath
        }.getOrNull()
    }

    /**
     * Rolls back a batch strictly by deleting only the exact MediaStore URIs logged in its JSON manifest.
     */
    suspend fun rollbackBatch(batch: ImportBatchManifest): RollbackResult =
        withContext(Dispatchers.IO) {
            var deleted = 0
            var missing = 0
            var failed = 0

            for (track in batch.tracks) {
                currentCoroutineContext().ensureActive()
                val uri = runCatching { Uri.parse(track.destinationUri) }.getOrNull()
                if (uri == null) {
                    failed++
                    continue
                }
                try {
                    val rows = resolver.delete(uri, null, null)
                    if (rows > 0) deleted++ else missing++
                } catch (_: FileNotFoundException) {
                    missing++
                } catch (se: SecurityException) {
                    Log.w(TAG, "No permission to delete URI during rollback: $uri", se)
                    failed++
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed deleting URI during rollback: $uri", t)
                    failed++
                }
            }

            manifestManager.removeBatch(batch.batchId)
            RollbackResult(
                batchId = batch.batchId,
                playlistName = batch.playlistName,
                deletedCount = deleted,
                missingCount = missing,
                failedCount = failed
            )
        }

    fun cleanupTempStage() {
        runCatching { File(appContext.cacheDir, "zip_stage").deleteRecursively() }
    }

    fun isAllowedZipAudioEntry(entryName: String): Boolean {
        val normalized = entryName.replace('\\', '/')
        if (normalized.contains("__MACOSX/")) return false
        val base = normalized.substringAfterLast('/')
        if (base.isBlank() || base.startsWith("._")) return false
        return FilenameSanitizer.extensionOf(base) in FilenameSanitizer.ALL_RECOGNIZED_AUDIO_EXTENSIONS
    }

    private suspend fun computeSha256(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().toHexString()
    }

    private fun ByteArray.toHexString(): String {
        val chars = CharArray(size * 2)
        val hexDigits = "0123456789abcdef"
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            chars[i * 2] = hexDigits[v ushr 4]
            chars[i * 2 + 1] = hexDigits[v and 0x0F]
        }
        return String(chars)
    }

    companion object {
        private const val TAG = "StorageRepository"
        private const val MAX_FOLDER_DEPTH = 10
        private const val MAX_ZIP_ENTRY_BYTES = 250L * 1024L * 1024L

        fun buildRelativeMusicPath(sanitizedPlaylist: String): String {
            return "${Environment.DIRECTORY_MUSIC}/BUSSID/$sanitizedPlaylist/"
        }
    }
}
