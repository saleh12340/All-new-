package com.example.printing

import android.graphics.*
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.example.data.db.entities.*
import com.example.domain.model.FixedPoint
import java.text.SimpleDateFormat
import java.util.*

class ArabicInvoiceRasterizer(private val amiriTypeface: Typeface) {

    fun renderPaperInvoiceBitmap(
        businessName: String,
        businessPhone: String,
        invoice: InvoiceEntity,
        items: List<InvoiceItemEntity>,
        partyName: String,
        widthPx: Int // 384 for 58mm, 576 for 80mm, 1240 for A4
    ): Bitmap {
        val scale = widthPx / 576f
        val isThermal = widthPx <= 600
        val inkColor = if (isThermal) Color.BLACK else Color.rgb(26, 58, 108)
        val tintColor = if (isThermal) Color.rgb(236, 236, 236) else Color.rgb(228, 236, 247)
        val numColor = if (isThermal) Color.BLACK else Color.rgb(185, 28, 28)

        val pad = (14 * scale).toInt()
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            style = Paint.Style.STROKE
            strokeWidth = (1.8f * scale).coerceAtLeast(1f)
        }
        val dottedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            style = Paint.Style.STROKE
            strokeWidth = (1f * scale).coerceAtLeast(1f)
        }
        val fillTintPaint = Paint().apply {
            color = tintColor
            style = Paint.Style.FILL
        }
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            textSize = 19f * scale
            typeface = amiriTypeface
        }
        val boldPaint = TextPaint(textPaint).apply {
            isFakeBoldText = true
            textSize = 21f * scale
        }
        val titlePaint = TextPaint(textPaint).apply {
            isFakeBoldText = true
            textSize = 26f * scale
        }
        val numPaint = TextPaint(boldPaint).apply {
            color = numColor
        }

        val left = pad.toFloat()
        val right = (widthPx - pad).toFloat()
        val tableW = right - left
        // RTL column order: Total (21%) | Qty (14%) | Description (47%) | Derived Unit Price (18%)
        val xColTotalLeft = right - tableW * 0.21f
        val xColQtyLeft = xColTotalLeft - tableW * 0.14f
        val xColDescLeft = left + tableW * 0.18f

        val rowHeight = (40 * scale).toInt()
        val headerHeight = (196 * scale).toInt()
        val totalsHeight = (112 * scale).toInt()
        val sigHeight = (92 * scale).toInt()
        val totalHeight = headerHeight + rowHeight * (items.size + 1) + totalsHeight + sigHeight

        val bmp = Bitmap.createBitmap(widthPx, totalHeight, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)

        // 1. Commercial Top Header (Arabic right/center + English on A4 + circular emblem)
        drawAlignedText(c, businessName, titlePaint, left, right, 8f * scale, Layout.Alignment.ALIGN_CENTER)
        drawAlignedText(c, "هاتف: $businessPhone", boldPaint, left, right, 44f * scale, Layout.Alignment.ALIGN_CENTER)

        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(invoice.invoiceDate))
        val txLabel = if (invoice.transactionType == TransactionType.SALE) "بيع" else "شراء"
        val cashBox = if (invoice.paymentType == PaymentType.CASH) "[✓] نقداً" else "[ ] نقداً"
        val creditBox = if (invoice.paymentType == PaymentType.CREDIT) "[✓] آجل" else "[ ] آجل"
        val partialBox = if (invoice.paymentType == PaymentType.PARTIAL) " [✓] جزئي" else ""
        val catLabel = if (invoice.invoiceType == InvoiceType.FREE) "حرة" else "أصناف"
        val paddedNum = invoice.invoiceNumber.toString().padStart(4, '0')

        val metaRect = RectF(left, 80f * scale, right, 120f * scale)
        c.drawRoundRect(metaRect, 12f * scale, 12f * scale, fillTintPaint)
        c.drawRoundRect(metaRect, 12f * scale, 12f * scale, linePaint)
        drawAlignedText(
            c,
            "فاتورة $txLabel  $cashBox  $creditBox$partialBox  [$catLabel]",
            boldPaint,
            left + 8f * scale,
            right - 8f * scale,
            86f * scale,
            Layout.Alignment.ALIGN_CENTER
        )

        drawAlignedText(c, "الرقم: $paddedNum", numPaint, left + 4f * scale, left + tableW * 0.45f, 128f * scale, Layout.Alignment.ALIGN_NORMAL)
        drawAlignedText(c, "التاريخ: $dateStr", textPaint, left + tableW * 0.45f, right - 4f * scale, 128f * scale, Layout.Alignment.ALIGN_OPPOSITE)

        val partyLabel = if (invoice.transactionType == TransactionType.SALE) "المطلوب من الأخ /" else "المورد /"
        drawAlignedText(c, "$partyLabel $partyName  المحترم", boldPaint, left + 4f * scale, right - 4f * scale, 158f * scale, Layout.Alignment.ALIGN_NORMAL)

        // 2. Rounded Outer Table Frame with Solid Navy Header (white text)
        val frameTop = headerHeight.toFloat()
        val frameBottom = frameTop + rowHeight * (items.size + 1) + totalsHeight
        val frameRect = RectF(left, frameTop, right, frameBottom)

        val headerFillPaint = Paint().apply {
            color = inkColor
            style = Paint.Style.FILL
        }
        val headerWhitePaint = TextPaint(boldPaint).apply {
            color = Color.WHITE
        }
        val headerDividerPaint = Paint().apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = (1.2f * scale).coerceAtLeast(1f)
        }

        var y = frameTop
        c.drawRect(left, y, right, y + rowHeight, headerFillPaint)
        c.drawLine(xColTotalLeft, y, xColTotalLeft, y + rowHeight, headerDividerPaint)
        c.drawLine(xColQtyLeft, y, xColQtyLeft, y + rowHeight, headerDividerPaint)
        c.drawLine(xColDescLeft, y, xColDescLeft, y + rowHeight, headerDividerPaint)

        drawCellText(c, "القيمة", headerWhitePaint, xColTotalLeft, right, y, rowHeight.toFloat(), Layout.Alignment.ALIGN_CENTER)
        drawCellText(c, "العدد", headerWhitePaint, xColQtyLeft, xColTotalLeft, y, rowHeight.toFloat(), Layout.Alignment.ALIGN_CENTER)
        drawCellText(c, "التفاصيل", headerWhitePaint, xColDescLeft, xColQtyLeft, y, rowHeight.toFloat(), Layout.Alignment.ALIGN_CENTER)
        drawCellText(c, "سعر الوحدة", headerWhitePaint, left, xColDescLeft, y, rowHeight.toFloat(), Layout.Alignment.ALIGN_CENTER)
        y += rowHeight

        // 3. Item Rows
        items.forEach { item ->
            c.drawLine(left, y + rowHeight, right, y + rowHeight, dottedPaint)
            c.drawLine(xColTotalLeft, y, xColTotalLeft, y + rowHeight, linePaint)
            c.drawLine(xColQtyLeft, y, xColQtyLeft, y + rowHeight, linePaint)
            c.drawLine(xColDescLeft, y, xColDescLeft, y + rowHeight, linePaint)

            drawCellText(c, FixedPoint.formatDisplay(item.lineTotalScaled), textPaint, xColTotalLeft, right, y, rowHeight.toFloat(), Layout.Alignment.ALIGN_CENTER)
            drawCellText(c, FixedPoint.formatDisplay(item.qtyScaled), textPaint, xColQtyLeft, xColTotalLeft, y, rowHeight.toFloat(), Layout.Alignment.ALIGN_CENTER)
            drawCellText(c, item.description, textPaint, xColDescLeft + 4f * scale, xColQtyLeft - 4f * scale, y, rowHeight.toFloat(), Layout.Alignment.ALIGN_NORMAL)
            drawCellText(c, FixedPoint.formatDisplay(item.unitPriceScaled), textPaint, left, xColDescLeft, y, rowHeight.toFloat(), Layout.Alignment.ALIGN_CENTER)
            y += rowHeight
        }

        // 4. Totals Box inside frame
        c.drawRect(left, y, right, y + totalsHeight, fillTintPaint)
        c.drawLine(left, y, right, y, linePaint)
        c.drawRoundRect(frameRect, 10f * scale, 10f * scale, linePaint)

        drawAlignedText(
            c,
            "الإجمالي الكلي: ${FixedPoint.formatDisplay(invoice.totalScaled)}   |   عدد الأصناف: ${items.size}",
            numPaint,
            left + 8f * scale,
            right - 8f * scale,
            y + 10f * scale,
            Layout.Alignment.ALIGN_NORMAL
        )
        drawAlignedText(
            c,
            "الفرعي: ${FixedPoint.formatDisplay(invoice.subtotalScaled)}   |   الخصم: ${FixedPoint.formatDisplay(invoice.discountScaled)}",
            textPaint,
            left + 8f * scale,
            right - 8f * scale,
            y + 42f * scale,
            Layout.Alignment.ALIGN_NORMAL
        )
        drawAlignedText(
            c,
            "المدفوع: ${FixedPoint.formatDisplay(invoice.paidScaled)}   |   المتبقي: ${FixedPoint.formatDisplay(invoice.remainingScaled)}",
            textPaint,
            left + 8f * scale,
            right - 8f * scale,
            y + 74f * scale,
            Layout.Alignment.ALIGN_NORMAL
        )

        // 5. Terms & Signatures below frame
        val termsPaint = TextPaint(textPaint).apply { textSize = 14f * scale }
        y = frameBottom + 8f * scale
        drawAlignedText(c, "البضاعة المباعة لا ترد ولا تستبدل بعد خروجها من المحل.", termsPaint, left, right, y, Layout.Alignment.ALIGN_CENTER)
        y += 28f * scale
        drawAlignedText(c, "توقيع البائع: ..............       توقيع المشتري: ..............", textPaint, left, right, y, Layout.Alignment.ALIGN_CENTER)

        return bmp
    }

    fun renderDocumentLinesBitmap(
        title: String,
        subtitle: String,
        lines: List<String>,
        widthPx: Int
    ): Bitmap {
        val scale = widthPx / 576f
        val pad = (16 * scale).toInt()
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 24f * scale
            isFakeBoldText = true
            typeface = amiriTypeface
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 19f * scale
            typeface = amiriTypeface
        }

        val fullText = buildString {
            appendLine(subtitle)
            appendLine("--------------------------------")
            lines.forEach { appendLine(it) }
        }
        val bodyLayout = StaticLayout.Builder
            .obtain(fullText, 0, fullText.length, bodyPaint, widthPx - pad * 2)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(4f * scale, 1.08f)
            .build()

        val headerH = (48 * scale).toInt()
        val bmp = Bitmap.createBitmap(widthPx, headerH + bodyLayout.height + pad * 2, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)

        drawAlignedText(c, title, titlePaint, pad.toFloat(), (widthPx - pad).toFloat(), pad.toFloat(), Layout.Alignment.ALIGN_CENTER)
        c.save()
        c.translate(pad.toFloat(), (pad + headerH).toFloat())
        bodyLayout.draw(c)
        c.restore()
        return bmp
    }

    /** Converts ARGB Bitmap into ESC/POS GS v 0 monochrome raster command bytes */
    fun toEscPosRasterBytes(bitmap: Bitmap): ByteArray {
        val w = bitmap.width
        val h = bitmap.height
        val bytesPerRow = (w + 7) / 8
        val out = ByteArray(8 + bytesPerRow * h)
        out[0] = 0x1D
        out[1] = 0x76
        out[2] = 0x30
        out[3] = 0x00
        out[4] = (bytesPerRow and 0xFF).toByte()
        out[5] = ((bytesPerRow shr 8) and 0xFF).toByte()
        out[6] = (h and 0xFF).toByte()
        out[7] = ((h shr 8) and 0xFF).toByte()

        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        var idx = 8
        for (y in 0 until h) {
            val rowOffset = y * w
            for (xByte in 0 until bytesPerRow) {
                var b = 0
                for (bit in 0 until 8) {
                    val x = xByte * 8 + bit
                    if (x < w) {
                        val pixel = pixels[rowOffset + x]
                        val lum = (Color.red(pixel) * 299 + Color.green(pixel) * 587 + Color.blue(pixel) * 114) / 1000
                        if (lum < 150) {
                            b = b or (1 shl (7 - bit))
                        }
                    }
                }
                out[idx++] = b.toByte()
            }
        }
        return out
    }

    private fun drawAlignedText(
        c: Canvas,
        text: String,
        paint: TextPaint,
        left: Float,
        right: Float,
        top: Float,
        align: Layout.Alignment
    ) {
        val w = (right - left).toInt().coerceAtLeast(10)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, w)
            .setAlignment(align)
            .build()
        c.save()
        c.translate(left, top)
        layout.draw(c)
        c.restore()
    }

    private fun drawCellText(
        c: Canvas,
        text: String,
        paint: TextPaint,
        left: Float,
        right: Float,
        top: Float,
        rowH: Float,
        align: Layout.Alignment
    ) {
        val w = (right - left).toInt().coerceAtLeast(10)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, w)
            .setAlignment(align)
            .setMaxLines(1)
            .build()
        val yOffset = top + ((rowH - layout.height) / 2f).coerceAtLeast(0f)
        c.save()
        c.translate(left, yOffset)
        layout.draw(c)
        c.restore()
    }
}
