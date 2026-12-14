package com.platinumtracker.app.core.database

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [BackendHealthEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class TrackerDatabase : RoomDatabase() {
    abstract fun backendHealthDao(): BackendHealthDao
}
