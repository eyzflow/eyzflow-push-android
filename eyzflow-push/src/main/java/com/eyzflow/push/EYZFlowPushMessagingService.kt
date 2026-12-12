package com.eyzflow.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Receives FCM messages and new tokens. Declared in the library manifest; apps with their own service remove it and
 * call [EYZFlowPush.handleMessage] and [EYZFlowPush.onNewToken] instead.
 *
 * Firebase shows notification messages itself while the app is in the background; this service shows them in the
 * foreground, and data messages always.
 */
public open class EYZFlowPushMessagingService : FirebaseMessagingService() {
    /** Firebase Messaging before 26 reports a new token here. */
    @Deprecated("Firebase Messaging 26 reports tokens through onRegistered; both are handled.")
    override fun onNewToken(token: String) {
        EYZFlowPush.onNewToken(applicationContext, token)
    }

    /** Firebase Messaging 26 and later report a new token here. */
    override fun onRegistered(token: String) {
        EYZFlowPush.onNewToken(applicationContext, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        EYZFlowPush.handleMessage(applicationContext, message)
    }
}
