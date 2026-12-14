package com.platinumtracker.app.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "backend_health")
data class BackendHealthEntity(
    @PrimaryKey val id: Int = SINGLETON_ID,
    val status: String,
    val checkedAtEpochMillis: Long,
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}
