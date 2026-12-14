package com.platinumtracker.app.core.database

import android.content.Context
import androidx.room.Room

object DatabaseModule {
    fun create(context: Context): TrackerDatabase =
        Room.databaseBuilder(
            context.applicationContext,
            TrackerDatabase::class.java,
            "platinum-tracker.db",
        ).build()
}
