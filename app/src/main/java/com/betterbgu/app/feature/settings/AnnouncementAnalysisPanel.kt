package com.betterbgu.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.betterbgu.app.core.notifications.PredictionTotals
import com.betterbgu.app.ui.theme.BidiText
import java.text.DateFormat
import java.util.Date

@Composable
internal fun AnnouncementAnalysisPanel(viewModel: SettingsViewModel) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Hide sync analysis" else "Announcement sync analysis")
    }
    if (!expanded) return
    val analysis by viewModel.announcementAnalysis.collectAsState(initial = null)
    val courses by viewModel.announcementCourses.collectAsState(initial = null)
    val report = analysis ?: return
    val names = courses?.associate { it.id to it.fullname } ?: return
    var confirm by rememberSaveable { mutableStateOf(false) }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Reset analysis?") },
            text = { Text("The next full check will establish a new baseline. Recent checks will stay available.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.resetAnnouncementAnalysis()
                    confirm = false
                }) { Text("Reset") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "All selected courses still get full checks. A miss means that relying on Moodle totals would have skipped a change.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (report.courses.isEmpty()) {
            Text("Waiting for a successful background check.")
            return@Column
        }
        val results = report.courses.values
        val totals = results.fold(PredictionTotals()) { sum, course -> sum + course.totals }
        Text("Since ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(report.started))}")
        Text("Unread counts available for ${results.count { it.last.hasTracking }} of ${results.size} courses")
        Text("${report.batches} comparable runs", style = MaterialTheme.typography.titleSmall)
        AnalysisNumbers(totals, report.batches)
        Text("Course breakdown", style = MaterialTheme.typography.titleSmall)
        report.courses.entries.sortedBy { names[it.key] }.forEach { (id, stats) ->
            ExpressiveRowCard(ExpressiveRowPosition.SINGLE) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    BidiText(text = names[id] ?: "Unavailable course", style = MaterialTheme.typography.titleSmall)
                    Text(when {
                        stats.last.hasTracking -> "Moodle unread count: ${stats.last.unread}"
                        stats.last.tracked == false -> "Moodle tracking off"
                        else -> "Moodle unread count unavailable"
                    }, style = MaterialTheme.typography.bodySmall)
                    AnalysisNumbers(stats.totals)
                }
            }
        }
        TextButton(onClick = { confirm = true }) { Text("Reset statistics") }
    }
}

@Composable
private fun AnalysisNumbers(totals: PredictionTotals, batches: Int = 0) {
    val style = MaterialTheme.typography.bodySmall
    if (totals.checks == 0) {
        Text("Baseline saved. Waiting for the next check.", style = style)
        return
    }
    val requests = totals.pages + batches
    Text("${totals.checks} course checks · ${totals.saved} of $requests requests potentially saved", style = style)
    Text("Announcements · ${totals.posts - totals.missedPosts} detected · ${totals.missedPosts} missed", style = style)
    Text(
        if (totals.replies == 0) "No new replies yet to assess reliability."
        else "Replies · ${totals.replies - totals.missedReplies} detected · ${totals.missedReplies} missed",
        style = style,
    )
}
