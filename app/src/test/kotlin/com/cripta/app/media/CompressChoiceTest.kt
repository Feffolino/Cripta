package com.cripta.app.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompressChoiceTest {
    // 10 minutes of 4K at ~12 Mbit/s: a heavy clip, 900 MB.
    private val heavy = CompressLevel.Item(3840, 2160, 600_000, 900_000_000)

    @Test
    fun encodeAndDecodeRoundTrip() {
        CompressLevel.entries.forEach {
            assertEquals(CompressChoice.Preset(it), CompressChoice.decode(CompressChoice.Preset(it).encode()))
        }
        assertEquals(CompressChoice.Custom(35), CompressChoice.decode(CompressChoice.Custom(35).encode()))
    }

    @Test
    fun aJobSavedWithABareLevelNumberStillRestores() {
        assertEquals(CompressChoice.Preset(CompressLevel.entries[1]), CompressChoice.decode("1"))
        assertNull(CompressChoice.decode("-1"))
        assertNull(CompressChoice.decode(""))
        assertNull(CompressChoice.decode(null))
        assertNull(CompressChoice.decode("P1"))
        assertNull(CompressChoice.decode("P99"))
    }

    @Test
    fun aPresetPlansWhatItsLevelDoes() {
        val plan = CompressChoice.Preset(CompressLevel.BALANCED).plan(heavy, hevc = false)
        assertEquals(720, plan.shortSide)
        assertEquals(CompressLevel.BALANCED.targetBitrate(heavy, false), plan.videoBitrate)
    }

    @Test
    fun theCustomEstimateTracksTheAskedShare() {
        val est = CompressChoice.Custom(30).estimateBytes(heavy, hevc = false)
        val share = est.toDouble() / heavy.sizeBytes
        assertTrue("share $share", share in 0.27..0.33)
    }

    @Test
    fun aBiggerShareNeverEstimatesSmaller() {
        val sizes = listOf(10, 25, 50, 75).map { CompressChoice.Custom(it).estimateBytes(heavy, hevc = false) }
        assertEquals(sizes.sorted(), sizes)
    }

    @Test
    fun aTinyShareAlsoShrinksTheFrame() {
        val small = CompressChoice.Custom(5).plan(heavy, hevc = false)
        val big = CompressChoice.Custom(60).plan(heavy, hevc = false)
        assertTrue(small.shortSide != null && small.shortSide!! < 1080)
        assertTrue((big.shortSide ?: 2160) > small.shortSide!!)
    }

    @Test
    fun customNeverAsksForMoreBitsThanTheSourceHas() {
        val compact = CompressLevel.Item(1280, 720, 60_000, 6_000_000) // 800 kbit/s in all
        val plan = CompressChoice.Custom(90).plan(compact, hevc = false)
        assertTrue(plan.videoBitrate < 800_000)
    }

    @Test
    fun aClipThatCannotShrinkIsNotWorthIt() {
        // 133 kbit/s in all: less than the audio alone, whatever share is asked.
        val compact = CompressLevel.Item(1280, 720, 30_000, 500_000)
        assertFalse(CompressChoice.Custom(50).worthIt(compact, hevc = false))
        assertTrue(CompressChoice.Custom(30).worthIt(heavy, hevc = false))
    }
}
