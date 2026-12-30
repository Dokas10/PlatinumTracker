package com.platinumtracker.app.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction

// Bound each row to fit Android cursor windows even for extensive libraries.
@Entity(tableName = "library_cache", primaryKeys = ["scope", "position"])
data class LibraryBlock(val scope: String, val position: Int, val ciphertext: ByteArray)

@Dao
abstract class LibraryDao {
    @Transaction
    @Query("SELECT * FROM library_cache WHERE scope = :scope ORDER BY position")
    abstract suspend fun read(scope: String): List<LibraryBlock>

    @Query("DELETE FROM library_cache WHERE scope = :scope")
    abstract suspend fun clear(scope: String)

    @Insert
    protected abstract suspend fun insert(blocks: List<LibraryBlock>)

    @Transaction
    open suspend fun replace(scope: String, blocks: List<LibraryBlock>) {
        require(blocks.isNotEmpty() && blocks.all { it.scope == scope })
        clear(scope)
        insert(blocks)
    }
}
