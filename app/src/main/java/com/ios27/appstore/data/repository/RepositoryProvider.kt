package com.ios27.appstore.data.repository

import android.content.Context

/**
 * Process-wide memoized entry point used by the app-entry and screens workers.
 * Uses the application context so no Activity is ever retained.
 */
object RepositoryProvider {

    @Volatile
    private var instance: AppRepository? = null

    fun repository(context: Context): AppRepository =
        instance ?: synchronized(this) {
            instance ?: PlayAppRepository(context.applicationContext).also { instance = it }
        }
}
