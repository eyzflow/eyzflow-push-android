package com.eyzflow.push.example

import com.eyzflow.push.EYZFlowPushOpen
import kotlinx.coroutines.flow.MutableStateFlow

/** Stands in for the app's sign-in. Paste a viewer access token in the example screen to try it. */
object Session {
    @Volatile var accessToken: String? = null
    val lastOpen = MutableStateFlow<EYZFlowPushOpen?>(null)
}
