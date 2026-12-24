package com.example.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface UserscriptDao {
    @Query("SELECT * FROM userscripts ORDER BY enabled DESC, updatedAt DESC")
    fun observeAll(): Flow<List<UserscriptEntity>>

    @Query("SELECT * FROM userscripts WHERE id = :id")
    suspend fun getById(id: Long): UserscriptEntity?

    @Query("SELECT * FROM userscripts WHERE name = :name AND namespace = :namespace LIMIT 1")
    suspend fun findByIdentity(name: String, namespace: String): UserscriptEntity?

    @Query("SELECT COUNT(*) FROM userscripts")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(script: UserscriptEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(scripts: List<UserscriptEntity>)

    @Update
    suspend fun update(script: UserscriptEntity)

    @Query("UPDATE userscripts SET enabled = :enabled, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE userscripts SET runCount = runCount + 1 WHERE id = :id")
    suspend fun incrementRunCount(id: Long)

    @Delete
    suspend fun delete(script: UserscriptEntity)

    @Query("DELETE FROM userscripts WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface ScriptStorageDao {
    @Query("SELECT * FROM script_storage WHERE scriptId = :scriptId ORDER BY key ASC")
    fun observeForScript(scriptId: Long): Flow<List<ScriptStorageEntity>>

    @Query("SELECT * FROM script_storage WHERE scriptId = :scriptId")
    suspend fun getAllForScript(scriptId: Long): List<ScriptStorageEntity>

    @Query("SELECT value FROM script_storage WHERE scriptId = :scriptId AND key = :key LIMIT 1")
    suspend fun getValue(scriptId: Long, key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setValue(item: ScriptStorageEntity)

    @Query("DELETE FROM script_storage WHERE scriptId = :scriptId AND key = :key")
    suspend fun deleteValue(scriptId: Long, key: String)

    @Query("DELETE FROM script_storage WHERE scriptId = :scriptId")
    suspend fun clearForScript(scriptId: Long)
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE url = :url LIMIT 1")
    suspend fun findByUrl(url: String): BookmarkEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(bookmark: BookmarkEntity): Long

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM bookmarks WHERE url = :url")
    suspend fun deleteByUrl(url: String)
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history_entries ORDER BY visitedAt DESC LIMIT 300")
    fun observeRecent(): Flow<List<HistoryEntity>>

    @Insert
    suspend fun insert(entry: HistoryEntity)

    @Query("DELETE FROM history_entries WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM history_entries")
    suspend fun clearAll()
}
