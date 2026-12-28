package io.github.nanomuse.ui.today

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.openminis.app.R
import io.github.nanomuse.server.AppServerCredentialStore
import io.github.nanomuse.server.AppServerTodayClient
import io.github.nanomuse.server.AppServerTodayResult
import io.github.nanomuse.server.TodayReminder
import io.github.nanomuse.server.TodaySnapshot
import io.github.nanomuse.ui.theme.ChatColors
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun parseTaskDueAt(value: String, zone: ZoneId = ZoneId.systemDefault()): ZonedDateTime? {
    return runCatching { OffsetDateTime.parse(value).atZoneSameInstant(zone) }.getOrNull()
        ?: runCatching { LocalDate.parse(value).atTime(9, 0).atZone(zone) }.getOrNull()
}

internal fun taskDueAtLabel(
    value: String,
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
): String {
    return parseTaskDueAt(value, zone)?.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", locale)) ?: value
}

internal fun taskDueAtISO8601(
    date: LocalDate,
    time: LocalTime,
    zone: ZoneId = ZoneId.systemDefault(),
): String = date.atTime(time).atZone(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

@Composable
fun TodayTab(
    header: @Composable () -> Unit,
    onConfigureServer: () -> Unit,
    onOpenGoals: () -> Unit,
    onCreateReminder: () -> Unit,
    bottomInset: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val store = remember(context.applicationContext) { AppServerCredentialStore(context.applicationContext) }
    var credentials by remember { mutableStateOf<AppServerCredentialStore.Credentials?>(null) }
    var credentialsLoaded by remember { mutableStateOf(false) }

    LaunchedEffect(lifecycleOwner, store) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            credentials = runCatching { withContext(Dispatchers.IO) { store.load() } }.getOrNull()
            credentialsLoaded = true
        }
    }

    if (!credentialsLoaded) {
        Column(Modifier.fillMaxSize().background(ChatColors.background)) {
            header()
            Text(stringResource(R.string.nm_today_loading), Modifier.padding(20.dp))
        }
    } else if (credentials == null) {
        Column(Modifier.fillMaxSize().background(ChatColors.background)) {
            header()
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.nm_today_connect_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.nm_today_connect_body), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = onConfigureServer) { Text(stringResource(R.string.nm_today_connect_button)) }
            }
        }
    } else {
        ConnectedTodayTab(
            header = header,
            credentials = credentials!!,
            onConfigureServer = onConfigureServer,
            onOpenGoals = onOpenGoals,
            onCreateReminder = onCreateReminder,
            bottomInset = bottomInset,
        )
    }
}

@Composable
private fun ConnectedTodayTab(
    header: @Composable () -> Unit,
    credentials: AppServerCredentialStore.Credentials,
    onConfigureServer: () -> Unit,
    onOpenGoals: () -> Unit,
    onCreateReminder: () -> Unit,
    bottomInset: androidx.compose.ui.unit.Dp,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val client = remember { AppServerTodayClient() }
    var snapshot by remember { mutableStateOf<TodaySnapshot?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingCancel by remember { mutableStateOf<TodayReminder?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var taskDraft by remember { mutableStateOf("") }
    var pendingEditTask by remember { mutableStateOf<io.github.nanomuse.server.TodayTask?>(null) }
    var pendingDeleteTask by remember { mutableStateOf<io.github.nanomuse.server.TodayTask?>(null) }
    var taskEditDraft by remember { mutableStateOf("") }
    var taskEditDueAt by remember { mutableStateOf("") }
    var taskEditPriority by remember { mutableStateOf("normal") }
    var taskPriorityMenuExpanded by remember { mutableStateOf(false) }

    suspend fun refresh() {
        loading = true
        error = null
        when (val result = client.load(credentials.baseUrl, credentials.token)) {
            is AppServerTodayResult.Success -> snapshot = result.value
            is AppServerTodayResult.Failure -> {
                error = when (result.reason) {
                    "token" -> context.getString(R.string.nm_today_token_error)
                    "auth" -> context.getString(R.string.nm_today_auth_error)
                    "https" -> context.getString(R.string.nm_today_https_error)
                    "url" -> context.getString(R.string.nm_today_url_error)
                    else -> context.getString(R.string.nm_today_connection_error)
                }
            }
        }
        loading = false
    }

    LaunchedEffect(lifecycleOwner, credentials.baseUrl, credentials.token) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            refresh()
            while (true) {
                delay(60_000)
                refresh()
            }
        }
    }

    Column(Modifier.fillMaxSize().background(ChatColors.background)) {
        header()
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.nm_today_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(snapshot?.date.orEmpty(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { scope.launch { refresh() } }, enabled = !loading) {
                Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.nm_today_refresh))
            }
            TextButton(onClick = onCreateReminder) { Text(stringResource(R.string.nm_today_add_reminder)) }
            TextButton(onClick = onConfigureServer) { Text(stringResource(R.string.nm_today_server)) }
        }
        if (error != null) Text(error.orEmpty(), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error)
        if (notice != null) Text(notice.orEmpty(), Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.primary)
        if (snapshot == null && loading) {
            Text(stringResource(R.string.nm_today_loading), Modifier.padding(20.dp))
        } else if (snapshot != null) {
            val data = snapshot!!
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomInset + 104.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    SectionTitle(stringResource(R.string.nm_today_tasks), data.tasks.count { it.status == "open" })
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = taskDraft,
                            onValueChange = { taskDraft = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text(stringResource(R.string.nm_today_task_hint)) },
                        )
                        TextButton(
                            enabled = taskDraft.isNotBlank(),
                            onClick = {
                                val title = taskDraft.trim()
                                scope.launch {
                                    when (client.createTask(credentials.baseUrl, credentials.token, title)) {
                                        is AppServerTodayResult.Success -> { taskDraft = ""; refresh() }
                                        is AppServerTodayResult.Failure -> error = context.getString(R.string.nm_today_action_error)
                                    }
                                }
                            },
                        ) { Text(stringResource(R.string.nm_today_task_add)) }
                    }
                }
                if (data.tasks.isEmpty()) {
                    item { Text(stringResource(R.string.nm_today_no_tasks), Modifier.padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                } else {
                    items(data.tasks, key = { "task:${it.id}" }) { task ->
                        val dueLabel = if (!task.dueAt.isNullOrBlank()) stringResource(R.string.nm_today_task_due_short) + ": " + taskDueAtLabel(task.dueAt) else null
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = task.status == "done",
                                    onCheckedChange = { checked ->
                                        scope.launch {
                                            when (client.setTaskStatus(credentials.baseUrl, credentials.token, task.id, if (checked) "done" else "open")) {
                                                is AppServerTodayResult.Success -> refresh()
                                                is AppServerTodayResult.Failure -> error = context.getString(R.string.nm_today_action_error)
                                            }
                                        }
                                    },
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(task.title, fontWeight = FontWeight.Medium)
                                    if (task.description.isNotBlank()) Text(task.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        listOfNotNull(dueLabel, stringResource(when (task.priority) { "low" -> R.string.nm_today_priority_low; "high" -> R.string.nm_today_priority_high; else -> R.string.nm_today_priority_normal })).joinToString(" · "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(onClick = {
                                    pendingEditTask = task
                                    taskEditDraft = task.title
                                    taskEditDueAt = task.dueAt.orEmpty()
                                    taskEditPriority = task.priority
                                }) { Text(stringResource(R.string.nm_today_edit_task)) }
                                TextButton(onClick = { pendingDeleteTask = task }) {
                                    Text(stringResource(R.string.nm_today_delete_task))
                                }
                            }
                        }
                    }
                }

                item {
                    SectionTitle(stringResource(R.string.nm_today_agenda), data.events.size)
                }
                if (!data.calendarError.isNullOrBlank()) {
                    item {
                        Text(data.calendarError.orEmpty(), Modifier.padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
                items(data.calendarErrors, key = { it }) { message ->
                    Text(message, Modifier.padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (!data.calendarConfigured) {
                    item {
                        Text(stringResource(R.string.nm_today_calendar_not_connected), Modifier.padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                } else if (data.events.isEmpty()) {
                    item {
                        Text(stringResource(R.string.nm_today_no_events), Modifier.padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    items(data.events, key = { "event:${it.id}:${it.start}" }) { event ->
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(event.title, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (event.allDay) stringResource(R.string.nm_today_all_day) else "${clock(event.start)} – ${clock(event.end)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                if (event.location.isNotBlank()) Text(event.location, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (event.calendar.isNotBlank()) Text(event.calendar, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                item { SectionTitle(stringResource(R.string.nm_today_reminders), data.reminders.count { it.status == "active" }) }
                val activeReminders = data.reminders.filter { it.status == "active" }
                if (activeReminders.isEmpty()) {
                    item { Text(stringResource(R.string.nm_today_no_reminders), Modifier.padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                } else {
                    items(activeReminders, key = { "reminder:${it.id}" }) { reminder ->
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(reminder.text, fontWeight = FontWeight.SemiBold)
                                Text(
                                    listOf(
                                        reminder.nextAt?.let { todayClockLabel(it, reminder.timezone) },
                                        reminder.repeat.takeIf { it.isNotBlank() },
                                        reminder.timezone?.takeIf { it.isNotBlank() },
                                        if (reminder.kind == "task") context.getString(R.string.nm_today_routine) else context.getString(R.string.nm_today_reminder),
                                    ).filterNotNull().joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = {
                                        scope.launch {
                                            when (client.fire(credentials.baseUrl, credentials.token, reminder.id)) {
                                                is AppServerTodayResult.Success -> { notice = context.getString(R.string.nm_today_fire_success); refresh() }
                                                is AppServerTodayResult.Failure -> error = context.getString(R.string.nm_today_action_error)
                                            }
                                        }
                                    }) { Text(stringResource(R.string.nm_today_run_now)) }
                                    TextButton(onClick = { pendingCancel = reminder }) { Text(stringResource(R.string.nm_today_cancel)) }
                                }
                            }
                        }
                    }
                }

                if (data.followups.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.nm_today_followups), data.followups.size) }
                    items(data.followups, key = { "followup:${it.id}" }) { followup ->
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(followup.title.ifBlank { followup.kind }, fontWeight = FontWeight.SemiBold)
                                if (followup.detail.isNotBlank()) Text(followup.detail, style = MaterialTheme.typography.bodySmall)
                                Text(listOf(followup.kind, followup.due?.let { clock(it) }).filterNotNull().joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                item { SectionTitle(stringResource(R.string.nm_today_goal_next), data.goals.size) }
                if (data.goals.isEmpty()) {
                    item { Text(stringResource(R.string.nm_today_no_goals), Modifier.padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                } else {
                    items(data.goals, key = { "goal:${it.id}" }) { goal ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = onOpenGoals,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(goal.title, fontWeight = FontWeight.SemiBold)
                                goal.nextStep?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                Text(
                                    listOf(goal.due, "${goal.done}/${goal.total}").filterNotNull().joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (goal.overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                if (data.checkIns.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.nm_today_check_ins), data.checkIns.size) }
                    items(data.checkIns, key = { "checkin:${it.goalId}:${it.at}" }) { checkIn ->
                        Card(modifier = Modifier.fillMaxWidth(), onClick = onOpenGoals, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.padding(14.dp)) {
                                Text(checkIn.title, fontWeight = FontWeight.SemiBold)
                                Text(
                                    listOfNotNull(
                                        todayClockLabel(checkIn.at, checkIn.timezone),
                                        checkIn.cadence,
                                        checkIn.timezone,
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val editingTask = pendingEditTask
    if (editingTask != null) {
        AlertDialog(
            onDismissRequest = { pendingEditTask = null },
            title = { Text(stringResource(R.string.nm_today_edit_task_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = taskEditDraft, onValueChange = { taskEditDraft = it }, singleLine = true, label = { Text(stringResource(R.string.nm_today_task_title)) })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            val initial = parseTaskDueAt(taskEditDueAt) ?: ZonedDateTime.now()
                            DatePickerDialog(
                                context,
                                { _, year, month, day ->
                                    val selectedDate = LocalDate.of(year, month + 1, day)
                                    TimePickerDialog(
                                        context,
                                        { _, hour, minute ->
                                            taskEditDueAt = taskDueAtISO8601(selectedDate, LocalTime.of(hour, minute))
                                        },
                                        initial.hour,
                                        initial.minute,
                                        true,
                                    ).show()
                                },
                                initial.year,
                                initial.monthValue - 1,
                                initial.dayOfMonth,
                            ).show()
                        }) {
                            Text(if (taskEditDueAt.isBlank()) stringResource(R.string.nm_today_task_due_at) else taskDueAtLabel(taskEditDueAt))
                        }
                        if (taskEditDueAt.isNotBlank()) {
                            TextButton(onClick = { taskEditDueAt = "" }) {
                                Text(stringResource(R.string.nm_today_task_due_clear))
                            }
                        }
                    }
                    androidx.compose.foundation.layout.Box {
                        TextButton(onClick = { taskPriorityMenuExpanded = true }) { Text(stringResource(R.string.nm_today_task_priority) + ": " + stringResource(when (taskEditPriority) { "low" -> R.string.nm_today_priority_low; "high" -> R.string.nm_today_priority_high; else -> R.string.nm_today_priority_normal })) }
                        DropdownMenu(expanded = taskPriorityMenuExpanded, onDismissRequest = { taskPriorityMenuExpanded = false }) {
                            listOf("low", "normal", "high").forEach { value ->
                                DropdownMenuItem(text = { Text(stringResource(when (value) { "low" -> R.string.nm_today_priority_low; "high" -> R.string.nm_today_priority_high; else -> R.string.nm_today_priority_normal })) }, onClick = { taskEditPriority = value; taskPriorityMenuExpanded = false })
                            }
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingEditTask = null }) {
                    Text(stringResource(R.string.nm_today_cancel))
                }
            },
            confirmButton = {
                TextButton(
                    enabled = taskEditDraft.isNotBlank(),
                    onClick = {
                        val title = taskEditDraft.trim()
                        pendingEditTask = null
                        scope.launch {
                            when (client.updateTaskDetails(credentials.baseUrl, credentials.token, editingTask.id, title, taskEditDueAt.trim(), taskEditPriority)) {
                                is AppServerTodayResult.Success -> refresh()
                                is AppServerTodayResult.Failure -> error = context.getString(R.string.nm_today_action_error)
                            }
                        }
                    },
                ) { Text(stringResource(R.string.nm_today_save_task)) }
            },
        )
    }

    val deletingTask = pendingDeleteTask
    if (deletingTask != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteTask = null },
            title = { Text(stringResource(R.string.nm_today_delete_task_title)) },
            text = { Text(deletingTask.title) },
            dismissButton = {
                TextButton(onClick = { pendingDeleteTask = null }) {
                    Text(stringResource(R.string.nm_today_cancel))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteTask = null
                        scope.launch {
                            when (client.deleteTask(credentials.baseUrl, credentials.token, deletingTask.id)) {
                                is AppServerTodayResult.Success -> refresh()
                                is AppServerTodayResult.Failure -> error = context.getString(R.string.nm_today_action_error)
                            }
                        }
                    },
                ) { Text(stringResource(R.string.nm_today_delete_task)) }
            },
        )
    }

    val cancel = pendingCancel
    if (cancel != null) {
        AlertDialog(
            onDismissRequest = { pendingCancel = null },
            title = { Text(stringResource(R.string.nm_today_cancel_title)) },
            text = { Text(stringResource(R.string.nm_today_cancel_confirm, cancel.text)) },
            dismissButton = { TextButton(onClick = { pendingCancel = null }) { Text(stringResource(R.string.nm_today_keep)) } },
            confirmButton = {
                TextButton(onClick = {
                    pendingCancel = null
                    scope.launch {
                        when (client.cancel(credentials.baseUrl, credentials.token, cancel.id)) {
                            is AppServerTodayResult.Success -> { notice = context.getString(R.string.nm_today_cancel_success); refresh() }
                            is AppServerTodayResult.Failure -> error = context.getString(R.string.nm_today_action_error)
                        }
                    }
                }) { Text(stringResource(R.string.nm_today_cancel)) }
            },
        )
    }
}

@Composable
private fun SectionTitle(title: String, count: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        Text(count.toString(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun todayClockLabel(value: String, timezone: String? = null): String {
    if ('T' !in value) return value
    val zone = timezone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()
    return parseTaskDueAt(value, zone)?.format(DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()))
        ?: value.substringAfter('T').take(5)
}

private fun clock(value: String): String = todayClockLabel(value)
