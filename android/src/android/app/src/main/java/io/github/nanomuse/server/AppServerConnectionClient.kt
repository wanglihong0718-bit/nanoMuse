package io.github.nanomuse.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

sealed interface AppServerConnectionResult {
    data class Connected(val version: String) : AppServerConnectionResult
    data class Failed(val reason: Reason) : AppServerConnectionResult

    enum class Reason {
        INVALID_URL,
        INSECURE_REMOTE_URL,
        UNREACHABLE,
        NOT_PERSONAL_AGENT_SERVER,
        INVALID_TOKEN,
        AUTHENTICATION_DISABLED,
        SERVER_ERROR,
    }
}

/**
 * Verifies a Python app-server pairing without ever logging or returning the bearer token.
 * Health is checked first without credentials; the protected state endpoint then verifies auth.
 */
class AppServerConnectionClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
) {
    suspend fun check(baseUrl: String, token: String): AppServerConnectionResult =
        withContext(Dispatchers.IO) {
            val normalized = normalizeBaseUrl(baseUrl)
                ?: return@withContext AppServerConnectionResult.Failed(
                    if (isInsecureRemoteUrl(baseUrl)) AppServerConnectionResult.Reason.INSECURE_REMOTE_URL
                    else AppServerConnectionResult.Reason.INVALID_URL,
                )
            if (token.isBlank()) {
                return@withContext AppServerConnectionResult.Failed(
                    AppServerConnectionResult.Reason.INVALID_TOKEN,
                )
            }

            try {
                val healthRequest = Request.Builder()
                    .url("$normalized/api/health")
                    .get()
                    .build()
                val health = http.newCall(healthRequest).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext AppServerConnectionResult.Failed(
                            AppServerConnectionResult.Reason.NOT_PERSONAL_AGENT_SERVER,
                        )
                    }
                    val body = response.body?.string()
                        ?: return@withContext AppServerConnectionResult.Failed(
                            AppServerConnectionResult.Reason.NOT_PERSONAL_AGENT_SERVER,
                        )
                    runCatching { JSONObject(body) }.getOrNull()
                        ?: return@withContext AppServerConnectionResult.Failed(
                            AppServerConnectionResult.Reason.NOT_PERSONAL_AGENT_SERVER,
                        )
                }
                if (!health.optBoolean("ok", false)) {
                    return@withContext AppServerConnectionResult.Failed(
                        AppServerConnectionResult.Reason.NOT_PERSONAL_AGENT_SERVER,
                    )
                }
                if (!health.optBoolean("auth", false)) {
                    return@withContext AppServerConnectionResult.Failed(
                        AppServerConnectionResult.Reason.AUTHENTICATION_DISABLED,
                    )
                }

                val stateRequest = Request.Builder()
                    .url("$normalized/api/state")
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
                http.newCall(stateRequest).execute().use { response ->
                    when {
                        response.code == 401 || response.code == 403 ->
                            AppServerConnectionResult.Failed(
                                AppServerConnectionResult.Reason.INVALID_TOKEN,
                            )
                        response.isSuccessful ->
                            AppServerConnectionResult.Connected(health.optString("version"))
                        else ->
                            AppServerConnectionResult.Failed(
                                AppServerConnectionResult.Reason.SERVER_ERROR,
                            )
                    }
                }
            } catch (_: IOException) {
                AppServerConnectionResult.Failed(
                    AppServerConnectionResult.Reason.UNREACHABLE,
                )
            } catch (_: IllegalArgumentException) {
                AppServerConnectionResult.Failed(
                    AppServerConnectionResult.Reason.INVALID_URL,
                )
            }
        }

    companion object {
        /**
         * HTTPS is required for non-private hosts. Plain HTTP is accepted only for
         * loopback and RFC1918 IPv4 literals on a trusted local network.
         */
        internal fun normalizeBaseUrl(input: String): String? {
            val value = input.trim().trimEnd('/')
            if (value.isEmpty()) return null
            val uri = runCatching { URI(value) }.getOrNull() ?: return null
            if (!uri.isAbsolute || uri.isOpaque || uri.rawUserInfo != null ||
                uri.rawQuery != null || uri.rawFragment != null ||
                (uri.rawPath.orEmpty().isNotEmpty() && uri.rawPath != "/")
            ) return null

            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host ?: return null
            if (scheme != "https" && scheme != "http") return null
            if (uri.port != -1 && uri.port !in 1..65535) return null
            if (scheme == "http" && !isTrustedPrivateHost(host)) return null
            return "$scheme://$host" + if (uri.port == -1) "" else ":${uri.port}"
        }

        private fun isInsecureRemoteUrl(input: String): Boolean {
            val uri = runCatching { URI(input.trim()) }.getOrNull() ?: return false
            val host = uri.host ?: return false
            return uri.scheme.equals("http", ignoreCase = true) && !isTrustedPrivateHost(host)
        }

        private fun isTrustedPrivateHost(host: String): Boolean {
            if (host.equals("localhost", ignoreCase = true)) return true
            val parts = host.split('.')
            if (parts.size != 4) return false
            val octets = IntArray(4)
            for (index in parts.indices) {
                val part = parts[index]
                if (part.isEmpty() || part.length > 3 || part.any { !it.isDigit() }) return false
                val value = part.toIntOrNull() ?: return false
                if (value !in 0..255) return false
                octets[index] = value
            }
            return octets[0] == 10 ||
                (octets[0] == 172 && octets[1] in 16..31) ||
                (octets[0] == 192 && octets[1] == 168) ||
                octets[0] == 127
        }
    }
}
