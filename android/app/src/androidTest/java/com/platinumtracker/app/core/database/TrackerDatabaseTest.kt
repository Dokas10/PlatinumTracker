package com.platinumtracker.app.core.database

import android.database.sqlite.SQLiteDatabase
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
    fun versionOneDatabaseCreatesAndReadsHealthRecord() = runBlocking {
        val record = BackendHealthEntity(status = "ok", checkedAtEpochMillis = 123L)
        database.backendHealthDao().save(record)

        assertEquals(record, database.backendHealthDao().getById(BackendHealthEntity.SINGLETON_ID))
        assertEquals(1, database.openHelper.writableDatabase.version)

        val tableQuery = database.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'backend_health'",
        )
        tableQuery.use {
            assertTrue(it.moveToFirst())
            assertEquals("backend_health", it.getString(0))
        }
    }
}
