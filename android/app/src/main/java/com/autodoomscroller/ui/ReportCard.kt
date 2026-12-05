package com.autodoomscroller.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.autodoomscroller.AppGraph
import com.autodoomscroller.data.Report
import java.time.LocalDate
import java.time.ZoneId

/** What happened on the feed today and over the last week, in a few lines. */
@Composable
fun ReportCard() {
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val sinceToday = remember(today) { today.atStartOfDay(zone).toInstant().toEpochMilli() }
    val sinceWeek = remember(today) { today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli() }
    val day by remember(sinceToday) { AppGraph.reelRepository.observeReport(sinceToday) }
        .collectAsStateWithLifecycle(initialValue = null)
    val week by remember(sinceWeek) { AppGraph.reelRepository.observeReport(sinceWeek) }
        .collectAsStateWithLifecycle(initialValue = null)

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Report", style = MaterialTheme.typography.titleMedium)
            Period("Today", day, creators = false)
            Period("Last 7 days", week, creators = true)
        }
    }
}

@Composable
private fun Period(title: String, report: Report?, creators: Boolean) {
    Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
    if (report == null || report.reels == 0) {
        Text("Nothing watched yet.", style = MaterialTheme.typography.bodySmall)
        return
    }
    reportLines(report, creators).forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
}

/** The report in words. Lines about Auto mode, ad skip and creators appear only when there is something to say. */
internal fun reportLines(report: Report, creators: Boolean): List<String> = buildList {
    add("${report.reels} reels in ${report.minutes} min")
    add("You skipped ${report.skippedByUser} and gave ${report.watched} a chance")
    if (report.skippedForUser > 0) {
        val back = if (report.takenBack > 0) ", ${report.takenBack} taken back" else ""
        val share = report.shareTakenOver?.let { ": ${(it * 100).toInt()}% of the skipping" }.orEmpty()
        add("Auto mode skipped ${report.skippedForUser} for you$back$share")
    }
    if (report.adsSkipped > 0) add("Skip ads passed ${report.adsSkipped} ads")
    if (creators && report.mostWatched.isNotEmpty()) add("Most watched: ${report.mostWatched.joinToString()}")
    if (creators && report.mostSkipped.isNotEmpty()) add("Most skipped: ${report.mostSkipped.joinToString()}")
}
