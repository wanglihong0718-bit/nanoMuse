package io.github.nanomuse.server

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppServerMemoryClientTest {
    @Test
    fun listParsesCanonicalItemsAndKeepsUnknownCategories() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"ok":true,"auth":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.enqueue(
                MockResponse().setBody(
                    """[
                      {"id":"m_1","content":"Prefers quiet restaurants","category":"preference","created_at":"2026-12-26T08:00:00Z","source":"user","updated_at":""},
                      {"id":"m_2","content":"Future category fact","category":"future_kind","created_at":"2026-12-26T09:00:00Z","source":"calendar","updated_at":"2026-12-26T10:00:00Z"}
                    ]""",
                ),
            )
            server.start()
            val result = AppServerMemoryClient().list(server.url("/").toString().trimEnd('/'), "test-token")
            assertTrue(result is AppServerMemoryResult.Success)
            val items = (result as AppServerMemoryResult.Success).value
            assertEquals(2, items.size)
            assertEquals("preference", items[0].category)
            assertEquals("future_kind", items[1].category)
            assertEquals("calendar", items[1].source)
            val health = server.takeRequest()
            assertEquals("GET", health.method)
            assertEquals("/api/health", health.path)
            val state = server.takeRequest()
            assertEquals("/api/state", state.path)
            assertEquals("Bearer test-token", state.getHeader("Authorization"))
            val memory = server.takeRequest()
            assertEquals("/api/memory", memory.path)
            assertEquals("Bearer test-token", memory.getHeader("Authorization"))
        }
    }

    @Test
    fun forgetUsesDeleteAndAuthenticatedMemoryIdPath() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"ok":true,"auth":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.start()
            val result = AppServerMemoryClient().forget(
                server.url("/").toString().trimEnd('/'),
                "test-token",
                "memory-123",
            )
            assertTrue(result is AppServerMemoryResult.Success)
            server.takeRequest()
            server.takeRequest()
            val request = server.takeRequest()
            assertEquals("DELETE", request.method)
            assertEquals("/api/memory/memory-123", request.path)
            assertEquals("Bearer test-token", request.getHeader("Authorization"))
        }
    }

    @Test
    fun changesParsesRestoredStateAndRestoreUsesPost() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"ok":true,"auth":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.enqueue(
                MockResponse().setBody(
                    """[{"id":"change-1","at":"2026-12-26T10:00:00Z","action":"forget","before":[],"after":null,"reason":"user request","restored":false}]""",
                ),
            )
            server.start()
            val client = AppServerMemoryClient()
            val baseUrl = server.url("/").toString().trimEnd('/')
            val result = client.changes(baseUrl, "test-token")
            assertTrue(result is AppServerMemoryResult.Success)
            val change = (result as AppServerMemoryResult.Success).value.single()
            assertEquals("forget", change.action)
            assertFalse(change.restored)
            repeat(3) { server.takeRequest() }

            server.enqueue(MockResponse().setBody("""{"ok":true,"auth":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.enqueue(MockResponse().setBody("""{"id":"change-1","restored":true}"""))
            val restored = client.restore(baseUrl, "test-token", "change-1")
            assertTrue(restored is AppServerMemoryResult.Success)
            server.takeRequest()
            server.takeRequest()
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/api/memory/changes/change-1/restore", request.path)
        }
    }
    @Test
    fun addAndUpdateSendStructuredMemoryBodies() = runBlocking {
        MockWebServer().use { server ->
            val item = """{"id":"m-1","content":"Prefers tea","category":"preference","created_at":"2026-12-26T08:00:00Z","source":"user","updated_at":""}"""
            server.enqueue(MockResponse().setBody("""{"ok":true,"auth":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.enqueue(MockResponse().setBody(item))
            server.enqueue(MockResponse().setBody("""{"ok":true,"auth":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.enqueue(MockResponse().setBody(item.replace("Prefers tea", "Prefers green tea").replace("\"updated_at\":\"\"", "\"updated_at\":\"2026-12-26T09:00:00Z\"")))
            server.start()
            val client = AppServerMemoryClient()
            val baseUrl = server.url("/").toString().trimEnd('/')

            val added = client.add(baseUrl, "test-token", "Prefers tea", "preference")
            assertTrue(added is AppServerMemoryResult.Success)
            repeat(3) { server.takeRequest() }
            val addRequest = server.takeRequest()
            assertEquals("POST", addRequest.method)
            assertEquals("/api/memory", addRequest.path)
            assertTrue(addRequest.body.readUtf8().contains("\"content\":\"Prefers tea\""))

            val updated = client.update(baseUrl, "test-token", "m-1", "Prefers green tea", "preference")
            assertTrue(updated is AppServerMemoryResult.Success)
            repeat(3) { server.takeRequest() }
            val updateRequest = server.takeRequest()
            assertEquals("PATCH", updateRequest.method)
            assertEquals("/api/memory/m-1", updateRequest.path)
            assertTrue(updateRequest.body.readUtf8().contains("\"content\":\"Prefers green tea\""))
        }
    }

    @Test
    fun tidyPreviewAndApplyUseDistinctEndpointsAndParseCounts() = runBlocking {
        MockWebServer().use { server ->
            val report = """{"considered":4,"changed":0,"merged":[],"dropped":[],"skipped":[],"planned":[{"op":"merge","before":["A","B"],"content":"A and B","reason":"duplicates"}],"lines":["Would merge duplicates"]}"""
            server.enqueue(MockResponse().setBody("""{"ok":true,"auth":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.enqueue(MockResponse().setBody(report))
            server.enqueue(MockResponse().setBody("""{"ok":true,"auth":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.enqueue(MockResponse().setBody(report))
            server.start()
            val client = AppServerMemoryClient()
            val baseUrl = server.url("/").toString().trimEnd('/')

            val preview = client.previewTidy(baseUrl, "test-token")
            assertTrue(preview is AppServerMemoryResult.Success)
            val previewValue = (preview as AppServerMemoryResult.Success).value
            assertEquals(4, previewValue.considered)
            assertEquals(0, previewValue.changed)
            assertEquals(0, previewValue.mergedCount)
            assertEquals(0, previewValue.droppedCount)
            assertEquals(1, previewValue.plannedCount)
            assertEquals(1, previewValue.plannedMergeCount)
            assertEquals(0, previewValue.plannedDropCount)
            repeat(3) { server.takeRequest() }
            val previewRequest = server.takeRequest()
            assertEquals("POST", previewRequest.method)
            assertEquals("/api/memory/tidy?dry_run=1", previewRequest.path)

            val applied = client.tidy(baseUrl, "test-token")
            assertTrue(applied is AppServerMemoryResult.Success)
            repeat(3) { server.takeRequest() }
            val applyRequest = server.takeRequest()
            assertEquals("POST", applyRequest.method)
            assertEquals("/api/memory/tidy", applyRequest.path)
        }
    }

}
