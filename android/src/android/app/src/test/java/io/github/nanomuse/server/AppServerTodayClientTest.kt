package io.github.nanomuse.server

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppServerTodayClientTest {
    @Test
    fun loadAggregatesCalendarRemindersGoalsAndCheckIns() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"ok":true,"auth":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.enqueue(
                MockResponse().setBody(
                    """{"configured":true,"today":"2026-12-26","events":[{"uid":"evt-1","summary":"Dentist","start":"2026-12-26T10:00:00+08:00","end":"2026-12-26T11:00:00+08:00","all_day":false,"location":"Chaoyang","calendar":"Personal"}],"feeds":[{"name":"Work","error":"expired"}]}""",
                ),
            )
            server.enqueue(
                MockResponse().setBody(
                    """{"reminders":[{"id":"r-1","text":"Call mum","kind":"remind","status":"active","next_at":"2026-12-26T12:00:00+08:00","repeat":"","timezone":"Asia/Shanghai","fired":0}],"queue":[{"goal_id":"g-1","title":"Learn English","category":"learning","due":"2026-12-31","overdue":false,"next_step":"Practice speaking","progress":{"done":1,"total":4}}],"check_ins":[{"goal_id":"g-1","title":"Learn English","at":"2026-12-26T18:00:00+08:00","cadence":"daily 18:00","timezone":"Asia/Shanghai"}],"followups":[{"id":"fu-1","kind":"goal","goal_id":"g-1","title":"Learn English","due":"2026-12-26","days_until":0,"next_step":"Practice speaking"}],"waiting_followup":{"kind":"waiting","id":"wait-1","subject":"Reply to Alex","quote":"Can you confirm?","sender":"Alex","due":"2026-12-26","time":"15:00","correction":"Need to reply"}}""",
                ),
            )
            server.enqueue(MockResponse().setBody("""[{"id":"task-1","title":"Buy groceries","description":"","status":"open","priority":"normal","due_at":null}]"""))
            server.start()

            val result = AppServerTodayClient().load(server.url("/").toString().trimEnd('/'), "test-token")
            assertTrue(result is AppServerTodayResult.Success)
            val snapshot = (result as AppServerTodayResult.Success).value
            assertEquals("2026-12-26", snapshot.date)
            assertTrue(snapshot.calendarConfigured)
            assertEquals("Work: expired", snapshot.calendarErrors.single())
            assertEquals("Dentist", snapshot.events.single().title)
            assertEquals("task-1", snapshot.tasks.single().id)
            assertEquals("Buy groceries", snapshot.tasks.single().title)
            assertEquals("r-1", snapshot.reminders.single().id)
            assertEquals("Call mum", snapshot.reminders.single().text)
            assertEquals("Asia/Shanghai", snapshot.reminders.single().timezone)
            assertEquals("Practice speaking", snapshot.goals.single().nextStep)
            assertEquals(1, snapshot.goals.single().done)
            assertEquals("g-1", snapshot.checkIns.single().goalId)
            assertEquals("Asia/Shanghai", snapshot.checkIns.single().timezone)
            assertEquals("Learn English", snapshot.followups.first().title)
            assertEquals("Reply to Alex", snapshot.followups.last().title)
            assertTrue(snapshot.followups.last().detail.contains("Need to reply"))

            server.takeRequest()
            val state = server.takeRequest()
            assertEquals("/api/state", state.path)
            assertEquals("Bearer test-token", state.getHeader("Authorization"))
            val calendar = server.takeRequest()
            assertEquals("/api/calendar?days=1", calendar.path)
            assertEquals("Bearer test-token", calendar.getHeader("Authorization"))
            val upcoming = server.takeRequest()
            assertEquals("/api/upcoming", upcoming.path)
            val tasks = server.takeRequest()
            assertEquals("/api/tasks?all=1", tasks.path)
            assertEquals("Bearer test-token", tasks.getHeader("Authorization"))
        }
    }

    @Test
    fun fireAndCancelUseTheirExistingAuthenticatedEndpoints() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val client = AppServerTodayClient()
            val baseUrl = server.url("/").toString().trimEnd('/')

            server.enqueue(MockResponse().setBody("""{"ok":true,"auth":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.enqueue(MockResponse().setBody("""{"id":"r-1","text":"Run report","kind":"task","status":"active","next_at":"2026-12-27T08:00:00Z","repeat":"daily 08:00","fired":1}"""))
            val fired = client.fire(baseUrl, "test-token", "r-1")
            assertTrue(fired is AppServerTodayResult.Success)
            assertEquals("task", (fired as AppServerTodayResult.Success).value.kind)
            server.takeRequest()
            server.takeRequest()
            val fireRequest = server.takeRequest()
            assertEquals("POST", fireRequest.method)
            assertEquals("/api/reminders/r-1/fire", fireRequest.path)
            assertEquals("Bearer test-token", fireRequest.getHeader("Authorization"))

            server.enqueue(MockResponse().setBody("""{"ok":true,"auth":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.enqueue(MockResponse().setBody("""{"id":"r-1","text":"Run report","kind":"task","status":"cancelled","next_at":null,"repeat":"daily 08:00","fired":1}"""))
            val cancelled = client.cancel(baseUrl, "test-token", "r-1")
            assertTrue(cancelled is AppServerTodayResult.Success)
            assertEquals("cancelled", (cancelled as AppServerTodayResult.Success).value.status)
            server.takeRequest()
            server.takeRequest()
            val cancelRequest = server.takeRequest()
            assertEquals("DELETE", cancelRequest.method)
            assertEquals("/api/reminders/r-1", cancelRequest.path)
        }
    }

    @Test
    fun standaloneTaskActionsUseSharedAuthenticatedEndpoints() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val client = AppServerTodayClient()
            val baseUrl = server.url("/").toString().trimEnd('/')

            server.enqueue(MockResponse().setBody("""{"ok":true,"auth":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.enqueue(MockResponse().setBody("""{"id":"task-1","title":"Buy groceries","description":"","status":"open","priority":"normal","due_at":null}"""))
            val created = client.createTask(baseUrl, "test-token", "Buy groceries")
            assertTrue(created is AppServerTodayResult.Success)
            server.takeRequest()
            server.takeRequest()
            val createRequest = server.takeRequest()
            assertEquals("POST", createRequest.method)
            assertEquals("/api/tasks", createRequest.path)
            assertTrue(createRequest.body.readUtf8().contains("Buy groceries"))

            server.enqueue(MockResponse().setBody("""{"ok":true,"auth":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.enqueue(MockResponse().setBody("""{"id":"task-1","title":"Buy fruit","description":"","status":"open","priority":"normal","due_at":null}"""))
            val edited = client.updateTaskTitle(baseUrl, "test-token", "task-1", "Buy fruit")
            assertTrue(edited is AppServerTodayResult.Success)
            server.takeRequest()
            server.takeRequest()
            val editRequest = server.takeRequest()
            assertEquals("PATCH", editRequest.method)
            assertTrue(editRequest.body.readUtf8().contains("Buy fruit"))

            server.enqueue(MockResponse().setBody("""{"ok":true,"auth":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.enqueue(MockResponse().setBody("""{"id":"task-1","title":"Buy fruit","description":"","status":"open","priority":"high","due_at":"2027-01-10T09:30:00+08:00"}"""))
            val details = client.updateTaskDetails(baseUrl, "test-token", "task-1", "Buy fruit", "2027-01-10T09:30:00+08:00", "high")
            assertTrue(details is AppServerTodayResult.Success)
            server.takeRequest()
            server.takeRequest()
            val detailsRequest = server.takeRequest()
            assertEquals("PATCH", detailsRequest.method)
            val detailsBody = detailsRequest.body.readUtf8()
            assertTrue(detailsBody.contains("2027-01-10T09:30:00+08:00"))
            assertTrue(detailsBody.contains("high"))

            server.enqueue(MockResponse().setBody("""{"ok":true,"auth":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.enqueue(MockResponse().setBody("""{"id":"task-1","title":"Buy groceries","description":"","status":"done","priority":"normal","due_at":null}"""))
            val completed = client.setTaskStatus(baseUrl, "test-token", "task-1", "done")
            assertTrue(completed is AppServerTodayResult.Success)
            server.takeRequest()
            server.takeRequest()
            val patchRequest = server.takeRequest()
            assertEquals("PATCH", patchRequest.method)
            assertEquals("/api/tasks/task-1", patchRequest.path)
            assertTrue(patchRequest.body.readUtf8().contains("\"status\":\"done\""))

            server.enqueue(MockResponse().setBody("""{"ok":true,"auth":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            val deleted = client.deleteTask(baseUrl, "test-token", "task-1")
            assertTrue(deleted is AppServerTodayResult.Success)
            server.takeRequest()
            server.takeRequest()
            val deleteRequest = server.takeRequest()
            assertEquals("DELETE", deleteRequest.method)
            assertEquals("/api/tasks/task-1", deleteRequest.path)
        }
    }

    @Test
    fun invalidServerTokenIsReportedWithoutLeakingResponseBody() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"ok":true,"auth":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.enqueue(MockResponse().setResponseCode(401).setBody("secret server detail"))
            server.start()

            val result = AppServerTodayClient().load(server.url("/").toString().trimEnd('/'), "bad-token")
            assertTrue(result is AppServerTodayResult.Failure)
            assertEquals("token", (result as AppServerTodayResult.Failure).reason)
        }
    }
}
