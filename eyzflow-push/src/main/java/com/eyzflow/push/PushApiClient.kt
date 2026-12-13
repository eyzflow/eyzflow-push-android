package com.eyzflow.push

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Who a request is for: the viewer's access token and this device's id. */
internal data class ViewerAuth(val accessToken: String, val deviceId: String)

/**
 * The storefront push endpoints of the EYZFlow API. Plain requests with no state, so it can be tested against a mock
 * server. Never logs: the bodies carry tokens.
 */
internal class PushApiClient(
    apiBaseUrl: String,
    storefrontId: String,
    private val http: OkHttpClient = defaultHttpClient(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val storefrontUrl: HttpUrl = apiBaseUrl.trimEnd('/').toHttpUrl().newBuilder()
        .addPathSegment("v1")
        .addPathSegment("content")
        .addPathSegment("storefront")
        .addPathSegment(storefrontId)
        .build()

    private fun url(vararg segments: String): HttpUrl =
        storefrontUrl.newBuilder().apply { segments.forEach { addPathSegment(it) } }.build()

    /** GET push-config: no auth. */
    suspend fun pushConfig(): PushServerConfig {
        val json = call(Request.Builder().url(url("push-config")).get().build(), auth = null)
        return PushServerConfig(
            webPushPublicKey = json.optStringOrNull("web_push_public_key"),
            fcmEnabled = json.optBoolean("fcm_enabled", false),
        )
    }

    /** PUT push-token for an FCM token. [marketingOptIn] null leaves it out: the API keeps the viewer's answer. */
    suspend fun registerFcmToken(
        auth: ViewerAuth,
        token: String,
        locale: String?,
        platform: String = PLATFORM,
        marketingOptIn: Boolean? = null,
    ): ViewerPushState {
        val body = JSONObject()
            .put("provider", "fcm")
            .put("token", token)
            .put("platform", platform)
        if (!locale.isNullOrBlank()) body.put("locale", locale)
        if (marketingOptIn != null) body.put("marketing_opt_in", marketingOptIn)
        return state(call(Request.Builder().url(url("push-token")).put(body.toBody()).build(), auth))
    }

    /** PUT push-token/consent. 404 `no_push_token` when this device has not registered yet. */
    suspend fun setConsent(auth: ViewerAuth, marketingOptIn: Boolean): ViewerPushState {
        val body = JSONObject().put("marketing_opt_in", marketingOptIn)
        return state(call(Request.Builder().url(url("push-token", "consent")).put(body.toBody()).build(), auth))
    }

    /** GET push-token. */
    suspend fun state(auth: ViewerAuth): ViewerPushState =
        state(call(Request.Builder().url(url("push-token")).get().build(), auth))

    /** DELETE push-token: 204. */
    suspend fun removeToken(auth: ViewerAuth) {
        call(Request.Builder().url(url("push-token")).delete().build(), auth)
    }

    /**
     * POST push-opens: 204. Credits a tap to its campaign or journey step. Repeats only move the last-opened time.
     */
    suspend fun reportOpen(auth: ViewerAuth, ref: PushOpenRef) {
        val body = when (ref) {
            is PushOpenRef.Campaign -> JSONObject().put("campaign_id", ref.campaignId)
            is PushOpenRef.Journey -> JSONObject()
                .put("journey_id", ref.journeyId)
                .put("journey_step_id", ref.journeyStepId)
        }
        call(Request.Builder().url(url("push-opens")).post(body.toBody()).build(), auth)
    }

    private fun state(json: JSONObject) = ViewerPushState(
        registered = json.optBoolean("registered", false),
        marketingOptIn = json.optBoolean("marketing_opt_in", false),
    )

    private suspend fun call(request: Request, auth: ViewerAuth?): JSONObject = withContext(io) {
        val withHeaders = try {
            val builder = request.newBuilder()
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
            if (auth != null) {
                builder.header("Authorization", "Bearer ${auth.accessToken}")
                builder.header("x-device-id", auth.deviceId)
            }
            builder.build()
        } catch (_: IllegalArgumentException) {
            // OkHttp refuses line breaks and non-ASCII characters in header values. Its message quotes the value,
            // which may be the access token, so only the type is kept.
            throw EYZFlowPushException.Unexpected(IllegalArgumentException("Invalid header value"))
        }
        try {
            http.newCall(withHeaders).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw errorOf(response.code, text)
                if (response.code == 204 || text.isBlank()) JSONObject() else JSONObject(text)
            }
        } catch (e: EYZFlowPushException) {
            throw e
        } catch (e: IOException) {
            throw EYZFlowPushException.Network(e)
        } catch (e: JSONException) {
            throw EYZFlowPushException.Network(e)
        }
    }

    companion object {
        const val PLATFORM = "android"
        val USER_AGENT = "eyzflow-push-android/${BuildConfig.VERSION_NAME}"
        private val JSON = "application/json; charset=utf-8".toMediaType()

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .build()

        private fun JSONObject.toBody(): RequestBody = toString().toRequestBody(JSON)

        private fun JSONObject.optStringOrNull(key: String): String? =
            if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

        /**
         * The API's errors: `{ "code": "...", "message": "..." }` from the push endpoints, `{ "errorCode": ... }` from
         * others, and `message` as a list for validation errors.
         */
        internal fun errorOf(status: Int, text: String): EYZFlowPushException {
            val json = try {
                JSONObject(text)
            } catch (_: JSONException) {
                null
            }
            val code = json?.let { it.optStringOrNull("code") ?: it.optStringOrNull("errorCode") }
            val message = when (val m = json?.opt("message")) {
                is String -> m
                is JSONArray -> (0 until m.length()).joinToString("; ") { m.optString(it) }
                else -> json?.optStringOrNull("error") ?: "Request failed"
            }
            return if (status == 401) EYZFlowPushException.Unauthorized(code) else EYZFlowPushException.Api(status, code, message)
        }
    }
}
