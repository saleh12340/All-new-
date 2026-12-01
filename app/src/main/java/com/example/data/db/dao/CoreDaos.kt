package com.example.data.db.dao

import androidx.room.*
import com.example.data.db.entities.*

data class PartyBalanceSummary(
    val id: Long,
    val name: String,
    val phone: String,
    val address: String,
    val openingBalanceScaled: Long,
    val notes: String,
    val createdAt: Long,
    val balanceScaled: Long
)

data class ProductSummary(
    val id: Long,
    val name: String,
    val barcode: String?,
    val categoryId: Long?,
    val baseUnitId: Long,
    val baseUnitName: String,
    val stockQtyScaled: Long,
    val avgCostScaled: Long,
    val defaultSellPriceScaled: Long,
    val minStockAlertScaled: Long
)

data class InvoiceSummary(
    val id: Long,
    val invoiceNumber: Long,
    val invoiceType: InvoiceType,
    val transactionType: TransactionType,
    val paymentType: PaymentType,
    val customerId: Long?,
    val supplierId: Long?,
    val partyName: String?,
    val totalScaled: Long,
    val paidScaled: Long,
    val remainingScaled: Long,
    val invoiceDate: Long,
    val createdAt: Long
)

data class StockMovementDetail(
    val id: Long,
    val productId: Long,
    val productName: String,
    val movementType: StockMovementType,
    val sourceInvoiceId: Long?,
    val qtyDeltaScaled: Long,
    val unitCostScaled: Long,
    val balanceAfterScaled: Long,
    val notes: String,
    val createdAt: Long
)

data class AccountTransactionDetail(
    val id: Long,
    val partyType: PartyType,
    val partyId: Long,
    val partyName: String,
    val sourceType: String,
    val sourceId: Long,
    val debitScaled: Long,
    val creditScaled: Long,
    val description: String,
    val transactionDate: Long
)

@Dao
interface CustomerDao {
    @Insert suspend fun insert(customer: CustomerEntity): Long
    @Update suspend fun update(customer: CustomerEntity)

    @Query("SELECT * FROM customers WHERE id = :id")
    suspend fun getById(id: Long): CustomerEntity?

    @Query("""
        SELECT c.id, c.name, c.phone, c.address, c.openingBalanceScaled, c.notes, c.createdAt,
               c.openingBalanceScaled + COALESCE((
                   SELECT SUM(debitScaled - creditScaled) FROM account_transactions
                   WHERE partyType = 'CUSTOMER' AND partyId = c.id AND isReversed = 0
               ), 0) AS balanceScaled
        FROM customers c
        WHERE c.isArchived = 0 AND (:query = '' OR c.name LIKE '%' || :query || '%' OR c.phone LIKE '%' || :query || '%')
        ORDER BY c.createdAt DESC, c.id DESC
    """)
    suspend fun listWithBalances(query: String = ""): List<PartyBalanceSummary>

    @Query("SELECT COUNT(*) FROM invoices WHERE customerId = :id AND isDeleted = 0")
    suspend fun countInvoices(id: Long): Int

    @Query("SELECT COUNT(*) FROM account_transactions WHERE partyType = 'CUSTOMER' AND partyId = :id AND isReversed = 0")
    suspend fun countTransactions(id: Long): Int

    @Query("DELETE FROM customers WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE customers SET isArchived = 1 WHERE id = :id")
    suspend fun archiveById(id: Long)
}

@Dao
interface SupplierDao {
    @Insert suspend fun insert(supplier: SupplierEntity): Long
    @Update suspend fun update(supplier: SupplierEntity)

    @Query("SELECT * FROM suppliers WHERE id = :id")
    suspend fun getById(id: Long): SupplierEntity?

    @Query("""
        SELECT s.id, s.name, s.phone, s.address, s.openingBalanceScaled, s.notes, s.createdAt,
               s.openingBalanceScaled + COALESCE((
                   SELECT SUM(creditScaled - debitScaled) FROM account_transactions
                   WHERE partyType = 'SUPPLIER' AND partyId = s.id AND isReversed = 0
               ), 0) AS balanceScaled
        FROM suppliers s
        WHERE s.isArchived = 0 AND (:query = '' OR s.name LIKE '%' || :query || '%' OR s.phone LIKE '%' || :query || '%')
        ORDER BY s.createdAt DESC, s.id DESC
    """)
    suspend fun listWithBalances(query: String = ""): List<PartyBalanceSummary>

    @Query("SELECT COUNT(*) FROM invoices WHERE supplierId = :id AND isDeleted = 0")
    suspend fun countInvoices(id: Long): Int

    @Query("SELECT COUNT(*) FROM account_transactions WHERE partyType = 'SUPPLIER' AND partyId = :id AND isReversed = 0")
    suspend fun countTransactions(id: Long): Int

    @Query("DELETE FROM suppliers WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE suppliers SET isArchived = 1 WHERE id = :id")
    suspend fun archiveById(id: Long)
}

@Dao
interface CatalogDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertCategory(category: CategoryEntity): Long
    @Query("SELECT * FROM categories ORDER BY name ASC") suspend fun listCategories(): List<CategoryEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertUnit(unit: UnitEntity): Long
    @Query("SELECT * FROM units ORDER BY id ASC") suspend fun listUnits(): List<UnitEntity>
    @Query("SELECT * FROM units WHERE id = :id") suspend fun getUnitById(id: Long): UnitEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertWarehouse(warehouse: WarehouseEntity): Long
    @Query("SELECT * FROM warehouses ORDER BY id ASC") suspend fun listWarehouses(): List<WarehouseEntity>

    @Insert suspend fun insertProduct(product: ProductEntity): Long
    @Update suspend fun updateProduct(product: ProductEntity)
    @Query("SELECT * FROM products WHERE id = :id") suspend fun getProductById(id: Long): ProductEntity?
    @Query("SELECT COUNT(*) FROM products") suspend fun countProducts(): Int

    @Query("""
        SELECT p.id, p.name, p.barcode, p.categoryId, p.baseUnitId,
               u.name AS baseUnitName, p.stockQtyScaled, p.avgCostScaled,
               p.defaultSellPriceScaled, p.minStockAlertScaled
        FROM products p
        JOIN units u ON u.id = p.baseUnitId
        WHERE (:query = '' OR p.name LIKE '%' || :query || '%' OR p.barcode LIKE '%' || :query || '%')
        ORDER BY p.name ASC
    """)
    suspend fun listProducts(query: String = ""): List<ProductSummary>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertProductUnit(pu: ProductUnitEntity): Long
    @Query("""
        SELECT pu.*, u.name AS unitName
        FROM product_units pu
        JOIN units u ON u.id = pu.unitId
        WHERE pu.productId = :productId
        ORDER BY pu.conversionFactorScaled ASC
    """)
    suspend fun getProductUnitsWithNames(productId: Long): List<ProductUnitWithName>

    @Query("SELECT * FROM product_units WHERE productId = :productId AND unitId = :unitId LIMIT 1")
    suspend fun findProductUnit(productId: Long, unitId: Long): ProductUnitEntity?
}

data class ProductUnitWithName(
    val id: Long,
    val productId: Long,
    val unitId: Long,
    val unitName: String,
    val conversionFactorScaled: Long,
    val sellPriceScaled: Long,
    val isDefaultPurchaseUnit: Boolean
)

@Dao
interface InventoryDao {
    @Query("SELECT * FROM products WHERE id = :id")
    suspend fun getProductById(id: Long): ProductEntity?

    @Query("UPDATE products SET stockQtyScaled = :newStockScaled, avgCostScaled = :newAvgCostScaled WHERE id = :productId")
    suspend fun updateProductStockAndCost(productId: Long, newStockScaled: Long, newAvgCostScaled: Long)

    @Query("UPDATE products SET stockQtyScaled = :newStockScaled, avgCostScaled = :newAvgCostScaled, defaultSellPriceScaled = :sellPriceScaled WHERE id = :productId")
    suspend fun updateProductStockCostAndPrice(productId: Long, newStockScaled: Long, newAvgCostScaled: Long, sellPriceScaled: Long)

    @Insert suspend fun insertStockMovement(movement: StockMovementEntity): Long

    @Query("SELECT COUNT(*) FROM stock_movements")
    suspend fun countAllMovements(): Int

    @Query("SELECT * FROM stock_movements WHERE sourceInvoiceId = :invoiceId ORDER BY createdAt DESC, id DESC")
    suspend fun getMovementsForInvoice(invoiceId: Long): List<StockMovementEntity>

    @Query("UPDATE stock_movements SET isReversed = 1 WHERE id = :movementId")
    suspend fun markMovementReversed(movementId: Long)

    @Query("""
        SELECT COUNT(*) FROM stock_movements
        WHERE productId = :productId
          AND (sourceInvoiceId IS NULL OR sourceInvoiceId != :invoiceId)
          AND createdAt >= :movementCreatedAt
          AND isReversed = 0
          AND movementType NOT IN ('PURCHASE_REVERSAL', 'SALE_REVERSAL')
    """)
    suspend fun countLaterMovements(productId: Long, invoiceId: Long, movementCreatedAt: Long): Int

    @Query("""
        SELECT sm.id, sm.productId, p.name AS productName, sm.movementType,
               sm.sourceInvoiceId, sm.qtyDeltaScaled, sm.unitCostScaled,
               sm.balanceAfterScaled, sm.notes, sm.createdAt
        FROM stock_movements sm
        JOIN products p ON p.id = sm.productId
        WHERE (:productId IS NULL OR sm.productId = :productId)
          AND sm.createdAt BETWEEN :fromMs AND :toMs
        ORDER BY sm.createdAt DESC, sm.id DESC
        LIMIT 200
    """)
    suspend fun listMovements(productId: Long?, fromMs: Long, toMs: Long): List<StockMovementDetail>

    @Query("""
        SELECT COALESCE(SUM(
            CAST(stockQtyScaled AS REAL) * CAST(avgCostScaled AS REAL) / 10000.0
        ), 0.0) FROM products WHERE stockQtyScaled > 0
    """)
    suspend fun getInventoryValuationApprox(): Double
}

@Dao
interface InvoiceDao {
    @Query("SELECT * FROM invoices WHERE clientRequestId = :reqId LIMIT 1")
    suspend fun findByClientRequestId(reqId: String): InvoiceEntity?

    @Query("SELECT COALESCE(MAX(invoiceNumber), 0) + 1 FROM invoices WHERE invoiceType = :invType AND transactionType = :txType")
    suspend fun getNextInvoiceNumber(invType: InvoiceType, txType: TransactionType): Long

    @Insert suspend fun insertInvoice(invoice: InvoiceEntity): Long
    @Update suspend fun updateInvoice(invoice: InvoiceEntity)
    @Insert suspend fun insertInvoiceItems(items: List<InvoiceItemEntity>)
    @Query("DELETE FROM invoice_items WHERE invoiceId = :invoiceId")
    suspend fun deleteItemsByInvoiceId(invoiceId: Long)

    @Query("SELECT * FROM invoices WHERE id = :id")
    suspend fun getById(id: Long): InvoiceEntity?

    @Query("SELECT * FROM invoice_items WHERE invoiceId = :invoiceId ORDER BY id ASC")
    suspend fun getItems(invoiceId: Long): List<InvoiceItemEntity>

    @Query("UPDATE invoices SET isDeleted = 1 WHERE id = :id")
    suspend fun markDeleted(id: Long)

    @Query("""
        SELECT i.id, i.invoiceNumber, i.invoiceType, i.transactionType, i.paymentType,
               i.customerId, i.supplierId,
               COALESCE(c.name, s.name, 'عميل نقدي') AS partyName,
               i.totalScaled, i.paidScaled, i.remainingScaled, i.invoiceDate, i.createdAt
        FROM invoices i
        LEFT JOIN customers c ON c.id = i.customerId
        LEFT JOIN suppliers s ON s.id = i.supplierId
        WHERE i.isDeleted = 0
          AND (:invType IS NULL OR i.invoiceType = :invType)
          AND (:txType IS NULL OR i.transactionType = :txType)
          AND i.invoiceDate BETWEEN :fromMs AND :toMs
        ORDER BY i.createdAt DESC, i.id DESC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun listSummaries(
        invType: InvoiceType?,
        txType: TransactionType?,
        fromMs: Long,
        toMs: Long,
        limit: Int = 100,
        offset: Int = 0
    ): List<InvoiceSummary>
}

@Dao
interface AccountingDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTransaction(tx: AccountTransactionEntity): Long

    @Query("UPDATE account_transactions SET isReversed = 1 WHERE sourceType LIKE :sourcePattern AND sourceId = :sourceId")
    suspend fun markReversedBySource(sourcePattern: String, sourceId: Long)

    @Query("""
        SELECT COALESCE(c.openingBalanceScaled, 0) +
               COALESCE((SELECT SUM(debitScaled - creditScaled) FROM account_transactions
                         WHERE partyType = 'CUSTOMER' AND partyId = :customerId AND isReversed = 0), 0)
        FROM customers c WHERE c.id = :customerId
    """)
    suspend fun getCustomerBalance(customerId: Long): Long

    @Query("""
        SELECT COALESCE(s.openingBalanceScaled, 0) +
               COALESCE((SELECT SUM(creditScaled - debitScaled) FROM account_transactions
                         WHERE partyType = 'SUPPLIER' AND partyId = :supplierId AND isReversed = 0), 0)
        FROM suppliers s WHERE s.id = :supplierId
    """)
    suspend fun getSupplierBalance(supplierId: Long): Long

    @Query("""
        SELECT * FROM account_transactions
        WHERE partyType = :partyType AND partyId = :partyId AND isReversed = 0
          AND transactionDate BETWEEN :fromMs AND :toMs
        ORDER BY transactionDate ASC, id ASC
    """)
    suspend fun getStatement(partyType: PartyType, partyId: Long, fromMs: Long, toMs: Long): List<AccountTransactionEntity>

    @Query("""
        SELECT t.id, t.partyType, t.partyId,
               CASE WHEN t.partyType = 'CUSTOMER' THEN COALESCE(c.name, 'عميل')
                    ELSE COALESCE(s.name, 'مورد') END AS partyName,
               t.sourceType, t.sourceId, t.debitScaled, t.creditScaled, t.description, t.transactionDate
        FROM account_transactions t
        LEFT JOIN customers c ON t.partyType = 'CUSTOMER' AND c.id = t.partyId
        LEFT JOIN suppliers s ON t.partyType = 'SUPPLIER' AND s.id = t.partyId
        WHERE t.isReversed = 0
        ORDER BY t.transactionDate DESC, t.id DESC
        LIMIT :limit
    """)
    suspend fun listRecentTransactions(limit: Int = 15): List<AccountTransactionDetail>
}

@Dao
interface VoucherDao {
    @Insert suspend fun insert(voucher: VoucherEntity): Long
    @Query("SELECT * FROM vouchers WHERE id = :id") suspend fun getById(id: Long): VoucherEntity?
    @Query("SELECT COALESCE(MAX(voucherNumber), 0) + 1 FROM vouchers WHERE voucherType = :type")
    suspend fun nextNumber(type: VoucherType): Long
    @Query("UPDATE vouchers SET isDeleted = 1 WHERE id = :id")
    suspend fun markDeleted(id: Long)
    @Insert suspend fun insertAllocation(allocation: VoucherAllocationEntity): Long
    @Query("""
        SELECT v.*,
               CASE WHEN v.partyType = 'CUSTOMER' THEN COALESCE(c.name, '')
                    ELSE COALESCE(s.name, '') END AS partyName
        FROM vouchers v
        LEFT JOIN customers c ON v.partyType = 'CUSTOMER' AND c.id = v.partyId
        LEFT JOIN suppliers s ON v.partyType = 'SUPPLIER' AND s.id = v.partyId
        WHERE v.isDeleted = 0 AND v.voucherDate BETWEEN :fromMs AND :toMs
        ORDER BY v.voucherDate DESC, v.id DESC
        LIMIT 150
    """)
    suspend fun listVouchers(fromMs: Long, toMs: Long): List<VoucherWithParty>
}

data class VoucherWithParty(
    val id: Long,
    val voucherNumber: Long,
    val voucherType: VoucherType,
    val partyType: PartyType,
    val partyId: Long,
    val partyName: String,
    val amountScaled: Long,
    val paymentMethod: String,
    val description: String,
    val isDeleted: Boolean,
    val voucherDate: Long
)

@Dao
interface FinanceAndNotesDao {
    @Insert suspend fun insertExpense(expense: ExpenseEntity): Long
    @Query("DELETE FROM expenses WHERE id = :id") suspend fun deleteExpense(id: Long)
    @Query("SELECT * FROM expenses WHERE expenseDate BETWEEN :fromMs AND :toMs ORDER BY expenseDate DESC, id DESC")
    suspend fun listExpenses(fromMs: Long, toMs: Long): List<ExpenseEntity>

    @Insert suspend fun insertIncome(income: IncomeTransactionEntity): Long
    @Query("DELETE FROM income_transactions WHERE id = :id") suspend fun deleteIncome(id: Long)
    @Query("SELECT * FROM income_transactions WHERE incomeDate BETWEEN :fromMs AND :toMs ORDER BY incomeDate DESC, id DESC")
    suspend fun listIncome(fromMs: Long, toMs: Long): List<IncomeTransactionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveNote(note: NoteEntity): Long
    @Query("SELECT * FROM notes WHERE isDraft = 1 ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLatestDraft(): NoteEntity?
    @Query("SELECT * FROM notes WHERE isDraft = 0 ORDER BY updatedAt DESC")
    suspend fun listNotesHistory(): List<NoteEntity>
    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun getNoteById(id: Long): NoteEntity?
    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteNote(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putSetting(setting: SettingEntity)
    @Query("SELECT value FROM settings WHERE key = :key LIMIT 1")
    suspend fun getSetting(key: String): String?
    @Query("SELECT * FROM settings")
    suspend fun getAllSettings(): List<SettingEntity>

    @Insert suspend fun logAudit(log: AuditLogEntity)
    @Insert suspend fun insertBackupRecord(record: BackupHistoryEntity)
    @Query("SELECT * FROM backup_history ORDER BY createdAt DESC LIMIT 30")
    suspend fun listBackups(): List<BackupHistoryEntity>
}
