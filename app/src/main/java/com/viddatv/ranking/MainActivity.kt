package com.viddatv.ranking

import android.annotation.SuppressLint
import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.WebViewAssetLoader
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.io.File
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var lastBackPressMs: Long = 0L

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this).apply {
            setBackgroundColor(0xFF07090F.toInt())
            isFocusable = true
            isFocusableInTouchMode = true
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.allowFileAccess = true
            // 页面按 1920x1080 设计画布布局，必须开宽视口 + 概览模式整页缩放到屏幕，
            // 否则 dpr=2 的电视上只能看到布局的左半部分
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.mediaPlaybackRequiresUserGesture = false
            // 本地预热的海报通过 https://appassets.androidplatform.net/covers/xx 提供，
            // 页面用 https 加载，不受 file:// 跨域限制
            val assetLoader = WebViewAssetLoader.Builder()
                .addPathHandler(
                    "/covers/",
                    WebViewAssetLoader.InternalStoragePathHandler(this@MainActivity, File(filesDir, "covers"))
                )
                .build()
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)
            }
            webChromeClient = WebChromeClient()
            addJavascriptInterface(TVBridge(), "ViddaTVBridge")
        }
        setContentView(webView)
        webView.loadUrl("file:///android_asset/index.html")
        webView.requestFocus()

        schedulePeriodicSync()
        syncNowIfStale()
    }

    /** 首次安装、缓存超 6 小时、或本地海报还没预热时立即拉一次 */
    private fun syncNowIfStale() {
        val cacheFile = File(filesDir, RankingSyncWorker.CACHE_FILE_NAME)
        val fresh = cacheFile.exists() && (System.currentTimeMillis() - cacheFile.lastModified()) < 2 * 3600_000L
        val coversReady = File(filesDir, "covers").listFiles()?.isNotEmpty() == true
        if (fresh && coversReady) return
        val request = OneTimeWorkRequestBuilder<RankingSyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(this)
            .enqueueUniqueWork("${RankingSyncWorker.WORK_NAME}_now", ExistingWorkPolicy.REPLACE, request)
    }

    private fun schedulePeriodicSync() {
        val prefs = getSharedPreferences(RankingSyncWorker.PREFS_NAME, Context.MODE_PRIVATE)
        val rawInterval = prefs.getLong(RankingSyncWorker.KEY_INTERVAL_SEC, 7200L)
        // 老版本默认 6 小时，视同未自定义，统一迁到 2 小时
        val intervalSec = if (rawInterval == 21600L) 7200L else rawInterval
        if (intervalSec <= 0L) {
            WorkManager.getInstance(this).cancelUniqueWork(RankingSyncWorker.WORK_NAME)
            return
        }
        val minutes = maxOf(15L, intervalSec / 60L)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<RankingSyncWorker>(minutes, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            RankingSyncWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val tvKey = when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> "ArrowUp"
                KeyEvent.KEYCODE_DPAD_DOWN -> "ArrowDown"
                KeyEvent.KEYCODE_DPAD_LEFT -> "ArrowLeft"
                KeyEvent.KEYCODE_DPAD_RIGHT -> "ArrowRight"
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> "Enter"
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> "Menu"
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> "PageUp"
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> "PageDown"
                KeyEvent.KEYCODE_BACK -> "Back"
                else -> null
            }

            if (tvKey == "Back") {
                webView.evaluateJavascript("window.onViddaRemoteKey && window.onViddaRemoteKey('Back')") { result ->
                    if (result?.contains("at_root") == true) {
                        val now = System.currentTimeMillis()
                        if (now - lastBackPressMs < 2000L) {
                            finish()
                        } else {
                            lastBackPressMs = now
                            Toast.makeText(this, "再按一次返回键退出全网影视热榜", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                return true
            }

            if (tvKey != null) {
                webView.evaluateJavascript("window.onViddaRemoteKey && window.onViddaRemoteKey('$tvKey')", null)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    inner class TVBridge {
        @JavascriptInterface
        fun getCachedRanking(): String {
            val file = File(filesDir, RankingSyncWorker.CACHE_FILE_NAME)
            return if (file.exists()) file.readText(Charsets.UTF_8) else ""
        }

        /** 海报本地缓存清单：{"原始海报地址":"covers/xxx.webp", ...}，前端据此换成秒开的本地图 */
        @JavascriptInterface
        fun getCoverManifest(): String {
            val file = File(filesDir, RankingSyncWorker.COVER_MANIFEST)
            return if (file.exists()) file.readText(Charsets.UTF_8) else ""
        }

        @JavascriptInterface
        fun saveSyncConfig(feedUrl: String, intervalSec: Long) {
            val prefs = getSharedPreferences(RankingSyncWorker.PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .putString(RankingSyncWorker.KEY_FEED_URL, feedUrl)
                .putLong(RankingSyncWorker.KEY_INTERVAL_SEC, intervalSec)
                .apply()
            schedulePeriodicSync()
        }

        @JavascriptInterface
        fun openInVodApp(title: String) {
            val pkg = "com.fongmi.android.tv"
            val installed = try { packageManager.getLaunchIntentForPackage(pkg) != null } catch (e: Exception) { false }
            if (!installed) {
                runOnUiThread { Toast.makeText(this@MainActivity, "未检测到影视仓，无法跳转", Toast.LENGTH_LONG).show() }
                return
            }
            val intent = Intent().apply {
                component = ComponentName(pkg, "$pkg.ui.activity.HomeActivity")
                action = Intent.ACTION_SEARCH
                putExtra(SearchManager.QUERY, title)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                runOnUiThread { startActivity(intent) }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this@MainActivity, "跳转影视仓失败", Toast.LENGTH_LONG).show() }
            }
        }
    }
}
