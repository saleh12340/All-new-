package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.TypeConverters
import androidx.room.withTransaction
import com.example.data.db.dao.*
import com.example.data.db.entities.*

@Database(
    entities = [
        CustomerEntity::class,
        SupplierEntity::class,
        CategoryEntity::class,
        UnitEntity::class,
        WarehouseEntity::class,
        ProductEntity::class,
        ProductUnitEntity::class,
        InvoiceEntity::class,
        InvoiceItemEntity::class,
        AccountTransactionEntity::class,
        VoucherEntity::class,
        VoucherAllocationEntity::class,
        StockMovementEntity::class,
        ExpenseEntity::class,
        IncomeTransactionEntity::class,
        NoteEntity::class,
        AttachmentEntity::class,
        SettingEntity::class,
        AuditLogEntity::class,
        BackupHistoryEntity::class
    ],
    version = 3,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun customerDao(): CustomerDao
    abstract fun supplierDao(): SupplierDao
    abstract fun catalogDao(): CatalogDao
    abstract fun inventoryDao(): InventoryDao
    abstract fun invoiceDao(): InvoiceDao
    abstract fun accountingDao(): AccountingDao
    abstract fun voucherDao(): VoucherDao
    abstract fun financeAndNotesDao(): FinanceAndNotesDao

    companion object {
        const val DB_NAME = "alazzi_grocery.db"

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE stock_movements ADD COLUMN isReversed INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Nullable for existing movements: their historical pre-purchase
                // average cannot be reconstructed reliably from rounded unit costs.
                db.execSQL("ALTER TABLE stock_movements ADD COLUMN previousAvgCostScaled INTEGER DEFAULT NULL")
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DB_NAME
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { INSTANCE = it }
            }

        fun resetInstance() {
            INSTANCE?.close()
            INSTANCE = null
        }
    }
}

suspend fun AppDatabase.ensureSeedDefaults() {
    withTransaction {
        val catalog = catalogDao()
        if (catalog.listUnits().isEmpty()) {
            listOf("حبة", "كرتون", "درزن", "كيس", "نص كيس", "باكت", "شدة").forEach {
                catalog.insertUnit(UnitEntity(name = it))
            }
        }
        if (catalog.listWarehouses().isEmpty()) {
            catalog.insertWarehouse(WarehouseEntity(name = "المخزن الرئيسي", isDefault = true))
        }
        if (catalog.listCategories().isEmpty()) {
            listOf("مواد غذائية", "مشروبات", "ألبان", "منظفات", "معلبات", "متفرقات").forEach {
                catalog.insertCategory(CategoryEntity(name = it))
            }
        }
        val fn = financeAndNotesDao()
        if (fn.getSetting("business_name") == null) {
            fn.putSetting(SettingEntity("business_name", "بقالة العزي"))
            fn.putSetting(SettingEntity("business_phone", "776425052"))
            fn.putSetting(SettingEntity("printer_width", "80"))
            fn.putSetting(SettingEntity("print_density", "2"))
            fn.putSetting(SettingEntity("print_cut", "true"))
            fn.putSetting(SettingEntity("print_copies", "1"))
        }
    }
}
