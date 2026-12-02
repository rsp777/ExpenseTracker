package com.tracker.expensetracker.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import com.tracker.expensetracker.data.local.dao.PortableSettingsDao
import com.tracker.expensetracker.data.local.entity.PortableSettingsEntity
import androidx.sqlite.db.SupportSQLiteDatabase
import com.tracker.expensetracker.data.local.converter.Converters
import com.tracker.expensetracker.data.local.dao.BudgetDao
import com.tracker.expensetracker.data.local.dao.CategoryDao
import com.tracker.expensetracker.data.local.dao.ExpenseDao
import com.tracker.expensetracker.data.local.dao.RecurringExpenseDao
import com.tracker.expensetracker.data.local.entity.BudgetEntity
import com.tracker.expensetracker.data.local.entity.CategoryEntity
import com.tracker.expensetracker.data.local.entity.ExpenseEntity
import com.tracker.expensetracker.data.local.entity.RecurringExpenseEntity
import com.tracker.expensetracker.data.local.entity.RecurringOccurrenceEntity
import com.tracker.expensetracker.domain.model.ExpenseCategory
import java.util.Locale

@Database(
    entities = [
        ExpenseEntity::class,
        CategoryEntity::class,
        BudgetEntity::class,
        RecurringExpenseEntity::class,
        RecurringOccurrenceEntity::class,
        PortableSettingsEntity::class,
    ],
    version = 9,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class ExpenseDatabase : RoomDatabase() {
    abstract fun expenseDao(): ExpenseDao
    abstract fun categoryDao(): CategoryDao
    abstract fun budgetDao(): BudgetDao
    abstract fun recurringExpenseDao(): RecurringExpenseDao
    abstract fun portableSettingsDao(): PortableSettingsDao

    companion object {
        @Volatile
        private var INSTANCE: ExpenseDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `categories` (
                        `id` TEXT NOT NULL PRIMARY KEY,
                        `displayName` TEXT NOT NULL,
                        `colorHex` INTEGER NOT NULL,
                        `iconName` TEXT NOT NULL,
                        `isDefault` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                for (cat in ExpenseCategory.DEFAULT_CATEGORIES) {
                    db.execSQL(
                        "INSERT OR IGNORE INTO `categories` (`id`, `displayName`, `colorHex`, `iconName`, `isDefault`) VALUES (?, ?, ?, ?, ?)",
                        arrayOf<Any>(cat.id, cat.displayName, cat.colorHex, cat.iconName, if (cat.isDefault) 1 else 0)
                    )
                }
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE categories ADD COLUMN isArchived INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `budgets` " +
                        "(`scopeId` TEXT NOT NULL PRIMARY KEY, `amount` REAL NOT NULL)"
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS recurring_expenses (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        amount REAL NOT NULL,
                        category TEXT NOT NULL,
                        startDate INTEGER NOT NULL,
                        notes TEXT NOT NULL,
                        cadence TEXT NOT NULL,
                        nextDate INTEGER NOT NULL,
                        lastPostedDate INTEGER,
                        paused INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_recurring_expenses_paused_nextDate " +
                        "ON recurring_expenses (paused, nextDate)"
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE expenses ADD COLUMN analyticsCategoryId TEXT NOT NULL DEFAULT ''")
                val converters = Converters()
                db.compileStatement("UPDATE expenses SET analyticsCategoryId = ? WHERE id = ?").use { update ->
                    db.query("SELECT id, category FROM expenses").use { rows ->
                        while (rows.moveToNext()) {
                            val category = checkNotNull(converters.toCategory(rows.getString(1)))
                            update.bindString(1, category.id.uppercase(Locale.ROOT))
                            update.bindLong(2, rows.getLong(0))
                            update.executeUpdateDelete()
                        }
                    }
                }
                db.execSQL("CREATE INDEX index_expenses_date_analyticsCategoryId ON expenses(date, analyticsCategoryId)")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE recurring_expenses ADD COLUMN endDate INTEGER")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE recurring_occurrences (
                        scheduleId INTEGER NOT NULL,
                        occurrenceDate INTEGER NOT NULL,
                        PRIMARY KEY(scheduleId, occurrenceDate),
                        FOREIGN KEY(scheduleId) REFERENCES recurring_expenses(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO recurring_occurrences (scheduleId, occurrenceDate)
                    SELECT id, lastPostedDate FROM recurring_expenses WHERE lastPostedDate IS NOT NULL
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE recurring_expenses ADD COLUMN backupId TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE recurring_expenses SET backupId = lower(hex(randomblob(16)))")
                db.execSQL("CREATE UNIQUE INDEX index_recurring_expenses_backupId ON recurring_expenses(backupId)")
                db.execSQL(
                    """
                    CREATE TABLE portable_settings (
                        id INTEGER NOT NULL PRIMARY KEY,
                        currencyCode TEXT NOT NULL,
                        themeId TEXT NOT NULL,
                        themeModeName TEXT NOT NULL,
                        nearLimitPercent INTEGER NOT NULL,
                        limitPercent INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): ExpenseDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    ExpenseDatabase::class.java,
                    "expense_tracker.db"
                )
                    .addMigrations(
                        MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4,
                        MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
                    )
                    .addCallback(object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            for (cat in ExpenseCategory.DEFAULT_CATEGORIES) {
                                db.execSQL(
                                    "INSERT OR IGNORE INTO `categories` (`id`, `displayName`, `colorHex`, `iconName`, `isDefault`) VALUES (?, ?, ?, ?, ?)",
                                    arrayOf<Any>(cat.id, cat.displayName, cat.colorHex, cat.iconName, if (cat.isDefault) 1 else 0)
                                )
                            }
                        }
                    })
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
