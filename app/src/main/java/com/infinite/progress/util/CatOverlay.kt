package com.infinite.progress.util

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

/** JS 桥放在主线程外回调 → 统一切回主线程执行（WindowManager / startActivity 要求）。 */
private class CatJsBridge(
    private val onHangupAction: () -> Unit,
    private val onReadyAction: () -> Unit,
    private val onAudioAction: () -> Unit,
) {
    @JavascriptInterface
    fun onHangup() {
        Handler(Looper.getMainLooper()).post { onHangupAction() }
    }

    /** 网页首屏已经可见（用于取消「加载慢就重载」的兜底计时）。 */
    @JavascriptInterface
    fun onReady() {
        Handler(Looper.getMainLooper()).post { onReadyAction() }
    }

    /** 网页里点播放/接听：补一次音频焦点，别让被拦的 App 又把声音抢回去。 */
    @JavascriptInterface
    fun onAudioStart() {
        Handler(Looper.getMainLooper()).post { onAudioAction() }
    }
}

/**
 * 在别的 App 前面盖一层全屏「猫猫视频通话」拦截层（TYPE_APPLICATION_OVERLAY）。
 * 需要 SYSTEM_ALERT_WINDOW 权限；由 [CatWatchService] 在超时时调用。
 *
 * 加载性能：WebView 很贵（创建 + 解析 1.3MB 页面 + 首个 CDN 资源）。
 * 这里做了三件事，让「第一次弹出」就不再白屏干等：
 * 1. [preload]：服务启动时就在后台把页面加载好（暂停 JS 计时器，不耗 CPU）；
 * 2. [hide] 不再 `clearCache(true)`：CDN 资源（版本号固定）与页面走 WebView 自己的 HTTP 缓存，
 *    下次命中缓存直接渲染（旧实现每次退出都清缓存，导致每次重新联网拉 tailwind/lucide）；
 * 3. 页面本体里把 CDN 脚本改成 async，并且不等 window.load 就先跑起来（见 neko.html）。
 *
 * 另外：挂断由网页自身的挂断流程触发（接听后哄猫猫解锁「可以挂断」），网页 endCall 时通过 JS 桥
 * 回调 [onHangup]，由服务移除拦截并回桌面。
 */
class CatOverlayController(
    context: Context,
    private val onHangup: () -> Unit,
) {
    private val appContext: Context = context.applicationContext ?: context
    private val wm: WindowManager? = appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    private val main = Handler(Looper.getMainLooper())
    private val audio: AudioManager? =
        appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private var root: FrameLayout? = null
    private var webView: WebView? = null
    private var audioFocus: AudioFocusRequest? = null
    /** 页面至少完整渲染过一次：决定 show 时是「直接复用」还是「首次加载完还要不要兜底重载」。 */
    private var loaded = false
    private var reloadTried = false

    val isShowing: Boolean get() = root != null

    /**
     * 预热：建好 WebView 并把页面加载出来，真正拦截时直接贴上屏幕。
     * 由 [CatWatchService] 在「被监控的 App 刚回到前台」时调用 —— 那时才最可能马上要拦，
     * 平时不占着这块内存（1.3MB 页面解析后的 WebView 不小）。
     */
    fun preload() = runOnMain {
        if (webView == null) {
            val web = createWebView()
            webView = web
            web.loadUrl(PAGE_URL)
            // 预热完先挂起：不渲染、不跑 rAF，不占 CPU
            runCatching { web.onPause(); web.pauseTimers() }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(): WebView = WebView(appContext).apply {
        setBackgroundColor(Color.BLACK)
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = true
            allowContentAccess = true
            // CDN 都是带版本号的固定 URL：命中缓存就直接用，断网/弱网也能立刻出完整界面
            cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(false)
            builtInZoomControls = false
        }
        addJavascriptInterface(
            CatJsBridge(
                onHangupAction = onHangup,
                onReadyAction = { loaded = true },
                onAudioAction = { requestAudioFocusAndPauseMedia() },
            ),
            "AndroidCat",
        )
        webViewClient = object : WebViewClient() {
            override fun onPageCommitVisible(view: WebView, url: String?) {
                super.onPageCommitVisible(view, url)
                // 首屏一可见就装好退出钩子：不能等 window.load（CDN 慢时会被拖很久，
                // 那段时间里「挂断退出」是失效的）。
                loaded = true
                injectHooks(view)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                loaded = true
                injectHooks(view)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest?,
                error: android.webkit.WebResourceError?,
            ) {
                super.onReceivedError(view, request, error)
                // 只有主文档失败才重载（子资源失败通常是没网，重载也没用）
                if (request?.isForMainFrame == true && !reloadTried) {
                    reloadTried = true
                    runCatching { view.reload() }
                }
            }
        }
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
    }

    /** 去掉伪状态栏、把网页里的「挂断退出 / debug 紧急退出」接到原生。 */
    private fun injectHooks(view: WebView) {
        view.evaluateJavascript(HOOK_JS, null)
    }

    fun show(@Suppress("UNUSED_PARAMETER") subtitle: String) = runOnMain {
        val manager = wm ?: return@runOnMain
        if (root != null) return@runOnMain
        reloadTried = false
        val reuse = loaded

        val web = webView ?: createWebView().also {
            webView = it
            it.loadUrl(PAGE_URL)
        }
        runCatching { web.onResume(); web.resumeTimers() }

        val container = FrameLayout(appContext).apply {
            setBackgroundColor(Color.BLACK)
            // 给手机自带状态栏留出空间（不隐藏系统状态栏），内容从状态栏下方开始
            val sbhRes = resources.getIdentifier("status_bar_height", "dimen", "android")
            val sbh = if (sbhRes > 0) resources.getDimensionPixelSize(sbhRes) else 0
            setPadding(0, sbh, 0, 0)
        }
        (web.parent as? FrameLayout)?.removeView(web)
        container.addView(
            web,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            type,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.START or Gravity.TOP
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        runCatching { manager.addView(container, params) }
            .onFailure {
                android.util.Log.w("CatWatch", "addView overlay failed: ${it.message}")
                container.removeAllViews()
                runCatching { web.destroy() }
                webView = null
                return@runOnMain
            }
        root = container
        android.util.Log.d("CatWatch", "overlay added")

        if (reuse) {
            // 复用的页面已经渲染过：把它复位成「来电待接听」，否则会停在上一次通话结束的画面
            runCatching { web.evaluateJavascript(RESET_JS, null) }
        } else {
            // 页面资源是本地 asset + HTTP 缓存，正常 300ms 内就可见；
            // 若 4s 还不可见说明这次加载失败了（偶发的资源加载不出），用缓存重载一次兜底。
            main.postDelayed(reloadIfNotReady, 4000L)
        }
        // 立刻把正在播放的视频/音乐停掉（音频焦点 + 媒体键暂停）
        requestAudioFocusAndPauseMedia()
    }

    private val reloadIfNotReady = Runnable {
        val web = webView
        if (root != null && web != null && !loaded && !reloadTried) {
            reloadTried = true
            runCatching { web.reload() }
        }
    }

    fun hide() = runOnMain {
        if (root == null) return@runOnMain
        // 保留 WebView（下次拦截秒开），但要彻底静音 + 停掉渲染/计时器，
        // 否则退出拦截后网页里的铃声/动画还在后台跑。
        webView?.let { web ->
            runCatching { web.evaluateJavascript(PAUSE_PAGE_JS, null) }
            runCatching { web.onPause(); web.pauseTimers() }
        }
        hideInternal()
        android.util.Log.d("CatWatch", "overlay removed")
    }

    /** 彻底销毁（临时预览 / 服务结束时）。 */
    fun release() = runOnMain {
        hideInternal()
        runCatching { webView?.destroy() }
        webView = null
        loaded = false
    }

    /** 摘除浮层 + 归还音频焦点（不销毁 WebView）。 */
    private fun hideInternal() {
        main.removeCallbacks(reloadIfNotReady)
        root?.let {
            runCatching { wm?.removeView(it) }
            it.removeAllViews()
        }
        root = null
        abandonAudioFocus()
    }

    // ---------------------------------------------------------------------
    // 音频：拦截时请求独占音频焦点，让正在播放的视频/音乐自动暂停
    // ---------------------------------------------------------------------

    /**
     * 请求 **瞬时独占** 音频焦点（AUDIOFOCUS_GAIN_TRANSIENT）：
     * 遵守焦点的播放器会立刻暂停；再补一条系统「暂停」媒体键，
     * 让不遵守焦点、只认媒体键的播放器也停下来。
     */
    private fun requestAudioFocusAndPauseMedia() {
        val am = audio ?: return
        if (audioFocus == null) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                        .setAudioAttributes(attrs)
                        .setWillPauseWhenDucked(true)
                        .setAcceptsDelayedFocusGain(false)
                        .build()
                    audioFocus = req
                    am.requestAudioFocus(req)
                } else {
                    @Suppress("DEPRECATION")
                    am.requestAudioFocus(
                        null,
                        AudioManager.STREAM_MUSIC,
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
                    )
                }
            }.onFailure { android.util.Log.w("CatWatch", "requestAudioFocus failed: ${it.message}") }
        }
        runCatching {
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
        }.onFailure { android.util.Log.d("CatWatch", "dispatchMediaKeyEvent ignored: ${it.message}") }
    }

    private fun abandonAudioFocus() {
        val am = audio ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocus?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        }
        audioFocus = null
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    companion object {
        private const val PAGE_URL = "file:///android_asset/neko/neko.html"

        /** 首屏可见后注入：清伪状态栏 + 接上「挂断退出 / 紧急退出」。可重复执行（幂等）。 */
        private val HOOK_JS = """
            (function(){
              try{
                if (window.AndroidCat && window.AndroidCat.onReady) { try { AndroidCat.onReady(); } catch(e) {} }
                document.querySelectorAll('.dynamic-island').forEach(function(e){e.remove()});
                document.querySelectorAll('header').forEach(function(h){ if(h.querySelector('#statusTime')) h.remove(); });
                var rb=document.getElementById('redialBtn');
                if(rb&&!rb.__catHooked){rb.__catHooked=true;rb.addEventListener('click',function(){try{AndroidCat.onHangup();}catch(e){}});}
                var rg=document.getElementById('redialGroup');
                if(rg){var rs=rg.querySelector('span'); if(rs) rs.textContent='挂断退出';}
                var answer=document.getElementById('answerBtn');
                if(answer&&!answer.__catAudioHooked){answer.__catAudioHooked=true;answer.addEventListener('click',function(){try{AndroidCat.onAudioStart();}catch(e){}});}
                var dd=document.getElementById('debugDrawer');
                if(dd&&!document.getElementById('catEmergencyExit')){
                  var b=document.createElement('button');b.id='catEmergencyExit';b.textContent='紧急退出（关闭拦截）';
                  b.style.cssText='margin:12px 0;width:100%;padding:12px;border-radius:14px;background:#e53950;color:#fff;font-weight:700;border:0;';
                  b.addEventListener('click',function(){try{AndroidCat.onHangup();}catch(e){}});
                  dd.appendChild(b);
                }
              }catch(e){}
            })();
        """.trimIndent()

        /** 退出拦截时暂停网页里可能还在播的音频/视频。 */
        private const val PAUSE_PAGE_JS = """
            (function(){
              try{
                document.querySelectorAll('audio,video').forEach(function(m){ try{m.pause();}catch(e){} });
                if (window.catPauseAll) { try { window.catPauseAll(); } catch(e) {} }
              }catch(e){}
            })();
        """

        /** 复用同一次加载的页面时复位到「来电待接听」（否则会停在上一次通话结束的画面）。 */
        private const val RESET_JS = """
            (function(){
              try{
                if (typeof resetToIncoming === 'function') { resetToIncoming(); }
                if (window.lucide) { try { lucide.createIcons(); } catch(e) {} }
              }catch(e){}
            })();
        """
    }
}
