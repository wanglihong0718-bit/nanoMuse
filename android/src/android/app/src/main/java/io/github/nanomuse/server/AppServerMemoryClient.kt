package io.github.nanomuse.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class StructuredMemoryItem(
    val id: String,
    val content: String,
    val category: String,
    val createdAt: String,
    val source: String,
    val updatedAt: String,
)

data class StructuredMemoryChange(
    val id: String,
    val at: String,
    val action: String,
    val reason: String,
    val restored: Boolean,
)

data class StructuredMemoryTidyReport(
    val considered: Int,
    val changed: Int,
    val mergedCount: Int,
    val droppedCount: Int,
    val plannedMergeCount: Int,
    val plannedDropCount: Int,
    val plannedCount: Int,
    val previewLines: List<String>,
)

sealed interface AppServerMemoryResult<out T> {
    data class Success<T>(val value: T) : AppServerMemoryResult<T>
    data class Failure(val message: String) : AppServerMemoryResult<Nothing>
}

/** REST client for the Python app server's canonical structured-memory API. */
class AppServerMemoryClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
) {
    suspend fun list(baseUrl: String, token: String): AppServerMemoryResult<List<StructuredMemoryItem>> =
        request(baseUrl, token, "/api/memory") { body ->
            val array = JSONArray(body)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val id = item.optString("id")
                    val content = item.optString("content")
                    if (id.isNotBlank() && content.isNotBlank()) {
                        add(
                            StructuredMemoryItem(
                                id = id,
                                content = content,
                                category = item.optString("category").ifBlank { "general" },
                                createdAt = item.optString("created_at"),
                                source = item.optString("source"),
                                updatedAt = item.optString("updated_at"),
                            ),
                        )
                    }
                }
            }
        }

    suspend fun changes(baseUrl: String, token: String, limit: Int = 30): AppServerMemoryResult<List<StructuredMemoryChange>> =
        request(baseUrl, token, "/api/memory/changes?limit=${limit.coerceIn(1, 200)}") { body ->
            val array = JSONArray(body)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val id = item.optString("id")
                    if (id.isNotBlank()) {
                        add(
                            StructuredMemoryChange(
                                id = id,
                                at = item.optString("at"),
                                action = item.optString("action").ifBlank { "change" },
                                reason = item.optString("reason"),
                                restored = item.optBoolean("restored", false),
                            ),
                        )
                    }
                }
            }
        }

    suspend fun add(
        baseUrl: String,
        token: String,
        content: String,
        category: String,
    ): AppServerMemoryResult<StructuredMemoryItem> {
        val body = JSONObject().put("content", content.trim()).put("category", category)
        return request(baseUrl, token, "/api/memory", method = "POST", body = body) { parseMemoryItem(JSONObject(it)) }
    }

    suspend fun update(
        baseUrl: String,
        token: String,
        id: String,
        content: String,
        category: String,
    ): AppServerMemoryResult<StructuredMemoryItem> {
        val body = JSONObject().put("content", content.trim()).put("category", category)
        return request(
            baseUrl, token, "/api/memory/${encodePathSegment(id)}",
            method = "PATCH", body = body,
        ) { parseMemoryItem(JSONObject(it)) }
    }

    suspend fun previewTidy(baseUrl: String, token: String): AppServerMemoryResult<StructuredMemoryTidyReport> =
        request(baseUrl, token, "/api/memory/tidy?dry_run=1", method = "POST") { parseTidyReport(JSONObject(it)) }

    suspend fun tidy(baseUrl: String, token: String): AppServerMemoryResult<StructuredMemoryTidyReport> =
        request(baseUrl, token, "/api/memory/tidy", method = "POST") { parseTidyReport(JSONObject(it)) }

    private fun parseMemoryItem(item: JSONObject) = StructuredMemoryItem(
        id = item.optString("id"),
        content = item.optString("content"),
        category = item.optString("category").ifBlank { "general" },
        createdAt = item.optString("created_at"),
        source = item.optString("source"),
        updatedAt = item.optString("updated_at"),
    )

    private fun parseTidyReport(report: JSONObject): StructuredMemoryTidyReport {
        val planned = report.optJSONArray("planned") ?: JSONArray()
        val previewLines = report.optJSONArray("lines") ?: JSONArray()
        return StructuredMemoryTidyReport(
            considered = report.optInt("considered"),
            changed = report.optInt("changed"),
            mergedCount = report.optJSONArray("merged")?.length() ?: 0,
            droppedCount = report.optJSONArray("dropped")?.length() ?: 0,
            plannedMergeCount = (0 until planned.length()).count {
                planned.optJSONObject(it)?.optString("op") == "merge"
            },
            plannedDropCount = (0 until planned.length()).count {
                planned.optJSONObject(it)?.optString("op") == "drop"
            },
            plannedCount = planned.length(),
            previewLines = (0 until previewLines.length()).map { previewLines.optString(it) },
        )
    }

    suspend fun forget(baseUrl: String, token: String, id: String): AppServerMemoryResult<Unit> =
        request(baseUrl, token, "/api/memory/${encodePathSegment(id)}", method = "DELETE") { Unit }

    suspend fun restore(baseUrl: String, token: String, id: String): AppServerMemoryResult<Unit> =
        request(baseUrl, token, "/api/memory/changes/${encodePathSegment(id)}/restore", method = "POST") { Unit }

    private suspend fun <T> request(
        baseUrl: String,
        token: String,
        path: String,
        method: String = "GET",
        body: JSONObject? = null,
        parse: (String) -> T,
    ): AppServerMemoryResult<T> = withContext(Dispatchers.IO) {
        val pairing = AppServerConnectionClient().check(baseUrl, token)
        if (pairing !is AppServerConnectionResult.Connected) {
            return@withContext AppServerMemoryResult.Failure(
                when ((pairing as? AppServerConnectionResult.Failed)?.reason) {
                    AppServerConnectionResult.Reason.INVALID_TOKEN -> "token"
                    AppServerConnectionResult.Reason.AUTHENTICATION_DISABLED -> "auth"
                    AppServerConnectionResult.Reason.INSECURE_REMOTE_URL -> "https"
                    AppServerConnectionResult.Reason.INVALID_URL -> "url"
                    else -> "connection"
                },
            )
        }

        try {
            val url = baseUrl.trim().trimEnd('/') + path
            val builder = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
            when (method) {
                "DELETE" -> builder.delete()
                "POST" -> builder.post((body?.toString() ?: "").toRequestBody("application/json".toMediaType()))
                "PATCH" -> builder.patch((body ?: JSONObject()).toString().toRequestBody("application/json".toMediaType()))
                else -> builder.get()
            }
            http.newCall(builder.build()).execute().use { response ->
                if (response.code == 401 || response.code == 403) {
                    return@withContext AppServerMemoryResult.Failure("token")
                }
                if (!response.isSuccessful) {
                    return@withContext AppServerMemoryResult.Failure("server")
                }
                val body = response.body?.string().orEmpty()
                AppServerMemoryResult.Success(parse(body))
            }
        } catch (_: IOException) {
            AppServerMemoryResult.Failure("connection")
        } catch (_: Exception) {
            AppServerMemoryResult.Failure("server")
        }
    }

    private fun encodePathSegment(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")
}
