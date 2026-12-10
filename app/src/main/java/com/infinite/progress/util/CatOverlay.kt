package com.infinite.progress.util

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

/** JS 桥放在主线程外回调 → 统一切回主线程执行（WindowManager / startActivity 要求）。 */
private class CatJsBridge(private val cb: () -> Unit) {
    @JavascriptInterface
    fun onHangup() {
        Handler(Looper.getMainLooper()).post { cb() }
    }
}

/**
 * 在别的 App 前面盖一层全屏「猫猫视频通话」拦截层（TYPE_APPLICATION_OVERLAY）。
 * 需要 SYSTEM_ALERT_WINDOW 权限；由 [CatWatchService] 在超时时调用。
 *
 * 挂断由网页自身的挂断流程触发（接听后哄猫猫解锁「可以挂断」），网页 endCall 时通过 JS 桥
 * 回调 [onHangup]，由服务移除拦截并回桌面。不再额外加原生按钮/提示，避免遮挡与出戏。
 */
class CatOverlayController(
    private val context: Context,
    private val onHangup: () -> Unit,
) {
    private val wm: WindowManager? = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    private var root: FrameLayout? = null
    private var webView: WebView? = null

    val isShowing: Boolean get() = root != null

    @SuppressLint("SetJavaScriptEnabled")
    fun show(@Suppress("UNUSED_PARAMETER") subtitle: String) {
        val manager = wm ?: return
        if (root != null) return
        val container = FrameLayout(context)
        container.setBackgroundColor(Color.BLACK)
        // 给手机自带状态栏留出空间（不隐藏系统状态栏），内容从状态栏下方开始
        val sbhRes = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        val sbh = if (sbhRes > 0) context.resources.getDimensionPixelSize(sbhRes) else 0
        container.setPadding(0, sbh, 0, 0)

        val web = WebView(context).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.mediaPlaybackRequiresUserGesture = false
            addJavascriptInterface(CatJsBridge(onHangup), "AndroidCat")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    super.onPageFinished(view, url)
                    val js = """
                        (function(){
                          try{
                            document.querySelectorAll('.dynamic-island').forEach(function(e){e.remove()});
                            document.querySelectorAll('header').forEach(function(h){ if(h.querySelector('#statusTime')) h.remove(); });
                            var rb=document.getElementById('redialBtn');
                            if(rb&&!rb.__catHooked){rb.__catHooked=true;rb.addEventListener('click',function(){try{AndroidCat.onHangup();}catch(e){}});}
                            var rg=document.getElementById('redialGroup');
                            if(rg){var rs=rg.querySelector('span'); if(rs) rs.textContent='挂断退出';}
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
                    view.evaluateJavascript(js, null)
                }
            }
            loadUrl("file:///android_asset/neko/neko.html")
        }
        webView = web
        container.addView(
            web,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )

        // 移除原生「紧急退出」按钮：退出走网页里 debug 抽屉的紧急退出 / 挂断退出（JS 桥）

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
                web.destroy()
                webView = null
                return
            }
        root = container
        android.util.Log.d("CatWatch", "overlay added")
    }

    fun hide() {
        val v = root ?: return
        root = null
        runCatching { wm?.removeView(v) }
        runCatching {
            webView?.apply {
                clearCache(true)
                clearHistory()
                clearFormData()
                destroy()
            }
        }
        webView = null
    }
}
