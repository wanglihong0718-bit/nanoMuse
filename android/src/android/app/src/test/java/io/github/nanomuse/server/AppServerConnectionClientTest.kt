package io.github.nanomuse.server

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppServerConnectionClientTest {

    @Test
    fun plainHttpIsLimitedToLoopbackAndPrivateIpv4() {
        assertTrue(AppServerConnectionClient.normalizeBaseUrl("http://localhost:8787") != null)
        assertTrue(AppServerConnectionClient.normalizeBaseUrl("http://127.0.0.1:8787") != null)
        assertTrue(AppServerConnectionClient.normalizeBaseUrl("http://10.0.0.8:8787") != null)
        assertTrue(AppServerConnectionClient.normalizeBaseUrl("http://172.16.1.8:8787") != null)
        assertTrue(AppServerConnectionClient.normalizeBaseUrl("http://192.168.1.8:8787") != null)
        assertEquals(null, AppServerConnectionClient.normalizeBaseUrl("http://example.com:8787"))
        assertEquals(null, AppServerConnectionClient.normalizeBaseUrl("http://172.32.1.8:8787"))
    }

    @Test
    fun rejectsUrlComponentsThatCouldChangeTheCredentialDestination() {
        assertEquals(null, AppServerConnectionClient.normalizeBaseUrl("https://user:pass@example.com"))
        assertEquals(null, AppServerConnectionClient.normalizeBaseUrl("https://example.com/path"))
        assertEquals(null, AppServerConnectionClient.normalizeBaseUrl("https://example.com?next=other"))
        assertEquals(null, AppServerConnectionClient.normalizeBaseUrl("ftp://example.com"))
        assertEquals("https://example.com:9443", AppServerConnectionClient.normalizeBaseUrl("https://example.com:9443/"))
    }

    @Test
    fun healthThenProtectedStateVerifiesServerAndBearerToken() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"ok":true,"version":"test-version","auth":true}"""))
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        server.start()
        try {
            val result = AppServerConnectionClient().check(
                server.url("/").toString(),
                "test-token",
            )
            assertEquals(AppServerConnectionResult.Connected("test-version"), result)
            assertEquals("/api/health", server.takeRequest().path)
            val protectedRequest = server.takeRequest()
            assertEquals("/api/state", protectedRequest.path)
            assertEquals("Bearer test-token", protectedRequest.getHeader("Authorization"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun invalidTokenIsReportedWithoutReturningResponseBody() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"ok":true,"version":"test-version","auth":true}"""))
        server.enqueue(MockResponse().setResponseCode(401).setBody("secret server diagnostics"))
        server.start()
        try {
            val result = AppServerConnectionClient().check(server.url("/").toString(), "wrong")
            assertEquals(
                AppServerConnectionResult.Failed(AppServerConnectionResult.Reason.INVALID_TOKEN),
                result,
            )
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun publicHttpIsRejectedBeforeAnyRequest() = runBlocking {
        val result = AppServerConnectionClient().check("http://example.com:8787", "token")
        assertEquals(
            AppServerConnectionResult.Failed(AppServerConnectionResult.Reason.INVALID_URL),
            result,
        )
    }
}

    @Test
    fun serverWithoutAuthenticationIsNotAcceptedForPairing() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"ok":true,"version":"test-version","auth":false}"""))
        server.start()
        try {
            val result = AppServerConnectionClient().check(server.url("/").toString(), "token")
            assertEquals(
                AppServerConnectionResult.Failed(
                    AppServerConnectionResult.Reason.AUTHENTICATION_DISABLED,
                ),
                result,
            )
            assertEquals("/api/health", server.takeRequest().path)
            assertEquals(0, server.requestCount - 1)
        } finally {
            server.shutdown()
        }
    }
