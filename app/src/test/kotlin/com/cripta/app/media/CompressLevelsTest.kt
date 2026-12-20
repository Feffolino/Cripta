package com.cripta.app.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompressLevelsTest {

    @Test fun `defaults are 20, 40 and 75 percent`() {
        assertEquals(listOf(20, 40, 75), CompressLevels.DEFAULT.all)
    }

    @Test fun `a level moved past its neighbour pushes it along`() {
        assertEquals(CompressLevels(50, 55, 75), CompressLevels.DEFAULT.with(0, 50))
        assertEquals(CompressLevels(20, 85, 90), CompressLevels.DEFAULT.with(1, 85))
        assertEquals(CompressLevels(10, 15, 20), CompressLevels.DEFAULT.with(2, 20))
    }

    @Test fun `a level that cannot fit in range is refused`() {
        assertNull(CompressLevels.DEFAULT.with(1, 92))
        assertNull(CompressLevels.DEFAULT.with(1, 12))
        assertNull(CompressLevels.DEFAULT.with(2, 96))
    }

    @Test fun `stored values out of order fall back to the defaults`() {
        assertEquals(CompressLevels(30, 50, 70), CompressLevels.of(30, 50, 70))
        assertEquals(CompressLevels.DEFAULT, CompressLevels.of(50, 40, 75))
        assertEquals(CompressLevels.DEFAULT, CompressLevels.of(null, null, null))
    }

    @Test fun `reduction of a choice`() {
        val l = CompressLevels(25, 45, 80)
        assertEquals(45, l.reductionOf(CompressChoice.Preset(CompressLevel.BALANCED)))
        assertEquals(60, l.reductionOf(CompressChoice.Custom(40)))
        assertEquals(40, (CompressLevels.choice(60) as CompressChoice.Custom).keepPercent)
    }

    @Test fun `every reduction the slider can give reaches the service intact and plans an encode`() {
        val item = CompressLevel.Item(1920, 1080, 600_000, 160_000_000)
        for (r in CompressLevels.MIN..CompressLevels.MAX) {
            val choice = CompressLevels.choice(r)
            // The dialog's choice goes to ConversionService as an intent extra.
            assertEquals(choice, CompressChoice.decode(choice.encode()))
            val plan = choice.plan(item, hevc = true)
            assertTrue(plan.videoBitrate > 0)
            assertTrue(plan.shortSide == null || plan.shortSide!! < 1080)
        }
    }

    @Test fun `labels far apart stay centred on their points`() {
        val starts = CompressLevels.placeLabels(listOf(50f, 150f, 250f), listOf(40, 40, 40), 300, 4)
        assertEquals(listOf(30, 130, 230), starts)
    }

    @Test fun `labels too close never overlap and stay inside the bar`() {
        val widths = listOf(60, 80, 60)
        val starts = CompressLevels.placeLabels(listOf(70f, 80f, 90f), widths, 300, 4)
        for (i in 1 until starts.size) assertTrue(starts[i] >= starts[i - 1] + widths[i - 1] + 4)
        assertTrue(starts.first() >= 0)
        assertTrue(starts.last() + widths.last() <= 300)
        // Crowded at the end: pulled back inside, still apart.
        val end = CompressLevels.placeLabels(listOf(280f, 290f, 298f), widths, 300, 4)
        for (i in 1 until end.size) assertTrue(end[i] >= end[i - 1] + widths[i - 1] + 4)
        assertEquals(300 - 60, end.last())
    }
}
