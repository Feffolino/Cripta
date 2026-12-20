package com.cripta.app.media

/**
 * How hard "Comprimi" squeezes a video: the shorter side is scaled down to [shortSide] (never up)
 * and the encoder gets about [bitsPerPixel] bits per pixel per frame at 30 fps. A phone clip is
 * usually 20+ Mbit/s; these targets land around 5, 1.5 and 0.8 Mbit/s for 1080p/720p/480p sources.
 */
enum class CompressLevel(val shortSide: Int, val bitsPerPixel: Double) {
    LIGHT(1080, 0.08),
    BALANCED(720, 0.055),
    SMALL(480, 0.04);

    /** The shorter side of the output for a [w] x [h] source: unchanged when it is already smaller. */
    fun outputShortSide(w: Int, h: Int): Int = minOf(minOf(w, h), shortSide)

    /** Whether the source is bigger than this level, so a scaling step is needed. */
    fun needsScaling(w: Int, h: Int): Boolean = minOf(w, h) > shortSide

    /**
     * Target video bitrate for a [w] x [h] source. Computed on the output size (so a 4K clip
     * squeezed to 720p is given a 720p budget); H.265 reaches the same look with ~30% less.
     */
    fun bitrate(w: Int, h: Int, hevc: Boolean): Int {
        val short = minOf(w, h).coerceAtLeast(1)
        val long = maxOf(w, h)
        val outShort = outputShortSide(w, h)
        val outLong = (long.toLong() * outShort / short)
        val raw = outLong * outShort * 30 * bitsPerPixel * (if (hevc) 0.7 else 1.0)
        return raw.toLong().coerceIn(MIN_BITRATE, MAX_BITRATE).toInt()
    }

    /** A video to size up: its pixels, length and current size. */
    data class Item(val width: Int, val height: Int, val durationMs: Long, val sizeBytes: Long)

    /**
     * The video bitrate to ask the encoder for [item]: the level's budget for its output size,
     * never more than [SOURCE_SHARE] of what the video already uses. A clip that is already
     * compact (a low-bitrate download) is thus never asked for more bits than it has.
     */
    fun targetBitrate(item: Item, hevc: Boolean): Int {
        val byPixels = bitrate(item.width, item.height, hevc)
        val seconds = item.durationMs / 1000.0
        if (seconds <= 0.0 || item.sizeBytes <= 0L) return byPixels
        val sourceVideo = (item.sizeBytes * 8 / seconds - AUDIO_BITRATE).coerceAtLeast(MIN_SOURCE_VIDEO)
        return minOf(byPixels.toDouble(), sourceVideo * SOURCE_SHARE).toInt().coerceAtLeast(FLOOR_BITRATE)
    }

    /**
     * Estimated size of [item] after this level: video at [targetBitrate], AAC audio at
     * 128 kbit/s, ~2% for the MP4 container. The encoder lands within a few tens of percent.
     */
    fun estimateBytes(item: Item, hevc: Boolean): Long {
        val bits = (targetBitrate(item, hevc) + AUDIO_BITRATE) * (item.durationMs / 1000.0)
        return (bits / 8 * 1.02).toLong()
    }

    /** Whether re-encoding [item] is expected to save at least the minimum: else it is not even started. */
    fun worthIt(item: Item, hevc: Boolean): Boolean = estimateBytes(item, hevc) <= item.sizeBytes * MIN_GAIN

    companion object {
        const val AUDIO_BITRATE = 128_000
        /** The encoder is asked for at most this share of the source's own video bitrate. */
        private const val SOURCE_SHARE = 0.7
        private const val MIN_SOURCE_VIDEO = 100_000.0
        const val FLOOR_BITRATE = 150_000
        private const val MIN_BITRATE = 400_000L

        /**
         * A hardware H.265 encoder is present. Software-only ones (slow, hot) do not count: the
         * compression falls back to H.264 then, which every player here handles.
         */
        fun hevcEncoderAvailable(): Boolean = runCatching {
            android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                info.isEncoder && !info.isSoftwareOnly && info.supportedTypes.any { it.equals("video/hevc", ignoreCase = true) }
            }
        }.getOrDefault(false)
        private const val MAX_BITRATE = 8_000_000L

        /** A compressed copy must be at least this much smaller than the source, else it is dropped. */
        const val MIN_GAIN = 0.9
    }
}
