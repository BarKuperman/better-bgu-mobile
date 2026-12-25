package com.betterbgu.app.feature.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.betterbgu.app.core.notifications.AnnouncementCheck
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun RecentAnnouncementChecks(checks: List<AnnouncementCheck>) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Hide recent checks" else "Recent checks")
    }
    AnimatedVisibility(expanded) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (checks.isEmpty()) Text("No background checks recorded yet.")
            val format = SimpleDateFormat("d MMM HH:mm", Locale.getDefault())
            checks.forEach { check ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(format.format(Date(check.time)), style = MaterialTheme.typography.labelMedium)
                    Text(check.result, style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(
                "Android may delay checks while the device is idle. Times show when each check started.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
