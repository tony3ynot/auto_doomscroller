package com.autodoomscroller.data

import com.autodoomscroller.tracking.ReelLabel

/** The columns of a reel that a report is made from. */
data class ReportRow(
    val creator: String?,
    val isAd: Boolean,
    val label: ReelLabel?,
    val autoSkipped: Boolean,
    val undone: Boolean,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val pausedMs: Long,
)

/**
 * What happened on the feed over some stretch of time: how much was watched, who did the
 * skipping, and the creators at either end. Counts only; the model has no part in it.
 */
data class Report(
    val reels: Int,
    val minutes: Int,
    val skippedByUser: Int,
    val watched: Int,
    /** Reels Auto mode skipped, ads aside. */
    val skippedForUser: Int,
    /** Reels the user came back to after Auto mode skipped them. */
    val takenBack: Int,
    val adsSkipped: Int,
    val mostWatched: List<String>,
    val mostSkipped: List<String>,
) {
    /** Auto mode's share of all the skipping, counting the skips that stood. Null when nobody skipped anything. */
    val shareTakenOver: Float?
        get() {
            val stood = (skippedForUser - takenBack).coerceAtLeast(0)
            val all = stood + skippedByUser
            return if (all == 0) null else stood.toFloat() / all
        }

    companion object {
        private const val CREATORS = 3

        /** A creator needs this many judged reels before their skip share means anything. */
        private const val MIN_JUDGED = 3

        fun of(rows: List<ReportRow>): Report {
            val content = rows.filterNot { it.isAd }
            val judged = content.filter { it.label != null && it.creator != null }.groupBy { it.creator!! }
            return Report(
                reels = content.size,
                minutes = (rows.sumOf { it.endedAtMs - it.startedAtMs - it.pausedMs } / 60_000).toInt(),
                skippedByUser = content.count { it.label == ReelLabel.SKIP },
                watched = content.count { it.label == ReelLabel.WATCH },
                skippedForUser = content.count { it.autoSkipped },
                takenBack = content.count { it.undone },
                adsSkipped = rows.count { it.isAd && it.autoSkipped },
                mostWatched = judged.mapValues { (_, reels) -> reels.count { it.label == ReelLabel.WATCH } }
                    .filterValues { it > 0 }.entries.sortedByDescending { it.value }.take(CREATORS).map { it.key },
                mostSkipped = judged.filterValues { it.size >= MIN_JUDGED }
                    .mapValues { (_, reels) -> reels.count { it.label == ReelLabel.SKIP }.toFloat() / reels.size }
                    .filterValues { it > 0.5f }.entries.sortedByDescending { it.value }.take(CREATORS).map { it.key },
            )
        }
    }
}
