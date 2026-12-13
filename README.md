# eyzflow-push-android

Push notifications from an EYZFlow storefront, for Android apps.

The library:

- registers the signed-in viewer's FCM token with EYZFlow, and again whenever
  Firebase rotates it;
- keeps the viewer's answer to "Get news and offers as notifications?"
  (marketing consent), separate from the system permission prompt;
- shows notifications that arrive while the app is open, with the campaign
  image;
- routes taps to your app, or opens the campaign link;
- reports each tap to EYZFlow, so campaigns and journeys get revenue credit;
- removes the token when the viewer signs out or turns notifications off.

It never registers anonymous visitors: without a viewer access token it makes
no request.

## Requirements

- Android 6.0 (API 23) or later. The library compiles against SDK 36.
- Kotlin or Java, JDK 17 or later for the build.
- Firebase Cloud Messaging (the library brings Firebase BOM 34.19.0).
- A Firebase project for the storefront, connected in the EYZFlow dashboard.

## Install

From [JitPack](https://jitpack.io/#eyzflow/eyzflow-push-android), which builds
the library from a git tag. Add the repository in `settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```

Then depend on the library:

```kotlin
// app/build.gradle.kts
dependencies {
    implementation("com.github.eyzflow:eyzflow-push-android:v0.2.0")
}
```

To work on the library next to your app, add this repository as a git
submodule (for example in `eyzflow-push-android/`) and include it as a
composite build in `settings.gradle.kts`; the dependency above then resolves to
the local copy:

```kotlin
includeBuild("eyzflow-push-android") {
    dependencySubstitution {
        substitute(module("com.github.eyzflow:eyzflow-push-android")).using(project(":eyzflow-push"))
    }
}
```

The included build uses its own Android Gradle plugin version (see
`gradle/libs.versions.toml`); keep yours compatible.

## Storefront setup

Push needs a few things on the storefront side first. Do them once per
storefront.

1. **Firebase project.** Use one Firebase project per storefront. Add your
   Android app (package name) to it. Add the iOS app too if there is one.
2. **App config file.** Download `google-services.json` into `app/` and apply
   the `com.google.gms.google-services` Gradle plugin. Never commit this file
   to a public repo.
3. **APNs key** (only for the iOS app of the same storefront). In the Apple
   Developer account, create an APNs auth key (.p8) and upload it in Firebase:
   Project settings, Cloud Messaging, Apple app configuration.
4. **Dashboard.** In the EYZFlow dashboard, open the storefront's Push
   settings and paste the Firebase service account JSON (Firebase: Project
   settings, Service accounts, Generate new private key). The website's Web
   Push (VAPID) keys are made there too; apps do not need them.

`EYZFlowPush.serverConfig()` tells you whether the storefront sends to apps
(`fcmEnabled`).

### Manifest

The library declares the `POST_NOTIFICATIONS` and `INTERNET` permissions and a
`FirebaseMessagingService`. In your `AndroidManifest.xml`, inside
`<application>`, point Firebase's background notifications at the library's
channel, so all EYZFlow notifications share one channel:

```xml
<meta-data
    android:name="com.google.firebase.messaging.default_notification_channel_id"
    android:value="@string/eyzflow_push_default_channel_id" />
<!-- A monochrome status bar icon. -->
<meta-data
    android:name="com.google.firebase.messaging.default_notification_icon"
    android:resource="@drawable/ic_notification" />
```

The library does not set the channel meta-data itself, so it never clashes
with yours. If you already name your own channel there, keep it: `init`
creates the channel your manifest names when it does not exist yet. If another
library you use sets it, add `xmlns:tools="http://schemas.android.com/tools"`
to `<manifest>` and `tools:replace="android:value"` to your `<meta-data>`.

If you set `channelId` in `EYZFlowPushConfig`, use the same id in the
meta-data.

## Quick start

```kotlin
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        EYZFlowPush.init(
            this,
            EYZFlowPushConfig(
                storefrontId = "your-storefront-id",
                accessTokenProvider = { auth.currentViewerAccessToken() }, // or null
                smallIcon = R.drawable.ic_notification,
            ),
        )
    }
}
```

Call `init` in `Application.onCreate`, so the library is ready when Firebase
starts the app for a message or a new token.

After the viewer signs in, and at a moment that makes sense to them, ask for
the Android 13+ permission and turn push on:

```kotlin
class MainActivity : ComponentActivity() {
    private lateinit var permission: EYZFlowPushPermission

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        permission = EYZFlowPushPermission.register(this) { granted ->
            lifecycleScope.launch {
                try {
                    EYZFlowPush.enable(marketingOptIn = agreed)
                } catch (e: EYZFlowPushException) {
                    // See the API reference.
                }
            }
        }
        EYZFlowPush.handleIntent(intent)
    }
}
```

`enable` gets the FCM token and registers it. Call it again any time; it is
safe to repeat. It also works without the permission (the token is sent), but
nothing shows until the viewer allows notifications.

## Consent

Marketing consent is its own question. Ask it in your own words, then send the
answer. The library never assumes yes.

```kotlin
AlertDialog.Builder(this)
    .setTitle("Get news and offers as notifications?")
    .setPositiveButton("Yes") { _, _ -> lifecycleScope.launch { EYZFlowPush.enable(marketingOptIn = true) } }
    .setNegativeButton("No thanks") { _, _ -> lifecycleScope.launch { EYZFlowPush.enable(marketingOptIn = false) } }
    .show()

// Later, from a settings screen:
EYZFlowPush.setConsent(false)
val state = EYZFlowPush.state() // registered, marketingOptIn
```

Leave `marketingOptIn` out of `enable` (or pass `null`) to keep the answer
EYZFlow already has (a new device starts at false). `setConsent` before
`enable` fails with `no_push_token`.

## Sign-out and turning notifications off

Call `disable` **before** your app clears the viewer's session: removing the
token from EYZFlow needs the access token.

```kotlin
try {
    EYZFlowPush.disable() // removes the token from EYZFlow, deletes the FCM token
} catch (e: EYZFlowPushException) {
    // Push is off on this device anyway.
}
auth.signOut()
```

`disable` also deletes the device's FCM token, even when the request fails or
no viewer is signed in any more. So a signed-out device stops getting the
previous viewer's campaigns either way. The next `enable` gets a new token.
Push stays off on the device until then, and the error is still thrown so you
can retry.

If your app sends its own messages to the same FCM token, set
`deleteFcmTokenOnDisable = false` and delete or rotate the token yourself on
sign-out.

## Tap handling

Call `EYZFlowPush.handleIntent(intent)` in the launcher activity's `onCreate`
and `onNewIntent`. A tap on an EYZFlow notification gives an
`EYZFlowPushOpen`: `campaignId` for a campaign push, `journeyId` and
`journeyStepId` for a journey push, `link` (an https URL or your app's deep
link, null when the push has none) and the raw `data`.

Without `onOpen`, the library opens the link: https links in the app that
claims them or the browser, other schemes as your app's own links. With
`onOpen`, your app decides:

```kotlin
EYZFlowPushConfig(
    storefrontId = storefrontId,
    accessTokenProvider = tokenProvider,
    onOpen = { open ->
        if (!router.tryOpen(open.link)) EYZFlowPush.openLink(context, open.link) // the default
    },
)
```

Each tap is handled once: a configuration change does not repeat it, and
neither does reopening the app from Recents.

## Opens and revenue

`handleIntent` reports every tap on an EYZFlow notification to EYZFlow
(`POST .../push-opens`), with no code in your app. EYZFlow then gives the
campaign, or the journey step, revenue credit for what the viewer buys after
opening it, and counts the open in the dashboard.

- The report runs in the background. The link opens, or `onOpen` is called,
  at once, whatever the request does, and a failure never reaches your app
  (it goes to `onError` at most).
- A tap while no viewer is signed in is kept on the device and sent after
  sign-in: at the next `init` or `enable` with a viewer, or when you call
  `EYZFlowPush.sendPendingOpens()` (for apps that sign in without calling
  `enable`). A tap that waits longer than 24 hours is dropped.
- A failed request is tried once more at the next chance, then dropped.
- `disable` forgets taps still waiting, so they are never credited to the
  next viewer on the device.
- A push with neither a campaign nor a journey step sends nothing. Repeated
  reports of one tap only move its last-opened time.
- `openOf(intent)` reads a tap without reporting it.

### Your own FirebaseMessagingService

If the app already has one, remove the library's in your manifest and call it
from yours:

```xml
<service
    android:name="com.eyzflow.push.EYZFlowPushMessagingService"
    tools:node="remove" />
```

```kotlin
override fun onMessageReceived(message: RemoteMessage) {
    if (EYZFlowPush.isEYZFlowMessage(message)) { // a campaign or a journey push
        EYZFlowPush.handleMessage(this, message)
    } else {
        // Your own messages.
    }
}

override fun onNewToken(token: String) = EYZFlowPush.onNewToken(this, token)
override fun onRegistered(token: String) = EYZFlowPush.onNewToken(this, token)
```

## API reference

`EYZFlowPush.init(context, config)` sets the library up. Calling it again
replaces the config.

| `EYZFlowPushConfig` | |
|---|---|
| `storefrontId` | Required. The storefront's id. |
| `accessTokenProvider` | Required. `suspend () -> String?`: the viewer's access token, or null. Called before every request. |
| `apiBaseUrl` | Default `https://api.eyzflow.com`. |
| `deviceId` | Your own device id. Default: `eyzflow.deviceId` in SharedPreferences, the id the EYZFlow players use, created as a UUID v4 when missing. |
| `locale` | The language for notifications (`de`). Default: the device language. |
| `onOpen` | Tap handler. Without it the link opens. |
| `onError` | Errors from background work (rotated token, start-up). |
| `channelId`, `channelName` | Default id `eyzflow_push`, name "News and offers" (translated). |
| `smallIcon`, `color` | Status bar icon and accent colour. Default: Firebase's manifest values, else the app icon. |
| `deleteFcmTokenOnDisable` | Default true. See sign-out. |

| `EYZFlowPush` | |
|---|---|
| `enable(marketingOptIn: Boolean? = null)` | Gets the FCM token and registers it. Returns `ViewerPushState`. |
| `setConsent(Boolean)` | Saves the consent answer. |
| `state()` | `ViewerPushState(registered, marketingOptIn)` from EYZFlow. |
| `serverConfig()` | `PushServerConfig(webPushPublicKey, fcmEnabled)`. No sign-in needed. |
| `disable()` | Removes this device's token from EYZFlow and deletes the FCM token. |
| `isEnabled` | Whether push is on for this device (kept across starts). |
| `deviceId()` | The id sent as `x-device-id`. |
| `handleIntent(intent)` | Handles a tap and reports the open. Returns true for EYZFlow taps. |
| `openOf(intent)` | The tap an intent carries, without handling or reporting it. |
| `sendPendingOpens()` | Sends taps that waited for a signed-in viewer. See opens and revenue. |
| `isEYZFlowMessage(message)` | Whether a FCM message is a campaign or journey push. |
| `openLink(context, link)` | The default tap behaviour. |
| `hasNotificationPermission(context)` | The Android 13+ permission and the app's notification switch. |
| `handleMessage(context, message)`, `onNewToken(context, token)` | For apps with their own messaging service. |

All suspend functions are safe to call from the main thread.

Errors are `EYZFlowPushException` subclasses:

| Class | When |
|---|---|
| `NotSignedIn` | No access token. No request was made. |
| `Unauthorized` | 401: the API refused the access token (expired, or not valid for this storefront). Not retried. |
| `Api` | Any other API error, with `status` and `code` (`push_not_configured`, `token_required`, `no_push_token`, ...). |
| `Network` | No answer from the API, or a timeout. |
| `Firebase` | Firebase gave no token, or could not delete it. |
| `Unexpected` | Your access token provider threw, or a value could not be sent as a header. |
| `NotInitialized` | `init` was not called. |

The library never logs access tokens, FCM tokens or request bodies.

## Troubleshooting

- **`Firebase` error from `enable`**: `google-services.json` is missing, the
  google-services plugin is not applied, or the device has no Google Play
  services.
- **`Firebase` error with `firebase_messaging_installation_id_enabled` in the
  manifest**: that switch turns off the token API the library uses. Remove it.
- **`push_not_configured`**: paste the service account JSON in the
  dashboard's Push settings for this storefront.
- **`Unauthorized`**: refresh the viewer's session and call again. The library
  does not retry on its own.
- **Nothing shows on Android 13+**: the viewer must allow notifications; use
  `EYZFlowPushPermission`.
- **Background notifications land in a "Miscellaneous" channel**: add the
  `default_notification_channel_id` meta-data above.
- **Manifest merger fails on `default_notification_channel_id`**: another
  library sets it; add `tools:replace="android:value"` to yours.
- **A device counts twice in the dashboard**: pass the same `deviceId` your
  app sends to EYZFlow elsewhere, or let the library and the player share
  `eyzflow.deviceId`.

## Example

[`example/`](example) is a small app to try it: paste a viewer access token,
allow notifications, turn push on, answer the consent question, and see taps.
Put the storefront's `google-services.json` in `example/` and build with
`./gradlew :example:assembleDebug -PeyzflowStorefrontId=<id>
-PeyzflowApplicationId=<package name in Firebase>`.

## Checks

```sh
./gradlew :eyzflow-push:testDebugUnitTest :eyzflow-push:assembleRelease :eyzflow-push:lint :example:assembleDebug
```

## License

MIT. See [LICENSE](LICENSE).
