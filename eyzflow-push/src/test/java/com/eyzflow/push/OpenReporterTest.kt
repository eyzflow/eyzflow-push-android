package com.eyzflow.push

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class OpenReporterTest {
    private lateinit var server: MockWebServer
    private val store = MemoryStore()
    private var accessToken: String? = "access-1"
    private var clock = 1_000_000_000L

    private fun reporter() = OpenReporter(
        api = PushApiClient(server.url("/").toString(), "sf-1"),
        accessTokens = { accessToken },
        deviceId = { "device-1" },
        store = store,
        now = { clock },
    )

    private fun noContent() = MockResponse().setResponseCode(204)

    private fun taken(): RecordedRequest = server.takeRequest(1, TimeUnit.SECONDS) ?: error("no request")

    private fun bodyOf(request: RecordedRequest) = JSONObject(request.body.readUtf8())

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun signedInTapIsSentOnce() = runTest {
        server.enqueue(noContent())
        val opens = reporter()
        opens.report(PushOpenRef.Campaign("c-1"))
        val request = taken()
        assertEquals("POST", request.method)
        assertEquals("/v1/content/storefront/sf-1/push-opens", request.path)
        assertEquals("Bearer access-1", request.getHeader("Authorization"))
        assertEquals("device-1", request.getHeader("x-device-id"))
        assertEquals("c-1", bodyOf(request).getString("campaign_id"))
        assertTrue(opens.pending.isEmpty())
        assertNull(store.getString(OpenReporter.KEY_PENDING))

        opens.flush()
        assertEquals(1, server.requestCount)
    }

    @Test
    fun journeyTapSendsTheJourneyAndStep() = runTest {
        server.enqueue(noContent())
        reporter().report(PushOpenRef.Journey("j-1", "step-2"))
        val body = bodyOf(taken())
        assertEquals("j-1", body.getString("journey_id"))
        assertEquals("step-2", body.getString("journey_step_id"))
        assertTrue(!body.has("campaign_id"))
    }

    @Test
    fun signedOutTapWaitsForSignIn() = runTest {
        accessToken = null
        reporter().report(PushOpenRef.Journey("j-1", "step-2"))
        assertEquals(0, server.requestCount)

        // A later start of the app, still signed out: kept, no attempt counted.
        val restarted = reporter()
        restarted.flush()
        assertEquals(0, server.requestCount)
        assertEquals(listOf(0), restarted.pending.map { it.attempts })

        accessToken = "access-2"
        clock += 23L * 60 * 60 * 1000
        server.enqueue(noContent())
        restarted.flush()
        val request = taken()
        assertEquals("Bearer access-2", request.getHeader("Authorization"))
        assertEquals("step-2", bodyOf(request).getString("journey_step_id"))
        assertTrue(restarted.pending.isEmpty())
    }

    @Test
    fun waitingTapIsDroppedAfter24Hours() = runTest {
        accessToken = null
        val opens = reporter()
        opens.report(PushOpenRef.Campaign("c-1"))
        accessToken = "access-1"
        clock += OpenReporter.MAX_AGE_MS + 1
        opens.flush()
        assertEquals(0, server.requestCount)
        assertTrue(opens.pending.isEmpty())
        assertNull(store.getString(OpenReporter.KEY_PENDING))
    }

    @Test
    fun failedSendIsTriedOnceMoreThenDropped() = runTest {
        server.enqueue(MockResponse().setResponseCode(503))
        val opens = reporter()
        opens.report(PushOpenRef.Campaign("c-1"))
        assertEquals(listOf(1), opens.pending.map { it.attempts })

        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        opens.flush()
        assertTrue(opens.pending.isEmpty())

        opens.flush()
        assertEquals(2, server.requestCount)
    }

    @Test
    fun retrySucceeds() = runTest {
        server.enqueue(MockResponse().setResponseCode(500))
        val opens = reporter()
        opens.report(PushOpenRef.Campaign("c-1"))
        server.enqueue(noContent())
        opens.flush()
        assertEquals(2, server.requestCount)
        assertTrue(opens.pending.isEmpty())
    }

    @Test
    fun refusedTapIsDroppedAtOnce() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(400).setBody("""{"code":"push_ref_required","message":"x"}"""),
        )
        val opens = reporter()
        opens.report(PushOpenRef.Campaign("c-1"))
        assertTrue(opens.pending.isEmpty())
    }

    @Test
    fun failingTokenProviderKeepsTheTap() = runTest {
        val opens = OpenReporter(
            api = PushApiClient(server.url("/").toString(), "sf-1"),
            accessTokens = { throw IllegalStateException("session store broken") },
            deviceId = { "device-1" },
            store = store,
            now = { clock },
        )
        opens.report(PushOpenRef.Campaign("c-1"))
        assertEquals(0, server.requestCount)
        assertEquals(1, opens.pending.size)
    }

    @Test
    fun repeatedTapIsKeptOnce() = runTest {
        accessToken = null
        val opens = reporter()
        opens.report(PushOpenRef.Campaign("c-1"))
        clock += 1000
        opens.report(PushOpenRef.Campaign("c-1"))
        opens.report(PushOpenRef.Journey("j-1", "s-1"))
        assertEquals(
            listOf(PushOpenRef.Campaign("c-1"), PushOpenRef.Journey("j-1", "s-1")),
            opens.pending.map { it.ref },
        )
    }

    @Test
    fun clearForgetsWaitingTaps() = runTest {
        accessToken = null
        val opens = reporter()
        opens.report(PushOpenRef.Campaign("c-1"))
        opens.clear()
        accessToken = "access-2"
        opens.flush()
        assertEquals(0, server.requestCount)
    }

    @Test
    fun unreadableStoreIsIgnored() = runTest {
        store.putString(OpenReporter.KEY_PENDING, "not json")
        val opens = reporter()
        opens.flush()
        assertTrue(opens.pending.isEmpty())
        assertEquals(0, server.requestCount)
    }
}
