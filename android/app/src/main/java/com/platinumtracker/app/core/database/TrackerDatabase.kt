package com.platinumtracker.app.core.database

import androidx.room.Database
import androidx.room.AutoMigration
import androidx.room.RoomDatabase

@Database(
    entities = [BackendHealthEntity::class, LibraryBlock::class],
    version = 2,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
    exportSchema = true,
)
abstract class TrackerDatabase : RoomDatabase() {
    abstract fun backendHealthDao(): BackendHealthDao
    abstract fun libraryDao(): LibraryDao
}
