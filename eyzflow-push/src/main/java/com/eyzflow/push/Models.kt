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
public data class EYZFlowPushOpen(
    /** The campaign that sent it, or null. */
    val campaignId: String?,
    /** An https link or an app link to open, or null. */
    val link: String?,
    /** All string data of the message. */
    val data: Map<String, String>,
)
