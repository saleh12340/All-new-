package com.example

import android.Manifest
import android.annotation.SuppressLint
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.webkit.WebViewAssetLoader
import com.example.backup.BackupRestoreManager
import com.example.data.db.AppDatabase
import com.example.ui.WebAppBridge
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {

    private var webViewRef: WebView? = null
    private var pendingBtCallback: ((Boolean) -> Unit)? = null
    private var pendingBackupPassword: String? = null

    private inner class AppExitBridge {
        @JavascriptInterface
        fun exit() { runOnUiThread { finish() } }
    }

    private val bluetoothPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            val granted = results.values.all { it }
            pendingBtCallback?.invoke(granted)
            pendingBtCallback = null
        }

    private val createBackupLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            if (uri == null) return@registerForActivityResult
            val pwd = pendingBackupPassword
            pendingBackupPassword = null
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val db = AppDatabase.getInstance(applicationContext)
                    val mgr = BackupRestoreManager(applicationContext)
                    val result = mgr.createBackupBytes(db, uri.lastPathSegment ?: "backup.azzibak", pwd)
                    contentResolver.openOutputStream(uri)?.use { it.write(result.bytes) }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(this@MainActivity, "تم حفظ النسخة الاحتياطية بنجاح", Toast.LENGTH_SHORT).show()
                        webViewRef?.evaluateJavascript("window.AppRouter && AppRouter.refresh();", null)
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(this@MainActivity, "فشل النسخ الاحتياطي: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

    private val restoreBackupLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            val pwd = pendingBackupPassword
            pendingBackupPassword = null
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("تعذر قراءة الملف المحدد")
                    val mgr = BackupRestoreManager(applicationContext)
                    val res = mgr.restoreBackupBytes(bytes, pwd)
                    withContext(Dispatchers.Main) {
                        if (res.isSuccess) {
                            Toast.makeText(this@MainActivity, "تمت استعادة البيانات بنجاح", Toast.LENGTH_SHORT).show()
                            webViewRef?.reload()
                        } else {
                            Toast.makeText(
                                this@MainActivity,
                                "فشلت الاستعادة وتم التراجع للنسخة الآمنة: ${res.exceptionOrNull()?.message}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(this@MainActivity, "خطأ: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            MyApplicationTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    var canNavigateBack by remember { mutableStateOf(false) }

                    BackHandler(enabled = true) {
                        val wv = webViewRef
                        if (wv == null) finish()
                        else wv.evaluateJavascript(
                            "(function(){return window.handleAppBack ? window.handleAppBack() : false;})()"
                        ) { handled -> if (handled != "true") finish() }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.safeDrawing)
                    ) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                val assetLoader = WebViewAssetLoader.Builder()
                                    .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(ctx))
                                    .build()

                                WebView(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    settings.apply {
                                        javaScriptEnabled = true
                                        domStorageEnabled = true
                                        allowFileAccess = false
                                        allowContentAccess = false
                                        builtInZoomControls = false
                                        displayZoomControls = false
                                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    }

                                    webViewClient = object : WebViewClient() {
                                        override fun shouldInterceptRequest(
                                            view: WebView,
                                            request: WebResourceRequest
                                        ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)

                                        override fun onPageFinished(view: WebView, url: String?) {
                                            canNavigateBack = view.canGoBack()
                                        }

                                        override fun onRenderProcessGone(
                                            view: WebView,
                                            detail: RenderProcessGoneDetail
                                        ): Boolean {
                                            view.reload()
                                            return true
                                        }
                                    }

                                    val bridge = WebAppBridge(
                                        context = ctx,
                                        webView = this,
                                        scope = lifecycleScope,
                                        onRequestBluetoothPermission = { cb ->
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                                pendingBtCallback = cb
                                                bluetoothPermissionLauncher.launch(
                                                    arrayOf(
                                                        Manifest.permission.BLUETOOTH_CONNECT,
                                                        Manifest.permission.BLUETOOTH_SCAN
                                                    )
                                                )
                                            } else {
                                                cb(true)
                                            }
                                        },
                                        onRequestBackupCreate = { pwd ->
                                            pendingBackupPassword = pwd
                                            val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                            createBackupLauncher.launch("alazzi_backup_$ts.azzibak")
                                        },
                                        onRequestBackupRestore = { pwd ->
                                            pendingBackupPassword = pwd
                                            restoreBackupLauncher.launch(arrayOf("*/*"))
                                        }
                                    )

                                    addJavascriptInterface(bridge, "AndroidBridge")
                                    addJavascriptInterface(AppExitBridge(), "AndroidAppExit")
                                    webViewRef = this
                                    loadUrl("https://appassets.androidplatform.net/assets/www/index.html")
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        webViewRef?.destroy()
        webViewRef = null
        super.onDestroy()
    }
}
