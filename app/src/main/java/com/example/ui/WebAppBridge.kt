package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Typeface
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.core.content.res.ResourcesCompat
import androidx.room.withTransaction
import com.example.R
import com.example.backup.BackupRestoreManager
import com.example.data.db.AppDatabase
import com.example.data.db.dao.InvoiceSummary
import com.example.data.db.ensureSeedDefaults
import com.example.data.db.entities.*
import com.example.domain.engine.*
import com.example.domain.model.FixedPoint
import com.example.domain.usecase.*
import com.example.printing.ArabicInvoiceRasterizer
import com.example.printing.ThermalPrinterManager
import com.example.sharing.DocumentShareManager
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

class WebAppBridge(
    private val context: Context,
    private val webView: WebView,
    private val scope: CoroutineScope,
    private val onRequestBluetoothPermission: (onResult: (Boolean) -> Unit) -> Unit,
    private val onRequestBackupCreate: (password: String?) -> Unit,
    private val onRequestBackupRestore: (password: String?) -> Unit
) {
    private val db = AppDatabase.getInstance(context)
    private val accounting = AccountingEngine(db.accountingDao(), db.financeAndNotesDao())
    private val inventory = InventoryEngine(db.inventoryDao())
    private val saveInvoiceUseCase = SaveInvoiceUseCase(db, accounting, inventory)
    private val reportEngine = ReportEngine(db)
    private val printerManager = ThermalPrinterManager(context)
    private val shareManager = DocumentShareManager(context)
    val backupManager = BackupRestoreManager(context)

    private val rasterizer by lazy {
        val tf = ResourcesCompat.getFont(context, R.font.amiri) ?: Typeface.DEFAULT
        ArabicInvoiceRasterizer(tf)
    }

    @JavascriptInterface
    fun dispatch(reqId: String, action: String, paramsJson: String) {
        scope.launch(Dispatchers.IO) {
            try {
                db.ensureSeedDefaults()
                val params = if (paramsJson.isBlank()) JSONObject() else JSONObject(paramsJson)
                val result = handleAction(action, params)
                sendResponse(reqId, true, result.toString(), null)
            } catch (e: Exception) {
                sendResponse(reqId, false, null, e.message ?: "حدث خطأ أثناء التنفيذ")
            }
        }
    }

    private suspend fun sendResponse(reqId: String, ok: Boolean, payloadJson: String?, error: String?) {
        withContext(Dispatchers.Main) {
            val js = "window.__onAndroidResponse(${JSONObject.quote(reqId)}, $ok, ${
                if (payloadJson != null) JSONObject.quote(payloadJson) else "null"
            }, ${if (error != null) JSONObject.quote(error) else "null"});"
            webView.evaluateJavascript(js, null)
        }
    }

    private suspend fun handleAction(action: String, p: JSONObject): JSONObject {
        return when (action) {
            "getDashboard" -> {
                val sum = reportEngine.getDashboardSummary()
                val recentInv = db.invoiceDao().listSummaries(null, null, 0L, Long.MAX_VALUE, 10, 0)
                val recentTx = db.accountingDao().listRecentTransactions(10)
                JSONObject().apply {
                    put("summary", JSONObject().apply {
                        put("businessName", sum.businessName)
                        put("businessPhone", sum.businessPhone)
                        put("totalCustomerReceivables", scaledToDouble(sum.totalCustomerReceivablesScaled))
                        put("totalSupplierPayables", scaledToDouble(sum.totalSupplierPayablesScaled))
                        put("inventoryValue", scaledToDouble(sum.inventoryValueScaled))
                        put("dailySales", scaledToDouble(sum.dailySalesScaled))
                        put("dailyPurchases", scaledToDouble(sum.dailyPurchasesScaled))
                    })
                    put("recentInvoices", JSONArray().apply {
                        recentInv.forEach { put(invoiceSummaryToJson(it)) }
                    })
                    put("recentTx", JSONArray().apply {
                        recentTx.forEach {
                            put(JSONObject().apply {
                                put("partyName", it.partyName)
                                put("description", it.description)
                                put("debit", scaledToDouble(it.debitScaled))
                                put("credit", scaledToDouble(it.creditScaled))
                            })
                        }
                    })
                }
            }

            "listParties" -> {
                val type = PartyType.valueOf(p.getString("partyType"))
                val q = p.optString("query", "").trim()
                val list = if (type == PartyType.CUSTOMER) {
                    db.customerDao().listWithBalances(q)
                } else {
                    db.supplierDao().listWithBalances(q)
                }
                JSONObject().put("items", JSONArray().apply {
                    list.forEach {
                        put(JSONObject().apply {
                            put("id", it.id)
                            put("name", it.name)
                            put("phone", it.phone)
                            put("address", it.address)
                            put("openingBalance", scaledToDouble(it.openingBalanceScaled))
                            put("notes", it.notes)
                            put("balance", scaledToDouble(it.balanceScaled))
                        })
                    }
                })
            }

            "saveParty" -> {
                val type = PartyType.valueOf(p.getString("partyType"))
                val id = if (p.isNull("id")) 0L else p.optLong("id", 0L)
                val name = p.getString("name").trim()
                require(name.isNotEmpty()) { "يرجى إدخال الاسم" }
                val phone = p.optString("phone", "").trim()
                val addr = p.optString("address", "").trim()
                val openBal = FixedPoint.fromString(p.optString("openingBalance", "0"))
                val notes = p.optString("notes", "").trim()

                val savedId = if (type == PartyType.CUSTOMER) {
                    if (id > 0L) {
                        val old = db.customerDao().getById(id)!!
                        db.customerDao().update(old.copy(name = name, phone = phone, address = addr, openingBalanceScaled = openBal, notes = notes))
                        id
                    } else {
                        db.customerDao().insert(CustomerEntity(name = name, phone = phone, address = addr, openingBalanceScaled = openBal, notes = notes))
                    }
                } else {
                    if (id > 0L) {
                        val old = db.supplierDao().getById(id)!!
                        db.supplierDao().update(old.copy(name = name, phone = phone, address = addr, openingBalanceScaled = openBal, notes = notes))
                        id
                    } else {
                        db.supplierDao().insert(SupplierEntity(name = name, phone = phone, address = addr, openingBalanceScaled = openBal, notes = notes))
                    }
                }
                JSONObject().put("id", savedId)
            }

            "deleteParty" -> {
                val type = PartyType.valueOf(p.getString("partyType"))
                val id = p.getLong("id")
                val hasActivity = if (type == PartyType.CUSTOMER) {
                    db.customerDao().countInvoices(id) > 0 || db.customerDao().countTransactions(id) > 0
                } else {
                    db.supplierDao().countInvoices(id) > 0 || db.supplierDao().countTransactions(id) > 0
                }
                if (hasActivity) {
                    if (type == PartyType.CUSTOMER) db.customerDao().archiveById(id)
                    else db.supplierDao().archiveById(id)
                    JSONObject().put("deleted", false).put("archived", true)
                } else {
                    if (type == PartyType.CUSTOMER) db.customerDao().deleteById(id)
                    else db.supplierDao().deleteById(id)
                    JSONObject().put("deleted", true).put("archived", false)
                }
            }

            "getStatement" -> buildStatementJson(
                PartyType.valueOf(p.getString("partyType")),
                p.getLong("partyId"),
                p.optLong("fromMs", 0L),
                p.optLong("toMs", Long.MAX_VALUE)
            )

            "printOrShareStatement" -> {
                val type = PartyType.valueOf(p.getString("partyType"))
                val id = p.getLong("partyId")
                val stJson = buildStatementJson(type, id, p.optLong("fromMs", 0L), p.optLong("toMs", Long.MAX_VALUE))
                val partyName = stJson.getJSONObject("party").getString("name")
                val phone = stJson.getJSONObject("party").optString("phone", "")
                val mode = p.getString("mode")
                val lines = mutableListOf(
                    "الطرف: $partyName",
                    "الرصيد الافتتاحي: ${stJson.getDouble("openingBalance")}",
                    "الرصيد النهائي: ${stJson.getDouble("currentBalance")}",
                    "--------------------------------"
                )
                val rows = stJson.getJSONArray("rows")
                for (i in 0 until rows.length()) {
                    val r = rows.getJSONObject(i)
                    lines.add("${r.getString("description")} | مدين:${r.getDouble("debit")} دائن:${r.getDouble("credit")} | رصيد:${r.getDouble("runningBalance")}")
                }
                val widthPx = if (mode == "PRINT") getThermalWidthPx() else 800
                val bmp = rasterizer.renderDocumentLinesBitmap("بقالة العزي - كشف حساب", "هاتف: 776425052", lines, widthPx)
                executePrintOrShare(bmp, "statement_$id", mode, phone, "كشف حساب: $partyName | الرصيد: ${stJson.getDouble("currentBalance")}")
                JSONObject().put("ok", true)
            }

            "listProducts" -> {
                val q = p.optString("query", "").trim()
                val prods = db.catalogDao().listProducts(q)
                val units = db.catalogDao().listUnits()
                val cats = db.catalogDao().listCategories()
                JSONObject().apply {
                    put("products", JSONArray().apply {
                        for (pr in prods) {
                            val pUnits = db.catalogDao().getProductUnitsWithNames(pr.id)
                            put(JSONObject().apply {
                                put("id", pr.id)
                                put("name", pr.name)
                                put("barcode", pr.barcode ?: "")
                                put("categoryId", pr.categoryId ?: JSONObject.NULL)
                                put("baseUnitId", pr.baseUnitId)
                                put("baseUnitName", pr.baseUnitName)
                                put("stockQty", scaledToDouble(pr.stockQtyScaled))
                                put("avgCost", scaledToDouble(pr.avgCostScaled))
                                put("defaultSellPrice", scaledToDouble(pr.defaultSellPriceScaled))
                                put("minStockAlert", scaledToDouble(pr.minStockAlertScaled))
                                put("units", JSONArray().apply {
                                    pUnits.forEach { u ->
                                        put(JSONObject().apply {
                                            put("unitId", u.unitId)
                                            put("unitName", u.unitName)
                                            put("conversionFactor", scaledToDouble(u.conversionFactorScaled))
                                            put("sellPrice", scaledToDouble(u.sellPriceScaled))
                                        })
                                    }
                                })
                            })
                        }
                    })
                    put("units", JSONArray().apply {
                        units.forEach { put(JSONObject().put("id", it.id).put("name", it.name)) }
                    })
                    put("categories", JSONArray().apply {
                        cats.forEach { put(JSONObject().put("id", it.id).put("name", it.name)) }
                    })
                }
            }

            "saveProduct" -> {
                val id = if (p.isNull("id")) 0L else p.optLong("id", 0L)
                val name = p.getString("name").trim()
                require(name.isNotEmpty()) { "يرجى إدخال اسم الصنف" }
                val catId = if (p.isNull("categoryId")) null else p.optLong("categoryId")
                val baseUnitId = p.getLong("baseUnitId")
                val sellPrice = FixedPoint.fromString(p.optString("defaultSellPrice", "0"))
                val minAlert = FixedPoint.fromString(p.optString("minStockAlert", "0"))

                val savedId = db.withTransaction {
                    val pid = if (id > 0L) {
                        val old = db.catalogDao().getProductById(id)!!
                        db.catalogDao().updateProduct(
                            old.copy(
                                name = name,
                                categoryId = catId,
                                baseUnitId = baseUnitId,
                                defaultSellPriceScaled = sellPrice,
                                minStockAlertScaled = minAlert
                            )
                        )
                        id
                    } else {
                        db.catalogDao().insertProduct(
                            ProductEntity(
                                name = name,
                                categoryId = catId,
                                baseUnitId = baseUnitId,
                                defaultSellPriceScaled = sellPrice,
                                minStockAlertScaled = minAlert
                            )
                        )
                    }
                    val extras = p.optJSONArray("extraUnits")
                    if (extras != null) {
                        for (i in 0 until extras.length()) {
                            val eu = extras.getJSONObject(i)
                            val uId = eu.getLong("unitId")
                            val factor = FixedPoint.fromString(eu.getString("conversionFactor"))
                            val uSell = FixedPoint.fromString(eu.optString("sellPrice", "0"))
                            if (factor > 0L) {
                                db.catalogDao().upsertProductUnit(
                                    ProductUnitEntity(
                                        productId = pid,
                                        unitId = uId,
                                        conversionFactorScaled = factor,
                                        sellPriceScaled = uSell
                                    )
                                )
                            }
                        }
                    }
                    pid
                }
                JSONObject().put("id", savedId)
            }

            "adjustStock" -> {
                inventory.adjustStock(
                    productId = p.getLong("productId"),
                    warehouseId = 1L,
                    newQtyScaled = FixedPoint.fromString(p.getString("newQty")),
                    newAvgCostScaled = FixedPoint.fromString(p.optString("newAvgCost", "0")),
                    notes = p.optString("notes", "جرد يدوي")
                )
                JSONObject().put("ok", true)
            }

            "listStockMovements" -> {
                val pid = if (p.isNull("productId")) null else p.optLong("productId")
                val list = db.inventoryDao().listMovements(pid, p.optLong("fromMs", 0L), p.optLong("toMs", Long.MAX_VALUE))
                JSONObject().put("items", JSONArray().apply {
                    list.forEach { m ->
                        put(JSONObject().apply {
                            put("id", m.id)
                            put("productName", m.productName)
                            put("notes", m.notes)
                            put("qtyDelta", scaledToDouble(m.qtyDeltaScaled))
                            put("balanceAfter", scaledToDouble(m.balanceAfterScaled))
                            put("createdAt", m.createdAt)
                        })
                    }
                })
            }

            "listInvoices" -> {
                val invType = if (p.isNull("invoiceType")) null else InvoiceType.valueOf(p.getString("invoiceType"))
                val txType = if (p.isNull("transactionType")) null else TransactionType.valueOf(p.getString("transactionType"))
                val list = db.invoiceDao().listSummaries(invType, txType, p.optLong("fromMs", 0L), p.optLong("toMs", Long.MAX_VALUE))
                JSONObject().put("items", JSONArray().apply { list.forEach { put(invoiceSummaryToJson(it)) } })
            }

            "getInvoiceDetail" -> {
                val invId = p.getLong("invoiceId")
                val inv = db.invoiceDao().getById(invId) ?: error("الفاتورة غير موجودة")
                val items = db.invoiceDao().getItems(invId)
                val partyName = when {
                    inv.customerId != null -> db.customerDao().getById(inv.customerId)?.name ?: "عميل"
                    inv.supplierId != null -> db.supplierDao().getById(inv.supplierId)?.name ?: "مورد"
                    else -> "نقدي مباشر"
                }
                val bName = db.financeAndNotesDao().getSetting("business_name") ?: "بقالة العزي"
                val bPhone = db.financeAndNotesDao().getSetting("business_phone") ?: "776425052"
                JSONObject().apply {
                    put("businessName", bName)
                    put("businessPhone", bPhone)
                    put("partyName", partyName)
                    put("invoice", JSONObject().apply {
                        put("id", inv.id)
                        put("invoiceNumber", inv.invoiceNumber)
                        put("invoiceType", inv.invoiceType.name)
                        put("transactionType", inv.transactionType.name)
                        put("paymentType", inv.paymentType.name)
                        put("customerId", inv.customerId ?: JSONObject.NULL)
                        put("supplierId", inv.supplierId ?: JSONObject.NULL)
                        put("subtotal", scaledToDouble(inv.subtotalScaled))
                        put("discount", scaledToDouble(inv.discountScaled))
                        put("total", scaledToDouble(inv.totalScaled))
                        put("paid", scaledToDouble(inv.paidScaled))
                        put("remaining", scaledToDouble(inv.remainingScaled))
                        put("notes", inv.notes)
                        put("invoiceDate", inv.invoiceDate)
                    })
                    put("items", JSONArray().apply {
                        items.forEach { it ->
                            put(JSONObject().apply {
                                put("productId", it.productId ?: JSONObject.NULL)
                                put("unitId", it.unitId ?: JSONObject.NULL)
                                put("conversionFactor", scaledToDouble(it.conversionFactorScaled))
                                put("description", it.description)
                                put("qty", scaledToDouble(it.qtyScaled))
                                put("unitPrice", scaledToDouble(it.unitPriceScaled))
                                put("lineTotal", scaledToDouble(it.lineTotalScaled))
                            })
                        }
                    })
                }
            }

            "saveInvoice" -> {
                val arr = p.getJSONArray("items")
                val lines = (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    val ltStr = o.optString("lineTotal", "")
                    InvoiceLineInput(
                        productId = if (o.isNull("productId")) null else o.optLong("productId"),
                        unitId = if (o.isNull("unitId")) null else o.optLong("unitId"),
                        conversionFactorScaled = FixedPoint.fromString(o.optString("conversionFactor", "1")).coerceAtLeast(1L),
                        description = o.optString("description", ""),
                        qtyScaled = FixedPoint.fromString(o.optString("qty", "0")),
                        unitPriceScaled = FixedPoint.fromString(o.optString("unitPrice", "0")),
                        lineTotalScaled = if (ltStr.isNotBlank()) FixedPoint.fromString(ltStr) else null
                    )
                }
                val id = saveInvoiceUseCase(
                    SaveInvoiceRequest(
                        editInvoiceId = if (p.isNull("editInvoiceId")) null else p.optLong("editInvoiceId"),
                        clientRequestId = p.getString("clientRequestId"),
                        invoiceType = InvoiceType.valueOf(p.getString("invoiceType")),
                        transactionType = TransactionType.valueOf(p.getString("transactionType")),
                        paymentType = PaymentType.valueOf(p.getString("paymentType")),
                        customerId = if (p.isNull("customerId")) null else p.optLong("customerId"),
                        supplierId = if (p.isNull("supplierId")) null else p.optLong("supplierId"),
                        discountScaled = FixedPoint.fromString(p.optString("discount", "0")),
                        paidScaled = FixedPoint.fromString(p.optString("paid", "0")),
                        notes = p.optString("notes", ""),
                        items = lines
                    )
                )
                JSONObject().put("invoiceId", id)
            }

            "deleteInvoice" -> {
                saveInvoiceUseCase.deleteInvoice(p.getLong("invoiceId"))
                JSONObject().put("ok", true)
            }

            "exportOrPrintInvoice" -> {
                val invId = p.getLong("invoiceId")
                val format = p.optString("format", "80")
                val mode = p.getString("mode")
                val inv = db.invoiceDao().getById(invId) ?: error("الفاتورة غير موجودة")
                val items = db.invoiceDao().getItems(invId)
                val partyName = when {
                    inv.customerId != null -> db.customerDao().getById(inv.customerId)?.name ?: "عميل"
                    inv.supplierId != null -> db.supplierDao().getById(inv.supplierId)?.name ?: "مورد"
                    else -> "نقدي مباشر"
                }
                val bName = db.financeAndNotesDao().getSetting("business_name") ?: "بقالة العزي"
                val bPhone = db.financeAndNotesDao().getSetting("business_phone") ?: "776425052"
                val widthPx = when (format) {
                    "58" -> 384
                    "A4" -> 1240
                    else -> 576
                }
                val bmp = rasterizer.renderPaperInvoiceBitmap(bName, bPhone, inv, items, partyName, widthPx)
                executePrintOrShare(bmp, "invoice_${inv.invoiceNumber}", mode, "", "فاتورة #${inv.invoiceNumber}")
                JSONObject().put("ok", true)
            }

            "listVouchers" -> {
                val list = db.voucherDao().listVouchers(p.optLong("fromMs", 0L), p.optLong("toMs", Long.MAX_VALUE))
                JSONObject().put("items", JSONArray().apply {
                    list.forEach { v ->
                        put(JSONObject().apply {
                            put("id", v.id)
                            put("voucherNumber", v.voucherNumber)
                            put("voucherType", v.voucherType.name)
                            put("voucherTypeLabel", voucherTypeAr(v.voucherType))
                            put("partyName", v.partyName)
                            put("amount", scaledToDouble(v.amountScaled))
                            put("voucherDate", v.voucherDate)
                        })
                    }
                })
            }

            "saveVoucher" -> {
                val vType = VoucherType.valueOf(p.getString("voucherType"))
                val pType = PartyType.valueOf(p.getString("partyType"))
                val partyId = p.getLong("partyId")
                val amt = FixedPoint.fromString(p.getString("amount"))
                require(amt > 0L) { "مبلغ السند يجب أن يكون أكبر من صفر" }
                val id = db.withTransaction {
                    val num = db.voucherDao().nextNumber(vType)
                    val vId = db.voucherDao().insert(
                        VoucherEntity(
                            voucherNumber = num,
                            voucherType = vType,
                            partyType = pType,
                            partyId = partyId,
                            amountScaled = amt,
                            paymentMethod = p.optString("paymentMethod", "نقدي"),
                            description = p.optString("description", "")
                        )
                    )
                    accounting.postVoucher(db.voucherDao().getById(vId)!!)
                    vId
                }
                JSONObject().put("id", id)
            }

            "deleteVoucher" -> {
                val id = p.getLong("voucherId")
                db.withTransaction {
                    val v = db.voucherDao().getById(id) ?: return@withTransaction
                    accounting.reverseVoucherAccounting(v)
                    db.voucherDao().markDeleted(id)
                }
                JSONObject().put("ok", true)
            }

            "printOrShareVoucher" -> {
                val id = p.getLong("voucherId")
                val v = db.voucherDao().getById(id) ?: error("السند غير موجود")
                val pName = if (v.partyType == PartyType.CUSTOMER) db.customerDao().getById(v.partyId)?.name ?: "" else db.supplierDao().getById(v.partyId)?.name ?: ""
                val mode = p.getString("mode")
                val bmp = rasterizer.renderDocumentLinesBitmap(
                    "بقالة العزي - ${voucherTypeAr(v.voucherType)}",
                    "هاتف: 776425052 | رقم السند: ${v.voucherNumber}",
                    listOf("الحساب: $pName", "المبلغ: ${FixedPoint.formatDisplay(v.amountScaled)}", "طريقة الدفع: ${v.paymentMethod}", "البيان: ${v.description}"),
                    if (mode == "PRINT") getThermalWidthPx() else 700
                )
                executePrintOrShare(bmp, "voucher_${v.voucherNumber}", mode, "", "سند #${v.voucherNumber}")
                JSONObject().put("ok", true)
            }

            "listFinance" -> {
                val kind = p.getString("kind")
                val arr = JSONArray()
                if (kind == "EXPENSE") {
                    db.financeAndNotesDao().listExpenses(p.optLong("fromMs", 0L), p.optLong("toMs", Long.MAX_VALUE)).forEach {
                        arr.put(JSONObject().put("id", it.id).put("category", it.category).put("description", it.description).put("amount", scaledToDouble(it.amountScaled)))
                    }
                } else {
                    db.financeAndNotesDao().listIncome(p.optLong("fromMs", 0L), p.optLong("toMs", Long.MAX_VALUE)).forEach {
                        arr.put(JSONObject().put("id", it.id).put("category", it.category).put("description", it.description).put("amount", scaledToDouble(it.amountScaled)))
                    }
                }
                JSONObject().put("items", arr)
            }

            "saveFinance" -> {
                val kind = p.getString("kind")
                val amt = FixedPoint.fromString(p.getString("amount"))
                require(amt > 0L) { "المبلغ يجب أن يكون أكبر من صفر" }
                val id = if (kind == "EXPENSE") {
                    db.financeAndNotesDao().insertExpense(
                        ExpenseEntity(
                            category = p.getString("category"),
                            description = p.optString("description", ""),
                            amountScaled = amt,
                            paymentMethod = p.optString("paymentMethod", "نقدي"),
                            notes = p.optString("notes", "")
                        )
                    )
                } else {
                    db.financeAndNotesDao().insertIncome(
                        IncomeTransactionEntity(
                            category = p.getString("category"),
                            description = p.optString("description", ""),
                            amountScaled = amt,
                            paymentMethod = p.optString("paymentMethod", "نقدي"),
                            notes = p.optString("notes", "")
                        )
                    )
                }
                JSONObject().put("id", id)
            }

            "deleteFinance" -> {
                val id = p.getLong("id")
                if (p.getString("kind") == "EXPENSE") db.financeAndNotesDao().deleteExpense(id)
                else db.financeAndNotesDao().deleteIncome(id)
                JSONObject().put("ok", true)
            }

            "printOrShareExpense" -> {
                val id = p.getLong("id")
                val exp = db.financeAndNotesDao().listExpenses(0L, Long.MAX_VALUE).first { it.id == id }
                val mode = p.getString("mode")
                val bmp = rasterizer.renderDocumentLinesBitmap(
                    "بقالة العزي - سند مصروف",
                    "هاتف: 776425052",
                    listOf("الفئة: ${exp.category}", "المبلغ: ${FixedPoint.formatDisplay(exp.amountScaled)}", "البيان: ${exp.description}", "ملاحظات: ${exp.notes}"),
                    if (mode == "PRINT") getThermalWidthPx() else 700
                )
                executePrintOrShare(bmp, "expense_$id", mode, "", "مصروف: ${exp.category}")
                JSONObject().put("ok", true)
            }

            "getReport" -> {
                val rep = reportEngine.buildPeriodReport(p.optLong("fromMs", 0L), p.optLong("toMs", Long.MAX_VALUE))
                JSONObject().put("report", JSONObject().apply {
                    put("itemSalesTotal", scaledToDouble(rep.itemSalesTotalScaled))
                    put("freeSalesTotal", scaledToDouble(rep.freeSalesTotalScaled))
                    put("itemPurchasesTotal", scaledToDouble(rep.itemPurchasesTotalScaled))
                    put("freePurchasesTotal", scaledToDouble(rep.freePurchasesTotalScaled))
                    put("cashReceipts", scaledToDouble(rep.cashReceiptsScaled))
                    put("cashPayments", scaledToDouble(rep.cashPaymentsScaled))
                    put("totalExpenses", scaledToDouble(rep.totalExpensesScaled))
                    put("totalOtherIncome", scaledToDouble(rep.totalOtherIncomeScaled))
                    put("itemGrossProfit", scaledToDouble(rep.itemGrossProfitScaled))
                    put("hasValidProfitCost", rep.hasValidProfitCost)
                })
            }

            "printOrShareReport" -> {
                val rep = reportEngine.buildPeriodReport(p.optLong("fromMs", 0L), p.optLong("toMs", Long.MAX_VALUE))
                val mode = p.getString("mode")
                val bmp = rasterizer.renderDocumentLinesBitmap(
                    "بقالة العزي - التقرير المالي",
                    "هاتف: 776425052",
                    listOf(
                        "مبيعات الأصناف: ${FixedPoint.formatDisplay(rep.itemSalesTotalScaled)}",
                        "المبيعات الحرة: ${FixedPoint.formatDisplay(rep.freeSalesTotalScaled)}",
                        "مشتريات الأصناف: ${FixedPoint.formatDisplay(rep.itemPurchasesTotalScaled)}",
                        "المشتريات الحرة: ${FixedPoint.formatDisplay(rep.freePurchasesTotalScaled)}",
                        "سندات القبض: ${FixedPoint.formatDisplay(rep.cashReceiptsScaled)}",
                        "سندات الصرف: ${FixedPoint.formatDisplay(rep.cashPaymentsScaled)}",
                        "المصروفات: ${FixedPoint.formatDisplay(rep.totalExpensesScaled)}",
                        "مجمل ربح الأصناف: ${if (rep.hasValidProfitCost) FixedPoint.formatDisplay(rep.itemGrossProfitScaled) else "غير متاح"}"
                    ),
                    if (mode == "PRINT") getThermalWidthPx() else 750
                )
                executePrintOrShare(bmp, "report_${System.currentTimeMillis()}", mode, "", "التقرير المالي")
                JSONObject().put("ok", true)
            }

            "getNotesState" -> {
                val draft = db.financeAndNotesDao().getLatestDraft()
                val history = db.financeAndNotesDao().listNotesHistory()
                JSONObject().apply {
                    put("draft", draft?.let { JSONObject().put("id", it.id).put("title", it.title).put("content", it.content) } ?: JSONObject.NULL)
                    put("history", JSONArray().apply {
                        history.forEach { n ->
                            put(JSONObject().put("id", n.id).put("title", n.title).put("content", n.content).put("updatedAt", n.updatedAt))
                        }
                    })
                }
            }

            "saveNoteDraft" -> {
                val existing = db.financeAndNotesDao().getLatestDraft()
                val id = db.financeAndNotesDao().saveNote(
                    NoteEntity(
                        id = existing?.id ?: 0L,
                        title = p.optString("title", ""),
                        content = p.optString("content", ""),
                        isDraft = true,
                        createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis()
                    )
                )
                JSONObject().put("id", id)
            }

            "commitNote" -> {
                val existing = db.financeAndNotesDao().getLatestDraft()
                val id = db.financeAndNotesDao().saveNote(
                    NoteEntity(
                        title = p.optString("title", "ملاحظة"),
                        content = p.optString("content", ""),
                        isDraft = false
                    )
                )
                if (existing != null) db.financeAndNotesDao().deleteNote(existing.id)
                JSONObject().put("id", id)
            }

            "deleteNote" -> {
                db.financeAndNotesDao().deleteNote(p.getLong("id"))
                JSONObject().put("ok", true)
            }

            "printOrShareNote" -> {
                val note = db.financeAndNotesDao().getNoteById(p.getLong("id")) ?: error("الملاحظة غير موجودة")
                val mode = p.getString("mode")
                val bmp = rasterizer.renderDocumentLinesBitmap(
                    "بقالة العزي - ${note.title}",
                    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(note.updatedAt)),
                    note.content.lines(),
                    if (mode == "PRINT") getThermalWidthPx() else 700
                )
                executePrintOrShare(bmp, "note_${note.id}", mode, "", note.title)
                JSONObject().put("ok", true)
            }

            "getSettings" -> {
                val all = db.financeAndNotesDao().getAllSettings().associate { it.key to it.value }
                val printers = printerManager.getPairedPrinters()
                JSONObject().apply {
                    put("settings", JSONObject(all))
                    put("pairedPrinters", JSONArray().apply {
                        printers.forEach { put(JSONObject().put("name", it.name).put("address", it.address)) }
                    })
                }
            }

            "saveSettings" -> {
                val keys = listOf("business_name", "business_phone", "default_printer_mac", "default_printer_name", "printer_width", "print_density", "print_cut", "print_copies")
                keys.forEach { k ->
                    if (p.has(k)) db.financeAndNotesDao().putSetting(SettingEntity(k, p.optString(k, "")))
                }
                JSONObject().put("ok", true)
            }

            "testPrinter" -> {
                val mac = p.optString("macAddress", "").ifBlank {
                    db.financeAndNotesDao().getSetting("default_printer_mac") ?: ""
                }
                require(mac.isNotBlank()) { "يرجى اختيار طابعة أولاً" }
                ensureBluetoothPermissionAndPrint {
                    val res = printerManager.testConnection(mac)
                    if (res.isFailure) throw res.exceptionOrNull()!!
                }
                JSONObject().put("ok", true)
            }

            "listBackups" -> {
                val list = db.financeAndNotesDao().listBackups()
                JSONObject().put("items", JSONArray().apply {
                    list.forEach { b ->
                        put(JSONObject().put("fileName", b.fileName).put("isEncrypted", b.isEncrypted).put("createdAt", b.createdAt))
                    }
                })
            }

            "requestCreateBackup" -> {
                val pwd = p.optString("password", "").ifBlank { null }
                withContext(Dispatchers.Main) { onRequestBackupCreate(pwd) }
                JSONObject().put("ok", true)
            }

            "requestRestoreBackup" -> {
                val pwd = p.optString("password", "").ifBlank { null }
                withContext(Dispatchers.Main) { onRequestBackupRestore(pwd) }
                JSONObject().put("ok", true)
            }

            else -> error("إجراء غير معروف: $action")
        }
    }

    private suspend fun buildStatementJson(
        partyType: PartyType,
        partyId: Long,
        fromMs: Long,
        toMs: Long
    ): JSONObject {
        val (name, phone, openBal) = if (partyType == PartyType.CUSTOMER) {
            val c = db.customerDao().getById(partyId) ?: error("العميل غير موجود")
            Triple(c.name, c.phone, c.openingBalanceScaled)
        } else {
            val s = db.supplierDao().getById(partyId) ?: error("المورد غير موجود")
            Triple(s.name, s.phone, s.openingBalanceScaled)
        }
        val txs = db.accountingDao().getStatement(partyType, partyId, fromMs, toMs)
        var running = openBal
        val rowsArr = JSONArray()
        for (tx in txs) {
            running += if (partyType == PartyType.CUSTOMER) (tx.debitScaled - tx.creditScaled) else (tx.creditScaled - tx.debitScaled)
            rowsArr.put(JSONObject().apply {
                put("transactionDate", tx.transactionDate)
                put("description", tx.description)
                put("debit", scaledToDouble(tx.debitScaled))
                put("credit", scaledToDouble(tx.creditScaled))
                put("runningBalance", scaledToDouble(running))
            })
        }
        return JSONObject().apply {
            put("party", JSONObject().put("id", partyId).put("name", name).put("phone", phone))
            put("openingBalance", scaledToDouble(openBal))
            put("currentBalance", scaledToDouble(running))
            put("rows", rowsArr)
        }
    }

    private suspend fun getThermalWidthPx(): Int {
        val w = db.financeAndNotesDao().getSetting("printer_width") ?: "80"
        return if (w == "58") 384 else 576
    }

    private suspend fun executePrintOrShare(
        bitmap: Bitmap,
        fileName: String,
        mode: String,
        rawPhone: String,
        shareText: String
    ) {
        when (mode) {
            "PRINT" -> {
                val mac = db.financeAndNotesDao().getSetting("default_printer_mac")
                require(!mac.isNullOrBlank()) { "يرجى تحديد الطابعة الافتراضية من الإعدادات" }
                val copies = (db.financeAndNotesDao().getSetting("print_copies")?.toIntOrNull() ?: 1)
                val density = (db.financeAndNotesDao().getSetting("print_density")?.toIntOrNull() ?: 2)
                val cut = (db.financeAndNotesDao().getSetting("print_cut") ?: "true") == "true"
                val raster = rasterizer.toEscPosRasterBytes(bitmap)
                ensureBluetoothPermissionAndPrint {
                    val res = printerManager.printRaster(mac, raster, copies, density, cut)
                    if (res.isFailure) throw res.exceptionOrNull()!!
                }
            }
            "PNG" -> {
                val file = shareManager.saveBitmapAsPng(bitmap, fileName)
                withContext(Dispatchers.Main) { shareManager.shareFile(file, "image/png", shareText) }
            }
            "PDF" -> {
                val file = shareManager.saveBitmapAsPdf(bitmap, fileName)
                withContext(Dispatchers.Main) { shareManager.shareFile(file, "application/pdf", shareText) }
            }
            "WHATSAPP" -> {
                if (rawPhone.isNotBlank()) {
                    val file = shareManager.saveBitmapAsPdf(bitmap, fileName)
                    withContext(Dispatchers.Main) {
                        shareManager.shareFile(file, "application/pdf", shareText)
                    }
                } else {
                    val file = shareManager.saveBitmapAsPdf(bitmap, fileName)
                    withContext(Dispatchers.Main) { shareManager.shareFile(file, "application/pdf", shareText) }
                }
            }
        }
    }

    private suspend fun ensureBluetoothPermissionAndPrint(block: suspend () -> Unit) {
        if (!printerManager.hasBluetoothConnectPermission()) {
            val granted = CompletableDeferred<Boolean>()
            withContext(Dispatchers.Main) {
                onRequestBluetoothPermission { ok -> granted.complete(ok) }
            }
            if (!granted.await()) error("تم رفض صلاحية البلوتوث المطلوبة للطباعة")
        }
        block()
    }

    private fun invoiceSummaryToJson(inv: InvoiceSummary) = JSONObject().apply {
        put("id", inv.id)
        put("invoiceNumber", inv.invoiceNumber)
        put("invoiceType", inv.invoiceType.name)
        put("transactionType", inv.transactionType.name)
        put("paymentType", inv.paymentType.name)
        put("partyName", inv.partyName ?: "نقدي")
        put("total", scaledToDouble(inv.totalScaled))
        put("paid", scaledToDouble(inv.paidScaled))
        put("remaining", scaledToDouble(inv.remainingScaled))
        put("invoiceDate", inv.invoiceDate)
    }

    private fun voucherTypeAr(t: VoucherType) = when (t) {
        VoucherType.RECEIPT -> "سند قبض"
        VoucherType.PAYMENT -> "سند صرف"
        VoucherType.DELIVERY -> "سند تسليم"
        VoucherType.DEDUCTION -> "سند خصم"
        VoucherType.ADJUSTMENT -> "سند تسوية"
    }

    private fun scaledToDouble(scaled: Long): Double = scaled.toDouble() / FixedPoint.SCALE.toDouble()
}
