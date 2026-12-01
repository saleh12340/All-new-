package com.example.domain.engine

import com.example.data.db.dao.AccountingDao
import com.example.data.db.dao.FinanceAndNotesDao
import com.example.data.db.entities.*

class AccountingEngine(
    private val dao: AccountingDao,
    private val auditDao: FinanceAndNotesDao
) {

    suspend fun postInvoice(invoice: InvoiceEntity) {
        val prefix = if (invoice.invoiceType == InvoiceType.ITEM_BASED) "ITEM" else "FREE"
        val typeAr = if (invoice.invoiceType == InvoiceType.FREE) "حرة" else "أصناف"

        when (invoice.transactionType) {
            TransactionType.SALE -> {
                val customerId = invoice.customerId ?: return // Independent cash sale
                val sourceType = "INVOICE_${prefix}_SALE"
                dao.insertTransaction(
                    AccountTransactionEntity(
                        partyType = PartyType.CUSTOMER,
                        partyId = customerId,
                        sourceType = sourceType,
                        sourceId = invoice.id,
                        debitScaled = invoice.totalScaled,
                        creditScaled = invoice.paidScaled,
                        description = "فاتورة مبيعات ($typeAr) #${invoice.invoiceNumber}",
                        transactionDate = invoice.invoiceDate
                    )
                )
            }
            TransactionType.PURCHASE -> {
                val supplierId = invoice.supplierId ?: return // Independent cash purchase
                val sourceType = "INVOICE_${prefix}_PURCHASE"
                dao.insertTransaction(
                    AccountTransactionEntity(
                        partyType = PartyType.SUPPLIER,
                        partyId = supplierId,
                        sourceType = sourceType,
                        sourceId = invoice.id,
                        debitScaled = invoice.paidScaled,
                        creditScaled = invoice.totalScaled,
                        description = "فاتورة مشتريات ($typeAr) #${invoice.invoiceNumber}",
                        transactionDate = invoice.invoiceDate
                    )
                )
            }
        }
    }

    suspend fun reverseInvoiceAccounting(invoice: InvoiceEntity) {
        dao.markReversedBySource("INVOICE_%", invoice.id)
        auditDao.logAudit(
            AuditLogEntity(
                action = "REVERSE_INVOICE_ACCOUNTING",
                entityName = "invoices",
                entityId = invoice.id,
                details = "عكس قيد فاتورة #${invoice.invoiceNumber} (${invoice.invoiceType.name})"
            )
        )
    }

    suspend fun postVoucher(voucher: VoucherEntity) {
        val (debit, credit) = when (voucher.voucherType) {
            VoucherType.RECEIPT -> {
                if (voucher.partyType == PartyType.CUSTOMER) 0L to voucher.amountScaled
                else voucher.amountScaled to 0L
            }
            VoucherType.PAYMENT -> {
                if (voucher.partyType == PartyType.SUPPLIER) voucher.amountScaled to 0L
                else 0L to voucher.amountScaled
            }
            VoucherType.DEDUCTION -> 0L to voucher.amountScaled
            VoucherType.DELIVERY, VoucherType.ADJUSTMENT -> voucher.amountScaled to 0L
        }
        val label = when (voucher.voucherType) {
            VoucherType.RECEIPT -> "سند قبض"
            VoucherType.PAYMENT -> "سند صرف"
            VoucherType.DELIVERY -> "سند تسليم"
            VoucherType.DEDUCTION -> "سند خصم"
            VoucherType.ADJUSTMENT -> "سند تسوية"
        }
        dao.insertTransaction(
            AccountTransactionEntity(
                partyType = voucher.partyType,
                partyId = voucher.partyId,
                sourceType = "VOUCHER_${voucher.voucherType.name}",
                sourceId = voucher.id,
                debitScaled = debit,
                creditScaled = credit,
                description = voucher.description.ifBlank { "$label #${voucher.voucherNumber}" },
                transactionDate = voucher.voucherDate
            )
        )
    }

    suspend fun reverseVoucherAccounting(voucher: VoucherEntity) {
        dao.markReversedBySource("VOUCHER_%", voucher.id)
        auditDao.logAudit(
            AuditLogEntity(
                action = "REVERSE_VOUCHER",
                entityName = "vouchers",
                entityId = voucher.id,
                details = "عكس قيد سند #${voucher.voucherNumber}"
            )
        )
    }
}
