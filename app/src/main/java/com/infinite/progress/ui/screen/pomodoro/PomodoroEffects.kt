package com.infinite.progress.ui.screen.pomodoro

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlin.math.cos
import kotlin.math.sin

/**
 * 番茄钟页面里「不渲染界面、只负责副作用」的逻辑都收在这里，让 [PomodoroScreen] 保持清爽：
 *  - 通知权限请求
 *  - 生命周期监听 + 无操作进入 OLED 纯黑的静止计时 + 系统栏隐藏
 *  - 专注背景音播放控制
 *  - 纯黑省电遮罩渲染
 *
 * 逻辑、时序、状态转移与拆分前逐字一致，只做了「搬家」。
 */

/** 时钟格式化（纯黑遮罩与环形倒计时共用）。 */
internal fun formatClock(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

/**
 * 无操作纯黑省电的状态容器。
 * 状态本身留给主屏渲染遮罩；副作用（生命周期/静止计时/系统栏/触摸重置）由
 * [rememberPomodoroIdleBlack] 统一管理。
 */
internal class PomodoroIdleBlackController {
    var idleBlack by mutableStateOf(false)
    var lastTouchAt by mutableLongStateOf(android.os.SystemClock.elapsedRealtime())
    var resumed by mutableStateOf(true)

    /** 任意触摸：重置静止计时；若已在纯黑则立即退出。 */
    fun onTouch() {
        lastTouchAt = android.os.SystemClock.elapsedRealtime()
        if (idleBlack) idleBlack = false
    }
}

/**
 * 无操作进入 OLED 纯黑「纯黑副作用」：生命周期校准 + 静止计时 + 系统栏隐藏 + 返回状态容器。
 * 只有停留本页（RESUMED）且无操作达到设定秒数才进入纯黑；回到前台重新计时。
 */
@Composable
internal fun rememberPomodoroIdleBlack(
    idleEnabled: Boolean,
    idleSeconds: Int,
    onResume: () -> Unit,
): PomodoroIdleBlackController {
    val controller = remember { PomodoroIdleBlackController() }

    // 回到前台校准一次：期间可能已经到点；同时重置"无操作"计时，避免放着不动进黑屏后切回来仍黑。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    controller.resumed = true
                    controller.lastTouchAt = android.os.SystemClock.elapsedRealtime()
                    onResume()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    controller.resumed = false
                    controller.idleBlack = false
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 静止计时：只有停留本页（RESUMED）且无操作达到设定秒数才进入纯黑。
    LaunchedEffect(idleEnabled, idleSeconds, controller.resumed) {
        if (!idleEnabled || !controller.resumed) {
            controller.idleBlack = false
            return@LaunchedEffect
        }
        while (true) {
            kotlinx.coroutines.delay(500)
            val idleFor = android.os.SystemClock.elapsedRealtime() - controller.lastTouchAt
            if (!controller.idleBlack && idleFor >= idleSeconds * 1000L) controller.idleBlack = true
        }
    }

    // 纯黑时把系统状态栏/导航栏也隐藏，让整块屏都是黑（更省电、避免状态栏图标烧屏）；退出时恢复。
    val context = LocalContext.current
    val activity = remember(context) { context.findActivityOrNull() }
    DisposableEffect(controller.idleBlack) {
        val window = activity?.window
        if (window != null) {
            val insets = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
            if (controller.idleBlack) {
                insets.systemBarsBehavior =
                    androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                insets.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            } else {
                insets.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            window?.let {
                androidx.core.view.WindowCompat.getInsetsController(it, it.decorView)
                    .show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    return controller
}

/**
 * 阶段结束要发通知；Android 13+ 没授权就静默失败，所以第一次开始时就地问一次。
 * 返回一个「按需请求」的 lambda，拒绝也不影响计时与记录，只是少一条提醒。
 */
@Composable
internal fun rememberNotificationPermissionRequester(): () -> Unit {
    val context = LocalContext.current
    val notifyPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* 拒绝也不影响计时与记录，只是少一条提醒 */ }
    return remember(context, notifyPermission) {
        {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted =
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                        PackageManager.PERMISSION_GRANTED
                if (!granted) notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

/**
 * 专注背景音：只在「专注 RUNNING + 开关打开 + 音量>0」时响，暂停/休息/离开页面自动停。
 */
@Composable
internal fun PomodoroAmbientEffect(settings: PomodoroSettingsUi, session: PomodoroSession) {
    val ambientPlaying = settings.ambientEnabled && settings.ambientVolume > 0 &&
        session.status == PomodoroStatus.RUNNING && session.phase == PomodoroPhase.FOCUS
    LaunchedEffect(ambientPlaying, settings.ambientType, settings.ambientVolume) {
        if (ambientPlaying) PomodoroAmbient.play(settings.ambientType, settings.ambientVolume)
        else PomodoroAmbient.stop()
    }
    DisposableEffect(Unit) { onDispose { PomodoroAmbient.stop() } }
}

private fun Context.findActivityOrNull(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return c as? Activity
}

/**
 * OLED 纯黑省电层：铺满纯黑，画几团缓慢移动的暗淡微光（防烧屏），并**保留剩余时间显示**。
 * 时间数字本身也做缓慢漂移，避免长期固定在一点烧屏。
 * 退出由外层 pointerInput 处理（本层不消费触摸事件）。
 */
@Composable
internal fun IdleBlackOverlay(remainingMs: Long) {
    val transition = rememberInfiniteTransition(label = "idleGlow")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(24000, easing = LinearEasing)),
        label = "idlePhase",
    )
    // 时间数字的缓慢漂移（小范围来回移动，防烧屏又不晃眼）
    val driftX by transition.animateFloat(
        initialValue = -22f,
        targetValue = 22f,
        animationSpec = infiniteRepeatable(tween(13000, easing = LinearEasing), RepeatMode.Reverse),
        label = "idleDx",
    )
    val driftY by transition.animateFloat(
        initialValue = -16f,
        targetValue = 16f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Reverse),
        label = "idleDy",
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .zIndex(20f),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // 三团微光按不同相位/速度做 Lissajous 漂移，位置一直在变，避免像素长期静止。
            val blobs = listOf(
                Triple(0.30f, 0.34f, 1.0f),
                Triple(0.70f, 0.60f, 1.35f),
                Triple(0.50f, 0.80f, 0.7f),
            )
            blobs.forEachIndexed { i, (bx, by, speed) ->
                val t = phase * speed + i * 1.7f
                val cx = w * (bx + 0.18f * cos(t))
                val cy = h * (by + 0.14f * sin(t * 0.8f))
                val r = w.coerceAtMost(h) * (0.16f + 0.03f * sin(t * 1.3f))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF12261C), Color.Black),
                        center = Offset(cx, cy),
                        radius = r,
                    ),
                    radius = r,
                    center = Offset(cx, cy),
                )
            }
            // 一个更小、更暗的游动点，进一步打散静止像素
            val dx = w * (0.5f + 0.42f * cos(phase * 0.5f))
            val dy = h * (0.5f + 0.42f * sin(phase * 0.37f))
            drawCircle(Color(0xFF1B3327), radius = w * 0.012f, center = Offset(dx, dy))
        }
        // 剩余时间：纯黑上也保留可读的暗绿色数字（OLED 上低亮度、且缓慢漂移防烧屏）
        Text(
            text = formatClock(remainingMs),
            style = MaterialTheme.typography.displayLarge,
            color = Color(0xFF5B8C74),
            modifier = Modifier
                .align(Alignment.Center)
                .graphicsLayer {
                    translationX = driftX
                    translationY = driftY
                },
        )
    }
}
