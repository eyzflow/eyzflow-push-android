package com.eyzflow.push

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class PushApiClientTest {
    private lateinit var server: MockWebServer
    private lateinit var api: PushApiClient
    private val auth = ViewerAuth(accessToken = "access-123", deviceId = "device-abc")

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = PushApiClient(server.url("/").toString(), "sf-1")
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun json(status: Int, body: String) =
        MockResponse().setResponseCode(status).setHeader("Content-Type", "application/json").setBody(body)

    private fun taken(): RecordedRequest = server.takeRequest(1, TimeUnit.SECONDS) ?: error("no request")

    private fun bodyOf(request: RecordedRequest) = JSONObject(request.body.readUtf8())

    @Test
    fun pushConfigIsPublicAndParsed() = runTest {
        server.enqueue(json(200, """{"web_push_public_key":"BKey","fcm_enabled":true}"""))
        val config = api.pushConfig()
        assertEquals(PushServerConfig("BKey", true), config)
        val request = taken()
        assertEquals("GET", request.method)
        assertEquals("/v1/content/storefront/sf-1/push-config", request.path)
        assertNull(request.getHeader("Authorization"))
        assertNull(request.getHeader("x-device-id"))
    }

    @Test
    fun pushConfigWithNullKey() = runTest {
        server.enqueue(json(200, """{"web_push_public_key":null,"fcm_enabled":false}"""))
        assertEquals(PushServerConfig(null, false), api.pushConfig())
    }

    @Test
    fun registerSendsHeadersAndFcmBody() = runTest {
        server.enqueue(json(200, """{"registered":true,"marketing_opt_in":true}"""))
        val state = api.registerFcmToken(auth, "fcm-token", "de", marketingOptIn = true)
        assertEquals(ViewerPushState(registered = true, marketingOptIn = true), state)
        val request = taken()
        assertEquals("PUT", request.method)
        assertEquals("/v1/content/storefront/sf-1/push-token", request.path)
        assertEquals("Bearer access-123", request.getHeader("Authorization"))
        assertEquals("device-abc", request.getHeader("x-device-id"))
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/json"))
        val body = bodyOf(request)
        assertEquals("fcm", body.getString("provider"))
        assertEquals("fcm-token", body.getString("token"))
        assertEquals("de", body.getString("locale"))
        assertEquals("android", body.getString("platform"))
        assertTrue(body.getBoolean("marketing_opt_in"))
    }

    @Test
    fun registerLeavesOutMarketingOptInAndLocaleWhenNotGiven() = runTest {
        server.enqueue(json(200, """{"registered":true,"marketing_opt_in":false}"""))
        api.registerFcmToken(auth, "fcm-token", locale = null, marketingOptIn = null)
        val body = bodyOf(taken())
        assertFalse(body.has("marketing_opt_in"))
        assertFalse(body.has("locale"))
        assertEquals(setOf("provider", "token", "platform"), body.keys().asSequence().toSet())
    }

    @Test
    fun registerSendsFalseConsentExplicitly() = runTest {
        server.enqueue(json(200, """{"registered":true,"marketing_opt_in":false}"""))
        api.registerFcmToken(auth, "fcm-token", "fr", marketingOptIn = false)
        val body = bodyOf(taken())
        assertTrue(body.has("marketing_opt_in"))
        assertFalse(body.getBoolean("marketing_opt_in"))
    }

    @Test
    fun consentEndpointAndBody() = runTest {
        server.enqueue(json(200, """{"registered":true,"marketing_opt_in":false}"""))
        val state = api.setConsent(auth, false)
        assertEquals(ViewerPushState(true, false), state)
        val request = taken()
        assertEquals("PUT", request.method)
        assertEquals("/v1/content/storefront/sf-1/push-token/consent", request.path)
        assertEquals("Bearer access-123", request.getHeader("Authorization"))
        assertEquals("device-abc", request.getHeader("x-device-id"))
        val body = bodyOf(request)
        assertEquals(setOf("marketing_opt_in"), body.keys().asSequence().toSet())
        assertFalse(body.getBoolean("marketing_opt_in"))
    }

    @Test
    fun stateEndpoint() = runTest {
        server.enqueue(json(200, """{"registered":false,"marketing_opt_in":false}"""))
        assertEquals(ViewerPushState(false, false), api.state(auth))
        val request = taken()
        assertEquals("GET", request.method)
        assertEquals("/v1/content/storefront/sf-1/push-token", request.path)
        assertEquals("Bearer access-123", request.getHeader("Authorization"))
        assertEquals("device-abc", request.getHeader("x-device-id"))
    }

    @Test
    fun deleteAccepts204() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        api.removeToken(auth)
        val request = taken()
        assertEquals("DELETE", request.method)
        assertEquals("/v1/content/storefront/sf-1/push-token", request.path)
        assertEquals("Bearer access-123", request.getHeader("Authorization"))
        assertEquals("device-abc", request.getHeader("x-device-id"))
    }

    @Test
    fun unauthorizedIsReportedOnceWithoutRetry() = runTest {
        server.enqueue(json(401, """{"statusCode":401,"message":"Unauthorized"}"""))
        try {
            api.state(auth)
            fail("expected Unauthorized")
        } catch (e: EYZFlowPushException.Unauthorized) {
            assertFalse(e.message!!.contains("access-123"))
        }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun badRequestCodesAreParsed() = runTest {
        val codes = listOf("push_not_configured", "invalid_endpoint", "unknown_push_service", "invalid_subscription_keys", "token_required")
        for (code in codes) {
            server.enqueue(json(400, """{"code":"$code","message":"Words for $code"}"""))
            try {
                api.registerFcmToken(auth, "fcm-token", "de")
                fail("expected Api error for $code")
            } catch (e: EYZFlowPushException.Api) {
                assertEquals(400, e.status)
                assertEquals(code, e.code)
                assertTrue(e.message!!.contains("Words for $code"))
                assertFalse(e.message!!.contains("fcm-token"))
            }
        }
    }

    @Test
    fun validationMessageListIsJoined() = runTest {
        server.enqueue(json(400, """{"statusCode":400,"message":["token must be a string","provider is wrong"],"error":"Bad Request"}"""))
        try {
            api.registerFcmToken(auth, "fcm-token", "de")
            fail("expected Api error")
        } catch (e: EYZFlowPushException.Api) {
            assertNull(e.code)
            assertTrue(e.message!!.contains("token must be a string; provider is wrong"))
        }
    }

    @Test
    fun consentWithoutTokenIs404NoPushToken() = runTest {
        server.enqueue(json(404, """{"code":"no_push_token","message":"This device has no push token. Register one first."}"""))
        try {
            api.setConsent(auth, true)
            fail("expected Api error")
        } catch (e: EYZFlowPushException.Api) {
            assertEquals(404, e.status)
            assertEquals("no_push_token", e.code)
        }
    }

    @Test
    fun nonJsonErrorStillGivesStatus() = runTest {
        server.enqueue(MockResponse().setResponseCode(502).setBody("<html>bad gateway</html>"))
        try {
            api.state(auth)
            fail("expected Api error")
        } catch (e: EYZFlowPushException.Api) {
            assertEquals(502, e.status)
            assertNull(e.code)
        }
    }

    @Test
    fun networkFailureIsNetworkError() = runTest {
        server.shutdown()
        try {
            api.state(auth)
            fail("expected Network error")
        } catch (_: EYZFlowPushException.Network) {
        }
    }

    @Test
    fun baseUrlWithPathAndSlashAndStorefrontEncoding() = runTest {
        val prefixed = PushApiClient(server.url("/api/").toString(), "sf 2/x")
        server.enqueue(json(200, """{"web_push_public_key":null,"fcm_enabled":true}"""))
        prefixed.pushConfig()
        assertEquals("/api/v1/content/storefront/sf%202%2Fx/push-config", taken().path)
    }

    @Test
    fun headerValueThatCannotBeSentFailsWithoutARequestOrTheValue() = runTest {
        for (bad in listOf(ViewerAuth("access\nX-Injected: 1", "device-abc"), ViewerAuth("access-123", "dev\u00e9"))) {
            try {
                api.state(bad)
                fail("expected Unexpected")
            } catch (e: EYZFlowPushException.Unexpected) {
                assertFalse("the message must not echo the token", e.message!!.contains("access"))
                assertFalse(e.cause?.message.orEmpty().contains("access"))
            }
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun reportOpenForACampaign() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        api.reportOpen(auth, PushOpenRef.Campaign("c-1"))
        val request = taken()
        assertEquals("POST", request.method)
        assertEquals("/v1/content/storefront/sf-1/push-opens", request.path)
        assertEquals("Bearer access-123", request.getHeader("Authorization"))
        assertEquals("device-abc", request.getHeader("x-device-id"))
        val body = bodyOf(request)
        assertEquals(setOf("campaign_id"), body.keys().asSequence().toSet())
        assertEquals("c-1", body.getString("campaign_id"))
    }

    @Test
    fun reportOpenForAJourneyStep() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        api.reportOpen(auth, PushOpenRef.Journey("j-1", "step-2"))
        val body = bodyOf(taken())
        assertEquals(setOf("journey_id", "journey_step_id"), body.keys().asSequence().toSet())
        assertEquals("j-1", body.getString("journey_id"))
        assertEquals("step-2", body.getString("journey_step_id"))
    }

    @Test
    fun reportOpenRefused() = runTest {
        server.enqueue(json(400, """{"code":"push_ref_required","message":"Name a campaign or a journey step"}"""))
        try {
            api.reportOpen(auth, PushOpenRef.Campaign("c-1"))
            fail("expected an error")
        } catch (e: EYZFlowPushException.Api) {
            assertEquals(400, e.status)
            assertEquals("push_ref_required", e.code)
        }
    }
}
