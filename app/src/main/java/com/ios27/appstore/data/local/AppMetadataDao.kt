package com.ios27.appstore.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface AppMetadataDao {

    @Query("SELECT * FROM app_metadata WHERE owner = :owner AND repo = :repo LIMIT 1")
    suspend fun byRepo(owner: String, repo: String): AppMetadataEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: AppMetadataEntity)

    @Query("DELETE FROM app_metadata")
    suspend fun delete()
}
