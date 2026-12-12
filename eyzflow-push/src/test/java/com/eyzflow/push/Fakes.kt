package com.eyzflow.push

internal class MemoryStore(initial: Map<String, Any> = emptyMap()) : KeyValueStore {
    val values = initial.toMutableMap()
    override fun getString(key: String): String? = values[key] as? String
    override fun putString(key: String, value: String) { values[key] = value }
    override fun getBoolean(key: String): Boolean = values[key] as? Boolean ?: false
    override fun putBoolean(key: String, value: Boolean) { values[key] = value }
    override fun remove(key: String) { values.remove(key) }
}
