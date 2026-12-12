package com.eyzflow.push

import java.util.UUID

/**
 * The id sent as `x-device-id`: the same one the EYZFlow players send, so a device counts once.
 *
 * Kept under [EYZFlowPush.DEVICE_ID_KEY]. A Flutter app that uses the EYZFlow Flutter player keeps it in
 * shared_preferences, which Android stores as `flutter.eyzflow.deviceId`; that one is used when present.
 */
internal class DeviceIdStore(
    private val store: KeyValueStore,
    private val flutterStore: KeyValueStore? = null,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private val lock = Any()

    fun get(): String = synchronized(lock) {
        store.getString(EYZFlowPush.DEVICE_ID_KEY)?.takeIf { it.isNotBlank() }?.let { return it }
        val id = flutterStore?.getString(FLUTTER_KEY)?.takeIf { it.isNotBlank() } ?: newId()
        store.putString(EYZFlowPush.DEVICE_ID_KEY, id)
        id
    }

    companion object {
        const val FLUTTER_KEY = "flutter." + EYZFlowPush.DEVICE_ID_KEY
    }
}
