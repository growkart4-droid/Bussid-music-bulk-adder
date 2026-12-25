package com.example.data.pipeline

import com.example.data.storage.FilenameSanitizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/**
 * Default MVP [AudioProcessor] implementation that performs lossless pass-through copying
 * for `.mp3` and `.m4a` files with:
 * - Metadata validation (supported extension/MIME type, non-zero known size)
 * - Container header sniffing (ID3 / MPEG frame sync for MP3, `ftyp` box for M4A)
 * - Streaming SHA-256 digest calculation in a single pass with zero full-file RAM buffering
 */
class PassThroughAudioProcessor(
    private val bufferSizeBytes: Int = DEFAULT_BUFFER_SIZE
) : AudioProcessor {

    override val processorName: String = "PassThroughAudioProcessor"

    override fun validateMetadata(request: AudioProcessingRequest): AudioValidationResult {
        if (request.sourceDisplayName.isBlank()) {
            return AudioValidationResult.Invalid("Empty track filename")
        }
        // Size may be -1 when unknown (e.g. streamed ZIP entry); reject explicit 0-byte files.
        if (request.expectedSizeBytes == 0L) {
            return AudioValidationResult.Invalid("Zero-byte audio file")
        }
        if (!FilenameSanitizer.isSupportedAudio(request.sourceDisplayName, request.sourceMimeType)) {
            return AudioValidationResult.Invalid(
                "Unsupported format for '${request.sourceDisplayName}' (only MP3 and M4A allowed)"
            )
        }
        val mime = FilenameSanitizer.canonicalMimeType(
            request.sourceDisplayName,
            request.sourceMimeType
        )
        val ext = if (mime == "audio/mp4") "m4a" else "mp3"
        return AudioValidationResult.Valid(resolvedMimeType = mime, resolvedExtension = ext)
    }

    override suspend fun process(
        request: AudioProcessingRequest,
        input: InputStream,
        output: OutputStream,
        onProgressBytes: (Long) -> Unit
    ): AudioProcessingResult = withContext(Dispatchers.IO) {
        val validation = validateMetadata(request)
        if (validation is AudioValidationResult.Invalid) {
            return@withContext AudioProcessingResult.Failure(validation.reason)
        }
        val valid = validation as AudioValidationResult.Valid

        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(bufferSizeBytes)
            var totalBytes = 0L
            var headerChecked = false
            val headerSample = ByteArray(HEADER_SAMPLE_BYTES)
            var headerFilled = 0

            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read <= 0) break

                if (!headerChecked) {
                    val toCopy = minOf(read, HEADER_SAMPLE_BYTES - headerFilled)
                    System.arraycopy(buffer, 0, headerSample, headerFilled, toCopy)
                    headerFilled += toCopy
                    if (headerFilled >= MIN_HEADER_BYTES) {
                        headerChecked = true
                        if (!looksLikeValidAudioHeader(headerSample, headerFilled, valid.resolvedExtension)) {
                            return@withContext AudioProcessingResult.Failure(
                                "File header does not match valid ${valid.resolvedExtension.uppercase()} audio"
                            )
                        }
                    }
                }

                digest.update(buffer, 0, read)
                output.write(buffer, 0, read)
                totalBytes += read
                onProgressBytes(totalBytes)
            }

            if (totalBytes <= 0L) {
                return@withContext AudioProcessingResult.Failure("Stream produced zero bytes")
            }

            if (!headerChecked && !looksLikeValidAudioHeader(headerSample, headerFilled, valid.resolvedExtension)) {
                return@withContext AudioProcessingResult.Failure(
                    "Truncated or invalid ${valid.resolvedExtension.uppercase()} file header"
                )
            }

            output.flush()
            val sha256Hex = digest.digest().toHexString()
            AudioProcessingResult.Success(
                bytesWritten = totalBytes,
                sha256Hex = sha256Hex,
                mimeType = valid.resolvedMimeType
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

    /**
     * Lightweight magic-byte inspection so renamed text/HTML/image files aren't copied into BUSSID.
     */
    private fun looksLikeValidAudioHeader(header: ByteArray, length: Int, ext: String): Boolean {
        if (length < MIN_HEADER_BYTES) return false
        return when (ext) {
            "mp3" -> isMp3Header(header, length)
            "m4a" -> isMp4M4aHeader(header, length)
            else -> false
        }
    }

    private fun isMp3Header(header: ByteArray, length: Int): Boolean {
        // ID3v2 tag header ("ID3")
        if (length >= 3 &&
            header[0] == 'I'.code.toByte() &&
            header[1] == 'D'.code.toByte() &&
            header[2] == '3'.code.toByte()
        ) {
            return true
        }
        // Raw MPEG audio frame sync (11 set bits: 0xFF followed by 0xE0..0xFF)
        val b0 = header[0].toInt() and 0xFF
        val b1 = header[1].toInt() and 0xFF
        return b0 == 0xFF && (b1 and 0xE0) == 0xE0
    }

    private fun isMp4M4aHeader(header: ByteArray, length: Int): Boolean {
        // ISO BMFF / MP4 / M4A container has 'ftyp' at bytes 4..7
        return length >= 8 &&
            header[4] == 'f'.code.toByte() &&
            header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() &&
            header[7] == 'p'.code.toByte()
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
        private const val DEFAULT_BUFFER_SIZE = 64 * 1024 // 64 KB streaming buffer
        private const val HEADER_SAMPLE_BYTES = 16
        private const val MIN_HEADER_BYTES = 8
    }
}
