package com.cripta.app.media

import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps a compression from losing visible quality, on any device: before the whole video is
 * encoded, a few short samples of it are encoded at the planned bitrate with the device's own
 * encoder and scored with [VideoQuality]; while they look worse than [FLOOR], the bitrate goes up.
 * Encoders differ a lot (the same bitrate looks fine on one phone and blocky on another, and an
 * already compact video has little left to give), so measuring beats any fixed rule.
 */
@Singleton
class QualityProbe @Inject constructor(
    private val converter: VideoConverter,
    private val quality: VideoQuality,
    private val software: SoftwareEncoder,
) {
    /**
     * What the probe settled on: the [videoBitrate] to encode at and the short side to scale to.
     * [vmaf] is the worst sample's score at that bitrate (null: it could not be measured, and the
     * plan is used as it was). [reachable] is false when even the most the copy may spend while
     * still saving space ([maxBitrate]) does not reach [FLOOR], or the tries ran out first: the
     * video cannot be made smaller without looking worse. [software]: the device's encoder broke
     * a sample, so the video is to be encoded with [SoftwareEncoder] instead.
     */
    data class Result(
        val videoBitrate: Int, val shortSide: Int?, val vmaf: Double?, val reachable: Boolean,
        val software: Boolean = false,
    )

    /**
     * Raises [plan]'s bitrate until samples of [src] reach [FLOOR], never past [maxBitrate]. When
     * the device's encoder breaks a sample, starts over from [softwarePlan] (the plan for H.264)
     * with [SoftwareEncoder]. [newTemp] gives a file for each sample and [dispose] gets rid of it
     * (they hold plaintext). The hardware encoding runs on the calling thread, which must be the
     * main one (see [VideoConverter]).
     */
    suspend fun settle(
        src: File, item: CompressLevel.Item, plan: CompressChoice.Plan, hevc: Boolean, maxBitrate: Int,
        newTemp: () -> File, dispose: (File) -> Unit, onAttempt: (Int) -> Unit = {},
        softwarePlan: CompressChoice.Plan = plan,
    ): Result {
        val stretches = stretches(item.durationMs)
        if (stretches.isEmpty()) return Result(plan.videoBitrate, sideFor(plan), null, true)
        val hardware = climb(src, item, plan, stretches, maxBitrate, newTemp, dispose, onAttempt, trustsFrames = false) { piece, part, bitrate, side ->
            converter.compressSample(piece, part, bitrate, side, hevc)
            true
        }
        if (hardware != null) return hardware
        android.util.Log.w("QualityProbe", "the device's encoder broke a sample: x264 instead")
        // x264 does not break: a frame of its that looks nothing like the source is just starved
        // of bits, and only lowers the score.
        return climb(src, item, softwarePlan, stretches, maxBitrate, newTemp, dispose, onAttempt, trustsFrames = true) { piece, part, bitrate, side ->
            software.encode(piece, part, bitrate, side, withAudio = false, durationMs = SAMPLE_MS)
        }?.copy(software = true) ?: Result(softwarePlan.videoBitrate, sideFor(softwarePlan), null, false, software = true)
    }

    /**
     * One encoder's way up; null when it broke a sample (or could not encode one). Broken frames
     * count as the encoder's fault unless it [trustsFrames].
     */
    private suspend fun climb(
        src: File, item: CompressLevel.Item, plan: CompressChoice.Plan, stretches: List<LongRange>, maxBitrate: Int,
        newTemp: () -> File, dispose: (File) -> Unit, onAttempt: (Int) -> Unit, trustsFrames: Boolean,
        encode: suspend (piece: File, part: File, bitrate: Int, side: Int?) -> Boolean,
    ): Result? {
        val side = sideFor(plan)
        var bitrate = plan.videoBitrate
        for (attempt in 1..MAX_ATTEMPTS) {
            onAttempt(attempt)
            val score = when (val m = worstScore(src, item, stretches, bitrate, side, newTemp, dispose, trustsFrames, encode)) {
                Measure.Broken -> return null
                Measure.Unknown -> return Result(plan.videoBitrate, side, null, true)
                is Measure.Scored -> m.worst
            }
            if (score >= FLOOR) return Result(bitrate, side, score, true)
            if (bitrate >= maxBitrate) return Result(bitrate, side, score, false)
            bitrate = minOf((bitrate * step(FLOOR - score)).toLong(), maxBitrate.toLong()).toInt()
        }
        // Still short after the last try: what a higher bitrate would give is not known, and
        // guessing let a copy through that came out bigger than its original.
        return Result(bitrate, side, null, false)
    }

    private sealed interface Measure {
        data object Unknown : Measure
        data object Broken : Measure
        data class Scored(val worst: Double) : Measure
    }

    private suspend fun worstScore(
        src: File, item: CompressLevel.Item, stretches: List<LongRange>, bitrate: Int, side: Int?,
        newTemp: () -> File, dispose: (File) -> Unit, trustsFrames: Boolean,
        encode: suspend (piece: File, part: File, bitrate: Int, side: Int?) -> Boolean,
    ): Measure {
        var worst = Double.MAX_VALUE
        for (s in stretches) {
            val piece = newTemp()
            val part = newTemp()
            try {
                val length = s.last - s.first
                val start = converter.syncBefore(src, s.first)
                if (!quality.cut(src, start, length, piece)) return Measure.Unknown
                if (!encode(piece, part, bitrate, side)) return Measure.Broken
                val v = quality.vmaf(part, piece, 0, length, item.width, item.height) ?: return Measure.Unknown
                if (v.broken && !trustsFrames) return Measure.Broken
                worst = minOf(worst, v.mean)
            } finally {
                dispose(part)
                dispose(piece)
            }
        }
        return Measure.Scored(worst)
    }

    companion object {
        /**
         * VMAF a copy must reach: about where a difference stops being visible on a phone. 89
         * rather than 90 lets through a phone camera video that peaks at 89.9, a step no one
         * sees, while copies that really look worse (88 and below) are still refused.
         */
        const val FLOOR = 89.0
        private const val SAMPLE_MS = 2_000L
        private const val MAX_ATTEMPTS = 6
        private const val MIN_SCALED_SIDE = 1080

        /**
         * Scaled down only where the score is not hurt by it: a smaller frame blown back up to be
         * compared always loses detail, so a reduction keeps the resolution and lowers the bitrate.
         */
        private fun sideFor(plan: CompressChoice.Plan) = plan.shortSide?.takeIf { it >= MIN_SCALED_SIDE }
        private val SPOTS = listOf(0.2, 0.5, 0.8)

        /**
         * Where to take samples: three 2 s stretches spread over the video, or the whole video
         * when it is short. Nothing for a clip under a second (too short to say anything).
         */
        fun stretches(durationMs: Long): List<LongRange> = when {
            durationMs < 1_000 -> emptyList()
            durationMs <= SAMPLE_MS * SPOTS.size + 2_000 -> listOf(0L..durationMs)
            else -> SPOTS.map { at ->
                val start = (durationMs * at).toLong() - SAMPLE_MS / 2
                start..(start + SAMPLE_MS)
            }
        }

        /** How much to raise the bitrate when the samples fell [gap] points short of the floor. */
        fun step(gap: Double): Double = when {
            gap < 2 -> 1.2
            gap < 5 -> 1.4
            gap < 10 -> 1.7
            else -> 2.0
        }
    }
}
