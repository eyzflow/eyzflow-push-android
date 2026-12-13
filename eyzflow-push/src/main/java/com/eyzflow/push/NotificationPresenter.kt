package com.eyzflow.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** What a notification shows; read from a FCM message. */
internal data class PushContent(
    val title: String?,
    val body: String?,
    val imageUrl: String?,
    val data: Map<String, String>,
)

/** Channel and icon the notifications use: from [EYZFlowPushConfig], else the defaults. */
internal data class NotificationStyle(
    val channelId: String,
    val channelName: String?,
    val smallIcon: Int,
    val color: Int?,
)

internal object NotificationPresenter {
    private const val FIREBASE_ICON = "com.google.firebase.messaging.default_notification_icon"
    private const val FIREBASE_COLOR = "com.google.firebase.messaging.default_notification_color"
    private const val FIREBASE_CHANNEL = "com.google.firebase.messaging.default_notification_channel_id"

    fun defaultStyle(context: Context) = NotificationStyle(
        channelId = context.getString(R.string.eyzflow_push_default_channel_id),
        channelName = null,
        smallIcon = 0,
        color = null,
    )

    /** Creates the channel (Android 8+). Safe to call more than once; keeps the name and importance people chose. */
    fun createChannel(context: Context, style: NotificationStyle) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(style.channelId) != null) return
        val name = style.channelName ?: context.getString(R.string.eyzflow_push_channel_name)
        manager.createNotificationChannel(NotificationChannel(style.channelId, name, NotificationManager.IMPORTANCE_DEFAULT))
    }

    /** The channel the app's manifest names for notifications Firebase shows in the background, if any. */
    fun manifestChannelId(context: Context): String? =
        metaData(context)?.getString(FIREBASE_CHANNEL)?.takeIf { it.isNotBlank() }

    fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** Shows [content]. Blocking (the image download): call it off the main thread. False when nothing was shown. */
    fun show(context: Context, content: PushContent, style: NotificationStyle): Boolean {
        if (content.title.isNullOrBlank() && content.body.isNullOrBlank()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        createChannel(context, style)

        val id = notificationId(content)
        val builder = NotificationCompat.Builder(context, style.channelId)
            .setSmallIcon(smallIcon(context, style))
            .setContentTitle(content.title)
            .setContentText(content.body)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content.body))
        color(context, style)?.let { builder.setColor(it) }
        tapIntent(context, content, id)?.let { builder.setContentIntent(it) }

        ImageLoader.load(content.imageUrl)?.let { bitmap ->
            builder.setLargeIcon(bitmap)
            builder.setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(bitmap)
                    .bigLargeIcon(null as android.graphics.Bitmap?)
                    .setSummaryText(content.body),
            )
        }
        return try {
            manager.notify(id, builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
    }

    private fun notificationId(content: PushContent): Int =
        (
            content.data[PushMessages.KEY_CAMPAIGN_ID]
                ?: content.data[PushMessages.KEY_JOURNEY_ID]?.let { "$it|${content.data[PushMessages.KEY_JOURNEY_STEP_ID]}" }
                ?: "${content.title}|${content.body}|${System.nanoTime()}"
            ).hashCode()

    /** Opens the app's launcher activity with the message data; [EYZFlowPush.handleIntent] reads it there. */
    private fun tapIntent(context: Context, content: PushContent, requestCode: Int): PendingIntent? {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        launch.putExtra(PushMessages.EXTRA_FROM_EYZFLOW, true)
        content.data.forEach { (key, value) -> launch.putExtra(key, value) }
        return PendingIntent.getActivity(
            context,
            requestCode,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun metaData(context: Context) = try {
        @Suppress("DEPRECATION")
        context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA).metaData
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun smallIcon(context: Context, style: NotificationStyle): Int {
        if (style.smallIcon != 0) return style.smallIcon
        val fromManifest = metaData(context)?.getInt(FIREBASE_ICON, 0) ?: 0
        if (fromManifest != 0) return fromManifest
        return context.applicationInfo.icon.takeIf { it != 0 } ?: android.R.drawable.stat_notify_more
    }

    private fun color(context: Context, style: NotificationStyle): Int? {
        style.color?.let { return it }
        val res = metaData(context)?.getInt(FIREBASE_COLOR, 0) ?: 0
        return if (res != 0) ContextCompat.getColor(context, res) else null
    }
}
