package com.infinite.progress.ui.screen.metronome

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * 节拍器引擎：AudioTrack 预渲染三段 click（重拍 / 正拍 / 细分拍），
 * 用 nanoTime 校正的 tick 循环，支持每拍细分（subdivision）与任意拍号。
 */
class MetronomeEngine {

    private val sampleRate = 44100

    @Volatile private var bpm: Int = 100
    @Volatile private var beatsPerBar: Int = 4
    @Volatile private var subdivision: Int = 1
    @Volatile private var running = false

    private var accent: AudioTrack? = null
    private var strong: AudioTrack? = null
    private var weak: AudioTrack? = null
    private var job: Job? = null

    /** 每次 tick 回调：当前拍（0 起）、总拍数、细分序号（0 = 正拍）。 */
    var onTick: ((beat: Int, beats: Int, sub: Int) -> Unit)? = null

    val isRunning: Boolean get() = running

    fun configure(bpm: Int, beats: Int, subdivision: Int) {
        this.bpm = bpm.coerceIn(20, 300)
        this.beatsPerBar = beats.coerceIn(1, 16)
        this.subdivision = subdivision.coerceIn(1, 6)
    }

    fun start(scope: CoroutineScope) {
        if (running) return
        ensureTracks()
        running = true
        job = scope.launch(Dispatchers.Default) {
            var tick = 0
            var nextAt = System.nanoTime()
            while (isActive && running) {
                val sub = subdivision
                val beat = tick / sub
                val s = tick % sub
                val isDownbeat = s == 0 && beat % beatsPerBar == 0
                play(if (isDownbeat) accent else if (s == 0) strong else weak)
                onTick?.invoke(beat % beatsPerBar, beatsPerBar, s)

                tick++
                nextAt += 60_000_000_000L / bpm / sub
                val sleepMs = (nextAt - System.nanoTime()) / 1_000_000
                if (sleepMs > 0) {
                    delay(sleepMs)
                } else if (sleepMs < -200) {
                    // 落后太多就重新对齐，避免连续补拍
                    nextAt = System.nanoTime()
                }
            }
        }
    }

    fun stop() {
        running = false
        job?.cancel()
        job = null
    }

    fun release() {
        stop()
        accent?.release()
        strong?.release()
        weak?.release()
        accent = null
        strong = null
        weak = null
    }

    private fun play(track: AudioTrack?) {
        runCatching {
            track?.let {
                it.stop()
                it.reloadStaticData()
                it.play()
            }
        }
    }

    private fun ensureTracks() {
        if (accent != null && strong != null && weak != null) return
        accent = buildTrack(1600.0, 0.95f)
        strong = buildTrack(1100.0, 0.55f)
        weak = buildTrack(800.0, 0.25f)
    }

    /** 生成一个 ~40ms 的衰减正弦 click。 */
    private fun buildTrack(freq: Double, gain: Float): AudioTrack {
        val total = sampleRate * 40 / 1000
        val buf = ShortArray(total)
        for (i in 0 until total) {
            val t = i.toDouble() / sampleRate
            val envelope = exp(-t * 100.0)
            val sample = sin(2 * PI * freq * t) * envelope * gain
            buf[i] = (sample * Short.MAX_VALUE).toInt().toShort()
        }
        val bytes = buf.size * 2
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
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(bytes)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(buf, 0, buf.size)
        return track
    }
}
