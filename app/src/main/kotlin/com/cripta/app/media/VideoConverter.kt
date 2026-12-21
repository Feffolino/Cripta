package com.cripta.app.media

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import com.cripta.app.logException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Transcodes a plaintext video file to a standard MP4 (H.264 + AAC) using media3 Transformer.
 *
 * Container formats without a seek index (e.g. MPEG program/transport streams) play but can't be
 * seeked; re-wrapping them as MP4 gives a proper seek table and broad compatibility. Transformer
 * runs its decode -> encode -> mux pipeline internally, so we avoid hand-rolling MediaCodec/EGL.
 *
 * Works on plaintext temp files only (the caller decrypts in and encrypts out), which keeps the
 * Transformer setup simple and reliable. Must be invoked on the main thread (Transformer requires
 * a Looper); callers use Dispatchers.Main.
 */
@Singleton
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class VideoConverter @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    /**
     * Transcode [src] into [out] as MP4 (H.264/AAC). Suspends until done; throws on failure.
     * Call on the main thread.
     */
    suspend fun toMp4(src: File, out: File, videoBitrate: Int? = null, onProgress: (Int) -> Unit = {}): Unit =
        export(MediaItem.fromUri(Uri.fromFile(src)), out, videoBitrate = videoBitrate, onProgress = onProgress)

    /**
     * Re-encode [src] smaller: scaled so its shorter side is at most [shortSide] (when it is
     * bigger), at [videoBitrate], as H.265 when [hevc] (see [hevcEncoderAvailable]) else H.264.
     * Audio is re-encoded to AAC. Same threading rules as [toMp4].
     */
    suspend fun compress(
        src: File, out: File, videoBitrate: Int, shortSide: Int?, hevc: Boolean, onProgress: (Int) -> Unit = {},
    ) = compressItem(MediaItem.fromUri(Uri.fromFile(src)), out, videoBitrate, shortSide, hevc, removeAudio = false, onProgress)

    /**
     * Encode the whole of [src] as [compress] would, video only: a sample whose size and look stand
     * for what compressing a longer video gives on this device. [src] is a short piece cut from it
     * ([VideoQuality.cut]): media3's own clipping on a 60 fps HEVC video made the decoder hand over
     * the same 13 pictures again and again from the 20th frame on, now and then, on a MediaTek phone.
     */
    suspend fun compressSample(src: File, out: File, videoBitrate: Int, shortSide: Int?, hevc: Boolean) {
        compressItem(MediaItem.fromUri(Uri.fromFile(src)), out, videoBitrate, shortSide, hevc, removeAudio = true) {}
    }

    /** The time of the last video keyframe of [src] at or before [ms]; [ms] itself when unreadable. */
    suspend fun syncBefore(src: File, ms: Long): Long = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val extractor = android.media.MediaExtractor()
        try {
            extractor.setDataSource(src.absolutePath)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("video/") == true
            } ?: return@withContext ms
            extractor.selectTrack(track)
            extractor.seekTo(ms * 1000, android.media.MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val us = extractor.sampleTime
            if (us in 0..ms * 1000) us / 1000 else ms
        } catch (e: Exception) {
            logException(android.util.Log.WARN, "VideoConverter", "keyframe lookup failed", e)
            ms
        } finally {
            extractor.release()
        }
    }

    private suspend fun compressItem(
        item: MediaItem, out: File, videoBitrate: Int, shortSide: Int?, hevc: Boolean, removeAudio: Boolean,
        onProgress: (Int) -> Unit,
    ) {
        try {
            export(item, out, videoBitrate = videoBitrate, onProgress = onProgress,
                shortSide = shortSide, hevc = hevc, constantBitrate = true, removeAudio = removeAudio)
        } catch (e: ExportException) {
            // An encoder that refuses a constant bitrate still encodes in its variable mode, only less precisely.
            logException(android.util.Log.WARN, "VideoConverter", "constant bitrate refused, retrying variable", e)
            out.delete()
            export(item, out, videoBitrate = videoBitrate, onProgress = onProgress,
                shortSide = shortSide, hevc = hevc, constantBitrate = false, removeAudio = removeAudio)
        }
    }


    private suspend fun export(
        source: MediaItem,
        out: File,
        videoBitrate: Int?,
        onProgress: (Int) -> Unit,
        shortSide: Int? = null,
        hevc: Boolean = false,
        /**
         * Constant bitrate: the hardware encoder in its default variable mode overshoots a low target
         * a lot (a 720p request came out at twice the bitrate), which is not what a "make it smaller"
         * with a size estimate can accept.
         */
        constantBitrate: Boolean = false,
        removeAudio: Boolean = false,
    ): Unit = suspendCancellableCoroutine { cont ->
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        lateinit var transformer: Transformer
        val holder = androidx.media3.transformer.ProgressHolder()
        val poll = object : Runnable {
            override fun run() {
                if (!cont.isActive) return
                val state = runCatching { transformer.getProgress(holder) }.getOrNull()
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress)
                handler.postDelayed(this, 500)
            }
        }
        // Encoder: fall back to a supported configuration instead of failing (or producing garbage)
        // when the device encoder rejects the source resolution/profile; request a bitrate that fits
        // the resolution so the output isn't blocky.
        val encoderSettings = androidx.media3.transformer.VideoEncoderSettings.Builder()
            .apply {
                if (videoBitrate != null) setBitrate(videoBitrate)
                if (constantBitrate) setBitrateMode(android.media.MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
            }
            .build()
        val encoderFactory = androidx.media3.transformer.DefaultEncoderFactory.Builder(context)
            .setEnableFallback(true)
            .setRequestedVideoEncoderSettings(encoderSettings)
            .build()
        // Decoder at full speed: media3 leaves its operating rate unset, and a hardware decoder then
        // paces itself for playback, which held the whole export back (the encoder already runs at
        // its maximum rate by default).
        val decoderFactory = androidx.media3.transformer.DefaultDecoderFactory.Builder(context)
            .setShouldConfigureOperatingRate(true)
            .build()
        val assetLoaderFactory = androidx.media3.transformer.DefaultAssetLoaderFactory(
            context, decoderFactory, androidx.media3.common.util.Clock.DEFAULT, null)
        transformer = Transformer.Builder(context)
            .setAssetLoaderFactory(assetLoaderFactory)
            .setVideoMimeType(if (hevc) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(ExactSizeEncoderFactory(context, encoderFactory, videoBitrate, constantBitrate))
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    handler.removeCallbacks(poll)
                    if (cont.isActive) cont.resume(Unit)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    handler.removeCallbacks(poll)
                    if (cont.isActive) cont.resumeWithException(exportException)
                }
            })
            .build()

        val edited = EditedMediaItem.Builder(source)
            .setRemoveAudio(removeAudio)
            .apply {
                if (shortSide != null) setEffects(androidx.media3.transformer.Effects(
                    emptyList(), listOf(androidx.media3.effect.Presentation.createForShortSide(shortSide))))
            }
            .build()
        // The deprecated item constructor keeps the tracks of the source as they are (what
        // Transformer uses for single-asset exports); withAudioAndVideoFrom would add a silent
        // audio track to a video without sound.
        @Suppress("DEPRECATION")
        val sequence = androidx.media3.transformer.EditedMediaItemSequence.Builder(edited).build()
        // HDR (10-bit HLG/PQ) sources: tone-map to SDR. Without this, H.264 SDR output from an HDR
        // phone clip comes out with washed/green/garbled frames.
        val composition = Composition.Builder(sequence)
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .build()

        cont.invokeOnCancellation { handler.removeCallbacks(poll); runCatching { transformer.cancel() } }
        transformer.start(composition, out.absolutePath)
        handler.post(poll)
    }

}
