package com.example.data.pipeline

import java.io.InputStream
import java.io.OutputStream

/**
 * Input metadata passed to an [AudioProcessor] stage before writing to MediaStore.
 */
data class AudioProcessingRequest(
    val sourceDisplayName: String,
    val sourceMimeType: String?,
    val expectedSizeBytes: Long
)

/**
 * Result of validating an input stream before creating a destination MediaStore record.
 */
sealed class AudioValidationResult {
    data class Valid(
        val resolvedMimeType: String,
        val resolvedExtension: String
    ) : AudioValidationResult()

    data class Invalid(val reason: String) : AudioValidationResult()
}

/**
 * Result produced by [AudioProcessor.process] after transforming/copying audio bytes.
 */
sealed class AudioProcessingResult {
    data class Success(
        val bytesWritten: Long,
        val sha256Hex: String,
        val mimeType: String
    ) : AudioProcessingResult()

    data class Failure(
        val reason: String,
        val cause: Throwable? = null
    ) : AudioProcessingResult()
}

/**
 * Pluggable audio processing pipeline interface.
 *
 * The MVP ships with [PassThroughAudioProcessor] for fast, lossless validated copying of
 * `.mp3` and `.m4a` tracks. Later, you can drop in a `Media3TransformerAudioProcessor`
 * (e.g., loudness normalization / bitrate capping) or an FFmpeg-backed implementation
 * without changing `StorageRepository` or `BulkImportService`.
 */
interface AudioProcessor {
    /** Human-readable processor name displayed in diagnostics and UI notes. */
    val processorName: String

    /**
     * Checks extension, MIME type, and non-zero size before allocating a MediaStore row.
     */
    fun validateMetadata(request: AudioProcessingRequest): AudioValidationResult

    /**
     * Streams audio bytes from [input] into [output] while computing SHA-256 and validating
     * the container magic header bytes. Implementations must NOT close [input] or [output].
     */
    suspend fun process(
        request: AudioProcessingRequest,
        input: InputStream,
        output: OutputStream,
        onProgressBytes: (Long) -> Unit = {}
    ): AudioProcessingResult
}
