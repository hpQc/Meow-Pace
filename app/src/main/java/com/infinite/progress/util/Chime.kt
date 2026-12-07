package com.infinite.progress.util

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper

/** 训练计时器节点提示音：完成一组 / 休息结束 / 全部完成时响一下。失败静默。 */
object Chime {
    fun beep() {
        runCatching {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 180)
            Handler(Looper.getMainLooper()).postDelayed({ runCatching { tone.release() } }, 500)
        }
    }
}
