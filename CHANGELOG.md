## 0.1.0 (2026-12-12)

First version, installable from JitPack as
`com.github.eyzflow:eyzflow-push-android:v0.1.0`.

- `EYZFlowPush.init`: one storefront, the viewer's access token through a
  suspending provider, optional API base URL, device id, locale, notification
  channel, icon and colour.
- `enable(marketingOptIn)`: gets the FCM token and registers it with
  `PUT .../push-token`. `null` keeps the answer EYZFlow already has.
- `setConsent`, `state`, `serverConfig`, `disable`, `deviceId`.
- `disable` removes the token from EYZFlow and deletes the FCM token on the
  device, also when the request fails or the viewer is already signed out.
- Rotated FCM tokens are registered again; a rotation that arrives while no
  viewer is signed in is sent at the next start with a viewer.
- Notifications that arrive while the app is open are shown, with the campaign
  image when it loads.
- `handleIntent` routes taps to `onOpen`, or opens the link, once per tap. An
  activity reopened from Recents does not replay it.
- `EYZFlowPushPermission` for the Android 13+ notification prompt.
- Device id shared with the EYZFlow players (`eyzflow.deviceId`).
- Errors from background work go to `onError` and never end the app's process.
