package com.eyzflow.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceIdStoreTest {
    private val uuidV4 = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

    @Test
    fun keyMatchesThePlayers() {
        assertEquals("eyzflow.deviceId", EYZFlowPush.DEVICE_ID_KEY)
        assertEquals("flutter.eyzflow.deviceId", DeviceIdStore.FLUTTER_KEY)
    }

    @Test
    fun readsTheStoredId() {
        val store = MemoryStore(mapOf("eyzflow.deviceId" to "existing-id"))
        assertEquals("existing-id", DeviceIdStore(store).get())
    }

    @Test
    fun createsAUuidV4OnceAndKeepsIt() {
        val store = MemoryStore()
        val first = DeviceIdStore(store).get()
        assertTrue(first, uuidV4.matches(first))
        assertEquals(first, store.getString("eyzflow.deviceId"))
        assertEquals(first, DeviceIdStore(store).get())
    }

    @Test
    fun reusesTheFlutterPlayersId() {
        val store = MemoryStore()
        val flutter = MemoryStore(mapOf("flutter.eyzflow.deviceId" to "flutter-id"))
        assertEquals("flutter-id", DeviceIdStore(store, flutter).get())
        assertEquals("flutter-id", store.getString("eyzflow.deviceId"))
    }

    @Test
    fun ownIdWinsOverFlutter() {
        val store = MemoryStore(mapOf("eyzflow.deviceId" to "own"))
        val flutter = MemoryStore(mapOf("flutter.eyzflow.deviceId" to "flutter-id"))
        assertEquals("own", DeviceIdStore(store, flutter).get())
    }

    @Test
    fun blankStoredIdIsReplaced() {
        val store = MemoryStore(mapOf("eyzflow.deviceId" to " "))
        assertEquals("fresh", DeviceIdStore(store, newId = { "fresh" }).get())
    }
}
