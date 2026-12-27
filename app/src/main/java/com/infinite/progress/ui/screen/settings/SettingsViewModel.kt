package com.infinite.progress.ui.screen.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import com.infinite.progress.BuildConfig
import androidx.lifecycle.viewModelScope
import com.infinite.progress.data.GiscusConfig
import com.infinite.progress.data.HomeModule
import com.infinite.progress.data.CompleteEffect
import com.infinite.progress.data.CompleteSound
import com.infinite.progress.data.HeatmapSkin
import com.infinite.progress.data.HiddenCheckinMarkerStyle
import com.infinite.progress.data.NightMode
import com.infinite.progress.data.Settings
import com.infinite.progress.data.ThemeColorPreset
import com.infinite.progress.data.ThemeMode
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.util.CatWatchService
import com.infinite.progress.util.DateUtils
import com.infinite.progress.util.EveningBriefReceiver
import com.infinite.progress.util.IslandNotification
import com.infinite.progress.util.eveningBriefStats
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

    /** 留言板槽位开关：false = 槽位 1 内置默认 hpQc/discuss；true = 槽位 2 自定义。 */
    val giscusUseCustom: StateFlow<Boolean> =
        giscusRepo.useCustom.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** 第 2 个留言板槽位（自定义）的完整配置。 */
    val giscusCustomConfig: StateFlow<GiscusConfig> =
        giscusRepo.customConfig.stateIn(viewModelScope, SharingStarted.Eagerly, EMPTY_CUSTOM_GISCUS)

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    val versionName: String = BuildConfig.VERSION_NAME

    fun setThemeMode(v: ThemeMode) = viewModelScope.launch { settingsRepo.setThemeMode(v) }
    fun setNightMode(v: NightMode) = viewModelScope.launch { settingsRepo.setNightMode(v) }
    fun setThemeColorPreset(v: ThemeColorPreset) = viewModelScope.launch { settingsRepo.setThemeColorPreset(v) }
    fun setMonet(v: Boolean) = viewModelScope.launch { settingsRepo.setMonet(v) }
    fun setMotion(v: Boolean) = viewModelScope.launch { settingsRepo.setMotion(v) }
    fun setPredictiveBack(v: Boolean) = viewModelScope.launch { settingsRepo.setPredictiveBack(v) }
    fun setOrientationLockEnabled(on: Boolean) = viewModelScope.launch { settingsRepo.setOrientationLockEnabled(on) }

    /**
     * 灵动岛开关：开启时发一条短暂的「今日待办」提醒做预览（25 秒自动消失，不常驻）；
     * 关闭时取消所有 island 通知（实时活动 live + 短暂提醒 brief）。
     */
    fun setIsland(v: Boolean) = viewModelScope.launch {
        settingsRepo.setIslandEnabled(v)
        val ctx = ServiceLocator.appContext
        if (!v) {
            com.infinite.progress.util.IslandNotification.cancelAll(ctx)
        } else {
            // 让 settingsRepository.cached 立刻反映新值，再按当前状态刷新一次番茄钟实时活动。
            runCatching { settingsRepo.snapshot() }
            val o = taskRepo.statsOverview()
            val remaining = o.plannedToday
            com.infinite.progress.util.IslandNotification.showDailyBrief(
                ctx,
                "今日任务提醒",
                if (remaining > 0) "今天还剩 $remaining 项待办没完成" else "今天的任务都完成啦，休息一下吧",
            )
            runCatching { ServiceLocator.pomodoroController.syncIslandNow() }
        }
    }

    /**
     * 常驻进度通知开关：开启时立刻读取 statsOverview 并显示 1001 进度条；
     * 关闭时只取消 1001（不影响灵动岛实时活动 1002–1004）。
     */
    fun setPersistentProgress(v: Boolean) = viewModelScope.launch {
        settingsRepo.setPersistentProgressEnabled(v)
        val ctx = ServiceLocator.appContext
        if (!v) {
            com.infinite.progress.util.IslandNotification.cancelPersistentProgress(ctx)
        } else {
            // 让 settingsRepository.cached 立刻反映新值，再按当前统计刷新常驻进度。
            runCatching { settingsRepo.snapshot() }
            val o = taskRepo.statsOverview()
            com.infinite.progress.util.IslandNotification.showPersistentProgress(
                ctx,
                "喵步同行",
                com.infinite.progress.util.IslandNotification.persistentProgressContent(o),
                com.infinite.progress.util.IslandNotification.persistentProgressPercent(o),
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

    /** 保存猫猫提醒设置；满足条件时启/停后台守护服务（判定统一走 CatWatchService.sync）。 */
    fun saveCat(enabled: Boolean, limitMinutes: Int, packages: List<String>, labels: List<String>) =
        viewModelScope.launch {
            settingsRepo.saveCat(enabled, limitMinutes, packages, labels)
            val ctx = ServiceLocator.appContext
            val s = runCatching { settingsRepo.snapshot() }.getOrNull() ?: return@launch
            CatWatchService.sync(ctx, s)
        }
    fun setCompleteEffect(v: CompleteEffect) = viewModelScope.launch { settingsRepo.setCompleteEffect(v) }
    fun setCompleteSound(v: Boolean) = viewModelScope.launch { settingsRepo.setCompleteSound(v) }
    fun setCompleteSoundMode(v: CompleteSound) = viewModelScope.launch { settingsRepo.setCompleteSoundMode(v) }
    fun setHeatmapSkin(v: HeatmapSkin) = viewModelScope.launch { settingsRepo.setHeatmapSkin(v) }
    fun setHeatmapUseCustomColor(v: Boolean) =
        viewModelScope.launch { settingsRepo.setHeatmapUseCustomColor(v) }
    fun setHeatmapCustomColorHex(hex: String) =
        viewModelScope.launch { settingsRepo.setHeatmapCustomColorHex(hex) }
    fun setHiddenCheckinEnabled(v: Boolean) = viewModelScope.launch { settingsRepo.setHiddenCheckinEnabled(v) }
    fun setHiddenCheckinHeatmapUseCustomColor(v: Boolean) =
        viewModelScope.launch { settingsRepo.setHiddenCheckinHeatmapUseCustomColor(v) }
    fun setHiddenCheckinHeatmapCustomColorHex(hex: String) =
        viewModelScope.launch { settingsRepo.setHiddenCheckinHeatmapCustomColorHex(hex) }
    fun setHiddenCheckinShowOnMainHeatmap(v: Boolean) =
        viewModelScope.launch { settingsRepo.setHiddenCheckinShowOnMainHeatmap(v) }
    fun setHiddenCheckinMarkerStyle(v: HiddenCheckinMarkerStyle) =
        viewModelScope.launch { settingsRepo.setHiddenCheckinMarkerStyle(v) }
    fun setHiddenCheckinMarkerUseCustomColor(v: Boolean) =
        viewModelScope.launch { settingsRepo.setHiddenCheckinMarkerUseCustomColor(v) }
    fun setHiddenCheckinMarkerCustomColorHex(hex: String) =
        viewModelScope.launch { settingsRepo.setHiddenCheckinMarkerCustomColorHex(hex) }

    /** 晚间任务提醒开关：改设置后立刻重排/取消省电闹钟。 */
    fun setEveningBriefEnabled(v: Boolean) = viewModelScope.launch {
        settingsRepo.setEveningBriefEnabled(v)
        rescheduleEveningBrief()
    }

    fun setEveningBriefTime(v: String) = viewModelScope.launch {
        settingsRepo.setEveningBriefTime(v)
        rescheduleEveningBrief()
    }

    private suspend fun rescheduleEveningBrief() {
        val ctx = ServiceLocator.appContext
        val s = runCatching { settingsRepo.snapshot() }.getOrNull() ?: return
        if (s.eveningBriefEnabled) EveningBriefReceiver.scheduleNext(ctx, s.eveningBriefTime)
        else EveningBriefReceiver.cancel(ctx)
    }

    /** 设置页「立即预览测试」：按当前任务快照算一次晚间提醒并立刻发通知。 */
    fun previewEveningBrief() = viewModelScope.launch {
        val today = DateUtils.logicalToday()
        val tomorrow = DateUtils.logicalTodayDate().plusDays(1).toString()
        val tasks = runCatching { taskRepo.allTasksNow() }.getOrDefault(emptyList())
        IslandNotification.showEveningBrief(ServiceLocator.appContext, eveningBriefStats(tasks, today, tomorrow))
    }
    fun setGithubOAuthClientId(v: String?) = viewModelScope.launch { settingsRepo.setGithubOAuthClientId(v) }
    fun setFireworks(v: Boolean) = viewModelScope.launch { settingsRepo.setFireworks(v) }
    fun setFireworksSound(v: Boolean) = viewModelScope.launch { settingsRepo.setFireworksSound(v) }
    fun resetOnboarding() = viewModelScope.launch { settingsRepo.setOnboardingDone(false) }

    /** debug 用：在「模拟新版本 9.9.9」和「清除模拟」之间切换，用来验证首页 NEW 与关于页自动显示。 */
    fun simulateNewVersion() = viewModelScope.launch {
        val today = DateUtils.logicalToday()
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

    /** 关闭调试模式时顺手清掉「模拟新版本 9.9.9」的假状态（静默，不弹提示）。 */
    fun clearSimulatedNewVersion() = viewModelScope.launch {
        val today = DateUtils.logicalToday()
        settingsRepo.saveUpdateCheck(today, 1, null, resolved = true)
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
        if (result.isSuccess) {
            taskRepo.refresh()
            // 导入替换了 app.db：复位番茄钟内存态（会话/轮次/记录），并串行等待在途落盘。
            ServiceLocator.pomodoroController.reloadFromStore()
        }
    }

    fun clearAll() = viewModelScope.launch {
        val result = exportMgr.clearAll()
        _message.value = result.fold(onSuccess = { "已清空业务数据" }, onFailure = { "清空失败：${it.message}" })
        if (result.isSuccess) {
            taskRepo.refresh()
            // 清空同样替换了番茄钟相关表：复位内存态，避免 UI 仍显示已被清掉的记录。
            ServiceLocator.pomodoroController.reloadFromStore()
        }
    }

    fun clearImageCache(onDone: () -> Unit) {
        viewModelScope.launch {
            _message.value = "已清除缓存"
            onDone()
        }
    }

    fun saveGiscus(cfg: GiscusConfig) = viewModelScope.launch { giscusRepo.save(cfg) }

    /** 与留言板页顶栏切换按钮双向同步：切换当前生效的留言板槽位。 */
    fun setGiscusUseCustom(useCustom: Boolean) = viewModelScope.launch {
        giscusRepo.setUseCustom(useCustom)
    }

    /** 保存第 2 个留言板槽位（自定义槽位），不影响槽位 1 内置默认。 */
    fun saveGiscusCustom(cfg: GiscusConfig) = viewModelScope.launch {
        giscusRepo.saveCustom(cfg)
    }

    fun showMessage(msg: String) {
        _message.value = msg
    }

    /** 局域网接收导入成功后：和普通导入一样刷新任务 / 番茄钟内存态。 */
    fun afterLanImport() = viewModelScope.launch {
        taskRepo.refresh()
        ServiceLocator.pomodoroController.reloadFromStore()
    }

    fun consumeMessage() {
        _message.value = null
    }

    private companion object {
        val EMPTY_CUSTOM_GISCUS = GiscusConfig(
            repo = "",
            repoId = "",
            category = "",
            categoryId = "",
            mapping = "pathname",
            term = "",
            lang = "zh-CN",
        )
    }
}
