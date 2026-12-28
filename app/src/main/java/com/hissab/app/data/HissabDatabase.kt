package com.hissab.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class HissabTypeConverters {
    @TypeConverter
    fun fromCategory(value: ExpenseCategory): String = value.name

    @TypeConverter
    fun toCategory(value: String): ExpenseCategory =
        runCatching { ExpenseCategory.valueOf(value) }.getOrDefault(ExpenseCategory.OTHER)

    @TypeConverter
    fun fromStatus(value: BillSyncStatus): String = value.name

    @TypeConverter
    fun toStatus(value: String): BillSyncStatus =
        runCatching { BillSyncStatus.valueOf(value) }.getOrDefault(BillSyncStatus.MANUAL)
}

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM expenses WHERE tripCode = :tripCode ORDER BY timestamp DESC")
    suspend fun getExpensesForTrip(tripCode: String): List<Expense>

    @Query("SELECT * FROM expenses WHERE status = :status ORDER BY timestamp ASC")
    suspend fun getExpensesByStatus(status: BillSyncStatus): List<Expense>

    @Query("SELECT * FROM expenses WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): Expense?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(expense: Expense)

    @Query("DELETE FROM expenses WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface SettlementDao {
    @Query("SELECT * FROM settlements WHERE tripCode = :tripCode")
    suspend fun getSettlementsForTrip(tripCode: String): List<SettlementRecord>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: SettlementRecord)

    @Query("DELETE FROM settlements WHERE `key` = :key")
    suspend fun deleteByKey(key: String)
}

@Database(
    entities = [Expense::class, SettlementRecord::class],
    version = 1,
    exportSchema = false
)
@TypeConverters(HissabTypeConverters::class)
abstract class HissabDatabase : RoomDatabase() {
    abstract fun expenseDao(): ExpenseDao
    abstract fun settlementDao(): SettlementDao

    companion object {
        @Volatile
        private var INSTANCE: HissabDatabase? = null

        fun getInstance(context: Context): HissabDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    HissabDatabase::class.java,
                    "hissab.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
