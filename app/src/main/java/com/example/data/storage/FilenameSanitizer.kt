package com.example.data.storage

import java.text.Normalizer
import java.util.Locale

/**
 * Sanitizes playlist folder names and audio filenames for safe Scoped Storage / FAT32 / BUSSID
 * compatibility. Removes emojis, diacritics, path traversal tokens, and invalid characters.
 */
object FilenameSanitizer {

    private const val MAX_PLAYLIST_LENGTH = 48
    private const val MAX_FILENAME_BASE_LENGTH = 96
    private const val DEFAULT_PLAYLIST = "BUSSID_Playlist"
    private const val DEFAULT_TRACK_BASE = "track"

    val SUPPORTED_EXTENSIONS = setOf("mp3", "m4a")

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
            .replace(Regex("""[\\/:*?"<>|]+"""), " ")
            .replace(Regex("""[^A-Za-z0-9 _-]+"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '.', '_', '-')
            .take(MAX_PLAYLIST_LENGTH)
            .trim(' ', '.', '_', '-')

        if (cleaned.isBlank() || cleaned.uppercase(Locale.US) in WINDOWS_RESERVED) {
            return DEFAULT_PLAYLIST
        }
        return cleaned
    }

    /**
     * Produces a safe filename while preserving the `.mp3` or `.m4a` extension.
     * When [asciiFriendly] is true, strips emojis, accents, and special punctuation.
     * Always strips directory segments to prevent Zip-Slip / path traversal.
     */
    fun sanitizeAudioFileName(
        rawName: String,
        asciiFriendly: Boolean,
        fallbackIndex: Int = 1,
        defaultExtension: String = "mp3"
    ): String {
        val baseOnly = rawName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()

        val lastDot = baseOnly.lastIndexOf('.')
        val rawBase = if (lastDot > 0) baseOnly.substring(0, lastDot) else baseOnly
        val rawExt = if (lastDot > 0) baseOnly.substring(lastDot + 1).lowercase(Locale.US) else defaultExtension
        val ext = if (rawExt in SUPPORTED_EXTENSIONS) rawExt else defaultExtension

        val sanitizedBase = if (asciiFriendly) {
            stripDiacriticsAndNonAscii(rawBase)
                .replace(Regex("""[\\/:*?"<>|]+"""), " ")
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
     * [existingNamesLowercase], ensuring unique display names per playlist.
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
     * Normalizes Unicode accented characters to ASCII base characters and removes emojis/symbols.
     */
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

    /**
     * Infers the lowercase file extension without dot, or empty string if absent.
     */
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
     * Returns true if the filename or MIME type represents a supported BUSSID audio format.
     */
    fun isSupportedAudio(fileName: String, mimeType: String?): Boolean {
        val ext = extensionOf(fileName)
        if (ext in SUPPORTED_EXTENSIONS) return true
        return mimeType?.lowercase(Locale.US) in setOf(
            "audio/mpeg",
            "audio/mp3",
            "audio/mp4",
            "audio/x-m4a",
            "audio/m4a",
            "audio/aac"
        )
    }

    /**
     * Returns canonical MIME type for MediaStore insertion.
     */
    fun canonicalMimeType(fileName: String, sourceMimeType: String?): String {
        return when (extensionOf(fileName)) {
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            else -> when (sourceMimeType?.lowercase(Locale.US)) {
                "audio/mp4", "audio/x-m4a", "audio/m4a", "audio/aac" -> "audio/mp4"
                else -> "audio/mpeg"
            }
        }
    }
}
