package com.cripta.app.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompressLevelTest {
    @Test
    fun smallerSourceIsNeverScaledUp() {
        assertEquals(480, CompressLevel.BALANCED.outputShortSide(854, 480))
        assertFalse(CompressLevel.BALANCED.needsScaling(1280, 720))
        assertTrue(CompressLevel.BALANCED.needsScaling(1920, 1080))
    }

    @Test
    fun portraitUsesTheShorterSide() {
        // A 1080x1920 phone clip is "1080p": squeezed to 720 on its short side, not on its height.
        assertEquals(720, CompressLevel.BALANCED.outputShortSide(1080, 1920))
        assertTrue(CompressLevel.BALANCED.needsScaling(1080, 1920))
        assertFalse(CompressLevel.LIGHT.needsScaling(1080, 1920))
    }

    @Test
    fun bitrateFollowsTheOutputSizeNotTheSource() {
        // 4K squeezed to 720p gets the 720p budget (~1.5 Mbit/s), not a 4K one.
        val fromUhd = CompressLevel.BALANCED.bitrate(3840, 2160, hevc = false)
        val fromHd = CompressLevel.BALANCED.bitrate(1280, 720, hevc = false)
        assertEquals(fromHd, fromUhd)
        assertEquals(1_520_640, fromHd)
    }

    @Test
    fun levelsGetSmallerAndHevcNeedsLess() {
        val light = CompressLevel.LIGHT.bitrate(1920, 1080, false)
        val balanced = CompressLevel.BALANCED.bitrate(1920, 1080, false)
        val small = CompressLevel.SMALL.bitrate(1920, 1080, false)
        assertTrue(light > balanced && balanced > small)
        assertTrue(CompressLevel.BALANCED.bitrate(1920, 1080, true) < balanced)
    }

    @Test
    fun bitrateIsClamped() {
        assertEquals(400_000, CompressLevel.SMALL.bitrate(64, 64, false))
        // 8K is squeezed to 1080p first, so even the lightest level stays under the cap.
        assertEquals(4_976_640, CompressLevel.LIGHT.bitrate(7680, 4320, false))
    }

    @Test
    fun estimateUsesDurationAndBothTracks() {
        // 10 min of 1080p at 20 Mbit/s: the level's own budget (720p, 1.52 Mbit/s) is the limit.
        val item = CompressLevel.Item(1920, 1080, 600_000, 1_500_000_000)
        val est = CompressLevel.BALANCED.estimateBytes(item, hevc = false)
        assertEquals(((1_520_640 + 128_000) * 600.0 / 8 * 1.02).toLong(), est)
        assertTrue(CompressLevel.SMALL.estimateBytes(item, false) < est)
        assertTrue(CompressLevel.BALANCED.estimateBytes(item, true) < est)
        assertTrue(CompressLevel.BALANCED.worthIt(item, false))
    }

    @Test
    fun neverAsksForMoreBitsThanTheSourceHas() {
        // 10 min of 1080p already at 1.2 Mbit/s total (a low-bitrate download): 70% of its video
        // bitrate, not the level's 1.52 Mbit/s.
        val size = (1_200_000L * 600 / 8)
        val item = CompressLevel.Item(1280, 720, 600_000, size)
        val target = CompressLevel.BALANCED.targetBitrate(item, false)
        val sourceVideo = 1_200_000 - 128_000
        assertEquals((sourceVideo * 0.7).toInt(), target)
        assertTrue(target < CompressLevel.BALANCED.bitrate(1280, 720, false))
    }

    @Test
    fun anAlreadyCompactClipIsNotWorthEncoding() {
        // The 0:30 demo clip: 774 KB, 30 s, ~200 kbit/s in all: no level can save 10% of it.
        val item = CompressLevel.Item(1280, 720, 30_000, 774_000)
        CompressLevel.entries.forEach { assertFalse("$it", it.worthIt(item, false)) }
    }

    @Test
    fun aHeavyClipIsWorthIt() {
        // Big Buck Bunny 4K: 709 MB for 10:34 (~9 Mbit/s): squeezed to 720p it saves well over 10%.
        val item = CompressLevel.Item(3840, 2160, 634_000, 709_000_000)
        assertTrue(CompressLevel.BALANCED.worthIt(item, false))
        assertTrue(CompressLevel.BALANCED.estimateBytes(item, false) < 709_000_000L * 0.5)
    }
}
