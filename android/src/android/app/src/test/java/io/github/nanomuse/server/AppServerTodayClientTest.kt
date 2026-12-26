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
                    """{"reminders":[{"id":"r-1","text":"Call mum","kind":"remind","status":"active","next_at":"2026-12-26T12:00:00+08:00","repeat":"","fired":0}],"queue":[{"goal_id":"g-1","title":"Learn English","category":"learning","due":"2026-12-31","overdue":false,"next_step":"Practice speaking","progress":{"done":1,"total":4}}],"check_ins":[{"goal_id":"g-1","title":"Learn English","at":"2026-12-26T18:00:00+08:00","cadence":"daily 18:00"}],"followups":[{"id":"fu-1","kind":"goal","goal_id":"g-1","title":"Learn English","due":"2026-12-26","days_until":0,"next_step":"Practice speaking"}],"waiting_followup":{"kind":"waiting","id":"wait-1","subject":"Reply to Alex","quote":"Can you confirm?","sender":"Alex","due":"2026-12-26","time":"15:00","correction":"Need to reply"}}""",
                ),
            )
            server.start()

            val result = AppServerTodayClient().load(server.url("/").toString().trimEnd('/'), "test-token")
            assertTrue(result is AppServerTodayResult.Success)
            val snapshot = (result as AppServerTodayResult.Success).value
            assertEquals("2026-12-26", snapshot.date)
            assertTrue(snapshot.calendarConfigured)
            assertEquals("Work: expired", snapshot.calendarErrors.single())
            assertEquals("Dentist", snapshot.events.single().title)
            assertEquals("r-1", snapshot.reminders.single().id)
            assertEquals("Call mum", snapshot.reminders.single().text)
            assertEquals("Practice speaking", snapshot.goals.single().nextStep)
            assertEquals(1, snapshot.goals.single().done)
            assertEquals("g-1", snapshot.checkIns.single().goalId)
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
