package com.example

import android.content.Context
import android.graphics.Typeface
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.backup.BackupRestoreManager
import com.example.data.db.AppDatabase
import com.example.data.db.ensureSeedDefaults
import com.example.data.db.entities.*
import com.example.domain.engine.*
import com.example.domain.model.FixedPoint
import com.example.domain.usecase.*
import com.example.printing.ArabicInvoiceRasterizer
import com.example.sharing.DocumentShareManager
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AlAzziFunctionalTests {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var accounting: AccountingEngine
    private lateinit var inventory: InventoryEngine
    private lateinit var saveInvoice: SaveInvoiceUseCase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        accounting = AccountingEngine(db.accountingDao(), db.financeAndNotesDao())
        inventory = InventoryEngine(db.inventoryDao())
        saveInvoice = SaveInvoiceUseCase(db, accounting, inventory)
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun accountingTest_creditSalesAndReceipt_returnsExact9000() = runTest {
        db.ensureSeedDefaults()
        val custId = db.customerDao().insert(CustomerEntity(name = "أحمد علي"))

        // 1. Credit sale 10,000
        saveInvoice(
            SaveInvoiceRequest(
                clientRequestId = "acc-1",
                invoiceType = InvoiceType.FREE,
                transactionType = TransactionType.SALE,
                paymentType = PaymentType.CREDIT,
                customerId = custId,
                items = listOf(
                    InvoiceLineInput(
                        description = "طلب بقالة",
                        qtyScaled = FixedPoint.fromLong(1),
                        unitPriceScaled = FixedPoint.fromLong(10_000)
                    )
                )
            )
        )

        // 2. Receipt voucher 3,000
        val vId = db.voucherDao().insert(
            VoucherEntity(
                voucherNumber = 1,
                voucherType = VoucherType.RECEIPT,
                partyType = PartyType.CUSTOMER,
                partyId = custId,
                amountScaled = FixedPoint.fromLong(3_000),
                description = "سند قبض نقدي"
            )
        )
        accounting.postVoucher(db.voucherDao().getById(vId)!!)

        // 3. Another credit sale 2,000
        saveInvoice(
            SaveInvoiceRequest(
                clientRequestId = "acc-2",
                invoiceType = InvoiceType.FREE,
                transactionType = TransactionType.SALE,
                paymentType = PaymentType.CREDIT,
                customerId = custId,
                items = listOf(
                    InvoiceLineInput(
                        description = "طلب إضافي",
                        qtyScaled = FixedPoint.fromLong(1),
                        unitPriceScaled = FixedPoint.fromLong(2_000)
                    )
                )
            )
        )

        val balance = db.accountingDao().getCustomerBalance(custId)
        assertEquals(FixedPoint.fromLong(9_000), balance)
    }

    @Test
    fun inventoryTest_cartonPurchaseAndPieceSale_computesExactStockAndCost() = runTest {
        db.ensureSeedDefaults()
        val units = db.catalogDao().listUnits()
        val pieceId = units.first { it.name == "حبة" }.id
        val cartonId = units.first { it.name == "كرتون" }.id
        val prodId = db.catalogDao().insertProduct(ProductEntity(name = "عصير مانجو", baseUnitId = pieceId))

        // Purchase 2 cartons @ 2,500 (24 pieces per carton => 48 pieces total, 5,000 total)
        saveInvoice(
            SaveInvoiceRequest(
                clientRequestId = "inv-buy-1",
                invoiceType = InvoiceType.ITEM_BASED,
                transactionType = TransactionType.PURCHASE,
                paymentType = PaymentType.CASH,
                items = listOf(
                    InvoiceLineInput(
                        productId = prodId,
                        unitId = cartonId,
                        conversionFactorScaled = FixedPoint.fromLong(24),
                        description = "عصير مانجو",
                        qtyScaled = FixedPoint.fromLong(2),
                        unitPriceScaled = FixedPoint.fromLong(2_500)
                    )
                )
            )
        )

        var prod = db.catalogDao().getProductById(prodId)!!
        assertEquals(FixedPoint.fromLong(48), prod.stockQtyScaled)
        assertEquals("104.1667", FixedPoint.formatPlain(prod.avgCostScaled, 4))

        // Sell 5 pieces => 43 remaining
        saveInvoice(
            SaveInvoiceRequest(
                clientRequestId = "inv-sell-1",
                invoiceType = InvoiceType.ITEM_BASED,
                transactionType = TransactionType.SALE,
                paymentType = PaymentType.CASH,
                items = listOf(
                    InvoiceLineInput(
                        productId = prodId,
                        unitId = pieceId,
                        conversionFactorScaled = FixedPoint.fromLong(1),
                        description = "عصير مانجو",
                        qtyScaled = FixedPoint.fromLong(5),
                        unitPriceScaled = FixedPoint.fromLong(150)
                    )
                )
            )
        )

        prod = db.catalogDao().getProductById(prodId)!!
        assertEquals(FixedPoint.fromLong(43), prod.stockQtyScaled)
        assertEquals(2, db.inventoryDao().countAllMovements())
    }

    @Test
    fun freeInvoiceIsolationTest_neverTouchesProductsOrStockMovements() = runTest {
        db.ensureSeedDefaults()
        val suppId = db.supplierDao().insert(SupplierEntity(name = "مورد خدمات"))
        val custId = db.customerDao().insert(CustomerEntity(name = "عميل خدمات"))

        // Free Purchase Invoice
        saveInvoice(
            SaveInvoiceRequest(
                clientRequestId = "free-buy-1",
                invoiceType = InvoiceType.FREE,
                transactionType = TransactionType.PURCHASE,
                paymentType = PaymentType.CREDIT,
                supplierId = suppId,
                items = listOf(
                    InvoiceLineInput(
                        description = "صيانة بقالة",
                        qtyScaled = FixedPoint.fromLong(1),
                        unitPriceScaled = FixedPoint.fromLong(5_000)
                    ),
                    // Empty row should be ignored
                    InvoiceLineInput(description = "", qtyScaled = 0L, unitPriceScaled = 0L)
                )
            )
        )

        // Free Sales Invoice
        saveInvoice(
            SaveInvoiceRequest(
                clientRequestId = "free-sell-1",
                invoiceType = InvoiceType.FREE,
                transactionType = TransactionType.SALE,
                paymentType = PaymentType.CREDIT,
                customerId = custId,
                items = listOf(
                    InvoiceLineInput(
                        description = "توصيل خاص",
                        qtyScaled = FixedPoint.fromLong(2),
                        unitPriceScaled = FixedPoint.fromLong(1_500)
                    )
                )
            )
        )

        assertEquals(0, db.catalogDao().countProducts())
        assertEquals(0, db.inventoryDao().countAllMovements())
        assertEquals(FixedPoint.fromLong(5_000), db.accountingDao().getSupplierBalance(suppId))
        assertEquals(FixedPoint.fromLong(3_000), db.accountingDao().getCustomerBalance(custId))
    }

    @Test
    fun itemBasedInvoiceTest_preventsOversellingAndDuplicateSavesAndSupportsReversal() = runTest {
        db.ensureSeedDefaults()
        val pieceId = db.catalogDao().listUnits().first { it.name == "حبة" }.id
        val prodId = db.catalogDao().insertProduct(
            ProductEntity(name = "سكر 1 كجم", baseUnitId = pieceId, stockQtyScaled = FixedPoint.fromLong(3))
        )

        // Duplicate clientRequestId guard
        val id1 = saveInvoice(
            SaveInvoiceRequest(
                clientRequestId = "dup-req",
                invoiceType = InvoiceType.ITEM_BASED,
                transactionType = TransactionType.SALE,
                paymentType = PaymentType.CASH,
                items = listOf(
                    InvoiceLineInput(productId = prodId, unitId = pieceId, description = "سكر 1 كجم", qtyScaled = FixedPoint.fromLong(2), unitPriceScaled = FixedPoint.fromLong(800))
                )
            )
        )
        val id2 = saveInvoice(
            SaveInvoiceRequest(
                clientRequestId = "dup-req",
                invoiceType = InvoiceType.ITEM_BASED,
                transactionType = TransactionType.SALE,
                paymentType = PaymentType.CASH,
                items = listOf(
                    InvoiceLineInput(productId = prodId, unitId = pieceId, description = "سكر 1 كجم", qtyScaled = FixedPoint.fromLong(2), unitPriceScaled = FixedPoint.fromLong(800))
                )
            )
        )
        assertEquals(id1, id2)
        assertEquals(FixedPoint.fromLong(1), db.catalogDao().getProductById(prodId)!!.stockQtyScaled)

        // Attempt to sell 5 when only 1 left -> must throw InsufficientStockException
        var threw = false
        try {
            saveInvoice(
                SaveInvoiceRequest(
                    clientRequestId = "oversell-req",
                    invoiceType = InvoiceType.ITEM_BASED,
                    transactionType = TransactionType.SALE,
                    paymentType = PaymentType.CASH,
                    items = listOf(
                        InvoiceLineInput(productId = prodId, unitId = pieceId, description = "سكر 1 كجم", qtyScaled = FixedPoint.fromLong(5), unitPriceScaled = FixedPoint.fromLong(800))
                    )
                )
            )
        } catch (_: InsufficientStockException) {
            threw = true
        }
        assertTrue(threw)
        assertEquals(FixedPoint.fromLong(1), db.catalogDao().getProductById(prodId)!!.stockQtyScaled)

        // Deleting invoice reverses stock back to 3
        saveInvoice.deleteInvoice(id1)
        assertEquals(FixedPoint.fromLong(3), db.catalogDao().getProductById(prodId)!!.stockQtyScaled)
    }

    @Test
    fun printingAndSharingTest_raster58mm80mmAndYemenPhoneFormat() {
        val rasterizer = ArabicInvoiceRasterizer(Typeface.DEFAULT)
        val inv = InvoiceEntity(
            id = 1,
            clientRequestId = "r1",
            invoiceNumber = 101,
            invoiceType = InvoiceType.ITEM_BASED,
            transactionType = TransactionType.SALE,
            paymentType = PaymentType.CASH,
            subtotalScaled = FixedPoint.fromLong(2_000),
            discountScaled = 0L,
            totalScaled = FixedPoint.fromLong(2_000),
            paidScaled = FixedPoint.fromLong(2_000),
            remainingScaled = 0L
        )
        val items = listOf(
            InvoiceItemEntity(
                invoiceId = 1,
                description = "شاي كبوس",
                qtyScaled = FixedPoint.fromLong(2),
                unitPriceScaled = FixedPoint.fromLong(1_000),
                lineTotalScaled = FixedPoint.fromLong(2_000)
            )
        )

        val bmp58 = rasterizer.renderPaperInvoiceBitmap("بقالة العزي", "776425052", inv, items, "عميل نقدي", 384)
        assertEquals(384, bmp58.width)
        val esc58 = rasterizer.toEscPosRasterBytes(bmp58)
        assertEquals(0x1D.toByte(), esc58[0])
        assertEquals(0x76.toByte(), esc58[1])

        val bmp80 = rasterizer.renderPaperInvoiceBitmap("بقالة العزي", "776425052", inv, items, "عميل نقدي", 576)
        assertEquals(576, bmp80.width)

        val shareMgr = DocumentShareManager(context)
        assertEquals("+967776425052", shareMgr.formatYemenWhatsAppNumber("776425052"))
        assertEquals("+967776425052", shareMgr.formatYemenWhatsAppNumber("0776425052"))
    }

    @Test
    fun backupTest_encryptedCreateAndValidate() = runTest {
        val mgr = BackupRestoreManager(context)
        // Ensure SQLite file exists on disk for backup
        val diskDb = Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.DB_NAME)
            .allowMainThreadQueries()
            .build()
        diskDb.ensureSeedDefaults()
        val res = mgr.createBackupBytes(diskDb, "test.azzibak", "Secret123!")
        assertTrue(res.encrypted)
        val validation = mgr.validateBackupBytes(res.bytes, "Secret123!")
        assertTrue(validation.isSuccess)
        assertEquals(res.sha256, validation.getOrThrow())
        val wrongPwd = mgr.validateBackupBytes(res.bytes, "WrongPass")
        assertTrue(wrongPwd.isFailure)
        diskDb.close()
    }

    @Test
    fun derivedUnitPriceTest_totalAndQtyDerivesExactUnitPriceWithoutRoundingLoss() = runTest {
        db.ensureSeedDefaults()
        val invId = saveInvoice(
            SaveInvoiceRequest(
                clientRequestId = "derived-price-1",
                invoiceType = InvoiceType.FREE,
                transactionType = TransactionType.PURCHASE,
                paymentType = PaymentType.CASH,
                items = listOf(
                    InvoiceLineInput(
                        description = "كرتون عصير 24 حبة",
                        qtyScaled = FixedPoint.fromLong(24),
                        lineTotalScaled = FixedPoint.fromLong(2_500)
                    )
                )
            )
        )
        val inv = db.invoiceDao().getById(invId)!!
        val items = db.invoiceDao().getItems(invId)
        assertEquals(FixedPoint.fromLong(2_500), inv.totalScaled)
        assertEquals("104.1667", FixedPoint.formatPlain(items.first().unitPriceScaled, 4))
    }

    @Test(expected = ArithmeticException::class)
    fun fixedPoint_fromLongRejectsOverflow() {
        FixedPoint.fromLong(Long.MAX_VALUE)
    }

    @Test(expected = ArithmeticException::class)
    fun fixedPoint_multiplyRejectsOverflow() {
        FixedPoint.multiply(Long.MAX_VALUE, FixedPoint.fromLong(2))
    }

    @Test(expected = ArithmeticException::class)
    fun fixedPoint_fromStringRejectsOverflow() {
        FixedPoint.fromString("999999999999999999999999999999999")
    }

    @Test
    fun purchaseInvoiceDeletionRestoresPreviousWeightedAverageCost() = runTest {
        db.ensureSeedDefaults()
        val units = db.catalogDao().listUnits()
        val pieceId = units.first { it.name == "حبة" }.id
        val cartonId = units.first { it.name == "كرتون" }.id
        val productId = db.catalogDao().insertProduct(
            ProductEntity(
                name = "مخزون افتتاحي",
                baseUnitId = pieceId,
                stockQtyScaled = FixedPoint.fromLong(10),
                avgCostScaled = FixedPoint.fromLong(50)
            )
        )
        val invoiceId = saveInvoice(
            SaveInvoiceRequest(
                clientRequestId = "purchase-cost-reversal",
                invoiceType = InvoiceType.ITEM_BASED,
                transactionType = TransactionType.PURCHASE,
                paymentType = PaymentType.CASH,
                items = listOf(
                    InvoiceLineInput(
                        productId = productId,
                        unitId = cartonId,
                        conversionFactorScaled = FixedPoint.fromLong(24),
                        description = "مخزون افتتاحي",
                        qtyScaled = FixedPoint.fromLong(2),
                        lineTotalScaled = FixedPoint.fromLong(5_000)
                    )
                )
            )
        )

        saveInvoice.deleteInvoice(invoiceId)

        val product = db.catalogDao().getProductById(productId)!!
        assertEquals(FixedPoint.fromLong(10), product.stockQtyScaled)
        assertEquals(FixedPoint.fromLong(50), product.avgCostScaled)
    }

    @Test
    fun repeatedPurchaseInvoiceEditsReverseOnlyTheActiveMovement() = runTest {
        db.ensureSeedDefaults()
        val units = db.catalogDao().listUnits()
        val pieceId = units.first { it.name == "حبة" }.id
        val cartonId = units.first { it.name == "كرتون" }.id
        val productId = db.catalogDao().insertProduct(
            ProductEntity(
                name = "صنف قابل للتعديل",
                baseUnitId = pieceId,
                stockQtyScaled = FixedPoint.fromLong(10),
                avgCostScaled = FixedPoint.fromLong(50)
            )
        )
        val invoiceId = saveInvoice(
            SaveInvoiceRequest(
                clientRequestId = "purchase-edit-original",
                invoiceType = InvoiceType.ITEM_BASED,
                transactionType = TransactionType.PURCHASE,
                paymentType = PaymentType.CASH,
                items = listOf(
                    InvoiceLineInput(
                        productId = productId,
                        unitId = cartonId,
                        conversionFactorScaled = FixedPoint.fromLong(24),
                        description = "صنف قابل للتعديل",
                        qtyScaled = FixedPoint.fromLong(2),
                        lineTotalScaled = FixedPoint.fromLong(5_000)
                    )
                )
            )
        )

        saveInvoice(
            SaveInvoiceRequest(
                editInvoiceId = invoiceId,
                clientRequestId = "purchase-edit-second",
                invoiceType = InvoiceType.ITEM_BASED,
                transactionType = TransactionType.PURCHASE,
                paymentType = PaymentType.CASH,
                items = listOf(
                    InvoiceLineInput(
                        productId = productId,
                        unitId = cartonId,
                        conversionFactorScaled = FixedPoint.fromLong(24),
                        description = "صنف قابل للتعديل",
                        qtyScaled = FixedPoint.fromLong(1),
                        lineTotalScaled = FixedPoint.fromLong(2_500)
                    )
                )
            )
        )
        saveInvoice(
            SaveInvoiceRequest(
                editInvoiceId = invoiceId,
                clientRequestId = "purchase-edit-third",
                invoiceType = InvoiceType.ITEM_BASED,
                transactionType = TransactionType.PURCHASE,
                paymentType = PaymentType.CASH,
                items = listOf(
                    InvoiceLineInput(
                        productId = productId,
                        unitId = cartonId,
                        conversionFactorScaled = FixedPoint.fromLong(24),
                        description = "صنف قابل للتعديل",
                        qtyScaled = FixedPoint.fromLong(1),
                        lineTotalScaled = FixedPoint.fromLong(3_000)
                    )
                )
            )
        )

        val product = db.catalogDao().getProductById(productId)!!
        assertEquals(FixedPoint.fromLong(34), product.stockQtyScaled)
        assertEquals(FixedPoint.fromString("102.9412"), product.avgCostScaled)
    }

    @Test
    fun purchaseInvoiceCannotBeReversedAfterLaterStockMovement() = runTest {
        db.ensureSeedDefaults()
        val units = db.catalogDao().listUnits()
        val pieceId = units.first { it.name == "حبة" }.id
        val cartonId = units.first { it.name == "كرتون" }.id
        val productId = db.catalogDao().insertProduct(
            ProductEntity(name = "صنف له حركة لاحقة", baseUnitId = pieceId)
        )
        val purchaseId = saveInvoice(
            SaveInvoiceRequest(
                clientRequestId = "purchase-before-sale",
                invoiceType = InvoiceType.ITEM_BASED,
                transactionType = TransactionType.PURCHASE,
                paymentType = PaymentType.CASH,
                items = listOf(
                    InvoiceLineInput(
                        productId = productId,
                        unitId = cartonId,
                        conversionFactorScaled = FixedPoint.fromLong(24),
                        description = "صنف له حركة لاحقة",
                        qtyScaled = FixedPoint.fromLong(2),
                        lineTotalScaled = FixedPoint.fromLong(5_000)
                    )
                )
            )
        )
        saveInvoice(
            SaveInvoiceRequest(
                clientRequestId = "sale-after-purchase",
                invoiceType = InvoiceType.ITEM_BASED,
                transactionType = TransactionType.SALE,
                paymentType = PaymentType.CASH,
                items = listOf(
                    InvoiceLineInput(
                        productId = productId,
                        unitId = pieceId,
                        conversionFactorScaled = FixedPoint.fromLong(1),
                        description = "صنف له حركة لاحقة",
                        qtyScaled = FixedPoint.fromLong(5),
                        unitPriceScaled = FixedPoint.fromLong(150)
                    )
                )
            )
        )

        try {
            saveInvoice.deleteInvoice(purchaseId)
            fail("Expected InventoryHistoryConflictException")
        } catch (_: InventoryHistoryConflictException) {
            // The invoice remains active and the stock/cost are unchanged.
        }
        val product = db.catalogDao().getProductById(productId)!!
        assertEquals(FixedPoint.fromLong(43), product.stockQtyScaled)
        assertFalse(db.invoiceDao().getById(purchaseId)!!.isDeleted)
    }

}
