package com.saoma.quickwheel.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface EntryDao {

    @Query("SELECT * FROM entries")
    fun observeAll(): Flow<List<EntryEntity>>

    @Query("SELECT * FROM entries")
    suspend fun getAll(): List<EntryEntity>

    @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun getById(id: String): EntryEntity?

    @Upsert
    suspend fun upsert(entity: EntryEntity)

    @Upsert
    suspend fun upsertAll(entities: List<EntryEntity>)

    @Query("DELETE FROM entries WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM entries WHERE kind = :kind")
    suspend fun deleteByKind(kind: String)
}

@Dao
interface EntryOverrideDao {

    @Query("SELECT * FROM entry_overrides")
    fun observeAll(): Flow<List<EntryOverrideEntity>>

    @Query("SELECT * FROM entry_overrides")
    suspend fun getAll(): List<EntryOverrideEntity>

    @Query("SELECT * FROM entry_overrides WHERE entryId = :entryId")
    suspend fun getById(entryId: String): EntryOverrideEntity?

    @Upsert
    suspend fun upsert(entity: EntryOverrideEntity)

    @Query("DELETE FROM entry_overrides WHERE entryId = :entryId")
    suspend fun deleteById(entryId: String)
}

@Dao
interface UsageDao {

    @Query("SELECT * FROM usage_records")
    fun observeAll(): Flow<List<UsageEntity>>

    @Query("SELECT * FROM usage_records")
    suspend fun getAll(): List<UsageEntity>

    @Query("SELECT * FROM usage_records WHERE entryId = :entryId")
    suspend fun getById(entryId: String): UsageEntity?

    @Upsert
    suspend fun upsert(entity: UsageEntity)

    @Query("DELETE FROM usage_records WHERE entryId = :entryId")
    suspend fun deleteById(entryId: String)

    @Query("DELETE FROM usage_records")
    suspend fun clearAll()
}

@Dao
interface MacroDao {

    @Query("SELECT * FROM macros")
    fun observeAll(): Flow<List<MacroEntity>>

    @Query("SELECT * FROM macros")
    suspend fun getAll(): List<MacroEntity>

    @Query("SELECT * FROM macros WHERE id = :id")
    suspend fun getById(id: String): MacroEntity?

    @Upsert
    suspend fun upsert(entity: MacroEntity)

    @Query("DELETE FROM macros WHERE id = :id")
    suspend fun deleteById(id: String)
}
