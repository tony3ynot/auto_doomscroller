package com.autodoomscroller.handsfree

/** How often the camera frame is put through the models, in the states [AnalysisPacer] tells apart. */
data class PacerConfig(
    /** Around a gesture: one eye has winked, or a thumb is up. */
    val activeIntervalMs: Long = 100,
    /** A face is there and nothing is happening. */
    val watchingIntervalMs: Long = 250,
    /** Nobody in front of the camera. */
    val nobodyIntervalMs: Long = 500,
    /** How long after the last sign of a gesture the full rate is kept up. */
    val activeHoldMs: Long = 1_500,
    /** Without a face for this long, nobody is there. */
    val nobodyAfterMs: Long = 3_000,
    /** The hand model runs this often while no thumb has been seen; it is the slower of the two. */
    val handIntervalMs: Long = 1_000,
    /** A thumbs-up score from this far back still stands in for a frame the hand model skipped. */
    val thumbCarryMs: Long = 300,
)

/**
 * Decides which frames are worth analysing. Running both models on ten frames a second kept
 * more than one core busy and tripled the phone's power draw, nearly all of it spent watching
 * a face do nothing. So the face is looked at a few times a second, which is enough to time a
 * long blink, and the full rate is kept for the second or so around a gesture that needs it:
 * after one wink, to catch the second, and while a thumb is up. Ordinary blinks don't count as
 * the start of anything; people blink every few seconds.
 *
 * The hand model only ever runs on a frame the face model runs on, so every frame the
 * interpreter gets has fresh eyes.
 */
class AnalysisPacer(private val config: PacerConfig = PacerConfig()) {
    private var lastFaceRunMs = Long.MIN_VALUE / 2
    private var lastHandRunMs = Long.MIN_VALUE / 2
    private var lastActivityMs = Long.MIN_VALUE / 2
    private var lastFaceSeenMs = Long.MIN_VALUE / 2
    private var lastThumbMs = Long.MIN_VALUE / 2
    private var lastThumbScore: Float? = null

    /** Whether the frame at [nowMs] should go through the face model. */
    fun wantsFace(nowMs: Long): Boolean = nowMs - lastFaceRunMs >= faceIntervalMs(nowMs)

    /** Whether a frame that is being analysed should go through the hand model too. */
    fun wantsHand(nowMs: Long): Boolean =
        nowMs - lastHandRunMs >= if (thumbRecently(nowMs)) config.activeIntervalMs else config.handIntervalMs

    /** The face model ran on the frame at [nowMs]. [winking]: the interpreter took it for a wink. */
    fun onFace(nowMs: Long, faceSeen: Boolean, winking: Boolean) {
        lastFaceRunMs = nowMs
        if (faceSeen) lastFaceSeenMs = nowMs
        if (winking) lastActivityMs = nowMs
    }

    /**
     * What the hand model made of the frame at [nowMs], if it ran: [thumbUp] is then its
     * thumbs-up score, null without one. Returns the score to give the interpreter: the fresh
     * one, or a recent one for a frame the hand model sat out.
     */
    fun onHand(nowMs: Long, handRan: Boolean, thumbUp: Float?): Float? {
        if (handRan) {
            lastHandRunMs = nowMs
            lastThumbScore = thumbUp
            if (thumbUp != null) {
                lastThumbMs = nowMs
                lastActivityMs = nowMs
            }
            return thumbUp
        }
        return lastThumbScore.takeIf { nowMs - lastThumbMs <= config.thumbCarryMs }
    }

    private fun faceIntervalMs(nowMs: Long): Long = when {
        nowMs - lastActivityMs <= config.activeHoldMs -> config.activeIntervalMs
        nowMs - lastFaceSeenMs <= config.nobodyAfterMs -> config.watchingIntervalMs
        else -> config.nobodyIntervalMs
    }

    private fun thumbRecently(nowMs: Long) = nowMs - lastThumbMs <= config.activeHoldMs
}
