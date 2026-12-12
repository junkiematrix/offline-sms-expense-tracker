package com.spendsense.offlinetracker.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TrackedSender::class,
        TransactionRecord::class,
        ActivityLogEntry::class,
        ExpenseTag::class
    ],
    version = 4,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun trackedSenderDao(): TrackedSenderDao
    abstract fun transactionDao(): TransactionDao
    abstract fun activityLogDao(): ActivityLogDao
    abstract fun expenseTagDao(): ExpenseTagDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `activity_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        `senderId` TEXT NOT NULL,
                        `matchedSenderName` TEXT,
                        `messagePreview` TEXT NOT NULL,
                        `outcome` TEXT NOT NULL,
                        `details` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_activity_logs_timestamp` ON `activity_logs` (`timestamp`)"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                createTagsTableAndSeed(db)
                db.execSQL(
                    "ALTER TABLE `transaction_records` ADD COLUMN `tagName` TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "UPDATE `transaction_records` SET `tagName` = 'Home' WHERE `category` = 'HOME' AND `tagName` = ''"
                )
                db.execSQL(
                    "UPDATE `transaction_records` SET `tagName` = 'Me' WHERE `category` = 'ME' AND `tagName` = ''"
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "UPDATE `expense_tags` SET `isDefault` = 0 WHERE LOWER(TRIM(`name`)) = 'home'"
                )
            }
        }

        private fun createTagsTableAndSeed(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `expense_tags` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `name` TEXT NOT NULL,
                    `colorHex` INTEGER NOT NULL,
                    `isDefault` INTEGER NOT NULL,
                    `sortOrder` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_expense_tags_name` ON `expense_tags` (`name`)"
            )
            db.execSQL(
                "INSERT OR IGNORE INTO `expense_tags` (`name`, `colorHex`, `isDefault`, `sortOrder`, `createdAt`) " +
                    "VALUES ('${TransactionCategory.TAG_ME}', ${TagColors.ME_COLOR}, 1, 0, 0)"
            )
            db.execSQL(
                "INSERT OR IGNORE INTO `expense_tags` (`name`, `colorHex`, `isDefault`, `sortOrder`, `createdAt`) " +
                    "VALUES ('${TransactionCategory.TAG_HOME}', ${TagColors.HOME_COLOR}, 0, 1, 0)"
            )
        }

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "spendsense_offline.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .addCallback(object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            createTagsTableAndSeed(db)
                        }
                    })
                    .fallbackToDestructiveMigration(dropAllTables = false)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
