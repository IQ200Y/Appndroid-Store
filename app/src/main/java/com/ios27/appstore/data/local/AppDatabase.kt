package com.ios27.appstore.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

import com.ios27.appstore.data.repos.FdroidAppEntity
import com.ios27.appstore.data.repos.FdroidRepoDao
import com.ios27.appstore.data.repos.FdroidRepoEntity

/**
 * Local Room cache for the app catalog and enabled F-Droid repositories.
 */
@Database(
    entities = [AppEntity::class, AppMetadataEntity::class, FdroidRepoEntity::class, FdroidAppEntity::class],
    version = 6,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun appDao(): AppDao
    abstract fun appMetadataDao(): AppMetadataDao
    abstract fun fdroidRepoDao(): FdroidRepoDao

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
