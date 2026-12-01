package com.example.domain.usecase

import androidx.room.withTransaction
import com.example.data.db.AppDatabase
import com.example.data.db.entities.*
import com.example.domain.engine.AccountingEngine
import com.example.domain.engine.InventoryEngine
import com.example.domain.model.FixedPoint

data class InvoiceLineInput(
    val productId: Long? = null,
    val unitId: Long? = null,
    val conversionFactorScaled: Long = FixedPoint.SCALE,
    val description: String,
    val qtyScaled: Long,
    val unitPriceScaled: Long = 0L,
    val lineTotalScaled: Long? = null,
    val updateSellPriceBaseScaled: Long? = null
)

data class SaveInvoiceRequest(
    val editInvoiceId: Long? = null,
    val clientRequestId: String,
    val invoiceType: InvoiceType,
    val transactionType: TransactionType,
    val paymentType: PaymentType,
    val customerId: Long? = null,
    val supplierId: Long? = null,
    val warehouseId: Long = 1L,
    val discountScaled: Long = 0L,
    val paidScaled: Long = 0L,
    val notes: String = "",
    val invoiceDate: Long = System.currentTimeMillis(),
    val items: List<InvoiceLineInput>
)

class SaveInvoiceUseCase(
    private val db: AppDatabase,
    private val accountingEngine: AccountingEngine,
    private val inventoryEngine: InventoryEngine
) {
    suspend operator fun invoke(req: SaveInvoiceRequest): Long = db.withTransaction {
        // 1. Idempotency guard against rapid duplicate taps
        val existingReq = db.invoiceDao().findByClientRequestId(req.clientRequestId)
        if (existingReq != null && req.editInvoiceId == null) {
            return@withTransaction existingReq.id
        }

        // 2. Filter out empty rows cleanly
        val validLines = req.items.filter { it.description.isNotBlank() && it.qtyScaled > 0L }
        require(validLines.isNotEmpty()) { "يجب إدخال بند واحد صالح على الأقل" }

        // 3. Authoritative totals in Kotlin (derives unitPrice when lineTotal is entered directly)
        val computedLines = validLines.map { line ->
            if (line.lineTotalScaled != null) {
                val total = line.lineTotalScaled.coerceAtLeast(0L)
                val derivedUnitPrice = FixedPoint.divide(total, line.qtyScaled)
                Triple(line.copy(unitPriceScaled = derivedUnitPrice), total, derivedUnitPrice)
            } else {
                val total = FixedPoint.multiply(line.qtyScaled, line.unitPriceScaled)
                Triple(line, total, line.unitPriceScaled)
            }
        }
        val subtotal = computedLines.sumOf { it.second }
        val discount = req.discountScaled.coerceIn(0L, subtotal)
        val total = (subtotal - discount).coerceAtLeast(0L)
        val paid = when (req.paymentType) {
            PaymentType.CASH -> total
            PaymentType.CREDIT -> 0L
            PaymentType.PARTIAL -> req.paidScaled.coerceIn(0L, total)
        }
        val remaining = total - paid

        // Credit/Partial sales/purchases require a customer/supplier account
        if (req.paymentType != PaymentType.CASH) {
            if (req.transactionType == TransactionType.SALE) {
                requireNotNull(req.customerId) { "الفاتورة الآجلة أو الجزئية تتطلب اختيار عميل" }
            } else {
                requireNotNull(req.supplierId) { "فاتورة الشراء الآجلة أو الجزئية تتطلب اختيار مورد" }
            }
        }

        val invoiceId: Long
        val invoiceNumber: Long

        if (req.editInvoiceId != null) {
            val old = db.invoiceDao().getById(req.editInvoiceId)
                ?: error("الفاتورة المطلوب تعديلها غير موجودة")
            require(old.invoiceType == req.invoiceType && old.transactionType == req.transactionType) {
                "لا يمكن تغيير تصنيف الفاتورة أثناء التعديل"
            }
            accountingEngine.reverseInvoiceAccounting(old)
            inventoryEngine.reverseInvoiceStock(old)
            db.invoiceDao().deleteItemsByInvoiceId(old.id)

            invoiceId = old.id
            invoiceNumber = old.invoiceNumber
            db.invoiceDao().updateInvoice(
                old.copy(
                    clientRequestId = req.clientRequestId,
                    paymentType = req.paymentType,
                    customerId = req.customerId,
                    supplierId = req.supplierId,
                    warehouseId = if (req.invoiceType == InvoiceType.ITEM_BASED) req.warehouseId else null,
                    subtotalScaled = subtotal,
                    discountScaled = discount,
                    totalScaled = total,
                    paidScaled = paid,
                    remainingScaled = remaining,
                    notes = req.notes,
                    invoiceDate = req.invoiceDate
                )
            )
        } else {
            invoiceNumber = db.invoiceDao().getNextInvoiceNumber(req.invoiceType, req.transactionType)
            invoiceId = db.invoiceDao().insertInvoice(
                InvoiceEntity(
                    clientRequestId = req.clientRequestId,
                    invoiceNumber = invoiceNumber,
                    invoiceType = req.invoiceType,
                    transactionType = req.transactionType,
                    paymentType = req.paymentType,
                    customerId = req.customerId,
                    supplierId = req.supplierId,
                    warehouseId = if (req.invoiceType == InvoiceType.ITEM_BASED) req.warehouseId else null,
                    subtotalScaled = subtotal,
                    discountScaled = discount,
                    totalScaled = total,
                    paidScaled = paid,
                    remainingScaled = remaining,
                    notes = req.notes,
                    invoiceDate = req.invoiceDate
                )
            )
        }

        // 4. Process items with strict ITEM_BASED vs FREE isolation
        val itemEntities = computedLines.map { (line, lineTotal, derivedUnitPrice) ->
            when (req.invoiceType) {
                InvoiceType.FREE -> {
                    // FREE INVOICE RULE: Never touches products, stock_movements, or costs
                    InvoiceItemEntity(
                        invoiceId = invoiceId,
                        productId = null,
                        unitId = null,
                        conversionFactorScaled = FixedPoint.SCALE,
                        description = line.description.trim(),
                        qtyScaled = line.qtyScaled,
                        unitPriceScaled = derivedUnitPrice,
                        lineTotalScaled = lineTotal,
                        costAtSaleScaled = 0L
                    )
                }
                InvoiceType.ITEM_BASED -> {
                    requireNotNull(line.productId) { "الفاتورة الصنفية تتطلب اختيار صنف من المخزون" }
                    val entity = InvoiceItemEntity(
                        invoiceId = invoiceId,
                        productId = line.productId,
                        unitId = line.unitId,
                        conversionFactorScaled = line.conversionFactorScaled,
                        description = line.description.trim(),
                        qtyScaled = line.qtyScaled,
                        unitPriceScaled = derivedUnitPrice,
                        lineTotalScaled = lineTotal
                    )
                    val costAtSale = if (req.transactionType == TransactionType.PURCHASE) {
                        inventoryEngine.recordPurchaseIn(
                            invoiceId = invoiceId,
                            invoiceNumber = invoiceNumber,
                            warehouseId = req.warehouseId,
                            item = entity,
                            updateSellPriceBaseScaled = line.updateSellPriceBaseScaled
                        )
                        0L
                    } else {
                        inventoryEngine.recordSaleOut(
                            invoiceId = invoiceId,
                            invoiceNumber = invoiceNumber,
                            warehouseId = req.warehouseId,
                            item = entity
                        )
                    }
                    entity.copy(costAtSaleScaled = costAtSale)
                }
            }
        }
        db.invoiceDao().insertInvoiceItems(itemEntities)

        // 5. Post accounting entry when party is selected
        val savedInvoice = db.invoiceDao().getById(invoiceId)!!
        accountingEngine.postInvoice(savedInvoice)

        db.financeAndNotesDao().logAudit(
            AuditLogEntity(
                action = if (req.editInvoiceId != null) "UPDATE_INVOICE" else "CREATE_INVOICE",
                entityName = "invoices",
                entityId = invoiceId,
                details = "${req.invoiceType.name}_${req.transactionType.name} #$invoiceNumber"
            )
        )
        invoiceId
    }

    suspend fun deleteInvoice(invoiceId: Long) = db.withTransaction {
        val inv = db.invoiceDao().getById(invoiceId) ?: error("الفاتورة غير موجودة")
        if (inv.isDeleted) return@withTransaction
        accountingEngine.reverseInvoiceAccounting(inv)
        inventoryEngine.reverseInvoiceStock(inv)
        db.invoiceDao().markDeleted(invoiceId)
        db.financeAndNotesDao().logAudit(
            AuditLogEntity(
                action = "DELETE_INVOICE",
                entityName = "invoices",
                entityId = invoiceId,
                details = "حذف وعكس فاتورة #${inv.invoiceNumber}"
            )
        )
    }
}
