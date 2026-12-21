package com.cripta.app.calibrate

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.widget.TextView
import com.cripta.app.media.CompressChoice
import com.cripta.app.media.CompressLevel
import com.cripta.app.media.QualityProbe
import com.cripta.app.media.VideoConverter
import com.cripta.app.media.VideoQuality
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Debug-only bench for the compression's quality check. For every clip in files/cal/in and each
 * reduction given (extra "r", e.g. "20,40,75"): [QualityProbe] settles the bitrate as a real
 * compression would, then the whole clip is encoded at it and scored too, to see whether the
 * samples predict its look and size. Results in files/cal/out/results.json.
 * Start: adb shell am start -n <package>/com.cripta.app.calibrate.CalibrateActivity --es r 20,40,75
 * With extra "cmd" it runs the bundled FFmpeg instead ("|" between arguments, "@in/" and "@out/"
 * for the folders) and saves its output in cmd.txt, to compare with FFmpeg on a computer.
 */
class CalibrateActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val status = TextView(this).apply { textSize = 18f; setPadding(48, 160, 48, 48) }
        setContentView(status)
        val root = getExternalFilesDir("cal") ?: return
        val input = File(root, "in").apply { mkdirs() }
        val out = File(root, "out").apply { mkdirs() }
        File(out, "done").delete()
        val converter = VideoConverter(applicationContext)
        val quality = VideoQuality(applicationContext)
        val software = com.cripta.app.media.SoftwareEncoder(quality)
        val probe = QualityProbe(converter, quality, software)
        intent.getStringExtra("cmd")?.let { cmd ->
            scope.launch {
                val args = cmd.split('|').map { it.replace("@in/", "$input/").replace("@out/", "$out/") }
                val text = runCatching { quality.run(args, 600_000) }.getOrElse { it.toString() }
                File(out, "cmd.txt").writeText(text)
                File(out, "done").writeText("ok")
                status.text = "cmd done"
            }
            return
        }
        val reductions = (intent.getStringExtra("r") ?: "20,40,75").split(',').mapNotNull { it.trim().toIntOrNull() }
        val only = intent.getStringExtra("clips")?.split(',')?.toSet()
        // Extras for diagnosis: "h264" encodes H.264 instead of HEVC; "whole" skips the samples and
        // compresses the whole clip at the planned bitrate (kept with "keep"); "probeonly" stops after
        // the samples; "native" keeps the whole clip's size; "x264" encodes the whole
        // clip with the software encoder.
        val hevc = !intent.hasExtra("h264")
        val skipProbe = intent.hasExtra("whole")
        scope.launch {
            val results = JSONArray()
            val clips = input.listFiles { f -> f.isFile && (only == null || f.name in only) }?.sortedBy { it.name }.orEmpty()
            for (clip in clips) for (reduction in reductions) {
                val name = clip.nameWithoutExtension
                val item = item(clip)
                val plan = CompressChoice.Custom(100 - reduction).plan(item, hevc)
                val row = JSONObject().put("clip", clip.name).put("red", reduction).put("w", item.width).put("h", item.height)
                    .put("durMs", item.durationMs).put("bytes", item.sizeBytes)
                    .put("planKbps", plan.videoBitrate / 1000).put("planSide", plan.shortSide ?: 0)
                try {
                    var t0 = System.currentTimeMillis()
                    var attempts = 0
                    val settled = if (skipProbe) QualityProbe.Result(plan.videoBitrate, plan.shortSide.takeUnless { intent.hasExtra("native") }, null, true)
                    else probe.settle(clip, item, plan, hevc, CompressChoice.maxVideoBitrate(item),
                        newTemp = { File(out, "probe-${name}-${System.nanoTime()}.mp4") },
                        dispose = { if (!intent.hasExtra("keep")) it.delete() },
                        onAttempt = { attempts = it; status.text = "$name −$reduction% · prova $it" },
                        softwarePlan = CompressChoice.Custom(100 - reduction).plan(item, false))
                    row.put("probeMs", System.currentTimeMillis() - t0).put("attempts", attempts)
                        .put("kbps", settled.videoBitrate / 1000).put("side", settled.shortSide ?: 0)
                        .put("probeVmaf", settled.vmaf ?: -1.0).put("reachable", settled.reachable)
                        .put("software", settled.software)
                    if (settled.reachable && !intent.hasExtra("probeonly")) {
                        status.text = "$name −$reduction% · intero"
                        val whole = File(out, "${name}_$reduction.mp4")
                        t0 = System.currentTimeMillis()
                        if (settled.software || intent.hasExtra("x264")) software.encode(clip, whole, settled.videoBitrate, settled.shortSide, true, item.durationMs)
                        else converter.compress(clip, whole, settled.videoBitrate, settled.shortSide, hevc)
                        row.put("encodeMs", System.currentTimeMillis() - t0).put("outBytes", whole.length())
                            .put("gotRed", 100 - whole.length() * 100 / item.sizeBytes)
                        t0 = System.currentTimeMillis()
                        val score = quality.vmaf(whole, clip, 0, item.durationMs, item.width, item.height)
                        row.put("vmaf", score?.mean ?: -1.0).put("brokenFrames", score?.brokenFrames ?: -1)
                            .put("vmafMs", System.currentTimeMillis() - t0)
                        if (!intent.hasExtra("keep")) whole.delete()
                    }
                } catch (e: Exception) {
                    Log.e("Calibrate", "${clip.name} -$reduction", e)
                    row.put("error", e.toString())
                }
                Log.i("Calibrate", row.toString())
                results.put(row)
                File(out, "results.json").writeText(results.toString(1))
            }
            File(out, "done").writeText("ok")
            status.text = "done: ${clips.size} clips"
        }
    }

    private fun item(f: File): CompressLevel.Item {
        val r = android.media.MediaMetadataRetriever()
        return try {
            r.setDataSource(f.absolutePath)
            fun key(k: Int) = r.extractMetadata(k)?.toIntOrNull() ?: 0
            val rot = key(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
            val w = key(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = key(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            CompressLevel.Item(if (rot % 180 == 0) w else h, if (rot % 180 == 0) h else w,
                key(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION).toLong(), f.length())
        } finally { r.release() }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
