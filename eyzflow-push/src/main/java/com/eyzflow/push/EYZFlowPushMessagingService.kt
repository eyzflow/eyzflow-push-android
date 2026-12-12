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
    /**
     * A new token from getToken-style registration, which the library uses. Firebase Messaging 25.1.3 deprecates it
     * along with getToken. Firebase delivers it and [onRegistered] as separate events; should both report the same
     * token, the second registration is a harmless repeat of the same PUT.
     */
    @Deprecated("Firebase Messaging 25.1.3 deprecates onNewToken in favour of onRegistered; both are handled.")
    override fun onNewToken(token: String) {
        EYZFlowPush.onNewToken(applicationContext, token)
    }

    /** A new token from register()-style registration (Firebase Messaging 25.1.3). */
    override fun onRegistered(token: String) {
        EYZFlowPush.onNewToken(applicationContext, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        EYZFlowPush.handleMessage(applicationContext, message)
    }
}
