package com.example.backup

import android.content.Context
import com.example.data.db.AppDatabase
import com.example.data.db.entities.BackupHistoryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.*
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupRestoreManager(private val context: Context) {

    data class BackupResult(val fileName: String, val sha256: String, val encrypted: Boolean, val bytes: ByteArray)

    suspend fun createBackupBytes(db: AppDatabase, fileName: String, password: String? = null): BackupResult =
        withContext(Dispatchers.IO) {
            // 1. Flush WAL into main SQLite file before reading
            db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)").close()
            val dbFile = context.getDatabasePath(AppDatabase.DB_NAME)
            val dbBytes = dbFile.readBytes()
            val sha256 = sha256Hex(dbBytes)

            val rawZipBytes = ByteArrayOutputStream().apply {
                ZipOutputStream(this).use { zip ->
                    zip.putNextEntry(ZipEntry(AppDatabase.DB_NAME))
                    zip.write(dbBytes)
                    zip.closeEntry()

                    zip.putNextEntry(ZipEntry("manifest.txt"))
                    zip.write("schema=1\nsha256=$sha256\ntimestamp=${System.currentTimeMillis()}".toByteArray())
                    zip.closeEntry()
                }
            }.toByteArray()

            val encrypted = !password.isNullOrEmpty()
            val finalBytes = if (encrypted) encryptAesGcm(rawZipBytes, password!!) else rawZipBytes

            db.financeAndNotesDao().insertBackupRecord(
                BackupHistoryEntity(
                    fileName = fileName,
                    checksumSha256 = sha256,
                    schemaVersion = 1,
                    isEncrypted = encrypted
                )
            )
            BackupResult(fileName, sha256, encrypted, finalBytes)
        }

    suspend fun validateBackupBytes(rawBytes: ByteArray, password: String? = null): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val zipBytes = if (!password.isNullOrEmpty()) decryptAesGcm(rawBytes, password) else rawBytes
                val (dbBytes, expectedSha) = extractBackup(zipBytes)
                val actualSha = sha256Hex(dbBytes)
                if (expectedSha != null && actualSha != expectedSha) {
                    error("فشل التحقق من سلامة النسخة الاحتياطية")
                }
                actualSha
            }
        }

    suspend fun restoreBackupBytes(rawBytes: ByteArray, password: String? = null): Result<Unit> =
        withContext(Dispatchers.IO) {
            val safetySnapshot = File(context.cacheDir, "pre_restore_safety.bak")
            val dbFile = context.getDatabasePath(AppDatabase.DB_NAME)

            runCatching {
                val zipBytes = if (!password.isNullOrEmpty()) decryptAesGcm(rawBytes, password) else rawBytes
                val (newDbBytes, expectedSha) = extractBackup(zipBytes)
                if (expectedSha != null && sha256Hex(newDbBytes) != expectedSha) {
                    error("فشل التحقق من سلامة البيانات")
                }

                // 1. Create safety backup of current DB before replacing
                AppDatabase.resetInstance()
                if (dbFile.exists()) {
                    dbFile.copyTo(safetySnapshot, overwrite = true)
                }

                // 2. Replace DB and clear stale WAL/SHM files
                File(dbFile.path + "-wal").delete()
                File(dbFile.path + "-shm").delete()
                dbFile.parentFile?.mkdirs()
                dbFile.writeBytes(newDbBytes)

                // 3. Verify database opens cleanly
                val reopened = AppDatabase.getInstance(context)
                reopened.openHelper.writableDatabase.query("SELECT COUNT(*) FROM settings").close()
            }.onFailure {
                // 4. Automatic rollback on any failure
                AppDatabase.resetInstance()
                if (safetySnapshot.exists()) {
                    safetySnapshot.copyTo(dbFile, overwrite = true)
                }
                AppDatabase.getInstance(context)
            }
        }

    private fun extractBackup(zipBytes: ByteArray): Pair<ByteArray, String?> {
        var extractedDb: ByteArray? = null
        var expectedSha: String? = null
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                when (entry.name) {
                    AppDatabase.DB_NAME -> extractedDb = zip.readBytes()
                    "manifest.txt" -> {
                        val props = zip.readBytes().decodeToString().lines()
                            .filter { it.contains("=") }
                            .associate {
                                val parts = it.split("=", limit = 2)
                                parts[0] to parts[1]
                            }
                        expectedSha = props["sha256"]
                    }
                }
                entry = zip.nextEntry
            }
        }
        val dbBytes = extractedDb ?: error("ملف النسخة الاحتياطية غير صالح أو كلمة المرور خاطئة")
        return dbBytes to expectedSha
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun deriveKey(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, 65_536, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return SecretKeySpec(key, "AES")
    }

    private fun encryptAesGcm(plain: ByteArray, password: String): ByteArray {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(plain)
        return salt + iv + encrypted
    }

    private fun decryptAesGcm(payload: ByteArray, password: String): ByteArray {
        require(payload.size > 28) { "ملف مشفر غير صالح" }
        val salt = payload.copyOfRange(0, 16)
        val iv = payload.copyOfRange(16, 28)
        val ciphertext = payload.copyOfRange(28, payload.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }
}
