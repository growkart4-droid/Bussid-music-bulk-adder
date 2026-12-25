package com.example.data.model

import com.squareup.moshi.JsonClass

/**
 * Exact BUSSID v4.8 internal playlist & track JSON schemas used strictly for
 * user-initiated Backup / ADB / Root ZIP bundle exports.
 *
 * Unrooted Android apps cannot write directly to `/data/user/0/com.maleo.bussimulatorid/files/`
 * due to Android Scoped Storage & app sandboxing.
 */
object BussidV48Schema {
    const val BUSSID_PACKAGE = "com.maleo.bussimulatorid"
    const val BUSSID_PRIVATE_FILES_DIR = "/data/user/0/$BUSSID_PACKAGE/files"
    const val TRACKS_FILE_NAME = "tracks.txt"
    const val PLAYLISTS_FILE_NAME = "playlists.txt"
    const val M3U_FILE_NAME = "ingame_playlist.m3u"
    const val STREAM_FILE_NAME = "stream.txt"
    const val README_FILE_NAME = "README_ADB_ROOT.txt"
    const val BUNDLE_FILES_FOLDER = "files"

    val HEX_32_REGEX = Regex("^[0-9a-f]{32}$")
}

/**
 * Root object for BUSSID v4.8 `tracks.txt`:
 * `{"tracks":[{"id":"<32-hex>","info":{"name":"...","url":"/data/user/0/com.maleo.bussimulatorid/files/<file>.mp3"}}]}`
 */
@JsonClass(generateAdapter = true)
data class BussidTracksFile(
    val tracks: List<BussidTrackEntry>
)

@JsonClass(generateAdapter = true)
data class BussidTrackEntry(
    val id: String,
    val info: BussidTrackInfo
)

@JsonClass(generateAdapter = true)
data class BussidTrackInfo(
    val name: String,
    val url: String
)

/**
 * Root object for BUSSID v4.8 `playlists.txt`:
 * `{"ingamePlaylist":"<id>","playLists":[{"id":"<id>","info":{"name":"...","desc":"","ids":["<track-id>"]}}]}`
 */
@JsonClass(generateAdapter = true)
data class BussidPlaylistsFile(
    val ingamePlaylist: String,
    val playLists: List<BussidPlaylistEntry>
)

@JsonClass(generateAdapter = true)
data class BussidPlaylistEntry(
    val id: String,
    val info: BussidPlaylistInfo
)

@JsonClass(generateAdapter = true)
data class BussidPlaylistInfo(
    val name: String,
    val desc: String = "",
    val ids: List<String>
)

/**
 * Result report returned after generating and validating a BUSSID v4.8 export bundle ZIP.
 */
data class BundleExportResult(
    val fileName: String,
    val playlistCount: Int,
    val trackCount: Int,
    val audioFilesBundled: Int,
    val missingAudioCount: Int,
    val nonMp3WarningCount: Int,
    val totalBytes: Long,
    val integrityVerified: Boolean,
    val integrityErrors: List<String>
)
