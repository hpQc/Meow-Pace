package com.infinite.progress.ui.screen.cat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinite.progress.data.Settings
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.util.CatWatchService
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CatReminderViewModel : ViewModel() {
    private val settingsRepo = ServiceLocator.settingsRepository

    val settings: StateFlow<Settings> =
        settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, settingsRepo.cached)

    /**
     * 保存猫猫提醒设置并同步守护服务。
     *
     * 之前这里自己拼了一遍「开关 + 权限 + 列表非空」的判断（和 InfiniteApp / MainActivity /
     * SettingsViewModel 里各一份），四处条件不一致就会出现「界面显示已开启但服务没跑」。
     * 现在统一交给 [CatWatchService.sync]。
     */
    fun saveCat(enabled: Boolean, limitMinutes: Int, packages: List<String>, labels: List<String>) =
        viewModelScope.launch {
            settingsRepo.saveCat(enabled, limitMinutes, packages, labels)
            val ctx = ServiceLocator.appContext
            val s = runCatching { settingsRepo.snapshot() }.getOrNull() ?: return@launch
            CatWatchService.sync(ctx, s)
        }
}
