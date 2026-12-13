package com.eyzflow.push

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Reports notification taps to EYZFlow (`POST .../push-opens`), which credits campaigns and journeys with the
 * revenue that follows. Free of Android so it can be tested.
 *
 * A tap is kept on the device until it is sent: while no viewer is signed in it waits for the next sign-in, and it is
 * dropped after [MAX_AGE_MS]. A failed request is tried once more at the next chance, then dropped; an answer the API
 * refused (4xx) is dropped at once. Nothing here throws to the caller except cancellation, so a tap is never blocked.
 */
internal class OpenReporter(
    private val api: PushApiClient,
    private val accessTokens: AccessTokenProvider,
    private val deviceId: () -> String,
    private val store: KeyValueStore,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

    internal data class Pending(val ref: PushOpenRef, val tappedAt: Long, val attempts: Int)

    /** The taps waiting to be sent. */
    internal val pending: List<Pending> get() = read()

    /** Keeps [ref] and sends it with any taps still waiting. */
    suspend fun report(ref: PushOpenRef) {
        mutex.withLock {
            val list = read().filterNot { it.ref == ref } + Pending(ref, now(), 0)
            write(list.takeLast(MAX_PENDING))
        }
        flush()
    }

    /** Sends the taps still waiting, when a viewer is signed in. */
    suspend fun flush() {
        mutex.withLock {
            val cutoff = now() - MAX_AGE_MS
            val waiting = read().filter { it.tappedAt in cutoff..now() }
            if (waiting.isEmpty()) {
                write(emptyList())
                return
            }
            val token = accessToken()
            if (token == null) {
                write(waiting)
                return
            }
            val auth = ViewerAuth(token, deviceId())
            val left = waiting.mapNotNull { open ->
                try {
                    api.reportOpen(auth, open.ref)
                    null
                } catch (e: CancellationException) {
                    write(waiting)
                    throw e
                } catch (e: EYZFlowPushException.Api) {
                    if (e.status in 400..499 && e.status != 408 && e.status != 429) null else retryOrDrop(open)
                } catch (e: Exception) {
                    retryOrDrop(open)
                }
            }
            write(left)
        }
    }

    /** Forgets every waiting tap: the viewer signed out, so none is credited to the next one. */
    suspend fun clear() {
        mutex.withLock { store.remove(KEY_PENDING) }
    }

    private fun retryOrDrop(open: Pending): Pending? =
        if (open.attempts + 1 >= MAX_ATTEMPTS) null else open.copy(attempts = open.attempts + 1)

    /** The app's access token, or null when nobody is signed in or the app's provider failed. */
    private suspend fun accessToken(): String? = try {
        accessTokens.accessToken()?.takeIf { it.isNotBlank() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun read(): List<Pending> {
        val text = store.getString(KEY_PENDING) ?: return emptyList()
        return try {
            val array = JSONArray(text)
            (0 until array.length()).mapNotNull { i -> decode(array.optJSONObject(i)) }
        } catch (_: JSONException) {
            emptyList()
        }
    }

    private fun write(list: List<Pending>) {
        if (list.isEmpty()) {
            store.remove(KEY_PENDING)
            return
        }
        val array = JSONArray()
        list.forEach { array.put(encode(it)) }
        store.putString(KEY_PENDING, array.toString())
    }

    private fun encode(open: Pending): JSONObject {
        val json = JSONObject().put("at", open.tappedAt).put("attempts", open.attempts)
        when (val ref = open.ref) {
            is PushOpenRef.Campaign -> json.put("campaign_id", ref.campaignId)
            is PushOpenRef.Journey -> json.put("journey_id", ref.journeyId).put("journey_step_id", ref.journeyStepId)
        }
        return json
    }

    private fun decode(json: JSONObject?): Pending? {
        if (json == null) return null
        val campaignId = json.optString("campaign_id").takeIf { it.isNotEmpty() }
        val journeyId = json.optString("journey_id").takeIf { it.isNotEmpty() }
        val stepId = json.optString("journey_step_id").takeIf { it.isNotEmpty() }
        val ref = when {
            campaignId != null -> PushOpenRef.Campaign(campaignId)
            journeyId != null && stepId != null -> PushOpenRef.Journey(journeyId, stepId)
            else -> return null
        }
        return Pending(ref, json.optLong("at", 0L), json.optInt("attempts", 0))
    }

    companion object {
        const val KEY_PENDING = "eyzflow.push.pendingOpens"
        const val MAX_AGE_MS = 24L * 60 * 60 * 1000
        const val MAX_ATTEMPTS = 2
        const val MAX_PENDING = 20
    }
}
