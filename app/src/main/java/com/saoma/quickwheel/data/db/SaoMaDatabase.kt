package com.saoma.quickwheel.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        EntryEntity::class,
        EntryOverrideEntity::class,
        UsageEntity::class,
        MacroEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class SaoMaDatabase : RoomDatabase() {

    abstract fun entryDao(): EntryDao
    abstract fun overrideDao(): EntryOverrideDao
    abstract fun usageDao(): UsageDao
    abstract fun macroDao(): MacroDao

    companion object {
        const val NAME = "saoma.db"

        @Volatile
        private var instance: SaoMaDatabase? = null

        fun get(context: Context): SaoMaDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SaoMaDatabase::class.java,
                    NAME,
                ).build().also { instance = it }
            }
    }
}
