package com.example.sharing

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

class DocumentShareManager(private val context: Context) {

    private fun ensureExportDir(): File =
        File(context.cacheDir, "exports").apply { mkdirs() }

    fun saveBitmapAsPng(bitmap: Bitmap, fileName: String): File {
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val file = File(ensureExportDir(), "$safeName.png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file
    }

    fun saveBitmapAsPdf(bitmap: Bitmap, fileName: String): File {
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val file = File(ensureExportDir(), "$safeName.pdf")
        val pdf = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(bitmap.width, bitmap.height, 1).create()
        val page = pdf.startPage(pageInfo)
        page.canvas.drawBitmap(bitmap, 0f, 0f, null)
        pdf.finishPage(page)
        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
        return file
    }

    fun shareFile(file: File, mimeType: String, title: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun openWhatsAppChat(rawPhone: String, message: String) {
        val formatted = formatYemenWhatsAppNumber(rawPhone).removePrefix("+")
        val url = "https://wa.me/$formatted?text=${Uri.encode(message)}"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /** Formats local Yemeni phone (e.g., 776425052 -> +967776425052) without altering stored DB number */
    fun formatYemenWhatsAppNumber(rawPhone: String): String {
        val digits = rawPhone.filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        return when {
            digits.startsWith("967") -> "+$digits"
            digits.startsWith("00967") -> "+${digits.drop(2)}"
            digits.startsWith("0") -> "+967${digits.drop(1)}"
            digits.length == 9 -> "+967$digits"
            else -> "+$digits"
        }
    }
}
