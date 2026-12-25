package com.example.data.storage

import com.example.data.model.FormatSupportTier
import java.text.Normalizer
import java.util.Locale

/**
 * Deterministic sanitizer & BUSSID v4.8 format classifier.
 *
 * Verified in BUSSID 4.8: `.mp3`, `.ogg`, `.wav`, `.aif`, `.aiff`
 * Unverified in BUSSID 4.8 (transcode to `.mp3` 44.1 kHz, 128–192 kbps recommended/required): `.m4a`, `.aac`, `.flac`
 */
object FilenameSanitizer {

    private const val MAX_PLAYLIST_LENGTH = 48
    private const val MAX_FILENAME_BASE_LENGTH = 96
    private const val DEFAULT_PLAYLIST = "BUSSID_Playlist"
    private const val DEFAULT_TRACK_BASE = "track"

    val VERIFIED_EXTENSIONS = setOf("mp3", "ogg", "wav", "aif", "aiff")
    val UNVERIFIED_EXTENSIONS = setOf("m4a", "aac", "flac")
    val ALL_RECOGNIZED_AUDIO_EXTENSIONS = VERIFIED_EXTENSIONS + UNVERIFIED_EXTENSIONS

    /** Forbidden private BUSSID paths that must never be written to by this app. */
    val FORBIDDEN_BUSSID_TARGETS = setOf(
        "BUSSID/Musics",
        "tracks.txt",
        "playlists.txt",
        "ingame_playlist.m3u",
        "stream.txt"
    )

    private val WINDOWS_RESERVED = setOf(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    )

    /**
     * Converts any user-entered playlist name into a clean ASCII folder segment under
     * `Music/BUSSID/<PlaylistName>/`. Guarantees no path separators or traversal sequences.
     */
    fun sanitizePlaylistName(raw: String): String {
        val normalized = stripDiacriticsAndNonAscii(raw)
        val cleaned = normalized
            .replace(Regex("""[\\/:*?"<>|\u0000-\u001F\u007F]+"""), " ")
            .replace(Regex("""[^A-Za-z0-9 _-]+"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '.', '_', '-')
            .take(MAX_PLAYLIST_LENGTH)
            .trim(' ', '.', '_', '-')

        if (cleaned.isBlank() ||
            cleaned.uppercase(Locale.US) in WINDOWS_RESERVED ||
            cleaned.equals("Musics", ignoreCase = true)
        ) {
            return DEFAULT_PLAYLIST
        }
        return cleaned
    }

    /**
     * Deterministically sanitizes an audio filename while preserving its extension.
     * Always removes control chars, emojis (when ASCII mode on), traversal tokens, and invalid
     * path symbols, and keeps the basename length safe.
     */
    fun sanitizeAudioFileName(
        rawName: String,
        asciiFriendly: Boolean,
        fallbackIndex: Int = 1,
        defaultExtension: String = "mp3",
        overrideExtension: String? = null
    ): String {
        val baseOnly = rawName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()

        val lastDot = baseOnly.lastIndexOf('.')
        val rawBase = if (lastDot > 0) baseOnly.substring(0, lastDot) else baseOnly
        val rawExt = if (lastDot > 0) baseOnly.substring(lastDot + 1).lowercase(Locale.US) else defaultExtension
        val ext = overrideExtension?.lowercase(Locale.US)?.takeIf { it in ALL_RECOGNIZED_AUDIO_EXTENSIONS }
            ?: if (rawExt in ALL_RECOGNIZED_AUDIO_EXTENSIONS) rawExt else defaultExtension

        val sanitizedBase = if (asciiFriendly) {
            stripDiacriticsAndNonAscii(rawBase)
                .replace(Regex("""[\\/:*?"<>|\u0000-\u001F\u007F]+"""), " ")
                .replace(Regex("""[^A-Za-z0-9 _().,-]+"""), "")
                .replace(Regex("""\s+"""), "_")
                .replace(Regex("""_+"""), "_")
                .trim(' ', '.', '_', '-')
        } else {
            rawBase
                .replace(Regex("""[\u0000-\u001F\u007F]"""), "")
                .replace(Regex("""[\\/:*?"<>|]+"""), "_")
                .replace(Regex("""\s+"""), " ")
                .trim(' ', '.')
        }

        val capped = sanitizedBase.take(MAX_FILENAME_BASE_LENGTH).trim(' ', '.', '_', '-')
        val safeBase = if (capped.isBlank() || capped.uppercase(Locale.US) in WINDOWS_RESERVED) {
            "${DEFAULT_TRACK_BASE}_${fallbackIndex.toString().padStart(3, '0')}"
        } else {
            capped
        }
        return "$safeBase.$ext"
    }

    /**
     * Appends a numeric suffix (`_2`, `_3`, ...) if [candidate] already exists inside
     * [existingNamesLowercase], preventing BUSSID `err_file_exists` collisions.
     */
    fun makeUniqueFileName(candidate: String, existingNamesLowercase: MutableSet<String>): String {
        val lower = candidate.lowercase(Locale.US)
        if (existingNamesLowercase.add(lower)) {
            return candidate
        }
        val dot = candidate.lastIndexOf('.')
        val base = if (dot > 0) candidate.substring(0, dot) else candidate
        val ext = if (dot > 0) candidate.substring(dot) else ""
        var counter = 2
        while (counter < 10_000) {
            val attempt = "${base}_$counter$ext"
            if (existingNamesLowercase.add(attempt.lowercase(Locale.US))) {
                return attempt
            }
            counter++
        }
        val fallback = "${base}_${System.currentTimeMillis()}$ext"
        existingNamesLowercase.add(fallback.lowercase(Locale.US))
        return fallback
    }

    /**
     * Classifies an audio candidate against BUSSID v4.8 verified format compatibility.
     */
    fun classifyFormat(fileName: String, mimeType: String?): FormatSupportTier {
        val ext = extensionOf(fileName)
        if (ext in VERIFIED_EXTENSIONS) return FormatSupportTier.VERIFIED_BUSSID_48
        if (ext in UNVERIFIED_EXTENSIONS) return FormatSupportTier.UNVERIFIED_REQUIRES_TRANSCODE

        return when (mimeType?.lowercase(Locale.US)) {
            "audio/mpeg", "audio/mp3",
            "audio/ogg", "application/ogg",
            "audio/wav", "audio/x-wav", "audio/wave",
            "audio/aiff", "audio/x-aiff" -> FormatSupportTier.VERIFIED_BUSSID_48

            "audio/mp4", "audio/x-m4a", "audio/m4a",
            "audio/aac", "audio/aacp",
            "audio/flac", "audio/x-flac" -> FormatSupportTier.UNVERIFIED_REQUIRES_TRANSCODE

            else -> FormatSupportTier.UNSUPPORTED
        }
    }

    /**
     * True for any recognized audio format (both verified and unverified) so SAF scanners can
     * detect and transparently warn users about `.m4a`/`.aac`/`.flac` files instead of hiding them.
     */
    fun isRecognizedAudio(fileName: String, mimeType: String?): Boolean {
        return classifyFormat(fileName, mimeType) != FormatSupportTier.UNSUPPORTED
    }

    /**
     * True strictly for BUSSID 4.8 verified pass-through formats (`.mp3`, `.ogg`, `.wav`, `.aif`, `.aiff`).
     */
    fun isVerifiedBussidFormat(fileName: String, mimeType: String?): Boolean {
        return classifyFormat(fileName, mimeType) == FormatSupportTier.VERIFIED_BUSSID_48
    }

    fun extensionOf(fileName: String): String {
        val base = fileName.substringAfterLast('/').substringAfterLast('\\')
        val dot = base.lastIndexOf('.')
        return if (dot >= 0 && dot < base.lastIndex) {
            base.substring(dot + 1).lowercase(Locale.US)
        } else {
            ""
        }
    }

    /**
     * Returns canonical extension derived from filename or MIME type.
     */
    fun canonicalExtension(fileName: String, sourceMimeType: String?): String {
        val ext = extensionOf(fileName)
        if (ext in ALL_RECOGNIZED_AUDIO_EXTENSIONS) return ext
        return when (sourceMimeType?.lowercase(Locale.US)) {
            "audio/ogg", "application/ogg" -> "ogg"
            "audio/wav", "audio/x-wav", "audio/wave" -> "wav"
            "audio/aiff", "audio/x-aiff" -> "aiff"
            "audio/mp4", "audio/x-m4a", "audio/m4a" -> "m4a"
            "audio/aac", "audio/aacp" -> "aac"
            "audio/flac", "audio/x-flac" -> "flac"
            else -> "mp3"
        }
    }

    /**
     * Returns canonical MIME type for MediaStore insertion.
     */
    fun canonicalMimeType(fileName: String, sourceMimeType: String?): String {
        return when (canonicalExtension(fileName, sourceMimeType)) {
            "ogg" -> "audio/ogg"
            "wav" -> "audio/wav"
            "aif", "aiff" -> "audio/aiff"
            "m4a" -> "audio/mp4"
            "aac" -> "audio/aac"
            "flac" -> "audio/flac"
            else -> "audio/mpeg"
        }
    }

    /**
     * Guards against ever writing to BUSSID's private folders or database files.
     */
    fun assertSafeRelativeMusicPath(relativePath: String) {
        val normalized = relativePath.trim('/')
        require(normalized.startsWith("Music/BUSSID/")) {
            "Refusing to write outside Music/BUSSID/: $relativePath"
        }
        require(FORBIDDEN_BUSSID_TARGETS.none { normalized.contains(it, ignoreCase = true) }) {
            "Forbidden private BUSSID path blocked: $relativePath"
        }
    }

    private fun stripDiacriticsAndNonAscii(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        return buildString(decomposed.length) {
            for (ch in decomposed) {
                val type = Character.getType(ch)
                if (type != Character.NON_SPACING_MARK.toInt() && ch.code in 0x20..0x7E) {
                    append(ch)
                }
            }
        }
    }
}
