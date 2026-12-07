package com.infinite.progress.ui.component

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import com.infinite.progress.data.CompleteEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** 全局完成反馈配置（由 AppRoot 从设置注入，行组件直接读，免得层层传参）。 */
data class CompleteFxConfig(
    val effect: CompleteEffect = CompleteEffect.SHATTER,
    val soundEnabled: Boolean = true,
    val fireworks: Boolean = false,
    val fireworksSound: Boolean = true,
)

val LocalCompleteFx = staticCompositionLocalOf { CompleteFxConfig() }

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
    val scope = rememberCoroutineScope()
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary

    val trigger: () -> Unit = {
        if (!playing) {
            if (effect == CompleteEffect.NONE) {
                if (soundEnabled) FxSound.complete()
                onFinished()
            } else {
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
                        CompleteEffect.NONE -> Unit
                    }
                }
            },
        ) { content(trigger) }

        if (playing && effect != CompleteEffect.NONE) {
            CompletionParticles(
                kind = effect,
                color = if (effect == CompleteEffect.SHATTER) primary else tertiary,
                progress = { progress.value },
                modifier = Modifier.matchParentSize(),
            )
        }
    }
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

    fun complete() = synth(560) { renderComplete(it) }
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
