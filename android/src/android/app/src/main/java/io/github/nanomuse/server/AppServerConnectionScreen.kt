package io.github.nanomuse.server

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppServerConnectionScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val credentialStore = remember(appContext) { AppServerCredentialStore(appContext) }
    val connectionClient = remember { AppServerConnectionClient() }

    var baseUrl by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var hasSavedCredentials by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var isSuccess by remember { mutableStateOf(false) }

    LaunchedEffect(credentialStore) {
        runCatching { withContext(Dispatchers.IO) { credentialStore.load() } }
            .onSuccess { credentials ->
                if (credentials != null) {
                    baseUrl = credentials.baseUrl
                    token = credentials.token
                    hasSavedCredentials = true
                    status = context.getString(R.string.app_server_saved_not_verified)
                }
            }
            .onFailure {
                status = context.getString(R.string.app_server_credential_read_failed)
            }
    }

    fun reasonText(reason: AppServerConnectionResult.Reason): String = when (reason) {
        AppServerConnectionResult.Reason.INVALID_URL -> context.getString(R.string.app_server_invalid_url)
        AppServerConnectionResult.Reason.INSECURE_REMOTE_URL -> context.getString(R.string.app_server_https_required)
        AppServerConnectionResult.Reason.UNREACHABLE -> context.getString(R.string.app_server_unreachable)
        AppServerConnectionResult.Reason.NOT_PERSONAL_AGENT_SERVER -> context.getString(R.string.app_server_wrong_server)
        AppServerConnectionResult.Reason.INVALID_TOKEN -> context.getString(R.string.app_server_invalid_token)
        AppServerConnectionResult.Reason.AUTHENTICATION_DISABLED -> context.getString(R.string.app_server_auth_required)
        AppServerConnectionResult.Reason.SERVER_ERROR -> context.getString(R.string.app_server_server_error)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_server_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.settings_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.app_server_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it; status = null; isSuccess = false },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.app_server_url_label)) },
                placeholder = { Text("https://your-server.example.com") },
                singleLine = true,
                enabled = !checking,
            )
            OutlinedTextField(
                value = token,
                onValueChange = { token = it; status = null; isSuccess = false },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.app_server_token_label)) },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                enabled = !checking,
            )
            Text(
                text = stringResource(R.string.app_server_security_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (status != null) {
                Text(
                    text = status.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isSuccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            Button(
                onClick = {
                    scope.launch {
                        checking = true
                        status = null
                        isSuccess = false
                        val result = connectionClient.check(baseUrl, token)
                        when (result) {
                            is AppServerConnectionResult.Connected -> {
                                val saved = runCatching {
                                    withContext(Dispatchers.IO) {
                                        credentialStore.save(
                                            AppServerCredentialStore.Credentials(baseUrl.trim().trimEnd('/'), token),
                                        )
                                    }
                                }
                                if (saved.isSuccess) {
                                    hasSavedCredentials = true
                                    isSuccess = true
                                    status = context.getString(R.string.app_server_connected_saved)
                                } else {
                                    status = context.getString(R.string.app_server_save_failed)
                                }
                            }
                            is AppServerConnectionResult.Failed -> {
                                status = reasonText(result.reason)
                            }
                        }
                        checking = false
                    }
                },
                enabled = !checking && baseUrl.isNotBlank() && token.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(if (checking) R.string.app_server_checking else R.string.app_server_test_save))
            }
            if (hasSavedCredentials) {
                TextButton(
                    onClick = {
                        scope.launch {
                            checking = true
                            val cleared = runCatching { withContext(Dispatchers.IO) { credentialStore.clear() } }
                            if (cleared.isSuccess) {
                                baseUrl = ""
                                token = ""
                                hasSavedCredentials = false
                                status = context.getString(R.string.app_server_disconnected)
                                isSuccess = true
                            } else {
                                status = context.getString(R.string.app_server_disconnect_failed)
                                isSuccess = false
                            }
                            checking = false
                        }
                    },
                    enabled = !checking,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.app_server_disconnect))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
