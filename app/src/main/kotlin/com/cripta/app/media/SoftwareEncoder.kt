package com.cripta.app.media

import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * H.264 compression on the processor (x264, in the FFmpeg the app already carries), for when the
 * device's hardware encoder turns out broken: a MediaTek HEVC encoder now and then garbled a 60 fps
 * video, and every library built on MediaCodec reaches that same encoder. Slower and warmer than
 * the hardware, which stays the first choice; about as fast at 1080p on a recent phone.
 */
@Singleton
class SoftwareEncoder @Inject constructor(private val quality: VideoQuality) {

    /**
     * Encode [src] into [out] as H.264 at [videoBitrate], its short side scaled to [shortSide]
     * (null: kept), with its first audio track as AAC when [withAudio]. [onProgress] gets 0..100
     * from FFmpeg's thread. False when FFmpeg did not finish; cancelling the caller stops FFmpeg.
     */
    suspend fun encode(
        src: File, out: File, videoBitrate: Int, shortSide: Int?, withAudio: Boolean,
        durationMs: Long, onProgress: (Int) -> Unit = {},
    ): Boolean {
        val output = quality.run(args(src, out, videoBitrate, shortSide, withAudio),
            timeoutMs = TIMEOUT_MS + durationMs * SLOWEST_PER_MS) { line ->
            val us = line.removePrefix("out_time_us=").takeIf { it != line }?.toLongOrNull()
            if (us != null && durationMs > 0) onProgress((us / 10 / durationMs).toInt().coerceIn(0, 100))
        }
        return "progress=end" in output && out.length() > 0
    }

    companion object {
        private const val TIMEOUT_MS = 60_000L
        /** The longest the encode may take per millisecond of video: ten times its length. */
        private const val SLOWEST_PER_MS = 10L

        /** FFmpeg's arguments for [encode]. */
        fun args(src: File, out: File, videoBitrate: Int, shortSide: Int?, withAudio: Boolean): List<String> {
            // The short side, whichever way the video stands (FFmpeg has already turned it upright).
            val scale = shortSide?.let { "scale=w=if(gt(iw\\,ih)\\,-2\\,$it):h=if(gt(iw\\,ih)\\,$it\\,-2)," } ?: ""
            val audio = if (withAudio) listOf("-map", "0:a:0?", "-c:a", "aac", "-b:a", "${CompressLevel.AUDIO_BITRATE}")
            else listOf("-an")
            return listOf("-hide_banner", "-nostdin", "-nostats", "-y", "-i", src.absolutePath, "-map", "0:v:0") +
                audio +
                listOf(
                    "-c:v", "libx264", "-preset", "veryfast",
                    // Held near the bitrate asked for, like the hardware encoder in constant mode.
                    "-b:v", "$videoBitrate", "-maxrate", "$videoBitrate", "-bufsize", "${videoBitrate * 2}",
                    "-vf", "${scale}format=yuv420p",
                    "-movflags", "+faststart", "-progress", "pipe:1", out.absolutePath,
                )
        }
    }
}
