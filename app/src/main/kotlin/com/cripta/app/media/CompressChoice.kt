package com.cripta.app.media

/**
 * What the user picked in the compression dialog: one of the three [CompressLevel]s, or a custom
 * final size given as a share of the original ([Custom.keepPercent], from [MIN_PERCENT] to [MAX_PERCENT]).
 * The same object drives the dialog's estimate and the encoder, so what is promised is what is asked for.
 */
sealed interface CompressChoice {
    data class Preset(val level: CompressLevel) : CompressChoice
    data class Custom(val keepPercent: Int) : CompressChoice

    /** How one video is encoded under this choice: the short side to scale to (null: keep) and the video bitrate. */
    data class Plan(val shortSide: Int?, val videoBitrate: Int)

    fun plan(item: CompressLevel.Item, hevc: Boolean): Plan = when (this) {
        is Preset -> Plan(
            level.shortSide.takeIf { level.needsScaling(item.width, item.height) },
            level.targetBitrate(item, hevc),
        )
        is Custom -> customPlan(item, keepPercent.coerceIn(MIN_PERCENT, MAX_PERCENT), hevc)
    }

    /** Expected size of [item] once compressed: the plan's video plus AAC audio and the MP4 container. */
    fun estimateBytes(item: CompressLevel.Item, hevc: Boolean): Long = when (this) {
        is Preset -> level.estimateBytes(item, hevc)
        is Custom -> {
            val p = plan(item, hevc)
            ((p.videoBitrate + CompressLevel.AUDIO_BITRATE) * (item.durationMs / 1000.0) / 8 * 1.02).toLong()
        }
    }

    /** Whether re-encoding [item] is expected to save at least [CompressLevel.MIN_GAIN]: else it is not started. */
    fun worthIt(item: CompressLevel.Item, hevc: Boolean): Boolean =
        estimateBytes(item, hevc) <= item.sizeBytes * CompressLevel.MIN_GAIN

    /** Short text for an intent extra or a saved job: "L1" (level ordinal) or "P35" (custom, percent). */
    fun encode(): String = when (this) {
        is Preset -> "L${level.ordinal}"
        is Custom -> "P$keepPercent"
    }

    companion object {
        const val MIN_PERCENT = 5
        const val MAX_PERCENT = 90

        /** Smallest bits per pixel per frame (at 30 fps) worth keeping a resolution for: below it the image falls apart. */
        private const val MIN_BPP = 0.035
        private val LADDER = intArrayOf(2160, 1440, 1080, 720, 540, 480, 360, 240)

        /**
         * The most video bitrate a copy of [item] may use and still save [CompressLevel.MIN_GAIN]
         * with its audio and container: past it compressing is not worth doing.
         */
        fun maxVideoBitrate(item: CompressLevel.Item): Int {
            val seconds = (item.durationMs / 1000.0).coerceAtLeast(0.001)
            return (item.sizeBytes * 8 / seconds * CompressLevel.MIN_GAIN / 1.02 - CompressLevel.AUDIO_BITRATE)
                .coerceAtLeast(CompressLevel.FLOOR_BITRATE.toDouble()).toInt()
        }

        fun decode(s: String?): CompressChoice? = when {
            s.isNullOrEmpty() -> null
            // A job saved by the build that only had levels stored the ordinal as a bare number.
            s[0].isDigit() -> s.toIntOrNull()?.let { CompressLevel.entries.getOrNull(it) }?.let(::Preset)
            s.length < 2 -> null
            s[0] == 'L' -> s.drop(1).toIntOrNull()?.let { CompressLevel.entries.getOrNull(it) }?.let(::Preset)
            s[0] == 'P' -> s.drop(1).toIntOrNull()?.takeIf { it in MIN_PERCENT..MAX_PERCENT }?.let(::Custom)
            else -> null
        }

        /**
         * A custom size: [keepPercent] of the original's bytes. The video gets what the audio leaves,
         * never more than the source's own bitrate; the resolution is the largest one that still has
         * a decent number of bits per pixel at that bitrate (a very small target also shrinks the frame).
         */
        private fun customPlan(item: CompressLevel.Item, keepPercent: Int, hevc: Boolean): Plan {
            val seconds = (item.durationMs / 1000.0).coerceAtLeast(0.001)
            val totalBps = item.sizeBytes * 8 / seconds * keepPercent / 100.0
            val sourceVideo = (item.sizeBytes * 8 / seconds - CompressLevel.AUDIO_BITRATE).coerceAtLeast(100_000.0)
            // The cap comes last: a source already below the floor must not be asked for more than it has.
            val video = (totalBps / 1.02 - CompressLevel.AUDIO_BITRATE)
                .coerceAtLeast(CompressLevel.FLOOR_BITRATE.toDouble())
                .coerceAtMost(sourceVideo * 0.95).toInt()
            val short = minOf(item.width, item.height).coerceAtLeast(1)
            val long = maxOf(item.width, item.height)
            val minBpp = MIN_BPP * (if (hevc) 0.7 else 1.0)
            val side = LADDER.firstOrNull { it <= short && video / (30.0 * it * (long.toLong() * it / short)) >= minBpp }
                ?: LADDER.last().coerceAtMost(short)
            return Plan(side.takeIf { it < short }, video)
        }
    }
}
