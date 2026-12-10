package com.infinite.progress.ui.screen.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import com.infinite.progress.BuildConfig
import androidx.lifecycle.viewModelScope
import com.infinite.progress.data.GiscusConfig
import com.infinite.progress.data.HomeModule
import com.infinite.progress.data.CompleteEffect
import com.infinite.progress.data.NightMode
import com.infinite.progress.data.Settings
import com.infinite.progress.data.ThemeMode
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.util.CatUsage
import com.infinite.progress.util.CatWatchService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel : ViewModel() {
    private val settingsRepo = ServiceLocator.settingsRepository
    private val exportMgr = ServiceLocator.exportImportManager
    private val giscusRepo = ServiceLocator.giscusRepository
    private val taskRepo = ServiceLocator.taskRepository

    val settings: StateFlow<Settings> =
        settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, Settings())

    val giscus: StateFlow<GiscusConfig?> =
        giscusRepo.config.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    val versionName: String = BuildConfig.VERSION_NAME

    fun setThemeMode(v: ThemeMode) = viewModelScope.launch { settingsRepo.setThemeMode(v) }
    fun setNightMode(v: NightMode) = viewModelScope.launch { settingsRepo.setNightMode(v) }
    fun setMonet(v: Boolean) = viewModelScope.launch { settingsRepo.setMonet(v) }
    fun setMotion(v: Boolean) = viewModelScope.launch { settingsRepo.setMotion(v) }
    fun setPredictiveBack(v: Boolean) = viewModelScope.launch { settingsRepo.setPredictiveBack(v) }

    /** 灵动岛常驻：开关即同步发/撤常驻通知（系统不支持时退化成普通通知）。 */
    fun setIsland(v: Boolean) = viewModelScope.launch {        settingsRepo.setIslandEnabled(v)
        val ctx = ServiceLocator.appContext
        if (!v) {
            com.infinite.progress.util.IslandNotification.cancel(ctx)
        } else {
            val o = taskRepo.statsOverview()
            val planned = o.todayCompleted + o.plannedToday
            val pct = if (planned > 0) o.todayCompleted * 100 / planned else 100
            com.infinite.progress.util.IslandNotification.show(
                ctx,
                "喵步同行",
                if (planned > 0) "今天已完成 ${o.todayCompleted} / $planned 项" else "今天还没有任务喵",
                pct,
            )
        }
    }
    fun unlinkGitHub() = viewModelScope.launch { ServiceLocator.gitHubProfileRepository.clear() }
    fun setCacheMb(v: Int) = viewModelScope.launch { settingsRepo.setCacheMb(v) }
    fun setCacheDays(v: Int) = viewModelScope.launch { settingsRepo.setCacheDays(v) }
    fun setModule(m: HomeModule, on: Boolean) = viewModelScope.launch { settingsRepo.setModule(m, on) }
    fun setModuleOrder(order: List<HomeModule>) = viewModelScope.launch { settingsRepo.setModuleOrder(order) }
    fun setTaskWaterfall(v: Boolean) = viewModelScope.launch { settingsRepo.setTaskWaterfall(v) }
    fun setShakeToDraw(v: Boolean) = viewModelScope.launch { settingsRepo.setShakeToDraw(v) }

    /** 保存猫猫提醒设置；满足条件时启/停后台守护服务。 */
    fun saveCat(enabled: Boolean, limitMinutes: Int, packages: List<String>, labels: List<String>) =
        viewModelScope.launch {
            settingsRepo.saveCat(enabled, limitMinutes, packages, labels)
            val ctx = ServiceLocator.appContext
            if (enabled && CatUsage.hasUsageAccess(ctx) && CatUsage.canDrawOverlay(ctx) && packages.isNotEmpty()) {
                CatWatchService.start(ctx)
            } else {
                CatWatchService.stop(ctx)
            }
        }
    fun setCompleteEffect(v: CompleteEffect) = viewModelScope.launch { settingsRepo.setCompleteEffect(v) }
    fun setCompleteSound(v: Boolean) = viewModelScope.launch { settingsRepo.setCompleteSound(v) }
    fun setFireworks(v: Boolean) = viewModelScope.launch { settingsRepo.setFireworks(v) }
    fun setFireworksSound(v: Boolean) = viewModelScope.launch { settingsRepo.setFireworksSound(v) }

    /** debug 用：在「模拟新版本 9.9.9」和「清除模拟」之间切换，用来验证首页 NEW 与关于页自动显示。 */
    fun simulateNewVersion() = viewModelScope.launch {
        val today = java.time.LocalDate.now().toString()
        val s = runCatching { settingsRepo.snapshot() }.getOrNull()
        val active = s?.updateCheckDate == today && s?.newVersionAvailable == "9.9.9"
        if (active) {
            settingsRepo.saveUpdateCheck(today, 1, null, resolved = true)
            _message.value = "已清除模拟新版本"
        } else {
            settingsRepo.saveUpdateCheck(today, 1, "9.9.9", resolved = true)
            _message.value = "已模拟新版本 v9.9.9：首页应出现 NEW，关于页应自动显示该版本"
        }
    }

    fun export(uri: Uri) = viewModelScope.launch {
        _message.value = exportMgr.exportTo(uri).fold(
            onSuccess = { "已导出到所选位置" },
            onFailure = { "导出失败：${it.message}" },
        )
    }

    fun import(uri: Uri) = viewModelScope.launch {
        val result = exportMgr.importFrom(uri)
        _message.value = result.fold(
            onSuccess = { "导入成功，数据已刷新" },
            onFailure = { "导入失败：${it.message}" },
        )
        if (result.isSuccess) taskRepo.refresh()
    }

    fun clearAll() = viewModelScope.launch {
        val result = exportMgr.clearAll()
        _message.value = result.fold(onSuccess = { "已清空业务数据" }, onFailure = { "清空失败：${it.message}" })
        if (result.isSuccess) taskRepo.refresh()
    }

    fun clearImageCache(onDone: () -> Unit) {
        viewModelScope.launch {
            _message.value = "已清除缓存"
            onDone()
        }
    }

    fun saveGiscus(cfg: GiscusConfig) = viewModelScope.launch { giscusRepo.save(cfg) }

    fun consumeMessage() {
        _message.value = null
    }
}
