package com.infinite.progress.ui.screen.pomodoro

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * 专注背景音：用 AudioTrack 现场合成噪声，不加载音频文件（对齐第一版 ambient.js）。
 *
 * 只在「专注进行中 + 开关打开 + 音量>0」时由页面调用 [play]，其余情况 [stop]。
 * 任何一步失败都静默降级，绝不影响计时与记录。
 */
object PomodoroAmbient {
    private const val SAMPLE_RATE = 44_100
    private const val SECONDS = 2

    private var track: AudioTrack? = null
    private var currentType: String? = null

    private fun gainOf(type: String): Float = when (type) {
        "rain" -> 0.5f
        "waves" -> 0.9f
        "fan" -> 0.8f
        else -> 0.5f
    }

    private fun volumeCoef(volume: Int, type: String): Float =
        (volume.coerceIn(0, 100) / 100f) * gainOf(type)

    /** 生成一段可无缝循环的噪声：rain 偏白噪，waves/fan 偏低频布朗噪并加缓慢起伏。 */
    private fun buildBuffer(type: String): ShortArray {
        val frames = SAMPLE_RATE * SECONDS
        val out = ShortArray(frames)
        val rand = Random(System.nanoTime())
        val lfoRate = when (type) { "waves" -> 0.08; "fan" -> 0.15; else -> 0.0 }
        val lfoDepth = when (type) { "waves" -> 0.5; "fan" -> 0.12; else -> 0.0 }
        val baseGain = gainOf(type)
        var last = 0.0
        for (i in 0 until frames) {
            val white = rand.nextDouble() * 2.0 - 1.0
            var sample = if (type == "rain") {
                white * 0.6
            } else {
                last = (last + 0.02 * white) / 1.02
                last * 3.4
            }
            if (lfoRate > 0.0) {
                sample *= 1.0 - lfoDepth * 0.5 * (1.0 + sin(2 * PI * lfoRate * i / SAMPLE_RATE))
            }
            val clamped = (sample * baseGain).coerceIn(-1.0, 1.0)
            out[i] = (clamped * Short.MAX_VALUE * 0.6).toInt().toShort()
        }
        return out
    }

    @Synchronized
    fun play(type: String, volume: Int) {
        runCatching {
            if (track != null && currentType == type) {
                track?.setVolume(volumeCoef(volume, type))
                return
            }
            stop()
            val buffer = buildBuffer(type)
            val t = AudioTrack(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
                buffer.size * 2,
                AudioTrack.MODE_STATIC,
                AudioManager.AUDIO_SESSION_ID_GENERATE,
            )
            t.write(buffer, 0, buffer.size)
            t.setLoopPoints(0, buffer.size, -1)
            t.setVolume(volumeCoef(volume, type))
            t.play()
            track = t
            currentType = type
        }
    }

    @Synchronized
    fun stop() {
        track?.let { t ->
            runCatching { t.stop() }
            runCatching { t.release() }
        }
        track = null
        currentType = null
    }
}
