package com.example.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class InvoiceType { ITEM_BASED, FREE }
enum class TransactionType { SALE, PURCHASE }
enum class PaymentType { CASH, CREDIT, PARTIAL }
enum class PartyType { CUSTOMER, SUPPLIER }
enum class VoucherType { RECEIPT, PAYMENT, DELIVERY, DEDUCTION, ADJUSTMENT }
enum class StockMovementType { PURCHASE_IN, SALE_OUT, PURCHASE_REVERSAL, SALE_REVERSAL, ADJUSTMENT }

// 1. Customers
@Entity(
    tableName = "customers",
    indices = [Index("name"), Index("phone"), Index("createdAt")]
)
data class CustomerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String = "",
    val address: String = "",
    val openingBalanceScaled: Long = 0L,
    val notes: String = "",
    val isArchived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

// 2. Suppliers
@Entity(
    tableName = "suppliers",
    indices = [Index("name"), Index("phone"), Index("createdAt")]
)
data class SupplierEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String = "",
    val address: String = "",
    val openingBalanceScaled: Long = 0L,
    val notes: String = "",
    val isArchived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

// 3. Categories
@Entity(
    tableName = "categories",
    indices = [Index(value = ["name"], unique = true)]
)
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String
)

// 4. Units
@Entity(
    tableName = "units",
    indices = [Index(value = ["name"], unique = true)]
)
data class UnitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String
)

// 5. Warehouses
@Entity(
    tableName = "warehouses",
    indices = [Index(value = ["name"], unique = true)]
)
data class WarehouseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val isDefault: Boolean = false
)

// 6. Products
@Entity(
    tableName = "products",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = UnitEntity::class,
            parentColumns = ["id"],
            childColumns = ["baseUnitId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [Index("name"), Index("barcode"), Index("categoryId"), Index("baseUnitId")]
)
data class ProductEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val barcode: String? = null,
    val categoryId: Long? = null,
    val baseUnitId: Long,
    val stockQtyScaled: Long = 0L,
    val avgCostScaled: Long = 0L,
    val defaultSellPriceScaled: Long = 0L,
    val minStockAlertScaled: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)

// 7. ProductUnits
@Entity(
    tableName = "product_units",
    foreignKeys = [
        ForeignKey(
            entity = ProductEntity::class,
            parentColumns = ["id"],
            childColumns = ["productId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = UnitEntity::class,
            parentColumns = ["id"],
            childColumns = ["unitId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [Index(value = ["productId", "unitId"], unique = true), Index("unitId")]
)
data class ProductUnitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    val unitId: Long,
    val conversionFactorScaled: Long,
    val sellPriceScaled: Long = 0L,
    val isDefaultPurchaseUnit: Boolean = false
)

// 8. Invoices
@Entity(
    tableName = "invoices",
    foreignKeys = [
        ForeignKey(
            entity = CustomerEntity::class,
            parentColumns = ["id"],
            childColumns = ["customerId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = SupplierEntity::class,
            parentColumns = ["id"],
            childColumns = ["supplierId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = WarehouseEntity::class,
            parentColumns = ["id"],
            childColumns = ["warehouseId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["invoiceNumber", "invoiceType", "transactionType"], unique = true),
        Index(value = ["clientRequestId"], unique = true),
        Index("customerId"),
        Index("supplierId"),
        Index("warehouseId"),
        Index("invoiceDate"),
        Index("createdAt")
    ]
)
data class InvoiceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val clientRequestId: String,
    val invoiceNumber: Long,
    val invoiceType: InvoiceType,
    val transactionType: TransactionType,
    val paymentType: PaymentType,
    val customerId: Long? = null,
    val supplierId: Long? = null,
    val warehouseId: Long? = null,
    val subtotalScaled: Long,
    val discountScaled: Long = 0L,
    val totalScaled: Long,
    val paidScaled: Long,
    val remainingScaled: Long,
    val notes: String = "",
    val isDeleted: Boolean = false,
    val invoiceDate: Long = System.currentTimeMillis(),
    val createdAt: Long = System.currentTimeMillis()
)

// 9. InvoiceItems
@Entity(
    tableName = "invoice_items",
    foreignKeys = [
        ForeignKey(
            entity = InvoiceEntity::class,
            parentColumns = ["id"],
            childColumns = ["invoiceId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ProductEntity::class,
            parentColumns = ["id"],
            childColumns = ["productId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = UnitEntity::class,
            parentColumns = ["id"],
            childColumns = ["unitId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [Index("invoiceId"), Index("productId"), Index("unitId")]
)
data class InvoiceItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val invoiceId: Long,
    val productId: Long? = null,
    val unitId: Long? = null,
    val conversionFactorScaled: Long = 10_000L,
    val description: String,
    val qtyScaled: Long,
    val unitPriceScaled: Long,
    val lineTotalScaled: Long,
    val costAtSaleScaled: Long = 0L
)

// 10. AccountTransactions
@Entity(
    tableName = "account_transactions",
    indices = [
        Index(value = ["sourceType", "sourceId", "partyType", "partyId"], unique = true),
        Index("partyType", "partyId"),
        Index("transactionDate")
    ]
)
data class AccountTransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val partyType: PartyType,
    val partyId: Long,
    val sourceType: String,
    val sourceId: Long,
    val debitScaled: Long,
    val creditScaled: Long,
    val description: String,
    val isReversed: Boolean = false,
    val transactionDate: Long = System.currentTimeMillis()
)

// 11. Vouchers
@Entity(
    tableName = "vouchers",
    indices = [
        Index(value = ["voucherNumber", "voucherType"], unique = true),
        Index("partyType", "partyId"),
        Index("voucherDate")
    ]
)
data class VoucherEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val voucherNumber: Long,
    val voucherType: VoucherType,
    val partyType: PartyType,
    val partyId: Long,
    val amountScaled: Long,
    val paymentMethod: String = "نقدي",
    val description: String = "",
    val isDeleted: Boolean = false,
    val voucherDate: Long = System.currentTimeMillis()
)

// 12. VoucherAllocations
@Entity(
    tableName = "voucher_allocations",
    foreignKeys = [
        ForeignKey(
            entity = VoucherEntity::class,
            parentColumns = ["id"],
            childColumns = ["voucherId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = InvoiceEntity::class,
            parentColumns = ["id"],
            childColumns = ["invoiceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("voucherId"), Index("invoiceId")]
)
data class VoucherAllocationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val voucherId: Long,
    val invoiceId: Long,
    val allocatedScaled: Long
)

// 13. StockMovements
@Entity(
    tableName = "stock_movements",
    foreignKeys = [
        ForeignKey(
            entity = ProductEntity::class,
            parentColumns = ["id"],
            childColumns = ["productId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = WarehouseEntity::class,
            parentColumns = ["id"],
            childColumns = ["warehouseId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [Index("productId"), Index("warehouseId"), Index("sourceInvoiceId"), Index("createdAt")]
)
data class StockMovementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    val warehouseId: Long,
    val movementType: StockMovementType,
    val sourceInvoiceId: Long? = null,
    val qtyDeltaScaled: Long,
    val unitCostScaled: Long,
    val balanceAfterScaled: Long,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "0") val isReversed: Boolean = false,
    @ColumnInfo(defaultValue = "NULL") val previousAvgCostScaled: Long? = null
)

// 14. Expenses
@Entity(tableName = "expenses", indices = [Index("category"), Index("expenseDate")])
data class ExpenseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String,
    val description: String,
    val amountScaled: Long,
    val paymentMethod: String = "نقدي",
    val notes: String = "",
    val expenseDate: Long = System.currentTimeMillis()
)

// 15. IncomeTransactions
@Entity(tableName = "income_transactions", indices = [Index("category"), Index("incomeDate")])
data class IncomeTransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String,
    val description: String,
    val amountScaled: Long,
    val paymentMethod: String = "نقدي",
    val notes: String = "",
    val incomeDate: Long = System.currentTimeMillis()
)

// 16. Notes
@Entity(tableName = "notes", indices = [Index("updatedAt"), Index("isDraft")])
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val content: String,
    val isDraft: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

// 17. Attachments
@Entity(tableName = "attachments", indices = [Index("ownerType", "ownerId")])
data class AttachmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerType: String,
    val ownerId: Long,
    val filePath: String,
    val mimeType: String,
    val createdAt: Long = System.currentTimeMillis()
)

// 18. Settings
@Entity(tableName = "settings")
data class SettingEntity(
    @PrimaryKey val key: String,
    val value: String
)

// 19. AuditLogs
@Entity(tableName = "audit_logs", indices = [Index("createdAt")])
data class AuditLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val action: String,
    val entityName: String,
    val entityId: Long?,
    val details: String,
    val createdAt: Long = System.currentTimeMillis()
)

// 20. BackupHistory
@Entity(tableName = "backup_history", indices = [Index("createdAt")])
data class BackupHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val checksumSha256: String,
    val schemaVersion: Int,
    val isEncrypted: Boolean,
    val createdAt: Long = System.currentTimeMillis()
)
