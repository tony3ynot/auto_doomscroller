package com.autodoomscroller.data

import com.autodoomscroller.tracking.ReelLabel
import com.autodoomscroller.ui.reportLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReportTest {
    private var clock = 0L

    /** A reel a minute long, one after another. */
    private fun reel(
        creator: String, label: ReelLabel? = null, ad: Boolean = false, autoSkipped: Boolean = false,
        undone: Boolean = false, pausedMs: Long = 0,
    ): ReportRow {
        clock += 60_000
        return ReportRow(creator, ad, label, autoSkipped, undone, clock - 60_000, clock, pausedMs)
    }

    @Test
    fun countsWhoDidTheSkipping() {
        val report = Report.of(
            listOf(
                reel("a", ReelLabel.WATCH),
                reel("b", ReelLabel.SKIP),
                reel("c", ReelLabel.SKIP),
                reel("d", autoSkipped = true),
                reel("e", autoSkipped = true),
                reel("e", ReelLabel.WATCH, undone = true), // came back to it
                reel("shop", ad = true, autoSkipped = true),
                reel("f", pausedMs = 30_000),
            ),
        )
        assertEquals(7, report.reels) // the ad isn't content
        assertEquals(7, report.minutes) // eight minutes on the feed, half a minute of it away
        assertEquals(2, report.skippedByUser)
        assertEquals(2, report.watched)
        assertEquals(2, report.skippedForUser)
        assertEquals(1, report.takenBack)
        assertEquals(1, report.adsSkipped)
        // One of Auto mode's two skips stood, next to the user's two.
        assertEquals(1f / 3, report.shareTakenOver!!, 1e-6f)
    }

    @Test
    fun namesTheCreatorsAtEitherEnd() {
        val rows = List(4) { reel("loved", ReelLabel.WATCH) } +
            List(3) { reel("skipped", ReelLabel.SKIP) } + reel("skipped", ReelLabel.WATCH) +
            reel("once", ReelLabel.SKIP) + // one skip is no pattern
            List(3) { reel("mixed", if (it == 0) ReelLabel.SKIP else ReelLabel.WATCH) }
        val report = Report.of(rows)
        assertEquals(listOf("loved", "mixed", "skipped"), report.mostWatched)
        assertEquals(listOf("skipped"), report.mostSkipped)
    }

    @Test
    fun anEmptyStretchHasNoShare() {
        val report = Report.of(emptyList())
        assertEquals(0, report.reels)
        assertNull(report.shareTakenOver)
    }

    @Test
    fun theWordsLeaveOutWhatDidNotHappen() {
        val quiet = Report.of(listOf(reel("a", ReelLabel.WATCH)))
        assertEquals(listOf("1 reels in 1 min", "You skipped 0 and gave 1 a chance"), reportLines(quiet, creators = false))
        val busy = Report.of(listOf(reel("a", ReelLabel.SKIP), reel("b", autoSkipped = true), reel("ad", ad = true, autoSkipped = true)))
        assertEquals("Auto mode skipped 1 for you: 50% of the skipping", reportLines(busy, creators = false)[2])
        assertEquals("Skip ads passed 1 ads", reportLines(busy, creators = false)[3])
    }
}
