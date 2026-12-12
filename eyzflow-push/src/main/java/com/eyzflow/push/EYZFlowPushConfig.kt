package com.eyzflow.push

import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes

/**
 * Gives the library the signed-in viewer's access token. Return null when nobody is signed in: the library then makes
 * no request. Called before every request, so a refreshed token is picked up.
 */
public fun interface AccessTokenProvider {
    public suspend fun accessToken(): String?
}

/** Called when the viewer taps an EYZFlow notification. */
public fun interface OpenHandler {
    public fun onOpen(open: EYZFlowPushOpen)
}

/** Called for errors the app did not ask for directly, such as a failed re-registration after a token rotation. */
public fun interface ErrorHandler {
    public fun onError(error: EYZFlowPushException)
}

/**
 * Settings for [EYZFlowPush.init].
 *
 * @property storefrontId the EYZFlow storefront the app belongs to.
 * @property accessTokenProvider the signed-in viewer's access token, or null.
 * @property apiBaseUrl the EYZFlow API, without the `/v1` part.
 * @property deviceId the app's own device id; by default the one the EYZFlow players keep.
 * @property locale the language notifications should be in, such as `de`; by default the device language.
 * @property onOpen called on a notification tap; without it the library opens the link.
 * @property onError called for errors in background work (token rotation).
 * @property channelId the Android notification channel for EYZFlow notifications.
 * @property channelName the channel name people see in the system settings; by default "Notifications" (translated).
 * @property smallIcon a monochrome drawable for the status bar; by default the Firebase default icon, else the app icon.
 * @property color the accent colour of the notification.
 * @property deleteFcmTokenOnDisable whether [EYZFlowPush.disable] also deletes this device's FCM token, so campaigns
 *   for the signed-out viewer stop arriving even when the API could not be told. Turn it off only when the app uses
 *   the same FCM token for other messages and deletes it itself on sign-out.
 */
public class EYZFlowPushConfig @JvmOverloads constructor(
    public val storefrontId: String,
    public val accessTokenProvider: AccessTokenProvider,
    public val apiBaseUrl: String = EYZFlowPush.DEFAULT_API_BASE_URL,
    public val deviceId: String? = null,
    public val locale: String? = null,
    public val onOpen: OpenHandler? = null,
    public val onError: ErrorHandler? = null,
    public val channelId: String = EYZFlowPush.DEFAULT_CHANNEL_ID,
    public val channelName: String? = null,
    @param:DrawableRes public val smallIcon: Int = 0,
    @param:ColorInt public val color: Int? = null,
    public val deleteFcmTokenOnDisable: Boolean = true,
) {
    init {
        require(storefrontId.isNotBlank()) { "storefrontId is required" }
        require(channelId.isNotBlank()) { "channelId is required" }
    }
}
