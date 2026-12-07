package com.infinite.progress.util

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

/**
 * 全 App 共用一个 OkHttpClient。
 * OkHttp 本来就随 Coil 的网络层引入了，之前 GitHub 资料还手写 HttpURLConnection，属于重复造轮子。
 */
object Http {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    const val USER_AGENT = "Mozilla/5.0 (Linux; Android) MaobuTongxing"
}

/** 秒数 → "m:ss"。运动计时器与节拍器共用，避免各写一份。 */
fun mmss(seconds: Int): String {
    val s = seconds.coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}
