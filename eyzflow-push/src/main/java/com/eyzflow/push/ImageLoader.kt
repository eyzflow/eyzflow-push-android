package com.eyzflow.push

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Loads a notification image: https only, short timeouts, at most [MAX_BYTES], scaled down to [MAX_SIDE]. */
internal object ImageLoader {
    private const val MAX_BYTES = 5 * 1024 * 1024
    private const val MAX_SIDE = 1440

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    /** Blocking: call it off the main thread (onMessageReceived runs on a background thread). Null on any failure. */
    fun load(url: String?): Bitmap? {
        val httpUrl = url?.trim()?.toHttpUrlOrNull() ?: return null
        if (!httpUrl.isHttps) return null
        return try {
            http.newCall(Request.Builder().url(httpUrl).build()).execute().use { response ->
                val body = response.body ?: return null
                if (!response.isSuccessful || body.contentLength() > MAX_BYTES) return null
                val bytes = body.byteStream().use { PushMessages.readCapped(it, MAX_BYTES) } ?: return null
                decode(bytes)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = PushMessages.sampleSize(bounds.outWidth, bounds.outHeight, MAX_SIDE)
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}
