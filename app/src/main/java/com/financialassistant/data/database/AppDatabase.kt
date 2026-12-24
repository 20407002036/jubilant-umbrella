package com.financialassistant.data.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.financialassistant.data.dao.CategoryDao
import com.financialassistant.data.dao.RecipientDao
import com.financialassistant.data.dao.TransactionDao
import com.financialassistant.data.entities.CategoryEntity
import com.financialassistant.data.entities.RecipientEntity
import com.financialassistant.data.entities.TransactionEntity

@Database(
    entities = [TransactionEntity::class, CategoryEntity::class, RecipientEntity::class],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun transactionDao(): TransactionDao
    abstract fun categoryDao(): CategoryDao
    abstract fun recipientDao(): RecipientDao

    companion object {
        const val DATABASE_NAME = "financial_assistant_db"

        /**
         * Adds the columns required to record who sent an incoming payment and which
         * SIM line the notification arrived on, without dropping existing data.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN senderPhone TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE transactions ADD COLUMN simSlot INTEGER NOT NULL DEFAULT -1")
            }
        }

        /**
         * Tracks which incoming payments have already been written to the user's
         * Google Sheet so retries never append duplicate rows.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN syncedAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * Adds the user-entered purpose/note for outgoing transactions. Existing
         * rows simply get an empty note.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN note TEXT NOT NULL DEFAULT ''")
            }
        }

        val PREPOPULATE_CALLBACK = object : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                // Direct SQL prepopulation of standard categories
                db.execSQL("INSERT OR IGNORE INTO categories (name, iconName, colorHex) VALUES ('Groceries', 'shopping_cart', '#4CAF50')")
                db.execSQL("INSERT OR IGNORE INTO categories (name, iconName, colorHex) VALUES ('Food', 'restaurant', '#FF9800')")
                db.execSQL("INSERT OR IGNORE INTO categories (name, iconName, colorHex) VALUES ('Transport', 'directions_car', '#2196F3')")
                db.execSQL("INSERT OR IGNORE INTO categories (name, iconName, colorHex) VALUES ('Utilities', 'bolt', '#9C27B0')")
                db.execSQL("INSERT OR IGNORE INTO categories (name, iconName, colorHex) VALUES ('Airtime', 'phone_android', '#00BCD4')")
                db.execSQL("INSERT OR IGNORE INTO categories (name, iconName, colorHex) VALUES ('Income', 'payments', '#E91E63')")
                db.execSQL("INSERT OR IGNORE INTO categories (name, iconName, colorHex) VALUES ('Savings', 'savings', '#009688')")
                db.execSQL("INSERT OR IGNORE INTO categories (name, iconName, colorHex) VALUES ('Entertainment', 'sports_esports', '#3F51B5')")
                db.execSQL("INSERT OR IGNORE INTO categories (name, iconName, colorHex) VALUES ('Uncategorized', 'category', '#757575')")
            }
        }
    }
}
