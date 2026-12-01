package com.autodoomscroller.handsfree

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalysisPacerTest {

    /** Offers a camera frame every 66 ms for [seconds] and returns how many went to the face and the hand model. */
    private fun run(
        pacer: AnalysisPacer, seconds: Int, startMs: Long = 0,
        face: Boolean = true, winking: (Long) -> Boolean = { false }, thumb: (Long) -> Float? = { null },
    ): Pair<Int, Int> {
        var faceRuns = 0
        var handRuns = 0
        var now = startMs
        while (now < startMs + seconds * 1000) {
            if (pacer.wantsFace(now)) {
                faceRuns++
                val hand = pacer.wantsHand(now)
                if (hand) handRuns++
                pacer.onHand(now, handRan = hand, thumbUp = if (hand) thumb(now) else null)
                pacer.onFace(now, faceSeen = face, winking = winking(now))
            }
            now += 66
        }
        return faceRuns to handRuns
    }

    @Test
    fun aFaceDoingNothingIsLookedAtAFewTimesASecond() {
        val (faceRuns, handRuns) = run(AnalysisPacer(), seconds = 10)
        assertTrue("face $faceRuns", faceRuns in 36..41) // every 250 ms, on a 66 ms frame grid
        assertTrue("hand $handRuns", handRuns in 9..11) // every second
    }

    @Test
    fun nobodyInFrontIsCheckedTwiceASecond() {
        val pacer = AnalysisPacer()
        run(pacer, seconds = 4, face = false) // long enough to conclude nobody is there
        val (faceRuns, _) = run(pacer, seconds = 10, startMs = 4_000, face = false)
        assertTrue("face $faceRuns", faceRuns in 18..21)
    }

    @Test
    fun aWinkBringsTheFullRateForAWhile() {
        val pacer = AnalysisPacer()
        val (during, _) = run(pacer, seconds = 1, winking = { it < 300 })
        val (later, _) = run(pacer, seconds = 1, startMs = 4_000)
        assertTrue("around the wink $during, later $later", during >= 7 && later in 3..5)
    }

    @Test
    fun aThumbIsFollowedOnEveryAnalysedFrame() {
        val (faceRuns, handRuns) = run(AnalysisPacer(), seconds = 3, thumb = { 0.8f })
        assertTrue("face $faceRuns, hand $handRuns", handRuns >= faceRuns - 2 && handRuns > 18)
    }

    @Test
    fun aSkippedHandFrameKeepsARecentScoreButNotAnOldOne() {
        val pacer = AnalysisPacer()
        assertEquals(0.8f, pacer.onHand(0, handRan = true, thumbUp = 0.8f))
        assertEquals(0.8f, pacer.onHand(200, handRan = false, thumbUp = null))
        assertNull(pacer.onHand(400, handRan = false, thumbUp = null))
        // Once the hand model has looked again and found no thumb, nothing is carried.
        assertNull(pacer.onHand(500, handRan = true, thumbUp = null))
        assertNull(pacer.onHand(600, handRan = false, thumbUp = null))
    }
}
