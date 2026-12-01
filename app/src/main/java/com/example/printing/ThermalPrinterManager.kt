package com.example.printing

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

data class PrinterDeviceInfo(val name: String, val address: String)

class ThermalPrinterManager(private val context: Context) {
    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private val btAdapter: BluetoothAdapter? by lazy {
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    }

    fun hasBluetoothConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    fun getPairedPrinters(): List<PrinterDeviceInfo> {
        if (!hasBluetoothConnectPermission()) return emptyList()
        val bonded = btAdapter?.bondedDevices ?: return emptyList()
        return bonded.map { PrinterDeviceInfo(it.name ?: "طابعة بلوتوث", it.address) }
            .sortedBy { it.name }
    }

    @SuppressLint("MissingPermission")
    suspend fun testConnection(macAddress: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!hasBluetoothConnectPermission()) error("يرجى منح صلاحية البلوتوث أولاً")
            val adapter = btAdapter ?: error("البلوتوث غير مدعوم في هذا الجهاز")
            if (!adapter.isEnabled) error("يرجى تشغيل البلوتوث أولاً")
            val device: BluetoothDevice = adapter.getRemoteDevice(macAddress)
            adapter.cancelDiscovery()
            device.createRfcommSocketToServiceRecord(sppUuid).use { socket ->
                socket.connect()
                socket.outputStream.write(byteArrayOf(0x1B, 0x40))
                socket.outputStream.flush()
            }
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun printRaster(
        macAddress: String,
        rasterBytes: ByteArray,
        copies: Int = 1,
        density: Int = 2,
        cutPaper: Boolean = true
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!hasBluetoothConnectPermission()) error("يرجى منح صلاحية البلوتوث أولاً")
            val adapter = btAdapter ?: error("البلوتوث غير مدعوم في هذا الجهاز")
            if (!adapter.isEnabled) error("يرجى تشغيل البلوتوث أولاً")
            val device: BluetoothDevice = adapter.getRemoteDevice(macAddress)
            adapter.cancelDiscovery()

            // Try primary connection with one automatic reconnect retry
            var lastError: Exception? = null
            for (attempt in 1..2) {
                try {
                    device.createRfcommSocketToServiceRecord(sppUuid).use { socket ->
                        socket.connect()
                        EscPosJavaHelper.printRasterWithOptions(
                            socket.outputStream,
                            rasterBytes,
                            copies,
                            density,
                            cutPaper
                        )
                    }
                    return@runCatching
                } catch (e: Exception) {
                    lastError = e
                }
            }
            throw (lastError ?: IllegalStateException("تعذر الاتصال بالطابعة"))
        }
    }
}
