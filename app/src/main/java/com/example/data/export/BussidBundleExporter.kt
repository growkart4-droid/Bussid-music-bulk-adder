package com.example.data.export

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.model.BundleExportResult
import com.example.data.model.BussidPlaylistEntry
import com.example.data.model.BussidPlaylistInfo
import com.example.data.model.BussidPlaylistsFile
import com.example.data.model.BussidTrackEntry
import com.example.data.model.BussidTrackInfo
import com.example.data.model.BussidTracksFile
import com.example.data.model.BussidV48Schema
import com.example.data.model.ImportBatchManifest
import com.example.data.model.ImportedTrackRecord
import com.example.data.storage.FilenameSanitizer
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Builds a verified BUSSID v4.8 Backup / ADB / Root export bundle ZIP via a user-selected SAF URI.
 *
 * Bundle layout:
 * - `tracks.txt` (exact BUSSID v4.8 JSON with 32-hex IDs and private-dir target URLs)
 * - `playlists.txt` (exact BUSSID v4.8 JSON with `ingamePlaylist` and `playLists`)
 * - `ingame_playlist.m3u` (M3U reference matching bundled filenames)
 * - `stream.txt` (empty reference placeholder for radio streams)
 * - `README_ADB_ROOT.txt` (Scoped Storage notice & manual ADB/root copy notes)
 * - `files/<normalized>.mp3` (normalized audio files copied from owned MediaStore URIs)
 *
 * Never writes to `/data/user/0/com.maleo.bussimulatorid/files/` directly.
 */
class BussidBundleExporter(
    context: Context
) {
    private val appContext = context.applicationContext
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val tracksAdapter = moshi.adapter(BussidTracksFile::class.java)
    private val playlistsAdapter = moshi.adapter(BussidPlaylistsFile::class.java)

    suspend fun exportBundleToZip(
        destinationUri: Uri,
        batches: List<ImportBatchManifest>,
        suggestedFileName: String,
        activePlaylistName: String? = null
    ): BundleExportResult = withContext(Dispatchers.IO) {
        if (batches.isEmpty()) {
            throw IOException("No imported batches available to export.")
        }

        // Deduplicate tracks deterministically across the exported batches so every ID is unique.
        val usedFileNames = mutableSetOf<String>()
        val hashToTrack = linkedMapOf<String, PreparedTrack>()
        val playlistGroups = linkedMapOf<String, MutableList<String>>()
        val playlistDisplayNames = linkedMapOf<String, String>()
        var nonMp3Count = 0

        for (batch in batches.sortedBy { it.timestampMillis }) {
            val cleanPlaylist = FilenameSanitizer.sanitizePlaylistName(batch.sanitizedPlaylistName.ifBlank { batch.playlistName })
            playlistDisplayNames.putIfAbsent(cleanPlaylist, batch.playlistName.ifBlank { cleanPlaylist })
            val trackIds = playlistGroups.getOrPut(cleanPlaylist) { mutableListOf() }

            for (record in batch.tracks) {
                val hashKey = record.sourceHashSha256.ifBlank { record.destinationUri }
                val existing = hashToTrack[hashKey]
                if (existing != null) {
                    if (existing.id !in trackIds) {
                        trackIds.add(existing.id)
                    }
                    continue
                }

                val ext = FilenameSanitizer.extensionOf(record.storedFileName)
                    .ifBlank { FilenameSanitizer.canonicalExtension(record.storedFileName, record.mimeType) }
                if (ext != "mp3") {
                    nonMp3Count++
                }
                val baseNormalized = FilenameSanitizer.sanitizeAudioFileName(
                    rawName = record.storedFileName,
                    asciiFriendly = true,
                    fallbackIndex = hashToTrack.size + 1,
                    defaultExtension = if (ext.isBlank()) "mp3" else ext,
                    overrideExtension = if (ext == "mp3") "mp3" else ext
                )
                val uniqueFileName = FilenameSanitizer.makeUniqueFileName(baseNormalized, usedFileNames)
                val trackId = deterministicHex32("track:$hashKey:$uniqueFileName")
                val displayName = record.storedFileName
                    .substringBeforeLast('.')
                    .replace('_', ' ')
                    .trim()
                    .ifBlank { uniqueFileName.substringBeforeLast('.') }

                val prepared = PreparedTrack(
                    id = trackId,
                    displayName = displayName,
                    bundleFileName = uniqueFileName,
                    targetUrl = "${BussidV48Schema.BUSSID_PRIVATE_FILES_DIR}/$uniqueFileName",
                    record = record
                )
                hashToTrack[hashKey] = prepared
                trackIds.add(trackId)
            }
        }

        val trackEntries = hashToTrack.values.map { p ->
            BussidTrackEntry(
                id = p.id,
                info = BussidTrackInfo(
                    name = p.displayName,
                    url = p.targetUrl
                )
            )
        }

        val usedPlaylistIds = mutableSetOf<String>()
        val playlistEntries = playlistGroups.entries.mapIndexed { idx, (cleanName, ids) ->
            var plId = deterministicHex32("playlist:$cleanName")
            if (!usedPlaylistIds.add(plId)) {
                plId = deterministicHex32("playlist:$cleanName:$idx")
                usedPlaylistIds.add(plId)
            }
            BussidPlaylistEntry(
                id = plId,
                info = BussidPlaylistInfo(
                    name = playlistDisplayNames[cleanName] ?: cleanName,
                    desc = "",
                    ids = ids.distinct()
                )
            )
        }

        val preferredClean = activePlaylistName?.let { FilenameSanitizer.sanitizePlaylistName(it) }
        val activePlaylistId = playlistEntries.firstOrNull { entry ->
            preferredClean != null && FilenameSanitizer.sanitizePlaylistName(entry.info.name) == preferredClean
        }?.id ?: playlistEntries.firstOrNull()?.id.orEmpty()

        val tracksFile = BussidTracksFile(tracks = trackEntries)
        val playlistsFile = BussidPlaylistsFile(
            ingamePlaylist = activePlaylistId,
            playLists = playlistEntries
        )

        val integrityErrors = verifyReferentialIntegrity(tracksFile, playlistsFile)
        if (integrityErrors.isNotEmpty()) {
            throw IOException("Referential integrity check failed: ${integrityErrors.first()}")
        }

        val tracksJson = tracksAdapter.toJson(tracksFile)
        val playlistsJson = playlistsAdapter.toJson(playlistsFile)
        val m3uContent = buildM3u(hashToTrack.values.toList(), activePlaylistId, playlistsFile)
        val streamContent = buildStreamReference()
        val readmeContent = buildReadme(playlistEntries.size, trackEntries.size, nonMp3Count)

        var bundledAudio = 0
        var missingAudio = 0
        var totalBytesWritten = 0L

        val outStream = appContext.contentResolver.openOutputStream(destinationUri, "w")
            ?: throw IOException("Unable to open destination ZIP URI for writing.")

        outStream.use { rawOut ->
            ZipOutputStream(BufferedOutputStream(rawOut, BUFFER_SIZE)).use { zos ->
                totalBytesWritten += writeTextEntry(zos, BussidV48Schema.TRACKS_FILE_NAME, tracksJson)
                totalBytesWritten += writeTextEntry(zos, BussidV48Schema.PLAYLISTS_FILE_NAME, playlistsJson)
                totalBytesWritten += writeTextEntry(zos, BussidV48Schema.M3U_FILE_NAME, m3uContent)
                totalBytesWritten += writeTextEntry(zos, BussidV48Schema.STREAM_FILE_NAME, streamContent)
                totalBytesWritten += writeTextEntry(zos, BussidV48Schema.README_FILE_NAME, readmeContent)

                val buffer = ByteArray(BUFFER_SIZE)
                for (prepared in hashToTrack.values) {
                    val sourceUri = runCatching { Uri.parse(prepared.record.destinationUri) }.getOrNull()
                    if (sourceUri == null) {
                        missingAudio++
                        continue
                    }
                    val input = runCatching { appContext.contentResolver.openInputStream(sourceUri) }.getOrNull()
                    if (input == null) {
                        missingAudio++
                        continue
                    }
                    try {
                        val entry = ZipEntry("${BussidV48Schema.BUNDLE_FILES_FOLDER}/${prepared.bundleFileName}")
                        zos.putNextEntry(entry)
                        input.use { ins ->
                            while (true) {
                                val read = ins.read(buffer)
                                if (read <= 0) break
                                zos.write(buffer, 0, read)
                                totalBytesWritten += read
                            }
                        }
                        zos.closeEntry()
                        bundledAudio++
                    } catch (_: Throwable) {
                        runCatching { zos.closeEntry() }
                        missingAudio++
                    }
                }
            }
        }

        val resolvedName = resolveDisplayName(destinationUri) ?: suggestedFileName
        val allErrors = buildList {
            addAll(integrityErrors)
            if (missingAudio > 0) {
                add("$missingAudio audio file(s) were missing from MediaStore and skipped in the ZIP.")
            }
        }

        BundleExportResult(
            fileName = resolvedName,
            playlistCount = playlistEntries.size,
            trackCount = trackEntries.size,
            audioFilesBundled = bundledAudio,
            missingAudioCount = missingAudio,
            nonMp3WarningCount = nonMp3Count,
            totalBytes = totalBytesWritten,
            integrityVerified = integrityErrors.isEmpty() && missingAudio == 0,
            integrityErrors = allErrors
        )
    }

    /**
     * Verifies exact BUSSID v4.8 ID & URL referential integrity before finalizing the bundle.
     */
    internal fun verifyReferentialIntegrity(
        tracksFile: BussidTracksFile,
        playlistsFile: BussidPlaylistsFile
    ): List<String> {
        val errors = mutableListOf<String>()
        val trackIds = mutableSetOf<String>()
        val trackUrls = mutableSetOf<String>()
        val expectedPrefix = "${BussidV48Schema.BUSSID_PRIVATE_FILES_DIR}/"

        for (track in tracksFile.tracks) {
            if (!BussidV48Schema.HEX_32_REGEX.matches(track.id)) {
                errors.add("Track ID is not 32 lowercase hex chars: ${track.id}")
            }
            if (!trackIds.add(track.id)) {
                errors.add("Duplicate track ID detected: ${track.id}")
            }
            if (!track.info.url.startsWith(expectedPrefix)) {
                errors.add("Track URL outside BUSSID private files dir: ${track.info.url}")
            }
            if (!trackUrls.add(track.info.url.lowercase(Locale.US))) {
                errors.add("Duplicate track URL detected: ${track.info.url}")
            }
        }

        val playlistIds = mutableSetOf<String>()
        for (playlist in playlistsFile.playLists) {
            if (!BussidV48Schema.HEX_32_REGEX.matches(playlist.id)) {
                errors.add("Playlist ID is not 32 lowercase hex chars: ${playlist.id}")
            }
            if (!playlistIds.add(playlist.id)) {
                errors.add("Duplicate playlist ID detected: ${playlist.id}")
            }
            for (refId in playlist.info.ids) {
                if (refId !in trackIds) {
                    errors.add("Playlist '${playlist.info.name}' references missing track ID: $refId")
                }
            }
        }

        if (playlistsFile.playLists.isNotEmpty() && playlistsFile.ingamePlaylist !in playlistIds) {
            errors.add("ingamePlaylist ID '${playlistsFile.ingamePlaylist}' not found in playLists.")
        }

        return errors
    }

    private fun buildM3u(
        tracks: List<PreparedTrack>,
        activePlaylistId: String,
        playlistsFile: BussidPlaylistsFile
    ): String {
        val activeIds = playlistsFile.playLists
            .firstOrNull { it.id == activePlaylistId }
            ?.info?.ids
            ?.toSet()
        val ordered = if (!activeIds.isNullOrEmpty()) {
            val byId = tracks.associateBy { it.id }
            activeIds.mapNotNull { byId[it] }
        } else {
            tracks
        }

        return buildString {
            appendLine("#EXTM3U")
            for (track in ordered) {
                val safeTitle = track.displayName.replace("\r", " ").replace("\n", " ")
                appendLine("#EXTINF:-1,$safeTitle")
                appendLine("${BussidV48Schema.BUSSID_PRIVATE_FILES_DIR}/${track.bundleFileName}")
            }
        }
    }

    private fun buildStreamReference(): String {
        return """{"streams":[]}"""
    }

    private fun buildReadme(playlistCount: Int, trackCount: Int, nonMp3Count: Int): String {
        return buildString {
            appendLine("BUSSID v4.8 Backup / ADB / Root Export Bundle")
            appendLine("=============================================")
            appendLine()
            appendLine("Playlists: $playlistCount")
            appendLine("Tracks:    $trackCount")
            if (nonMp3Count > 0) {
                appendLine("Warning:   $nonMp3Count non-MP3 track(s) kept original container extension to avoid corruption.")
                appendLine("           Transcode non-MP3 tracks to .mp3 (44.1 kHz, 128-192 kbps) for best compatibility.")
            }
            appendLine()
            appendLine("WHY THIS IS A MANUAL BUNDLE:")
            appendLine("Android Scoped Storage prevents unrooted apps from writing directly to:")
            appendLine("  ${BussidV48Schema.BUSSID_PRIVATE_FILES_DIR}/")
            appendLine()
            appendLine("For unrooted devices, pick imported tracks from Music/BUSSID/<Playlist>/")
            appendLine("inside BUSSID's in-game music picker.")
            appendLine()
            appendLine("BUNDLE CONTENTS:")
            appendLine("  tracks.txt           - Exact BUSSID v4.8 tracks JSON (32-hex IDs)")
            appendLine("  playlists.txt        - Exact BUSSID v4.8 playlists JSON (ingamePlaylist + playLists)")
            appendLine("  ingame_playlist.m3u  - M3U reference playlist pointing to files/")
            appendLine("  stream.txt           - Empty stream reference placeholder")
            appendLine("  files/               - Normalized audio files")
            appendLine()
            appendLine("ALWAYS back up your existing BUSSID tracks.txt and playlists.txt before replacing.")
        }
    }

    private fun writeTextEntry(zos: ZipOutputStream, entryName: String, content: String): Long {
        val bytes = content.toByteArray(Charsets.UTF_8)
        zos.putNextEntry(ZipEntry(entryName))
        zos.write(bytes)
        zos.closeEntry()
        return bytes.size.toLong()
    }

    private fun deterministicHex32(seed: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        return buildString(32) {
            for (i in 0 until 16) {
                append(String.format(Locale.US, "%02x", digest[i].toInt() and 0xFF))
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private data class PreparedTrack(
        val id: String,
        val displayName: String,
        val bundleFileName: String,
        val targetUrl: String,
        val record: ImportedTrackRecord
    )

    companion object {
        private const val BUFFER_SIZE = 32 * 1024
    }
}
