package com.platinumtracker.app.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface BackendHealthDao {
    @Query("SELECT * FROM backend_health WHERE id = :id LIMIT 1")
    suspend fun getById(id: Int): BackendHealthEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(health: BackendHealthEntity)
}
