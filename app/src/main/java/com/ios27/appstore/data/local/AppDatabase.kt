package com.ios27.appstore.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

/**
 * Local Room cache for the app catalog. Cached rows are always emitted even while
 * offline — the network layer only ever upserts into this database.
 *
 * v2 adds the app_metadata table (daily GitHub metadata cache) and the additive
 * metadata columns on apps. v3 adds the additive real-Play pricing columns
 * (isFree / formattedPrice / originalPrice). Destructive migration is intentional:
 * the cache is disposable and is repopulated on the next refresh. Sale state
 * (isFullDiscountFree) is intentionally in-memory only — it is time-sensitive
 * and always re-read from the live Play listing.
 */
@Database(
    entities = [AppEntity::class, AppMetadataEntity::class],
    version = 5,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun appDao(): AppDao
    abstract fun appMetadataDao(): AppMetadataDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "ios27-appstore.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
