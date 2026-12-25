package com.example.data.pipeline

import com.example.data.model.FormatSupportTier
import com.example.data.storage.FilenameSanitizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/**
 * Default BUSSID v4.8 [AudioProcessor]:
 * - Verified formats (`.mp3`, `.ogg`, `.wav`, `.aif`, `.aiff`): validated lossless pass-through copy
 *   with magic-header checks and streaming SHA-256 computation.
 * - Unverified formats (`.m4a`, `.aac`, `.flac`): routed to [transcodeHook] to convert to
 *   MP3 (44.1 kHz, 128–192 kbps) instead of unsafe pass-through copying.
 */
class PassThroughAudioProcessor(
    override val transcodeHook: AudioTranscodeHook = UnconfiguredMp3TranscodeHook(),
    private val bufferSizeBytes: Int = DEFAULT_BUFFER_SIZE
) : AudioProcessor {

    override val processorName: String = if (transcodeHook.isAvailable) {
        "PassThrough + ${transcodeHook.engineName}"
    } else {
        "PassThrough (BUSSID 4.8 Verified) + MP3 Transcode Hook"
    }

    override fun validateMetadata(request: AudioProcessingRequest): AudioValidationResult {
        if (request.sourceDisplayName.isBlank()) {
            return AudioValidationResult.Invalid("Empty track filename")
        }
        if (request.expectedSizeBytes == 0L) {
            return AudioValidationResult.Invalid("Zero-byte audio file")
        }
        val tier = FilenameSanitizer.classifyFormat(request.sourceDisplayName, request.sourceMimeType)
        val ext = FilenameSanitizer.canonicalExtension(request.sourceDisplayName, request.sourceMimeType)
        val mime = FilenameSanitizer.canonicalMimeType(request.sourceDisplayName, request.sourceMimeType)

        return when (tier) {
            FormatSupportTier.VERIFIED_BUSSID_48 ->
                AudioValidationResult.ValidPassThrough(
                    resolvedMimeType = mime,
                    resolvedExtension = ext
                )

            FormatSupportTier.UNVERIFIED_REQUIRES_TRANSCODE ->
                AudioValidationResult.NeedsTranscode(
                    sourceExtension = ext,
                    sourceMimeType = mime,
                    targetProfile = Mp3TranscodeProfile()
                )

            FormatSupportTier.UNSUPPORTED ->
                AudioValidationResult.Invalid(
                    "Unsupported format for '${request.sourceDisplayName}' (verified: MP3, OGG, WAV, AIF, AIFF)"
                )
        }
    }

    override suspend fun process(
        request: AudioProcessingRequest,
        input: InputStream,
        output: OutputStream,
        onProgressBytes: (Long) -> Unit
    ): AudioProcessingResult = withContext(Dispatchers.IO) {
        when (val validation = validateMetadata(request)) {
            is AudioValidationResult.Invalid ->
                AudioProcessingResult.Failure(validation.reason)

            is AudioValidationResult.NeedsTranscode ->
                transcodeHook.transcodeToMp3(
                    request = request,
                    profile = validation.targetProfile,
                    input = input,
                    output = output,
                    onProgressBytes = onProgressBytes
                )

            is AudioValidationResult.ValidPassThrough ->
                copyVerifiedAudio(request, validation, input, output, onProgressBytes)
        }
    }

    private suspend fun copyVerifiedAudio(
        request: AudioProcessingRequest,
        valid: AudioValidationResult.ValidPassThrough,
        input: InputStream,
        output: OutputStream,
        onProgressBytes: (Long) -> Unit
    ): AudioProcessingResult {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(bufferSizeBytes)
            var totalBytes = 0L
            var headerValidated = false
            var firstChunkBytes = ByteArray(0)

            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read <= 0) break

                if (!headerValidated) {
                    firstChunkBytes = if (firstChunkBytes.isEmpty() && read >= MIN_HEADER_BYTES) {
                        buffer.copyOfRange(0, read)
                    } else {
                        val combined = ByteArray(minOf(firstChunkBytes.size + read, bufferSizeBytes))
                        System.arraycopy(firstChunkBytes, 0, combined, 0, firstChunkBytes.size)
                        val remaining = combined.size - firstChunkBytes.size
                        if (remaining > 0) {
                            System.arraycopy(buffer, 0, combined, firstChunkBytes.size, minOf(read, remaining))
                        }
                        combined
                    }

                    if (firstChunkBytes.size >= MIN_HEADER_BYTES) {
                        if (looksLikeNonAudioImposter(firstChunkBytes)) {
                            return AudioProcessingResult.Failure(
                                "File '${request.sourceDisplayName}' is not valid audio (detected HTML/XML/image/archive content)"
                            )
                        }
                        if (looksLikeVerifiedHeader(firstChunkBytes, firstChunkBytes.size, valid.resolvedExtension)) {
                            headerValidated = true
                        }
                    }
                }

                digest.update(buffer, 0, read)
                output.write(buffer, 0, read)
                totalBytes += read
                onProgressBytes(totalBytes)
            }

            if (totalBytes <= 0L) {
                return AudioProcessingResult.Failure("Stream produced zero bytes")
            }
            if (!headerValidated && looksLikeNonAudioImposter(firstChunkBytes)) {
                return AudioProcessingResult.Failure(
                    "File '${request.sourceDisplayName}' is not valid ${valid.resolvedExtension.uppercase()} audio"
                )
            }
            if (!headerValidated && firstChunkBytes.size < MIN_HEADER_BYTES) {
                return AudioProcessingResult.Failure(
                    "Truncated or empty ${valid.resolvedExtension.uppercase()} file"
                )
            }

            output.flush()
            AudioProcessingResult.Success(
                bytesWritten = totalBytes,
                sha256Hex = digest.digest().toHexString(),
                mimeType = valid.resolvedMimeType,
                outputExtension = valid.resolvedExtension,
                wasConverted = false
            )
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AudioProcessingResult.Failure(
                reason = t.message ?: "Failed while processing '${request.sourceDisplayName}'",
                cause = t
            )
        }
    }

    private fun looksLikeNonAudioImposter(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return true // PNG
        if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) return true               // JPEG
        if (b0 == 0x25 && b1 == 0x50 && b2 == 0x44 && b3 == 0x46) return true // PDF
        if (b0 == 0x50 && b1 == 0x4B && b2 == 0x03 && b3 == 0x04) return true // ZIP

        val lower = String(bytes, 0, minOf(bytes.size, 32), Charsets.ISO_8859_1)
            .trimStart()
            .lowercase()
        return lower.startsWith("<!doctype") || lower.startsWith("<html") || lower.startsWith("<?xml")
    }

    private fun looksLikeVerifiedHeader(header: ByteArray, length: Int, ext: String): Boolean {
        if (length < MIN_HEADER_BYTES) return false
        return when (ext) {
            "mp3" -> isMp3Header(header, length)
            "ogg" -> matchesAscii(header, 0, "OggS")
            "wav" -> matchesAscii(header, 0, "RIFF") && matchesAscii(header, 8, "WAVE")
            "aif", "aiff" -> matchesAscii(header, 0, "FORM") &&
                (matchesAscii(header, 8, "AIFF") || matchesAscii(header, 8, "AIFC"))
            else -> false
        }
    }

    private fun matchesAscii(bytes: ByteArray, offset: Int, token: String): Boolean {
        if (bytes.size < offset + token.length) return false
        for (i in token.indices) {
            if (bytes[offset + i] != token[i].code.toByte()) return false
        }
        return true
    }

    private fun isMp3Header(header: ByteArray, length: Int): Boolean {
        if (matchesAscii(header, 0, "ID3") ||
            matchesAscii(header, 0, "RIFF") ||
            matchesAscii(header, 0, "APET")
        ) return true

        var i = 0
        while (i < length - 3) {
            val b0 = header[i].toInt() and 0xFF
            val b1 = header[i + 1].toInt() and 0xFF
            val b2 = header[i + 2].toInt() and 0xFF
            if (b0 == 0xFF && (b1 and 0xE0) == 0xE0) {
                val versionBits = (b1 ushr 3) and 0x03
                val layerBits = (b1 ushr 1) and 0x03
                val bitrateIdx = (b2 ushr 4) and 0x0F
                val sampleRateIdx = (b2 ushr 2) and 0x03
                if (versionBits != 1 && layerBits != 0 && bitrateIdx != 0x0F && sampleRateIdx != 3) {
                    return true
                }
            }
            if (header[i] == 'I'.code.toByte() &&
                header[i + 1] == 'D'.code.toByte() &&
                header[i + 2] == '3'.code.toByte()
            ) return true
            i++
        }
        return false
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
        private const val DEFAULT_BUFFER_SIZE = 64 * 1024
        private const val MIN_HEADER_BYTES = 8
    }
}
