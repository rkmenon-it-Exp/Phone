package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ContactEntity::class,
        ContactGroupEntity::class,
        CallLogEntity::class,
        CallerIdCacheEntity::class,
        SipAccountEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class PulseDatabase : RoomDatabase() {
    abstract fun contactDao(): ContactDao
    abstract fun callLogDao(): CallLogDao
    abstract fun callerIdCacheDao(): CallerIdCacheDao
    abstract fun sipAccountDao(): SipAccountDao

    companion object {
        @Volatile
        private var INSTANCE: PulseDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sip_accounts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `label` TEXT NOT NULL,
                        `username` TEXT NOT NULL,
                        `encryptedPassword` TEXT NOT NULL,
                        `domain` TEXT NOT NULL,
                        `port` INTEGER NOT NULL DEFAULT 5060,
                        `transport` TEXT NOT NULL DEFAULT 'UDP',
                        `isEnabled` INTEGER NOT NULL DEFAULT 1
                    )
                    """.trimIndent()
                )
                db.execSQL("ALTER TABLE `call_logs` ADD COLUMN `sourceType` TEXT NOT NULL DEFAULT 'SIM'")
                db.execSQL("ALTER TABLE `call_logs` ADD COLUMN `accountId` TEXT")
                db.execSQL("ALTER TABLE `call_logs` ADD COLUMN `accountLabel` TEXT")
            }
        }

        fun getInstance(context: Context): PulseDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PulseDatabase::class.java,
                    "pulsephone_unlimited.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
