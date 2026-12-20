package com.infinite.progress.ui.component

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.State
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.infinite.progress.R
import com.infinite.progress.data.CompleteEffect
import com.infinite.progress.data.CompleteSound
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** 全局完成反馈配置（由 AppRoot 从设置注入，行组件直接读，免得层层传参）。 */
data class CompleteFxConfig(
    val effect: CompleteEffect = CompleteEffect.SHATTER,
    val soundEnabled: Boolean = true,
    /** 完成音效选择（默认 / 可可萝盖章声 / 静音），独立于热力图皮肤。 */
    val soundMode: CompleteSound = CompleteSound.DEFAULT,
    val fireworks: Boolean = false,
    val fireworksSound: Boolean = true,
)

val LocalCompleteFx = staticCompositionLocalOf { CompleteFxConfig() }

/** 3D 盖章动画时间轴：0~210ms 印章悬空砸落，210~600ms 弹性回弹留印，600~760ms 淡出。 */
private const val STAMP_TOTAL_MS = 760
private const val STAMP_DROP_MS = 210
private const val STAMP_FADE_START_MS = 600

/** 烟花事件总线：今日全部完成时由 ViewModel 触发，根层监听并播放。 */
object CompletionFxBus {
    private val _fireworks = mutableStateOf(0L)
    val fireworks: State<Long> get() = _fireworks

    fun triggerFireworks() {
        _fireworks.value = System.currentTimeMillis()
    }
}

/**
 * 给一张卡片套上「先停顿 → 破碎/溶解 → 消失」的完成反馈：
 * content 拿到的 trigger 应绑在「完成」按钮上；动画结束后才真正执行 onFinished（落库）。
 */
@Composable
fun CompletionEffectBox(
    effect: CompleteEffect,
    soundEnabled: Boolean,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    onAnimStart: (() -> Unit)? = null,
    content: @Composable (trigger: () -> Unit) -> Unit,
) {
    var playing by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    val stamp = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary

    val trigger: () -> Unit = {
        if (!playing) {
            when (effect) {
                CompleteEffect.NONE -> {
                    if (soundEnabled) FxSound.complete()
                    onFinished()
                }
                CompleteEffect.STAMP -> {
                    // 3D 盖章：0~240ms 印章砸落 → 240~620ms 抬柄留印 → 淡出 → 落库。
                    playing = true
                    onAnimStart?.invoke()
                    scope.launch {
                        if (soundEnabled) FxSound.complete()
                        stamp.snapTo(0f)
                        stamp.animateTo(1f, tween(STAMP_TOTAL_MS, easing = LinearEasing))
                        delay(16)
                        onFinished()
                    }
                }
                else -> {
                    playing = true
                    onAnimStart?.invoke()
                    scope.launch {
                        delay(280) // 先停一下，给"点到了"的确定感
                        if (soundEnabled) FxSound.complete()
                        progress.animateTo(1f, tween(460, easing = LinearEasing))
                        // 保持 playing=true（alpha 停在 0）直到列表项被移除；
                        // 不能在移除前把 playing 置回 false，否则会有一帧 alpha 回到 1（残影闪一下）。
                        delay(64)
                        onFinished()
                    }
                }
            }
        }
    }

    Box(modifier) {
        Box(
            Modifier.graphicsLayer {
                if (playing) {
                    val p = progress.value
                    when (effect) {
                        CompleteEffect.SHATTER -> {
                            // 只淡出、不缩放，避免“边框先缩一下再撑开”的闪烁
                            alpha = (1f - ((p - 0.18f) / 0.82f)).coerceIn(0f, 1f)
                        }
                        CompleteEffect.DISSOLVE -> {
                            alpha = (1f - ((p - 0.12f) / 0.88f)).coerceIn(0f, 1f)
                        }
                        CompleteEffect.STAMP -> {
                            val t = stamp.value * STAMP_TOTAL_MS
                            val impact = ((t - STAMP_DROP_MS) / 140f).coerceIn(0f, 1f)
                            if (t >= STAMP_DROP_MS && impact < 1f) {
                                // 落印瞬间卡片受冲击微压并回弹
                                val bounce = sin(impact * PI.toFloat())
                                val jolt = 1f - 0.032f * bounce
                                scaleX = jolt
                                scaleY = jolt
                                translationY = 2.5.dp.toPx() * bounce
                            }
                            alpha = (1f - (t - STAMP_FADE_START_MS) / (STAMP_TOTAL_MS - STAMP_FADE_START_MS)).coerceIn(0f, 1f)
                        }
                        CompleteEffect.NONE -> Unit
                    }
                }
            },
        ) { content(trigger) }

        if (playing && (effect == CompleteEffect.SHATTER || effect == CompleteEffect.DISSOLVE)) {
            CompletionParticles(
                kind = effect,
                color = if (effect == CompleteEffect.SHATTER) primary else tertiary,
                progress = { progress.value },
                modifier = Modifier.matchParentSize(),
            )
        }
        if (playing && effect == CompleteEffect.STAMP) {
            CompletionStamp(
                progress = { stamp.value },
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

/**
 * 3D 立体盖章视觉（总时长 620ms）：
 *  - 0~240ms：立体 3D 印章模型（木质手柄 + 深红橡胶底座）从 2.3 倍砸落到 1.0 倍，
 *    带 cameraDistance / rotationX 倾角与随高度变远变散的投影，落印瞬间激起红色印泥冲击波纹；
 *  - 240~620ms：印章手柄快速抬起淡出，卡片表面留一枚红色立体浮雕感可可萝 Q 版印章，
 *    停顿让人看清后随卡片淡出。
 */
@Composable
private fun CompletionStamp(
    progress: () -> Float,
    modifier: Modifier = Modifier,
) {
    val ink = Color(0xFFE53935)
    Box(modifier, contentAlignment = Alignment.Center) {
        // 留印：使用最新可可萝印章图片（ic_kokkoro_stamp），带落印压扁回弹与轻微印泥投影
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val t = progress() * STAMP_TOTAL_MS
                    if (t < STAMP_DROP_MS) {
                        alpha = 0f
                        return@graphicsLayer
                    }
                    val settle = ((t - STAMP_DROP_MS) / 160f).coerceIn(0f, 1f)
                    val fade = ((t - STAMP_FADE_START_MS) / (STAMP_TOTAL_MS - STAMP_FADE_START_MS)).coerceIn(0f, 1f)
                    val a = ((t - STAMP_DROP_MS) / 40f).coerceIn(0f, 1f) * (1f - fade)
                    // 落印瞬间先微压到 0.92，再弹性回弹到 1.04，最后稳在 1.0
                    val elastic = 1f - 0.08f * exp(-4.5f * settle) * cos(settle * 2.4f * PI.toFloat())
                    scaleX = elastic
                    scaleY = elastic
                    rotationZ = -8f
                    alpha = a
                },
            contentAlignment = Alignment.Center,
        ) {
            // 底层微偏移暗红印泥影，增加压印立体感
            Image(
                painter = painterResource(R.drawable.ic_kokkoro_stamp),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(Color(0xFF7F1D1D).copy(alpha = 0.28f)),
                modifier = Modifier
                    .fillMaxSize(0.84f)
                    .graphicsLayer {
                        translationX = 1.dp.toPx()
                        translationY = 1.5.dp.toPx()
                    },
            )
            Image(
                painter = painterResource(R.drawable.ic_kokkoro_stamp),
                contentDescription = "完成印章",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(0.84f),
            )
        }

        // 落印瞬间：双层红色印泥冲击波纹 + 飞溅印泥点与星芒
        Canvas(Modifier.matchParentSize()) {
            val t = progress() * STAMP_TOTAL_MS
            val ring = ((t - STAMP_DROP_MS) / 260f).coerceIn(0f, 1f)
            if (t < STAMP_DROP_MS || ring >= 1f) return@Canvas
            val c = Offset(size.width / 2f, size.height / 2f)
            val m = minOf(size.width, size.height)
            val radius = m * (0.24f + 0.48f * ring)
            drawCircle(
                color = ink.copy(alpha = (1f - ring) * 0.58f),
                radius = radius,
                center = c,
                style = Stroke(width = m * 0.048f * (1f - ring * 0.65f)),
            )
            drawCircle(
                color = ink.copy(alpha = (1f - ring) * 0.30f),
                radius = radius * 0.78f,
                center = c,
                style = Stroke(width = m * 0.020f),
            )
            // 10 颗飞溅印泥小点与星芒
            val splashCount = 10
            for (i in 0 until splashCount) {
                val ang = (i.toFloat() / splashCount) * 2f * PI.toFloat() + 0.2f
                val dist = m * (0.26f + 0.36f * ring * (0.85f + (i % 3) * 0.12f))
                val pt = Offset(c.x + cos(ang) * dist, c.y + sin(ang) * dist)
                val pAlpha = (1f - ring) * 0.85f
                if (i % 2 == 0) {
                    drawCircle(
                        color = ink.copy(alpha = pAlpha),
                        radius = m * (0.022f - 0.012f * ring),
                        center = pt,
                    )
                } else {
                    val sr = m * (0.036f * (1f - ring * 0.5f))
                    val star = Path().apply {
                        moveTo(pt.x, pt.y - sr)
                        quadraticTo(pt.x, pt.y, pt.x + sr, pt.y)
                        quadraticTo(pt.x, pt.y, pt.x, pt.y + sr)
                        quadraticTo(pt.x, pt.y, pt.x - sr, pt.y)
                        quadraticTo(pt.x, pt.y, pt.x, pt.y - sr)
                        close()
                    }
                    drawPath(star, Color(0xFFFFB300).copy(alpha = pAlpha))
                }
            }
        }

        // 3D 印章模型：木质/琥珀色渐变圆柱手柄 + 高光 + 深红橡胶底座，
        // 用 graphicsLayer 做 cameraDistance 透视、rotationX/rotationZ 倾角与 2.6 → 1.0 的砸落缩放。
        Canvas(
            Modifier.matchParentSize().graphicsLayer {
                val t = progress() * STAMP_TOTAL_MS
                val drop = (t / STAMP_DROP_MS).coerceIn(0f, 1f)
                val dropEase = drop * drop * drop
                val lift = ((t - STAMP_DROP_MS) / 160f).coerceIn(0f, 1f)
                val liftEase = lift * lift
                val s = 2.6f + (1f - 2.6f) * dropEase
                scaleX = s
                scaleY = s
                rotationX = 54f * (1f - dropEase)
                rotationZ = -14f + 6f * dropEase
                cameraDistance = 16f * density
                alpha = if (t < STAMP_DROP_MS) 1f else (1f - liftEase).coerceIn(0f, 1f)
                translationY = if (t < STAMP_DROP_MS) -24.dp.toPx() * (1f - dropEase) else -liftEase * 36.dp.toPx()
            },
        ) {
            val t = progress() * STAMP_TOTAL_MS
            val drop = (t / STAMP_DROP_MS).coerceIn(0f, 1f)
            val height = (1f - drop * drop).coerceIn(0f, 1f)
            drawStamp3D(ink, height)
        }
    }
}

/**
 * 立体 3D 印章模型：木质/琥珀色渐变圆柱手柄（带竖向高光）+ 深红橡胶印章底座。
 * [height] 0 = 已落到纸面，1 = 高高抬起（投影更远、更散）。
 */
private fun DrawScope.drawStamp3D(ink: Color, height: Float) {
    val m = minOf(size.width, size.height)
    val cx = size.width / 2f
    val cy = size.height / 2f

    // 投影：随高度向下偏移，越高越远、越散（多层椭圆模拟模糊）
    val shadowCy = cy + m * 0.30f + m * 0.14f * height
    val layers = 5
    for (i in 0 until layers) {
        val spread = 1f + i * 0.20f + height * 0.5f
        drawOval(
            color = Color.Black.copy(alpha = 0.13f * (1f - 0.15f * height) / (i + 1)),
            topLeft = Offset(cx - m * 0.30f * spread, shadowCy - m * 0.05f * spread),
            size = Size(m * 0.60f * spread, m * 0.10f * spread),
        )
    }

    // 圆柱手柄：琥珀色竖向渐变（顶部亮 → 底部深）
    val handleW = m * 0.20f
    val handleLeft = cx - handleW / 2f
    val handleTop = cy - m * 0.47f
    val handleBottom = cy + m * 0.06f
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFFF6D79A), Color(0xFFD79A4B), Color(0xFFA86A28)),
            startY = handleTop,
            endY = handleBottom,
        ),
        topLeft = Offset(handleLeft, handleTop),
        size = Size(handleW, handleBottom - handleTop),
        cornerRadius = CornerRadius(handleW * 0.5f, handleW * 0.5f),
    )
    // 手柄左侧竖向高光
    drawRoundRect(
        color = Color.White.copy(alpha = 0.42f),
        topLeft = Offset(handleLeft + handleW * 0.16f, handleTop + handleW * 0.28f),
        size = Size(handleW * 0.16f, (handleBottom - handleTop) * 0.62f),
        cornerRadius = CornerRadius(handleW * 0.08f, handleW * 0.08f),
    )
    // 颈部木块
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFFC88A44), Color(0xFF8B5A24)),
            startY = handleBottom - m * 0.02f,
            endY = cy + m * 0.16f,
        ),
        topLeft = Offset(cx - m * 0.14f, handleBottom - m * 0.02f),
        size = Size(m * 0.28f, m * 0.14f),
        cornerRadius = CornerRadius(m * 0.03f, m * 0.03f),
    )
    // 木质印章底座（宽扁，横向渐变的木纹感）
    val baseTop = cy + m * 0.11f
    val baseH = m * 0.13f
    drawRoundRect(
        brush = Brush.horizontalGradient(
            colors = listOf(Color(0xFFD9A055), Color(0xFFA5672A), Color(0xFF7C4718), Color(0xFFB87A36)),
            startX = cx - m * 0.29f,
            endX = cx + m * 0.29f,
        ),
        topLeft = Offset(cx - m * 0.29f, baseTop),
        size = Size(m * 0.58f, baseH),
        cornerRadius = CornerRadius(m * 0.045f, m * 0.045f),
    )
    // 底座上沿高光
    drawRoundRect(
        color = Color.White.copy(alpha = 0.30f),
        topLeft = Offset(cx - m * 0.25f, baseTop + m * 0.012f),
        size = Size(m * 0.50f, m * 0.018f),
        cornerRadius = CornerRadius(m * 0.01f, m * 0.01f),
    )
    // 深红橡胶印章底座
    val rubberTop = baseTop + baseH
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFF9B1C1C), Color(0xFF651010)),
            startY = rubberTop,
            endY = rubberTop + m * 0.075f,
        ),
        topLeft = Offset(cx - m * 0.26f, rubberTop),
        size = Size(m * 0.52f, m * 0.075f),
        cornerRadius = CornerRadius(m * 0.02f, m * 0.02f),
    )
    // 橡胶面下沿的印泥红高光
    drawRoundRect(
        color = ink.copy(alpha = 0.65f),
        topLeft = Offset(cx - m * 0.24f, rubberTop + m * 0.055f),
        size = Size(m * 0.48f, m * 0.012f),
        cornerRadius = CornerRadius(m * 0.006f, m * 0.006f),
    )
}

@Composable
private fun CompletionParticles(
    kind: CompleteEffect,
    color: Color,
    progress: () -> Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val p = progress()
        if (p <= 0.06f || p >= 0.98f) return@Canvas
        val w = size.width
        val h = size.height
        val fade = (p / 0.16f).coerceIn(0f, 1f) * (1f - p).coerceIn(0f, 1f)
        val rnd = Random(20261205)
        val n = if (kind == CompleteEffect.SHATTER) 18 else 26
        repeat(n) { i ->
            val seed = rnd.nextFloat()
            val sx = (i + 0.5f) / n
            val dirX = (seed - 0.5f) * 2f
            val dirY = rnd.nextFloat()
            val sizePx = 3f + rnd.nextFloat() * 7f
            if (kind == CompleteEffect.SHATTER) {
                val x = w * sx + dirX * w * 0.55f * p
                val y = h * 0.45f + dirY * h * 0.5f * p + h * 0.6f * p * p
                rotate(degrees = dirX * 360f * p, pivot = Offset(x, y)) {
                    drawRect(
                        color = color.copy(alpha = fade * 0.7f),
                        topLeft = Offset(x, y),
                        size = Size(sizePx, sizePx * 1.6f),
                    )
                }
            } else {
                val x = w * sx + dirX * 18f * p
                val y = h * (0.3f + 0.5f * dirY) - h * 0.35f * p
                drawCircle(
                    color = color.copy(alpha = fade * 0.5f),
                    radius = sizePx * 0.5f,
                    center = Offset(x, y),
                )
            }
        }
    }
}

/** 根层烟花：今日全部完成时覆盖全屏放一场（纯视觉，音效由触发方播放）。 */
@Composable
fun FireworksOverlay(key: Long) {
    if (key <= 0L) return
    val progress = remember { Animatable(0f) }
    LaunchedEffect(key) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(2600, easing = LinearEasing))
    }
    val colors = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.tertiary,
        MaterialTheme.colorScheme.secondary,
    )
    Box(Modifier.fillMaxSize().zIndex(10f)) {
        Canvas(Modifier.fillMaxSize()) {
            val p = progress.value
            val w = size.width
            val h = size.height
            val rnd = Random(key.toInt())
            val bursts = 6
            repeat(bursts) { b ->
                // 每个爆点在不同时间起爆，形成连放
                val start = b * 0.11f
                val local = ((p - start) / (1f - start)).coerceIn(0f, 1f)
                if (local <= 0f || local >= 1f) return@repeat
                val cx = w * (0.2f + rnd.nextFloat() * 0.6f)
                val cy = h * (0.18f + rnd.nextFloat() * 0.35f)
                val color = colors[b % colors.size]
                val radius = (h * 0.22f) * local
                val alpha = (1f - local).coerceIn(0f, 1f)
                drawCircle(
                    color = color.copy(alpha = alpha * 0.35f),
                    radius = radius,
                    center = Offset(cx, cy),
                )
                val sparks = 16
                repeat(sparks) { s ->
                    val ang = (s.toFloat() / sparks) * 2f * PI.toFloat()
                    val r = radius * (0.85f + rnd.nextFloat() * 0.3f)
                    val x = cx + kotlin.math.cos(ang) * r
                    val y = cy + kotlin.math.sin(ang) * r
                    drawCircle(
                        color = color.copy(alpha = alpha),
                        radius = 3f + rnd.nextFloat() * 3f,
                        center = Offset(x, y),
                    )
                }
            }
        }
    }
}

/**
 * 程序化合成的完成/烟花音效（不用系统提示音）。
 * 允许并发（最多 6 个），避免完成音把烟花音吞掉；烟花增加高频爆裂，手机扬声器可闻。
 */
object FxSound {
    private const val SR = 44100
    private val active = java.util.concurrent.atomic.AtomicInteger(0)
    private const val MAX_CONCURRENT = 6

    /** 当前完成音效模式：由 AppRoot 随设置注入，供各处 `FxSound.complete()` 复用。 */
    @Volatile
    var mode: CompleteSound = CompleteSound.DEFAULT

    fun complete() = preview(mode)

    /** 播放指定模式的完成音效（设置页切换时可即时试听）。 */
    fun preview(which: CompleteSound) = when (which) {
        CompleteSound.DEFAULT -> synth(560) { renderComplete(it) }
        CompleteSound.STAMP -> synth(430) { renderStamp(it) }
        CompleteSound.MUTE -> Unit
    }

    fun firework() = synth(2200) { renderFirework(it) }

    private fun renderComplete(n: Int): ShortArray {
        val out = ShortArray(n)
        val partials = listOf(1.0 to 0.55, 2.0 to 0.28, 3.01 to 0.16, 5.4 to 0.08)
        for (i in 0 until n) {
            val t = i.toDouble() / SR
            val attack = (t / 0.006).coerceAtMost(1.0) // 5ms 起音，防爆音
            val env = attack * exp(-t * 6.0)
            var v = 0.0
            for ((ratio, amp) in partials) v += amp * sin(2 * PI * 659.25 * ratio * t + ratio * 0.5)
            if (t > 0.10) {
                val t2 = t - 0.10
                v += 0.25 * sin(2 * PI * 987.77 * t2) * exp(-t2 * 9.0)
            }
            out[i] = (v * env * 0.85 * Short.MAX_VALUE).toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    /**
     * 清脆温润的「盖章声」：低频闷响"咚"表示印章落下，叠加极短的纸张"啪"和一点高频"嗒"，
     * 全部代码合成，无需外部音频文件。
     */
    private fun renderStamp(n: Int): ShortArray {
        val out = ShortArray(n)
        val rnd = Random(97)
        var lp = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / SR
            val thud = sin(2 * PI * 196.0 * t) * exp(-t * 22.0) * 0.7 +
                sin(2 * PI * 130.0 * t) * exp(-t * 16.0) * 0.4
            val noise = rnd.nextDouble() * 2 - 1
            lp += 0.85 * (noise - lp) // 低通残差做高通"啪"声
            val bright = (noise - lp) * exp(-t * 90.0)
            val tick = sin(2 * PI * 2400.0 * t) * exp(-t * 120.0) * 0.18
            val attack = (t / 0.004).coerceAtMost(1.0)
            val v = (thud + bright * 0.5 + tick) * attack * exp(-t * 3.0) * 0.9
            out[i] = (v.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun renderFirework(n: Int): ShortArray {
        val out = ShortArray(n)
        val rnd = Random(11)
        var lp = 0.0
        val crackleFreq = DoubleArray(12) { 1800.0 + rnd.nextDouble() * 5000.0 }
        val crackleStart = IntArray(12) { (rnd.nextDouble() * SR * 0.25).toInt() }
        for (i in 0 until n) {
            val t = i.toDouble() / SR
            val noise = rnd.nextDouble() * 2 - 1
            val cutoff = 0.5 * exp(-t * 3.0) + 0.05
            lp += cutoff * (noise - lp)
            val bright = noise - lp // 高通"嘶"声，手机扬声器听得到
            val boom = sin(2 * PI * 95.0 * t) * exp(-t * 4.0)
            var crack = 0.0
            for (j in 0 until 12) {
                val dt = (i - crackleStart[j]).toDouble() / SR
                if (dt in 0.0..0.07) crack += sin(2 * PI * crackleFreq[j] * dt) * exp(-dt * 60.0)
            }
            val env = exp(-t * 1.1)
            val v = (bright * 0.55 + boom * 0.55 + crack * 0.7) * env * 0.9
            out[i] = (v * Short.MAX_VALUE).toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    private fun synth(durationMs: Int, render: (Int) -> ShortArray) {
        if (active.get() >= MAX_CONCURRENT) return
        active.incrementAndGet()
        val n = SR * durationMs / 1000
        Thread {
            runCatching {
                val samples = render(n)
                val bytes = samples.size * 2
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SR)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(bytes)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                try {
                    track.write(samples, 0, samples.size)
                    track.play()
                    Thread.sleep(durationMs.toLong() + 80)
                } finally {
                    runCatching { track.stop() }
                    runCatching { track.release() }
                }
            }
            active.decrementAndGet()
        }.start()
    }
}
