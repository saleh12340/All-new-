package com.example.domain.engine

import com.example.data.db.AppDatabase
import com.example.data.db.entities.*
import com.example.domain.model.FixedPoint
import java.util.Calendar

data class DashboardSummary(
    val businessName: String,
    val businessPhone: String,
    val totalCustomerReceivablesScaled: Long,
    val totalSupplierPayablesScaled: Long,
    val inventoryValueScaled: Long,
    val dailySalesScaled: Long,
    val dailyPurchasesScaled: Long
)

data class PeriodReport(
    val itemSalesTotalScaled: Long,
    val freeSalesTotalScaled: Long,
    val itemPurchasesTotalScaled: Long,
    val freePurchasesTotalScaled: Long,
    val cashReceiptsScaled: Long,
    val cashPaymentsScaled: Long,
    val totalExpensesScaled: Long,
    val totalOtherIncomeScaled: Long,
    val itemGrossProfitScaled: Long,
    val hasValidProfitCost: Boolean
)

class ReportEngine(private val db: AppDatabase) {

    suspend fun getDashboardSummary(): DashboardSummary {
        val customers = db.customerDao().listWithBalances()
        val suppliers = db.supplierDao().listWithBalances()
        val products = db.catalogDao().listProducts()

        val receivables = customers.filter { it.balanceScaled > 0L }.sumOf { it.balanceScaled }
        val payables = suppliers.filter { it.balanceScaled > 0L }.sumOf { it.balanceScaled }
        val invValue = products.fold(0L) { acc, p ->
            if (p.stockQtyScaled > 0L && p.avgCostScaled > 0L) {
                acc + FixedPoint.multiply(p.stockQtyScaled, p.avgCostScaled)
            } else acc
        }

        val (startToday, endToday) = dayRangeMillis()
        val todayInvoices = db.invoiceDao().listSummaries(null, null, startToday, endToday, 500, 0)
        val dailySales = todayInvoices.filter { it.transactionType == TransactionType.SALE }.sumOf { it.totalScaled }
        val dailyPurchases = todayInvoices.filter { it.transactionType == TransactionType.PURCHASE }.sumOf { it.totalScaled }

        val bName = db.financeAndNotesDao().getSetting("business_name") ?: "بقالة العزي"
        val bPhone = db.financeAndNotesDao().getSetting("business_phone") ?: "776425052"

        return DashboardSummary(
            businessName = bName,
            businessPhone = bPhone,
            totalCustomerReceivablesScaled = receivables,
            totalSupplierPayablesScaled = payables,
            inventoryValueScaled = invValue,
            dailySalesScaled = dailySales,
            dailyPurchasesScaled = dailyPurchases
        )
    }

    suspend fun buildPeriodReport(fromMs: Long, toMs: Long): PeriodReport {
        val invoices = db.invoiceDao().listSummaries(null, null, fromMs, toMs, 2000, 0)
        val itemSales = invoices.filter { it.invoiceType == InvoiceType.ITEM_BASED && it.transactionType == TransactionType.SALE }
        val freeSales = invoices.filter { it.invoiceType == InvoiceType.FREE && it.transactionType == TransactionType.SALE }
        val itemPurchases = invoices.filter { it.invoiceType == InvoiceType.ITEM_BASED && it.transactionType == TransactionType.PURCHASE }
        val freePurchases = invoices.filter { it.invoiceType == InvoiceType.FREE && it.transactionType == TransactionType.PURCHASE }

        val vouchers = db.voucherDao().listVouchers(fromMs, toMs)
        val receipts = vouchers.filter { it.voucherType == VoucherType.RECEIPT }.sumOf { it.amountScaled }
        val payments = vouchers.filter { it.voucherType == VoucherType.PAYMENT }.sumOf { it.amountScaled }

        val expenses = db.financeAndNotesDao().listExpenses(fromMs, toMs).sumOf { it.amountScaled }
        val income = db.financeAndNotesDao().listIncome(fromMs, toMs).sumOf { it.amountScaled }

        // Profit computed strictly on ITEM_BASED sales where valid costAtSaleScaled exists
        var grossProfit = 0L
        var anyValidCost = false
        for (inv in itemSales) {
            val items = db.invoiceDao().getItems(inv.id)
            for (it in items) {
                if (it.costAtSaleScaled > 0L) {
                    anyValidCost = true
                    val baseQty = FixedPoint.multiply(it.qtyScaled, it.conversionFactorScaled)
                    val totalCost = FixedPoint.multiply(baseQty, it.costAtSaleScaled)
                    grossProfit += (it.lineTotalScaled - totalCost)
                }
            }
        }

        return PeriodReport(
            itemSalesTotalScaled = itemSales.sumOf { it.totalScaled },
            freeSalesTotalScaled = freeSales.sumOf { it.totalScaled },
            itemPurchasesTotalScaled = itemPurchases.sumOf { it.totalScaled },
            freePurchasesTotalScaled = freePurchases.sumOf { it.totalScaled },
            cashReceiptsScaled = receipts,
            cashPaymentsScaled = payments,
            totalExpensesScaled = expenses,
            totalOtherIncomeScaled = income,
            itemGrossProfitScaled = grossProfit,
            hasValidProfitCost = anyValidCost
        )
    }

    private fun dayRangeMillis(): Pair<Long, Long> {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val start = cal.timeInMillis
        cal.set(Calendar.HOUR_OF_DAY, 23)
        cal.set(Calendar.MINUTE, 59)
        cal.set(Calendar.SECOND, 59)
        cal.set(Calendar.MILLISECOND, 999)
        return start to cal.timeInMillis
    }
}
