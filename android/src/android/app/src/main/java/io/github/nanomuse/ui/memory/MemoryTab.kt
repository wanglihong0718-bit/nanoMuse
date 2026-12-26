package io.github.nanomuse.ui.memory

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.openminis.app.R
import com.openminis.app.data.repository.MemoryRepository
import com.openminis.app.ui.theme.ChatColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A native, file-backed memory review surface. This intentionally describes the data that
 * Android actually stores (global memory and dated notes); it does not pretend to be the
 * structured/categorized memory API exposed by the companion web client.
 */
@Composable
fun FileMemoryTab(
    header: @Composable () -> Unit,
    memoryRepository: MemoryRepository?,
    onConfigureServer: () -> Unit,
    bottomInset: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var files by remember { mutableStateOf<List<MemoryRepository.MemoryFileInfo>?>(null) }
    var selectedFile by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<MemoryRepository.MemoryFileInfo?>(null) }
    var selectedContent by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(lifecycleOwner, memoryRepository) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            files = withContext(Dispatchers.IO) { memoryRepository?.listAllFiles().orEmpty() }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(ChatColors.background)
    ) {
        header()
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.nm_memory_local_files_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onConfigureServer) {
                Text(stringResource(R.string.nm_memory_connect_server))
            }
        }
        if (memoryRepository == null) {
            Text(
                text = stringResource(R.string.nm_memory_unavailable),
                modifier = Modifier.padding(20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (files == null) {
            Text(
                text = stringResource(R.string.nm_memory_loading),
                modifier = Modifier.padding(20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (files!!.isEmpty()) {
            Text(
                text = stringResource(R.string.nm_memory_empty),
                modifier = Modifier.padding(20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                text = stringResource(R.string.nm_memory_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomInset + 104.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(files!!, key = { it.name }) { file ->
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable {
                            selectedFile = file.name
                            selectedContent = null
                        },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = when (file.name) {
                                        "GLOBAL.md" -> stringResource(R.string.nm_memory_global_title)
                                        "USER.md" -> stringResource(R.string.nm_memory_user_title)
                                        else -> file.name
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = file.preview.ifBlank { stringResource(R.string.nm_memory_no_preview) },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    text = listOf(file.modifiedDate, file.fileSize).filter { it.isNotBlank() }.joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (!file.isGlobal) {
                                IconButton(onClick = { pendingDelete = file }) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = stringResource(R.string.nm_memory_delete_file),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val name = selectedFile
    if (name != null) {
        LaunchedEffect(name, memoryRepository) {
            selectedContent = withContext(Dispatchers.IO) { memoryRepository?.readFile(name).orEmpty() }
        }
        AlertDialog(
            onDismissRequest = { selectedFile = null; selectedContent = null },
            title = { Text(when (name) {
                "GLOBAL.md" -> stringResource(R.string.nm_memory_global_title)
                "USER.md" -> stringResource(R.string.nm_memory_user_title)
                else -> name
            }) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = selectedContent ?: stringResource(R.string.nm_memory_loading),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedFile = null; selectedContent = null }) {
                    Text(stringResource(R.string.nm_memory_close))
                }
            },
        )
    }

    val deleting = pendingDelete
    if (deleting != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.nm_memory_delete_title)) },
            text = { Text(stringResource(R.string.nm_memory_delete_confirm, deleting.name)) },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.nm_memory_cancel))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        val deleted = withContext(Dispatchers.IO) {
                            memoryRepository?.deleteFile(deleting.name) == true
                        }
                        if (deleted) {
                            files = files.orEmpty().filterNot { it.name == deleting.name }
                            Toast.makeText(context, R.string.nm_memory_deleted, Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, R.string.nm_memory_delete_failed, Toast.LENGTH_SHORT).show()
                        }
                    }
                }) {
                    Text(stringResource(R.string.nm_memory_delete))
                }
            },
        )
    }
}
