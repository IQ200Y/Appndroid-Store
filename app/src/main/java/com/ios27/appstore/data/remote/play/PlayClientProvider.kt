package com.ios27.appstore.data.remote.play

import android.content.Context

/**
 * Process-wide access point for [PlayAuthManager].
 *
 * The manager (and therefore the OkHttp engine, the anonymous session and its encrypted
 * cache) is created once and kept for the lifetime of the process. Always hand this an
 * application context; it is normalised here so a short-lived Activity context can never be
 * retained.
 */
object PlayClientProvider {

    @Volatile
    private var instance: PlayAuthManager? = null

    fun get(context: Context): PlayAuthManager =
        instance ?: synchronized(this) {
            instance ?: PlayAuthManager(
                context = context.applicationContext,
                // Use real ARM device properties on physical phones/tablets, falling back to
                // Pixel 8 Pro on x86_64 emulators so anonymous bulkDetails matches installed versions.
                device = GooglePlayAuthManager.resolveDeviceProfile(context.applicationContext)
            ).also { instance = it }
        }

    /** Test/support hook: replaces the singleton. */
    internal fun overrideForTesting(manager: PlayAuthManager?) {
        instance = manager
    }
}
