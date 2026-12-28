package io.github.nanomuse.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class TodayCalendarEvent(
    val id: String,
    val title: String,
    val start: String,
    val end: String,
    val allDay: Boolean,
    val location: String,
    val calendar: String,
)

data class TodayReminder(
    val id: String,
    val text: String,
    val kind: String,
    val status: String,
    val nextAt: String?,
    val repeat: String,
    val timezone: String?,
    val fired: Int,
)

data class TodayTask(
    val id: String,
    val title: String,
    val description: String,
    val status: String,
    val priority: String,
    val dueAt: String?,
)

data class TodayGoalItem(
    val id: String,
    val title: String,
    val category: String,
    val due: String?,
    val overdue: Boolean,
    val nextStep: String?,
    val done: Int,
    val total: Int,
)

data class TodayCheckIn(
    val goalId: String,
    val title: String,
    val at: String,
    val cadence: String,
    val timezone: String?,
)

data class TodayFollowup(
    val id: String,
    val kind: String,
    val title: String,
    val detail: String,
    val due: String?,
)

data class TodaySnapshot(
    val date: String,
    val calendarConfigured: Boolean,
    val calendarError: String?,
    val calendarErrors: List<String>,
    val events: List<TodayCalendarEvent>,
    val reminders: List<TodayReminder>,
    val tasks: List<TodayTask>,
    val goals: List<TodayGoalItem>,
    val checkIns: List<TodayCheckIn>,
    val followups: List<TodayFollowup>,
)

sealed interface AppServerTodayResult<out T> {
    data class Success<T>(val value: T) : AppServerTodayResult<T>
    data class Failure(val reason: String) : AppServerTodayResult<Nothing>
}

/** Read-only Today aggregation plus explicit reminder actions, backed by existing server stores. */
class AppServerTodayClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
) {
    suspend fun load(baseUrl: String, token: String): AppServerTodayResult<TodaySnapshot> =
        withContext(Dispatchers.IO) {
            val pairing = AppServerConnectionClient().check(baseUrl, token)
            if (pairing !is AppServerConnectionResult.Connected) {
                return@withContext AppServerTodayResult.Failure(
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
                val base = baseUrl.trim().trimEnd('/')
                val calendar = getJson("$base/api/calendar?days=1", token)
                val upcoming = getJson("$base/api/upcoming", token)
                val taskList = getArray("$base/api/tasks?all=1", token)
                val reminders = upcoming.optJSONArray("reminders") ?: JSONArray()
                val queue = upcoming.optJSONArray("queue") ?: JSONArray()
                val checkIns = upcoming.optJSONArray("check_ins") ?: JSONArray()
                val followups = upcoming.optJSONArray("followups") ?: JSONArray()
                val waitingFollowup = upcoming.optJSONObject("waiting_followup")
                val events = calendar.optJSONArray("events") ?: JSONArray()
                val calendarFeeds = calendar.optJSONArray("feeds") ?: JSONArray()
                AppServerTodayResult.Success(
                    TodaySnapshot(
                        date = calendar.optString("today"),
                        calendarConfigured = calendar.optBoolean("configured", false),
                        calendarError = calendar.optString("error").takeIf { it.isNotBlank() && it != "null" },
                        calendarErrors = (0 until calendarFeeds.length()).mapNotNull { index ->
                            calendarFeeds.optJSONObject(index)?.let { feed ->
                                val error = feed.optString("error")
                                if (error.isBlank() || error == "null") null
                                else listOf(feed.optString("name"), error).filter { it.isNotBlank() }.joinToString(": ")
                            }
                        },
                        events = (0 until events.length()).mapNotNull { index ->
                            events.optJSONObject(index)?.let { event ->
                                val id = event.optString("uid").ifBlank { "event-$index" }
                                val title = event.optString("summary")
                                if (title.isBlank()) null else TodayCalendarEvent(
                                    id = id,
                                    title = title,
                                    start = event.optString("start"),
                                    end = event.optString("end"),
                                    allDay = event.optBoolean("all_day", false),
                                    location = event.optString("location"),
                                    calendar = event.optString("calendar"),
                                )
                            }
                        },
                        tasks = (0 until taskList.length()).mapNotNull { index ->
                            taskList.optJSONObject(index)?.let { item ->
                                val id = item.optString("id")
                                if (id.isBlank()) null else TodayTask(
                                    id = id,
                                    title = item.optString("title"),
                                    description = item.optString("description"),
                                    status = item.optString("status"),
                                    priority = item.optString("priority"),
                                    dueAt = item.optString("due_at").takeIf { it.isNotBlank() && it != "null" },
                                )
                            }
                        },
                        reminders = (0 until reminders.length()).mapNotNull { index ->
                            reminders.optJSONObject(index)?.let { item ->
                                val id = item.optString("id")
                                if (id.isBlank()) null else TodayReminder(
                                    id = id,
                                    text = item.optString("text"),
                                    kind = item.optString("kind"),
                                    status = item.optString("status"),
                                    nextAt = item.optString("next_at").takeIf { it.isNotBlank() && it != "null" },
                                    repeat = item.optString("repeat"),
                                    timezone = item.optString("timezone").takeIf {
                                        it.isNotBlank() && it != "null"
                                    },
                                    fired = item.optInt("fired"),
                                )
                            }
                        },
                        goals = (0 until queue.length()).mapNotNull { index ->
                            queue.optJSONObject(index)?.let { item ->
                                val id = item.optString("goal_id")
                                if (id.isBlank()) null else {
                                    val progress = item.optJSONObject("progress") ?: JSONObject()
                                    TodayGoalItem(
                                        id = id,
                                        title = item.optString("title"),
                                        category = item.optString("category"),
                                        due = item.optString("due").takeIf { it.isNotBlank() && it != "null" },
                                        overdue = item.optBoolean("overdue", false),
                                        nextStep = item.optString("next_step").takeIf { it.isNotBlank() && it != "null" },
                                        done = progress.optInt("done"),
                                        total = progress.optInt("total"),
                                    )
                                }
                            }
                        },
                        checkIns = (0 until checkIns.length()).mapNotNull { index ->
                            checkIns.optJSONObject(index)?.let { item ->
                                val id = item.optString("goal_id")
                                if (id.isBlank()) null else TodayCheckIn(
                                    goalId = id,
                                    title = item.optString("title"),
                                    at = item.optString("at"),
                                    cadence = item.optString("cadence"),
                                    timezone = item.optString("timezone").takeIf {
                                        it.isNotBlank() && it != "null"
                                    },
                                )
                            }
                        },
                        followups = (0 until followups.length()).mapNotNull { index ->
                            followups.optJSONObject(index)?.let { item ->
                                val id = item.optString("id")
                                if (id.isBlank()) null else TodayFollowup(
                                    id = id,
                                    kind = item.optString("kind"),
                                    title = item.optString("title").ifBlank {
                                        item.optJSONArray("titles")?.let { titles ->
                                            (0 until titles.length()).joinToString(" · ") { titles.optString(it) }
                                        }.orEmpty()
                                    },
                                    detail = listOf(item.optString("next_step"), item.optString("detail"), item.optString("note"))
                                        .filter { it.isNotBlank() && it != "null" }.joinToString(" · "),
                                    due = item.optString("due").takeIf { it.isNotBlank() && it != "null" }
                                        ?: item.optString("start").takeIf { it.isNotBlank() && it != "null" },
                                )
                            }
                        } + listOfNotNull(
                            waitingFollowup?.let { item ->
                                TodayFollowup(
                                    id = item.optString("id").ifBlank { "waiting-followup" },
                                    kind = "waiting",
                                    title = item.optString("subject"),
                                    detail = listOf(item.optString("quote"), item.optString("correction"), item.optString("sender"))
                                        .filter { it.isNotBlank() && it != "null" }.joinToString(" · "),
                                    due = item.optString("due").takeIf { it.isNotBlank() && it != "null" },
                                )
                            },
                        ),
                    ),
                )
            } catch (_: SecurityException) {
                AppServerTodayResult.Failure("token")
            } catch (_: IOException) {
                AppServerTodayResult.Failure("connection")
            } catch (_: Exception) {
                AppServerTodayResult.Failure("server")
            }
        }

    suspend fun fire(baseUrl: String, token: String, id: String): AppServerTodayResult<TodayReminder> =
        mutate(baseUrl, token, "/api/reminders/${encode(id)}/fire", "POST") { item ->
            parseReminder(JSONObject(item))
        }

    suspend fun cancel(baseUrl: String, token: String, id: String): AppServerTodayResult<TodayReminder> =
        mutate(baseUrl, token, "/api/reminders/${encode(id)}", "DELETE") { item ->
            parseReminder(JSONObject(item))
        }

    suspend fun createTask(baseUrl: String, token: String, title: String): AppServerTodayResult<TodayTask> =
        mutate(baseUrl, token, "/api/tasks", "POST", JSONObject().put("title", title)) { item -> parseTask(JSONObject(item)) }

    suspend fun updateTaskTitle(baseUrl: String, token: String, id: String, title: String): AppServerTodayResult<TodayTask> =
        mutate(baseUrl, token, "/api/tasks/${encode(id)}", "PATCH", JSONObject().put("title", title)) { item ->
            parseTask(JSONObject(item))
        }

    suspend fun updateTaskDetails(
        baseUrl: String, token: String, id: String, title: String, dueAt: String, priority: String,
    ): AppServerTodayResult<TodayTask> = mutate(
        baseUrl, token, "/api/tasks/${encode(id)}", "PATCH",
        JSONObject().put("title", title).put("due_at", dueAt).put("priority", priority),
    ) { item -> parseTask(JSONObject(item)) }

    suspend fun setTaskStatus(baseUrl: String, token: String, id: String, status: String): AppServerTodayResult<TodayTask> =
        mutate(baseUrl, token, "/api/tasks/${encode(id)}", "PATCH", JSONObject().put("status", status)) { item -> parseTask(JSONObject(item)) }

    suspend fun deleteTask(baseUrl: String, token: String, id: String): AppServerTodayResult<Boolean> =
        mutate(baseUrl, token, "/api/tasks/${encode(id)}", "DELETE") { true }

    private suspend fun <T> mutate(
        baseUrl: String,
        token: String,
        path: String,
        method: String,
        body: JSONObject? = null,
        parse: (String) -> T,
    ): AppServerTodayResult<T> = withContext(Dispatchers.IO) {
        val pairing = AppServerConnectionClient().check(baseUrl, token)
        if (pairing !is AppServerConnectionResult.Connected) {
            return@withContext AppServerTodayResult.Failure(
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
            val request = Request.Builder()
                .url(baseUrl.trim().trimEnd('/') + path)
                .header("Authorization", "Bearer $token")
                .apply {
                    when (method) {
                        "POST" -> post((body?.toString() ?: "").toRequestBody("application/json".toMediaType()))
                        "PATCH" -> patch((body?.toString() ?: "").toRequestBody("application/json".toMediaType()))
                        else -> delete()
                    }
                }
                .build()
            http.newCall(request).execute().use { response ->
                if (response.code == 401 || response.code == 403) return@withContext AppServerTodayResult.Failure("token")
                if (!response.isSuccessful) return@withContext AppServerTodayResult.Failure("server")
                AppServerTodayResult.Success(parse(response.body?.string().orEmpty()))
            }
        } catch (_: SecurityException) {
            AppServerTodayResult.Failure("token")
        } catch (_: IOException) {
            AppServerTodayResult.Failure("connection")
        } catch (_: Exception) {
            AppServerTodayResult.Failure("server")
        }
    }

    private fun getArray(url: String, token: String): JSONArray {
        val request = Request.Builder().url(url).header("Authorization", "Bearer $token").get().build()
        http.newCall(request).execute().use { response ->
            if (response.code == 401 || response.code == 403) throw SecurityException("unauthorized")
            if (!response.isSuccessful) throw IOException("server error")
            return JSONArray(response.body?.string().orEmpty())
        }
    }

    private fun getJson(url: String, token: String): JSONObject {
        val request = Request.Builder().url(url).header("Authorization", "Bearer $token").get().build()
        http.newCall(request).execute().use { response ->
            if (response.code == 401 || response.code == 403) throw SecurityException("unauthorized")
            if (!response.isSuccessful) throw IOException("server error")
            return JSONObject(response.body?.string().orEmpty())
        }
    }

    private fun parseTask(item: JSONObject) = TodayTask(
        id = item.optString("id"),
        title = item.optString("title"),
        description = item.optString("description"),
        status = item.optString("status"),
        priority = item.optString("priority"),
        dueAt = item.optString("due_at").takeIf { it.isNotBlank() && it != "null" },
    )

    private fun parseReminder(item: JSONObject) = TodayReminder(
        id = item.optString("id"),
        text = item.optString("text"),
        kind = item.optString("kind"),
        status = item.optString("status"),
        nextAt = item.optString("next_at").takeIf { it.isNotBlank() && it != "null" },
        repeat = item.optString("repeat"),
        timezone = item.optString("timezone").takeIf { it.isNotBlank() && it != "null" },
        fired = item.optInt("fired"),
    )

    private fun encode(value: String): String =
        java.net.URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")
}
