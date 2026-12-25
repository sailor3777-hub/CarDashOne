package carboncan.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import carboncan.core.Json
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference

class MainActivity : Activity() {
    private lateinit var web: WebView
    private val latest = AtomicReference<String?>()
    private var pendingAdapter: String? = null
    private val listener: (String) -> Unit = { j -> if (latest.getAndSet(j) == null) web.post { latest.getAndSet(null)?.let { web.evaluateJavascript("window.push&&push($it)", null) } } }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Hub.init(this); DebugBridge.start()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        web = WebView(this).apply {
            setBackgroundColor(getColor(R.color.carbon))
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            settings.allowFileAccess = false; settings.allowContentAccess = false; settings.blockNetworkLoads = true
            settings.textZoom = 100
            isHapticFeedbackEnabled = true; overScrollMode = View.OVER_SCROLL_NEVER
            webViewClient = Local(); addJavascriptInterface(Bridge(), "CCN")
        }
        if (boardOn) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        setContentView(web)
        load(getSharedPreferences("ui", MODE_PRIVATE).getString("skin", "amplifier")!!)
        Hub.remembered?.takeIf { Hub.allowed() }?.let { Thread { Hub.connect(it) }.start() }
    }
    /** Вкладка «Приборы»: телефон стоит в заряднике вертикально. Запоминаем, чтобы открыть её и в следующий раз. */
    private val boardOn get() = getSharedPreferences("ui", MODE_PRIVATE).getBoolean("board", false)
    private fun load(skin: String) = web.loadUrl("https://$HOST/$skin.html")

    override fun onResume() { super.onResume(); web.onResume(); Hub.listeners += listener; immersive() }
    override fun onPause() { Hub.listeners -= listener; web.onPause(); super.onPause() }
    override fun onDestroy() { if (isFinishing && Hub.demo) Hub.stop(); web.destroy(); super.onDestroy() }
    override fun onWindowFocusChanged(has: Boolean) { super.onWindowFocusChanged(has); if (has) immersive() }

    private fun immersive() {
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.apply { hide(WindowInsets.Type.systemBars()); systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
        else @Suppress("DEPRECATION") { window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE }
    }

    private fun toast(id: Int) = runOnUiThread { Toast.makeText(this, Lang.text(this, id), Toast.LENGTH_LONG).show() }
    private fun connect(addr: String) {
        if (!Hub.allowed()) {
            pendingAdapter = addr
            val p = mutableListOf(Manifest.permission.BLUETOOTH_CONNECT); if (Build.VERSION.SDK_INT >= 33) p += Manifest.permission.POST_NOTIFICATIONS
            runOnUiThread { requestPermissions(p.toTypedArray(), 1) }
        } else if (addr.isNotEmpty() && !Hub.connect(addr)) toast(R.string.no_bluetooth)
    }
    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, names, results)
        val i = names.indexOf(Manifest.permission.BLUETOOTH_CONNECT)
        if (i >= 0 && results.getOrNull(i) != PackageManager.PERMISSION_GRANTED) toast(R.string.need_permission)
        else { pendingAdapter?.takeIf { it.isNotEmpty() }?.let(::connect); web.evaluateJavascript("window.menuRefresh&&menuRefresh()", null) }
        pendingAdapter = null
    }

    /** Мост для скинов. Вызовы приходят не из главного потока. */
    @Suppress("unused")
    private inner class Bridge {
        @JavascriptInterface fun info(): String = Json.write(mapOf("car" to Hub.run.car.id, "since" to Hub.run.model.counters.since, "allowed" to Hub.allowed(), "board" to boardOn, "lang" to Lang.code(this@MainActivity)))
        @JavascriptInterface fun setCar(id: String): Boolean = Hub.setCar(id)
        @JavascriptInterface fun setTab(i: Int) = Hub.setTab(i)
        @JavascriptInterface fun board(on: Boolean) {
            getSharedPreferences("ui", MODE_PRIVATE).edit().putBoolean("board", on).apply()
            runOnUiThread { requestedOrientation = if (on) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }
        }
        /** Вырез камеры сверху, в точках CSS. */
        @JavascriptInterface fun top(): Int = if (Build.VERSION.SDK_INT < 28) 0 else ((web.rootWindowInsets?.displayCutout?.safeInsetTop ?: 0) / resources.displayMetrics.density).toInt()
        @JavascriptInterface fun devices(): String = Hub.devices()
        @JavascriptInterface fun ask() = connect("")
        @JavascriptInterface fun connect(addr: String) = this@MainActivity.connect(addr)
        @JavascriptInterface fun demo() { LinkService.stop(this@MainActivity); Hub.startDemo() }
        @JavascriptInterface fun disconnect() { Hub.record(false); Hub.stop(); LinkService.stop(this@MainActivity) }
        @JavascriptInterface fun wake() = Hub.wake()
        @JavascriptInterface fun record(on: Boolean) { if (!Hub.record(on)) toast(R.string.low_space) }
        @JavascriptInterface fun marker() = Hub.marker()
        @JavascriptInterface fun journal(): String = Hub.run.env.status.journal().joinToString("\n")
        @JavascriptInterface fun skin(name: String) {
            if (name !in setOf("amplifier", "horizon", "fighter")) return
            getSharedPreferences("ui", MODE_PRIVATE).edit().putString("skin", name).apply(); runOnUiThread { load(name) }
        }
        @JavascriptInterface fun lang(code: String) {
            if (code !in Lang.all) return
            Lang.set(this@MainActivity, code); LinkService.refresh(this@MainActivity); runOnUiThread { web.reload() }
        }
        @JavascriptInterface fun tap() { web.post { web.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY) } }
    }

    /** Страницы берутся только из приложения, всё остальное получает пустой ответ. */
    private inner class Local : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, r: WebResourceRequest): WebResourceResponse {
            val path = r.url.path.orEmpty().removePrefix("/")
            if (r.url.host == HOST && ".." !in path) try {
                val type = when (path.substringAfterLast('.')) { "html" -> "text/html"; "js" -> "text/javascript"; "ttf" -> "font/ttf"; else -> "application/octet-stream" }
                return WebResourceResponse(type, "utf-8", assets.open(path))
            } catch (_: IOException) {}
            return WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        }
        override fun shouldOverrideUrlLoading(view: WebView, r: WebResourceRequest) = r.url.host != HOST
    }
    private companion object { const val HOST = "carboncan.invalid" }
}
