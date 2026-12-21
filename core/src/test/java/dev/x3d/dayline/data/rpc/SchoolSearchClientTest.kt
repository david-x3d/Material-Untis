package dev.x3d.dayline.data.rpc

import dev.x3d.dayline.domain.PeriodException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class SchoolSearchClientTest {
    private val server = MockWebServer()
    private val client = SchoolSearchClient(
        OkHttpClient(),
        Json { ignoreUnknownKeys = true; encodeDefaults = true },
        server.url("/schoolquery2").toString(),
        server.url("/ms/schoolquery2").toString(),
    )
    private val directory = """
        {"result":{"size":0,"schools":[
          {"loginName":"demo","displayName":"Demo School","server":"demo.webuntis.com"},
          {"loginName":"demo","server":"","serverUrl":"https://demo.webuntis.com/WebUntis/"},
          {"loginName":"two","serverUrl":"https://two.webuntis.com/WebUntis/?school=two"}
        ]}}
    """.trimIndent()

    @After fun close() = server.shutdown()

    @Test fun searchesCurrentDirectoryAndDeduplicates() = runBlocking {
        server.enqueue(MockResponse().setBody(directory))
        val schools = client.search("  Demo  ")
        assertEquals(listOf("demo.webuntis.com", "two.webuntis.com"), schools.map { it.host })
        val request = server.takeRequest()
        assertEquals("/schoolquery2", request.path)
        assertEquals("POST", request.method)
        val body = request.body.readUtf8()
        assertTrue(body.contains("\"search\":\"Demo\""))
        assertTrue(body.contains("\"method\":\"searchSchool\""))
        assertEquals(1, server.requestCount)
    }

    @Test fun retriesOnceOnUnavailableOrInvalidDirectory() = runBlocking {
        for (error in listOf(MockResponse().setResponseCode(503), MockResponse().setBody("<html>"))) {
            server.enqueue(error)
            server.enqueue(MockResponse().setBody(directory))
            assertEquals(2, client.search("Demo").size)
            assertEquals("/schoolquery2", server.takeRequest().path)
            assertEquals("/ms/schoolquery2", server.takeRequest().path)
        }
    }

    @Test fun reportsBothDirectoriesOffline() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setResponseCode(502))
        try {
            client.search("Demo")
            fail("Expected a network error")
        } catch (_: PeriodException.Network) {
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun doesNotRetryEmptyResultsOrRateLimits() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"result":{"schools":[]}}"""))
        assertTrue(client.search("Demo").isEmpty())
        assertEquals(1, server.requestCount)
        server.enqueue(MockResponse().setResponseCode(429))
        try {
            client.search("Demo")
            fail("Expected rate limiting")
        } catch (e: PeriodException.Rpc) {
            assertEquals(429, e.code)
        }
        assertEquals(2, server.requestCount)
    }

    @Test fun resolvesLinksLocallyAndRejectsOtherHosts() = runBlocking {
        val school = client.search("https://demo.webuntis.com/WebUntis/?school=Demo%20School#/login").single()
        assertEquals("Demo School", school.loginName)
        assertEquals("demo.webuntis.com", school.host)
        assertTrue(client.search("https://demo.webuntis.com.example.org/?school=demo").isEmpty())
        assertTrue(client.search("untis://setschool?key=private").isEmpty())
        assertTrue(client.search("x").isEmpty())
        assertEquals(0, server.requestCount)
    }
}
