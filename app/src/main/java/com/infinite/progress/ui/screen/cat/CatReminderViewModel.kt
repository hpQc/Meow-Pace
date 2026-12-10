package com.infinite.progress.ui.screen.cat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinite.progress.data.Settings
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.util.CatUsage
import com.infinite.progress.util.CatWatchService
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CatReminderViewModel : ViewModel() {
    private val settingsRepo = ServiceLocator.settingsRepository

    val settings: StateFlow<Settings> =
        settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, settingsRepo.cached)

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
}
