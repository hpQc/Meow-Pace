package com.infinite.progress.ui.screen.giscus

import android.annotation.SuppressLint
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.infinite.progress.ui.icons.AppIcons
import kotlinx.coroutines.delay

/** Giscus 留言板（老文档 6.5）：AndroidView 包 WebView 加载 giscus.app/client.html。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GiscusScreen(onBack: () -> Unit, vm: GiscusViewModel = viewModel()) {
    val cfg by vm.config.collectAsStateWithLifecycle(initialValue = null)
    var error by remember { mutableStateOf(false) }
    // 延后创建 WebView：先让"二级页滑入"转场把动画播完，再初始化 WebView。
    // WebView 首次冷启动会卡主线程几百毫秒，如果一进页面就建，转场会被吞掉（看着像瞬间打开）。
    var webReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(280)
        webReady = true
    }
    // giscus 自己的主题：跟随 App 实际明暗（surface 亮度判断，四主题都准），
    // 否则白主题里嵌一块黑留言板会很刺眼。
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val embedConfig = cfg?.let { c ->
        if (c.theme.isBlank() || c.theme == "preferred_color_scheme") {
            c.copy(theme = if (dark) "dark" else "light")
        } else c
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("GitHub 留言板") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(AppIcons.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when {
                cfg == null -> Unit
                cfg?.isConfigured() != true -> NotConfigured()
                else -> {
                    if (!webReady) {
                        Column(
                            Modifier.fillMaxSize().padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CircularProgressIndicator()
                            Text("留言板加载中…", style = MaterialTheme.typography.bodyMedium)
                        }
                    } else if (error) {
                        Column(
                            Modifier.fillMaxSize().padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("加载失败喵，检查下网络或留言板配置吧")
                            TextButton(onClick = { error = false }) { Text("重新加载") }
                        }
                    } else {
                        GiscusWebView(
                            html = embedConfig!!.toEmbedHtml(),
                            baseUrl = "https://giscus.app/",
                            onError = { error = true },
                            onCookies = vm::persistCookies,
                        )
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun GiscusWebView(html: String, baseUrl: String, onError: () -> Unit, onCookies: (String?, String?) -> Unit) {
    val settingsRepo = com.infinite.progress.di.ServiceLocator.settingsRepository
    AndroidView(
        factory = { ctx ->
            val cm = android.webkit.CookieManager.getInstance()
            cm.setAcceptCookie(true)
            // 登录态存在 Cookie 里；重装/清缓存后先用存档恢复，否则每次都要重登
            restoreCookie(cm, "https://github.com", settingsRepo.cachedGitHubCookie)
            restoreCookie(cm, "https://giscus.app", settingsRepo.cachedGiscusCookie)

            WebView(ctx).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // GitHub OAuth 在 iframe 里，必须允许第三方 Cookie，否则登录不上/状态丢
                cm.setAcceptThirdPartyCookies(this, true)
                webViewClient = object : WebViewClient() {
                    // 登录态在 WebView Cookie 里；落盘 + 存一份到 DataStore，App 重启/覆盖安装仍能读到。
                    override fun onPageFinished(view: WebView, url: String?) {
                        cm.flush()
                        onCookies(cm.getCookie("https://github.com"), cm.getCookie("https://giscus.app"))
                    }

                    override fun onReceivedError(
                        view: WebView,
                        request: WebResourceRequest,
                        error: WebResourceError,
                    ) {
                        // 只关心主文档失败；子资源（头像等）失败不该整页报错
                        if (request.isForMainFrame) onError()
                    }
                }
                // 用 loadDataWithBaseURL 而不是 data: URL，否则 giscus.app 会因 origin 为 null 拒绝服务
                loadDataWithBaseURL(baseUrl, html, "text/html", "utf-8", null)
            }
        },
        modifier = Modifier.fillMaxSize(),
        // 退出页面时销毁 WebView：避免返回手势（预测式返回）期间残留渲染面，
        // 导致回到上一页时出现「元素/配色没加载」的花屏或空白。
        onRelease = { webView ->
            runCatching {
                webView.stopLoading()
                webView.destroy()
            }
        },
    )
}

/** 把存档的 "a=1; b=2" 逐条写回 CookieManager（需要显式补 domain/path 才会被接受）。 */
private fun restoreCookie(cm: android.webkit.CookieManager, url: String, saved: String?) {
    if (saved.isNullOrBlank()) return
    val host = url.removePrefix("https://")
    saved.split(";").map { it.trim() }.filter { it.contains('=') }.forEach { pair ->
        runCatching { cm.setCookie(url, "$pair; domain=.$host; path=/") }
    }
}

@Composable
private fun NotConfigured() {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("尚未配置 Giscus", style = MaterialTheme.typography.titleMedium)
        Text(
            "还没配好留言板喵，去「更多 → 设置」填 repo / repoId / categoryId 吧",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
