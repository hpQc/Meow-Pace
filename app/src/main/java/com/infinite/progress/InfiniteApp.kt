package com.infinite.progress

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.util.CatWatchService
import com.infinite.progress.util.DailyBriefReceiver
import com.infinite.progress.util.EveningBriefReceiver
import kotlinx.coroutines.launch
import okio.Path.Companion.toOkioPath

/**
 * 应用入口。实现 [SingletonImageLoader.Factory] 以配置 Coil3 内存 + 磁盘双层缓存（06 §8）。
 * 磁盘上限随设置：后台缓存到 volatile 字段，避免在构建 ImageLoader 时 runBlocking 造成卡顿。
 */
class InfiniteApp : Application(), SingletonImageLoader.Factory {

    @Volatile
    private var imageCacheMb: Int = 128

    private val dailyBriefReceiver = DailyBriefReceiver()

    override fun onCreate() {
        super.onCreate()
        ServiceLocator.init(this)
        AppBootstrap.start(this, ServiceLocator.appScope)
        // ACTION_USER_PRESENT 在 Android 8+ 静态注册收不到：这里做轻量动态注册（进程在才收，零保活）。
        runCatching {
            ContextCompat.registerReceiver(
                applicationContext,
                dailyBriefReceiver,
                IntentFilter(Intent.ACTION_USER_PRESENT),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        ServiceLocator.appScope.launch {
            ServiceLocator.settingsRepository.settings.collect { s ->
                imageCacheMb = s.imageCacheMaxMb
                // 过期天数以前只显示、不生效：缓存永远不会因为"旧"被清掉，只能靠容量挤。
                // Coil 的 DiskCache 没有 maxAge，改为每次启动顺手删掉过期的缓存文件。
                pruneExpiredImageCache(s.imageCacheDays)
                // 猫猫提醒：开启且两项权限都在时，保证后台守护服务在跑
                // （判定逻辑只有一份：CatWatchService.sync）
                runCatching { CatWatchService.sync(this@InfiniteApp, s) }
                // 早间播报：islandEnabled 打开时排约 08:30 的省电闹钟，关闭时取消（零常驻服务）
                runCatching {
                    if (s.islandEnabled) DailyBriefReceiver.scheduleNext(this@InfiniteApp)
                    else DailyBriefReceiver.cancel(this@InfiniteApp)
                }
                // 晚间任务提醒：开关打开时排 20:00–22:00 内的省电闹钟，关闭时取消（零常驻）。
                runCatching {
                    if (s.eveningBriefEnabled) EveningBriefReceiver.scheduleNext(this@InfiniteApp, s.eveningBriefTime)
                    else EveningBriefReceiver.cancel(this@InfiniteApp)
                }
            }
        }
    }

    /** 删除超过 N 天没访问过的图片缓存文件，控制 cache 目录膨胀。 */
    private fun pruneExpiredImageCache(days: Int) {
        val dir = cacheDir.resolve("image_cache")
        val cutoff = System.currentTimeMillis() - days.toLong() * 24 * 60 * 60 * 1000
        runCatching {
            dir.walkTopDown().filter { it.isFile && it.lastModified() < cutoff }.forEach { it.delete() }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val maxMb = imageCacheMb.coerceAtLeast(16)
        return ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder().maxSizePercent(context, 0.25).build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache").toOkioPath())
                    .maxSizeBytes(maxMb.toLong() * 1024 * 1024)
                    .build()
            }
            .components {
                add(OkHttpNetworkFetcherFactory())
            }
            .build()
    }
}
