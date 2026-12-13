package com.eyzflow.push

/** This device's push token and the viewer's consent to campaigns on it, as the EYZFlow API keeps them. */
public data class ViewerPushState(
    /** This device has a push token. */
    val registered: Boolean,
    /** The viewer agreed to news and offers as notifications on this device. */
    val marketingOptIn: Boolean,
)

/** The storefront's public push setup. */
public data class PushServerConfig(
    /** The VAPID public key for the website, or null. Apps do not need it. */
    val webPushPublicKey: String?,
    /** Whether the storefront sends to apps through Firebase Cloud Messaging. */
    val fcmEnabled: Boolean,
)

/** A tapped EYZFlow notification. */
public data class EYZFlowPushOpen @JvmOverloads constructor(
    /** The campaign that sent it, or null. */
    val campaignId: String?,
    /** An https link or an app link to open, or null. */
    val link: String?,
    /** All string data of the message. */
    val data: Map<String, String>,
    /** The journey that sent it, or null. */
    val journeyId: String? = null,
    /** The journey step that sent it, or null. */
    val journeyStepId: String? = null,
)

/** What a tap is credited to: a campaign, or one step of a journey. */
internal sealed class PushOpenRef {
    data class Campaign(val campaignId: String) : PushOpenRef()
    data class Journey(val journeyId: String, val journeyStepId: String) : PushOpenRef()
}
