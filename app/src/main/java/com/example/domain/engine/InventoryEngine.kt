package com.example.domain.engine

import com.example.data.db.dao.InventoryDao
import com.example.data.db.entities.*
import com.example.domain.model.FixedPoint

class InsufficientStockException(
    val productName: String,
    val availableScaled: Long,
    val requestedScaled: Long
) : IllegalStateException(
    "الكمية غير كافية للصنف ($productName). المتوفر: ${FixedPoint.formatDisplay(availableScaled)}، المطلوب: ${FixedPoint.formatDisplay(requestedScaled)}"
)

class InventoryEngine(private val dao: InventoryDao) {

    /** ONLY called by ITEM_BASED Purchase Invoices */
    suspend fun recordPurchaseIn(
        invoiceId: Long,
        invoiceNumber: Long,
        warehouseId: Long,
        item: InvoiceItemEntity,
        updateSellPriceBaseScaled: Long? = null
    ) {
        val productId = requireNotNull(item.productId) { "فاتورة المشتريات الصنفية تتطلب اختيار صنف" }
        val product = dao.getProductById(productId) ?: error("الصنف غير موجود: $productId")

        val baseQtyIn = FixedPoint.multiply(item.qtyScaled, item.conversionFactorScaled)
        require(baseQtyIn > 0L) { "الكمية المشتراة يجب أن تكون أكبر من صفر" }

        val newStock = product.stockQtyScaled + baseQtyIn

        // Moving Weighted Average Cost per smallest base unit
        val oldVal = FixedPoint.multiply(product.stockQtyScaled, product.avgCostScaled)
        val newVal = item.lineTotalScaled
        val newAvgCost = if (newStock > 0L) FixedPoint.divide(oldVal + newVal, newStock) else product.avgCostScaled
        val unitPurchaseCostBase = FixedPoint.divide(item.lineTotalScaled, baseQtyIn)

        if (updateSellPriceBaseScaled != null && updateSellPriceBaseScaled > 0L) {
            dao.updateProductStockCostAndPrice(productId, newStock, newAvgCost, updateSellPriceBaseScaled)
        } else {
            dao.updateProductStockAndCost(productId, newStock, newAvgCost)
        }

        dao.insertStockMovement(
            StockMovementEntity(
                productId = productId,
                warehouseId = warehouseId,
                movementType = StockMovementType.PURCHASE_IN,
                sourceInvoiceId = invoiceId,
                qtyDeltaScaled = baseQtyIn,
                unitCostScaled = unitPurchaseCostBase,
                balanceAfterScaled = newStock,
                notes = "فاتورة مشتريات أصناف #$invoiceNumber"
            )
        )
    }

    /** ONLY called by ITEM_BASED Sales Invoices */
    suspend fun recordSaleOut(
        invoiceId: Long,
        invoiceNumber: Long,
        warehouseId: Long,
        item: InvoiceItemEntity
    ): Long {
        val productId = requireNotNull(item.productId) { "فاتورة المبيعات الصنفية تتطلب اختيار صنف" }
        val product = dao.getProductById(productId) ?: error("الصنف غير موجود: $productId")

        val baseQtyOut = FixedPoint.multiply(item.qtyScaled, item.conversionFactorScaled)
        require(baseQtyOut > 0L) { "الكمية المباعة يجب أن تكون أكبر من صفر" }

        if (product.stockQtyScaled < baseQtyOut) {
            throw InsufficientStockException(product.name, product.stockQtyScaled, baseQtyOut)
        }

        val newStock = product.stockQtyScaled - baseQtyOut
        dao.updateProductStockAndCost(productId, newStock, product.avgCostScaled)
        dao.insertStockMovement(
            StockMovementEntity(
                productId = productId,
                warehouseId = warehouseId,
                movementType = StockMovementType.SALE_OUT,
                sourceInvoiceId = invoiceId,
                qtyDeltaScaled = -baseQtyOut,
                unitCostScaled = product.avgCostScaled,
                balanceAfterScaled = newStock,
                notes = "فاتورة مبيعات أصناف #$invoiceNumber"
            )
        )
        return product.avgCostScaled
    }

    /** Reverses all stock movements linked to an ITEM_BASED invoice on edit or deletion */
    suspend fun reverseInvoiceStock(invoice: InvoiceEntity) {
        if (invoice.invoiceType != InvoiceType.ITEM_BASED) return
        val movements = dao.getMovementsForInvoice(invoice.id)
        for (mv in movements) {
            // Skip already-reversed rows or reversals
            if (mv.movementType == StockMovementType.PURCHASE_REVERSAL ||
                mv.movementType == StockMovementType.SALE_REVERSAL
            ) continue

            val product = dao.getProductById(mv.productId) ?: continue
            val reverseDelta = -mv.qtyDeltaScaled
            val newStock = product.stockQtyScaled + reverseDelta
            if (newStock < 0L) {
                throw InsufficientStockException(product.name, product.stockQtyScaled, -reverseDelta)
            }
            dao.updateProductStockAndCost(product.id, newStock, product.avgCostScaled)
            val revType = if (mv.movementType == StockMovementType.PURCHASE_IN) {
                StockMovementType.PURCHASE_REVERSAL
            } else {
                StockMovementType.SALE_REVERSAL
            }
            dao.insertStockMovement(
                StockMovementEntity(
                    productId = mv.productId,
                    warehouseId = mv.warehouseId,
                    movementType = revType,
                    sourceInvoiceId = invoice.id,
                    qtyDeltaScaled = reverseDelta,
                    unitCostScaled = mv.unitCostScaled,
                    balanceAfterScaled = newStock,
                    notes = "عكس حركة فاتورة #${invoice.invoiceNumber}"
                )
            )
        }
    }

    suspend fun adjustStock(
        productId: Long,
        warehouseId: Long,
        newQtyScaled: Long,
        newAvgCostScaled: Long?,
        notes: String
    ) {
        require(newQtyScaled >= 0L) { "الكمية لا يمكن أن تكون سالبة" }
        val product = dao.getProductById(productId) ?: error("الصنف غير موجود")
        val delta = newQtyScaled - product.stockQtyScaled
        val cost = newAvgCostScaled ?: product.avgCostScaled
        dao.updateProductStockAndCost(productId, newQtyScaled, cost)
        dao.insertStockMovement(
            StockMovementEntity(
                productId = productId,
                warehouseId = warehouseId,
                movementType = StockMovementType.ADJUSTMENT,
                sourceInvoiceId = null,
                qtyDeltaScaled = delta,
                unitCostScaled = cost,
                balanceAfterScaled = newQtyScaled,
                notes = notes.ifBlank { "تسوية مخزنية يدوية" }
            )
        )
    }
}
