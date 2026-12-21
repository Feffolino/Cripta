package com.cripta.app.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QualityProbeTest {

    @Test fun `a long video is sampled at three spread out stretches of two seconds`() {
        val s = QualityProbe.stretches(60_000)
        assertEquals(listOf(11_000L..13_000L, 29_000L..31_000L, 47_000L..49_000L), s)
    }

    @Test fun `a short video is measured whole and a tiny one not at all`() {
        assertEquals(listOf(0L..7_000L), QualityProbe.stretches(7_000))
        assertEquals(listOf(0L..8_000L), QualityProbe.stretches(8_000))
        assertTrue(QualityProbe.stretches(900).isEmpty())
    }

    @Test fun `samples always lie inside the video`() {
        for (d in listOf(1_000L, 8_001L, 9_000L, 20_000L, 3_600_000L)) {
            for (r in QualityProbe.stretches(d)) assertTrue("$d: $r", r.first >= 0 && r.last <= d && r.last > r.first)
        }
    }

    @Test fun `the further below the floor the bigger the raise`() {
        val gaps = listOf(1.0, 3.0, 7.0, 20.0)
        val steps = gaps.map(QualityProbe::step)
        assertEquals(steps.sorted(), steps)
        assertTrue(steps.all { it > 1.0 })
    }

    @Test fun `the most a copy may spend still saves space`() {
        // 100 MB over 100 s: 8 Mbit/s in all.
        val item = CompressLevel.Item(1920, 1080, 100_000, 100_000_000)
        val max = CompressChoice.maxVideoBitrate(item)
        val bytes = (max + CompressLevel.AUDIO_BITRATE) * 100.0 / 8 * 1.02
        assertEquals(item.sizeBytes * CompressLevel.MIN_GAIN, bytes, item.sizeBytes * 0.001)
    }

    @Test fun `the comparison size is the source capped at a short side of 1080`() {
        assertEquals(1920 to 1080, VideoQuality.compareSize(1920, 1080))
        assertEquals(1280 to 720, VideoQuality.compareSize(1280, 720))
        assertEquals(1920 to 1080, VideoQuality.compareSize(3840, 2160))
        assertEquals(1080 to 1920, VideoQuality.compareSize(2160, 3840))
    }

    @Test fun `the copy is lined up with the source frame it starts on`() {
        val frame = 4
        val source = ByteArray(10 * frame) { (it / frame * 20).toByte() }   // frame k is all 20k
        val copy = source.copyOfRange(3 * frame, 7 * frame)
        assertEquals(3, VideoQuality.bestLead(copy, source, frame))
        assertEquals(null, VideoQuality.bestLead(ByteArray(0), source, frame))
    }

    // The graph's shape is what makes the phone's VMAF equal the computer's: see VideoQuality.graph.
    @Test fun `the vmaf graph scales the copy always and the source only when it shrinks`() {
        val fhd = VideoQuality.graph(1920, 1080, 6, 8)
        assertEquals(
            "[0:v]scale=1920:1080:flags=bicubic,format=yuv420p,settb=1/30,setpts=N[d];" +
                "[1:v]trim=start_frame=6,format=yuv420p,settb=1/30,setpts=N[r];" +
                "[d][r]libvmaf=model=version=vmaf_v0.6.1:n_threads=8:shortest=1",
            fhd,
        )
        val uhd = VideoQuality.graph(3840, 2160, 0, 4)
        assertEquals(
            "[0:v]scale=1920:1080:flags=bicubic,format=yuv420p,settb=1/30,setpts=N[d];" +
                "[1:v]trim=start_frame=0,scale=1920:1080:flags=bicubic,format=yuv420p,settb=1/30,setpts=N[r];" +
                "[d][r]libvmaf=model=version=vmaf_v0.6.1:n_threads=4:shortest=1",
            uhd,
        )
    }

    @Test fun `a copy is broken by frames that look nothing like the source, not by soft ones`() {
        val csv = "Frame,integer_motion,vmaf\n0,0,92.1\n1,2.1,3.5\n2,2.2,4.0\n3,2.0,61.0\n4,1.9,0.0\n"
        assertEquals(3, VideoQuality.brokenFrames(csv))
        assertEquals(true, VideoQuality.Score(80.0, 3).broken)
        assertEquals(false, VideoQuality.Score(40.0, 1).broken)
        assertEquals(0, VideoQuality.brokenFrames(""))
    }

    @Test fun `x264 keeps the bitrate asked for and scales the short side either way up`() {
        val a = SoftwareEncoder.args(java.io.File("in.mp4"), java.io.File("out.mp4"), 2_000_000, 720, withAudio = true)
        assertEquals("libx264", a[a.indexOf("-c:v") + 1])
        assertEquals("2000000", a[a.indexOf("-maxrate") + 1])
        assertEquals("scale=w=if(gt(iw\\,ih)\\,-2\\,720):h=if(gt(iw\\,ih)\\,720\\,-2),format=yuv420p", a[a.indexOf("-vf") + 1])
        assertEquals("0:a:0?", a[a.indexOf("-c:a") - 1])
        val b = SoftwareEncoder.args(java.io.File("in.mp4"), java.io.File("out.mp4"), 1_000_000, null, withAudio = false)
        assertEquals("format=yuv420p", b[b.indexOf("-vf") + 1])
        assertEquals(true, "-an" in b)
    }
}
