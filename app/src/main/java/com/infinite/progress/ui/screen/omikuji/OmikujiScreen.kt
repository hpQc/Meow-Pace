package com.infinite.progress.ui.screen.omikuji

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.ui.icons.AppIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/**
 * 每日抽签（WebView 版）：把 assets/omikuji 下的 HTML/CSS/JS **全部内联**成单页后用
 * loadDataWithBaseURL(https 基址) 加载。全屏铺满，抽签按钮放回网页原有的底部位置；
 * 主题注入（含暗色文字修正）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OmikujiScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val web = remember { mutableStateOf<WebView?>(null) }
    var html by remember { mutableStateOf<String?>(null) }
    // 摇一摇总开关来自 App 设置；原生传感器检测（WebView 的 DeviceMotion 基本不可用）
    val settings by ServiceLocator.settingsRepository.settings
        .collectAsStateWithLifecycle(initialValue = null)
    val shakeEnabled = settings?.shakeToDraw == true
    val shakeEnabledState = rememberUpdatedState(shakeEnabled)

    LaunchedEffect(Unit) {
        val built = withContext(Dispatchers.IO) { runCatching { buildOmikujiHtml(ctx) }.getOrNull() }
        // 先让二级页「滑入」动画播完（约 240ms）再创建 WebView：WebView 冷启动会卡主线程几百毫秒，
        // 一进页面就建会把转场吞掉（看着像瞬间打开、没有动画）。等待期间显示加载圈。
        delay(280)
        html = built
    }

    DisposableEffect(Unit) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var last = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                if (!shakeEnabledState.value) return
                val g = sqrt(
                    e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2],
                ) / SensorManager.GRAVITY_EARTH
                val now = SystemClock.elapsedRealtime()
                if (g > 2.4f && now - last > 900) {
                    last = now
                    web.value?.evaluateJavascript(
                        "window.__omikujiShake && window.__omikujiShake()", null,
                    )
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (acc != null) sm.registerListener(listener, acc, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(listener) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("每日抽签") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(AppIcons.ArrowBack, contentDescription = "返回") }
                },
            )
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            val page = html
            if (page == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                OmikujiWebView(page = page, dark = dark, onReady = { web.value = it })
            }
        }
    }
    LaunchedEffect(dark) {
        web.value?.evaluateJavascript(themeJs(dark), null)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun OmikujiWebView(page: String, dark: Boolean, onReady: (WebView) -> Unit) {
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                // 用不透明底色：MIUI 上透明背景的 WebView 硬件层有概率不合成，导致整页黑屏
                setBackgroundColor(if (dark) 0xFF141018.toInt() else 0xFFF6EFE0.toInt())
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.allowFileAccess = true
                addJavascriptInterface(OmikujiBridge(ctx), "NativeBridge")
                WebView.setWebContentsDebuggingEnabled(true)
                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                        Log.d("OmikujiWV", "console ${m.messageLevel()} ${m.message()} @${m.lineNumber()}")
                        return true
                    }
                }
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) {
                        Log.d("OmikujiWV", "pageFinished $url")
                        view.evaluateJavascript(themeJs(dark), null)
                        // 关掉网页自带 DeviceMotion，改由原生传感器驱动
                        view.evaluateJavascript("window.__omikujiSetNativeShake && window.__omikujiSetNativeShake(true)", null)
                        view.evaluateJavascript(
                            "(function(){var b=document.body;var r=b?b.getBoundingClientRect():null;return JSON.stringify({iw:innerWidth,ih:innerHeight,dpr:devicePixelRatio,bw:r?r.width:0,bh:r?r.height:0,text:(b?b.innerText:'').slice(0,40)})})()",
                        ) { s -> Log.d("OmikujiWV", "metrics=$s") }
                    }

                    override fun onReceivedError(
                        view: WebView,
                        request: android.webkit.WebResourceRequest,
                        error: android.webkit.WebResourceError,
                    ) {
                        Log.e("OmikujiWV", "pageError ${request.url} ${error.errorCode} ${error.description}")
                    }
                }
                loadDataWithBaseURL("https://omikuji.local/", page, "text/html", "utf-8", null)
            }.also(onReady)
        },
        modifier = Modifier.fillMaxSize(),
        onRelease = { wv ->
            runCatching {
                wv.stopLoading()
                wv.destroy()
            }
        },
    )
}

/** 网页 → 原生：震动反馈 + 记录 3D 抽签结果到本地库供统计与成就使用。 */
private class OmikujiBridge(private val ctx: Context) {
    @JavascriptInterface
    fun onDraw(id: String, level: String, stickNo: Int, message: String) {
        val safeId = id.ifBlank { "omikuji_${System.currentTimeMillis()}" }
        val draw = com.infinite.progress.data.model.OmikujiDraw(
            id = safeId,
            at = System.currentTimeMillis(),
            level = level.ifBlank { "吉" },
            message = message,
            kind = "综合",
            batch = 0,
            stickNo = stickNo.coerceAtLeast(0),
        )
        com.infinite.progress.di.ServiceLocator.appScope.launch {
            runCatching { com.infinite.progress.di.ServiceLocator.omikujiRepository.save(draw) }
            runCatching { com.infinite.progress.ui.component.AchievementUnlockBus.checkNow() }
        }
    }

    @JavascriptInterface
    fun vibrate(csv: String) {
        runCatching {
            val pattern = csv.split(',')
                .mapNotNull { it.trim().toLongOrNull() }
                .filter { it > 0 }
                .toLongArray()
            if (pattern.isEmpty()) return@runCatching
            val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return@runCatching
            if (!v.hasVibrator()) return@runCatching
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (pattern.size == 1) {
                    v.vibrate(VibrationEffect.createOneShot(pattern[0], VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    v.vibrate(VibrationEffect.createWaveform(pattern, -1))
                }
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(pattern, -1)
            }
        }
    }
}

/** 读取 assets/omikuji 并把 index.html 的外链 CSS/JS 内联为单页。 */
private fun buildOmikujiHtml(ctx: Context): String {    fun read(name: String): String =
        ctx.assets.open("omikuji/$name").bufferedReader(Charsets.UTF_8).use { it.readText() }

    var html = read("index.html")
    html = html.replace(
        "<link rel=\"stylesheet\" href=\"styles.css\">",
        "<style>\n" + read("styles.css") + "\n</style>",
    )
    listOf("audio.js", "fortunes.js", "webgl-omikuji.js", "app.js").forEach { name ->
        html = html.replace(
            "<script defer src=\"$name\"></script>",
            "<script>\n" + read(name) + "\n</script>",
        )
    }
    return html
}

/** 注入全屏适配 + 主题配色（含夜间标题颜色修正）。 */
private fun themeJs(dark: Boolean): String {
    val bg = if (dark) "#141018" else "linear-gradient(160deg,#f6efe0 0%,#efe4d2 55%,#e6d8c2 100%)"
    val darkRules = if (dark) {
        "body,.top-hud,.brand-text h1,.brand-text .subtitle,.prompt-hint,.status-strip{color:#efe9f4 !important;}" +
            ".brand-badge{background:rgba(20,16,24,.58) !important;}" +
            "h1,h2,h3,p,span,label{color:#efe9f4;}" +
            ".omikuji-card{background:#241f2b !important;color:#efe9f4 !important;border-color:#4a3d55 !important;}" +
            ".aspect-item{background:rgba(255,255,255,.10) !important;}" +
            ".aspect-key{color:#ff8a8a !important;}" +
            ".aspect-val{color:#e6dff0 !important;}" +
            ".drawer-sheet,.settings-sheet{background:#241f2b !important;color:#efe9f4 !important;}"
    } else ""
    val css = "html,body{height:100% !important;min-height:100vh !important;background:$bg !important;}" +
        ".desktop-stage{position:fixed !important;inset:0 !important;display:block !important;padding:0 !important;width:auto !important;height:auto !important;}" +
        ".phone-frame{position:absolute !important;inset:0 !important;width:auto !important;height:auto !important;min-height:100vh !important;max-height:none !important;border:0 !important;border-radius:0 !important;box-shadow:none !important;background:transparent !important;}" +
        ".phone-notch{display:none !important;}" +
        ".reveal-overlay{padding:12px !important;}" +
        ".omikuji-card{max-height:100% !important;}" +
        darkRules
    return "(function(){document.documentElement.setAttribute('data-theme','${if (dark) "dark" else "light"}');" +
        "var st=document.getElementById('app-inject');" +
        "if(!st){st=document.createElement('style');st.id='app-inject';document.head.appendChild(st);}" +
        "st.innerHTML='" + css + "';})();"
}
