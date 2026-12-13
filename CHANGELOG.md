## 0.2.0 (2026-12-13)

Install as `com.github.eyzflow:eyzflow-push-android:v0.2.0`.

- Notification taps are reported to EYZFlow (`POST .../push-opens`), so
  campaigns and journeys get revenue credit for them. `handleIntent` does it
  in the background; the link opens at once either way.
- A tap while no viewer is signed in is kept and sent after sign-in (at
  `init`, after `enable`, or with the new `sendPendingOpens()`), and dropped
  after 24 hours. A failed request is tried once more, then dropped. `disable`
  forgets waiting taps.
- Journey pushes: `EYZFlowPushOpen` has `journeyId` and `journeyStepId`, and
  journey pushes tapped while the app was in the background are recognised.
  New data keys `DATA_JOURNEY_ID` and `DATA_JOURNEY_STEP_ID`.
- `isEYZFlowMessage(message)` for apps with their own messaging service: true
  for campaign and journey pushes.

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
