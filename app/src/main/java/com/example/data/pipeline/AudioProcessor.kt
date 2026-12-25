package com.example.data.pipeline

import com.example.data.model.FormatSupportTier
import java.io.InputStream
import java.io.OutputStream

/**
 * Target MP3 baseline recommended for BUSSID v4.8 compatibility when transcoding unverified formats.
 */
data class Mp3TranscodeProfile(
    val targetMimeType: String = "audio/mpeg",
    val targetExtension: String = "mp3",
    val sampleRateHz: Int = 44_100,
    val minBitrateKbps: Int = 128,
    val maxBitrateKbps: Int = 192
)

/**
 * Input metadata passed to an [AudioProcessor] stage before writing to MediaStore.
 */
data class AudioProcessingRequest(
    val sourceDisplayName: String,
    val sourceMimeType: String?,
    val expectedSizeBytes: Long
)

/**
 * Result of validating an input stream against BUSSID v4.8 verified format rules.
 */
sealed class AudioValidationResult {
    data class ValidPassThrough(
        val resolvedMimeType: String,
        val resolvedExtension: String
    ) : AudioValidationResult()

    data class NeedsTranscode(
        val sourceExtension: String,
        val sourceMimeType: String,
        val targetProfile: Mp3TranscodeProfile = Mp3TranscodeProfile()
    ) : AudioValidationResult()

    data class Invalid(val reason: String) : AudioValidationResult()
}

/**
 * Result produced by [AudioProcessor.process] or [AudioTranscodeHook.transcodeToMp3].
 */
sealed class AudioProcessingResult {
    data class Success(
        val bytesWritten: Long,
        val sha256Hex: String,
        val mimeType: String,
        val outputExtension: String,
        val wasConverted: Boolean = false
    ) : AudioProcessingResult()

    /**
     * Returned when an unverified format (`.m4a`, `.aac`, `.flac`) is encountered and no active
     * transcoder engine (Media3 Transformer / FFmpeg) is registered yet.
     */
    data class TranscodeRequired(
        val sourceExtension: String,
        val reason: String
    ) : AudioProcessingResult()

    data class Failure(
        val reason: String,
        val cause: Throwable? = null
    ) : AudioProcessingResult()
}

/**
 * Clean transcode hook for unverified BUSSID 4.8 formats (`.m4a`, `.aac`, `.flac`).
 *
 * Plug in a Media3 Transformer or FFmpeg implementation converting to [Mp3TranscodeProfile]
 * (44.1 kHz, 128–192 kbps MP3) without modifying `StorageRepository` or `BulkImportService`.
 */
interface AudioTranscodeHook {
    val isAvailable: Boolean
    val engineName: String

    suspend fun transcodeToMp3(
        request: AudioProcessingRequest,
        profile: Mp3TranscodeProfile,
        input: InputStream,
        output: OutputStream,
        onProgressBytes: (Long) -> Unit = {}
    ): AudioProcessingResult
}

/**
 * Default transcode hook signaling that unverified formats are intentionally blocked from
 * unsafe pass-through copying until a real MP3 transcoder is plugged in.
 */
class UnconfiguredMp3TranscodeHook : AudioTranscodeHook {
    override val isAvailable: Boolean = false
    override val engineName: String = "TranscodeHook (Unconfigured)"

    override suspend fun transcodeToMp3(
        request: AudioProcessingRequest,
        profile: Mp3TranscodeProfile,
        input: InputStream,
        output: OutputStream,
        onProgressBytes: (Long) -> Unit
    ): AudioProcessingResult {
        val ext = request.sourceDisplayName.substringAfterLast('.', "audio").uppercase()
        return AudioProcessingResult.TranscodeRequired(
            sourceExtension = ext,
            reason = "$ext is unverified in BUSSID 4.8 — transcode to .mp3 (${profile.sampleRateHz / 1000.0} kHz, ${profile.minBitrateKbps}–${profile.maxBitrateKbps} kbps) before import."
        )
    }
}

/**
 * Pluggable audio processing pipeline interface.
 *
 * Verified BUSSID 4.8 formats (`.mp3`, `.ogg`, `.wav`, `.aif`, `.aiff`) pass straight through
 * [PassThroughAudioProcessor]. Unverified formats (`.m4a`, `.aac`, `.flac`) are routed to
 * [transcodeHook] rather than pass-through copied.
 */
interface AudioProcessor {
    val processorName: String
    val transcodeHook: AudioTranscodeHook
    val supportTierForDisplay: FormatSupportTier
        get() = FormatSupportTier.VERIFIED_BUSSID_48

    fun validateMetadata(request: AudioProcessingRequest): AudioValidationResult

    suspend fun process(
        request: AudioProcessingRequest,
        input: InputStream,
        output: OutputStream,
        onProgressBytes: (Long) -> Unit = {}
    ): AudioProcessingResult
}
