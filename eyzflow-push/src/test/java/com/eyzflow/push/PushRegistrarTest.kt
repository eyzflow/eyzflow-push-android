package com.eyzflow.push

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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

class PushRegistrarTest {
    private lateinit var server: MockWebServer
    private val store = MemoryStore()
    private var accessToken: String? = "access-1"
    private var fcmToken = "fcm-1"
    private var fcmCalls = 0
    private var fcmDeletes = 0
    private var fcmDeleteError: Exception? = null

    private fun registrar() = PushRegistrar(
        api = PushApiClient(server.url("/").toString(), "sf-1"),
        accessTokens = { accessToken },
        deviceId = { "device-1" },
        fcmTokens = { fcmCalls++; fcmToken },
        fcmTokenRemover = { fcmDeletes++; fcmDeleteError?.let { throw it } },
        store = store,
        locale = { "de" },
    )

    private fun ok(registered: Boolean = true, optIn: Boolean = false) = MockResponse()
        .setHeader("Content-Type", "application/json")
        .setBody("""{"registered":$registered,"marketing_opt_in":$optIn}""")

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
    fun enableRegistersTheFcmTokenWithConsent() = runTest {
        server.enqueue(ok(optIn = true))
        val state = registrar().enable(marketingOptIn = true)
        assertEquals(ViewerPushState(true, true), state)
        val request = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("Bearer access-1", request.getHeader("Authorization"))
        assertEquals("device-1", request.getHeader("x-device-id"))
        val body = JSONObject(request.body.readUtf8())
        assertEquals("fcm-1", body.getString("token"))
        assertTrue(body.getBoolean("marketing_opt_in"))
        assertTrue(store.getBoolean(PushRegistrar.KEY_ENABLED))
    }

    @Test
    fun noAccessTokenMeansNoRequestAndNoFcmCall() = runTest {
        accessToken = null
        val registrar = registrar()
        for (call in listOf<suspend () -> Unit>(
            { registrar.enable(true) },
            { registrar.setConsent(true) },
            { registrar.state() },
            { registrar.disable() },
        )) {
            try {
                call()
                fail("expected NotSignedIn")
            } catch (_: EYZFlowPushException.NotSignedIn) {
            }
        }
        accessToken = "   "
        try {
            registrar.enable(null)
            fail("expected NotSignedIn for a blank token")
        } catch (_: EYZFlowPushException.NotSignedIn) {
        }
        assertEquals(0, server.requestCount)
        assertEquals(0, fcmCalls)
    }

    @Test
    fun disableWithNoAccessTokenStillDeletesTheFcmToken() = runTest {
        accessToken = null
        try {
            registrar().disable()
            fail("expected NotSignedIn")
        } catch (_: EYZFlowPushException.NotSignedIn) {
        }
        assertEquals(0, server.requestCount)
        assertEquals(1, fcmDeletes)
    }

    @Test
    fun disableWithoutARemoverLeavesTheFcmTokenAlone() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        PushRegistrar(
            api = PushApiClient(server.url("/").toString(), "sf-1"),
            accessTokens = { accessToken },
            deviceId = { "device-1" },
            fcmTokens = { fcmToken },
            fcmTokenRemover = null,
            store = store,
        ).disable()
        assertEquals("DELETE", server.takeRequest(1, TimeUnit.SECONDS)!!.method)
    }

    @Test
    fun aFailedFcmDeleteIsThrownWhenTheApiCallWorked() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        fcmDeleteError = java.io.IOException("offline")
        try {
            registrar().disable()
            fail("expected Firebase")
        } catch (_: EYZFlowPushException.Firebase) {
        }
        assertEquals(1, fcmDeletes)
    }

    @Test
    fun aFailedFcmDeleteDoesNotHideTheApiError() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        fcmDeleteError = java.io.IOException("offline")
        try {
            registrar().disable()
            fail("expected Unauthorized")
        } catch (_: EYZFlowPushException.Unauthorized) {
        }
        assertEquals(1, fcmDeletes)
    }

    @Test
    fun tokenRotationWithAFailingProviderIsRetriedLater() = runTest {
        server.enqueue(ok())
        var providerFails = false
        val registrar = PushRegistrar(
            api = PushApiClient(server.url("/").toString(), "sf-1"),
            accessTokens = { if (providerFails) throw IllegalStateException("session store broken") else accessToken },
            deviceId = { "device-1" },
            fcmTokens = { fcmToken },
            fcmTokenRemover = null,
            store = store,
        )
        registrar.enable(null)
        server.takeRequest(1, TimeUnit.SECONDS)
        providerFails = true
        try {
            registrar.onNewToken("fcm-2")
            fail("expected Unexpected")
        } catch (_: EYZFlowPushException.Unexpected) {
        }
        assertTrue(registrar.needsRegistration)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun anAccessTokenProviderThatThrowsIsALibraryError() = runTest {
        val registrar = PushRegistrar(
            api = PushApiClient(server.url("/").toString(), "sf-1"),
            accessTokens = { throw IllegalStateException("session store broken") },
            deviceId = { "device-1" },
            fcmTokens = { fcmToken },
            fcmTokenRemover = null,
            store = store,
        )
        try {
            registrar.enable(null)
            fail("expected Unexpected")
        } catch (e: EYZFlowPushException.Unexpected) {
            assertTrue(e.cause is IllegalStateException)
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun tokenRotationReRegistersWithoutTouchingConsent() = runTest {
        server.enqueue(ok(optIn = true))
        server.enqueue(ok(optIn = true))
        val registrar = registrar()
        registrar.enable(marketingOptIn = true)
        server.takeRequest(1, TimeUnit.SECONDS)

        val state = registrar.onNewToken("fcm-2")
        assertEquals(ViewerPushState(true, true), state)
        val request = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("PUT", request.method)
        assertEquals("/v1/content/storefront/sf-1/push-token", request.path)
        assertEquals("Bearer access-1", request.getHeader("Authorization"))
        assertEquals("device-1", request.getHeader("x-device-id"))
        val body = JSONObject(request.body.readUtf8())
        assertEquals("fcm-2", body.getString("token"))
        assertFalse("consent must carry over, not be sent", body.has("marketing_opt_in"))
    }

    @Test
    fun tokenRotationDoesNothingWhenPushIsOff() = runTest {
        assertNull(registrar().onNewToken("fcm-2"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun tokenRotationWhileSignedOutWaitsForTheNextSignIn() = runTest {
        server.enqueue(ok())
        val registrar = registrar()
        registrar.enable(null)
        server.takeRequest(1, TimeUnit.SECONDS)

        accessToken = null
        assertNull(registrar.onNewToken("fcm-2"))
        assertEquals(1, server.requestCount)
        assertTrue(registrar.needsRegistration)

        assertNull("still signed out: nothing sent", registrar.resumeIfNeeded())
        assertEquals(1, server.requestCount)

        accessToken = "access-2"
        fcmToken = "fcm-2"
        server.enqueue(ok())
        registrar.resumeIfNeeded()
        val request = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("Bearer access-2", request.getHeader("Authorization"))
        assertEquals("fcm-2", JSONObject(request.body.readUtf8()).getString("token"))
        assertFalse(registrar.needsRegistration)
    }

    @Test
    fun unauthorizedOnRotationIsThrownOnceAndRemembered() = runTest {
        server.enqueue(ok())
        server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        val registrar = registrar()
        registrar.enable(null)
        try {
            registrar.onNewToken("fcm-2")
            fail("expected Unauthorized")
        } catch (_: EYZFlowPushException.Unauthorized) {
        }
        assertEquals(2, server.requestCount)
        assertTrue(registrar.needsRegistration)
    }

    @Test
    fun disableDeletesAndStopsLaterRotations() = runTest {
        server.enqueue(ok())
        server.enqueue(MockResponse().setResponseCode(204))
        val registrar = registrar()
        registrar.enable(null)
        server.takeRequest(1, TimeUnit.SECONDS)
        registrar.disable()
        assertEquals("DELETE", server.takeRequest(1, TimeUnit.SECONDS)!!.method)
        assertFalse(registrar.isEnabled)
        assertEquals(1, fcmDeletes)

        assertNull(registrar.onNewToken("fcm-3"))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun disableStaysOffWhenTheRequestFails() = runTest {
        server.enqueue(ok())
        server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        val registrar = registrar()
        registrar.enable(null)
        try {
            registrar.disable()
            fail("expected Unauthorized")
        } catch (_: EYZFlowPushException.Unauthorized) {
        }
        assertFalse(registrar.isEnabled)
        assertEquals("the FCM token goes even when the API refused", 1, fcmDeletes)
    }

    @Test
    fun setConsentAndStateUseTheApi() = runTest {
        server.enqueue(ok(optIn = true))
        server.enqueue(ok(optIn = true))
        val registrar = registrar()
        assertEquals(ViewerPushState(true, true), registrar.setConsent(true))
        assertEquals("/v1/content/storefront/sf-1/push-token/consent", server.takeRequest(1, TimeUnit.SECONDS)!!.path)
        assertEquals(ViewerPushState(true, true), registrar.state())
        assertEquals("GET", server.takeRequest(1, TimeUnit.SECONDS)!!.method)
    }
}
