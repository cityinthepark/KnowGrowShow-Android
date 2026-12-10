package com.stoneofhope.stoneofhope.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Schema history; each step matches the exported `schemas/…AppDatabase/<n>.json`. */
object Migrations {
    /** 2: `onlineChurches` ("My churches", docs/CHURCH_IMPORT_PLAN.md §2.5). */
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `onlineChurches` (`churchKey` TEXT NOT NULL, `isPrimary` INTEGER NOT NULL, " +
                    "`importedAt` INTEGER NOT NULL, `lastImportedVersion` TEXT, `updatedAt` INTEGER NOT NULL, " +
                    "`deletedAt` INTEGER, `needsSync` INTEGER NOT NULL, `lastSyncedAt` INTEGER, PRIMARY KEY(`churchKey`))"
            )
        }
    }

    /** 3: `notes.verses` and `noteComments.verses` — several non-contiguous verses of one chapter (JSON int array, null = one passage). */
    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `notes` ADD COLUMN `verses` TEXT")
            db.execSQL("ALTER TABLE `noteComments` ADD COLUMN `verses` TEXT")
        }
    }

    val ALL = arrayOf(MIGRATION_1_2, MIGRATION_2_3)
}
