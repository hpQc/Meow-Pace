package com.infinite.progress.ui.screen.practice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.infinite.progress.di.ServiceLocator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 练习页 Tab（0 节拍器 / 1 运动打卡）记忆：写入 DataStore，重开 App 回到上次停留。 */
class PracticeViewModel : ViewModel() {
    private val settingsRepo = ServiceLocator.settingsRepository
    private val _tab = MutableStateFlow(0)
    val tab: StateFlow<Int> = _tab.asStateFlow()

    init {
        viewModelScope.launch { _tab.value = settingsRepo.snapshot().practiceTab.coerceIn(0, 1) }
    }

    fun setTab(i: Int) {
        val v = i.coerceIn(0, 1)
        if (_tab.value == v) return
        _tab.value = v
        viewModelScope.launch { settingsRepo.savePracticeTab(v) }
    }
}
