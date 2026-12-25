package com.betterbgu.app.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.betterbgu.app.core.database.CourseEntity
import com.betterbgu.app.core.settings.AnnouncementNotificationScope
import com.betterbgu.app.core.settings.AppSettings
import com.betterbgu.app.ui.theme.BidiText
import kotlinx.coroutines.launch

internal fun initialSelection(settings: AppSettings, courses: List<CourseEntity>): Set<Long> =
    settings.selectedAnnouncementCourses ?: courses.filter {
        when (settings.announcementNotificationScope) {
            AnnouncementNotificationScope.STARRED -> it.isFavourite
            AnnouncementNotificationScope.IN_PROGRESS -> it.isInProgress
            AnnouncementNotificationScope.SELECTED -> false
        }
    }.map { it.id }.toSet()

@Composable
internal fun AnnouncementCoursePicker(settings: AppSettings, viewModel: SettingsViewModel, close: () -> Unit) {
    val cached by viewModel.announcementCourses.collectAsState(initial = null)
    val courses = cached.orEmpty().filter { it.visible }
    var draft by remember { mutableStateOf<Set<Long>?>(null) }
    val selected = draft ?: initialSelection(settings, courses)
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val filtered = courses.filter { it.fullname.contains(query.trim(), ignoreCase = true) }
    val available = selected.intersect(courses.map { it.id }.toSet())
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Select courses") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, label = { Text("Search courses") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${available.size} selected", Modifier.weight(1f))
                    TextButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            failed = viewModel.refreshAnnouncementCourses().isFailure
                            busy = false
                        }
                    }) { Text("Refresh") }
                }
                if (busy || cached == null) LinearProgressIndicator()
                if (failed) Text("Could not refresh courses. Try again.")
                if (cached != null && !busy && filtered.isEmpty()) {
                    Text(if (courses.isEmpty()) "Refresh to load courses." else "No matching courses")
                }
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    itemsIndexed(filtered, key = { _, item -> item.id }) { i, item ->
                        val checked = item.id in selected
                        val position = when {
                            filtered.size == 1 -> ExpressiveRowPosition.SINGLE
                            i == 0 -> ExpressiveRowPosition.FIRST
                            i == filtered.lastIndex -> ExpressiveRowPosition.LAST
                            else -> ExpressiveRowPosition.MIDDLE
                        }
                        ExpressiveRowCard(position) {
                            Row(
                                Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch) {
                                    draft = if (it) selected + item.id else selected - item.id
                                }.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BidiText(text = item.fullname, modifier = Modifier.weight(1f))
                                Switch(checked, onCheckedChange = null)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = cached != null && !busy, onClick = {
                viewModel.saveSelectedCourses(available)
                close()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}
