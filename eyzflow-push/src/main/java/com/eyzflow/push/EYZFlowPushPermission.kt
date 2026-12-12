package com.eyzflow.push

import android.Manifest
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Asks for the Android 13+ notification permission with the Activity Result API. Create it in the activity's
 * `onCreate` (before it starts), then call [request] when the viewer chose to get notifications.
 *
 * Below Android 13 there is no prompt: [request] answers at once with whether notifications are on.
 */
public class EYZFlowPushPermission private constructor(
    private val activity: ComponentActivity,
    private val onResult: (granted: Boolean) -> Unit,
) {
    private val launcher: ActivityResultLauncher<String> =
        activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            onResult(granted && EYZFlowPush.hasNotificationPermission(activity))
        }

    /** Shows the system prompt when needed; [onResult] gets the answer. */
    public fun request() {
        if (EYZFlowPush.hasNotificationPermission(activity) || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            onResult(EYZFlowPush.hasNotificationPermission(activity))
            return
        }
        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** True when Android suggests explaining why before asking again (the viewer said no once). */
    public fun shouldShowRationale(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)

    public companion object {
        /** Registers the permission request on [activity]. Call it in `onCreate`. */
        @JvmStatic
        public fun register(activity: ComponentActivity, onResult: (granted: Boolean) -> Unit): EYZFlowPushPermission =
            EYZFlowPushPermission(activity, onResult)
    }
}
