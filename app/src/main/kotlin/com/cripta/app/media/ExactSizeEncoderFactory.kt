package com.cripta.app.media

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.metrics.LogSessionId
import androidx.media3.common.Format
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Codec
import androidx.media3.transformer.DefaultCodec
import androidx.media3.transformer.EncoderUtil
import androidx.media3.transformer.ExportException

/**
 * Encodes video at the frame's own size. media3 rounds the size up to the encoder's alignment
 * first (a MediaTek encoder with 16 px alignment turned 1920x1080 into 1920x1088) and then pads
 * the picture, leaving thin bars at the top and bottom of every compressed 1080p video. Encoders
 * take unaligned sizes in practice, so the hardware encoder is configured here at the exact size;
 * when the size is already aligned, or the encoder refuses it, [default] does the job as before.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class ExactSizeEncoderFactory(
    private val context: Context,
    private val default: Codec.EncoderFactory,
    /** Video bitrate to ask for; null: the same rule of thumb media3 uses. */
    private val bitrate: Int?,
    private val constantBitrate: Boolean,
) : Codec.EncoderFactory {

    override fun createForAudioEncoding(format: Format, logSessionId: LogSessionId?): Codec =
        default.createForAudioEncoding(format, logSessionId)

    override fun createForVideoEncoding(format: Format, logSessionId: LogSessionId?): Codec {
        val mime = format.sampleMimeType
        val info = mime?.let { m -> EncoderUtil.getSupportedEncoders(m).firstOrNull { EncoderUtil.isHardwareAccelerated(it, m) } }
        val aligned = info?.let { EncoderUtil.getSupportedResolution(it, mime, format.width, format.height) }
        if (info == null || aligned == null || (aligned.width == format.width && aligned.height == format.height)) {
            return default.createForVideoEncoding(format, logSessionId)
        }
        val fps = if (format.frameRate > 0) format.frameRate else 30f
        val media = MediaFormat.createVideoFormat(mime, format.width, format.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setFloat(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate ?: (format.width * format.height * fps * 0.07 * 2).toInt())
            if (constantBitrate) setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
            // As fast as the hardware goes, like media3's own encoder.
            setInteger(MediaFormat.KEY_PRIORITY, 1)
            setInteger(MediaFormat.KEY_OPERATING_RATE, Int.MAX_VALUE)
            MediaFormatUtil.maybeSetColorInfo(this, format.colorInfo)
        }
        return try {
            DefaultCodec(context, format, media, info.name, false, null)
        } catch (e: ExportException) {
            android.util.Log.w("ExactSizeEncoder", "${info.name} refused ${format.width}x${format.height}, padding instead", e)
            default.createForVideoEncoding(format, logSessionId)
        }
    }

    override fun audioNeedsEncoding(): Boolean = default.audioNeedsEncoding()
    override fun videoNeedsEncoding(): Boolean = default.videoNeedsEncoding()
}
