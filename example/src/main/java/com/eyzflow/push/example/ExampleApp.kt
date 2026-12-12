package com.eyzflow.push.example

import android.app.Application
import android.util.Log
import com.eyzflow.push.EYZFlowPush
import com.eyzflow.push.EYZFlowPushConfig

/** Sets EYZFlow push up once per process, so it is ready when Firebase starts the app for a message. */
class ExampleApp : Application() {
    override fun onCreate() {
        super.onCreate()
        EYZFlowPush.init(
            this,
            EYZFlowPushConfig(
                storefrontId = BuildConfig.STOREFRONT_ID.ifEmpty { "your-storefront-id" },
                // A real app returns its signed-in viewer's access token here, or null when signed out.
                accessTokenProvider = { Session.accessToken },
                apiBaseUrl = BuildConfig.API_BASE_URL,
                smallIcon = R.drawable.ic_notification,
                onOpen = { open -> Session.lastOpen.value = open },
                onError = { error -> Log.w("EYZFlowPushExample", error.message ?: "push error") },
            ),
        )
    }
}
