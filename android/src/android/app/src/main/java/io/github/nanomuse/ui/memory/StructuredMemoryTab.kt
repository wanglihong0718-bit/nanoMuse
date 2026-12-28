package io.github.nanomuse.ui.memory

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import com.openminis.app.data.repository.MemoryRepository
import io.github.nanomuse.server.AppServerCredentialStore
import io.github.nanomuse.server.AppServerMemoryClient
import io.github.nanomuse.server.AppServerMemoryResult
import io.github.nanomuse.server.StructuredMemoryChange
import io.github.nanomuse.server.StructuredMemoryItem
import io.github.nanomuse.ui.theme.ChatColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun MemoryTab(
    header: @Composable () -> Unit,
    memoryRepository: MemoryRepository?,
    onConfigureServer: () -> Unit,
    bottomInset: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val credentialStore = remember(context.applicationContext) {
        AppServerCredentialStore(context.applicationContext)
    }
    var credentials by remember { mutableStateOf<AppServerCredentialStore.Credentials?>(null) }
    var credentialsLoaded by remember { mutableStateOf(false) }

    LaunchedEffect(lifecycleOwner, credentialStore) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            credentials = runCatching {
                withContext(Dispatchers.IO) { credentialStore.load() }
            }.getOrNull()
            credentialsLoaded = true
        }
    }

    if (!credentialsLoaded) {
        Column(Modifier.fillMaxSize().background(ChatColors.background)) {
            header()
            Text(
                text = stringResource(R.string.nm_memory_loading),
                modifier = Modifier.padding(20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else if (credentials == null) {
        FileMemoryTab(
            header = header,
            memoryRepository = memoryRepository,
            onConfigureServer = onConfigureServer,
            bottomInset = bottomInset,
        )
    } else {
        StructuredMemoryTab(
            header = header,
            credentials = credentials!!,
            onConfigureServer = onConfigureServer,
            bottomInset = bottomInset,
        )
    }
}

@Composable
private fun StructuredMemoryTab(
    header: @Composable () -> Unit,
    credentials: AppServerCredentialStore.Credentials,
    onConfigureServer: () -> Unit,
    bottomInset: androidx.compose.ui.unit.Dp,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val client = remember { AppServerMemoryClient() }
    var memories by remember { mutableStateOf<List<StructuredMemoryItem>?>(null) }
    var changes by remember { mutableStateOf<List<StructuredMemoryChange>?>(null) }
    var showHistory by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingForget by remember { mutableStateOf<StructuredMemoryItem?>(null) }
    var actionMessage by remember { mutableStateOf<String?>(null) }
    var editingMemory by remember { mutableStateOf<StructuredMemoryItem?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var editorContent by remember { mutableStateOf("") }
    var editorCategory by remember { mutableStateOf("profile") }
    var tidyPreview by remember { mutableStateOf<io.github.nanomuse.server.StructuredMemoryTidyReport?>(null) }

    suspend fun refresh() {
        loading = true
        error = null
        val result = client.list(credentials.baseUrl, credentials.token)
        when (result) {
            is AppServerMemoryResult.Success -> memories = result.value
            is AppServerMemoryResult.Failure -> {
                error = when (result.message) {
                    "token" -> context.getString(R.string.nm_memory_server_token_error)
                    "auth" -> context.getString(R.string.nm_memory_server_auth_error)
                    "https" -> context.getString(R.string.nm_memory_server_https_error)
                    "url" -> context.getString(R.string.nm_memory_server_url_error)
                    else -> context.getString(R.string.nm_memory_server_connection_error)
                }
            }
        }
        if (showHistory) {
            when (val history = client.changes(credentials.baseUrl, credentials.token)) {
                is AppServerMemoryResult.Success -> changes = history.value
                is AppServerMemoryResult.Failure -> if (error == null) {
                    error = context.getString(R.string.nm_memory_history_load_error)
                }
            }
        }
        loading = false
    }

    LaunchedEffect(lifecycleOwner, credentials.baseUrl, credentials.token, showHistory) {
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
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.nm_memory_structured_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.nm_memory_server_source),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { scope.launch { refresh() } }, enabled = !loading) {
                Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.nm_memory_refresh))
            }
            IconButton(onClick = {
                editingMemory = null
                editorContent = ""
                editorCategory = "profile"
                showEditor = true
            }) {
                Icon(Icons.Outlined.Add, contentDescription = stringResource(R.string.nm_memory_add))
            }
            if ((memories?.size ?: 0) >= 2) {
                IconButton(onClick = {
                    scope.launch {
                        when (val preview = client.previewTidy(credentials.baseUrl, credentials.token)) {
                            is AppServerMemoryResult.Success -> {
                                if (preview.value.plannedCount == 0) {
                                    actionMessage = context.getString(R.string.nm_memory_tidy_nothing)
                                } else tidyPreview = preview.value
                            }
                            is AppServerMemoryResult.Failure -> error = context.getString(R.string.nm_memory_mutation_error)
                        }
                    }
                }, enabled = !loading) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = stringResource(R.string.nm_memory_tidy))
                }
            }
            TextButton(onClick = onConfigureServer) {
                Text(stringResource(R.string.nm_memory_server_settings))
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextButton(onClick = {
                showHistory = false
                scope.launch { refresh() }
            }) { Text(stringResource(R.string.nm_memory_records)) }
            TextButton(onClick = {
                showHistory = true
                scope.launch { refresh() }
            }) { Text(stringResource(R.string.nm_memory_history)) }
        }

        if (error != null) {
            Text(
                text = error.orEmpty(),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (actionMessage != null) {
            Text(
                text = actionMessage.orEmpty(),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (loading && memories == null && !showHistory) {
            Text(stringResource(R.string.nm_memory_loading), modifier = Modifier.padding(20.dp))
        } else if (showHistory) {
            val rows = changes.orEmpty()
            if (rows.isEmpty() && !loading) {
                Text(
                    text = stringResource(R.string.nm_memory_history_empty),
                    modifier = Modifier.padding(20.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomInset + 104.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(rows, key = { it.id }) { change ->
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                Text(
                                    text = change.action,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (change.reason.isNotBlank()) {
                                    Text(change.reason, style = MaterialTheme.typography.bodySmall)
                                }
                                Text(
                                    text = listOf(change.at, if (change.restored) context.getString(R.string.nm_memory_restored) else "").filter { it.isNotBlank() }.joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (!change.restored) {
                                    TextButton(onClick = {
                                        scope.launch {
                                            when (client.restore(credentials.baseUrl, credentials.token, change.id)) {
                                                is AppServerMemoryResult.Success -> {
                                                    actionMessage = context.getString(R.string.nm_memory_restore_success)
                                                    refresh()
                                                }
                                                is AppServerMemoryResult.Failure -> error = context.getString(R.string.nm_memory_mutation_error)
                                            }
                                        }
                                    }) { Text(stringResource(R.string.nm_memory_undo)) }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val grouped = memories.orEmpty().groupBy { it.category }.toSortedMap()
            if (grouped.isEmpty() && !loading && error == null) {
                Text(
                    text = stringResource(R.string.nm_memory_structured_empty),
                    modifier = Modifier.padding(20.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomInset + 104.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    grouped.forEach { (category, itemsInCategory) ->
                        item(key = "category:$category") {
                            Text(
                                text = categoryLabel(category),
                                modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        items(itemsInCategory, key = { it.id }) { item ->
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                    Row(verticalAlignment = Alignment.Top) {
                                        Text(
                                            text = item.content,
                                            modifier = Modifier.weight(1f),
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        IconButton(onClick = {
                                            editingMemory = item
                                            editorContent = item.content
                                            editorCategory = item.category
                                            showEditor = true
                                        }) {
                                            Icon(
                                                Icons.Outlined.Edit,
                                                contentDescription = stringResource(R.string.nm_memory_edit),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        IconButton(onClick = { pendingForget = item }) {
                                            Icon(
                                                Icons.Outlined.DeleteOutline,
                                                contentDescription = stringResource(R.string.nm_memory_forget),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    Text(
                                        text = listOf(
                                            item.source.takeIf { it.isNotBlank() }?.let { context.getString(R.string.nm_memory_source_format, it) },
                                            item.updatedAt.takeIf { it.isNotBlank() } ?: item.createdAt.takeIf { it.isNotBlank() },
                                        ).filterNotNull().joinToString(" · "),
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
    }

    if (showEditor) {
        AlertDialog(
            onDismissRequest = { showEditor = false },
            title = {
                Text(stringResource(if (editingMemory == null) R.string.nm_memory_add_title else R.string.nm_memory_edit_title))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = editorContent,
                        onValueChange = { editorContent = it },
                        label = { Text(stringResource(R.string.nm_memory_content)) },
                        minLines = 3,
                        maxLines = 6,
                    )
                    OutlinedTextField(
                        value = editorCategory,
                        onValueChange = { editorCategory = it },
                        label = { Text(stringResource(R.string.nm_memory_category)) },
                        singleLine = true,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditor = false }) {
                    Text(stringResource(R.string.nm_memory_cancel))
                }
            },
            confirmButton = {
                TextButton(
                    enabled = editorContent.isNotBlank() && editorCategory.isNotBlank() && !loading,
                    onClick = {
                        scope.launch {
                            loading = true
                            val result = if (editingMemory == null) {
                                client.add(credentials.baseUrl, credentials.token, editorContent, editorCategory)
                            } else {
                                client.update(credentials.baseUrl, credentials.token, editingMemory!!.id, editorContent, editorCategory)
                            }
                            loading = false
                            when (result) {
                                is AppServerMemoryResult.Success -> {
                                    showEditor = false
                                    actionMessage = context.getString(
                                        if (editingMemory == null) R.string.nm_memory_add_success else R.string.nm_memory_edit_success,
                                    )
                                    editingMemory = null
                                    refresh()
                                }
                                is AppServerMemoryResult.Failure -> error = context.getString(R.string.nm_memory_mutation_error)
                            }
                        }
                    },
                ) { Text(stringResource(R.string.nm_memory_save)) }
            },
        )
    }

    val preview = tidyPreview
    if (preview != null) {
        AlertDialog(
            onDismissRequest = { tidyPreview = null },
            title = { Text(stringResource(R.string.nm_memory_tidy_preview_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.nm_memory_tidy_preview_summary, preview.plannedMergeCount, preview.plannedDropCount))
                    preview.previewLines.take(5).forEach { line ->
                        Text("• $line", style = MaterialTheme.typography.bodySmall)
                    }
                    if (preview.previewLines.size > 5) {
                        Text(stringResource(R.string.nm_memory_tidy_more, preview.previewLines.size - 5), style = MaterialTheme.typography.labelSmall)
                    }
                    Text(stringResource(R.string.nm_memory_tidy_undo_note), style = MaterialTheme.typography.bodySmall)
                }
            },
            dismissButton = {
                TextButton(onClick = { tidyPreview = null }) { Text(stringResource(R.string.nm_memory_cancel)) }
            },
            confirmButton = {
                TextButton(onClick = {
                    tidyPreview = null
                    scope.launch {
                        loading = true
                        when (val result = client.tidy(credentials.baseUrl, credentials.token)) {
                            is AppServerMemoryResult.Success -> {
                                actionMessage = context.getString(
                                    R.string.nm_memory_tidy_done,
                                    result.value.mergedCount,
                                    result.value.droppedCount,
                                )
                                showHistory = true
                                refresh()
                            }
                            is AppServerMemoryResult.Failure -> error = context.getString(R.string.nm_memory_mutation_error)
                        }
                        loading = false
                    }
                }) { Text(stringResource(R.string.nm_memory_tidy_apply)) }
            },
        )
    }

    val forgetting = pendingForget
    if (forgetting != null) {
        AlertDialog(
            onDismissRequest = { pendingForget = null },
            title = { Text(stringResource(R.string.nm_memory_forget_title)) },
            text = { Text(stringResource(R.string.nm_memory_forget_confirm, forgetting.content)) },
            dismissButton = {
                TextButton(onClick = { pendingForget = null }) {
                    Text(stringResource(R.string.nm_memory_cancel))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingForget = null
                    scope.launch {
                        when (client.forget(credentials.baseUrl, credentials.token, forgetting.id)) {
                            is AppServerMemoryResult.Success -> {
                                actionMessage = context.getString(R.string.nm_memory_forget_success)
                                showHistory = true
                                refresh()
                            }
                            is AppServerMemoryResult.Failure -> error = context.getString(R.string.nm_memory_mutation_error)
                        }
                    }
                }) { Text(stringResource(R.string.nm_memory_forget)) }
            },
        )
    }
}

@Composable
private fun categoryLabel(category: String): String = when (category) {
    "profile" -> stringResource(R.string.nm_memory_category_profile)
    "preference" -> stringResource(R.string.nm_memory_category_preference)
    "people" -> stringResource(R.string.nm_memory_category_people)
    "routine" -> stringResource(R.string.nm_memory_category_routine)
    "constraint" -> stringResource(R.string.nm_memory_category_constraint)
    "general" -> stringResource(R.string.nm_memory_category_general)
    "approval_feedback" -> stringResource(R.string.nm_memory_category_approval_feedback)
    else -> category
}
