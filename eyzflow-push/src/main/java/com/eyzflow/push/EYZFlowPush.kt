package com.eyzflow.push

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.google.android.gms.tasks.Task
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * EYZFlow storefront push notifications for Android apps.
 *
 * Call [init] in `Application.onCreate`, then [enable] once the viewer is signed in and allowed notifications.
 * Ask for marketing consent separately and send the answer with [enable] or [setConsent]. Call [disable] on sign-out.
 */
public object EYZFlowPush {
    /** The EYZFlow API. */
    public const val DEFAULT_API_BASE_URL: String = "https://api.eyzflow.com"

    /** The notification channel the library creates unless the config names another. */
    public const val DEFAULT_CHANNEL_ID: String = "eyzflow_push"

    /** The SharedPreferences file the library keeps its values in. */
    public const val PREFERENCES_NAME: String = "eyzflow"

    /** The key of the device id the EYZFlow players send as `x-device-id`. */
    public const val DEVICE_ID_KEY: String = "eyzflow.deviceId"

    /** Data keys of EYZFlow messages. */
    public const val DATA_CAMPAIGN_ID: String = PushMessages.KEY_CAMPAIGN_ID
    public const val DATA_LINK: String = PushMessages.KEY_LINK
    public const val DATA_JOURNEY_ID: String = PushMessages.KEY_JOURNEY_ID
    public const val DATA_JOURNEY_STEP_ID: String = PushMessages.KEY_JOURNEY_STEP_ID

    private const val FLUTTER_PREFERENCES = "FlutterSharedPreferences"

    // Background work reports through runReporting; the handler is a backstop so nothing launched here can end the
    // app's process.
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> },
    )

    // Holds the application context only, which lives as long as the process.
    @SuppressLint("StaticFieldLeak")
    @Volatile
    private var state: Initialized? = null

    private class Initialized(
        val context: Context,
        val config: EYZFlowPushConfig,
        val registrar: PushRegistrar,
        val opens: OpenReporter,
        val api: PushApiClient,
        val deviceIds: DeviceIdStore,
        val style: NotificationStyle,
    )

    private fun requireState(): Initialized = state ?: throw EYZFlowPushException.NotInitialized()

    /** Whether [init] was called. */
    @JvmStatic
    public val isInitialized: Boolean get() = state != null

    /**
     * Sets the library up and creates the notification channel. Call it in `Application.onCreate`, so it is ready
     * when Firebase starts the app for a message or a new token. Calling it again replaces the config.
     */
    @JvmStatic
    public fun init(context: Context, config: EYZFlowPushConfig) {
        val app = context.applicationContext
        val store = SharedPreferencesStore(app.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE))
        val flutter = SharedPreferencesStore(app.getSharedPreferences(FLUTTER_PREFERENCES, Context.MODE_PRIVATE))
        val deviceIds = DeviceIdStore(store, flutter)
        val api = PushApiClient(config.apiBaseUrl, config.storefrontId)
        val ownDeviceId = config.deviceId?.takeIf { it.isNotBlank() }
        val registrar = PushRegistrar(
            api = api,
            accessTokens = config.accessTokenProvider,
            deviceId = { ownDeviceId ?: deviceIds.get() },
            fcmTokens = FcmTokenSource { firebaseToken() },
            fcmTokenRemover = if (config.deleteFcmTokenOnDisable) FcmTokenRemover { deleteFirebaseToken() } else null,
            store = store,
            locale = { config.locale ?: java.util.Locale.getDefault().language.takeIf { it.isNotEmpty() } },
        )
        val opens = OpenReporter(
            api = api,
            accessTokens = config.accessTokenProvider,
            deviceId = { ownDeviceId ?: deviceIds.get() },
            store = store,
        )
        val style = NotificationStyle(config.channelId, config.channelName, config.smallIcon, config.color)
        state = Initialized(app, config, registrar, opens, api, deviceIds, style)
        NotificationPresenter.createChannel(app, style)
        // Firebase shows notifications that arrive in the background on the channel the app's manifest names, and on
        // a generic channel when that one does not exist. Make sure it exists.
        NotificationPresenter.manifestChannelId(app)?.takeIf { it != style.channelId }?.let { channelId ->
            NotificationPresenter.createChannel(app, style.copy(channelId = channelId))
        }
        if (registrar.isEnabled && registrar.needsRegistration) {
            scope.launch { runReporting { registrar.resumeIfNeeded() } }
        }
        if (opens.pending.isNotEmpty()) scope.launch { runReporting { opens.flush() } }
    }

    /**
     * Registers this device for the signed-in viewer: gets the FCM token and sends it to EYZFlow.
     *
     * @param marketingOptIn the viewer's answer to "Get news and offers as notifications?"; null keeps the answer
     *   given before (no for a device that never answered).
     * @throws EYZFlowPushException.NotSignedIn when the access token provider gives no token (nothing is sent).
     */
    @JvmStatic
    public suspend fun enable(marketingOptIn: Boolean? = null): ViewerPushState {
        val s = requireState()
        val result = s.registrar.enable(marketingOptIn)
        // A viewer is signed in now: send the taps that waited for one, without holding up the answer.
        scope.launch { runReporting { s.opens.flush() } }
        return result
    }

    /**
     * Sends notification taps that arrived while no viewer was signed in. The library does this itself at [init] and
     * after [enable]; call it after sign-in when the app does not call [enable] then. Never throws for a failed send:
     * a tap is tried once more later, then dropped, and taps older than 24 hours are dropped unsent.
     */
    @JvmStatic
    public fun sendPendingOpens() {
        val s = state ?: return
        scope.launch { runReporting { s.opens.flush() } }
    }

    /** Saves the viewer's marketing consent for this device. Register first: 404 `no_push_token` otherwise. */
    @JvmStatic
    public suspend fun setConsent(marketingOptIn: Boolean): ViewerPushState =
        requireState().registrar.setConsent(marketingOptIn)

    /** Whether this device is registered and the viewer agreed to campaigns on it, as the API knows it. */
    @JvmStatic
    public suspend fun state(): ViewerPushState = requireState().registrar.state()

    /**
     * Turns push off on this device: removes the token from the API and deletes the FCM token (unless the config's
     * `deleteFcmTokenOnDisable` is false). Call it on sign-out, while the access token still works, or when the viewer
     * turns notifications off. Push stays off on this device until the next [enable].
     *
     * The FCM token is deleted even when the API request fails or no viewer is signed in any more, so campaigns for the
     * old viewer stop arriving either way. The API error is thrown after that.
     */
    @JvmStatic
    public suspend fun disable() {
        val s = requireState()
        // Taps still waiting belong to the viewer who signs out; never credit them to the next one.
        s.opens.clear()
        s.registrar.disable()
    }

    /** Whether the app turned push on for this device ([enable]) and has not turned it off ([disable]). */
    @JvmStatic
    public val isEnabled: Boolean get() = state?.registrar?.isEnabled ?: false

    /** The storefront's public push setup (no sign-in needed). */
    @JvmStatic
    public suspend fun serverConfig(): PushServerConfig = requireState().api.pushConfig()

    /** The id sent as `x-device-id`. */
    @JvmStatic
    public fun deviceId(): String {
        val s = requireState()
        return s.config.deviceId?.takeIf { it.isNotBlank() } ?: s.deviceIds.get()
    }

    // --- Notifications and taps ---

    /** Whether the app may show notifications: the Android 13+ permission and the app's notification switch. */
    @JvmStatic
    public fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** Creates the notification channel; [init] does this already. */
    @JvmStatic
    public fun createNotificationChannel(context: Context) {
        NotificationPresenter.createChannel(context.applicationContext, styleFor(context))
    }

    private fun styleFor(context: Context): NotificationStyle =
        state?.style ?: NotificationPresenter.defaultStyle(context.applicationContext)

    /**
     * Handles a notification tap. Call it from the launcher activity's `onCreate` and `onNewIntent`. Reports the open
     * to EYZFlow in the background (campaigns and journeys get revenue credit for it), then calls the config's
     * `onOpen`, or opens the link. Returns true when the intent came from an EYZFlow notification.
     * An intent is handled once, also across configuration changes, and an activity reopened from Recents does not
     * replay the tap.
     */
    @JvmStatic
    public fun handleIntent(intent: Intent?): Boolean {
        val extras = intent?.extras ?: return false
        val open = PushMessages.openOf(extras.toMap(), intent.flags) ?: return false
        intent.putExtra(PushMessages.EXTRA_HANDLED, true)
        val s = state
        val ref = PushMessages.refOf(open)
        if (s != null && ref != null) {
            // Never awaited: the link opens at once, whatever the request does.
            scope.launch { runReporting { s.opens.report(ref) } }
        }
        val handler = s?.config?.onOpen
        if (handler != null) {
            handler.onOpen(open)
        } else if (s != null) {
            openLink(s.context, open.link)
        }
        return true
    }

    /** The tap an intent carries, without handling or reporting it. */
    @JvmStatic
    public fun openOf(intent: Intent?): EYZFlowPushOpen? =
        intent?.extras?.let { PushMessages.openOf(it.toMap(), intent.flags) }

    /**
     * Opens a notification link: https in the browser (or the app that owns the domain), other schemes as the app's
     * own links, this app first. Returns false when nothing could open it.
     */
    @JvmStatic
    public fun openLink(context: Context, link: String?): Boolean {
        val kind = PushMessages.linkKind(link)
        if (kind == PushMessages.LinkKind.NONE) return false
        val uri = link!!.trim().toUri()
        val view = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (kind == PushMessages.LinkKind.APP) {
            try {
                context.startActivity(Intent(view).setPackage(context.packageName))
                return true
            } catch (_: ActivityNotFoundException) {
                // Not this app's link: let the system pick.
            }
        }
        return try {
            context.startActivity(view)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    // --- For apps with their own FirebaseMessagingService ---

    /**
     * Shows an EYZFlow message. Call it from your own `FirebaseMessagingService.onMessageReceived`. Blocking (it may
     * download the image), which is fine there. Returns true when a notification was shown.
     */
    @JvmStatic
    public fun handleMessage(context: Context, message: RemoteMessage): Boolean {
        val notification = message.notification
        val data = message.data
        val content = PushContent(
            title = notification?.title ?: data["title"],
            body = notification?.body ?: data["body"],
            imageUrl = notification?.imageUrl?.toString() ?: data["image"],
            data = data.toMap(),
        )
        return NotificationPresenter.show(context.applicationContext, content, styleFor(context))
    }

    /** Whether a message is from EYZFlow: a campaign push or a journey push. For apps with their own service. */
    @JvmStatic
    public fun isEYZFlowMessage(message: RemoteMessage): Boolean = PushMessages.isEYZFlowData(message.data)

    /** Re-registers a rotated token. Call it from your own `FirebaseMessagingService.onNewToken`. */
    @JvmStatic
    public fun onNewToken(context: Context, token: String) {
        val s = state
        if (s == null) {
            // Started by Firebase before init: register at the next init.
            val store = SharedPreferencesStore(
                context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE),
            )
            if (store.getBoolean(PushRegistrar.KEY_ENABLED)) store.putBoolean(PushRegistrar.KEY_PENDING, true)
            return
        }
        scope.launch { runReporting { s.registrar.onNewToken(token) } }
    }

    private suspend fun runReporting(block: suspend () -> Unit) {
        reportingErrors({ error -> state?.config?.onError?.onError(error) }, block)
    }

    // Firebase Messaging 25.1.3 (the version the BOM pins) deprecates getToken in favour of register() +
    // onRegistered, which give no answer to wait for. getToken still returns the current token, which is what enable() needs. An app that opts in to the new
    // registration (meta-data firebase_messaging_installation_id_enabled) gets a failed task here: a Firebase error.
    @Suppress("DEPRECATION")
    private suspend fun firebaseToken(): String = suspendCancellableCoroutine { cont ->
        val task = try {
            FirebaseMessaging.getInstance().token
        } catch (e: IllegalStateException) {
            cont.resumeWithException(EYZFlowPushException.Firebase(e))
            return@suspendCancellableCoroutine
        }
        task.addOnCompleteListener { done ->
            val token = if (done.isSuccessful) done.result else null
            if (!token.isNullOrBlank()) {
                cont.resume(token)
            } else {
                cont.resumeWithException(EYZFlowPushException.Firebase(done.exception ?: IllegalStateException("empty token")))
            }
        }
    }

    // deleteToken is deprecated in Firebase Messaging 25.1.3 like getToken. It fails for apps on the new registration,
    // which unregister() serves instead.
    @Suppress("DEPRECATION")
    private suspend fun deleteFirebaseToken() {
        val messaging = try {
            FirebaseMessaging.getInstance()
        } catch (e: IllegalStateException) {
            throw EYZFlowPushException.Firebase(e)
        }
        try {
            messaging.deleteToken().await()
        } catch (_: IllegalStateException) {
            messaging.unregister().await()
        }
    }

    /** Waits for a Firebase task; a failed task throws its exception. */
    private suspend fun <T> Task<T>.await(): T? = suspendCancellableCoroutine { cont ->
        addOnCompleteListener { done ->
            if (done.isSuccessful) {
                cont.resume(done.result)
            } else {
                cont.resumeWithException(done.exception ?: IllegalStateException("Firebase task failed"))
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun Bundle.toMap(): Map<String, Any?> = keySet().associateWith { key -> get(key) }
}
