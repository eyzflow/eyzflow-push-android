package com.eyzflow.push

import kotlinx.coroutines.CancellationException
import java.util.Locale

/** Gives this device's FCM registration token. */
internal fun interface FcmTokenSource {
    suspend fun token(): String
}

/** Deletes this device's FCM registration token, so nothing sent to it arrives any more. */
internal fun interface FcmTokenRemover {
    suspend fun delete()
}

/**
 * When to register, re-register and remove this device's token. Free of Android and Firebase so it can be tested.
 *
 * Only signed-in viewers: every call asks [accessTokens] first and sends nothing without a token. A 401 is thrown to
 * the caller once; nothing here retries.
 */
internal class PushRegistrar(
    private val api: PushApiClient,
    private val accessTokens: AccessTokenProvider,
    private val deviceId: () -> String,
    private val fcmTokens: FcmTokenSource,
    private val fcmTokenRemover: FcmTokenRemover?,
    private val store: KeyValueStore,
    private val locale: () -> String? = { Locale.getDefault().language.takeIf { it.isNotEmpty() } },
) {
    /** Whether the app turned push on for this device and has not turned it off since. */
    val isEnabled: Boolean get() = store.getBoolean(KEY_ENABLED)

    /** A token rotation arrived when no viewer was signed in or before init; register at the next chance. */
    val needsRegistration: Boolean get() = store.getBoolean(KEY_PENDING)

    /** The app's access token. An error thrown by the app's provider comes back as [EYZFlowPushException.Unexpected]. */
    private suspend fun accessToken(): String? = try {
        accessTokens.accessToken()?.takeIf { it.isNotBlank() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: EYZFlowPushException) {
        throw e
    } catch (e: Exception) {
        throw EYZFlowPushException.Unexpected(e)
    }

    private suspend fun auth(): ViewerAuth {
        val token = accessToken() ?: throw EYZFlowPushException.NotSignedIn()
        return ViewerAuth(token, deviceId())
    }

    /** Gets the FCM token and registers it. [marketingOptIn] null keeps the viewer's earlier answer. */
    suspend fun enable(marketingOptIn: Boolean?): ViewerPushState {
        val auth = auth()
        val token = fcmTokens.token()
        val state = api.registerFcmToken(auth, token, locale(), marketingOptIn = marketingOptIn)
        store.putBoolean(KEY_ENABLED, true)
        store.remove(KEY_PENDING)
        return state
    }

    /**
     * FCM rotated the token. Registers the new one (consent carries over on the API) when push is on and a viewer is
     * signed in; else remembers to do it at the next [resumeIfNeeded]. Returns null when nothing was sent.
     */
    suspend fun onNewToken(token: String): ViewerPushState? {
        if (!isEnabled) return null
        val auth = try {
            auth()
        } catch (e: EYZFlowPushException) {
            // No viewer, or the app's provider failed: send the new token at the next chance either way.
            store.putBoolean(KEY_PENDING, true)
            if (e is EYZFlowPushException.NotSignedIn) return null
            throw e
        }
        return try {
            api.registerFcmToken(auth, token, locale()).also { store.remove(KEY_PENDING) }
        } catch (e: EYZFlowPushException) {
            store.putBoolean(KEY_PENDING, true)
            throw e
        }
    }

    /** Registers again when a token rotation could not be sent before. Returns null when nothing was due. */
    suspend fun resumeIfNeeded(): ViewerPushState? {
        if (!isEnabled || !needsRegistration) return null
        if (accessToken() == null) return null
        return enable(marketingOptIn = null)
    }

    /** The viewer's answer to "Get news and offers as notifications?". Register first ([enable]). */
    suspend fun setConsent(marketingOptIn: Boolean): ViewerPushState = api.setConsent(auth(), marketingOptIn)

    suspend fun state(): ViewerPushState = api.state(auth())

    /**
     * Removes this device's token from the API (sign-out, or notifications turned off) and deletes the FCM token on
     * the device. Push stays off on this device even when the request fails, so a later token rotation does not
     * register it again.
     *
     * The FCM token is deleted also when the request fails or no viewer is signed in any more: the API row may then
     * still point at the old viewer, but the token it holds no longer reaches this device. The API error is thrown
     * afterwards; a failed FCM delete is thrown only when the API request went through.
     */
    suspend fun disable() {
        store.putBoolean(KEY_ENABLED, false)
        store.remove(KEY_PENDING)
        val apiError = try {
            api.removeToken(auth())
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: EYZFlowPushException) {
            e
        }
        val deleteError = try {
            fcmTokenRemover?.delete()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: EYZFlowPushException) {
            e
        } catch (e: Exception) {
            EYZFlowPushException.Firebase(e)
        }
        (apiError ?: deleteError)?.let { throw it }
    }

    companion object {
        const val KEY_ENABLED = "eyzflow.push.enabled"
        const val KEY_PENDING = "eyzflow.push.pendingRegistration"
    }
}
