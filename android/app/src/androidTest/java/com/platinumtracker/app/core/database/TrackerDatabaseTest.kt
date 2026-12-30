package com.platinumtracker.app.core.database

import android.content.Context
import java.util.UUID
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TrackerDatabaseTest {
    private lateinit var database: TrackerDatabase

    @Before
    fun createDatabase() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(context, TrackerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun versionTwoDatabaseCreatesAndReadsHealthRecord() = runBlocking {
        val record = BackendHealthEntity(status = "ok", checkedAtEpochMillis = 123L)
        database.backendHealthDao().save(record)

        assertEquals(record, database.backendHealthDao().getById(BackendHealthEntity.SINGLETON_ID))
        assertEquals(2, database.openHelper.writableDatabase.version)

        val tableQuery = database.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'backend_health'",
        )
        tableQuery.use {
            assertTrue(it.moveToFirst())
            assertEquals("backend_health", it.getString(0))
        }
    }

    @Test
    fun migrateVersionOnePreservesHealthAndCreatesEmptyLibrary() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "migration-${UUID.randomUUID()}.db"
        val record = BackendHealthEntity(status = "ok", checkedAtEpochMillis = 123L)
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { legacy ->
                legacy.execSQL("""CREATE TABLE backend_health (id INTEGER NOT NULL,
                    status TEXT NOT NULL, checkedAtEpochMillis INTEGER NOT NULL, PRIMARY KEY(id))""")
                legacy.execSQL("INSERT INTO backend_health VALUES (?, ?, ?)",
                    arrayOf(record.id, record.status, record.checkedAtEpochMillis))
                legacy.version = 1
                assertEquals(1, legacy.version)
            }
            // Validate both the migration and a subsequent open of the persisted v2 file.
            repeat(2) {
                val migrated = Room.databaseBuilder(context, TrackerDatabase::class.java, name).build()
                try {
                    val db = migrated.openHelper.writableDatabase
                    assertEquals(2, db.version)
                    assertEquals(record, migrated.backendHealthDao().getById(BackendHealthEntity.SINGLETON_ID))
                    db.query("SELECT COUNT(*) FROM library_cache").use {
                        assertTrue(it.moveToFirst())
                        assertEquals(0, it.getInt(0))
                    }
                } finally {
                    migrated.close()
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
