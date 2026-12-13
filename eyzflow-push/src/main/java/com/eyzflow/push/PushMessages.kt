package com.eyzflow.push

import java.io.InputStream

/** Reading EYZFlow messages and taps, free of Android so it can be tested. */
internal object PushMessages {
    const val KEY_CAMPAIGN_ID = "campaign_id"
    const val KEY_LINK = "link"
    const val KEY_JOURNEY_ID = "journey_id"
    const val KEY_JOURNEY_STEP_ID = "journey_step_id"

    /** Marks an intent the library built, and one it already handled. */
    const val EXTRA_FROM_EYZFLOW = "com.eyzflow.push.FROM_NOTIFICATION"
    const val EXTRA_HANDLED = "com.eyzflow.push.HANDLED"

    /** `Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`, kept here so this file stays free of Android. */
    const val FLAG_LAUNCHED_FROM_HISTORY = 0x00100000

    private val FIREBASE_KEYS = setOf("from", "collapse_key", "message_type")

    /** The message's own data, without the keys Firebase adds to a tap intent. */
    fun dataOf(extras: Map<String, Any?>): Map<String, String> = extras
        .filter { (key, value) ->
            value is String && key !in FIREBASE_KEYS && !key.startsWith("google.") && !key.startsWith("gcm.") &&
                !key.startsWith("com.eyzflow.push.")
        }
        .mapValues { it.value as String }

    /**
     * The tap an intent carries, or null when it is not from an EYZFlow notification. Works for intents the library
     * built (app in the foreground) and for the ones the system builds from a notification message (app in the
     * background), which carry the message data as plain extras.
     *
     * [intentFlags] are the intent's flags. An intent relaunched from Recents carries the original tap's extras again,
     * without the handled mark (that lived on the activity's copy only), so it is not a tap.
     */
    fun openOf(extras: Map<String, Any?>, intentFlags: Int = 0): EYZFlowPushOpen? {
        if ((intentFlags and FLAG_LAUNCHED_FROM_HISTORY) != 0) return null
        if (extras[EXTRA_HANDLED] == true) return null
        val data = dataOf(extras)
        val campaignId = data.idOf(KEY_CAMPAIGN_ID)
        val journeyId = data.idOf(KEY_JOURNEY_ID)
        if (campaignId == null && journeyId == null && extras[EXTRA_FROM_EYZFLOW] != true) return null
        return EYZFlowPushOpen(
            campaignId = campaignId,
            link = data[KEY_LINK]?.trim()?.takeIf { it.isNotEmpty() },
            data = data,
            journeyId = journeyId,
            journeyStepId = data.idOf(KEY_JOURNEY_STEP_ID),
        )
    }

    /** Whether a message's data is from EYZFlow: a campaign or a journey push. */
    fun isEYZFlowData(data: Map<String, String>): Boolean =
        data.idOf(KEY_CAMPAIGN_ID) != null || data.idOf(KEY_JOURNEY_ID) != null

    /**
     * What an open is reported as: the campaign, else the journey step. Null when the message names neither, or a
     * journey without its step.
     */
    fun refOf(open: EYZFlowPushOpen): PushOpenRef? {
        open.campaignId?.let { return PushOpenRef.Campaign(it) }
        val journeyId = open.journeyId ?: return null
        val stepId = open.journeyStepId ?: return null
        return PushOpenRef.Journey(journeyId, stepId)
    }

    private fun Map<String, String>.idOf(key: String): String? = this[key]?.trim()?.takeIf { it.isNotEmpty() }

    enum class LinkKind { NONE, WEB, APP }

    /**
     * What a link is: https (and http) open in the browser or the app that owns the domain; other schemes are the
     * app's own links. Schemes that read local data or run code are refused.
     */
    fun linkKind(link: String?): LinkKind {
        val value = link?.trim().orEmpty()
        if (value.isEmpty()) return LinkKind.NONE
        val colon = value.indexOf(':')
        if (colon <= 0) return LinkKind.NONE
        val scheme = value.substring(0, colon).lowercase()
        if (!scheme.matches(Regex("[a-z][a-z0-9+.-]*"))) return LinkKind.NONE
        return when (scheme) {
            "https", "http" -> LinkKind.WEB
            "javascript", "file", "content", "intent", "data", "android-app" -> LinkKind.NONE
            else -> LinkKind.APP
        }
    }

    /** Reads at most [maxBytes]; null when the stream holds more. Keeps a hostile image from filling memory. */
    fun readCapped(input: InputStream, maxBytes: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (out.size() + n > maxBytes) return null
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    /** The largest power of two that keeps the image at least [maxSide] on its longer side. */
    fun sampleSize(width: Int, height: Int, maxSide: Int): Int {
        var sample = 1
        val longer = maxOf(width, height)
        while (longer / (sample * 2) >= maxSide) sample *= 2
        return sample
    }
}
