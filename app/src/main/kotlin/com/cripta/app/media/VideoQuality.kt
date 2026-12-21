package com.cripta.app.media

import android.content.Context
import com.cripta.app.logException
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * How good a compressed copy looks next to its source, as VMAF (0 to 100, about 90 and up: hard to
 * tell apart on a phone). Measured with the FFmpeg that ships for yt-dlp, whose libvmaf carries its
 * own model, so the score means the same on every device whatever its encoder.
 */
@Singleton
class VideoQuality @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    @Volatile private var ready = false

    /**
     * A copy's score: [mean] is its VMAF; [brokenFrames] counts frames that look nothing like the
     * source (under [BROKEN_FRAME]). Compression blurs or blocks a frame, it does not do that: a
     * hardware encoder that went wrong does (a MediaTek HEVC encoder now and then turned a sample
     * into the same 13 garbled pictures over and over, from its 20th frame on).
     */
    data class Score(val mean: Double, val brokenFrames: Int) {
        val broken get() = brokenFrames >= BROKEN_FRAMES
    }

    /**
     * VMAF of [copy] against the stretch of [source] that starts at [startMs] and lasts as long as
     * [copy] ([durationMs]). Both are compared at the source's size, capped at a short side of 1080
     * (the size the model was made for), frame by frame in order: pairing them by time went one
     * frame off where the copy's timestamps were rounded differently (a 29.97 fps source came back
     * at 30), and the score fell for frames that were in fact identical. Where the stretch starts
     * in the source is found by matching the copy's first frames (see [lead]): a sample cut by the
     * encoder and the same stretch cut here can start a frame apart, which sank the score of a busy
     * clip to 73 when it was in fact 89. Null when the measure cannot run.
     */
    suspend fun vmaf(copy: File, source: File, startMs: Long, durationMs: Long, width: Int, height: Int): Score? =
        withContext(Dispatchers.IO) {
            // Every frame's score goes to a file, to tell a broken copy from a soft one.
            val log = File.createTempFile("vmaf", ".csv", context.cacheDir)
            try {
                init()
                val from = (startMs - PREROLL_MS).coerceAtLeast(0)
                val skip = lead(copy, source, from) ?: return@withContext null
                val graph = graph(width, height, skip, THREADS, log.absolutePath)
                val out = run(
                    listOf("-hide_banner", "-nostdin", "-i", copy.absolutePath,
                        "-ss", seconds(from), "-t", seconds(durationMs + (startMs - from) + PREROLL_MS),
                        "-i", source.absolutePath, "-lavfi", graph, "-f", "null", "-"),
                    TIMEOUT_MS + durationMs * 20,
                )
                val mean = SCORE.findAll(out).lastOrNull()?.groupValues?.get(1)?.toDoubleOrNull()
                    ?: return@withContext null.also { android.util.Log.w("VideoQuality", "no score: ${out.takeLast(400)}") }
                Score(mean, brokenFrames(log.readText()))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                logException(android.util.Log.WARN, "VideoQuality", "vmaf failed", e)
                null
            } finally {
                log.delete()
            }
        }

    /**
     * Copy the video of [source] from the keyframe at [keyframeMs] for [durationMs] into [out],
     * without re-encoding; false when nothing came out. Every frame copied is shown: no edit list
     * hides the ones before a start, so the piece plays exactly what it holds.
     */
    suspend fun cut(source: File, keyframeMs: Long, durationMs: Long, out: File): Boolean = try {
        // A hair past the keyframe, so the seek lands on it and not on the one before.
        run(listOf("-hide_banner", "-nostdin", "-y", "-ss", seconds(keyframeMs + 1), "-i", source.absolutePath,
            "-t", seconds(durationMs), "-map", "0:v:0", "-c", "copy", "-an",
            "-avoid_negative_ts", "make_zero", "-use_editlist", "0", out.absolutePath))
        out.length() > 0
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        logException(android.util.Log.WARN, "VideoQuality", "cut failed", e)
        false
    }

    /**
     * How many frames of [source], read from [fromMs], come before the copy's first frame: the
     * offset whose tiny grey frames differ least from the copy's first ones. Null when unreadable.
     */
    private suspend fun lead(copy: File, source: File, fromMs: Long): Int? {
        fun thumbs(vararg input: String, frames: Int) = listOf("-nostdin", "-loglevel", "quiet", *input,
            "-frames:v", "$frames", "-vf", "scale=$THUMB_W:$THUMB_H,format=gray",
            // Frames as decoded: at a constant rate FFmpeg would repeat one to fill a gap in a
            // phone video's timestamps, and every match after it would land a frame late.
            "-fps_mode", "passthrough", "-f", "rawvideo", "-")
        val a = runBytes(thumbs("-i", copy.absolutePath, frames = MATCH_FRAMES))
        val b = runBytes(thumbs("-ss", seconds(fromMs), "-i", source.absolutePath, frames = MATCH_FRAMES + MAX_LEAD))
        return bestLead(a, b, THUMB_W * THUMB_H)
    }

    /**
     * Run the bundled FFmpeg with [args]; its whole output (stdout and stderr). [onLine], when
     * given, sees each line as it comes (for progress), and only the output's end is kept.
     */
    suspend fun run(args: List<String>, timeoutMs: Long = TIMEOUT_MS, onLine: ((String) -> Unit)? = null): String =
        String(exec(args, timeoutMs, mergeErrors = true, onLine))

    private suspend fun runBytes(args: List<String>): ByteArray = exec(args, TIMEOUT_MS, mergeErrors = false)

    private suspend fun exec(
        args: List<String>, timeoutMs: Long, mergeErrors: Boolean, onLine: ((String) -> Unit)? = null,
    ): ByteArray = withContext(Dispatchers.IO) {
        init()
        val cmd = listOf(File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so").absolutePath) + args
        val process = ProcessBuilder(cmd).redirectErrorStream(mergeErrors).apply {
            environment()["LD_LIBRARY_PATH"] = LIB_DIRS.joinToString(":") { File(context.noBackupFilesDir, it).absolutePath }
        }.start()
        // FFmpeg never outlives the call: killed when it ends, times out or is cancelled
        // (killing it also closes its output, which ends the read). Unmerged errors are drained
        // too, or a chatty FFmpeg would stall on a full pipe.
        val errors = if (mergeErrors) null else async { process.errorStream.readBytes() }
        val reader = async {
            if (onLine == null) process.inputStream.readBytes() else {
                val tail = ArrayDeque<String>()
                process.inputStream.bufferedReader().forEachLine { line ->
                    onLine(line)
                    tail.addLast(line)
                    if (tail.size > TAIL_LINES) tail.removeFirst()
                }
                tail.joinToString("\n").toByteArray()
            }
        }
        try {
            kotlinx.coroutines.withTimeout(timeoutMs) { reader.await().also { errors?.await() } }.also { process.waitFor() }
        } finally {
            process.destroyForcibly()
        }
    }

    private fun init() {
        if (ready) return
        synchronized(this) {
            // FFmpeg's libraries need the C++ runtime that comes with yt-dlp's Python.
            if (!ready) { YoutubeDL.getInstance().init(context); FFmpeg.getInstance().init(context); ready = true }
        }
    }

    companion object {
        private val LIB_DIRS = listOf("python", "ffmpeg").map { "youtubedl-android/packages/$it/usr/lib" }
        private const val MAX_SHORT_SIDE = 1080
        private const val TIMEOUT_MS = 60_000L
        private const val TAIL_LINES = 200
        /** A frame under this VMAF is not a worse picture but a wrong one. */
        const val BROKEN_FRAME = 10.0
        /** Broken frames that make a copy broken: more than a stray one at a cut. */
        const val BROKEN_FRAMES = 3
        /** Read from this much before a stretch, so its first frame is there to be matched. */
        private const val PREROLL_MS = 200L
        private const val MATCH_FRAMES = 4
        private const val MAX_LEAD = 16
        private const val THUMB_W = 64
        private const val THUMB_H = 36

        private fun seconds(ms: Long) = "%.3f".format(java.util.Locale.ROOT, ms / 1000.0)

        /**
         * The offset into [source] frames (each [frameBytes] long) where the [copy] frames fit best,
         * by the smallest summed squared difference; null when either has no whole frame.
         */
        fun bestLead(copy: ByteArray, source: ByteArray, frameBytes: Int): Int? {
            val n = copy.size / frameBytes
            val m = source.size / frameBytes
            if (n == 0 || m < n) return null
            return (0..m - n).minByOrNull { k ->
                var sum = 0L
                for (i in 0 until n * frameBytes) {
                    val d = (copy[i].toInt() and 0xFF) - (source[k * frameBytes + i].toInt() and 0xFF)
                    sum += d * d
                }
                sum
            }
        }
        private val THREADS = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
        private val SCORE = Regex("VMAF score: ([0-9.]+)")

        /**
         * The filter graph that scores input 0 (the copy) against input 1 (the source, whose first
         * [skip] frames come before the copy's). Its shape is what makes a device's score match a
         * computer's to the decimal; keep it:
         *  - frames are paired by number (`settb=1/30,setpts=N`), never by timestamp: a copy of a
         *    29.97 fps video comes back at 30 and pairing by time went one frame off;
         *  - the copy always goes through the scaler, the source only when it must shrink: with both
         *    or neither scaled, the device's libvmaf scored the very same frames up to 10 points
         *    lower (luma identical to the bit), and exactly like a computer this way, on 720p,
         *    1080p, vertical and 4K clips.
         */
        fun graph(width: Int, height: Int, skip: Int, threads: Int, logPath: String? = null): String {
            val (w, h) = compareSize(width, height)
            val frames = "format=yuv420p,settb=1/30,setpts=N"
            val scale = "scale=$w:$h:flags=bicubic"
            val sourceScale = if (w != width || h != height) "$scale," else ""
            return "[0:v]$scale,$frames[d];[1:v]trim=start_frame=$skip,$sourceScale$frames[r];" +
                "[d][r]libvmaf=model=version=vmaf_v0.6.1:n_threads=$threads:shortest=1" +
                (logPath?.let { ":log_fmt=csv:log_path=$it" } ?: "")
        }

        /** Frames under [BROKEN_FRAME] in libvmaf's per-frame CSV log (header line first). */
        fun brokenFrames(csv: String): Int {
            val lines = csv.lineSequence().filter { it.isNotBlank() }.toList()
            val column = lines.firstOrNull()?.split(',')?.indexOf("vmaf")?.takeIf { it >= 0 } ?: return 0
            return lines.drop(1).count { (it.split(',').getOrNull(column)?.toDoubleOrNull() ?: 100.0) < BROKEN_FRAME }
        }

        /** The source's size with its short side capped at [MAX_SHORT_SIDE], even on both sides. */
        fun compareSize(width: Int, height: Int): Pair<Int, Int> {
            val short = minOf(width, height).coerceAtLeast(2)
            val scale = minOf(1.0, MAX_SHORT_SIDE.toDouble() / short)
            fun even(v: Double) = (Math.round(v / 2) * 2).toInt().coerceAtLeast(2)
            return even(width * scale) to even(height * scale)
        }
    }
}
