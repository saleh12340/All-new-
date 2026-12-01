package com.example.data.db

import androidx.room.TypeConverter
import com.example.data.db.entities.*

class Converters {
    @TypeConverter fun fromInvoiceType(v: InvoiceType): String = v.name
    @TypeConverter fun toInvoiceType(v: String): InvoiceType = InvoiceType.valueOf(v)

    @TypeConverter fun fromTransactionType(v: TransactionType): String = v.name
    @TypeConverter fun toTransactionType(v: String): TransactionType = TransactionType.valueOf(v)

    @TypeConverter fun fromPaymentType(v: PaymentType): String = v.name
    @TypeConverter fun toPaymentType(v: String): PaymentType = PaymentType.valueOf(v)

    @TypeConverter fun fromPartyType(v: PartyType): String = v.name
    @TypeConverter fun toPartyType(v: String): PartyType = PartyType.valueOf(v)

    @TypeConverter fun fromVoucherType(v: VoucherType): String = v.name
    @TypeConverter fun toVoucherType(v: String): VoucherType = VoucherType.valueOf(v)

    @TypeConverter fun fromStockMovementType(v: StockMovementType): String = v.name
    @TypeConverter fun toStockMovementType(v: String): StockMovementType = StockMovementType.valueOf(v)
}
