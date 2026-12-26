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
}
